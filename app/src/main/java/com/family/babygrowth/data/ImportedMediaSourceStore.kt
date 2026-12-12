package com.family.babygrowth.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.util.AtomicFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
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
import java.io.File
import java.security.MessageDigest

enum class MediaUsageStatus(val badgeText: String) {
    IN_CURRENT_DRAFT("本篇已选"),
    IN_SAVED_DIARY("已发过"),
}

/**
 * 本机相册媒体来源指纹（纯本机，不参与云同步与备份）：
 * - 可靠行键：`volumeName|mediaKind|mediaRowId|sizeBytes`，按实际卷校验 MediaStore 版本；
 * - 可靠内容指纹：`mediaKind|contentSha256`，在 IO 导入阶段对源文件流计算 SHA-256，
 *   兼顾 Android 13+ Photo Picker、ACTION_OPEN_DOCUMENT 兜底文件与跨入口去重，
 *   绝不凭弱元数据（文件大小 + 时长/拍摄时间）误锁不同照片或视频。
 */
@Serializable
data class MediaSourceMeta(
    val volumeName: String = "",
    val mediaKind: String = KIND_IMAGE,
    val mediaRowId: Long? = null,
    val mediaStoreVersion: String = "",
    val displayName: String = "",
    val sizeBytes: Long = -1L,
    val dateTakenMs: Long = 0L,
    val durationMs: Long = 0L,
    val contentSha256: String = "",
) {
    fun reliableRowKey(volumeVersions: Map<String, String> = emptyMap()): String? {
        val rowId = mediaRowId ?: return null
        if (rowId < 0L || volumeName.isBlank() || mediaStoreVersion.isBlank()) return null
        val currentVersion = volumeVersions[volumeName]
        if (currentVersion.isNullOrBlank() || currentVersion != mediaStoreVersion) {
            return null
        }
        val sizeGuard = if (sizeBytes > 0L) "|$sizeBytes" else ""
        return "$volumeName|$mediaKind|$rowId$sizeGuard"
    }

    fun verifiedContentKey(): String? {
        val digest = contentSha256.trim().lowercase()
        if (digest.length < 32) return null
        return "$mediaKind|$digest"
    }

    fun hasReliableIdentity(volumeVersions: Map<String, String> = emptyMap()): Boolean =
        reliableRowKey(volumeVersions) != null || verifiedContentKey() != null

    companion object {
        const val KIND_IMAGE = "IMG"
        const val KIND_VIDEO = "VID"
    }
}

/**
 * O(1) 哈希匹配器（纯 JVM 可单测）：
 * - 仅接受经过验证的可靠行键（volume|kind|rowId|sizeBytes + 卷版本匹配）或源文件内容 SHA-256 指纹；
 * - 绝不因弱元数据（大小+时长/时间戳巧合）误拦不同的有效照片或视频。
 */
data class UsedMediaMatcher(
    val draftRowKeys: Set<String> = emptySet(),
    val savedRowKeys: Set<String> = emptySet(),
    val draftContentKeys: Set<String> = emptySet(),
    val savedContentKeys: Set<String> = emptySet(),
    val volumeVersions: Map<String, String> = emptyMap(),
    val hasHashOnlyEntries: Boolean = false,
) {
    fun isEmpty(): Boolean =
        draftRowKeys.isEmpty() &&
            savedRowKeys.isEmpty() &&
            draftContentKeys.isEmpty() &&
            savedContentKeys.isEmpty()

    fun match(meta: MediaSourceMeta): MediaUsageStatus? {
        if (isEmpty()) return null
        val rowKey = meta.reliableRowKey(volumeVersions)
        val contentKey = meta.verifiedContentKey()
        if ((rowKey != null && rowKey in draftRowKeys) || (contentKey != null && contentKey in draftContentKeys)) {
            return MediaUsageStatus.IN_CURRENT_DRAFT
        }
        if ((rowKey != null && rowKey in savedRowKeys) || (contentKey != null && contentKey in savedContentKeys)) {
            return MediaUsageStatus.IN_SAVED_DIARY
        }
        return null
    }

    companion object {
        val EMPTY = UsedMediaMatcher()

        fun build(
            draftMetas: Iterable<MediaSourceMeta>,
            savedMetas: Iterable<MediaSourceMeta>,
            volumeVersions: Map<String, String> = emptyMap(),
        ): UsedMediaMatcher {
            val dRows = HashSet<String>()
            val dContents = HashSet<String>()
            var hashOnly = false
            for (m in draftMetas) {
                val rKey = m.reliableRowKey(volumeVersions)
                val cKey = m.verifiedContentKey()
                if (rKey != null) dRows.add(rKey)
                if (cKey != null) {
                    dContents.add(cKey)
                    if (rKey == null) hashOnly = true
                }
            }
            val sRows = HashSet<String>()
            val sContents = HashSet<String>()
            for (m in savedMetas) {
                val rKey = m.reliableRowKey(volumeVersions)
                val cKey = m.verifiedContentKey()
                if (rKey != null) sRows.add(rKey)
                if (cKey != null) {
                    sContents.add(cKey)
                    if (rKey == null) hashOnly = true
                }
            }
            return UsedMediaMatcher(
                draftRowKeys = dRows,
                savedRowKeys = sRows,
                draftContentKeys = dContents,
                savedContentKeys = sContents,
                volumeVersions = volumeVersions,
                hasHashOnlyEntries = hashOnly,
            )
        }
    }
}

@Serializable
private data class ImportedMediaIndexFile(
    val schemaVersion: Int = 1,
    val entries: Map<String, MediaSourceMeta> = emptyMap(),
)

data class MediaSourceIndexState(
    val loaded: Boolean = false,
    val revision: Long = 0L,
    val entries: Map<String, MediaSourceMeta> = emptyMap(),
)

data class MediaHashBackfillTarget(
    val uri: Uri,
    val expectedSizeBytes: Long,
    val expectedDateModifiedSec: Long,
)

/**
 * 进程级单写者本机图库来源索引：
 * - 使用 AtomicFile 原子持久化到 `filesDir/imported_media_sources.json`，零 Room 迁移且不进入云同步；
 * - 首次后台预热后常驻内存 StateFlow，读写全部在 IO 线程，主线程 0 阻塞；
 * - 读取异常时降级为空集合并将 loaded 置为 true，绝不阻塞选图。
 */
class ImportedMediaSourceStore(
    private val indexFile: File,
) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, INDEX_FILE_NAME))

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }
    private val mutex = Mutex()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(MediaSourceIndexState())
    val state: StateFlow<MediaSourceIndexState> = _state.asStateFlow()

    suspend fun ensureLoaded(): MediaSourceIndexState {
        val current = _state.value
        if (current.loaded) return current
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                ensureLoadedLocked()
            }
        }
    }

    fun prewarmAsync() {
        if (_state.value.loaded) return
        ioScope.launch {
            runCatching { ensureLoaded() }
        }
    }

    suspend fun recordCommitted(
        newEntries: Map<String, MediaSourceMeta>,
        volumeVersions: Map<String, String> = emptyMap(),
    ) {
        if (newEntries.isEmpty()) return
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val cur = ensureLoadedLocked()
                val updated = HashMap<String, MediaSourceMeta>(cur.entries.size + newEntries.size)
                updated.putAll(cur.entries)
                var changed = false
                for ((path, meta) in newEntries) {
                    if (path.isBlank()) continue
                    val hasAnyKey = meta.verifiedContentKey() != null ||
                        (volumeVersions.isEmpty() && meta.mediaRowId != null && meta.volumeName.isNotBlank() && meta.mediaStoreVersion.isNotBlank()) ||
                        meta.reliableRowKey(volumeVersions) != null
                    if (!hasAnyKey) continue
                    if (updated[path] != meta) {
                        updated[path] = meta
                        changed = true
                    }
                }
                if (changed) {
                    publishAndPersistLocked(updated, cur.revision + 1L)
                }
            }
        }
    }

    suspend fun removePaths(paths: Collection<String>) {
        val unique = paths.asSequence().filter { it.isNotBlank() }.toSet()
        if (unique.isEmpty()) return
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val cur = ensureLoadedLocked()
                if (unique.none { it in cur.entries }) return@withLock
                val updated = HashMap<String, MediaSourceMeta>(cur.entries.size)
                for ((k, v) in cur.entries) {
                    if (k !in unique) updated[k] = v
                }
                publishAndPersistLocked(updated, cur.revision + 1L)
            }
        }
    }

    fun removePathsAsync(paths: Collection<String>) {
        if (paths.isEmpty()) return
        val snapshot = paths.toList()
        ioScope.launch {
            runCatching { removePaths(snapshot) }
        }
    }

    /**
     * 日记保存后低优先级后台补算源文件 SHA-256 并写回本机去重索引：
     * - 仅对当前仍在索引中且尚未有 contentSha256 的条目计算，计算完合并为单次原子落盘；
     * - 计算前后双向核验源文件大小与 DATE_MODIFIED，防止导入后源文件被原地编辑导致哈希污染；
     * - 绑定 applicationContext 与进程级 ioScope，编辑器关闭后仍可安全完成且不泄漏 Activity。
     */
    fun backfillContentHashesAsync(
        context: Context,
        targetsByPath: Map<String, MediaHashBackfillTarget>,
    ) {
        if (targetsByPath.isEmpty()) return
        val appContext = context.applicationContext
        val snapshot = targetsByPath.toMap()
        ioScope.launch {
            runCatching {
                val cur = ensureLoaded()
                val targets = snapshot.filter { (path, target) ->
                    val existing = cur.entries[path]
                    existing != null &&
                        existing.verifiedContentKey() == null &&
                        target.expectedSizeBytes > 0L &&
                        target.expectedDateModifiedSec > 0L
                }
                if (targets.isEmpty()) return@runCatching

                val computed = LinkedHashMap<String, String>(targets.size)
                for ((path, target) in targets) {
                    val sha = computeBackfillHash(appContext, target) ?: continue
                    computed[path] = sha
                }
                if (computed.isEmpty()) return@runCatching

                mutex.withLock {
                    val latest = ensureLoadedLocked()
                    var changed = false
                    val updated = HashMap<String, MediaSourceMeta>(latest.entries)
                    for ((path, sha) in computed) {
                        val meta = updated[path] ?: continue
                        if (meta.verifiedContentKey() == null) {
                            updated[path] = meta.copy(contentSha256 = sha)
                            changed = true
                        }
                    }
                    if (changed) {
                        publishAndPersistLocked(updated, latest.revision + 1L)
                    }
                }
            }
        }
    }

    suspend fun retainOnlyPaths(keepPaths: Set<String>) {
        if (keepPaths.isEmpty()) {
            clearAll()
            return
        }
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val cur = ensureLoadedLocked()
                if (cur.entries.isEmpty()) return@withLock
                val updated = HashMap<String, MediaSourceMeta>(cur.entries.size)
                var removedAny = false
                for ((k, v) in cur.entries) {
                    if (k in keepPaths) {
                        updated[k] = v
                    } else {
                        removedAny = true
                    }
                }
                if (removedAny) {
                    publishAndPersistLocked(updated, cur.revision + 1L)
                }
            }
        }
    }

    suspend fun clearAll() {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val cur = _state.value
                val nextRev = cur.revision + 1L
                _state.value = MediaSourceIndexState(loaded = true, revision = nextRev, entries = emptyMap())
                runCatching { AtomicFile(indexFile).delete() }
            }
        }
    }

    private fun ensureLoadedLocked(): MediaSourceIndexState {
        val cur = _state.value
        if (cur.loaded) return cur
        val loadedEntries = runCatching {
            val atomic = AtomicFile(indexFile)
            if (!indexFile.exists() && !File("${indexFile.path}.bak").exists()) {
                emptyMap()
            } else {
                val raw = atomic.readFully().toString(Charsets.UTF_8)
                if (raw.isBlank()) emptyMap()
                else json.decodeFromString<ImportedMediaIndexFile>(raw).entries
            }
        }.getOrDefault(emptyMap())
        val next = MediaSourceIndexState(
            loaded = true,
            revision = cur.revision + 1L,
            entries = loadedEntries,
        )
        _state.value = next
        return next
    }

    private fun publishAndPersistLocked(updated: Map<String, MediaSourceMeta>, nextRevision: Long) {
        val immutable = updated.toMap()
        _state.value = MediaSourceIndexState(
            loaded = true,
            revision = nextRevision,
            entries = immutable,
        )
        runCatching {
            indexFile.parentFile?.mkdirs()
            val atomic = AtomicFile(indexFile)
            val stream = atomic.startWrite()
            try {
                val payload = json.encodeToString(ImportedMediaIndexFile(entries = immutable))
                stream.write(payload.toByteArray(Charsets.UTF_8))
                atomic.finishWrite(stream)
            } catch (t: Throwable) {
                atomic.failWrite(stream)
                throw t
            }
        }
    }

    companion object {
        private const val INDEX_FILE_NAME = "imported_media_sources.json"

        /**
         * 按实际存储卷查询 MediaStore 版本号：
         * - API 30+：遍历 `getExternalVolumeNames(context)` 并对每个卷分别调用 `MediaStore.getVersion(context, volume)`；
         * - API 26–29：读取 `MediaStore.getVersion(context)` 绑定到 `"external"` 卷。
         */
        fun currentVolumeVersions(context: Context): Map<String, String> {
            val result = LinkedHashMap<String, String>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val volumes = runCatching { MediaStore.getExternalVolumeNames(context) }.getOrDefault(emptySet())
                for (vol in volumes) {
                    val ver = runCatching { MediaStore.getVersion(context, vol) }.getOrDefault("")
                    if (ver.isNotBlank()) result[vol] = ver
                }
                if (MediaStore.VOLUME_EXTERNAL_PRIMARY !in result) {
                    val primaryVer = runCatching {
                        MediaStore.getVersion(context, MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    }.getOrDefault("")
                    if (primaryVer.isNotBlank()) result[MediaStore.VOLUME_EXTERNAL_PRIMARY] = primaryVer
                }
            } else {
                val ver = runCatching { MediaStore.getVersion(context) }.getOrDefault("")
                if (ver.isNotBlank()) result["external"] = ver
            }
            return result
        }

        /**
         * 判断 URI 是否为标准本地 MediaStore 媒体行（显式排除 Android Photo Picker 的 `/picker/` 路径），
         * 避免把 PhotoPicker 虚拟尾号误当普通 MediaStore `_ID`。
         */
        fun parseStandardMediaStoreRow(uri: Uri, isVideo: Boolean): Pair<String, Long>? {
            if (uri.scheme != "content" || uri.authority != MediaStore.AUTHORITY) return null
            val segments = uri.pathSegments
            if (segments.size != 4) return null
            val volume = segments[0]
            val bucket = segments[1]
            val mediaLiteral = segments[2]
            if (volume.isBlank() || volume == "picker" || mediaLiteral != "media") return null
            if (isVideo && bucket != "video") return null
            if (!isVideo && bucket != "images") return null
            val rowId = runCatching { ContentUris.parseId(uri) }.getOrNull() ?: return null
            if (rowId < 0L) return null
            return volume to rowId
        }

        private const val MAX_HASH_BYTES = 80L * 1024L * 1024L

        internal fun matchesBackfillSnapshot(
            expectedSizeBytes: Long,
            expectedDateModifiedSec: Long,
            actualSizeBytes: Long,
            actualDateModifiedSec: Long,
        ): Boolean {
            if (expectedSizeBytes <= 0L || expectedDateModifiedSec <= 0L) return false
            return actualSizeBytes == expectedSizeBytes && actualDateModifiedSec == expectedDateModifiedSec
        }

        private fun matchesBackfillSnapshot(
            target: MediaHashBackfillTarget,
            actualSizeBytes: Long,
            actualDateModifiedSec: Long,
        ): Boolean = matchesBackfillSnapshot(
            expectedSizeBytes = target.expectedSizeBytes,
            expectedDateModifiedSec = target.expectedDateModifiedSec,
            actualSizeBytes = actualSizeBytes,
            actualDateModifiedSec = actualDateModifiedSec,
        )

        internal suspend fun computeBackfillHash(context: Context, target: MediaHashBackfillTarget): String? {
            val (beforeSize, beforeMod) = queryUriSizeAndModified(context, target.uri)
            if (!matchesBackfillSnapshot(target, beforeSize, beforeMod)) return null
            val sha = computeUriSha256(context, target.uri)
            if (sha.isBlank()) return null
            val (afterSize, afterMod) = queryUriSizeAndModified(context, target.uri)
            if (!matchesBackfillSnapshot(target, afterSize, afterMod)) return null
            return sha
        }

        /** 查询内容 URI 当前的文件字节数与 DATE_MODIFIED（秒），用于后台哈希补算前后的原地编辑守卫 */
        fun queryUriSizeAndModified(context: Context, uri: Uri): Pair<Long, Long> {
            var sizeBytes = -1L
            var dateModifiedSec = -1L
            val okRich = runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        val modIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
                        if (modIdx >= 0 && !cursor.isNull(modIdx)) dateModifiedSec = cursor.getLong(modIdx)
                    }
                }
                true
            }.getOrDefault(false)
            if (!okRich) {
                runCatching {
                    context.contentResolver.query(
                        uri,
                        arrayOf(OpenableColumns.SIZE),
                        null,
                        null,
                        null,
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
                        }
                    }
                }
            }
            if (sizeBytes <= 0L) {
                sizeBytes = runCatching {
                    context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                }.getOrDefault(-1L)
            }
            return sizeBytes to dateModifiedSec
        }

        suspend fun computeUriSha256(
            context: Context,
            uri: Uri,
            maxBytes: Long = MAX_HASH_BYTES,
        ): String {
            val ctx = currentCoroutineContext()
            return try {
                val digest = MessageDigest.getInstance("SHA-256")
                val buf = ByteArray(64 * 1024)
                var total = 0L
                context.contentResolver.openInputStream(uri)?.use { input ->
                    while (true) {
                        ctx.ensureActive()
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > maxBytes) return ""
                        digest.update(buf, 0, read)
                    }
                } ?: return ""
                if (total <= 0L) return ""
                digest.digest().joinToString("") { "%02x".format(it) }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (_: Throwable) {
                ""
            }
        }

        /**
         * 在 IO 线程安全读取任意内容 URI（MediaStore / System PhotoPicker / DocumentsProvider）的来源元信息。
         * 对 OEM 不支持的列逐级降级，绝不抛异常阻断导入。
         * [computeContentHash] 为 true 时同时计算源文件流 SHA-256（受 80MB 上限与协程取消保护），用于跨选择器与无行键文件的无碰撞精确去重。
         */
        suspend fun readMediaSourceMeta(
            context: Context,
            uri: Uri,
            isVideo: Boolean,
            volumeVersions: Map<String, String> = currentVolumeVersions(context),
            computeContentHash: Boolean = false,
        ): MediaSourceMeta {
            val mediaKind = if (isVideo) MediaSourceMeta.KIND_VIDEO else MediaSourceMeta.KIND_IMAGE
            val parsedRow = parseStandardMediaStoreRow(uri, isVideo)
            var volumeName = parsedRow?.first.orEmpty()
            val rowId = parsedRow?.second
            var displayName = ""
            var sizeBytes = -1L
            var dateTakenMs = 0L
            var durationMs = 0L

            val richColumns = if (parsedRow != null) {
                buildList {
                    add(OpenableColumns.DISPLAY_NAME)
                    add(OpenableColumns.SIZE)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        add(MediaStore.MediaColumns.VOLUME_NAME)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        add(MediaStore.MediaColumns.DATE_TAKEN)
                    } else if (!isVideo) {
                        @Suppress("DEPRECATION")
                        add(MediaStore.Images.Media.DATE_TAKEN)
                    } else {
                        @Suppress("DEPRECATION")
                        add(MediaStore.Video.Media.DATE_TAKEN)
                    }
                    if (isVideo) {
                        add(MediaStore.Video.Media.DURATION)
                    }
                }.toTypedArray()
            } else {
                null
            }
            // PickerMediaColumns 严格白名单（不含 VOLUME_NAME，避免 AOSP PickerUriResolver 拒绝整次查询）
            val pickerSafeColumns = buildList {
                add(OpenableColumns.DISPLAY_NAME)
                add(OpenableColumns.SIZE)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    add(MediaStore.MediaColumns.DATE_TAKEN)
                } else if (!isVideo) {
                    @Suppress("DEPRECATION")
                    add(MediaStore.Images.Media.DATE_TAKEN)
                } else {
                    @Suppress("DEPRECATION")
                    add(MediaStore.Video.Media.DATE_TAKEN)
                }
                if (isVideo) {
                    add(MediaStore.Video.Media.DURATION)
                }
            }.toTypedArray()

            fun queryWithProjection(projection: Array<String>): Boolean = runCatching {
                context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        val volIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            cursor.getColumnIndex(MediaStore.MediaColumns.VOLUME_NAME)
                        } else {
                            -1
                        }
                        val takenCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            MediaStore.MediaColumns.DATE_TAKEN
                        } else if (!isVideo) {
                            @Suppress("DEPRECATION")
                            MediaStore.Images.Media.DATE_TAKEN
                        } else {
                            @Suppress("DEPRECATION")
                            MediaStore.Video.Media.DATE_TAKEN
                        }
                        val takenIdx = cursor.getColumnIndex(takenCol)
                        val durIdx = if (isVideo) cursor.getColumnIndex(MediaStore.Video.Media.DURATION) else -1
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) displayName = cursor.getString(nameIdx).orEmpty()
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
                        if (volIdx >= 0 && !cursor.isNull(volIdx)) {
                            val v = cursor.getString(volIdx).orEmpty()
                            if (v.isNotBlank()) volumeName = v
                        }
                        if (takenIdx >= 0 && !cursor.isNull(takenIdx)) dateTakenMs = cursor.getLong(takenIdx).coerceAtLeast(0L)
                        if (durIdx >= 0 && !cursor.isNull(durIdx)) durationMs = cursor.getLong(durIdx).coerceAtLeast(0L)
                    }
                }
                true
            }.getOrDefault(false)

            val queried = (richColumns != null && queryWithProjection(richColumns)) ||
                queryWithProjection(pickerSafeColumns) ||
                queryWithProjection(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE))
            if (sizeBytes <= 0L) {
                sizeBytes = runCatching {
                    context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                }.getOrDefault(-1L)
            }
            @Suppress("UNUSED_VARIABLE")
            val ignoredQueried = queried
            if (isVideo && durationMs <= 0L) {
                durationMs = runCatching {
                    val retriever = android.media.MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(context, uri)
                        retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                            ?.toLongOrNull()
                            ?.coerceAtLeast(0L)
                            ?: 0L
                    } finally {
                        runCatching { retriever.release() }
                    }
                }.getOrDefault(0L)
            }

            // API 26–29 统一绑定 "external" 卷与 getVersion(context)；API 30+ 绑定实际卷名与按卷版本
            val resolvedVolume = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (volumeName == "external" && MediaStore.VOLUME_EXTERNAL_PRIMARY in volumeVersions) {
                    MediaStore.VOLUME_EXTERNAL_PRIMARY
                } else {
                    volumeName
                }
            } else {
                if (rowId != null) "external" else ""
            }
            val rowVersion = if (rowId != null) volumeVersions[resolvedVolume].orEmpty() else ""
            val contentSha256 = if (computeContentHash) computeUriSha256(context, uri) else ""

            return MediaSourceMeta(
                volumeName = resolvedVolume,
                mediaKind = mediaKind,
                mediaRowId = rowId,
                mediaStoreVersion = rowVersion,
                displayName = displayName,
                sizeBytes = sizeBytes,
                dateTakenMs = dateTakenMs,
                durationMs = durationMs,
                contentSha256 = contentSha256,
            )
        }
    }
}
