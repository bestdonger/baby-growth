package com.family.babygrowth.data.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.family.babygrowth.BuildConfig
import com.family.babygrowth.data.AppPrefs
import com.family.babygrowth.data.sync.S3SigV4
import com.family.babygrowth.data.sync.SyncProvider
import com.family.babygrowth.data.sync.WebDavConfig
import com.family.babygrowth.data.sync.WebDavConfigStore
import com.family.babygrowth.data.sync.WebDavSyncPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Serializable
data class AppReleaseManifest(
    val versionCode: Int,
    val versionName: String,
    val apkKey: String,
    val sha256: String,
    val sizeBytes: Long = 0L,
    val releaseNotes: String = "",
    val publishedAt: Long = 0L,
    val tagName: String = "",
)

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data class Available(val manifest: AppReleaseManifest) : AppUpdateState
    data class Downloading(
        val manifest: AppReleaseManifest,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val routeLabel: String = "",
    ) : AppUpdateState {
        val progress: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }

    data class ReadyToInstall(
        val manifest: AppReleaseManifest,
        val apkFile: File,
    ) : AppUpdateState

    data class Error(
        val message: String,
        val manifest: AppReleaseManifest? = null,
    ) : AppUpdateState
}

sealed interface AppUpdateCheckOutcome {
    data class UpdateAvailable(val manifest: AppReleaseManifest) : AppUpdateCheckOutcome
    data object UpToDate : AppUpdateCheckOutcome
    data object NotConfigured : AppUpdateCheckOutcome
    data class Error(val message: String) : AppUpdateCheckOutcome
}

data class ApkIdentityMetadata(
    val packageName: String,
    val versionCode: Long,
    val signerSha256Digests: Set<String>,
)

enum class ApkVerificationFailureKind {
    SHA_MISMATCH,
    UNREADABLE_ARCHIVE,
    INSTALLED_METADATA_UNAVAILABLE,
    PACKAGE_MISMATCH,
    VERSION_MISMATCH,
    SIGNER_MISMATCH,
    PROMOTION_FAILED,
}

sealed interface ApkVerificationResult {
    data object Verified : ApkVerificationResult
    data class Rejected(
        val kind: ApkVerificationFailureKind,
        val userMessage: String,
    ) : ApkVerificationResult
}

interface ApkMetadataReader {
    val expectedPackageName: String
    fun readInstalled(): ApkIdentityMetadata?
    fun readArchive(apkFile: File): ApkIdentityMetadata?
}

class AndroidApkMetadataReader(private val context: Context) : ApkMetadataReader {
    override val expectedPackageName: String get() = context.packageName

    override fun readInstalled(): ApkIdentityMetadata? = runCatching {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
        }
        extractIdentity(info)
    }.getOrNull()

    override fun readArchive(apkFile: File): ApkIdentityMetadata? = runCatching {
        if (!apkFile.exists() || !apkFile.isFile || !apkFile.name.endsWith(".apk", ignoreCase = true)) {
            return null
        }
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        @Suppress("DEPRECATION")
        val info = pm.getPackageArchiveInfo(apkFile.absolutePath, flags) ?: return null
        extractIdentity(info)
    }.getOrNull()

    private fun extractIdentity(info: PackageInfo): ApkIdentityMetadata? {
        val pkg = info.packageName.trim()
        if (pkg.isEmpty()) return null
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        val signers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // 仅校验当前 apkContentsSigners，不接受仅历史签名证书匹配
            info.signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        }
        val digests = signers
            ?.map { S3SigV4.sha256Hex(it.toByteArray()).lowercase() }
            ?.toSet()
            ?: emptySet()
        return ApkIdentityMetadata(
            packageName = pkg,
            versionCode = versionCode,
            signerSha256Digests = digests,
        )
    }
}

sealed interface ApkGateOutcome {
    data class Ready(val apkFile: File) : ApkGateOutcome
    data class Rejected(val kind: ApkVerificationFailureKind, val message: String) : ApkGateOutcome
}

/**
 * 统一的 APK 缓存复用、下载落盘与身份校验闸门（串行互斥，纯 JVM 可单测）。
 * 缓存命中路径与新下载路径共用完全一致的 SHA-256 + 包名 + 版本号 + 签名证书检验。
 */
class ApkInstallGate(
    private val updatesDir: File,
    private val metadataReader: ApkMetadataReader,
    private val promoteFile: (File, File) -> Boolean = ::defaultPromoteApk,
) {
    private val gateMutex = Mutex()

    suspend fun acquireVerifiedApk(
        manifest: AppReleaseManifest,
        downloadToStaging: suspend (stagingApk: File) -> Unit,
    ): ApkGateOutcome = gateMutex.withLock {
        updatesDir.mkdirs()
        val fileName = manifest.apkKey.substringAfterLast('/')
        val targetApk = File(updatesDir, fileName)

        // 1. 缓存路径：同样经过完整身份与签名校验
        currentCoroutineContext().ensureActive()
        if (targetApk.exists() && targetApk.isFile) {
            val cachedSha = runCatching { S3SigV4.sha256Hex(targetApk) }.getOrDefault("")
            currentCoroutineContext().ensureActive()
            if (cachedSha.equals(manifest.sha256.trim(), ignoreCase = true)) {
                val identity = verifyArchiveIdentity(targetApk, manifest)
                currentCoroutineContext().ensureActive()
                return@withLock when (identity) {
                    ApkVerificationResult.Verified -> ApkGateOutcome.Ready(targetApk)
                    is ApkVerificationResult.Rejected -> {
                        targetApk.delete()
                        ApkGateOutcome.Rejected(identity.kind, identity.userMessage)
                    }
                }
            } else {
                // 缓存 SHA 不一致（半截包或旧内容），删除后重下
                targetApk.delete()
            }
        }

        // 2. 新下载路径：写入私有 .apk 暂存文件，校验全部通过后再原子替换
        val stagingApk = File(updatesDir, "${fileName.removeSuffix(".apk")}.${UUID.randomUUID()}.staging.apk")
        try {
            currentCoroutineContext().ensureActive()
            downloadToStaging(stagingApk)
            currentCoroutineContext().ensureActive()

            if (!stagingApk.exists() || !stagingApk.isFile) {
                return@withLock ApkGateOutcome.Rejected(
                    ApkVerificationFailureKind.UNREADABLE_ARCHIVE,
                    "安装包下载未完成，请重试",
                )
            }
            val actualSha = S3SigV4.sha256Hex(stagingApk)
            currentCoroutineContext().ensureActive()
            if (!actualSha.equals(manifest.sha256.trim(), ignoreCase = true)) {
                stagingApk.delete()
                return@withLock ApkGateOutcome.Rejected(
                    ApkVerificationFailureKind.SHA_MISMATCH,
                    "安装包完整性校验失败（SHA-256 不匹配），请重试",
                )
            }

            val identity = verifyArchiveIdentity(stagingApk, manifest)
            currentCoroutineContext().ensureActive()
            when (identity) {
                ApkVerificationResult.Verified -> Unit
                is ApkVerificationResult.Rejected -> {
                    stagingApk.delete()
                    return@withLock ApkGateOutcome.Rejected(identity.kind, identity.userMessage)
                }
            }

            // 清理旧安装包缓存（不碰当前 stagingApk），并在替换前再次确认未被取消
            currentCoroutineContext().ensureActive()
            updatesDir.listFiles()?.forEach { f ->
                if (f.name != stagingApk.name && f.name.endsWith(".apk")) f.delete()
            }
            if (!promoteFile(stagingApk, targetApk) || !targetApk.exists()) {
                stagingApk.delete()
                targetApk.delete()
                return@withLock ApkGateOutcome.Rejected(
                    ApkVerificationFailureKind.PROMOTION_FAILED,
                    "安装包保存失败，请检查存储空间后重试",
                )
            }
            currentCoroutineContext().ensureActive()
            ApkGateOutcome.Ready(targetApk)
        } catch (e: CancellationException) {
            stagingApk.delete()
            throw e
        } catch (t: Throwable) {
            stagingApk.delete()
            throw t
        }
    }

    private fun verifyArchiveIdentity(apkFile: File, manifest: AppReleaseManifest): ApkVerificationResult {
        val installed = metadataReader.readInstalled()
        val archive = metadataReader.readArchive(apkFile)
        return AppUpdatePolicy.verifyApkIdentity(
            expectedPackageName = metadataReader.expectedPackageName,
            installed = installed,
            archive = archive,
            manifest = manifest,
        )
    }

    companion object {
        private fun defaultPromoteApk(staging: File, target: File): Boolean {
            if (target.exists() && !target.delete()) return false
            if (staging.renameTo(target)) return true
            return runCatching {
                staging.copyTo(target, overwrite = true)
                staging.delete()
                target.exists()
            }.getOrDefault(false)
        }
    }
}

/** 纯逻辑更新校验与策略（便于单元测试） */
object AppUpdatePolicy {
    const val MANIFEST_KEY = "releases/latest.json"
    const val DEFAULT_AUTO_CHECK_INTERVAL_MS = 6L * 3600_000L
    private val SAFE_APK_KEY = Regex("^releases/[A-Za-z0-9._-]+\\.apk$")
    private val SHA256_HEX = Regex("^[a-fA-F0-9]{64}$")

    fun hasUpdate(currentVersionCode: Int, manifest: AppReleaseManifest): Boolean =
        manifest.versionCode > currentVersionCode

    fun isSafeApkKey(apkKey: String): Boolean =
        SAFE_APK_KEY.matches(apkKey) && !apkKey.contains("..")

    fun isValidSha256(sha256: String): Boolean =
        SHA256_HEX.matches(sha256.trim())

    fun normalizeSignerDigests(rawDigests: Collection<String>): Set<String> =
        rawDigests.map { it.trim().lowercase() }.filter { SHA256_HEX.matches(it) }.toSet()

    /**
     * 校验待安装 APK 身份与签名证书：
     * 1. 包名必须同时等于当前已安装应用与预期包名；
     * 2. 归档 longVersionCode 必须精确等于 manifest.versionCode 且严格高于当前已安装版本；
     * 3. 当前签名证书 SHA-256 集合非空且与已安装应用完全一致（顺序无关，拒绝子集或历史签名绕过）。
     */
    fun verifyApkIdentity(
        expectedPackageName: String,
        installed: ApkIdentityMetadata?,
        archive: ApkIdentityMetadata?,
        manifest: AppReleaseManifest,
    ): ApkVerificationResult {
        if (installed == null || installed.packageName.isBlank()) {
            return ApkVerificationResult.Rejected(
                ApkVerificationFailureKind.INSTALLED_METADATA_UNAVAILABLE,
                "无法读取当前应用签名信息，已中止安装",
            )
        }
        if (archive == null || archive.packageName.isBlank()) {
            return ApkVerificationResult.Rejected(
                ApkVerificationFailureKind.UNREADABLE_ARCHIVE,
                "安装包损坏或无法解析，已拒绝安装",
            )
        }
        if (installed.packageName != expectedPackageName || archive.packageName != expectedPackageName) {
            return ApkVerificationResult.Rejected(
                ApkVerificationFailureKind.PACKAGE_MISMATCH,
                "安装包应用标识（包名）不匹配，已拒绝安装",
            )
        }
        val expectedVersion = manifest.versionCode.toLong()
        if (archive.versionCode != expectedVersion || archive.versionCode <= installed.versionCode) {
            return ApkVerificationResult.Rejected(
                ApkVerificationFailureKind.VERSION_MISMATCH,
                "安装包版本号与发布清单不符或未高于当前版本，已拒绝安装",
            )
        }
        val installedSigners = normalizeSignerDigests(installed.signerSha256Digests)
        val archiveSigners = normalizeSignerDigests(archive.signerSha256Digests)
        if (installedSigners.isEmpty() || archiveSigners.isEmpty() || installedSigners != archiveSigners) {
            return ApkVerificationResult.Rejected(
                ApkVerificationFailureKind.SIGNER_MISMATCH,
                "安装包签名证书与当前应用不一致，无法覆盖安装",
            )
        }
        return ApkVerificationResult.Verified
    }

    fun shouldAutoCheck(
        nowMs: Long,
        lastCheckMs: Long,
        minIntervalMs: Long = DEFAULT_AUTO_CHECK_INTERVAL_MS,
    ): Boolean = lastCheckMs <= 0L || (nowMs - lastCheckMs) >= minIntervalMs

    /** 按自然日节流自动检查更新：每天最多自动访问云端 1 次（手动检查不受限） */
    fun shouldAutoCheckForDay(
        todayEpochDay: Long,
        lastCheckEpochDay: Long,
    ): Boolean = lastCheckEpochDay <= 0L || todayEpochDay > lastCheckEpochDay

    fun shouldPromptOnAutoCheck(
        manifest: AppReleaseManifest,
        currentVersionCode: Int,
        ignoredVersionCode: Int,
    ): Boolean = hasUpdate(currentVersionCode, manifest) && manifest.versionCode != ignoredVersionCode

    /**
     * 天级别更新弹窗策略：
     * - 忽略此版永不再弹；
     * - 同一自然日已提示过该版本（或更高版本）则当天不再重复打扰，跨天后次日打开再提示；
     * - 若当天发布了比上次提示更高的版本，立即提示新版本。
     */
    fun shouldPromptOnDailyCheck(
        manifest: AppReleaseManifest,
        currentVersionCode: Int,
        ignoredVersionCode: Int,
        todayEpochDay: Long,
        lastPromptedEpochDay: Long,
        lastPromptedVersionCode: Int,
    ): Boolean {
        if (!shouldPromptOnAutoCheck(manifest, currentVersionCode, ignoredVersionCode)) return false
        if (lastPromptedEpochDay == todayEpochDay && manifest.versionCode <= lastPromptedVersionCode) {
            return false
        }
        return true
    }

    fun buildPublicObjectUrl(baseUrl: String, prefix: String, relKey: String): String {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val cleanPrefix = prefix.trim().trim('/')
        val cleanKey = relKey.trim().trimStart('/')
        return if (cleanPrefix.isEmpty()) "$cleanBase/$cleanKey" else "$cleanBase/$cleanPrefix/$cleanKey"
    }

    fun formatSizeMb(bytes: Long): String {
        if (bytes <= 0L) return ""
        return "%.1f MB".format(bytes / (1024.0 * 1024.0))
    }
}

class AppUpdateManager(
    private val context: Context,
    private val configStore: WebDavConfigStore,
    private val prefs: AppPrefs,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .build()

    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    private val _latestAvailable = MutableStateFlow<AppReleaseManifest?>(loadCachedAvailableManifest())
    val latestAvailable: StateFlow<AppReleaseManifest?> = _latestAvailable.asStateFlow()

    private val checkMutex = Mutex()
    private val activeCall = AtomicReference<Call?>(null)
    @Volatile
    private var activeDownloadJob: Job? = null
    @Volatile
    private var activeChannel: UpdateChannel? = null
    @Volatile
    private var lastDiscoveredProxies: List<String> = emptyList()

    private fun loadCachedAvailableManifest(currentVersionCode: Int = BuildConfig.VERSION_CODE): AppReleaseManifest? {
        val raw = prefs.cachedUpdateManifestJson()
        if (raw.isBlank()) return null
        val m = runCatching { json.decodeFromString<AppReleaseManifest>(raw) }.getOrNull() ?: return null
        if (!AppUpdatePolicy.isSafeApkKey(m.apkKey) || !AppUpdatePolicy.isValidSha256(m.sha256)) return null
        return m.takeIf { AppUpdatePolicy.hasUpdate(currentVersionCode, it) }
    }

    private sealed interface UpdateChannel {
        val displayLabel: String

        data class GitHub(val repo: String, val route: GitHubRoute) : UpdateChannel {
            override val displayLabel: String get() = route.label
        }

        data class S3(val endpoint: String, val cfg: WebDavConfig) : UpdateChannel {
            override val displayLabel: String = "七牛云"
        }

        data class PublicHttps(val baseUrl: String, val prefix: String) : UpdateChannel {
            override val displayLabel: String = "官方镜像"
        }
    }

    private fun configuredGithubRepo(): String? =
        BuildConfig.UPDATE_GITHUB_REPO.trim().takeIf(GitHubUpdatePolicy::isValidRepoSlug)

    private fun resolveFallbackChannels(): List<UpdateChannel> = buildList {
        val cfg = configStore.load()
        if ((cfg.provider == SyncProvider.QINIU_S3 || cfg.provider == SyncProvider.CUSTOM_S3) && cfg.isConfigured) {
            val ep = WebDavSyncPolicy.validateUrl(cfg.effectiveEndpoint, cfg.allowLanHttp).getOrNull()
            if (ep != null) add(UpdateChannel.S3(ep, cfg))
        }
        val publicBase = BuildConfig.UPDATE_PUBLIC_BASE_URL.trim()
        if (publicBase.isNotEmpty()) {
            val validated = WebDavSyncPolicy.validateUrl(publicBase, allowLanHttp = false).getOrNull()
            if (validated != null) {
                add(UpdateChannel.PublicHttps(validated.trimEnd('/'), BuildConfig.UPDATE_DEFAULT_PREFIX))
            }
        }
    }

    private suspend fun fetchAnonymousText(url: String, timeoutMs: Long): String? {
        val probeClient = client.newBuilder()
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutMs + 1_500L, TimeUnit.MILLISECONDS)
            .followSslRedirects(false)
            .build()
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json, text/plain, */*")
            .get()
            .build()
        return suspendCancellableCoroutine { cont ->
            val call = probeClient.newCall(req)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        response.use { resp ->
                            val text = if (resp.code == 200) resp.body.string() else null
                            if (cont.isActive) cont.resume(text)
                        }
                    } catch (t: Throwable) {
                        if (cont.isActive) cont.resumeWithException(t)
                    }
                }
            })
        }
    }

    private fun buildGetRequest(
        channel: UpdateChannel,
        relKey: String,
        manifest: AppReleaseManifest? = null,
    ): Request = when (channel) {
        is UpdateChannel.GitHub -> {
            val targetUrl = if (manifest != null) {
                GitHubUpdatePolicy.apkUrl(channel.repo, manifest)
            } else {
                GitHubUpdatePolicy.manifestUrl(channel.repo)
            }
            Request.Builder()
                .url(channel.route.buildUrl(targetUrl))
                .get()
                .build()
        }

        is UpdateChannel.S3 -> {
            val url = S3SigV4.buildObjectUrl(channel.endpoint, channel.cfg.s3Bucket, channel.cfg.s3Prefix, relKey)
            val headers = S3SigV4.signHeaders(
                method = "GET",
                url = url,
                region = channel.cfg.s3Region.trim(),
                accessKey = channel.cfg.username.trim(),
                secretKey = channel.cfg.password,
            )
            Request.Builder().url(url).apply {
                headers.forEach { (k, v) -> header(k, v) }
            }.get().build()
        }

        is UpdateChannel.PublicHttps -> {
            val url = AppUpdatePolicy.buildPublicObjectUrl(channel.baseUrl, channel.prefix, relKey)
            Request.Builder().url(url).get().build()
        }
    }

    private fun isDownloadOrInstallActive(): Boolean =
        _state.value is AppUpdateState.Downloading || _state.value is AppUpdateState.ReadyToInstall

    suspend fun checkForUpdate(
        manual: Boolean,
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
    ): AppUpdateCheckOutcome = withContext(Dispatchers.IO) {
        if (!manual) {
            if (!checkMutex.tryLock()) return@withContext AppUpdateCheckOutcome.UpToDate
        } else {
            checkMutex.lock()
        }
        try {
            // 正在下载或已就绪时不打断当前弹窗状态
            when (val cur = _state.value) {
                is AppUpdateState.Downloading -> return@withContext AppUpdateCheckOutcome.UpdateAvailable(cur.manifest)
                is AppUpdateState.ReadyToInstall -> return@withContext AppUpdateCheckOutcome.UpdateAvailable(cur.manifest)
                else -> Unit
            }

            val now = System.currentTimeMillis()
            val todayEpochDay = LocalDate.now().toEpochDay()
            val shouldQueryNetwork = manual ||
                AppUpdatePolicy.shouldAutoCheckForDay(todayEpochDay, prefs.lastUpdateCheckDay()) ||
                AppUpdatePolicy.shouldAutoCheck(now, prefs.lastUpdateCheckAt())

            if (!shouldQueryNetwork) {
                val cached = _latestAvailable.value ?: loadCachedAvailableManifest(currentVersionCode)?.also {
                    _latestAvailable.value = it
                }
                if (cached != null && !isDownloadOrInstallActive() && AppUpdatePolicy.shouldPromptOnDailyCheck(
                        manifest = cached,
                        currentVersionCode = currentVersionCode,
                        ignoredVersionCode = prefs.ignoredUpdateVersionCode(),
                        todayEpochDay = todayEpochDay,
                        lastPromptedEpochDay = prefs.lastUpdatePromptDay(),
                        lastPromptedVersionCode = prefs.lastUpdatePromptVersionCode(),
                    )
                ) {
                    prefs.setLastUpdatePrompt(todayEpochDay, cached.versionCode)
                    _state.value = AppUpdateState.Available(cached)
                    return@withContext AppUpdateCheckOutcome.UpdateAvailable(cached)
                }
                return@withContext AppUpdateCheckOutcome.UpToDate
            }

            val githubRepo = configuredGithubRepo()
            val fallbackChannels = resolveFallbackChannels()
            if (githubRepo == null && fallbackChannels.isEmpty()) {
                return@withContext AppUpdateCheckOutcome.NotConfigured
            }
            if (manual && !isDownloadOrInstallActive()) _state.value = AppUpdateState.Checking

            try {
                var manifest: AppReleaseManifest? = null
                var matchedChannel: UpdateChannel? = null
                var lastChannelError: Throwable? = null

                // 1. 优先通过 GitHub Releases（直连优先 → 国内动态 Proxy 竞速 → jsDelivr 刷新镜像池）
                if (githubRepo != null) {
                    val prober = GitHubUpdateProber(
                        repo = githubRepo,
                        json = json,
                        fetchText = ::fetchAnonymousText,
                    )
                    val probeResult = prober.probeManifest(
                        cachedProxy = prefs.lastWorkingUpdateProxy(),
                        onProxySelected = { proxyPrefix -> prefs.setLastWorkingUpdateProxy(proxyPrefix) },
                    )
                    if (probeResult != null) {
                        manifest = probeResult.manifest
                        matchedChannel = UpdateChannel.GitHub(githubRepo, probeResult.route)
                        if (probeResult.discoveredProxies.isNotEmpty()) {
                            lastDiscoveredProxies = probeResult.discoveredProxies
                        }
                    } else {
                        lastChannelError = IllegalStateException("无法连接 GitHub 及国内加速镜像，请检查网络后重试")
                    }
                }

                // 2. 若 GitHub 与全部镜像均不可达，再回退到已配置的七牛云 S3 / 自定义静态源
                if (manifest == null) {
                    for (ch in fallbackChannels) {
                        try {
                            val req = buildGetRequest(ch, AppUpdatePolicy.MANIFEST_KEY)
                            val found = client.newCall(req).execute().use { resp ->
                                when (resp.code) {
                                    200 -> json.decodeFromString<AppReleaseManifest>(resp.body.string())
                                    404 -> null
                                    401, 403 -> throw IllegalStateException("七牛云鉴权失败（HTTP ${resp.code}），请核对同步配置")
                                    else -> throw IllegalStateException("检查更新失败（HTTP ${resp.code}）")
                                }
                            }
                            if (found != null) {
                                manifest = found
                                matchedChannel = ch
                                lastChannelError = null
                                break
                            }
                            lastChannelError = null
                        } catch (t: Throwable) {
                            if (t is CancellationException) throw t
                            lastChannelError = t
                        }
                    }
                }
                if (manifest == null && lastChannelError != null) {
                    throw lastChannelError
                }
                prefs.setLastUpdateCheckAt(now)
                prefs.setLastUpdateCheckDay(todayEpochDay)
                activeChannel = matchedChannel

                if (manifest == null) {
                    _latestAvailable.value = null
                    prefs.setCachedUpdateManifestJson(null)
                    if (manual && !isDownloadOrInstallActive()) _state.value = AppUpdateState.Idle
                    return@withContext AppUpdateCheckOutcome.UpToDate
                }
                if (!AppUpdatePolicy.isSafeApkKey(manifest.apkKey) || !AppUpdatePolicy.isValidSha256(manifest.sha256)) {
                    throw IllegalStateException("云端版本清单格式异常，已拒绝下载")
                }

                if (AppUpdatePolicy.hasUpdate(currentVersionCode, manifest)) {
                    _latestAvailable.value = manifest
                    prefs.setCachedUpdateManifestJson(json.encodeToString(manifest))
                    if (isDownloadOrInstallActive()) {
                        return@withContext AppUpdateCheckOutcome.UpdateAvailable(manifest)
                    }
                    val shouldShow = manual || AppUpdatePolicy.shouldPromptOnDailyCheck(
                        manifest = manifest,
                        currentVersionCode = currentVersionCode,
                        ignoredVersionCode = prefs.ignoredUpdateVersionCode(),
                        todayEpochDay = todayEpochDay,
                        lastPromptedEpochDay = prefs.lastUpdatePromptDay(),
                        lastPromptedVersionCode = prefs.lastUpdatePromptVersionCode(),
                    )
                    if (shouldShow) {
                        if (manual && prefs.ignoredUpdateVersionCode() == manifest.versionCode) {
                            prefs.setIgnoredUpdateVersionCode(0)
                        }
                        prefs.setLastUpdatePrompt(todayEpochDay, manifest.versionCode)
                        _state.value = AppUpdateState.Available(manifest)
                    } else if (manual) {
                        _state.value = AppUpdateState.Idle
                    }
                    AppUpdateCheckOutcome.UpdateAvailable(manifest)
                } else {
                    _latestAvailable.value = null
                    prefs.setCachedUpdateManifestJson(null)
                    if (manual && !isDownloadOrInstallActive()) _state.value = AppUpdateState.Idle
                    AppUpdateCheckOutcome.UpToDate
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                val msg = t.message ?: "网络异常，检查更新失败"
                if (manual && !isDownloadOrInstallActive()) _state.value = AppUpdateState.Idle
                AppUpdateCheckOutcome.Error(msg)
            }
        } finally {
            checkMutex.unlock()
        }
    }

    private class StaleApkNotFoundException : Exception()

    private val installGate by lazy {
        ApkInstallGate(
            updatesDir = File(context.cacheDir, "updates"),
            metadataReader = AndroidApkMetadataReader(context),
        )
    }

    private val downloadAttemptSeq = AtomicLong(0L)
    private val cancelledAttemptWatermark = AtomicLong(0L)

    private fun isAttemptCurrentAndUncancelled(attemptId: Long): Boolean =
        attemptId == downloadAttemptSeq.get() && attemptId > cancelledAttemptWatermark.get()

    private fun resolveDownloadCandidates(): List<UpdateChannel> = buildList {
        val current = activeChannel
        val githubRepo = configuredGithubRepo()
        val fallbacks = resolveFallbackChannels()

        when (current) {
            is UpdateChannel.GitHub -> {
                val routes = GitHubUpdatePolicy.buildDownloadRouteOrder(
                    preferred = current.route,
                    cachedProxy = prefs.lastWorkingUpdateProxy(),
                    extraProxies = lastDiscoveredProxies,
                )
                routes.forEach { add(UpdateChannel.GitHub(current.repo, it)) }
                addAll(fallbacks)
            }
            is UpdateChannel.S3, is UpdateChannel.PublicHttps -> {
                add(current)
                if (githubRepo != null) {
                    GitHubUpdatePolicy.buildDownloadRouteOrder(
                        preferred = null,
                        cachedProxy = prefs.lastWorkingUpdateProxy(),
                        extraProxies = lastDiscoveredProxies,
                    ).forEach { add(UpdateChannel.GitHub(githubRepo, it)) }
                }
                fallbacks.filter { it != current }.forEach { add(it) }
            }
            null -> {
                if (githubRepo != null) {
                    GitHubUpdatePolicy.buildDownloadRouteOrder(
                        preferred = null,
                        cachedProxy = prefs.lastWorkingUpdateProxy(),
                        extraProxies = lastDiscoveredProxies,
                    ).forEach { add(UpdateChannel.GitHub(githubRepo, it)) }
                }
                addAll(fallbacks)
            }
        }
    }

    suspend fun downloadAndVerify(manifest: AppReleaseManifest) = withContext(Dispatchers.IO) {
        val candidates = resolveDownloadCandidates()
        if (candidates.isEmpty()) {
            _state.value = AppUpdateState.Error("未找到可用的更新下载源", manifest)
            return@withContext
        }
        if (!AppUpdatePolicy.isSafeApkKey(manifest.apkKey) || !AppUpdatePolicy.isValidSha256(manifest.sha256)) {
            _state.value = AppUpdateState.Error("云端安装包校验信息无效", manifest)
            return@withContext
        }

        val myAttempt = downloadAttemptSeq.incrementAndGet()
        activeDownloadJob = coroutineContext[Job]
        try {
            val outcome = installGate.acquireVerifiedApk(manifest) { stagingApk ->
                var lastDownloadError: Throwable? = null
                var downloadedOk = false
                for (candidate in candidates) {
                    if (!isAttemptCurrentAndUncancelled(myAttempt)) throw CancellationException("下载已取消")
                    stagingApk.delete()
                    _state.value = AppUpdateState.Downloading(manifest, 0L, manifest.sizeBytes, candidate.displayLabel)
                    try {
                        val req = buildGetRequest(candidate, manifest.apkKey, manifest)
                        val call = client.newCall(req)
                        activeCall.set(call)
                        call.execute().use { resp ->
                            if (resp.code == 404) {
                                // 直连 GitHub 或私有 S3 返回 404 说明该版本包确已下线；第三方镜像 404 则切换下一镜像重试
                                if (candidate is UpdateChannel.GitHub && candidate.route is GitHubRoute.Proxy) {
                                    throw IOException("镜像未同步该安装包（HTTP 404）")
                                }
                                throw StaleApkNotFoundException()
                            }
                            if (!resp.isSuccessful) {
                                throw IOException("下载安装包失败（HTTP ${resp.code}）")
                            }
                            val body = resp.body
                            val total = body.contentLength().takeIf { it > 0L } ?: manifest.sizeBytes
                            var downloaded = 0L
                            var lastEmit = 0L
                            val buf = ByteArray(16 * 1024)

                            body.byteStream().use { ins ->
                                FileOutputStream(stagingApk).use { out ->
                                    while (true) {
                                        coroutineContext.ensureActive()
                                        if (!isAttemptCurrentAndUncancelled(myAttempt)) {
                                            throw CancellationException("下载已取消")
                                        }
                                        val n = ins.read(buf)
                                        if (n <= 0) break
                                        out.write(buf, 0, n)
                                        downloaded += n
                                        val now = System.currentTimeMillis()
                                        if (now - lastEmit >= 120L || (total > 0L && downloaded >= total)) {
                                            lastEmit = now
                                            if (isAttemptCurrentAndUncancelled(myAttempt)) {
                                                _state.value = AppUpdateState.Downloading(
                                                    manifest = manifest,
                                                    downloadedBytes = downloaded,
                                                    totalBytes = total,
                                                    routeLabel = candidate.displayLabel,
                                                )
                                            }
                                        }
                                    }
                                    out.flush()
                                }
                            }
                        }
                        if (candidate is UpdateChannel.GitHub && candidate.route is GitHubRoute.Proxy) {
                            val actualSha = runCatching { S3SigV4.sha256Hex(stagingApk) }.getOrDefault("")
                            if (!actualSha.equals(manifest.sha256.trim(), ignoreCase = true)) {
                                throw IOException("镜像返回安装包校验不匹配，切换下一线路")
                            }
                            prefs.setLastWorkingUpdateProxy(candidate.route.prefix)
                        }
                        activeChannel = candidate
                        downloadedOk = true
                        break
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: StaleApkNotFoundException) {
                        throw e
                    } catch (t: Throwable) {
                        stagingApk.delete()
                        lastDownloadError = t
                    }
                }
                if (!downloadedOk) {
                    throw lastDownloadError ?: IOException("下载失败，请检查网络后重试")
                }
            }
            coroutineContext.ensureActive()
            if (!isAttemptCurrentAndUncancelled(myAttempt)) {
                _state.value = AppUpdateState.Idle
                return@withContext
            }
            when (outcome) {
                is ApkGateOutcome.Ready -> _state.value = AppUpdateState.ReadyToInstall(manifest, outcome.apkFile)
                is ApkGateOutcome.Rejected -> _state.value = AppUpdateState.Error(outcome.message, manifest)
            }
        } catch (_: StaleApkNotFoundException) {
            if (!isAttemptCurrentAndUncancelled(myAttempt)) {
                _state.value = AppUpdateState.Idle
                return@withContext
            }
            _state.value = AppUpdateState.Idle
            val refreshed = checkForUpdate(manual = true)
            if (refreshed !is AppUpdateCheckOutcome.UpdateAvailable && isAttemptCurrentAndUncancelled(myAttempt)) {
                _state.value = AppUpdateState.Error("该版本安装包已过期清理，请稍后重新检查更新", manifest)
            }
        } catch (t: CancellationException) {
            _state.value = AppUpdateState.Idle
            throw t
        } catch (t: Throwable) {
            if (isAttemptCurrentAndUncancelled(myAttempt)) {
                _state.value = AppUpdateState.Error(t.message ?: "下载失败，请检查网络后重试", manifest)
            } else {
                _state.value = AppUpdateState.Idle
            }
        } finally {
            if (activeDownloadJob == coroutineContext[Job]) {
                activeCall.set(null)
                activeDownloadJob = null
            }
        }
    }

    fun cancelDownload() {
        cancelledAttemptWatermark.set(downloadAttemptSeq.get())
        activeCall.getAndSet(null)?.cancel()
        activeDownloadJob?.cancel()
        _state.value = AppUpdateState.Idle
    }

    fun ignoreVersion(versionCode: Int) {
        prefs.setIgnoredUpdateVersionCode(versionCode)
        _state.value = AppUpdateState.Idle
    }

    fun dismissDialog() {
        if (_state.value !is AppUpdateState.Downloading) {
            _state.value = AppUpdateState.Idle
        }
    }

    companion object {
        fun canInstallPackages(context: Context): Boolean =
            context.packageManager.canRequestPackageInstalls()

        fun buildUnknownSourcesSettingsIntent(context: Context): Intent =
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun buildInstallApkIntent(context: Context, apkFile: File): Intent {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )
            return Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }
}
