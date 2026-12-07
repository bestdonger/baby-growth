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

enum class MediaUsageStatus(val badgeText: String) {
    IN_CURRENT_DRAFT("本篇已选"),
    IN_SAVED_DIARY("已发过"),
}

/**
 * 本机相册媒体来源指纹（纯本机，不参与云同步与备份）：
 * - 可靠行键：`volumeName|mediaKind|mediaRowId`，按实际卷校验 MediaStore 版本；
 *   当版本无法校验或已变更时自动失效并退回跨入口元数据匹配，防止重建图库索引后误锁；
 * - 跨入口元数据键（兼容 Android 13+ Photo Picker 合成数字文件名）：
 *   图片使用 `IMG|sizeBytes|dateTakenMs`（严格要求 sizeBytes > 0 且 dateTakenMs > 0），
 *   视频使用 `VID|sizeBytes|durationMs`（严格要求 sizeBytes > 0 且 durationMs > 0）；
 *   且绝不覆盖两条已确认不同的可靠行键。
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

    fun strictMetaKey(): String? {
        if (sizeBytes <= 0L) return null
        return when (mediaKind) {
            KIND_VIDEO -> if (durationMs > 0L) "VID|$sizeBytes|$durationMs" else null
            else -> if (dateTakenMs > 0L) "IMG|$sizeBytes|$dateTakenMs" else null
        }
    }

    fun hasReliableIdentity(volumeVersions: Map<String, String> = emptyMap()): Boolean =
        reliableRowKey(volumeVersions) != null || strictMetaKey() != null

    companion object {
        const val KIND_IMAGE = "IMG"
        const val KIND_VIDEO = "VID"
    }
}

/**
 * O(1) 哈希匹配器（纯 JVM 可单测）：
 * - 当候选与历史记录双方都拥有有效可靠行键时，严格按行键匹配，绝不因元数据相同而误锁不同媒体行；
 * - 当任一方缺少可靠行键（例如来自 Android System Photo Picker 代理 URI 或卷版本已失效）时，
 *   使用不依赖合成文件名的 `strictMetaKey` 跨入口去重。
 */
data class UsedMediaMatcher(
    val draftRowKeys: Set<String> = emptySet(),
    val savedRowKeys: Set<String> = emptySet(),
    val draftNoRowMetaKeys: Set<String> = emptySet(),
    val savedNoRowMetaKeys: Set<String> = emptySet(),
    val draftAllMetaKeys: Set<String> = emptySet(),
    val savedAllMetaKeys: Set<String> = emptySet(),
    val volumeVersions: Map<String, String> = emptyMap(),
) {
    fun isEmpty(): Boolean =
        draftRowKeys.isEmpty() &&
            savedRowKeys.isEmpty() &&
            draftNoRowMetaKeys.isEmpty() &&
            savedNoRowMetaKeys.isEmpty() &&
            draftAllMetaKeys.isEmpty() &&
            savedAllMetaKeys.isEmpty()

    fun match(meta: MediaSourceMeta): MediaUsageStatus? {
        if (isEmpty()) return null
        val rowKey = meta.reliableRowKey(volumeVersions)
        val metaKey = meta.strictMetaKey()
        if (rowKey != null) {
            if (rowKey in draftRowKeys || (metaKey != null && metaKey in draftNoRowMetaKeys)) {
                return MediaUsageStatus.IN_CURRENT_DRAFT
            }
            if (rowKey in savedRowKeys || (metaKey != null && metaKey in savedNoRowMetaKeys)) {
                return MediaUsageStatus.IN_SAVED_DIARY
            }
            return null
        }
        if (metaKey != null) {
            if (metaKey in draftAllMetaKeys) return MediaUsageStatus.IN_CURRENT_DRAFT
            if (metaKey in savedAllMetaKeys) return MediaUsageStatus.IN_SAVED_DIARY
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
            val dNoRowMetas = HashSet<String>()
            val dAllMetas = HashSet<String>()
            for (m in draftMetas) {
                val rk = m.reliableRowKey(volumeVersions)
                val mk = m.strictMetaKey()
                if (rk != null) {
                    dRows.add(rk)
                } else if (mk != null) {
                    dNoRowMetas.add(mk)
                }
                if (mk != null) dAllMetas.add(mk)
            }
            val sRows = HashSet<String>()
            val sNoRowMetas = HashSet<String>()
            val sAllMetas = HashSet<String>()
            for (m in savedMetas) {
                val rk = m.reliableRowKey(volumeVersions)
                val mk = m.strictMetaKey()
                if (rk != null) {
                    sRows.add(rk)
                } else if (mk != null) {
                    sNoRowMetas.add(mk)
                }
                if (mk != null) sAllMetas.add(mk)
            }
            return UsedMediaMatcher(
                draftRowKeys = dRows,
                savedRowKeys = sRows,
                draftNoRowMetaKeys = dNoRowMetas,
                savedNoRowMetaKeys = sNoRowMetas,
                draftAllMetaKeys = dAllMetas,
                savedAllMetaKeys = sAllMetas,
                volumeVersions = volumeVersions,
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
                    val hasAnyKey = meta.strictMetaKey() != null ||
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

        /**
         * 在 IO 线程安全读取任意内容 URI（MediaStore / System PhotoPicker / DocumentsProvider）的来源元信息。
         * 对 OEM 不支持的列逐级降级，绝不抛异常阻断导入。
         */
        fun readMediaSourceMeta(
            context: Context,
            uri: Uri,
            isVideo: Boolean,
            volumeVersions: Map<String, String> = currentVolumeVersions(context),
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

            return MediaSourceMeta(
                volumeName = resolvedVolume,
                mediaKind = mediaKind,
                mediaRowId = rowId,
                mediaStoreVersion = rowVersion,
                displayName = displayName,
                sizeBytes = sizeBytes,
                dateTakenMs = dateTakenMs,
                durationMs = durationMs,
            )
        }
    }
}
