package com.family.babygrowth.data.update

import androidx.core.net.toUri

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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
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
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.PublicKey
import java.security.cert.CertificateFactory
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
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
    val manifestSignature: String = "",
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
        val speedBytesPerSec: Long = 0L,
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

/** 已在后台下载并通过全部完整性/签名校验的待安装更新 */
data class ReadyAppUpdate(
    val manifest: AppReleaseManifest,
    val apkFile: File,
) {
    fun matches(other: AppReleaseManifest): Boolean =
        manifest.artifactKey() == other.artifactKey()
}

internal fun AppReleaseManifest.artifactKey(): String =
    "${versionCode}:${apkKey.trim()}:${sha256.trim().lowercase()}"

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

    fun readInstalledSigningPublicKeys(): List<PublicKey> = runCatching {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
        }
        val signers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        } ?: return emptyList()
        val cf = CertificateFactory.getInstance("X.509")
        signers.mapNotNull { sig ->
            runCatching {
                cf.generateCertificate(ByteArrayInputStream(sig.toByteArray())).publicKey
            }.getOrNull()
        }
    }.getOrDefault(emptyList())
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

    internal fun targetApkFile(manifest: AppReleaseManifest): File? {
        val rawName = manifest.apkKey.substringAfterLast('/')
        if (rawName.isBlank()) return null
        val base = rawName.removeSuffix(".apk")
        val shortSha = manifest.sha256.trim().lowercase().take(12)
        val fileName = if (shortSha.isNotEmpty()) "${base}_v${manifest.versionCode}_${shortSha}.apk" else rawName
        return File(updatesDir, fileName)
    }

    /**
     * 仅校验本地缓存目录中是否已存在完整且签名匹配的 APK（不触发网络下载）。
     * 若文件存在但哈希或签名不匹配，立即删除并返回 null。
     * 当 [cleanupOthers] 为 true 时，在同一互斥锁内清理其余过期 APK，避免与并发下载产生竞态。
     */
    suspend fun findVerifiedCachedApk(
        manifest: AppReleaseManifest,
        cleanupOthers: Boolean = false,
    ): File? = gateMutex.withLock {
        val targetApk = targetApkFile(manifest) ?: return@withLock null
        currentCoroutineContext().ensureActive()
        if (!targetApk.exists() || !targetApk.isFile) return@withLock null
        val cachedSha = runCatching { S3SigV4.sha256Hex(targetApk) }.getOrDefault("")
        currentCoroutineContext().ensureActive()
        if (!cachedSha.equals(manifest.sha256.trim(), ignoreCase = true)) {
            targetApk.delete()
            return@withLock null
        }
        val identity = verifyArchiveIdentity(targetApk, manifest)
        currentCoroutineContext().ensureActive()
        when (identity) {
            ApkVerificationResult.Verified -> {
                if (cleanupOthers && updatesDir.exists() && updatesDir.isDirectory) {
                    updatesDir.listFiles()?.forEach { f ->
                        if (f.isFile && f.name.endsWith(".apk", ignoreCase = true) && f.name != targetApk.name) {
                            f.delete()
                        }
                    }
                }
                targetApk
            }
            is ApkVerificationResult.Rejected -> {
                targetApk.delete()
                null
            }
        }
    }

    /** 清理已过期或无用的缓存 APK（保留指定文件名） */
    suspend fun cleanupOtherApks(keepFileName: String? = null) = gateMutex.withLock {
        if (!updatesDir.exists() || !updatesDir.isDirectory) return@withLock
        updatesDir.listFiles()?.forEach { f ->
            if (f.isFile && f.name.endsWith(".apk", ignoreCase = true) && f.name != keepFileName) {
                f.delete()
            }
        }
    }

    suspend fun acquireVerifiedApk(
        manifest: AppReleaseManifest,
        downloadToStaging: suspend (stagingApk: File) -> Unit,
    ): ApkGateOutcome = gateMutex.withLock {
        updatesDir.mkdirs()
        val targetApk = targetApkFile(manifest)
            ?: return@withLock ApkGateOutcome.Rejected(
                ApkVerificationFailureKind.UNREADABLE_ARCHIVE,
                "云端安装包文件名无效",
            )
        val fileName = targetApk.name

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
    const val DEFAULT_AUTO_CHECK_INTERVAL_MS = 24L * 3600_000L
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

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return ""
        return if (bytesPerSec < 1024L * 1024L) {
            "${(bytesPerSec / 1024.0).toInt().coerceAtLeast(1)} KB/s"
        } else {
            "%.1f MB/s".format(java.util.Locale.US, bytesPerSec / (1024.0 * 1024.0))
        }
    }
}

class AppUpdateManager(
    private val context: Context,
    private val prefs: AppPrefs,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val metadataReader by lazy { AndroidApkMetadataReader(context) }
    private val trustedPublicKeys: List<PublicKey> by lazy { metadataReader.readInstalledSigningPublicKeys() }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(3, TimeUnit.MINUTES)
        .followSslRedirects(false)
        .build()

    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    private val _latestAvailable = MutableStateFlow<AppReleaseManifest?>(loadCachedAvailableManifest())
    val latestAvailable: StateFlow<AppReleaseManifest?> = _latestAvailable.asStateFlow()

    private val _readyUpdate = MutableStateFlow<ReadyAppUpdate?>(null)
    val readyUpdate: StateFlow<ReadyAppUpdate?> = _readyUpdate.asStateFlow()

    private val checkMutex = Mutex()
    private val stateLock = Any()
    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeAutoUpdateJob = AtomicReference<Job?>(null)
    private val activeCall = AtomicReference<Call?>(null)
    @Volatile
    private var activeDownloadJob: Job? = null
    @Volatile
    private var activeRoute: GitHubRoute? = null
    @Volatile
    private var lastDiscoveredProxies: List<String> = emptyList()
    @Volatile
    private var lastAutoCheckFailedAtMs: Long = 0L

    private fun verifySignedManifest(manifest: AppReleaseManifest): Boolean {
        if (trustedPublicKeys.isEmpty()) return false
        return ManifestSignatureVerifier.verify(manifest, trustedPublicKeys)
    }

    private fun loadCachedAvailableManifest(currentVersionCode: Int = BuildConfig.VERSION_CODE): AppReleaseManifest? {
        val raw = prefs.cachedUpdateManifestJson()
        if (raw.isBlank()) return null
        val m = runCatching { json.decodeFromString<AppReleaseManifest>(raw) }.getOrNull() ?: return null
        if (!AppUpdatePolicy.isSafeApkKey(m.apkKey) || !AppUpdatePolicy.isValidSha256(m.sha256)) return null
        if (!verifySignedManifest(m)) return null
        if (m.versionCode == prefs.ignoredUpdateVersionCode()) return null
        return m.takeIf { AppUpdatePolicy.hasUpdate(currentVersionCode, it) }
    }

    private fun configuredGithubRepo(): String? =
        BuildConfig.UPDATE_GITHUB_REPO.trim().takeIf(GitHubUpdatePolicy::isValidRepoSlug)

    private fun createProber(repo: String): GitHubUpdateProber =
        GitHubUpdateProber(
            repo = repo,
            builtInProxies = ProxySpeedRanking.rankProxies(
                builtInProxies = GitHubUpdatePolicy.BUILT_IN_PROXIES,
                stats = prefs.updateProxySpeedStats(),
            ),
            json = json,
            verifyManifest = ::verifySignedManifest,
            fetchText = ::fetchAnonymousText,
        )

    private fun recordProxySuccess(prefix: String, measuredSpeedBps: Long, myAttempt: Long) {
        synchronized(stateLock) {
            if (!isAttemptCurrentAndUncancelled(myAttempt)) return
            val now = System.currentTimeMillis()
            val updated = ProxySpeedRanking.recordSuccess(
                existing = prefs.updateProxySpeedStats(),
                rawPrefix = prefix,
                measuredSpeedBps = measuredSpeedBps,
                nowMs = now,
            )
            prefs.setUpdateProxySpeedStats(updated)
            if (measuredSpeedBps >= GitHubUpdatePolicy.MIN_ACCEPTABLE_SPEED_BPS) {
                prefs.setLastWorkingUpdateProxy(prefix)
            }
        }
    }

    private fun recordProxyLowSpeed(prefix: String, measuredSpeedBps: Long, myAttempt: Long) {
        synchronized(stateLock) {
            if (!isAttemptCurrentAndUncancelled(myAttempt)) return
            val now = System.currentTimeMillis()
            val updated = ProxySpeedRanking.recordLowSpeed(
                existing = prefs.updateProxySpeedStats(),
                rawPrefix = prefix,
                measuredSpeedBps = measuredSpeedBps,
                nowMs = now,
            )
            prefs.setUpdateProxySpeedStats(updated)
            if (prefs.lastWorkingUpdateProxy() == prefix) {
                prefs.setLastWorkingUpdateProxy(null)
            }
        }
    }

    private fun recordProxyFailure(prefix: String, myAttempt: Long) {
        synchronized(stateLock) {
            if (!isAttemptCurrentAndUncancelled(myAttempt)) return
            val now = System.currentTimeMillis()
            val updated = ProxySpeedRanking.recordFailure(
                existing = prefs.updateProxySpeedStats(),
                rawPrefix = prefix,
                nowMs = now,
            )
            prefs.setUpdateProxySpeedStats(updated)
            if (prefs.lastWorkingUpdateProxy() == prefix) {
                prefs.setLastWorkingUpdateProxy(null)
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
                            if (resp.code != 200) {
                                if (cont.isActive) cont.resumeWithException(GitHubHttpStatusException(resp.code))
                                return
                            }
                            val text = readBoundedUtf8(resp.body.byteStream(), GitHubUpdatePolicy.MAX_MANIFEST_BYTES)
                            if (cont.isActive) cont.resume(text)
                        }
                    } catch (t: Throwable) {
                        if (cont.isActive) cont.resumeWithException(t)
                    }
                }
            })
        }
    }

    private fun readBoundedUtf8(input: java.io.InputStream, maxBytes: Int): String? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var total = 0
        input.use { ins ->
            while (true) {
                val n = ins.read(buf)
                if (n <= 0) break
                total += n
                if (total > maxBytes) return null
                out.write(buf, 0, n)
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private val readyCacheMutex = Mutex()
    private val silentRetryDeadlines = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun isDownloadOrInstallActive(): Boolean =
        _state.value is AppUpdateState.Downloading || _state.value is AppUpdateState.ReadyToInstall

    /** 启动时快速恢复已下载并通过校验的本地缓存更新，同时在同一互斥锁下清理已过期旧包 */
    suspend fun restoreReadyUpdateFromCache(
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
    ): ReadyAppUpdate? = withContext(Dispatchers.IO) {
        readyCacheMutex.withLock {
            // 若当前已有下载进行中，绝不清理或覆盖其缓存目录，直接返回当前状态
            if (synchronized(stateLock) { activeDownloadJob?.isActive == true }) {
                return@withLock _readyUpdate.value
            }
            val cached = _latestAvailable.value ?: loadCachedAvailableManifest(currentVersionCode)?.also {
                _latestAvailable.value = it
            }
            if (cached == null || !AppUpdatePolicy.hasUpdate(currentVersionCode, cached)) {
                _readyUpdate.value = null
                if (!isDownloadOrInstallActive()) {
                    installGate.cleanupOtherApks(keepFileName = null)
                }
                return@withLock null
            }
            if (cached.versionCode == prefs.ignoredUpdateVersionCode()) {
                _readyUpdate.value = null
                return@withLock null
            }
            val verifiedFile = installGate.findVerifiedCachedApk(cached, cleanupOthers = !isDownloadOrInstallActive())
            if (verifiedFile != null) {
                val ready = ReadyAppUpdate(cached, verifiedFile)
                _readyUpdate.value = ready
                ready
            } else {
                _readyUpdate.value = null
                null
            }
        }
    }

    /**
     * 在进程级作用域触发后台静默检查与预下载，避免 Activity 重建（旋屏、切深浅色、同步配置变更）打断下载。
     * 已有后台检查/下载进行中时自动去重忽略。
     */
    fun triggerBackgroundAutoUpdate(
        delayMs: Long = 0L,
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
    ) {
        val current = activeAutoUpdateJob.get()
        if (current != null && current.isActive) return
        val job = managerScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            if (delayMs > 0L) delay(delayMs)
            runCatching { checkAndAutoDownloadInBackground(currentVersionCode) }
                .onFailure { if (it is CancellationException) throw it }
        }
        if (!activeAutoUpdateJob.compareAndSet(current, job)) {
            job.cancel()
            return
        }
        job.invokeOnCompletion { activeAutoUpdateJob.compareAndSet(job, null) }
        job.start()
    }

    /** 在进程级作用域发起交互式下载，确保旋转屏幕或切深浅色不中断正在进行的手动更新下载 */
    fun startDownload(manifest: AppReleaseManifest) {
        managerScope.launch {
            runCatching { downloadAndVerify(manifest, silent = false) }
                .onFailure { if (it is CancellationException) throw it }
        }
    }

    /**
     * 后台静默检查并自动下载新版本（不弹打断对话框）：
     * 下载并校验完成后通过 readyUpdate 通知首页在数据同步旁展示「安装 vX.Y」提示。
     */
    suspend fun checkAndAutoDownloadInBackground(
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
    ) = withContext(Dispatchers.IO) {
        val cachedReady = restoreReadyUpdateFromCache(currentVersionCode)
        val outcome = checkForUpdate(manual = false, currentVersionCode = currentVersionCode)
        if (outcome is AppUpdateCheckOutcome.UpdateAvailable) {
            val manifest = outcome.manifest
            if (manifest.versionCode == prefs.ignoredUpdateVersionCode()) return@withContext
            val alreadyReady = cachedReady != null &&
                cachedReady.matches(manifest) &&
                cachedReady.apkFile.exists()
            if (alreadyReady) return@withContext
            val retryDeadline = silentRetryDeadlines[manifest.artifactKey()] ?: 0L
            if (System.currentTimeMillis() < retryDeadline) return@withContext
            downloadAndVerify(manifest, silent = true)
        }
    }

    /**
     * 统一安装入口（首页一键安装与权限返回均走此方法）：
     * - 校验目标文件与当前清单（versionCode + apkKey + sha256 + 签名）仍完全匹配；
     * - 校验通过则按需更新 ReadyToInstall 状态并返回已验证的 APK 文件；
     * - 若缓存已缺失或与清单不符，自动清理就绪提示并切入交互式重新下载。
     */
    suspend fun prepareReadyInstall(
        ready: ReadyAppUpdate,
        showDialogIfReady: Boolean,
    ): File? = withContext(Dispatchers.IO) {
        val verified = readyCacheMutex.withLock {
            installGate.findVerifiedCachedApk(ready.manifest, cleanupOthers = false)
        }
        if (verified != null) {
            val freshReady = ReadyAppUpdate(ready.manifest, verified)
            synchronized(stateLock) {
                _readyUpdate.value = freshReady
                if (showDialogIfReady) {
                    _state.value = AppUpdateState.ReadyToInstall(ready.manifest, verified)
                }
            }
            verified
        } else {
            synchronized(stateLock) {
                if (_readyUpdate.value?.matches(ready.manifest) == true) {
                    _readyUpdate.value = null
                }
            }
            downloadAndVerify(ready.manifest, silent = false)
            null
        }
    }

    /** 打开已就绪安装对话框（无安装权限引导或安装器调起失败兜底时使用） */
    suspend fun presentReadyInstall(ready: ReadyAppUpdate) {
        prepareReadyInstall(ready = ready, showDialogIfReady = true)
    }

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
            val recentlyFailedAuto = !manual &&
                lastAutoCheckFailedAtMs > 0L &&
                now - lastAutoCheckFailedAtMs < AUTO_CHECK_FAILURE_BACKOFF_MS
            val shouldQueryNetwork = manual ||
                (!recentlyFailedAuto && AppUpdatePolicy.shouldAutoCheck(now, prefs.lastUpdateCheckAt()))

            if (!shouldQueryNetwork) {
                val cached = _latestAvailable.value ?: loadCachedAvailableManifest(currentVersionCode)?.also {
                    _latestAvailable.value = it
                }
                if (cached != null && cached.versionCode != prefs.ignoredUpdateVersionCode()) {
                    return@withContext AppUpdateCheckOutcome.UpdateAvailable(cached)
                }
                return@withContext AppUpdateCheckOutcome.UpToDate
            }

            val githubRepo = configuredGithubRepo()
                ?: return@withContext AppUpdateCheckOutcome.NotConfigured
            if (manual && !isDownloadOrInstallActive()) _state.value = AppUpdateState.Checking

            try {
                val highestVerified = prefs.highestVerifiedUpdateVersionCode()
                val minAllowedVersion = maxOf(currentVersionCode, highestVerified)
                val prober = createProber(githubRepo)
                val probeOutcome = prober.probeManifestDetailed(
                    cachedProxy = prefs.lastWorkingUpdateProxy(),
                    minAllowedVersionCode = minAllowedVersion,
                    onProxySelected = { proxyPrefix -> prefs.setLastWorkingUpdateProxy(proxyPrefix) },
                )
                val probeResult = when (probeOutcome) {
                    is GitHubProbeOutcome.Found -> probeOutcome.result
                    is GitHubProbeOutcome.VerifiedBelowFloor -> {
                        // 远端验签通过但版本低于本机（例如安装了尚未发 Release 的高版本测试包）：
                        // 若此前未验证过高于本机的正式版本，按“已是最新”处理而非误报无法联网；
                        // 若此前已验证过更高正式版本，说明当前可达镜像缓存陈旧，拒绝覆盖已缓存更新。
                        if (highestVerified <= currentVersionCode && probeOutcome.result.manifest.versionCode <= currentVersionCode) {
                            (probeOutcome.result.route as? GitHubRoute.Proxy)?.let { proxy ->
                                prefs.setLastWorkingUpdateProxy(proxy.prefix)
                            }
                            probeOutcome.result
                        } else {
                            throw IllegalStateException("加速镜像缓存尚未同步最新版本，请稍后重试")
                        }
                    }
                    GitHubProbeOutcome.SignatureMismatch ->
                        throw IllegalStateException("已连接更新源，但当前安装包签名与官方发布源不一致，无法验证更新")
                    is GitHubProbeOutcome.Unreachable -> {
                        val detail = probeOutcome.diagnosticSummary.takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
                        throw IllegalStateException("无法连接 GitHub 及国内加速镜像，请检查网络后重试$detail")
                    }
                }

                val manifest = probeResult.manifest
                lastAutoCheckFailedAtMs = 0L
                prefs.setLastUpdateCheckAt(now)
                prefs.setLastUpdateCheckDay(todayEpochDay)
                prefs.setHighestVerifiedUpdateVersionCode(manifest.versionCode)
                activeRoute = probeResult.route
                if (probeResult.discoveredProxies.isNotEmpty()) {
                    lastDiscoveredProxies = probeResult.discoveredProxies
                }

                if (AppUpdatePolicy.hasUpdate(currentVersionCode, manifest)) {
                    val isIgnored = !manual && manifest.versionCode == prefs.ignoredUpdateVersionCode()
                    _latestAvailable.value = if (isIgnored) null else manifest
                    prefs.setCachedUpdateManifestJson(json.encodeToString(manifest))
                    if (isDownloadOrInstallActive()) {
                        return@withContext AppUpdateCheckOutcome.UpdateAvailable(manifest)
                    }
                    if (manual) {
                        if (prefs.ignoredUpdateVersionCode() == manifest.versionCode) {
                            prefs.setIgnoredUpdateVersionCode(0)
                        }
                        prefs.setLastUpdatePrompt(todayEpochDay, manifest.versionCode)
                        val existingReady = _readyUpdate.value
                        if (existingReady != null &&
                            existingReady.matches(manifest) &&
                            existingReady.apkFile.exists()
                        ) {
                            _state.value = AppUpdateState.ReadyToInstall(manifest, existingReady.apkFile)
                        } else {
                            if (existingReady != null && !existingReady.matches(manifest)) {
                                _readyUpdate.value = null
                            }
                            _state.value = AppUpdateState.Available(manifest)
                        }
                    }
                    AppUpdateCheckOutcome.UpdateAvailable(manifest)
                } else {
                    _latestAvailable.value = null
                    _readyUpdate.value = null
                    prefs.setCachedUpdateManifestJson(null)
                    if (manual && _state.value is AppUpdateState.Checking) _state.value = AppUpdateState.Idle
                    AppUpdateCheckOutcome.UpToDate
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (!manual) {
                    lastAutoCheckFailedAtMs = System.currentTimeMillis()
                }
                val msg = t.message ?: "网络异常，检查更新失败"
                if (manual && _state.value is AppUpdateState.Checking) _state.value = AppUpdateState.Idle
                AppUpdateCheckOutcome.Error(msg)
            }
        } finally {
            if (manual && _state.value is AppUpdateState.Checking) {
                _state.value = AppUpdateState.Idle
            }
            checkMutex.unlock()
        }
    }

    private val installGate by lazy {
        ApkInstallGate(
            updatesDir = File(context.cacheDir, "updates"),
            metadataReader = metadataReader,
        )
    }

    private val downloadAttemptSeq = AtomicLong(0L)
    private val cancelledAttemptWatermark = AtomicLong(0L)

    private fun isAttemptCurrentAndUncancelled(attemptId: Long): Boolean =
        attemptId == downloadAttemptSeq.get() && attemptId > cancelledAttemptWatermark.get()

    private class LowSpeedRouteException(
        val measuredSpeedBps: Long,
        val bytesReceived: Long = 0L,
        val transferElapsedMs: Long = 0L,
        cause: Throwable? = null,
    ) : IOException("当前线路持续 3 秒低于 100 KB/s，自动切换下一加速线路", cause) {
        val observedThroughputBps: Long
            get() = if (bytesReceived > 0L && transferElapsedMs > 0L) {
                (bytesReceived * 1_000L) / transferElapsedMs
            } else {
                measuredSpeedBps.coerceAtLeast(0L)
            }
    }

    private fun monotonicNowMs(): Long = System.nanoTime() / 1_000_000L

    private suspend fun tryDownloadRoute(
        repo: String,
        route: GitHubRoute,
        manifest: AppReleaseManifest,
        stagingApk: File,
        myAttempt: Long,
        enforceMinSpeed: Boolean,
        silent: Boolean,
    ): Long {
        if (!isAttemptCurrentAndUncancelled(myAttempt)) throw CancellationException("下载已取消")
        stagingApk.delete()
        if (!silent) {
            synchronized(stateLock) {
                if (isAttemptCurrentAndUncancelled(myAttempt)) {
                    _state.value = AppUpdateState.Downloading(manifest, 0L, manifest.sizeBytes, route.label, 0L)
                }
            }
        }
        val url = route.buildUrl(GitHubUpdatePolicy.apkUrl(repo, manifest))
        val req = Request.Builder().url(url).get().build()
        val routeClient = if (enforceMinSpeed) {
            client.newBuilder()
                .connectTimeout(GitHubUpdatePolicy.FAST_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .callTimeout(0, TimeUnit.MILLISECONDS)
                .build()
        } else {
            client.newBuilder()
                .callTimeout(0, TimeUnit.MILLISECONDS)
                .build()
        }
        val call = routeClient.newCall(req)
        activeCall.set(call)
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }

        val requestStartMs = monotonicNowMs()
        val headersReceived = AtomicBoolean(false)
        val streamStartMs = AtomicLong(0L)
        val transferEndMs = AtomicLong(0L)
        val totalBytesAtomic = AtomicLong(manifest.sizeBytes)
        val downloadedAtomic = AtomicLong(0L)
        val currentSpeedAtomic = AtomicLong(0L)
        val abortedForSlowSpeed = AtomicBoolean(false)
        val abortedForHeaderTimeout = AtomicBoolean(false)

        try {
            coroutineScope {
                val watchdogJob = if (enforceMinSpeed) {
                    launch {
                        val samples = ArrayDeque<Pair<Long, Long>>()
                        val lowSpeedTracker = SustainedLowSpeedTracker()
                        while (true) {
                            delay(500L)
                            if (!isAttemptCurrentAndUncancelled(myAttempt)) break
                            val now = monotonicNowMs()
                            if (!headersReceived.get()) {
                                if (now - requestStartMs > GitHubUpdatePolicy.HEADER_DEADLINE_MS) {
                                    abortedForHeaderTimeout.set(true)
                                    call.cancel()
                                    break
                                }
                            } else {
                                val sStart = streamStartMs.get()
                                if (samples.isEmpty()) {
                                    samples.addLast(sStart to 0L)
                                }
                                val curBytes = downloadedAtomic.get()
                                samples.addLast(now to curBytes)
                                val pruneBefore = now - (GitHubUpdatePolicy.SPEED_WINDOW_MS + 2_000L)
                                while (samples.size > 2 && samples.first().first < pruneBefore) {
                                    samples.removeFirst()
                                }
                                val elapsed = (now - sStart).coerceAtLeast(0L)
                                val windowSpeed = DownloadSpeedEvaluator.evaluateWindowSpeedBps(samples, now)
                                val speedBps = windowSpeed ?: 0L
                                currentSpeedAtomic.set(speedBps)
                                if (!silent) {
                                    synchronized(stateLock) {
                                        if (isAttemptCurrentAndUncancelled(myAttempt)) {
                                            _state.value = AppUpdateState.Downloading(
                                                manifest = manifest,
                                                downloadedBytes = downloadedAtomic.get(),
                                                totalBytes = totalBytesAtomic.get(),
                                                routeLabel = route.label,
                                                speedBytesPerSec = speedBps,
                                            )
                                        }
                                    }
                                }
                                val fullWindowSpeed = if (elapsed >= GitHubUpdatePolicy.SPEED_WINDOW_MS) windowSpeed else null
                                if (lowSpeedTracker.onSample(
                                        elapsedSinceStreamStartMs = elapsed,
                                        windowSpeedBps = fullWindowSpeed,
                                        nowMs = now,
                                    )
                                ) {
                                    abortedForSlowSpeed.set(true)
                                    call.cancel()
                                    break
                                }
                            }
                        }
                    }
                } else {
                    null
                }

                try {
                    val resp = suspendCancellableCoroutine<Response> { cont ->
                        cont.invokeOnCancellation { call.cancel() }
                        call.enqueue(object : Callback {
                            override fun onFailure(call: Call, e: IOException) {
                                if (cont.isActive) cont.resumeWithException(e)
                            }

                            override fun onResponse(call: Call, response: Response) {
                                if (cont.isActive) {
                                    streamStartMs.compareAndSet(0L, monotonicNowMs())
                                    headersReceived.set(true)
                                    cont.resume(response) { _, res, _ -> res.close() }
                                } else {
                                    response.close()
                                }
                            }
                        })
                    }
                    resp.use { response ->
                        if (!response.isSuccessful) {
                            throw IOException("下载安装包失败（HTTP ${response.code}）")
                        }
                        val body = response.body
                        val declaredLen = body.contentLength()
                        if (declaredLen > GitHubUpdatePolicy.MAX_APK_BYTES) {
                            throw IOException("安装包体积异常，已拒绝下载")
                        }
                        val total = declaredLen.takeIf { it > 0L } ?: manifest.sizeBytes
                        totalBytesAtomic.set(total)
                        streamStartMs.compareAndSet(0L, monotonicNowMs())
                        headersReceived.set(true)

                        var downloaded = 0L
                        var lastEmit = 0L
                        val buf = ByteArray(16 * 1024)

                        body.byteStream().use { ins ->
                            FileOutputStream(stagingApk).use { out ->
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    if (!isAttemptCurrentAndUncancelled(myAttempt)) {
                                        throw CancellationException("下载已取消")
                                    }
                                    val n = ins.read(buf)
                                    if (n <= 0) break
                                    downloaded += n
                                    downloadedAtomic.set(downloaded)
                                    if (downloaded > GitHubUpdatePolicy.MAX_APK_BYTES) {
                                        throw IOException("安装包体积超出安全上限，已中止下载")
                                    }
                                    out.write(buf, 0, n)
                                    val now = monotonicNowMs()
                                    if (now - lastEmit >= 120L || (total > 0L && downloaded >= total)) {
                                        lastEmit = now
                                        val speedBps = if (enforceMinSpeed) {
                                            currentSpeedAtomic.get()
                                        } else {
                                            val elapsed = (now - streamStartMs.get()).coerceAtLeast(1L)
                                            if (elapsed >= 1_000L) (downloaded * 1_000L) / elapsed else 0L
                                        }
                                        if (!silent) {
                                            synchronized(stateLock) {
                                                if (isAttemptCurrentAndUncancelled(myAttempt)) {
                                                    _state.value = AppUpdateState.Downloading(
                                                        manifest = manifest,
                                                        downloadedBytes = downloaded,
                                                        totalBytes = total,
                                                        routeLabel = route.label,
                                                        speedBytesPerSec = speedBps,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                out.flush()
                                transferEndMs.set(monotonicNowMs())
                            }
                        }
                    }
                } catch (e: IOException) {
                    if (!isAttemptCurrentAndUncancelled(myAttempt)) {
                        throw CancellationException("下载已取消")
                    }
                    if (abortedForHeaderTimeout.get()) {
                        throw IOException("当前线路响应超时，自动切换下一加速线路", e)
                    }
                    if (abortedForSlowSpeed.get()) {
                        val elapsed = if (headersReceived.get()) {
                            (monotonicNowMs() - streamStartMs.get()).coerceAtLeast(1L)
                        } else {
                            0L
                        }
                        throw LowSpeedRouteException(
                            measuredSpeedBps = currentSpeedAtomic.get(),
                            bytesReceived = downloadedAtomic.get(),
                            transferElapsedMs = elapsed,
                            cause = e,
                        )
                    }
                    throw e
                } finally {
                    watchdogJob?.cancel()
                }
            }

            currentCoroutineContext().ensureActive()
            if (!isAttemptCurrentAndUncancelled(myAttempt)) {
                throw CancellationException("下载已取消")
            }
            val actualSha = runCatching { S3SigV4.sha256Hex(stagingApk) }.getOrDefault("")
            currentCoroutineContext().ensureActive()
            if (!isAttemptCurrentAndUncancelled(myAttempt)) {
                throw CancellationException("下载已取消")
            }
            if (!actualSha.equals(manifest.sha256.trim(), ignoreCase = true)) {
                throw IOException("当前线路返回安装包校验不匹配，切换下一线路")
            }
            val totalDownloaded = downloadedAtomic.get()
            val endMs = transferEndMs.get().takeIf { it > 0L } ?: monotonicNowMs()
            val elapsedMs = if (headersReceived.get()) (endMs - streamStartMs.get()).coerceAtLeast(1L) else 1L
            return if (totalDownloaded > 0L) {
                (totalDownloaded * 1_000L) / elapsedMs
            } else {
                currentSpeedAtomic.get()
            }
        } finally {
            cancelHandle?.dispose()
            activeCall.compareAndSet(call, null)
        }
    }

    suspend fun downloadAndVerify(
        manifest: AppReleaseManifest,
        silent: Boolean = false,
    ) = withContext(Dispatchers.IO) {
        val githubRepo = configuredGithubRepo()
        if (githubRepo == null) {
            if (!silent) _state.value = AppUpdateState.Error("未找到可用的 GitHub 更新源", manifest)
            return@withContext
        }
        if (!AppUpdatePolicy.isSafeApkKey(manifest.apkKey) || !AppUpdatePolicy.isValidSha256(manifest.sha256)) {
            if (!silent) _state.value = AppUpdateState.Error("云端安装包校验信息无效", manifest)
            return@withContext
        }
        if (!silent) {
            silentRetryDeadlines.remove(manifest.artifactKey())
        }
        val myAttempt: Long
        val priorJobToJoin: Job?
        synchronized(stateLock) {
            if (silent && (isDownloadOrInstallActive() || activeDownloadJob?.isActive == true)) {
                return@withContext
            }
            priorJobToJoin = if (!silent && activeDownloadJob?.isActive == true) {
                cancelledAttemptWatermark.set(downloadAttemptSeq.get())
                activeCall.getAndSet(null)?.cancel()
                activeDownloadJob?.also { it.cancel() }
            } else {
                null
            }
            myAttempt = downloadAttemptSeq.incrementAndGet()
            activeDownloadJob = coroutineContext[Job]
        }
        priorJobToJoin?.join()
        try {
            val outcome = installGate.acquireVerifiedApk(manifest) { stagingApk ->
                val proxyRoutes = GitHubUpdatePolicy.buildDownloadRouteOrder(
                    preferred = activeRoute,
                    cachedProxy = prefs.lastWorkingUpdateProxy(),
                    extraProxies = lastDiscoveredProxies,
                    speedStats = prefs.updateProxySpeedStats(),
                ).filterIsInstance<GitHubRoute.Proxy>()
                var lastDownloadError: Throwable? = null
                var downloadedOk = false
                var bestSlowProxy: Pair<GitHubRoute.Proxy, Long>? = null
                val triedProxyPrefixes = LinkedHashSet<String>()

                fun recordSlowProxy(route: GitHubRoute.Proxy, e: LowSpeedRouteException) {
                    val observedBps = e.observedThroughputBps
                    if ((e.bytesReceived > 0L || observedBps > 0L) &&
                        (bestSlowProxy == null || observedBps > bestSlowProxy!!.second)
                    ) {
                        bestSlowProxy = route to observedBps
                    }
                }

                // 1. 按实测速度排名依次尝试全部已知 Proxy（开启持续 3s < 100 KB/s 低速自动切换监控）
                for (route in proxyRoutes) {
                    triedProxyPrefixes.add(route.prefix)
                    try {
                        val measuredBps = tryDownloadRoute(
                            githubRepo,
                            route,
                            manifest,
                            stagingApk,
                            myAttempt,
                            enforceMinSpeed = true,
                            silent = silent,
                        )
                        activeRoute = route
                        recordProxySuccess(route.prefix, measuredBps, myAttempt)
                        downloadedOk = true
                        break
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: LowSpeedRouteException) {
                        stagingApk.delete()
                        recordSlowProxy(route, e)
                        val observedBps = e.observedThroughputBps
                        if (e.bytesReceived > 0L || observedBps > 0L) {
                            recordProxyLowSpeed(route.prefix, observedBps, myAttempt)
                        } else {
                            recordProxyFailure(route.prefix, myAttempt)
                        }
                        lastDownloadError = e
                    } catch (t: Throwable) {
                        stagingApk.delete()
                        recordProxyFailure(route.prefix, myAttempt)
                        lastDownloadError = t
                    }
                }

                // 2. 已知 Proxy 全失败或速度过慢时，通过 jsDelivr 刷新一次远端镜像表并尝试新增 Proxy
                if (!downloadedOk && isAttemptCurrentAndUncancelled(myAttempt)) {
                    val freshProxies = createProber(githubRepo).fetchRemoteMirrorProxies(excludeProxies = triedProxyPrefixes)
                    if (freshProxies.isNotEmpty()) {
                        lastDiscoveredProxies = (freshProxies + lastDiscoveredProxies).distinct()
                            .take(GitHubUpdatePolicy.MAX_REMOTE_PROXIES)
                        for (prefix in freshProxies) {
                            val route = GitHubRoute.Proxy(prefix)
                            try {
                                val measuredBps = tryDownloadRoute(
                                    githubRepo,
                                    route,
                                    manifest,
                                    stagingApk,
                                    myAttempt,
                                    enforceMinSpeed = true,
                                    silent = silent,
                                )
                                activeRoute = route
                                recordProxySuccess(prefix, measuredBps, myAttempt)
                                downloadedOk = true
                                break
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: LowSpeedRouteException) {
                                stagingApk.delete()
                                recordSlowProxy(route, e)
                                val observedBps = e.observedThroughputBps
                                if (e.bytesReceived > 0L || observedBps > 0L) {
                                    recordProxyLowSpeed(prefix, observedBps, myAttempt)
                                } else {
                                    recordProxyFailure(prefix, myAttempt)
                                }
                                lastDownloadError = e
                            } catch (t: Throwable) {
                                stagingApk.delete()
                                recordProxyFailure(prefix, myAttempt)
                                lastDownloadError = t
                            }
                        }
                    }
                }

                // 3. 回退 GitHub 直连（不强制低速掐断）
                if (!downloadedOk && isAttemptCurrentAndUncancelled(myAttempt)) {
                    try {
                        tryDownloadRoute(githubRepo, GitHubRoute.Direct, manifest, stagingApk, myAttempt, enforceMinSpeed = false, silent = silent)
                        activeRoute = GitHubRoute.Direct
                        downloadedOk = true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        stagingApk.delete()
                        lastDownloadError = t
                    }
                }

                // 4. 终极兜底：若直连也不可达，回退先前实测最快的可达低速 Proxy 完成下载（不掐断）
                val fallbackSlow = bestSlowProxy?.first
                if (!downloadedOk && fallbackSlow != null && isAttemptCurrentAndUncancelled(myAttempt)) {
                    try {
                        val measuredBps = tryDownloadRoute(
                            githubRepo,
                            fallbackSlow,
                            manifest,
                            stagingApk,
                            myAttempt,
                            enforceMinSpeed = false,
                            silent = silent,
                        )
                        activeRoute = fallbackSlow
                        recordProxySuccess(fallbackSlow.prefix, measuredBps, myAttempt)
                        downloadedOk = true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        stagingApk.delete()
                        recordProxyFailure(fallbackSlow.prefix, myAttempt)
                        lastDownloadError = t
                    }
                }

                if (!downloadedOk) {
                    throw lastDownloadError ?: IOException("所有下载线路均失败，请检查网络后重试")
                }
            }
            coroutineContext.ensureActive()
            synchronized(stateLock) {
                if (!isAttemptCurrentAndUncancelled(myAttempt)) {
                    if (!silent && myAttempt == downloadAttemptSeq.get()) {
                        _state.value = AppUpdateState.Idle
                    }
                    return@withContext
                }
                when (outcome) {
                    is ApkGateOutcome.Ready -> {
                        silentRetryDeadlines.remove(manifest.artifactKey())
                        _readyUpdate.value = ReadyAppUpdate(manifest, outcome.apkFile)
                        if (!silent) {
                            _state.value = AppUpdateState.ReadyToInstall(manifest, outcome.apkFile)
                        }
                    }
                    is ApkGateOutcome.Rejected -> {
                        if (silent) {
                            silentRetryDeadlines[manifest.artifactKey()] =
                                System.currentTimeMillis() + SILENT_RETRY_BACKOFF_MS
                        } else {
                            _state.value = AppUpdateState.Error(outcome.message, manifest)
                        }
                    }
                }
            }
        } catch (t: CancellationException) {
            synchronized(stateLock) {
                if (!silent && myAttempt == downloadAttemptSeq.get()) {
                    _state.value = AppUpdateState.Idle
                }
            }
            throw t
        } catch (t: Throwable) {
            synchronized(stateLock) {
                if (silent) {
                    silentRetryDeadlines[manifest.artifactKey()] =
                        System.currentTimeMillis() + SILENT_RETRY_BACKOFF_MS
                } else {
                    if (isAttemptCurrentAndUncancelled(myAttempt)) {
                        _state.value = AppUpdateState.Error(t.message ?: "下载失败，请检查网络后重试", manifest)
                    } else if (myAttempt == downloadAttemptSeq.get()) {
                        _state.value = AppUpdateState.Idle
                    }
                }
            }
        } finally {
            synchronized(stateLock) {
                if (activeDownloadJob == coroutineContext[Job]) {
                    activeCall.set(null)
                    activeDownloadJob = null
                }
            }
        }
    }

    fun cancelDownload() {
        synchronized(stateLock) {
            cancelledAttemptWatermark.set(downloadAttemptSeq.get())
            activeCall.getAndSet(null)?.cancel()
            activeDownloadJob?.cancel()
            _state.value = AppUpdateState.Idle
        }
    }

    fun ignoreVersion(versionCode: Int) {
        prefs.setIgnoredUpdateVersionCode(versionCode)
        synchronized(stateLock) {
            if (_latestAvailable.value?.versionCode == versionCode) {
                _latestAvailable.value = null
            }
            if (_readyUpdate.value?.manifest?.versionCode == versionCode) {
                _readyUpdate.value = null
            }
            _state.value = AppUpdateState.Idle
        }
    }

    fun dismissDialog() {
        if (_state.value !is AppUpdateState.Downloading) {
            _state.value = AppUpdateState.Idle
        }
    }

    companion object {
        private const val SILENT_RETRY_BACKOFF_MS = 30L * 60_000L
        private const val AUTO_CHECK_FAILURE_BACKOFF_MS = 10L * 60_000L

        fun canInstallPackages(context: Context): Boolean =
            context.packageManager.canRequestPackageInstalls()

        fun buildUnknownSourcesSettingsIntent(context: Context): Intent =
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                "package:${context.packageName}".toUri(),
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
