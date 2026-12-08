package com.family.babygrowth.data.sync

import androidx.core.content.edit

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.family.babygrowth.BabyApp
import com.family.babygrowth.data.PhotoStore
import com.family.babygrowth.data.backup.BackupCodec
import com.family.babygrowth.data.backup.BackupManager
import com.family.babygrowth.data.backup.BackupPayload
import com.family.babygrowth.data.backup.StagedRestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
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


// ==================== WebDAV 传输 ====================
internal fun WebDavSyncManager.webDavAuth(cfg: WebDavConfig): String = Credentials.basic(cfg.username, cfg.password, Charsets.UTF_8)

internal fun WebDavSyncManager.ensureWebDavDir(url: String, cfg: WebDavConfig) {
    val req = Request.Builder()
        .url(url)
        .header("Authorization", webDavAuth(cfg))
        .method("MKCOL", ByteArray(0).toRequestBody(null))
        .build()
    executeSafe(req, cfg.allowLanHttp).use { resp ->
        if (resp.code !in listOf(200, 201, 204, 301, 302, 405)) {
            val hint = if (resp.code in listOf(401, 403)) "（鉴权失败，坚果云请使用第三方应用密码）" else ""
            throw IllegalStateException("连接或建目录失败：HTTP ${resp.code}$hint")
        }
    }
}

internal fun WebDavSyncManager.fetchWebDavMeta(baseUrl: String, cfg: WebDavConfig, metaFile: String = WebDavSyncManager.META_V2_FILE): RemoteMetaSnapshot? {
    val req = Request.Builder()
        .url(baseUrl + metaFile)
        .header("Authorization", webDavAuth(cfg))
        .get()
        .build()
    executeSafe(req, cfg.allowLanHttp).use { resp ->
        return when (resp.code) {
            200 -> RemoteMetaSnapshot(json.decodeFromString(resp.body.string()), resp.header("ETag"), metaFile)
            404 -> null
            401, 403 -> throw IllegalStateException("鉴权失败（HTTP ${resp.code}），请检查账号与应用密码")
            else -> throw IllegalStateException("读取远端状态失败（HTTP ${resp.code}）")
        }
    }
}


internal fun WebDavSyncManager.ensurePhotosUploadedWebDav(
    endpoint: String,
    cfg: WebDavConfig,
    token: SyncTargetToken,
    payload: BackupPayload,
): Int {
    val localExisting = backupManager.existingReferencedPhotos(payload) +
        backupManager.existingReferencedVideos(payload) +
        backupManager.existingReferencedAvatars(payload)
    val alreadyUploaded = configStore.uploadedPhotos()
    val toUpload = localExisting - alreadyUploaded
    if (toUpload.isEmpty()) return 0

    if (toUpload.any { PhotoStore.isValidRelativePath(it) }) ensureWebDavDir(endpoint + "photos/", cfg)
    if (toUpload.any { PhotoStore.isValidVideoPath(it) }) ensureWebDavDir(endpoint + "videos/", cfg)
    if (toUpload.any { PhotoStore.isValidAvatarPath(it) }) ensureWebDavDir(endpoint + "avatars/", cfg)
    var uploadedCount = 0
    for (relPath in toUpload) {
        if (!PhotoStore.isValidMediaPath(relPath)) continue
        val file = backupManager.photoFileOrNull(relPath) ?: continue
        if (!file.exists() || !file.isFile || file.length() <= 0L) continue
        val maxLimit = if (PhotoStore.isValidVideoPath(relPath)) PhotoStore.MAX_VIDEO_BYTES else BackupCodec.DEFAULT_MAX_PHOTO_BYTES
        if (file.length() > maxLimit) {
            throw IllegalArgumentException("媒体文件过大，无法同步：$relPath")
        }
        val req = Request.Builder()
            .url(endpoint + relPath)
            .header("Authorization", webDavAuth(cfg))
            .put(file.asRequestBody(mediaTypeForPhoto(relPath)))
            .build()
        executeSafe(req, cfg.allowLanHttp).use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("上传媒体文件失败（HTTP ${resp.code}）")
        }
        configStore.markPhotosUploaded(token, listOf(relPath))
        uploadedCount++
    }
    return uploadedCount
}


internal fun WebDavSyncManager.isStrongEtag(etag: String?): Boolean {
    val t = etag?.trim() ?: return false
    return t.isNotEmpty() && !t.startsWith("W/", ignoreCase = true)
}

/**
 * 通过 WebDAV PROPFIND (Depth: 1) 列出 v51-heads/ 下各设备的独立家庭状态边车及摘要：
 * - 404 视为尚未建立 v5.1 目录（空列表 + 空摘要）；
 * - 207/200 解析每台设备的 <deviceId>.json.gz 及其 ETag/LastModified/ContentLength 形成稳定摘要；
 * - 任何网络或非预期状态返回 Failed，调用方绝不短路或盲目覆盖。
 */
internal fun WebDavSyncManager.propfindWebDavV51Heads(endpoint: String, cfg: WebDavConfig): V51HeadsListing =
    runCatching {
        val body = """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:getetag/><d:getlastmodified/><d:getcontentlength/></d:prop></d:propfind>"""
            .toRequestBody("application/xml; charset=utf-8".toMediaType())
        val req = Request.Builder()
            .url(endpoint + WebDavSyncManager.WEBDAV_V51_HEADS_PREFIX + "/")
            .header("Authorization", webDavAuth(cfg))
            .header("Depth", "1")
            .method("PROPFIND", body)
            .build()
        executeSafe(req, cfg.allowLanHttp).use { resp ->
            when {
                resp.code == 404 -> V51HeadsListing.Ready(emptyMap())
                resp.code !in 200..299 -> V51HeadsListing.Failed
                else -> {
                    val xml = resp.body.string()
                    val items = linkedMapOf<String, String>()
                    val responseRegex = Regex("<(?:[A-Za-z0-9_-]+:)?response\\b[^>]*>(.*?)</(?:[A-Za-z0-9_-]+:)?response>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                    val hrefRegex = Regex("<(?:[A-Za-z0-9_-]+:)?href\\b[^>]*>([^<]+)</(?:[A-Za-z0-9_-]+:)?href>", RegexOption.IGNORE_CASE)
                    val etagRegex = Regex("<(?:[A-Za-z0-9_-]+:)?getetag\\b[^>]*>([^<]*)</(?:[A-Za-z0-9_-]+:)?getetag>", RegexOption.IGNORE_CASE)
                    val modRegex = Regex("<(?:[A-Za-z0-9_-]+:)?getlastmodified\\b[^>]*>([^<]*)</(?:[A-Za-z0-9_-]+:)?getlastmodified>", RegexOption.IGNORE_CASE)
                    val lenRegex = Regex("<(?:[A-Za-z0-9_-]+:)?getcontentlength\\b[^>]*>([^<]*)</(?:[A-Za-z0-9_-]+:)?getcontentlength>", RegexOption.IGNORE_CASE)
                    for (m in responseRegex.findAll(xml)) {
                        val block = m.groupValues[1]
                        val href = hrefRegex.find(block)?.groupValues?.get(1)?.trim() ?: continue
                        val rawName = href.trimEnd('/').substringAfterLast('/')
                        val fileName = runCatching { java.net.URLDecoder.decode(rawName, "UTF-8") }.getOrDefault(rawName)
                        if (!WebDavSyncManager.V51_HEAD_FILENAME_REGEX.matches(fileName)) continue
                        val relPath = "${WebDavSyncManager.WEBDAV_V51_HEADS_PREFIX}/$fileName"
                        val etag = etagRegex.find(block)?.groupValues?.get(1)?.trim().orEmpty()
                        val mod = modRegex.find(block)?.groupValues?.get(1)?.trim().orEmpty()
                        val len = lenRegex.find(block)?.groupValues?.get(1)?.trim().orEmpty()
                        items[relPath] = "$relPath|$etag|$mod|$len"
                    }
                    V51HeadsListing.Ready(items)
                }
            }
        }
    }.getOrElse { V51HeadsListing.Failed }

/**
 * 单调合并 + 强 ETag 条件写入（If-Match / If-None-Match）WebDAV 兼容边车：
 * 仅在服务端返回强 ETag（非 W/）时附带 If-Match，防止严格 RFC 7232 服务端因弱 ETag 永久返回 412。
 */
internal fun WebDavSyncManager.putWebDavSidecarMonotonic(
    endpoint: String,
    cfg: WebDavConfig,
    fileName: String,
    localPayload: BackupPayload,
): Boolean {
    repeat(3) {
        val remote = fetchWebDavSidecar(endpoint, cfg, fileName)
        if (remote is SidecarFetchResult.Failed) return false
        val toWritePayload = when (remote) {
            is SidecarFetchResult.Present -> {
                val merged = FamilySyncMerger.merge(localPayload, remote.payload).merged
                if (FamilySyncMerger.semanticSignature(merged) == FamilySyncMerger.semanticSignature(remote.payload)) {
                    return true
                }
                merged
            }
            SidecarFetchResult.NotFound -> localPayload
            SidecarFetchResult.Failed -> return false
        }
        val bytes = BackupCodec.encodePayloadGzip(toWritePayload)
        val reqBuilder = Request.Builder()
            .url(endpoint + fileName)
            .header("Authorization", webDavAuth(cfg))
            .put(bytes.toRequestBody("application/gzip".toMediaType()))
        when (remote) {
            is SidecarFetchResult.Present -> if (isStrongEtag(remote.etag)) reqBuilder.header("If-Match", remote.etag!!)
            SidecarFetchResult.NotFound -> reqBuilder.header("If-None-Match", "*")
            SidecarFetchResult.Failed -> return false
        }
        val code = runCatching {
            executeSafe(reqBuilder.build(), cfg.allowLanHttp).use { it.code }
        }.getOrElse { return false }
        if (code in 200..299) return true
        if (code != 412) return false
    }
    return false
}

/**
 * WebDAV 分离增量上传：
 * 使用独立 sync-meta-v2.json（不覆写旧版 sync-meta.json，保证家庭内错峰升级期间 v3.3 旧客户端不报错）。
 */
internal fun WebDavSyncManager.uploadWebDavSplitSnapshot(
    endpoint: String,
    cfg: WebDavConfig,
    token: SyncTargetToken,
    payload: BackupPayload,
    previousV2Snap: RemoteMetaSnapshot?,
): UploadCommitResult {
    ensurePhotosUploadedWebDav(endpoint, cfg, token, payload)
    ensureWebDavDir(endpoint + "states/", cfg)

    val localExisting = backupManager.existingReferencedPhotos(payload) +
        backupManager.existingReferencedVideos(payload) +
        backupManager.existingReferencedAvatars(payload)
    val allRefs = BackupCodec.referencedPhotoPaths(payload) +
        BackupCodec.referencedVideoPaths(payload) +
        BackupCodec.referencedAvatarPaths(payload)
    val cleanPayload = payload.copy(omittedPhotos = allRefs.filter { it !in localExisting })
    val stateBytes = BackupCodec.encodePayloadGzip(cleanPayload)
    val stateRelPath = "states/rev-${UUID.randomUUID()}.json.gz"

    val stateReq = Request.Builder()
        .url(endpoint + stateRelPath)
        .header("Authorization", webDavAuth(cfg))
        .put(stateBytes.toRequestBody("application/gzip".toMediaType()))
        .build()
    executeSafe(stateReq, cfg.allowLanHttp).use { resp ->
        if (!resp.isSuccessful) throw IllegalStateException("上传同步状态失败（HTTP ${resp.code}）")
    }

    // 始终尝试先落盘本设备独占的 v51-heads/<deviceId>.json.gz（先于 sync-meta-v2.json 提交）：
    // - 含家庭扩展数据时严格要求成功；
    // - 不含家庭扩展数据时最佳努力写入，既兼容不支持 MKCOL v51-heads 的老服务端，也在支持的服务器上消除无强 ETag 并发覆盖。
    val writeOwnHead: () -> Unit = {
        ensureWebDavDir(endpoint + WebDavSyncManager.WEBDAV_V51_HEADS_PREFIX + "/", cfg)
        val ownHeadRelPath = "${WebDavSyncManager.WEBDAV_V51_HEADS_PREFIX}/${configStore.deviceId}.json.gz"
        val ownHeadReq = Request.Builder()
            .url(endpoint + ownHeadRelPath)
            .header("Authorization", webDavAuth(cfg))
            .put(stateBytes.toRequestBody("application/gzip".toMediaType()))
            .build()
        executeSafe(ownHeadReq, cfg.allowLanHttp).use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("上传设备独占同步头失败（HTTP ${resp.code}）")
        }
    }
    val hasWeakPreviousEtag = previousV2Snap?.etag?.trimStart()?.startsWith("W/", ignoreCase = true) == true
    if (cleanPayload.hasV51FamilyData() || hasWeakPreviousEtag) {
        writeOwnHead()
    } else {
        runCatching { writeOwnHead() }.onFailure { t ->
            if (t is CancellationException) throw t
        }
    }

    val now = System.currentTimeMillis()
    val summary = "${payload.children.size}位宝宝 · ${payload.careLogs.size}照护 · ${payload.vaccinations.size}疫苗 · ${payload.diary.size}日记 · ${allRefs.size}图"
    val newMeta = WebDavSyncMeta(
        version = 3,
        format = WebDavSyncMeta.FORMAT_SPLIT,
        updatedAt = now,
        deviceId = configStore.deviceId,
        summary = summary,
        zipFile = "",
        previousZipFile = null,
        stateFile = stateRelPath,
        previousStateFile = previousV2Snap?.meta?.stateFile?.takeIf { it.isNotBlank() },
    )
    val metaBytes = json.encodeToString(newMeta).toByteArray(Charsets.UTF_8)
    val metaBuilder = Request.Builder()
        .url(endpoint + WebDavSyncManager.META_V2_FILE)
        .header("Authorization", webDavAuth(cfg))
        .put(metaBytes.toRequestBody("application/json; charset=utf-8".toMediaType()))
    when {
        previousV2Snap == null -> metaBuilder.header("If-None-Match", "*")
        !previousV2Snap.etag.isNullOrBlank() &&
            !previousV2Snap.etag.trimStart().startsWith("W/", ignoreCase = true) ->
            metaBuilder.header("If-Match", previousV2Snap.etag)
    }
    val committed = executeSafe(metaBuilder.build(), cfg.allowLanHttp).use { resp ->
        if (resp.code == 412) false
        else if (resp.isSuccessful) true
        else throw IllegalStateException("提交同步元信息失败（HTTP ${resp.code}）")
    }
    if (!committed) {
        runCatching {
            executeSafe(
                Request.Builder().url(endpoint + stateRelPath).header("Authorization", webDavAuth(cfg)).delete().build(),
                cfg.allowLanHttp,
            ).close()
        }
        return UploadCommitResult(false, "", "")
    }

    var sidecarFailed = false
    if (cleanPayload.hasV39OnlyData()) {
        if (!putWebDavSidecarMonotonic(endpoint, cfg, WebDavSyncManager.WEBDAV_V39_SIDECAR, cleanPayload)) {
            sidecarFailed = true
        }
    }
    if (cleanPayload.hasV50VideoData()) {
        if (!putWebDavSidecarMonotonic(endpoint, cfg, WebDavSyncManager.WEBDAV_V50_VIDEO_SIDECAR, cleanPayload)) {
            sidecarFailed = true
        }
    }

    val obsoleteState = previousV2Snap?.meta?.previousStateFile
    if (!obsoleteState.isNullOrBlank() &&
        obsoleteState != stateRelPath &&
        obsoleteState != previousV2Snap.meta.stateFile &&
        WebDavSyncPolicy.isSafeRemoteStatePath(obsoleteState)
    ) {
        runCatching {
            executeSafe(
                Request.Builder().url(endpoint + obsoleteState).header("Authorization", webDavAuth(cfg)).delete().build(),
                cfg.allowLanHttp,
            ).close()
        }
    }

    return UploadCommitResult(true, summary, stateRelPath, sidecarFailed = sidecarFailed)
}


internal suspend fun WebDavSyncManager.syncWebDavSplit(
    endpoint: String,
    cfg: WebDavConfig,
    token: SyncTargetToken,
    onRemoteMerged: ((before: BackupPayload, after: BackupPayload) -> Unit)? = null,
): InternalSyncOutcome {
    // 稳态空闲轮询不预先发 MKCOL（节省 50% 空闲 HTTP 请求），仅在首次建目录或写提交前按需创建
    repeat(3) { attempt ->
        val stagingRoot = File(context.cacheDir, "family_sync_stage_${UUID.randomUUID()}")
        try {
            stagingRoot.mkdirs()
            val genBeforeSync = prefs?.localMutationGeneration?.value ?: -1L
            val protocolUpgraded = (prefs?.syncProtocolLevel() ?: WebDavSyncManager.CURRENT_SYNC_PROTOCOL_LEVEL) < WebDavSyncManager.CURRENT_SYNC_PROTOCOL_LEVEL
            val remoteV2Snap = fetchWebDavMeta(endpoint, cfg, WebDavSyncManager.META_V2_FILE)
            val v51HeadsListing = propfindWebDavV51Heads(endpoint, cfg)
            val v51HeadsUnchanged = v51HeadsListing is V51HeadsListing.Ready &&
                v51HeadsListing.digest == configStore.lastSyncedV51HeadsDigest()
            if (!protocolUpgraded &&
                v51HeadsUnchanged &&
                remoteV2Snap != null &&
                remoteV2Snap.meta.isSplit &&
                !configStore.shouldForceReuploadPhotos() &&
                genBeforeSync >= 0L &&
                genBeforeSync == configStore.lastVerifiedMutationGeneration() &&
                remoteV2Snap.meta.revisionKey.isNotBlank() &&
                remoteV2Snap.meta.revisionKey == configStore.lastSyncedRemoteZip()
            ) {
                val now = System.currentTimeMillis()
                val cachedFp = configStore.lastSyncedLocalFingerprint()
                configStore.updateLastSyncAt(token, now)
                return InternalSyncOutcome.Verified(
                    result = SyncResult.Success("已是最新，与家人数据一致", now),
                    verifiedFingerprint = cachedFp,
                    verifiedMutationGen = genBeforeSync,
                )
            }

            val localPayload = backupManager.buildPayload()
            val localFp = computeLocalFingerprint(localPayload)
            val missingLocal = backupManager.missingReferencedPhotos(localPayload) +
                backupManager.missingReferencedVideos(localPayload) +
                backupManager.missingReferencedAvatars(localPayload)
            val allExistingMedia = backupManager.existingReferencedPhotos(localPayload) +
                backupManager.existingReferencedVideos(localPayload) +
                backupManager.existingReferencedAvatars(localPayload)
            val unuploadedLocal = allExistingMedia - configStore.uploadedPhotos()

            if (!protocolUpgraded &&
                v51HeadsUnchanged &&
                remoteV2Snap != null &&
                remoteV2Snap.meta.isSplit &&
                missingLocal.isEmpty() &&
                unuploadedLocal.isEmpty() &&
                WebDavSyncPolicy.canSkipDownload(
                    remoteZipFile = remoteV2Snap.meta.revisionKey,
                    lastSyncedRemoteZip = configStore.lastSyncedRemoteZip(),
                    localFingerprint = localFp,
                    lastSyncedLocalFingerprint = configStore.lastSyncedLocalFingerprint(),
                )
            ) {
                val now = System.currentTimeMillis()
                configStore.updateLastSyncAt(token, now)
                return InternalSyncOutcome.Verified(
                    result = SyncResult.Success("已是最新，与家人数据一致", now),
                    verifiedFingerprint = localFp,
                    verifiedMutationGen = genBeforeSync,
                )
            }

            if (remoteV2Snap == null) {
                ensureWebDavDir(endpoint, cfg)
                // 首次从旧版 sync-meta.json 迁移：保留旧版文件不动以兼容未升级的旧端，写入独立 sync-meta-v2.json
                val legacySnap = fetchWebDavMeta(endpoint, cfg, WebDavSyncManager.META_FILE)
                val migratedRevisions = mutableListOf<String>()
                var usedLegacyFallback = false
                if (legacySnap != null && !legacySnap.meta.isSplit) {
                    val recovered = downloadLegacyZipWithFallback(endpoint, cfg, legacySnap.meta, stagingRoot)
                    if (recovered != null) {
                        ensureTokenCurrent(token)
                        usedLegacyFallback = recovered.first != legacySnap.meta.zipFile
                        backupManager.reconcileAndApplyRemoteMerge(recovered.second.payload, recovered.second.stagedPhotosDir, onRemoteMerged)
                        migratedRevisions.add(recovered.first)
                    } else if (legacySnap.meta.zipFile.isNotBlank()) {
                        return InternalSyncOutcome.Failed(
                            SyncResult.Error("旧版云端备份暂不可读，已保护原数据未覆盖，请稍后重试"),
                        )
                    }
                }
                ensureTokenCurrent(token)
                val genBeforeFreshLocal = prefs?.localMutationGeneration?.value ?: -1L
                val freshLocal = backupManager.buildPayload()
                val freshFp = computeLocalFingerprint(freshLocal)
                val commit = uploadWebDavSplitSnapshot(endpoint, cfg, token, freshLocal, null)
                if (!commit.committed && attempt < 2) return@repeat
                if (!commit.committed) {
                    return InternalSyncOutcome.Failed(SyncResult.Error("另一位家人正在同时同步，请稍后重试"))
                }
                val now = System.currentTimeMillis()
                val isPartialCommit = usedLegacyFallback || commit.sidecarFailed
                if (!isPartialCommit) {
                    // 仅确认本次自己成功写入的 head（绝不盲目确认上传窗口期间其他设备并发写入的新 head）
                    val ownHeadKey = "${WebDavSyncManager.WEBDAV_V51_HEADS_PREFIX}/${configStore.deviceId}.json.gz"
                    val ackEntries = linkedMapOf<String, String>()
                    if (freshLocal.hasV51FamilyData()) {
                        val afterHeads = propfindWebDavV51Heads(endpoint, cfg)
                        if (afterHeads is V51HeadsListing.Ready) {
                            afterHeads.entries[ownHeadKey]?.let { ackEntries[ownHeadKey] = it }
                        }
                    }
                    configStore.saveLastSyncedV51HeadsDigest(token, V51HeadsListing.Ready.computeDigest(ackEntries))
                    configStore.recordSyncedState(token, commit.revisionKey, freshFp, now, migratedRevisions)
                }
                val prefix = if (legacySnap != null) "已升级轻量增量同步" else "首次云同步完成"
                val success = SyncResult.Success("$prefix：${commit.summary}", now)
                return if (isPartialCommit) {
                    InternalSyncOutcome.Partial(
                        success,
                        if (commit.sidecarFailed) "扩展边车写入未完成，下次同步将自动补写" else "部分旧版备份不可读，已回退恢复",
                    )
                } else {
                    InternalSyncOutcome.Verified(success, freshFp, verifiedMutationGen = genBeforeFreshLocal)
                }
            } else {
                val recoveredState = downloadSplitStateWithFallback(endpoint, cfg, remoteV2Snap.meta)
                    ?: return InternalSyncOutcome.Failed(
                        SyncResult.Error("远端状态文件暂时不可用，已保护云端备份不覆盖，请稍后重试"),
                    )
                if (v51HeadsListing !is V51HeadsListing.Ready) {
                    return InternalSyncOutcome.Failed(
                        SyncResult.Error("远端家庭成员扩展目录暂时不可读，已保护云端数据未覆盖，请稍后重试"),
                    )
                }
                val (resolvedStateKey, rawRemotePayload) = recoveredState
                val sidecarRes = fetchWebDavSidecar(endpoint, cfg, WebDavSyncManager.WEBDAV_V39_SIDECAR)
                val videoSidecarRes = fetchWebDavSidecar(endpoint, cfg, WebDavSyncManager.WEBDAV_V50_VIDEO_SIDECAR)
                val legacyV51SidecarRes = fetchWebDavSidecar(endpoint, cfg, WebDavSyncManager.WEBDAV_V51_FAMILY_SIDECAR)
                if (sidecarRes is SidecarFetchResult.Failed ||
                    videoSidecarRes is SidecarFetchResult.Failed ||
                    legacyV51SidecarRes is SidecarFetchResult.Failed
                ) {
                    return InternalSyncOutcome.Failed(
                        SyncResult.Error("远端扩展状态文件暂时不可读，已保护云端数据未覆盖，请稍后重试"),
                    )
                }
                var remotePayload = if (sidecarRes is SidecarFetchResult.Present) {
                    FamilySyncMerger.merge(rawRemotePayload, sidecarRes.payload).merged
                } else {
                    rawRemotePayload
                }
                if (videoSidecarRes is SidecarFetchResult.Present) {
                    remotePayload = FamilySyncMerger.merge(remotePayload, videoSidecarRes.payload).merged
                }
                if (legacyV51SidecarRes is SidecarFetchResult.Present) {
                    remotePayload = FamilySyncMerger.merge(remotePayload, legacyV51SidecarRes.payload).merged
                }
                val ownV51HeadKey = "${WebDavSyncManager.WEBDAV_V51_HEADS_PREFIX}/${configStore.deviceId}.json.gz"
                var ownRemoteV51Payload: BackupPayload? = null
                for (headRelPath in v51HeadsListing.headFiles) {
                    val headRes = fetchWebDavSidecar(endpoint, cfg, headRelPath)
                    when (headRes) {
                        is SidecarFetchResult.Failed -> return InternalSyncOutcome.Failed(
                            SyncResult.Error("远端家庭成员扩展状态暂时不可读，已保护云端数据未覆盖，请稍后重试"),
                        )
                        is SidecarFetchResult.Present -> {
                            if (headRelPath == ownV51HeadKey) ownRemoteV51Payload = headRes.payload
                            remotePayload = FamilySyncMerger.merge(remotePayload, headRes.payload).merged
                        }
                        SidecarFetchResult.NotFound -> Unit
                    }
                }

                ensureTokenCurrent(token)
                val mergeRes = backupManager.reconcileAndApplyRemoteMerge(remotePayload, null, onRemoteMerged)
                val postMergeSemanticSig = FamilySyncMerger.semanticSignature(mergeRes.merged)
                val stillMissing = backupManager.missingReferencedPhotos(mergeRes.merged) +
                    backupManager.missingReferencedVideos(mergeRes.merged) +
                    backupManager.missingReferencedAvatars(mergeRes.merged)
                ensureTokenCurrent(token)
                val (downloadedPhotos, failedPhotoDownloads) = downloadMissingPhotos(endpoint, cfg, token, stillMissing)

                ensureTokenCurrent(token)
                val genBeforeFinalSnapshot = prefs?.localMutationGeneration?.value ?: -1L
                val finalLocal = backupManager.buildPayload()
                val finalFp = computeLocalFingerprint(finalLocal)
                val localEditedDuringDownload = FamilySyncMerger.semanticSignature(finalLocal) != postMergeSemanticSig
                val allFinalMedia = backupManager.existingReferencedPhotos(finalLocal) +
                    backupManager.existingReferencedVideos(finalLocal) +
                    backupManager.existingReferencedAvatars(finalLocal)
                val hasUnuploaded = (allFinalMedia - configStore.uploadedPhotos()).isNotEmpty()
                val usedFallbackState = resolvedStateKey != remoteV2Snap.meta.stateFile
                val v39SidecarStale = finalLocal.hasV39OnlyData() && (
                    sidecarRes !is SidecarFetchResult.Present ||
                        FamilySyncMerger.merge(sidecarRes.payload, finalLocal).localNeedsUpdate
                    )
                val v50SidecarStale = finalLocal.hasV50VideoData() && (
                    videoSidecarRes !is SidecarFetchResult.Present ||
                        FamilySyncMerger.merge(videoSidecarRes.payload, finalLocal).localNeedsUpdate
                    )
                val v51SidecarStale = finalLocal.hasV51FamilyData() && (
                    ownRemoteV51Payload == null ||
                        FamilySyncMerger.merge(ownRemoteV51Payload, finalLocal).localNeedsUpdate
                    )
                val needsSidecarBackfill = v39SidecarStale || v50SidecarStale || v51SidecarStale
                val isPartialRead = usedFallbackState || failedPhotoDownloads > 0

                if (mergeRes.remoteNeedsUpdate || localEditedDuringDownload || hasUnuploaded || usedFallbackState || needsSidecarBackfill) {
                    ensureTokenCurrent(token)
                    ensureWebDavDir(endpoint, cfg)
                    val commit = uploadWebDavSplitSnapshot(endpoint, cfg, token, finalLocal, remoteV2Snap)
                    if (!commit.committed && attempt < 2) return@repeat
                    if (!commit.committed) {
                        return InternalSyncOutcome.Failed(SyncResult.Error("另一位家人正在同时同步，请稍后重试"))
                    }
                    val now = System.currentTimeMillis()
                    val isPartialOverall = isPartialRead || commit.sidecarFailed
                    if (!isPartialOverall) {
                        // 仅确认本次已实际读取合并的远端 head + 自己刚写入的 head，防漏读并发新 head
                        val ackEntries = v51HeadsListing.entries.toMutableMap()
                        if (finalLocal.hasV51FamilyData()) {
                            val afterHeads = propfindWebDavV51Heads(endpoint, cfg)
                            if (afterHeads is V51HeadsListing.Ready) {
                                afterHeads.entries[ownV51HeadKey]?.let { ackEntries[ownV51HeadKey] = it }
                            }
                        }
                        configStore.saveLastSyncedV51HeadsDigest(token, V51HeadsListing.Ready.computeDigest(ackEntries))
                        configStore.recordSyncedState(token, commit.revisionKey, finalFp, now, listOf(resolvedStateKey))
                    }
                    val verb = if (mergeRes.localNeedsUpdate || downloadedPhotos > 0) "已双向合并" else "已增量同步"
                    val success = SyncResult.Success("$verb：${commit.summary}", now)
                    return if (isPartialOverall) {
                        InternalSyncOutcome.Partial(
                            success,
                            when {
                                failedPhotoDownloads > 0 -> "有 ${failedPhotoDownloads} 个媒体文件暂未下载成功"
                                commit.sidecarFailed -> "扩展边车写入未完成，下次同步将自动补写"
                                else -> "远端最新快照缺失，已回退旧快照合并"
                            },
                        )
                    } else {
                        InternalSyncOutcome.Verified(success, finalFp, verifiedMutationGen = genBeforeFinalSnapshot)
                    }
                } else {
                    val now = System.currentTimeMillis()
                    if (!isPartialRead) {
                        configStore.saveLastSyncedV51HeadsDigest(token, v51HeadsListing.digest)
                        configStore.recordSyncedState(token, remoteV2Snap.meta.revisionKey, finalFp, now, listOf(resolvedStateKey))
                    }
                    val msg = when {
                        failedPhotoDownloads > 0 -> "记录已合并，但有 ${failedPhotoDownloads} 个媒体文件暂未下载成功"
                        mergeRes.localNeedsUpdate || downloadedPhotos > 0 ->
                            "已同步家人新记录（共 ${finalLocal.careLogs.size} 条照护、${finalLocal.diary.size} 篇日记）"
                        else -> "已是最新，与家人数据一致"
                    }
                    val success = SyncResult.Success(msg, now)
                    return if (isPartialRead) {
                        InternalSyncOutcome.Partial(success, msg)
                    } else {
                        InternalSyncOutcome.Verified(success, finalFp, verifiedMutationGen = genBeforeFinalSnapshot)
                    }
                }
            }
        } finally {
            stagingRoot.deleteRecursively()
        }
    }
    return InternalSyncOutcome.Failed(SyncResult.Error("同步未完成，请稍后重试"))
}

/**
 * S3 / 七牛云分离增量双向合并：
 * - 空闲无变动：仅 1 次 ListObjectsV2(heads-v2/) ETag 短路返回；
 * - 仅在成功读取并合并某设备 stateFile 后才确认其 ETag（失败时下次自动重试）；
 * - 保留按天低频发现旧版 heads/（兼容迟到升级的旧端）并验证恢复成功后再清理旧大包；
 * - 按天保守回收云端无任何快照引用的已删照片（带 24h 安全期），防止存储长期堆积。
 */

internal fun WebDavSyncManager.fetchWebDavSidecar(endpoint: String, cfg: WebDavConfig, fileName: String): SidecarFetchResult =
    runCatching {
        val req = Request.Builder()
            .url(endpoint + fileName)
            .header("Authorization", webDavAuth(cfg))
            .get()
            .build()
        executeSafe(req, cfg.allowLanHttp).use { resp ->
            when {
                resp.code == 404 -> SidecarFetchResult.NotFound
                !resp.isSuccessful -> SidecarFetchResult.Failed
                else -> SidecarFetchResult.Present(
                    payload = BackupCodec.decodePayloadGzip(resp.body.byteStream()),
                    etag = resp.header("ETag"),
                )
            }
        }
    }.getOrElse { SidecarFetchResult.Failed }

