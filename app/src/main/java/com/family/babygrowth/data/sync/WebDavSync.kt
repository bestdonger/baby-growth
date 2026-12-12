package com.family.babygrowth.data.sync

import androidx.core.content.edit

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.family.babygrowth.BabyApp
import com.family.babygrowth.data.PhotoStore
import com.family.babygrowth.data.backup.BackupCodec
import com.family.babygrowth.data.backup.BackupManager
import com.family.babygrowth.data.backup.BackupPayload
import com.family.babygrowth.data.backup.StagedRestore
import com.family.babygrowth.work.FamilySyncUpdateBatch
import com.family.babygrowth.work.FamilySyncUpdateDetector
import com.family.babygrowth.work.FamilyUpdateNotifications
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import com.family.babygrowth.data.AndroidDns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.URI
import java.security.KeyStore
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec


internal data class RemoteMetaSnapshot(
    val meta: WebDavSyncMeta,
    val etag: String?,
    val headRelKey: String = "",
)

internal sealed interface InternalSyncOutcome {
    val result: SyncResult

    data class Verified(
        override val result: SyncResult.Success,
        val verifiedFingerprint: String,
        val verifiedMutationGen: Long = -1L,
    ) : InternalSyncOutcome

    data class Partial(
        override val result: SyncResult.Success,
        val partialMessage: String,
    ) : InternalSyncOutcome

    data class Skipped(
        override val result: SyncResult.Skipped,
    ) : InternalSyncOutcome

    data class Failed(
        override val result: SyncResult.Error,
    ) : InternalSyncOutcome
}

internal data class S3ListResult(
    val entries: List<S3ObjectEntry>,
    val complete: Boolean,
    val firstPageServerDate: Instant?,
)

internal class TargetChangedCancellationException : CancellationException("云同步目标已切换")
internal class UserPausedCancellationException : CancellationException("同步已暂停")


internal data class SplitPublishResult(
    val stateFile: String,
    val headRelKey: String,
    val headEtag: String,
    val summary: String,
    val uploadedPhotos: Int,
    val stateBytes: Int,
)

internal data class UploadCommitResult(
    val committed: Boolean,
    val summary: String,
    val revisionKey: String,
    val sidecarFailed: Boolean = false,
)

internal sealed interface SidecarFetchResult {
    data class Present(val payload: BackupPayload, val etag: String? = null) : SidecarFetchResult
    data object NotFound : SidecarFetchResult
    data object Failed : SidecarFetchResult
}

internal sealed interface V51HeadsListing {
    data class Ready(val entries: Map<String, String>) : V51HeadsListing {
        val headFiles: List<String> get() = entries.keys.sorted()
        val digest: String get() = computeDigest(entries)

        companion object {
            fun computeDigest(map: Map<String, String>): String =
                map.keys.sorted().joinToString("\n") { map[it].orEmpty() }
        }
    }
    data object Failed : V51HeadsListing
}

internal fun mediaToHeal(omitted: Collection<String>, localMedia: Set<String>): Set<String> =
    if (omitted.isEmpty()) emptySet() else omitted.intersect(localMedia)

// 缓存是整份 SharedPreferences 集合，按批写入，暂停或失败也保留此前成功的文件。
internal inline fun transferMedia(
    paths: Collection<String>,
    markUploaded: (List<String>) -> Unit,
    transfer: (String) -> Boolean,
) {
    val pending = ArrayList<String>(64)
    try {
        for (path in paths) {
            if (!transfer(path)) continue
            pending.add(path)
            if (pending.size == 64) {
                markUploaded(pending)
                pending.clear()
            }
        }
    } finally {
        if (pending.isNotEmpty()) markUploaded(pending)
    }
}

class WebDavSyncManager(
    internal val context: Context,
    internal val configStore: WebDavConfigStore,
    internal val backupManager: BackupManager,
    internal val prefs: com.family.babygrowth.data.AppPrefs? = null,
) {
    internal val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val syncMutex = Mutex()
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlightLock = Any()
    private var inFlight: Triple<Long, SyncTargetToken, Deferred<SyncResult>>? = null
    private var pendingMutationUploadJob: Job? = null
    private var pendingMutationUploadToken: SyncTargetToken? = null
    private val attemptSeq = java.util.concurrent.atomic.AtomicLong(0L)
    // 以下两个字段严格在 inFlightLock 内读写：保证暂停/切目标时原子失效在途尝试并取消全部未关闭请求体
    private var activeSyncAttemptId: Long = 0L
    private val activeSyncCalls = HashSet<Call>()
    private val inTestConnection = ThreadLocal<Boolean>()
    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _verifiedMutationGen = MutableStateFlow(configStore.lastVerifiedMutationGeneration())
    val verifiedMutationGeneration: StateFlow<Long> = _verifiedMutationGen.asStateFlow()

    internal val statePhotoRefsCache = java.util.concurrent.ConcurrentHashMap<String, Set<String>>()

    private val _syncStatus = MutableStateFlow(initialSyncStatus())
    val syncStatus: StateFlow<SyncTargetStatus> = _syncStatus.asStateFlow()

    init {
        configStore.onConfigUpdated = { cfg, token ->
            val staleJob: Deferred<SyncResult>?
            synchronized(inFlightLock) {
                val prev = _syncStatus.value
                val remoteTargetChanged = token.targetId != prev.targetId
                val targetChanged = remoteTargetChanged || token.generation != prev.generation
                if (targetChanged) {
                    _verifiedMutationGen.value = configStore.lastVerifiedMutationGeneration()
                    statePhotoRefsCache.clear()
                    if (remoteTargetChanged) {
                        prefs?.setCurrentMemberSyncId(null)
                        prefs?.clearNotifiedFamilyEventKeys()
                        prefs?.clearAllFamilyTabsUnread()
                        runCatching { FamilyUpdateNotifications.cancelAll(context) }
                    }
                }
                val updated = SyncFreshnessPolicy.onConfigSaved(
                    current = prev,
                    newTargetId = token.targetId,
                    newIsConfigured = cfg.isConfigured,
                    nextGeneration = token.generation,
                ).copy(isPaused = cfg.isConfigured && configStore.isSyncPaused())
                _syncStatus.value = updated
                val callsToCancel: List<Call>
                val staleUploadJob: Job?
                staleJob = if (targetChanged) {
                    activeSyncAttemptId = 0L
                    _isSyncing.value = false
                    callsToCancel = activeSyncCalls.toList()
                    activeSyncCalls.clear()
                    // 若 save() 与回调之间已有新目标令牌登记了待传任务，不得误撤新目标任务
                    if (pendingMutationUploadToken != token) {
                        staleUploadJob = pendingMutationUploadJob
                        pendingMutationUploadJob = null
                        pendingMutationUploadToken = null
                        cancelPendingUploadWork()
                    } else {
                        staleUploadJob = null
                    }
                    val cur = inFlight
                    inFlight = null
                    cur?.third
                } else {
                    callsToCancel = emptyList()
                    staleUploadJob = null
                    null
                }
                staleUploadJob?.cancel()
                callsToCancel
            }.forEach { it.cancel() }
            if (staleJob != null) {
                staleJob.cancel(TargetChangedCancellationException())
            }
        }
    }

    internal suspend fun ensureTokenCurrent(token: SyncTargetToken) {
        currentCoroutineContext().ensureActive()
        if (!configStore.isCurrentToken(token)) {
            throw TargetChangedCancellationException()
        }
        if (configStore.isSyncPaused()) {
            throw UserPausedCancellationException()
        }
    }

    /** 主动暂停同步：持久化当前目标的暂停状态，立即中断在途 HTTP 请求与协程；已传完的文件保留断点 */
    fun pauseSync() {
        val token = configStore.currentTargetToken()
        val staleJob: Deferred<SyncResult>?
        val staleUploadJob: Job?
        val callsToCancel: List<Call>
        synchronized(inFlightLock) {
            configStore.setSyncPaused(token, true)
            activeSyncAttemptId = 0L
            callsToCancel = activeSyncCalls.toList()
            activeSyncCalls.clear()
            staleUploadJob = pendingMutationUploadJob
            pendingMutationUploadJob = null
            pendingMutationUploadToken = null
            cancelPendingUploadWork()
            _syncStatus.value = SyncFreshnessPolicy.onPaused(_syncStatus.value, token)
            _isSyncing.value = false
            val cur = inFlight
            inFlight = null
            staleJob = cur?.third
        }
        staleUploadJob?.cancel()
        callsToCancel.forEach { it.cancel() }
        staleJob?.cancel(UserPausedCancellationException())
    }

    fun hasPendingLocalUpload(): Boolean {
        val cfg = configStore.load()
        val localGen = prefs?.localMutationGeneration?.value ?: return false
        return WebDavSyncPolicy.hasPendingLocalUpload(
            isConfigured = cfg.isConfigured,
            autoSyncEnabled = cfg.autoSyncEnabled,
            isPaused = configStore.isSyncPaused(),
            localMutationGen = localGen,
            verifiedMutationGen = _verifiedMutationGen.value,
        )
    }

    /**
     * 应用级可靠自动上传调度：
     * 1. 在 inFlightLock -> cacheLock 内原子校验配置/暂停/目标令牌并向 WorkManager 登记一次性上传任务，
     *    杜绝与暂停、切目标或已验证同步清理发生竞态；
     * 2. 同时在应用级 syncScope 内按 3 秒短防抖触发即时上传，完成后自动清理冗余 WorkManager 占位。
     */
    fun scheduleUploadAfterLocalMutation(
        debounceMs: Long = AUTO_UPLOAD_DEBOUNCE_MS,
        replaceExistingWork: Boolean = true,
        expectedToken: SyncTargetToken? = null,
    ) {
        val safeDelayMs = debounceMs.coerceAtLeast(0L)
        val prevJob: Job?
        synchronized(inFlightLock) {
            var scheduledJob: Job? = null
            var scheduledToken: SyncTargetToken? = null
            configStore.withCurrentConfigAndToken { cfg, token ->
                if (!cfg.isConfigured || !cfg.autoSyncEnabled || configStore.isSyncPaused()) return@withCurrentConfigAndToken
                if (expectedToken != null && expectedToken != token) return@withCurrentConfigAndToken
                enqueueOneTimeUploadWork(
                    cfg = cfg,
                    initialDelayMs = safeDelayMs,
                    policy = if (replaceExistingWork) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                )
                scheduledToken = token
                scheduledJob = syncScope.launch {
                    if (safeDelayMs > 0L) delay(safeDelayMs)
                    if (!configStore.isCurrentToken(token) || configStore.isSyncPaused()) return@launch
                    syncNow(isBackgroundAuto = true)
                }
            }
            if (scheduledJob == null || scheduledToken == null) return
            prevJob = pendingMutationUploadJob
            pendingMutationUploadJob = scheduledJob
            pendingMutationUploadToken = scheduledToken
        }
        prevJob?.cancel()
    }

    /**
     * 界面退后台/锁屏（ON_STOP）时，若仍有未上传本地脏数据，在锁内原子取消内存防抖并立刻把待传任务交给 WorkManager（0 秒延迟），
     * 避免等待防抖倒计时期间被系统冻结导致自动上传漏发；若无活跃防抖则用 KEEP 避免重置退避预算。
     */
    fun flushPendingUploadToBackground() {
        val prevJob: Job?
        synchronized(inFlightLock) {
            var flushedToken: SyncTargetToken? = null
            configStore.withCurrentConfigAndToken { cfg, token ->
                val localGen = prefs?.localMutationGeneration?.value ?: return@withCurrentConfigAndToken
                val pending = WebDavSyncPolicy.hasPendingLocalUpload(
                    isConfigured = cfg.isConfigured,
                    autoSyncEnabled = cfg.autoSyncEnabled,
                    isPaused = configStore.isSyncPaused(),
                    localMutationGen = localGen,
                    verifiedMutationGen = _verifiedMutationGen.value,
                )
                if (!pending) return@withCurrentConfigAndToken
                val hasActiveDebounce = pendingMutationUploadJob?.isActive == true && pendingMutationUploadToken == token
                enqueueOneTimeUploadWork(
                    cfg = cfg,
                    initialDelayMs = 0L,
                    policy = if (hasActiveDebounce) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                )
                flushedToken = token
            }
            if (flushedToken == null) return
            prevJob = pendingMutationUploadJob
            pendingMutationUploadJob = null
            pendingMutationUploadToken = flushedToken
        }
        prevJob?.cancel()
    }

    private fun enqueueOneTimeUploadWork(
        cfg: WebDavConfig,
        initialDelayMs: Long,
        policy: ExistingWorkPolicy,
    ) {
        runCatching {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (cfg.syncOnlyWifi) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .build()
            val builder = OneTimeWorkRequestBuilder<WebDavAutoBackupWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15L, TimeUnit.SECONDS)
            if (initialDelayMs > 0L) {
                builder.setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
            }
            WorkManager.getInstance(context).enqueueUniqueWork(
                ONE_TIME_UPLOAD_WORK_NAME,
                policy,
                builder.build(),
            )
        }
    }

    private fun cancelPendingUploadWork() {
        runCatching {
            WorkManager.getInstance(context).cancelUniqueWork(ONE_TIME_UPLOAD_WORK_NAME)
        }
    }

    /** 解除暂停并立即按文件断点继续同步 */
    suspend fun resumeSync(): SyncResult {
        val token = configStore.currentTargetToken()
        synchronized(inFlightLock) {
            configStore.setSyncPaused(token, false)
            _syncStatus.value = SyncFreshnessPolicy.onResumed(_syncStatus.value, token)
        }
        return syncNow(isBackgroundAuto = false)
    }

    private fun initialSyncStatus(): SyncTargetStatus {
        val cfg = configStore.load()
        val token = configStore.currentTargetToken()
        return SyncTargetStatus(
            targetId = token.targetId,
            generation = token.generation,
            isConfigured = cfg.isConfigured,
            isSyncing = false,
            isPaused = cfg.isConfigured && configStore.isSyncPaused(),
            lastAttemptOutcome = SyncAttemptOutcome.NONE,
            lastAttemptMessage = "",
            lastVerifiedSyncAt = configStore.lastVerifiedSyncAt(),
            lastVerifiedFingerprint = configStore.lastVerifiedFingerprint(),
        )
    }

    /** 严格只读地计算本地同步指纹，供首页「有本地更改待同步」判断使用 */
    suspend fun computeReadOnlyLocalFingerprint(): String = withContext(Dispatchers.IO) {
        computeLocalFingerprint(backupManager.buildReadOnlyPayload())
    }

    // 回填不能中断在途同步，也不能在恢复切换目录时读取文件。
    internal suspend fun <T> betweenSyncs(block: suspend () -> T): T = syncMutex.withLock { block() }

    /** 串行化本地恢复与云同步：等待或中止在途同步后再执行本地数据库恢复，杜绝交叉写库 */
    suspend fun <T> runSerializedWithSync(block: suspend () -> T): T {
        val (staleJob, callsToCancel) = synchronized(inFlightLock) {
            activeSyncAttemptId = 0L
            _isSyncing.value = false
            val calls = activeSyncCalls.toList()
            activeSyncCalls.clear()
            val cur = inFlight
            inFlight = null
            cur?.third to calls
        }
        callsToCancel.forEach { it.cancel() }
        if (staleJob != null) {
            staleJob.cancel(TargetChangedCancellationException())
        }
        return syncMutex.withLock {
            block()
        }
    }

    fun invalidateCursorsAfterCrashRecovery() {
        invalidateCursorsForRestore(BackupPayload.MEDIA_MODE_FULL)
    }

    /**
     * 应用级本地恢复入口：全程持有 syncMutex 并在 NonCancellable 中完成按模式游标失效，
     * 避免恢复提交后与排队中的自动同步竞态或因界面退出遗漏游标重置。
     */
    suspend fun confirmPreparedLocalRestore(previewToken: String): Result<com.family.babygrowth.data.backup.RestoreReport> =
        runSerializedWithSync {
            withContext(kotlinx.coroutines.NonCancellable) {
                backupManager.commitPreparedRestore(
                    previewToken = previewToken,
                    onDbCommitted = { mediaMode -> invalidateCursorsForRestore(mediaMode) },
                )
            }
        }

    suspend fun restoreLocalBackupFromUri(uri: android.net.Uri): Result<com.family.babygrowth.data.backup.RestoreReport> =
        runSerializedWithSync {
            withContext(kotlinx.coroutines.NonCancellable) {
                backupManager.importFromUri(
                    uri = uri,
                    onDbCommitted = { mediaMode -> invalidateCursorsForRestore(mediaMode) },
                )
            }
        }

    suspend fun restoreLocalBackupFromStream(input: java.io.InputStream): Result<com.family.babygrowth.data.backup.RestoreReport> =
        runSerializedWithSync {
            val res = backupManager.importFromStream(input)
            withContext(kotlinx.coroutines.NonCancellable) {
                res.onSuccess { report ->
                    invalidateCursorsForRestore(report.mediaMode)
                }
            }
            res
        }

    private fun invalidateCursorsForRestore(mediaMode: String) {
        backupManager.clearMediaShaCache()
        if (mediaMode == BackupPayload.MEDIA_MODE_TEXT_ONLY) {
            configStore.invalidateCursorsAfterTextOnlyRestore()
        } else {
            configStore.clearProcessedCache(forceReuploadPhotos = true)
        }
    }

    // 禁用自动跟随重定向，改由 executeSafe 逐跳校验 HTTPS / 局域网安全策略
    private val client = OkHttpClient.Builder()
        .dns(AndroidDns())
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    internal fun executeSafe(initialRequest: Request, allowLanHttp: Boolean): Response {
        val trackForSync = inTestConnection.get() != true
        var current = initialRequest
        var redirects = 0
        while (true) {
            val call = client.newCall(current)
            if (trackForSync) {
                synchronized(inFlightLock) {
                    if (activeSyncAttemptId == 0L) {
                        if (configStore.isSyncPaused()) throw UserPausedCancellationException()
                        throw TargetChangedCancellationException()
                    }
                    activeSyncCalls.add(call)
                }
            }
            val resp = try {
                call.execute()
            } catch (t: Throwable) {
                if (trackForSync) {
                    synchronized(inFlightLock) { activeSyncCalls.remove(call) }
                }
                throw t
            }
            val isRedirect = resp.code in listOf(301, 302, 303, 307, 308)
            val location = resp.header("Location")
            if (!isRedirect || location.isNullOrBlank() || (current.method != "GET" && current.method != "HEAD")) {
                if (!trackForSync) return resp
                val rawBody = resp.body
                val trackedBody = object : okhttp3.ResponseBody() {
                    private val closed = java.util.concurrent.atomic.AtomicBoolean(false)
                    override fun contentType() = rawBody.contentType()
                    override fun contentLength() = rawBody.contentLength()
                    override fun source() = rawBody.source()
                    override fun close() {
                        try {
                            rawBody.close()
                        } finally {
                            if (closed.compareAndSet(false, true)) {
                                synchronized(inFlightLock) { activeSyncCalls.remove(call) }
                            }
                        }
                    }
                }
                return resp.newBuilder().body(trackedBody).build()
            }
            resp.close()
            if (trackForSync) {
                synchronized(inFlightLock) { activeSyncCalls.remove(call) }
            }
            if (++redirects > 3) throw IllegalStateException("重定向次数过多")
            val nextUrl = WebDavSyncPolicy.validateRedirectTarget(current.url.toString(), location, allowLanHttp).getOrThrow()
            val sameHost = runCatching {
                val u1 = URI(current.url.toString())
                val u2 = URI(nextUrl)
                u1.host.equals(u2.host, ignoreCase = true) && u1.port == u2.port
            }.getOrDefault(false)
            val nextBuilder = current.newBuilder().url(nextUrl)
            if (!sameHost) {
                nextBuilder.removeHeader("Authorization")
            }
            current = nextBuilder.build()
        }
    }

    // ==================== 网络条件检查 ====================
    private fun isWifiConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    internal fun computeLocalFingerprint(payload: BackupPayload): String {
        val existingMedia = (
            backupManager.existingReferencedPhotos(payload) +
                backupManager.existingReferencedVideos(payload) +
                backupManager.existingReferencedAvatars(payload)
            ).distinct().sorted().joinToString(",")
        val raw = FamilySyncMerger.semanticSignature(payload) + "\nPHOTOS:" + existingMedia
        return S3SigV4.sha256Hex(raw.toByteArray(Charsets.UTF_8))
    }


    internal fun downloadRemoteStateGzip(endpoint: String, cfg: WebDavConfig, stateRel: String): BackupPayload? {
        if (!WebDavSyncPolicy.isSafeRemoteStatePath(stateRel)) {
            throw IllegalArgumentException("远端元信息包含非法状态文件路径：$stateRel")
        }
        val req = when (cfg.provider) {
            SyncProvider.WEBDAV -> Request.Builder()
                .url(endpoint + stateRel)
                .header("Authorization", webDavAuth(cfg))
                .get()
                .build()
            SyncProvider.QINIU_S3, SyncProvider.CUSTOM_S3 ->
                s3SignedRequest("GET", s3ObjectUrl(endpoint, cfg, stateRel), cfg).get().build()
        }
        executeSafe(req, cfg.allowLanHttp).use { resp ->
            return when (resp.code) {
                200 -> resp.body.byteStream().use { ins -> BackupCodec.decodePayloadGzip(ins) }
                404 -> null
                401, 403 -> throw IllegalStateException("鉴权失败（HTTP ${resp.code}）")
                else -> throw IllegalStateException("下载远端同步数据失败（HTTP ${resp.code}）")
            }
        }
    }

    /** 优先读取当前 stateFile；若返回 404 则回退尝试 previousStateFile，绝不静默丢弃远端可恢复状态 */
    internal fun downloadSplitStateWithFallback(
        endpoint: String,
        cfg: WebDavConfig,
        meta: WebDavSyncMeta,
    ): Pair<String, BackupPayload>? {
        val primary = meta.stateFile?.takeIf { it.isNotBlank() }
        if (primary != null) {
            downloadRemoteStateGzip(endpoint, cfg, primary)?.let { return primary to it }
        }
        val fallback = meta.previousStateFile?.takeIf { it.isNotBlank() && it != primary && WebDavSyncPolicy.isSafeRemoteStatePath(it) }
        if (fallback != null) {
            downloadRemoteStateGzip(endpoint, cfg, fallback)?.let { return fallback to it }
        }
        return null
    }

    /** 优先读取旧版 zipFile；若返回 404 则回退尝试 previousZipFile，确保恢复完整后再允许清理旧包 */
    internal fun downloadLegacyZipWithFallback(
        endpoint: String,
        cfg: WebDavConfig,
        meta: WebDavSyncMeta,
        stagingRoot: File,
    ): Pair<String, StagedRestore>? {
        val primary = meta.zipFile.takeIf { it.isNotBlank() && WebDavSyncPolicy.isSafeRemoteZipPath(it) }
        if (primary != null) {
            downloadRemoteZipToStaging(endpoint, cfg, primary, stagingRoot)?.let { return primary to it }
        }
        val fallback = meta.previousZipFile?.takeIf { it.isNotBlank() && it != primary && WebDavSyncPolicy.isSafeRemoteZipPath(it) }
        if (fallback != null) {
            stagingRoot.listFiles()?.forEach { it.deleteRecursively() }
            downloadRemoteZipToStaging(endpoint, cfg, fallback, stagingRoot)?.let { return fallback to it }
        }
        return null
    }

    internal fun downloadMissingPhotos(
        endpoint: String,
        cfg: WebDavConfig,
        token: SyncTargetToken,
        missingPaths: List<String>,
    ): Pair<Int, Int> {
        var downloaded = 0
        var failed = 0
        transferMedia(missingPaths.distinct(), { configStore.markPhotosUploaded(token, it) }) { relPath ->
            if (!PhotoStore.isValidMediaPath(relPath)) return@transferMedia false
            val localFile = backupManager.photoFileOrNull(relPath) ?: return@transferMedia false
            if (localFile.exists() && localFile.isFile && localFile.length() > 0L) {
                return@transferMedia true
            }
            val req = when (cfg.provider) {
                SyncProvider.WEBDAV -> Request.Builder()
                    .url(endpoint + relPath)
                    .header("Authorization", webDavAuth(cfg))
                    .get()
                    .build()
                SyncProvider.QINIU_S3, SyncProvider.CUSTOM_S3 ->
                    s3SignedRequest("GET", s3ObjectUrl(endpoint, cfg, relPath), cfg).get().build()
            }
            val tmpFile = File(localFile.parentFile, "${localFile.name}.part")
            val ok = runCatching {
                executeSafe(req, cfg.allowLanHttp).use { resp ->
                    when (resp.code) {
                        200 -> {
                            localFile.parentFile?.mkdirs()
                            val isVideo = PhotoStore.isValidVideoPath(relPath)
                            val maxLimit = if (isVideo) PhotoStore.MAX_VIDEO_BYTES else BackupCodec.DEFAULT_MAX_PHOTO_BYTES
                            var bytes = 0L
                            val buf = ByteArray(16 * 1024)
                            resp.body.byteStream().use { ins ->
                                FileOutputStream(tmpFile).use { fos ->
                                    while (true) {
                                        val n = ins.read(buf)
                                        if (n <= 0) break
                                        bytes += n
                                        if (bytes > maxLimit) {
                                            throw IllegalStateException("远端媒体文件超出大小上限")
                                        }
                                        fos.write(buf, 0, n)
                                    }
                                    fos.flush()
                                }
                            }
                            if (bytes <= 0L) {
                                tmpFile.delete()
                                false
                            } else if (!tmpFile.renameTo(localFile)) {
                                try {
                                    tmpFile.copyTo(localFile, overwrite = true)
                                } catch (t: Throwable) {
                                    localFile.delete()
                                    throw t
                                }
                                tmpFile.delete()
                                backupManager.notifyMediaDownloaded(relPath)
                                true
                            } else {
                                backupManager.notifyMediaDownloaded(relPath)
                                true
                            }
                        }
                        else -> false
                    }
                }
            }.onFailure {
                tmpFile.delete()
            }.getOrDefault(false)

            if (ok) downloaded++ else failed++
            ok
        }
        return downloaded to failed
    }

    internal fun mediaTypeForPhoto(relPath: String) = resolveMediaType(relPath)


    internal fun downloadRemoteZipToStaging(endpoint: String, cfg: WebDavConfig, zipRel: String, stagingRoot: File) =
        run {
            if (!WebDavSyncPolicy.isSafeRemoteZipPath(zipRel)) {
                throw IllegalArgumentException("远端元信息包含非法文件路径：$zipRel")
            }
            val req = when (cfg.provider) {
                SyncProvider.WEBDAV -> Request.Builder()
                    .url(endpoint + zipRel)
                    .header("Authorization", webDavAuth(cfg))
                    .get()
                    .build()
                SyncProvider.QINIU_S3, SyncProvider.CUSTOM_S3 ->
                    s3SignedRequest("GET", s3ObjectUrl(endpoint, cfg, zipRel), cfg).get().build()
            }
            executeSafe(req, cfg.allowLanHttp).use { resp ->
                when (resp.code) {
                    200 -> resp.body.byteStream().use { ins -> BackupCodec.extractZipToStaging(ins, stagingRoot) }
                    404 -> null
                    401, 403 -> throw IllegalStateException("鉴权失败（HTTP ${resp.code}）")
                    else -> throw IllegalStateException("下载远端数据失败（HTTP ${resp.code}）")
                }
            }
        }



    // ==================== 公开 API ====================
    suspend fun testConnection(cfg: WebDavConfig): Result<String> = withContext(Dispatchers.IO) {
        inTestConnection.set(true)
        try {
            runCatching {
                val endpoint = WebDavSyncPolicy.validateUrl(cfg.effectiveEndpoint, cfg.allowLanHttp).getOrThrow()
                val snap = when (cfg.provider) {
                    SyncProvider.WEBDAV -> {
                        ensureWebDavDir(endpoint, cfg)
                        fetchWebDavMeta(endpoint, cfg, META_V2_FILE) ?: fetchWebDavMeta(endpoint, cfg, META_FILE)
                    }
                    SyncProvider.QINIU_S3, SyncProvider.CUSTOM_S3 -> {
                        if (cfg.s3Bucket.isBlank()) throw IllegalArgumentException("请填写空间名（Bucket）")
                        checkS3Bucket(endpoint, cfg)
                        val v2Entries = listAllS3Objects(endpoint, cfg, HEADS_V2_PREFIX)
                            .filter { HEAD_V2_KEY_REGEX.matches(it.key) }
                        val v2Latest = v2Entries.mapNotNull { fetchS3Meta(endpoint, cfg, it.key) }.maxByOrNull { it.meta.updatedAt }
                        v2Latest ?: run {
                            val v1Entries = listAllS3Objects(endpoint, cfg, LEGACY_HEADS_PREFIX)
                                .filter { LEGACY_HEAD_KEY_REGEX.matches(it.key) }
                            val v1Latest = v1Entries.mapNotNull { fetchS3Meta(endpoint, cfg, it.key) }.maxByOrNull { it.meta.updatedAt }
                            v1Latest ?: fetchS3Meta(endpoint, cfg, META_FILE)
                        }
                    }
                }
                if (snap == null) "连接成功！${cfg.provider.label}已就绪（尚无云端记录）"
                else "连接成功！云端已有家人记录：${snap.meta.summary}"
            }
        } finally {
            inTestConnection.remove()
        }
    }

    suspend fun syncNow(isBackgroundAuto: Boolean = false): SyncResult {
        val cfg = configStore.load()
        if (!cfg.isConfigured) return SyncResult.Skipped("尚未配置云端同步")
        if (isBackgroundAuto && !cfg.autoSyncEnabled) return SyncResult.Skipped("自动同步已关闭")
        if (isBackgroundAuto && configStore.isSyncPaused()) return SyncResult.Skipped("同步已暂停")
        if (isBackgroundAuto && cfg.syncOnlyWifi && !isWifiConnected()) {
            return SyncResult.Skipped("仅在 Wi-Fi 下自动同步")
        }

        val token = configStore.currentTargetToken()
        if (!isBackgroundAuto && configStore.isSyncPaused()) {
            synchronized(inFlightLock) {
                configStore.setSyncPaused(token, false)
                _syncStatus.value = SyncFreshnessPolicy.onResumed(_syncStatus.value, token)
            }
        }
        val deferred = synchronized(inFlightLock) {
            val existing = inFlight
            if (existing != null && existing.second == token && existing.third.isActive) {
                existing.third
            } else {
                val myAttemptId = attemptSeq.incrementAndGet()
                val created = syncScope.async {
                    runSyncAttempt(myAttemptId, token, isBackgroundAuto)
                }
                inFlight = Triple(myAttemptId, token, created)
                created
            }
        }
        return try {
            deferred.await()
        } catch (_: TargetChangedCancellationException) {
            SyncResult.Skipped("云同步目标已切换")
        } catch (_: UserPausedCancellationException) {
            SyncResult.Skipped("同步已暂停，下次将按文件断点继续")
        }
    }

    private suspend fun runSyncAttempt(attemptId: Long, token: SyncTargetToken, isBackgroundAuto: Boolean): SyncResult {
        var postVerifiedStillDirty = false
        var postVerifiedClean = false
        return try {
            syncMutex.withLock {
                val activeCfg = configStore.load()
                if (!activeCfg.isConfigured || !configStore.isCurrentToken(token)) {
                    return@withLock SyncResult.Skipped("尚未配置云端同步")
                }
                if (isBackgroundAuto && !activeCfg.autoSyncEnabled) {
                    return@withLock SyncResult.Skipped("自动同步已关闭")
                }
                backupManager.recoverPendingRestoreIfNeeded(
                    onRolledForward = { invalidateCursorsAfterCrashRecovery() },
                )
                if (isBackgroundAuto && activeCfg.syncOnlyWifi && !isWifiConnected()) {
                    return@withLock SyncResult.Skipped("仅在 Wi-Fi 下自动同步")
                }
                val endpoint = WebDavSyncPolicy.validateUrl(activeCfg.effectiveEndpoint, activeCfg.allowLanHttp)
                    .getOrElse {
                        val msg = it.message ?: "地址非法"
                        synchronized(inFlightLock) {
                            if (inFlight?.first == attemptId && !configStore.isSyncPaused()) {
                                _syncStatus.value = SyncFreshnessPolicy.onFailed(_syncStatus.value, token, msg)
                            }
                        }
                        return@withLock SyncResult.Error(msg)
                    }

                // 原子校验并激活本次尝试：若期间已被暂停或已有更新的尝试取代，立即退出，杜绝旧尝试覆盖 SYNCING/PAUSED
                val activated = synchronized(inFlightLock) {
                    if (inFlight?.first != attemptId || !configStore.isCurrentToken(token) || configStore.isSyncPaused()) {
                        false
                    } else {
                        activeSyncAttemptId = attemptId
                        _isSyncing.value = true
                        _syncStatus.value = SyncFreshnessPolicy.onSyncStarted(_syncStatus.value, token)
                        true
                    }
                }
                if (!activated) {
                    return@withLock if (configStore.isSyncPaused()) {
                        SyncResult.Skipped("同步已暂停")
                    } else {
                        SyncResult.Skipped("同步已被新请求取代")
                    }
                }
                val hadVerifiedBaseline = configStore.lastVerifiedSyncAt() > 0L
                val selfMemberSyncId = prefs?.currentMemberSyncId?.value
                val alreadyNotifiedKeys = if (hadVerifiedBaseline) {
                    prefs?.notifiedFamilyEventKeys().orEmpty()
                } else {
                    emptySet()
                }
                var pendingFamilyUpdates = FamilySyncUpdateBatch()
                var latestMergedAfter: BackupPayload? = null
                val onRemoteMerged: ((BackupPayload, BackupPayload) -> Unit)? = if (hadVerifiedBaseline) {
                    { before, after ->
                        latestMergedAfter = after
                        val includeCareNow = prefs?.familyNotifyIncludeCare?.value ?: false
                        val delta = FamilySyncUpdateDetector.detect(
                            before = before,
                            after = after,
                            currentMemberSyncId = selfMemberSyncId,
                            includeCareAndHealth = includeCareNow,
                            alreadyNotifiedKeys = alreadyNotifiedKeys + pendingFamilyUpdates.allEventKeys,
                        )
                        if (delta.hasAnySignal) {
                            pendingFamilyUpdates = pendingFamilyUpdates.mergeWith(delta)
                        }
                    }
                } else {
                    null
                }
                fun dispatchFamilyUpdateNotificationIfAny() {
                    val rawBatch = pendingFamilyUpdates
                    val finalAfter = latestMergedAfter
                    if (!rawBatch.hasAnySignal) return
                    pendingFamilyUpdates = FamilySyncUpdateBatch()
                    val reconciled = if (finalAfter != null) rawBatch.filterStillPresentIn(finalAfter) else rawBatch
                    if (!reconciled.hasAnySignal) return
                    val currentPrefs = prefs
                    synchronized(inFlightLock) {
                        if (activeSyncAttemptId != attemptId) return
                        configStore.runIfCurrentToken(token) {
                            if (reconciled.unreadTabs.isNotEmpty()) {
                                currentPrefs?.markFamilyTabsUnread(reconciled.unreadTabs)
                            }
                            if (currentPrefs?.familyNotifyEnabled?.value != true) return@runIfCurrentToken
                            val effectiveBatch = if (currentPrefs.familyNotifyIncludeCare.value) {
                                reconciled
                            } else {
                                reconciled.withoutCareAndHealth()
                            }
                            val notice = FamilySyncUpdateDetector.format(effectiveBatch) ?: return@runIfCurrentToken
                            val posted = runCatching { FamilyUpdateNotifications.notify(context, notice) }.getOrDefault(false)
                            if (posted) {
                                currentPrefs.recordNotifiedFamilyEventKeys(notice.eventKeys)
                            }
                        }
                    }
                }

                try {
                    val outcome = if (activeCfg.provider == SyncProvider.QINIU_S3 || activeCfg.provider == SyncProvider.CUSTOM_S3) {
                        syncS3Split(endpoint, activeCfg, token, isBackgroundAuto, onRemoteMerged)
                    } else {
                        syncWebDavSplit(endpoint, activeCfg, token, onRemoteMerged)
                    }
                    dispatchFamilyUpdateNotificationIfAny()
                    when (outcome) {
                        is InternalSyncOutcome.Verified -> {
                            synchronized(inFlightLock) {
                                if (activeSyncAttemptId == attemptId && configStore.isCurrentToken(token) && !configStore.isSyncPaused()) {
                                    prefs?.setSyncProtocolLevel(CURRENT_SYNC_PROTOCOL_LEVEL)
                                    if (configStore.recordVerifiedCheckpoint(token, outcome.result.syncedAt, outcome.verifiedFingerprint)) {
                                        if (outcome.verifiedMutationGen >= 0L) {
                                            configStore.recordVerifiedMutationGeneration(token, outcome.verifiedMutationGen)
                                            _verifiedMutationGen.value = outcome.verifiedMutationGen
                                        }
                                        _syncStatus.value = SyncFreshnessPolicy.onVerifiedSuccess(
                                            current = _syncStatus.value,
                                            token = token,
                                            verifiedAt = outcome.result.syncedAt,
                                            verifiedFingerprint = outcome.verifiedFingerprint,
                                            message = outcome.result.message,
                                        )
                                        val localGen = prefs?.localMutationGeneration?.value ?: 0L
                                        val stillDirty = WebDavSyncPolicy.hasPendingLocalUpload(
                                            isConfigured = activeCfg.isConfigured,
                                            autoSyncEnabled = activeCfg.autoSyncEnabled,
                                            isPaused = false,
                                            localMutationGen = localGen,
                                            verifiedMutationGen = _verifiedMutationGen.value,
                                        )
                                        if (stillDirty) {
                                            postVerifiedStillDirty = true
                                        } else {
                                            postVerifiedClean = true
                                        }
                                    }
                                }
                            }
                        }
                        is InternalSyncOutcome.Partial -> {
                            updateSyncStatusForAttempt(attemptId) { cur ->
                                configStore.clearVerifiedMutationGeneration(token)
                                if (configStore.isCurrentToken(token)) {
                                    _verifiedMutationGen.value = -1L
                                }
                                SyncFreshnessPolicy.onPartialRead(cur, token, outcome.partialMessage)
                            }
                        }
                        is InternalSyncOutcome.Skipped -> {
                            updateSyncStatusForAttempt(attemptId) { cur -> SyncFreshnessPolicy.onSkippedOrCancelled(cur, token) }
                        }
                        is InternalSyncOutcome.Failed -> {
                            updateSyncStatusForAttempt(attemptId) { cur -> SyncFreshnessPolicy.onFailed(cur, token, outcome.result.message) }
                        }
                    }
                    outcome.result
                } catch (_: TargetChangedCancellationException) {
                    updateSyncStatusForAttempt(attemptId) { cur -> SyncFreshnessPolicy.onSkippedOrCancelled(cur, token) }
                    SyncResult.Skipped("云同步目标已切换")
                } catch (_: UserPausedCancellationException) {
                    dispatchFamilyUpdateNotificationIfAny()
                    updateSyncStatusForAttempt(attemptId) { cur -> SyncFreshnessPolicy.onPaused(cur, token) }
                    SyncResult.Skipped("同步已暂停，下次将按文件断点继续")
                } catch (e: CancellationException) {
                    if (configStore.isSyncPaused()) {
                        dispatchFamilyUpdateNotificationIfAny()
                        updateSyncStatusForAttempt(attemptId) { cur -> SyncFreshnessPolicy.onPaused(cur, token) }
                        SyncResult.Skipped("同步已暂停，下次将按文件断点继续")
                    } else {
                        updateSyncStatusForAttempt(attemptId) { cur -> SyncFreshnessPolicy.onSkippedOrCancelled(cur, token) }
                        throw e
                    }
                } catch (t: Throwable) {
                    if (!configStore.isCurrentToken(token)) {
                        updateSyncStatusForAttempt(attemptId) { cur -> SyncFreshnessPolicy.onSkippedOrCancelled(cur, token) }
                        SyncResult.Skipped("云同步目标已切换")
                    } else if (configStore.isSyncPaused()) {
                        dispatchFamilyUpdateNotificationIfAny()
                        updateSyncStatusForAttempt(attemptId) { cur -> SyncFreshnessPolicy.onPaused(cur, token) }
                        SyncResult.Skipped("同步已暂停，下次将按文件断点继续")
                    } else {
                        dispatchFamilyUpdateNotificationIfAny()
                        val msg = t.message ?: "同步失败"
                        updateSyncStatusForAttempt(attemptId) { cur -> SyncFreshnessPolicy.onFailed(cur, token, msg) }
                        SyncResult.Error(msg)
                    }
                } finally {
                    synchronized(inFlightLock) {
                        if (activeSyncAttemptId == attemptId) {
                            activeSyncAttemptId = 0L
                            _isSyncing.value = false
                        }
                    }
                }
            }
        } finally {
            synchronized(inFlightLock) {
                if (inFlight?.first == attemptId) {
                    inFlight = null
                }
                if (postVerifiedClean && !hasPendingLocalUpload()) {
                    configStore.runIfCurrentToken(token) {
                        if (!hasPendingLocalUpload()) {
                            pendingMutationUploadToken = null
                            cancelPendingUploadWork()
                        }
                    }
                }
            }
            if (postVerifiedStillDirty) {
                scheduleUploadAfterLocalMutation(
                    debounceMs = FOLLOW_UP_UPLOAD_DEBOUNCE_MS,
                    expectedToken = token,
                )
            }
        }
    }

    private fun updateSyncStatusForAttempt(attemptId: Long, transform: (SyncTargetStatus) -> SyncTargetStatus) {
        synchronized(inFlightLock) {
            if (activeSyncAttemptId != attemptId) return
            _syncStatus.value = transform(_syncStatus.value)
        }
    }


    fun rescheduleAutoSync(cfg: WebDavConfig = configStore.load()) {
        val wm = WorkManager.getInstance(context)
        if (!cfg.isConfigured || !cfg.autoSyncEnabled) {
            wm.cancelUniqueWork(AUTO_WORK_NAME)
            val staleUploadJob: Job?
            synchronized(inFlightLock) {
                staleUploadJob = pendingMutationUploadJob
                pendingMutationUploadJob = null
                pendingMutationUploadToken = null
                cancelPendingUploadWork()
            }
            staleUploadJob?.cancel()
            return
        }
        val bgIntervalMin = cfg.syncIntervalMinutes.coerceAtLeast(15).toLong()
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (cfg.syncOnlyWifi) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()
        val req = PeriodicWorkRequestBuilder<WebDavAutoBackupWorker>(bgIntervalMin, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        wm.enqueueUniquePeriodicWork(AUTO_WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
    }


    companion object {
        internal const val META_FILE = "sync-meta.json"
        internal const val META_V2_FILE = "sync-meta-v2.json"
        internal const val WEBDAV_V39_SIDECAR = "v39-ext-state.json.gz"
        internal const val WEBDAV_V50_VIDEO_SIDECAR = "v50-video-state.json.gz"
        internal const val WEBDAV_V51_FAMILY_SIDECAR = "v51-family-state.json.gz"
        internal const val WEBDAV_V51_HEADS_PREFIX = "v51-heads"
        internal val V51_HEAD_FILENAME_REGEX = Regex("^[A-Za-z0-9._-]+\\.json\\.gz$")
        internal const val CURRENT_SYNC_PROTOCOL_LEVEL = 51
        internal const val LEGACY_HEADS_PREFIX = "heads"
        internal const val HEADS_V2_PREFIX = "heads-v2"
        internal const val AUTO_WORK_NAME = "family_cloud_auto_sync"
        internal const val ONE_TIME_UPLOAD_WORK_NAME = "family_cloud_pending_upload"
        internal const val AUTO_UPLOAD_DEBOUNCE_MS = 3_000L
        internal const val FOLLOW_UP_UPLOAD_DEBOUNCE_MS = 1_500L
        internal val LEGACY_HEAD_KEY_REGEX = Regex("^heads/[A-Za-z0-9._-]+\\.json$")
        internal val HEAD_V2_KEY_REGEX = Regex("^heads-v2/[A-Za-z0-9._-]+\\.json$")

        internal fun resolveMediaType(relPath: String) = when {
            relPath.endsWith(".mp4", ignoreCase = true) -> "video/mp4".toMediaType()
            relPath.endsWith(".mov", ignoreCase = true) -> "video/quicktime".toMediaType()
            relPath.endsWith(".webm", ignoreCase = true) -> "video/webm".toMediaType()
            relPath.endsWith(".mkv", ignoreCase = true) -> "video/x-matroska".toMediaType()
            relPath.endsWith(".3gp", ignoreCase = true) -> "video/3gpp".toMediaType()
            relPath.endsWith(".png", ignoreCase = true) -> "image/png".toMediaType()
            relPath.endsWith(".webp", ignoreCase = true) -> "image/webp".toMediaType()
            relPath.endsWith(".heic", ignoreCase = true) || relPath.endsWith(".heif", ignoreCase = true) -> "image/heic".toMediaType()
            else -> "image/jpeg".toMediaType()
        }
    }
}

class WebDavAutoBackupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? BabyApp ?: return Result.success()
        val sync = app.container.webDavSync
        return when (sync.syncNow(isBackgroundAuto = true)) {
            is SyncResult.Success -> {
                if (sync.hasPendingLocalUpload() && runAttemptCount < 3) Result.retry() else Result.success()
            }
            is SyncResult.Skipped -> Result.success()
            is SyncResult.Error -> if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}
