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


// ==================== S3 / 七牛云 Kodo 传输 ====================
internal fun WebDavSyncManager.s3SignedRequest(
    method: String,
    url: String,
    cfg: WebDavConfig,
    payloadSha256Hex: String = S3SigV4.EMPTY_PAYLOAD_SHA256,
    extraSignedHeaders: Map<String, String> = emptyMap(),
): Request.Builder {
    val headers = S3SigV4.signHeaders(
        method = method,
        url = url,
        region = cfg.s3Region.trim(),
        accessKey = cfg.username.trim(),
        secretKey = cfg.password,
        payloadSha256Hex = payloadSha256Hex,
        extraSignedHeaders = extraSignedHeaders,
    )
    val b = Request.Builder().url(url)
    headers.forEach { (k, v) -> b.header(k, v) }
    return b
}

internal fun WebDavSyncManager.s3ObjectUrl(endpoint: String, cfg: WebDavConfig, relKey: String): String =
    S3SigV4.buildObjectUrl(endpoint, cfg.s3Bucket, cfg.s3Prefix, relKey)

internal fun WebDavSyncManager.deleteS3ObjectQuietly(endpoint: String, cfg: WebDavConfig, relKey: String) {
    deleteS3ObjectConfirmed(endpoint, cfg, relKey)
}

/** 仅当远端确认删除成功或对象已不存在（404）时返回 true */
internal fun WebDavSyncManager.deleteS3ObjectConfirmed(endpoint: String, cfg: WebDavConfig, relKey: String): Boolean =
    runCatching {
        val delUrl = s3ObjectUrl(endpoint, cfg, relKey)
        executeSafe(s3SignedRequest("DELETE", delUrl, cfg).delete().build(), cfg.allowLanHttp).use { resp ->
            resp.code in listOf(200, 202, 204, 404)
        }
    }.getOrDefault(false)

internal fun WebDavSyncManager.checkS3Bucket(endpoint: String, cfg: WebDavConfig) {
    val bucketUrl = S3SigV4.buildObjectUrl(endpoint, cfg.s3Bucket, "", "")
    val req = s3SignedRequest("HEAD", bucketUrl, cfg).head().build()
    executeSafe(req, cfg.allowLanHttp).use { resp ->
        if (resp.code !in listOf(200, 204)) {
            val hint = when (resp.code) {
                401, 403 -> "（鉴权失败，请核对 AccessKey / SecretKey 及空间权限）"
                404 -> "（空间名不存在或区域选择不正确）"
                else -> ""
            }
            throw IllegalStateException("连接存储空间失败：HTTP ${resp.code}$hint")
        }
    }
}

internal fun WebDavSyncManager.listAllS3ObjectsWithMeta(
    endpoint: String,
    cfg: WebDavConfig,
    subPrefix: String,
    maxPages: Int = 50,
): S3ListResult {
    val fullPrefix = cfg.s3Prefix.trim().trim('/')
    val results = mutableListOf<S3ObjectEntry>()
    val seenTokens = mutableSetOf<String>()
    var token: String? = null
    var firstPageServerDate: Instant? = null
    for (pageIndex in 0 until maxPages) {
        val listUrl = S3SigV4.buildListObjectsV2Url(endpoint, cfg.s3Bucket, cfg.s3Prefix, subPrefix, token)
        val req = s3SignedRequest("GET", listUrl, cfg).get().build()
        val (page, pageServerDate) = executeSafe(req, cfg.allowLanHttp).use { resp ->
            val serverDate = S3SigV4.parseHttpDateOrNull(resp.header("Date"))
            val parsed = when (resp.code) {
                200 -> S3SigV4.parseListObjectsV2(resp.body.string())
                404 -> {
                    if (pageIndex == 0) {
                        S3ListPage(emptyList(), null, isTruncated = false, isValidListResult = true)
                    } else {
                        return S3ListResult(results, complete = false, firstPageServerDate = firstPageServerDate)
                    }
                }
                401, 403 -> throw IllegalStateException("S3 鉴权失败（HTTP ${resp.code}），请核对 AK/SK")
                else -> throw IllegalStateException("列举远端目录失败（HTTP ${resp.code}）")
            }
            parsed to serverDate
        }
        if (!page.isValidListResult) {
            return S3ListResult(results, complete = false, firstPageServerDate = firstPageServerDate)
        }
        if (pageIndex == 0) {
            firstPageServerDate = pageServerDate
        }
        for (entry in page.entries) {
            val rel = if (fullPrefix.isNotEmpty() && entry.key.startsWith("$fullPrefix/")) {
                entry.key.removePrefix("$fullPrefix/")
            } else {
                entry.key
            }
            results.add(entry.copy(key = rel, etag = WebDavSyncPolicy.normalizeEtag(entry.etag)))
        }
        if (!page.isTruncated) {
            return S3ListResult(results, complete = true, firstPageServerDate = firstPageServerDate)
        }
        val next = page.nextContinuationToken
        if (next.isNullOrBlank() || !seenTokens.add(next)) {
            return S3ListResult(results, complete = false, firstPageServerDate = firstPageServerDate)
        }
        token = next
    }
    return S3ListResult(results, complete = false, firstPageServerDate = firstPageServerDate)
}

internal fun WebDavSyncManager.listAllS3Objects(
    endpoint: String,
    cfg: WebDavConfig,
    subPrefix: String,
): List<S3ObjectEntry> = listAllS3ObjectsWithMeta(endpoint, cfg, subPrefix).entries

internal fun WebDavSyncManager.fetchS3Meta(endpoint: String, cfg: WebDavConfig, relKey: String = WebDavSyncManager.META_FILE): RemoteMetaSnapshot? {
    val url = s3ObjectUrl(endpoint, cfg, relKey)
    val req = s3SignedRequest("GET", url, cfg).get().build()
    executeSafe(req, cfg.allowLanHttp).use { resp ->
        return when (resp.code) {
            200 -> RemoteMetaSnapshot(
                meta = json.decodeFromString(resp.body.string()),
                etag = WebDavSyncPolicy.normalizeEtag(resp.header("ETag")),
                headRelKey = relKey,
            )
            404 -> null
            401, 403 -> throw IllegalStateException("S3 鉴权失败（HTTP ${resp.code}），请核对 AK/SK")
            else -> throw IllegalStateException("读取远端元信息失败（HTTP ${resp.code}）")
        }
    }
}

/** 仅上传云端尚不存在的新增照片（离线恢复后强制全量重传以刷新远端对象与时间戳，缓存绑定 SyncTargetToken） */
internal fun WebDavSyncManager.ensurePhotosUploadedS3(
    endpoint: String,
    cfg: WebDavConfig,
    token: SyncTargetToken,
    payload: BackupPayload,
): Int {
    val localExisting = backupManager.existingReferencedPhotos(payload) +
        backupManager.existingReferencedVideos(payload) +
        backupManager.existingReferencedAvatars(payload)
    if (localExisting.isEmpty()) {
        if (configStore.shouldForceReuploadPhotos()) configStore.clearForceReuploadPhotos(token)
        return 0
    }

    val forceReupload = configStore.shouldForceReuploadPhotos()
    val remoteByKey: Map<String, S3ObjectEntry> = if (forceReupload || !configStore.isPhotosSeededFromRemote()) {
        val photosRes = listAllS3ObjectsWithMeta(endpoint, cfg, "photos")
        val videosRes = listAllS3ObjectsWithMeta(endpoint, cfg, "videos")
        val avatarsRes = listAllS3ObjectsWithMeta(endpoint, cfg, "avatars")
        val remotePhotos = photosRes.entries.filter { PhotoStore.isValidRelativePath(it.key) }
        val remoteVideos = videosRes.entries.filter { PhotoStore.isValidVideoPath(it.key) }
        val remoteAvatars = avatarsRes.entries.filter { PhotoStore.isValidAvatarPath(it.key) }
        val allRemote = remotePhotos + remoteVideos + remoteAvatars
        if (!forceReupload) {
            configStore.markPhotosUploaded(token, allRemote.map { it.key })
            if (photosRes.complete && videosRes.complete && avatarsRes.complete) {
                configStore.setPhotosSeededFromRemote(token, true)
            }
        }
        allRemote.associateBy { it.key }
    } else {
        emptyMap()
    }

    // 无论普通模式还是本地恢复强制校验模式，均跳过本轮已验证/已上传的文件，支持暂停后按文件断点续传
    val alreadyVerified = configStore.uploadedPhotos()
    val toProcess = localExisting - alreadyVerified
    if (toProcess.isEmpty()) {
        if (forceReupload) configStore.clearForceReuploadPhotos(token)
        return 0
    }

    var uploadedCount = 0
    transferMedia(toProcess, { configStore.markPhotosUploaded(token, it) }) { relPath ->
        if (!configStore.isCurrentToken(token)) throw TargetChangedCancellationException()
        if (configStore.isSyncPaused()) throw UserPausedCancellationException()
        val file = backupManager.photoFileOrNull(relPath) ?: return@transferMedia false
        if (!file.exists() || !file.isFile || file.length() <= 0L) return@transferMedia false
        val maxLimit = if (PhotoStore.isValidVideoPath(relPath)) PhotoStore.MAX_VIDEO_BYTES else BackupCodec.DEFAULT_MAX_PHOTO_BYTES
        if (file.length() > maxLimit) {
            throw IllegalArgumentException("媒体文件过大，无法同步：$relPath")
        }
        val url = s3ObjectUrl(endpoint, cfg, relPath)
        val sha = backupManager.sha256OfMediaCached(relPath, file)

        // 本地恢复后若远端已存在同名对象，发 HEAD 同时校验 Content-Length 与 x-amz-meta-sha256，严格一致才免重传
        if (forceReupload) {
            val remoteEntry = remoteByKey[relPath]
            val sizeMatches = remoteEntry != null && (remoteEntry.size < 0L || remoteEntry.size == file.length())
            if (sizeMatches) {
                val remoteMatchesSha = runCatching {
                    executeSafe(s3SignedRequest("HEAD", url, cfg).head().build(), cfg.allowLanHttp).use { headResp ->
                        val headLen = headResp.header("Content-Length")?.toLongOrNull()
                        headResp.code == 200 &&
                            headLen == file.length() &&
                            headResp.header("x-amz-meta-sha256")?.equals(sha, ignoreCase = true) == true
                    }
                }.getOrElse { t ->
                    if (t is CancellationException) throw t
                    false
                }
                if (remoteMatchesSha) {
                    return@transferMedia true
                }
            }
        }

        if (configStore.isSyncPaused()) throw UserPausedCancellationException()
        executeSafe(
            s3SignedRequest(
                method = "PUT",
                url = url,
                cfg = cfg,
                payloadSha256Hex = sha,
                extraSignedHeaders = mapOf("x-amz-meta-sha256" to sha),
            ).put(file.asRequestBody(mediaTypeForPhoto(relPath))).build(),
            cfg.allowLanHttp,
        ).use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("上传媒体文件失败（HTTP ${resp.code}）")
        }
        uploadedCount++
        true
    }
    if (forceReupload) {
        configStore.clearForceReuploadPhotos(token)
    }
    return uploadedCount
}

/**
 * 按天保守回收云端已无任何保留快照引用的孤儿照片（带 24 小时服务端时间安全期与双检守卫）：
 * 1. 先快照 heads-v2/ ETag，再列出 photos/ 候选并从首屏 HTTP Date 锚定 serverNow；
 * 2. 再列出并读取 states/ 下全部保留状态包；若服务端时间缺失、任一列表分页不完整或任一状态不可读则直接放弃（0 删除）；
 * 3. 真正删除前再次复核 heads-v2/ ETag 与 states/ 列表未发生变化，防止与并发发布/恢复撞车；
 * 4. 仅删除满足 lastModified <= serverNow - 24h 且无任何引用的合法照片，并仅对确认删除/404 的项清理本地已传缓存。
 */
private const val S3_ORPHAN_MEDIA_GC_ENABLED = false

internal fun WebDavSyncManager.reclaimOrphanedCloudPhotosS3(
    endpoint: String,
    cfg: WebDavConfig,
    token: SyncTargetToken,
    currentMergedPayload: BackupPayload,
): Boolean {
    // 暂禁用自动物理删除 S3 孤儿媒体：防止另一台设备本地恢复并命中 HEAD 去重后、尚未发布新 head 前的窗口期被误删。
    // 直接返回 false，避免每日白耗两轮全桶 ListObjectsV2 请求并保留待回收脏标记。
    if (!S3_ORPHAN_MEDIA_GC_ENABLED) return false
    if (!configStore.isCurrentToken(token)) return false

    val headsBefore = listAllS3ObjectsWithMeta(endpoint, cfg, WebDavSyncManager.HEADS_V2_PREFIX)
    if (!headsBefore.complete) return false
    val headsEtagBefore = headsBefore.entries
        .filter { WebDavSyncManager.HEAD_V2_KEY_REGEX.matches(it.key) }
        .associate { it.key to it.etag }

    val photoList = listAllS3ObjectsWithMeta(endpoint, cfg, "photos")
    val videoList = listAllS3ObjectsWithMeta(endpoint, cfg, "videos")
    val avatarList = listAllS3ObjectsWithMeta(endpoint, cfg, "avatars")
    val serverNow = photoList.firstPageServerDate ?: videoList.firstPageServerDate ?: avatarList.firstPageServerDate
    if (!photoList.complete || !videoList.complete || !avatarList.complete || serverNow == null) return false

    val stateList = listAllS3ObjectsWithMeta(endpoint, cfg, "states")
    if (!stateList.complete) return false

    val stateObjects = stateList.entries.filter { WebDavSyncPolicy.isSafeRemoteStatePath(it.key) }
    if (stateObjects.isEmpty()) return false
    val stateKeysBefore = stateObjects.map { it.key }.toSet()

    val protectedPhotos = (BackupCodec.referencedPhotoPaths(currentMergedPayload) +
        BackupCodec.referencedVideoPaths(currentMergedPayload) +
        BackupCodec.referencedAvatarPaths(currentMergedPayload)).toMutableSet()
    for (stateObj in stateObjects) {
        if (!configStore.isCurrentToken(token)) return false
        val cachedRefs = statePhotoRefsCache[stateObj.key]
        if (cachedRefs != null) {
            protectedPhotos.addAll(cachedRefs)
        } else {
            val payload = runCatching { downloadRemoteStateGzip(endpoint, cfg, stateObj.key) }.getOrNull()
                ?: return false // 任一保留状态包不可读则放弃本次 GC，安全第一
            val refs = (BackupCodec.referencedPhotoPaths(payload) +
                BackupCodec.referencedVideoPaths(payload) +
                BackupCodec.referencedAvatarPaths(payload)).toSet()
            statePhotoRefsCache[stateObj.key] = refs
            protectedPhotos.addAll(refs)
        }
    }

    val decision = S3PhotoGcPolicy.selectDeletableOrphans(
        photoEntries = photoList.entries + videoList.entries + avatarList.entries,
        serverNow = serverNow,
        protectedPhotoPaths = protectedPhotos,
        photosInventoryComplete = photoList.complete && videoList.complete && avatarList.complete,
        statesInventoryComplete = stateList.complete,
    )
    if (decision.skippedReason != null) return false
    if (decision.deletableKeys.isEmpty()) return true

    // 删除前二次复核：若扫描期间有其他设备提交了新 head 或新 state，或目标已切换，立即放弃本次删除
    if (!configStore.isCurrentToken(token)) return false
    val headsAfter = listAllS3ObjectsWithMeta(endpoint, cfg, WebDavSyncManager.HEADS_V2_PREFIX)
    if (!headsAfter.complete) return false
    val headsEtagAfter = headsAfter.entries
        .filter { WebDavSyncManager.HEAD_V2_KEY_REGEX.matches(it.key) }
        .associate { it.key to it.etag }
    if (headsEtagAfter != headsEtagBefore) return false

    val statesAfter = listAllS3ObjectsWithMeta(endpoint, cfg, "states")
    if (!statesAfter.complete) return false
    val stateKeysAfter = statesAfter.entries
        .filter { WebDavSyncPolicy.isSafeRemoteStatePath(it.key) }
        .map { it.key }
        .toSet()
    if (stateKeysAfter != stateKeysBefore) return false

    // 暂禁用自动物理删除 S3 孤儿媒体：防止另一台设备本地恢复并命中 HEAD 去重后、尚未发布新 head 前的窗口期被误删。
    // 返回 false 以保留待回收脏标记且避免假标记本日已清理。
    return false
}

/**
 * S3 分离增量发布：
 * 1. 先上传尚未在云端的新照片（独立 photos/<name>）；
 * 2. 再上传极小的 gzip 纯数据状态包（states/rev-xxx.json.gz，约 5–30 KB）；
 * 3. 原子更新本设备独占头 heads-v2/<deviceId>.json；
 * 4. 清理本设备上上代旧状态包（保留紧邻上一代防竞态）。
 */
internal fun WebDavSyncManager.publishS3SplitHead(
    endpoint: String,
    cfg: WebDavConfig,
    token: SyncTargetToken,
    payload: BackupPayload,
    previousOwnStateFile: String?,
    obsoleteOwnStateFile: String?,
): SplitPublishResult {
    val uploadedPhotoCount = ensurePhotosUploadedS3(endpoint, cfg, token, payload)

    val localExisting = backupManager.existingReferencedPhotos(payload) +
        backupManager.existingReferencedVideos(payload) +
        backupManager.existingReferencedAvatars(payload)
    val allRefs = BackupCodec.referencedPhotoPaths(payload) +
        BackupCodec.referencedVideoPaths(payload) +
        BackupCodec.referencedAvatarPaths(payload)
    val missingLocal = allRefs.filter { it !in localExisting }
    val cleanPayload = payload.copy(omittedPhotos = missingLocal)

    val stateBytes = BackupCodec.encodePayloadGzip(cleanPayload)
    val stateRelPath = "states/rev-${UUID.randomUUID()}.json.gz"
    val stateUrl = s3ObjectUrl(endpoint, cfg, stateRelPath)
    val stateSha = S3SigV4.sha256Hex(stateBytes)
    executeSafe(
        s3SignedRequest("PUT", stateUrl, cfg, stateSha)
            .put(stateBytes.toRequestBody("application/gzip".toMediaType()))
            .build(),
        cfg.allowLanHttp,
    ).use { resp ->
        if (!resp.isSuccessful) throw IllegalStateException("上传同步状态失败（HTTP ${resp.code}）")
    }

    val now = System.currentTimeMillis()
    val photoCount = allRefs.size
    val summary = "${payload.children.size}位宝宝 · ${payload.careLogs.size}照护 · ${payload.vaccinations.size}疫苗 · ${payload.diary.size}日记 · ${photoCount}图"
    val newMeta = WebDavSyncMeta(
        version = 3,
        format = WebDavSyncMeta.FORMAT_SPLIT,
        updatedAt = now,
        deviceId = configStore.deviceId,
        summary = summary,
        zipFile = "",
        previousZipFile = null,
        stateFile = stateRelPath,
        previousStateFile = previousOwnStateFile?.takeIf { it.isNotBlank() },
    )
    val metaBytes = json.encodeToString(newMeta).toByteArray(Charsets.UTF_8)
    val ownHeadKey = "${WebDavSyncManager.HEADS_V2_PREFIX}/${configStore.deviceId}.json"
    val headUrl = s3ObjectUrl(endpoint, cfg, ownHeadKey)
    val metaSha = S3SigV4.sha256Hex(metaBytes)
    val newHeadEtag = executeSafe(
        s3SignedRequest("PUT", headUrl, cfg, metaSha)
            .put(metaBytes.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build(),
        cfg.allowLanHttp,
    ).use { resp ->
        if (!resp.isSuccessful) throw IllegalStateException("提交设备同步头失败（HTTP ${resp.code}）")
        WebDavSyncPolicy.normalizeEtag(resp.header("ETag"))
    }

    configStore.saveOwnStateChain(token, stateRelPath, previousOwnStateFile)

    if (!obsoleteOwnStateFile.isNullOrBlank() &&
        obsoleteOwnStateFile != stateRelPath &&
        obsoleteOwnStateFile != previousOwnStateFile &&
        WebDavSyncPolicy.isSafeRemoteStatePath(obsoleteOwnStateFile)
    ) {
        deleteS3ObjectQuietly(endpoint, cfg, obsoleteOwnStateFile)
    }

    return SplitPublishResult(
        stateFile = stateRelPath,
        headRelKey = ownHeadKey,
        headEtag = newHeadEtag,
        summary = summary,
        uploadedPhotos = uploadedPhotoCount,
        stateBytes = stateBytes.size,
    )
}


internal suspend fun WebDavSyncManager.syncS3Split(
    endpoint: String,
    cfg: WebDavConfig,
    token: SyncTargetToken,
    isBackgroundAuto: Boolean,
    onRemoteMerged: ((before: BackupPayload, after: BackupPayload) -> Unit)? = null,
): InternalSyncOutcome {
    val myDeviceId = configStore.deviceId
    val ownHeadV2Key = "${WebDavSyncManager.HEADS_V2_PREFIX}/$myDeviceId.json"
    val todayEpochDay = LocalDate.now().toEpochDay()
    val genBeforeSync = prefs?.localMutationGeneration?.value ?: -1L
    val protocolUpgraded = (prefs?.syncProtocolLevel() ?: WebDavSyncManager.CURRENT_SYNC_PROTOCOL_LEVEL) < WebDavSyncManager.CURRENT_SYNC_PROTOCOL_LEVEL

    val v2HeadList = listAllS3ObjectsWithMeta(endpoint, cfg, WebDavSyncManager.HEADS_V2_PREFIX)
    val v2HeadEntries = v2HeadList.entries.filter { WebDavSyncManager.HEAD_V2_KEY_REGEX.matches(it.key) }
    val remoteHeadEtags = v2HeadEntries.associate { it.key to it.etag }
    val knownHeadEtags = configStore.knownHeadEtags()
    val processedRevisions = configStore.processedRemoteZips()

    // 手动同步或跨自然日时执行一次旧版目录检查（每天仅 1 次 LIST）；照片 GC 仅在有媒体删除或满 7 天时触发，省去无删图日额外 LIST/GET
    val cleanupTarget = S3SigV4.sha256Hex(token.targetId.toByteArray())
    val needsLegacyCheck = backupManager.pendingMediaDeletes(cleanupTarget).isNotEmpty() || !isBackgroundAuto || todayEpochDay > configStore.lastLegacyCheckDay()
    val lastGcDay = configStore.lastPhotoGcDay()
    val needsDailyPhotoGc = S3_ORPHAN_MEDIA_GC_ENABLED && (
        (prefs?.hasPendingMediaDeleteForGc() == true && todayEpochDay > lastGcDay) ||
            (lastGcDay > 0L && (todayEpochDay - lastGcDay) >= 7L) ||
            (lastGcDay == 0L && !isBackgroundAuto)
        )

    // 零读库极速短路：远端 ETag 未变 + 本地变更代次未变 + 无 GC/旧版检查/强制重传/协议升级 -> 0 次业务表查询与 0 次磁盘 stat()
    if (!protocolUpgraded &&
        v2HeadList.complete &&
        !needsDailyPhotoGc &&
        !needsLegacyCheck &&
        !configStore.shouldForceReuploadPhotos() &&
        genBeforeSync >= 0L &&
        genBeforeSync == configStore.lastVerifiedMutationGeneration() &&
        remoteHeadEtags.isNotEmpty() &&
        remoteHeadEtags.values.all { it.isNotBlank() } &&
        remoteHeadEtags == knownHeadEtags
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

    val initialLocal = backupManager.buildPayload()
    val initialFp = computeLocalFingerprint(initialLocal)
    val initialMissingLocal = backupManager.missingReferencedPhotos(initialLocal) +
        backupManager.missingReferencedVideos(initialLocal) +
        backupManager.missingReferencedAvatars(initialLocal)
    val allInitialMedia = backupManager.existingReferencedPhotos(initialLocal) +
        backupManager.existingReferencedVideos(initialLocal) +
        backupManager.existingReferencedAvatars(initialLocal)
    val initialUnuploaded = if (!configStore.shouldForceReuploadPhotos() && configStore.isPhotosSeededFromRemote()) {
        allInitialMedia - configStore.uploadedPhotos()
    } else {
        allInitialMedia
    }

    // 1 次请求极速短路
    if (!protocolUpgraded && v2HeadList.complete && !needsDailyPhotoGc && WebDavSyncPolicy.canShortCircuitHeadList(
            remoteHeadEtags = remoteHeadEtags,
            knownHeadEtags = knownHeadEtags,
            localFingerprint = initialFp,
            lastSyncedLocalFingerprint = configStore.lastSyncedLocalFingerprint(),
            hasMissingLocalPhotos = initialMissingLocal.isNotEmpty(),
            hasUnuploadedLocalPhotos = initialUnuploaded.isNotEmpty(),
            needsLegacyCheck = needsLegacyCheck,
        )
    ) {
        val now = System.currentTimeMillis()
        configStore.updateLastSyncAt(token, now)
        return InternalSyncOutcome.Verified(
            result = SyncResult.Success("已是最新，与家人数据一致", now),
            verifiedFingerprint = initialFp,
            verifiedMutationGen = genBeforeSync,
        )
    }

    // 仅 GET ETag 有变动（或首次见到）的 v2 head，但先不确认 ETag，待其状态成功应用后再确认
    val acknowledgedEtags = knownHeadEtags.filterKeys { it in remoteHeadEtags }.toMutableMap()
    val fetchedV2Heads = mutableListOf<Pair<S3ObjectEntry, RemoteMetaSnapshot>>()
    var unreadableV2Heads = if (v2HeadList.complete) 0 else 1
    var usedFallbackState = false
    for (entry in v2HeadEntries) {
        val cachedEtag = knownHeadEtags[entry.key]
        val headChanged = protocolUpgraded || entry.etag.isBlank() || entry.etag != cachedEtag
        if (headChanged) {
            val snap = fetchS3Meta(endpoint, cfg, entry.key)
            if (snap == null) {
                unreadableV2Heads++
                acknowledgedEtags.remove(entry.key)
                continue
            }
            fetchedV2Heads.add(entry to snap)
        }
    }

    // 兼容迁移：按天低频或手动检查旧版 heads/ 与 sync-meta.json
    val legacyHeads = mutableListOf<RemoteMetaSnapshot>()
    var legacyMetaSnap: RemoteMetaSnapshot? = null
    var unreadableLegacyHeads = 0
    if (needsLegacyCheck) {
        val legacyList = listAllS3ObjectsWithMeta(endpoint, cfg, WebDavSyncManager.LEGACY_HEADS_PREFIX)
        if (!legacyList.complete) unreadableLegacyHeads++
        val legacyEntries = legacyList.entries.filter { WebDavSyncManager.LEGACY_HEAD_KEY_REGEX.matches(it.key) }
        for (entry in legacyEntries) {
            val snap = fetchS3Meta(endpoint, cfg, entry.key)
            if (snap == null) {
                unreadableLegacyHeads++
                continue
            }
            legacyHeads.add(snap)
        }
        val rootMeta = fetchS3Meta(endpoint, cfg, WebDavSyncManager.META_FILE)
        if (rootMeta != null) {
            legacyMetaSnap = rootMeta
            if (legacyHeads.none { it.headRelKey == WebDavSyncManager.META_FILE }) {
                legacyHeads.add(rootMeta)
            }
        }
    }

    var anyLocalUpdated = false
    var anyLegacyImported = false
    var anyRemoteMissingOurData = v2HeadEntries.isEmpty()
    var lastMergedSemanticSig: String? = null
    var ownResolvedKey: String? = null
    var ownSignature: String? = null
    val newlyProcessed = mutableListOf<String>()
    // 先合并轻量状态，再与事务内最新本机数据合并，避免中间头覆盖本机唯一的附件。
    val heads = RemoteHeadMerge()

    // 1. 合并所有变动且未处理的新版 v2 轻量状态包（失败时不确认该 head 的 ETag，下次自动重试）
    for ((entry, snap) in fetchedV2Heads.sortedBy { it.second.meta.updatedAt }) {
        if (!snap.meta.isSplit) {
            unreadableV2Heads++
            acknowledgedEtags.remove(entry.key)
            continue
        }
        if (!protocolUpgraded && snap.meta.revisionKey in processedRevisions) {
            if (entry.key == ownHeadV2Key) ownResolvedKey = snap.meta.stateFile
            if (entry.etag.isNotBlank()) acknowledgedEtags[entry.key] = entry.etag
            continue
        }
        val recovered = downloadSplitStateWithFallback(endpoint, cfg, snap.meta)
        if (recovered == null) {
            unreadableV2Heads++
            acknowledgedEtags.remove(entry.key)
            anyRemoteMissingOurData = true
            continue
        }
        val (resolvedStateKey, remotePayload) = recovered
        ensureTokenCurrent(token)
        if (entry.key == ownHeadV2Key) {
            ownResolvedKey = resolvedStateKey
            if (resolvedStateKey == snap.meta.stateFile) ownSignature = FamilySyncMerger.semanticSignature(remotePayload)
        }
        heads.add(remotePayload)
        newlyProcessed.add(resolvedStateKey)
        if (resolvedStateKey == snap.meta.stateFile) {
            newlyProcessed.add(snap.meta.revisionKey)
            if (entry.etag.isNotBlank()) acknowledgedEtags[entry.key] = entry.etag
        } else {
            // 主状态 404 回退到 previousStateFile 时暂不锁死 ETag，并标记本次为部分读取
            usedFallbackState = true
            acknowledgedEtags.remove(entry.key)
            anyRemoteMissingOurData = true
        }
    }

    // 旧 ZIP 和新版状态必须一起决胜。及早落库会在下一份清单读取失败时丢失本机独有的附件。
    val recoveredLegacyHeadKeys = mutableSetOf<String>()
    val incompleteHeads: Boolean
    val stagingRoots = mutableListOf<File>()
    val stagedDirs = mutableListOf<File>()
    try {
        for (snap in legacyHeads.sortedBy { it.meta.updatedAt }) {
            if (snap.meta.isSplit) continue
            if (snap.meta.zipFile.isBlank() || snap.meta.zipFile in processedRevisions) {
                recoveredLegacyHeadKeys.add(snap.headRelKey)
                continue
            }
            val root = File(context.cacheDir, "family_sync_stage_${UUID.randomUUID()}")
            stagingRoots.add(root)
            root.mkdirs()
            val recovered = downloadLegacyZipWithFallback(endpoint, cfg, snap.meta, root)
            if (recovered == null) {
                unreadableLegacyHeads++
                anyRemoteMissingOurData = true
                continue
            }
            val (resolvedZipKey, staged) = recovered
            ensureTokenCurrent(token)
            heads.add(staged.payload)
            stagedDirs.add(staged.stagedPhotosDir)
            newlyProcessed.add(resolvedZipKey)
            if (resolvedZipKey == snap.meta.zipFile) {
                recoveredLegacyHeadKeys.add(snap.headRelKey)
            } else {
                usedFallbackState = true
                anyRemoteMissingOurData = true
            }
        }
        incompleteHeads = unreadableV2Heads > 0 || unreadableLegacyHeads > 0 || usedFallbackState
        heads.state?.let { state ->
            ensureTokenCurrent(token)
            val mergeRes = backupManager.reconcileAndApplyRemoteMerge(
                state, null, onRemoteMerged, cleanupTarget, stagedDirs,
                incompleteHeads = incompleteHeads,
            )
            anyLocalUpdated = mergeRes.localNeedsUpdate
            anyLegacyImported = anyLocalUpdated && stagedDirs.isNotEmpty()
            if (heads.needsPublish || mergeRes.remoteNeedsUpdate) anyRemoteMissingOurData = true
            lastMergedSemanticSig = FamilySyncMerger.semanticSignature(mergeRes.merged)
        }
    } finally {
        stagingRoots.forEach { it.deleteRecursively() }
    }

    // 3. 按需增量下载本机仍缺失的照片、短视频与成员头像（仅拉缺失项，每个文件一生只下 1 次）
    ensureTokenCurrent(token)
    val postMergeLocal = backupManager.buildPayload()
    val missingAfterMerge = backupManager.missingReferencedPhotos(postMergeLocal) +
        backupManager.missingReferencedVideos(postMergeLocal) +
        backupManager.missingReferencedAvatars(postMergeLocal)
    val (downloadedPhotos, failedPhotoDownloads) = if (missingAfterMerge.isNotEmpty()) {
        downloadMissingPhotos(endpoint, cfg, token, missingAfterMerge)
    } else {
        0 to 0
    }
    if (downloadedPhotos > 0) anyLocalUpdated = true

    ensureTokenCurrent(token)
    val genBeforeFinalSnapshot = prefs?.localMutationGeneration?.value ?: -1L
    val finalLocal = backupManager.buildPayload()
    val finalFp = computeLocalFingerprint(finalLocal)
    val localEditedDuringSync = (lastMergedSemanticSig != null &&
        FamilySyncMerger.semanticSignature(finalLocal) != lastMergedSemanticSig) ||
        (genBeforeFinalSnapshot >= 0L && genBeforeSync >= 0L && genBeforeFinalSnapshot != genBeforeSync)
    val localChangedSinceLastSync = finalFp != configStore.lastSyncedLocalFingerprint() ||
        initialFp != configStore.lastSyncedLocalFingerprint()
    val hasOwnV2Head = ownHeadV2Key in remoteHeadEtags
    val allFinalMedia = backupManager.existingReferencedPhotos(finalLocal) +
        backupManager.existingReferencedVideos(finalLocal) +
        backupManager.existingReferencedAvatars(finalLocal)
    val healPaths = mediaToHeal(heads.omittedMedia, allFinalMedia)
    if (healPaths.isNotEmpty()) {
        configStore.unmarkPhotosUploaded(token, healPaths)
        anyRemoteMissingOurData = true
    }
    val hasUnuploadedAfterMerge = if (!configStore.shouldForceReuploadPhotos() && configStore.isPhotosSeededFromRemote()) {
        (allFinalMedia - configStore.uploadedPhotos()).isNotEmpty()
    } else {
        allFinalMedia.isNotEmpty()
    }

    val needsPublishOwnHead = !hasOwnV2Head ||
        anyRemoteMissingOurData ||
        anyLegacyImported ||
        localChangedSinceLastSync ||
        localEditedDuringSync ||
        hasUnuploadedAfterMerge

    var publishedResult: SplitPublishResult? = null
    // 自己的清单不可读时不覆盖它。其他设备失败时仍允许上传本机新记录。
    val ownReadable = !incompleteHeads || if (hasOwnV2Head) {
        ownResolvedKey != null || ownHeadV2Key in acknowledgedEtags
    } else v2HeadList.complete
    if (needsPublishOwnHead && ownReadable) {
        ensureTokenCurrent(token)
        val ownFetchedSnap = fetchedV2Heads.firstOrNull { it.second.headRelKey == ownHeadV2Key }?.second
        val prevOwnState = ownResolvedKey ?: ownFetchedSnap?.meta?.stateFile?.takeIf { it.isNotBlank() }
            ?: configStore.lastOwnStateFile().takeIf { it.isNotBlank() }
        val obsoleteOwnState = ownFetchedSnap?.meta?.previousStateFile?.takeIf { it.isNotBlank() }
            ?: configStore.lastOwnPreviousStateFile().takeIf { it.isNotBlank() }

        val publishPayload = heads.forPublication(finalLocal, incompleteHeads)
        val alreadyPublished = incompleteHeads && ownSignature != null && !hasUnuploadedAfterMerge &&
            healPaths.isEmpty() && ownSignature == FamilySyncMerger.semanticSignature(publishPayload)
        if (!alreadyPublished) {
            val pub = publishS3SplitHead(
                endpoint = endpoint,
                cfg = cfg,
                token = token,
                payload = publishPayload,
                previousOwnStateFile = prevOwnState,
                obsoleteOwnStateFile = obsoleteOwnState,
            )
            publishedResult = pub
            if (pub.headEtag.isNotBlank()) {
                acknowledgedEtags[pub.headRelKey] = pub.headEtag
            } else {
                acknowledgedEtags.remove(pub.headRelKey)
            }
        }
    }

    // 4. 仅在确认恢复成功且新版 split head 已安全落云端后，清理本设备遗留旧全量 ZIP
    val splitHeadCommitted = publishedResult != null || hasOwnV2Head
    val isPartialRead = incompleteHeads || failedPhotoDownloads > 0
    var otherLegacyHeadsExist = false
    if (needsLegacyCheck && !isPartialRead) {
        val ownLegacyKey = "${WebDavSyncManager.LEGACY_HEADS_PREFIX}/$myDeviceId.json"
        val otherLegacyHeads = legacyHeads.filter { it.headRelKey != ownLegacyKey && it.headRelKey != WebDavSyncManager.META_FILE }
        otherLegacyHeadsExist = otherLegacyHeads.isNotEmpty()
        val otherLegacyActiveZips = otherLegacyHeads.flatMap { listOfNotNull(it.meta.zipFile, it.meta.previousZipFile) }
            .filter { it.isNotBlank() }
            .toSet()

        val ownLegacySnap = legacyHeads.firstOrNull { it.headRelKey == ownLegacyKey }
        if (ownLegacySnap != null && splitHeadCommitted && ownLegacyKey in recoveredLegacyHeadKeys) {
            deleteS3ObjectQuietly(endpoint, cfg, ownLegacyKey)
            listOfNotNull(ownLegacySnap.meta.zipFile, ownLegacySnap.meta.previousZipFile)
                .distinct()
                .filter { it.isNotBlank() && it !in otherLegacyActiveZips && WebDavSyncPolicy.isSafeRemoteZipPath(it) }
                .forEach { deleteS3ObjectQuietly(endpoint, cfg, it) }
        }

        // 仅当无其他旧设备 head、根清单已确认恢复、且新版 head 已安全落云端时清理旧 sync-meta.json
        if (!otherLegacyHeadsExist && splitHeadCommitted && unreadableLegacyHeads == 0) {
            legacyMetaSnap?.let { root ->
                if (WebDavSyncManager.META_FILE in recoveredLegacyHeadKeys) {
                    deleteS3ObjectQuietly(endpoint, cfg, WebDavSyncManager.META_FILE)
                    listOfNotNull(root.meta.zipFile, root.meta.previousZipFile)
                        .distinct()
                        .filter { it.isNotBlank() && WebDavSyncPolicy.isSafeRemoteZipPath(it) }
                        .forEach { deleteS3ObjectQuietly(endpoint, cfg, it) }
                }
            }
            configStore.setLastLegacyCheckDay(token, todayEpochDay)
        }
    }

    // 5. 按天保守回收云端已无任何保留快照引用的已删照片（带 24h 安全期），防止存储长期计费
    if (needsDailyPhotoGc &&
        splitHeadCommitted &&
        !isPartialRead &&
        !otherLegacyHeadsExist
    ) {
        runCatching {
            val gcCompleted = reclaimOrphanedCloudPhotosS3(endpoint, cfg, token, finalLocal)
            if (gcCompleted) {
                configStore.setLastPhotoGcDay(token, todayEpochDay)
                prefs?.clearMediaDeletedForGc()
            }
        }
    }

    val now = System.currentTimeMillis()
    val latestRev = publishedResult?.stateFile
        ?: fetchedV2Heads.map { it.second }.maxByOrNull { it.meta.updatedAt }?.meta?.revisionKey
        ?: configStore.lastSyncedRemoteZip()
    if (!isPartialRead) {
        ensureTokenCurrent(token)
        backupManager.finishMediaDeletes(cleanupTarget)
        configStore.saveKnownHeadEtags(token, acknowledgedEtags)
        configStore.recordSyncedState(
            expectedToken = token,
            remoteZipFile = latestRev,
            localFingerprint = finalFp,
            ts = now,
            additionalProcessedZips = newlyProcessed,
        )
    }
    val msg = when {
        unreadableV2Heads > 0 || unreadableLegacyHeads > 0 || usedFallbackState ->
            "部分家人同步数据暂不可读，已保留最新可用记录"
        failedPhotoDownloads > 0 ->
            "记录已合并，但有 ${failedPhotoDownloads} 张照片暂未下载成功"
        publishedResult != null -> {
            val kb = ((publishedResult.stateBytes + 1023) / 1024).coerceAtLeast(1)
            val photoNote = if (publishedResult.uploadedPhotos > 0) "、新传${publishedResult.uploadedPhotos}图" else ""
            val dlNote = if (downloadedPhotos > 0) "、新下${downloadedPhotos}图" else ""
            val verb = when {
                v2HeadEntries.isEmpty() && legacyHeads.isEmpty() -> "首次云同步完成"
                anyLocalUpdated -> "已双向合并"
                else -> "已增量同步"
            }
            "$verb（${kb}KB$photoNote$dlNote）：${publishedResult.summary}"
        }
        anyLocalUpdated -> {
            val dlNote = if (downloadedPhotos > 0) "，新增${downloadedPhotos}张照片" else ""
            val retryNote = if (failedPhotoDownloads > 0) "（${failedPhotoDownloads}张照片待重试）" else ""
            "已同步家人新记录$dlNote$retryNote"
        }
        failedPhotoDownloads > 0 -> "数据已是最新（${failedPhotoDownloads}张照片待弱网恢复后补齐）"
        else -> "已是最新，与家人数据一致"
    }
    val success = SyncResult.Success(msg, now)
    return if (isPartialRead) {
        InternalSyncOutcome.Partial(success, msg)
    } else {
        InternalSyncOutcome.Verified(success, finalFp, verifiedMutationGen = genBeforeFinalSnapshot)
    }
}

/** 配置后台 WorkManager 定时同步（Android 系统最小周期为 15 分钟） */
