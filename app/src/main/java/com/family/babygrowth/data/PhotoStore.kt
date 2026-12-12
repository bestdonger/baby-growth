package com.family.babygrowth.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import androidx.heifwriter.EncoderPreference
import androidx.heifwriter.HeifWriter
import com.family.babygrowth.data.backup.BackupCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max

data class ImportedVideoDraft(
    val syncId: String,
    val videoPath: String,
    val posterPath: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val sha256: String,
    val mimeType: String,
)

class PhotoStore(private val context: Context, private val prefs: AppPrefs? = null) {
    private fun ExifInterface.originalMillis() = parseCapture(
        getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
        getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL),
    )

    suspend fun readCaptureTime(uri: Uri, video: Boolean, dateTakenMs: Long = 0L): CaptureTime? =
        withContext(Dispatchers.IO) {
            readCapture({
                if (video) {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(context, uri)
                        parseCapture(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE), null)
                    } finally {
                        retriever.release()
                    }
                } else {
                    context.contentResolver.openInputStream(uri)?.use { ExifInterface(it).originalMillis() }
                }
            }, dateTakenMs)
        }

    val rootDir: File get() = context.filesDir
    private val cachedPhotosDir: File by lazy { File(context.filesDir, "photos").apply { mkdirs() } }
    private val cachedVideosDir: File by lazy { File(context.filesDir, "videos").apply { mkdirs() } }
    private val cachedAvatarsDir: File by lazy { File(context.filesDir, "avatars").apply { mkdirs() } }
    val photosDir: File get() = cachedPhotosDir.also { if (!it.exists()) it.mkdirs() }
    val videosDir: File get() = cachedVideosDir.also { if (!it.exists()) it.mkdirs() }
    val avatarsDir: File get() = cachedAvatarsDir.also { if (!it.exists()) it.mkdirs() }

    private val _avatarRefreshEpoch = MutableStateFlow(0)
    val avatarRefreshEpoch: StateFlow<Int> = _avatarRefreshEpoch.asStateFlow()

    private val _mediaRefreshEpoch = MutableStateFlow(0)
    val mediaRefreshEpoch: StateFlow<Int> = _mediaRefreshEpoch.asStateFlow()

    fun notifyAvatarDownloaded() {
        _avatarRefreshEpoch.update { it + 1 }
        _mediaRefreshEpoch.update { it + 1 }
    }

    private val _captureRefreshEpoch = MutableStateFlow(0)
    internal val captureRefreshEpoch = _captureRefreshEpoch.asStateFlow()

    fun notifyMediaDownloaded(relativePath: String? = null, localImport: Boolean = false) {
        if (!localImport && (relativePath == null || !isValidAvatarPath(relativePath))) {
            prefs?.captureBackfillPending = true
            _captureRefreshEpoch.update { it + 1 }
        }
        _mediaRefreshEpoch.update { it + 1 }
        if (relativePath == null || isValidAvatarPath(relativePath)) {
            _avatarRefreshEpoch.update { it + 1 }
        }
    }

    private val shaCache = java.util.concurrent.ConcurrentHashMap<String, Triple<Long, Long, String>>()
    // 限制同时进行的硬件 HEIC 编码路数，避免与视频硬编抢占芯片 MediaCodec 槽位
    private val heicEncoderSemaphore = Semaphore(permits = 2)
    private val supportsHardwareHeic: Boolean by lazy { detectHardwareHeicSupport() }

    private fun detectHardwareHeicSupport(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return runCatching {
            val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            codecs.any { info ->
                info.isEncoder &&
                    info.isHardwareAccelerated &&
                    info.supportedTypes.any { type ->
                        type.equals(MediaFormat.MIMETYPE_IMAGE_ANDROID_HEIC, ignoreCase = true) ||
                            type.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true)
                    }
            }
        }.getOrDefault(false)
    }

    /** 读取/缓存不可变媒体文件 SHA-256（按路径 + 大小 + 修改时间验证，恢复覆盖后自动重算） */
    fun sha256OfCached(relativePath: String, file: File): String {
        val len = file.length()
        val mtime = file.lastModified()
        val cached = shaCache[relativePath]
        if (cached != null && cached.first == len && cached.second == mtime) {
            return cached.third
        }
        val sha = com.family.babygrowth.data.sync.S3SigV4.sha256Hex(file)
        shaCache[relativePath] = Triple(len, mtime, sha)
        return sha
    }

    /** 本地覆盖恢复后清空内存 SHA 缓存，避免等长同时间戳文件误命中旧哈希 */
    fun clearShaCache() {
        shaCache.clear()
    }

    fun fileOf(relativePath: String): File {
        return when {
            isValidRelativePath(relativePath) -> {
                val base = photosDir.canonicalFile
                val target = File(context.filesDir, relativePath).canonicalFile
                require(target.parentFile == base) { "照片路径超出允许目录: $relativePath" }
                target
            }
            isValidVideoPath(relativePath) -> {
                val base = videosDir.canonicalFile
                val target = File(context.filesDir, relativePath).canonicalFile
                require(target.parentFile == base) { "视频路径超出允许目录: $relativePath" }
                target
            }
            isValidAvatarPath(relativePath) -> {
                val base = avatarsDir.canonicalFile
                val target = File(context.filesDir, relativePath).canonicalFile
                require(target.parentFile == base) { "头像路径超出允许目录: $relativePath" }
                target
            }
            else -> throw IllegalArgumentException("非法的媒体路径: $relativePath")
        }
    }

    fun fileOfOrNull(relativePath: String): File? = runCatching { fileOf(relativePath) }.getOrNull()

    fun existingFileOrNull(relativePath: String): File? =
        fileOfOrNull(relativePath)?.takeIf { it.exists() && it.isFile && it.length() > 0L }

    fun isVideoUri(uri: Uri): Boolean =
        context.contentResolver.getType(uri)?.lowercase()?.startsWith("video/") == true

    /**
     * 在 IO 线程导入系统相册图片到应用私有目录（人眼无明显差异前提下的极速小体积）：
     * - 正向且已足够紧凑的 JPEG/WebP/HEIC（<= clamp(px*0.06B, 150KiB, 800KiB)）字节级无损直通，零二次压缩；
     * - 透明 PNG/WebP 保留无损透明通道（API 30+ WEBP_LOSSLESS / 旧版 PNG）；
     * - 相机原图（含 12MP 4096×3072）通过 API 28+ ImageDecoder 单次解码缩放转正并转 sRGB，
     *   Android 10+ 优先硬件 HEIC 极速编码（约 0.15–0.3s/张），不支持或失败时自动回退 WEBP_LOSSY Q88 / JPEG Q88，
     *   保留拍摄日期并剥离 GPS。
     */
    suspend fun importFromUri(
        uri: Uri,
        onOriginalMillis: ((Long?) -> Unit)? = null,
        onInstalled: ((String) -> Unit)? = null,
    ): String? = withContext(Dispatchers.IO) {
        val baseUuid = UUID.randomUUID().toString()
        val tmp = File(photosDir, "$baseUuid.part")
        val origTmp = File(photosDir, "$baseUuid.orig.part")
        var dest: File? = null
        try {
            runCatching {
                val maxBytes = BackupCodec.DEFAULT_MAX_PHOTO_BYTES
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }

                var orientation = ExifInterface.ORIENTATION_NORMAL
                var dateTimeOriginal: String? = null
                var dateTime: String? = null
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { ins ->
                        val exif = ExifInterface(ins)
                        orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                        dateTimeOriginal = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.takeIf { it.isNotBlank() }
                        dateTime = exif.getAttribute(ExifInterface.TAG_DATETIME)?.takeIf { it.isNotBlank() }
                        onOriginalMillis?.invoke(exif.originalMillis())
                    }
                }
                var measuredSourceSize = runCatching {
                    context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                }.getOrDefault(-1L)

                val mime = bounds.outMimeType?.lowercase()
                    ?: context.contentResolver.getType(uri)?.lowercase().orEmpty()
                // 仅当源文件为 WebP 或 MIME 未知时才嗅探动图头，避免对每张 JPEG/HEIC 多开一遍输入流
                val animatedWebp = (mime == "image/webp" || mime.isBlank()) && isAnimatedWebp(uri)
                val isUpright = orientation == ExifInterface.ORIENTATION_NORMAL || orientation == ExifInterface.ORIENTATION_UNDEFINED
                val isCompliantUprightSource = !animatedWebp &&
                    bounds.outWidth > 0 &&
                    bounds.outHeight > 0 &&
                    isUpright &&
                    MediaCompressionPolicy.isPassthroughPhotoMime(mime) &&
                    max(bounds.outWidth, bounds.outHeight) <= MediaCompressionPolicy.PHOTO_MAX_EDGE_PX &&
                    bounds.outWidth.toLong() * bounds.outHeight.toLong() <= MediaCompressionPolicy.PHOTO_MAX_PIXELS
                val origExt = when {
                    mime == "image/webp" || animatedWebp -> "webp"
                    mime == "image/heic" || mime == "image/heif" -> "heic"
                    else -> "jpg"
                }

                var origCopied = false
                // 1. 动图 WebP 统一保留原动图（<=25 MiB），不因体积阈值静默降级为静态单帧
                if (animatedWebp) {
                    if (copyBoundedCancellable(uri, tmp, maxBytes) && tmp.length() in 1..maxBytes) {
                        val finalName = "$baseUuid.webp"
                        val target = File(photosDir, finalName)
                        dest = target
                        if (!tmp.renameTo(target)) {
                            tmp.copyTo(target, overwrite = true)
                            tmp.delete()
                        }
                        if (!isActive) {
                            target.delete()
                            return@runCatching null
                        }
                        val rel = "photos/$finalName"
                        onInstalled?.invoke(rel)
                        notifyMediaDownloaded(rel, localImport = true)
                        return@runCatching rel
                    } else {
                        tmp.delete()
                        return@runCatching null
                    }
                }

                // 2. 当 ContentProvider 未上报长度（-1）时，先对正向合规原图做有界拷贝以精确测量字节数，
                //    确保智能直通与 ≥20% + ≥100KiB 替换规则同样生效
                if (isCompliantUprightSource && measuredSourceSize <= 0L) {
                    if (copyBoundedCancellable(uri, origTmp, maxBytes) && origTmp.length() in 1..maxBytes) {
                        origCopied = true
                        measuredSourceSize = origTmp.length()
                    } else {
                        origTmp.delete()
                    }
                }

                var chosenExt = origExt
                var written = false
                if (isCompliantUprightSource &&
                    MediaCompressionPolicy.shouldPassthroughPhoto(
                        width = bounds.outWidth,
                        height = bounds.outHeight,
                        sizeBytes = measuredSourceSize,
                        mime = mime,
                        isUprightOrientation = true,
                    )
                ) {
                    val limit = MediaCompressionPolicy.photoPassthroughMaxBytes(bounds.outWidth, bounds.outHeight)
                    if (origCopied && origTmp.exists() && origTmp.length() in 1..limit) {
                        if (!origTmp.renameTo(tmp)) {
                            origTmp.copyTo(tmp, overwrite = true)
                            origTmp.delete()
                        }
                        origCopied = false
                        written = true
                    } else {
                        written = copyBoundedCancellable(uri, tmp, limit)
                        if (!written) tmp.delete()
                    }
                }

                // 3. minSdk 28+ 即便 BitmapFactory bounds 失败（如部分 HEIC/AVIF），仍允许 ImageDecoder 尝试直接解码
                if (!written) {
                    val ext = compressToStandardImage(
                        uri = uri,
                        bounds = bounds,
                        mime = mime,
                        orientation = orientation,
                        dateTimeOriginal = dateTimeOriginal,
                        dateTime = dateTime,
                        outFile = tmp,
                        maxBytes = maxBytes,
                    )
                    if (ext != null) {
                        // 若原图本身正向合规且压缩未能节省 ≥20% 且 ≥100KiB，改用原图直通避免无意义代际损耗
                        if (isCompliantUprightSource &&
                            measuredSourceSize in 1..maxBytes &&
                            !MediaCompressionPolicy.shouldPreferCompressedPhoto(measuredSourceSize, tmp.length())
                        ) {
                            val haveOrig = origCopied || (copyBoundedCancellable(uri, origTmp, maxBytes) && origTmp.length() in 1..maxBytes)
                            if (haveOrig && origTmp.exists() && origTmp.length() in 1..maxBytes) {
                                tmp.delete()
                                if (!origTmp.renameTo(tmp)) {
                                    origTmp.copyTo(tmp, overwrite = true)
                                    origTmp.delete()
                                }
                                origCopied = false
                                chosenExt = origExt
                                written = true
                            } else {
                                origTmp.delete()
                                chosenExt = ext
                                written = true
                            }
                        } else {
                            chosenExt = ext
                            written = true
                        }
                    } else {
                        tmp.delete()
                        // 编码失败时若原图本身正向合规且 ≤25 MiB，保留有效原图而不是丢弃
                        if (isCompliantUprightSource && measuredSourceSize in 1..maxBytes) {
                            val haveOrig = origCopied || (copyBoundedCancellable(uri, origTmp, maxBytes) && origTmp.length() in 1..maxBytes)
                            if (haveOrig && origTmp.exists() && origTmp.length() in 1..maxBytes) {
                                if (!origTmp.renameTo(tmp)) {
                                    origTmp.copyTo(tmp, overwrite = true)
                                    origTmp.delete()
                                }
                                origCopied = false
                                chosenExt = origExt
                                written = true
                            }
                        }
                    }
                }

                if (!written || tmp.length() <= 0L || tmp.length() > maxBytes) {
                    tmp.delete()
                    return@runCatching null
                }

                val finalName = "$baseUuid.$chosenExt"
                val target = File(photosDir, finalName)
                dest = target
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                if (!isActive) {
                    target.delete()
                    return@runCatching null
                }
                val rel = "photos/$finalName"
                onInstalled?.invoke(rel)
                notifyMediaDownloaded(rel, localImport = true)
                rel
            }.onFailure {
                tmp.delete()
                origTmp.delete()
                dest?.delete()
                if (it is CancellationException) throw it
            }.getOrNull()
        } finally {
            tmp.delete()
            origTmp.delete()
        }
    }

    /**
     * 导入成长短视频（合规紧凑 SDR MP4 智能直通，否则走硬件高速转码至 1080p HEVC/H.264，上限 80 MiB），
     * 自动提取高清 JPEG 封面海报（<=1920px）。
     * [onInstalled] 在文件原子落盘后立即触发，确保即便在协程切回调用方瞬间发生取消也能由调用方回收；
     * [onProgress] 节流回调 0f..1f 导入进度；
     * [onSourceSha256Computed] 在原件直通流式拷贝时顺路回传源文件 SHA-256，避免重复读盘。
     */
    suspend fun importVideoFromUri(
        uri: Uri,
        onProgress: ((Float) -> Unit)? = null,
        onSourceSha256Computed: ((String) -> Unit)? = null,
        onInstalled: ((videoPath: String, posterPath: String) -> Unit)? = null,
    ): ImportedVideoDraft? = withContext(Dispatchers.IO) {
        val videoUuid = UUID.randomUUID().toString()
        val providerMime = context.contentResolver.getType(uri)?.lowercase()?.trim().orEmpty()
        var mime = providerMime.ifBlank { "video/mp4" }
        var ext = when {
            providerMime.contains("quicktime") || providerMime.contains("mov") -> "mov"
            providerMime.contains("webm") -> "webm"
            providerMime.contains("matroska") || providerMime.contains("mkv") -> "mkv"
            providerMime.contains("3gpp") -> "3gp"
            else -> "mp4"
        }
        val tmpVideo = File(videosDir, "$videoUuid.part")
        val tmpPoster = File(videosDir, "${videoUuid}_poster.part")
        var destVideo: File? = null
        var destPoster: File? = null
        runCatching {
            val sourceSize = runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
            }.getOrDefault(-1L)

            // 探测真实容器（ftyp）与轨道后再决定智能直通或硬件转码（首选 HEVC Main 8-bit 3.5 Mbps，回退 H.264 High 5.2 Mbps）
            val transcodeOutcome = NativeVideoTranscoder.transcodeTo1080pMp4(
                context = context,
                sourceUri = uri,
                sourceMime = providerMime,
                sourceSizeBytes = sourceSize,
                outputMp4 = tmpVideo,
                onProgress = onProgress?.let { cb ->
                    { raw -> cb((raw * 0.94f).coerceIn(0f, 0.94f)) }
                },
            )

            var totalBytes: Long
            val sha256Hex: String
            when (transcodeOutcome) {
                is VideoTranscodeOutcome.Transcoded -> {
                    if (!tmpVideo.exists() || tmpVideo.length() !in 1..MAX_VIDEO_BYTES) {
                        tmpVideo.delete()
                        return@runCatching null
                    }
                    mime = "video/mp4"
                    ext = "mp4"
                    totalBytes = tmpVideo.length()
                    onProgress?.invoke(0.96f)
                    sha256Hex = com.family.babygrowth.data.sync.S3SigV4.sha256Hex(tmpVideo)
                }
                is VideoTranscodeOutcome.PassthroughRecommended,
                is VideoTranscodeOutcome.Failed,
                -> {
                    if (transcodeOutcome is VideoTranscodeOutcome.Failed) {
                        Log.w("PhotoStore", "视频硬件转码未产出(${transcodeOutcome.reason})，尝试原件有界拷贝兜底")
                        if (sourceSize > MAX_VIDEO_BYTES) {
                            tmpVideo.delete()
                            return@runCatching null
                        }
                    }
                    tmpVideo.delete()
                    onProgress?.invoke(0f)
                    val md = java.security.MessageDigest.getInstance("SHA-256")
                    totalBytes = 0L
                    val buf = ByteArray(64 * 1024)
                    var lastCopyProgress = -1f
                    val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                        val withinLimit = FileOutputStream(tmpVideo).use { output ->
                            while (true) {
                                if (!isActive) return@use false
                                val n = input.read(buf)
                                if (n <= 0) break
                                totalBytes += n
                                if (totalBytes > MAX_VIDEO_BYTES) return@use false
                                md.update(buf, 0, n)
                                output.write(buf, 0, n)
                                if (onProgress != null && sourceSize > 0L) {
                                    val p = ((totalBytes.toDouble() / sourceSize.toDouble()) * 0.92).toFloat().coerceIn(0f, 0.92f)
                                    if (p - lastCopyProgress >= 0.03f) {
                                        lastCopyProgress = p
                                        onProgress(p)
                                    }
                                }
                            }
                            output.flush()
                            true
                        }
                        withinLimit && totalBytes > 0L
                    } ?: false
                    if (!copied || !tmpVideo.exists() || tmpVideo.length() !in 1..MAX_VIDEO_BYTES) {
                        tmpVideo.delete()
                        return@runCatching null
                    }
                    sha256Hex = md.digest().joinToString("") { "%02x".format(it) }
                    onSourceSha256Computed?.invoke(sha256Hex)
                }
            }

            onProgress?.invoke(0.97f)
            var durationMs = 0L
            var hasVideoTrack = false
            var posterWritten = false
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(tmpVideo.absolutePath)
                hasVideoTrack = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
                    ?.equals("yes", ignoreCase = true) == true
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                val posterTimeUs = MediaCompressionPolicy.posterExtractTimeUs(durationMs)
                // 优先走关键帧快速抽帧（OPTION_CLOSEST_SYNC，~30ms），避免每段视频做耗时的逐帧精确解码；取不到再回退
                runCatching {
                    val rawFrame = retriever.getScaledFrameAtTime(
                        posterTimeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        VIDEO_POSTER_MAX_EDGE_PX,
                        VIDEO_POSTER_MAX_EDGE_PX,
                    ) ?: retriever.getScaledFrameAtTime(
                        posterTimeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST,
                        VIDEO_POSTER_MAX_EDGE_PX,
                        VIDEO_POSTER_MAX_EDGE_PX,
                    ) ?: retriever.getFrameAtTime(posterTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: if (posterTimeUs > 0L) {
                            retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        } else {
                            null
                        }
                    if (rawFrame != null) {
                        hasVideoTrack = true
                        var scaledFrame = rawFrame
                        try {
                            val edge = max(rawFrame.width, rawFrame.height)
                            if (edge > VIDEO_POSTER_MAX_EDGE_PX) {
                                val ratio = VIDEO_POSTER_MAX_EDGE_PX.toFloat() / edge.toFloat()
                                val tw = (rawFrame.width * ratio).toInt().coerceAtLeast(1)
                                val th = (rawFrame.height * ratio).toInt().coerceAtLeast(1)
                                scaledFrame = rawFrame.scale(tw, th, true)
                            }
                            posterWritten = FileOutputStream(tmpPoster).use { out ->
                                val ok = scaledFrame.compress(
                                    Bitmap.CompressFormat.JPEG,
                                    MediaCompressionPolicy.VIDEO_POSTER_JPEG_QUALITY,
                                    out,
                                )
                                if (ok) out.flush()
                                ok
                            } && tmpPoster.exists() && tmpPoster.length() > 0L
                        } finally {
                            if (scaledFrame !== rawFrame) scaledFrame.recycle()
                            rawFrame.recycle()
                        }
                    }
                }
            } finally {
                runCatching { retriever.release() }
            }

            if (!hasVideoTrack) {
                tmpVideo.delete()
                tmpPoster.delete()
                return@runCatching null
            }

            val finalVideoName = "$videoUuid.$ext"
            val targetVideo = File(videosDir, finalVideoName)
            destVideo = targetVideo
            if (!tmpVideo.renameTo(targetVideo)) {
                tmpVideo.copyTo(targetVideo, overwrite = true)
                tmpVideo.delete()
            }

            var posterRel = ""
            if (posterWritten) {
                val finalPosterName = "${videoUuid}_poster.jpg"
                val targetPoster = File(videosDir, finalPosterName)
                destPoster = targetPoster
                if (!tmpPoster.renameTo(targetPoster)) {
                    tmpPoster.copyTo(targetPoster, overwrite = true)
                    tmpPoster.delete()
                }
                posterRel = "videos/$finalPosterName"
            } else {
                tmpPoster.delete()
            }

            if (!isActive) {
                targetVideo.delete()
                destPoster?.delete()
                return@runCatching null
            }

            val videoRel = "videos/$finalVideoName"
            shaCache[videoRel] = Triple(targetVideo.length(), targetVideo.lastModified(), sha256Hex)
            onProgress?.invoke(1f)
            onInstalled?.invoke(videoRel, posterRel)
            notifyMediaDownloaded(videoRel, localImport = true)
            if (posterRel.isNotBlank()) notifyMediaDownloaded(posterRel, localImport = true)
            ImportedVideoDraft(
                syncId = videoUuid,
                videoPath = videoRel,
                posterPath = posterRel,
                durationMs = durationMs,
                sizeBytes = totalBytes,
                sha256 = sha256Hex,
                mimeType = mime,
            )
        }.onFailure {
            tmpVideo.delete()
            tmpPoster.delete()
            destVideo?.delete()
            destPoster?.delete()
            if (it is CancellationException) throw it
        }.getOrNull()
    }

    /** 检测 WebP 文件头是否带 VP8X ANIM 标志（动图 WebP），避免因体积触发静态解码丢失动画帧 */
    private fun isAnimatedWebp(uri: Uri): Boolean {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val header = ByteArray(32)
                var read = 0
                while (read < header.size) {
                    val n = input.read(header, read, header.size - read)
                    if (n <= 0) break
                    read += n
                }
                if (read < 21) return@use false
                val isRiff = header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
                    header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte()
                val isWebp = header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() &&
                    header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte()
                val isVp8x = header[12] == 'V'.code.toByte() && header[13] == 'P'.code.toByte() &&
                    header[14] == '8'.code.toByte() && header[15] == 'X'.code.toByte()
                isRiff && isWebp && isVp8x && ((header[20].toInt() and 0x02) != 0)
            } ?: false
        }.getOrDefault(false)
    }

    /** 逐行扫描判断位图是否真正包含半透明/透明像素（仅占单行 IntArray，遇首个透明像素即短路返回） */
    private fun hasRealTransparency(bitmap: Bitmap): Boolean {
        if (!bitmap.hasAlpha()) return false
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return false
        val row = IntArray(w)
        for (y in 0 until h) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                if ((row[x] ushr 24) < 0xFF) return true
            }
        }
        return false
    }

    private suspend fun copyBoundedCancellable(uri: Uri, outFile: File, limitBytes: Long): Boolean {
        val buf = ByteArray(64 * 1024)
        var total = 0L
        return context.contentResolver.openInputStream(uri)?.use { input ->
            val withinLimit = FileOutputStream(outFile).use { output ->
                while (true) {
                    if (!kotlinx.coroutines.currentCoroutineContext().isActive) {
                        return@use false
                    }
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > limitBytes) return@use false
                    output.write(buf, 0, n)
                }
                output.flush()
                true
            }
            withinLimit && total > 0L
        } ?: false
    }

    private enum class HeicEncodeStatus { SUCCESS, OVERSIZED, FAILED }

    private suspend fun encodeHeicHardware(
        bitmap: Bitmap,
        quality: Int,
        exifBlock: ByteArray?,
        outFile: File,
        maxBytes: Long,
    ): HeicEncodeStatus {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return HeicEncodeStatus.FAILED
        if (!kotlinx.coroutines.currentCoroutineContext().isActive) return HeicEncodeStatus.FAILED
        return heicEncoderSemaphore.withPermit {
            if (!kotlinx.coroutines.currentCoroutineContext().isActive) return@withPermit HeicEncodeStatus.FAILED
            outFile.delete()
            try {
                Api29HeicEncoder.encode(
                    bitmap = bitmap,
                    quality = quality,
                    exifBlock = exifBlock,
                    outFile = outFile,
                    timeoutMs = HEIC_ENCODE_TIMEOUT_MS,
                )
                val len = if (outFile.exists()) outFile.length() else 0L
                when {
                    len in 1..maxBytes -> HeicEncodeStatus.SUCCESS
                    len > maxBytes -> {
                        outFile.delete()
                        HeicEncodeStatus.OVERSIZED
                    }
                    else -> {
                        outFile.delete()
                        HeicEncodeStatus.FAILED
                    }
                }
            } catch (ce: CancellationException) {
                outFile.delete()
                throw ce
            } catch (t: Throwable) {
                Log.w("PhotoStore", "硬件 HEIC 编码失败，将自动回退 WebP/JPEG：${t.message}")
                outFile.delete()
                HeicEncodeStatus.FAILED
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private object Api29HeicEncoder {
        fun encode(
            bitmap: Bitmap,
            quality: Int,
            exifBlock: ByteArray?,
            outFile: File,
            timeoutMs: Long,
        ) {
            val writer = HeifWriter.Builder(
                outFile.absolutePath,
                bitmap.width,
                bitmap.height,
                HeifWriter.INPUT_MODE_BITMAP,
            )
                .setQuality(quality)
                .setGridEnabled(true)
                .setMaxImages(1)
                .setPrimaryIndex(0)
                .setRotation(0)
                .setEncoderPreference(
                    EncoderPreference.Builder()
                        .setEncoderType(EncoderPreference.HARDWARE_ENCODER_ONLY)
                        .build(),
                )
                .build()
            val closeable: AutoCloseable = writer
            try {
                writer.start()
                writer.addBitmap(bitmap)
                if (exifBlock != null && exifBlock.isNotEmpty()) {
                    writer.addExifData(0, exifBlock, 0, exifBlock.size)
                }
                writer.stop(timeoutMs)
            } finally {
                runCatching { closeable.close() }
            }
        }
    }

    private suspend fun compressToStandardImage(
        uri: Uri,
        bounds: BitmapFactory.Options,
        mime: String,
        orientation: Int,
        dateTimeOriginal: String?,
        dateTime: String?,
        outFile: File,
        maxBytes: Long,
    ): String? {
        // minSdk 28+ 优先通过 ImageDecoder 单次完成缩放、EXIF 自动转正与 P3->sRGB 色彩转换，杜绝双份位图峰值 OOM
        var decoded: Bitmap? = runCatching {
            val src = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                val (tw, th) = MediaCompressionPolicy.computePhotoTargetDimensions(
                    srcWidth = info.size.width,
                    srcHeight = info.size.height,
                )
                if (tw > 0 && th > 0 && (tw != info.size.width || th != info.size.height)) {
                    decoder.setTargetSize(tw, th)
                }
            }
        }.getOrNull()
        val alreadyOriented = decoded != null
        if (decoded == null) {
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val sample = computeSafeSampleSize(bounds.outWidth, bounds.outHeight, MAX_IMPORT_EDGE_PX, PHOTO_MAX_DECODE_PIXELS)
            decoded = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(
                    it,
                    null,
                    BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
                    },
                )
            } ?: return null
        }

        var finalBmp: Bitmap = decoded
        try {
            if (!alreadyOriented) {
                val (tw, th) = MediaCompressionPolicy.computePhotoTargetDimensions(decoded.width, decoded.height)
                val sx = if (tw in 1 until decoded.width) tw.toFloat() / decoded.width.toFloat() else 1f
                val sy = if (th in 1 until decoded.height) th.toFloat() / decoded.height.toFloat() else 1f
                val scale = minOf(sx, sy)
                val matrix = Matrix()
                if (scale < 1f) matrix.postScale(scale, scale)
                when (orientation) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                    ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                    ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                    ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
                    ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
                    ExifInterface.ORIENTATION_TRANSPOSE -> {
                        matrix.postRotate(90f)
                        matrix.postScale(-1f, 1f)
                    }
                    ExifInterface.ORIENTATION_TRANSVERSE -> {
                        matrix.postRotate(270f)
                        matrix.postScale(-1f, 1f)
                    }
                }
                if (!matrix.isIdentity) {
                    finalBmp = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                }
            }

            // 仅对真正包含透明像素的 PNG/WebP 启用无损通道；不透明照片在 Android 10+ 优先硬件 HEIC 极速编码，回退 WEBP_LOSSY Q88 / JPEG Q88
            val preserveAlpha = mime != "image/jpeg" && mime != "image/heic" && mime != "image/heif" && hasRealTransparency(finalBmp)
            if (!preserveAlpha &&
                supportsHardwareHeic &&
                finalBmp.width >= MIN_HEIC_EDGE_PX &&
                finalBmp.height >= MIN_HEIC_EDGE_PX
            ) {
                val exifBlock = MediaCompressionPolicy.buildMinimalExifBlock(
                    dateTimeOriginal = dateTimeOriginal,
                    dateTime = dateTime,
                )
                when (encodeHeicHardware(finalBmp, MediaCompressionPolicy.PHOTO_HEIC_QUALITY, exifBlock, outFile, maxBytes)) {
                    HeicEncodeStatus.SUCCESS -> return "heic"
                    HeicEncodeStatus.OVERSIZED -> {
                        if (encodeHeicHardware(finalBmp, MediaCompressionPolicy.PHOTO_HEIC_FALLBACK_QUALITY, exifBlock, outFile, maxBytes) == HeicEncodeStatus.SUCCESS) {
                            return "heic"
                        }
                    }
                    HeicEncodeStatus.FAILED -> Unit
                }
            }

            val (primaryFormat, primaryQuality, primaryExt) = when {
                preserveAlpha && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
                    Triple(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, "webp")
                preserveAlpha ->
                    Triple(Bitmap.CompressFormat.PNG, 100, "png")
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
                    Triple(Bitmap.CompressFormat.WEBP_LOSSY, MediaCompressionPolicy.PHOTO_WEBP_QUALITY, "webp")
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                    @Suppress("DEPRECATION")
                    Triple(Bitmap.CompressFormat.WEBP, MediaCompressionPolicy.PHOTO_WEBP_QUALITY, "webp")
                }
                else ->
                    Triple(Bitmap.CompressFormat.JPEG, MediaCompressionPolicy.PHOTO_JPEG_FALLBACK_QUALITY, "jpg")
            }

            val hasDateExif = !dateTimeOriginal.isNullOrBlank() || !dateTime.isNullOrBlank()
            fun writeAndTag(fmt: Bitmap.CompressFormat, quality: Int, ext: String): Boolean {
                val ok = FileOutputStream(outFile).use { out ->
                    val written = finalBmp.compress(fmt, quality, out)
                    if (written) out.flush()
                    written
                }
                if (!ok || !outFile.exists() || outFile.length() !in 1..maxBytes) return false
                // 像素已转正且 Bitmap.compress 本身不含 GPS；仅在存在拍摄日期时才回写 EXIF，避免无意义整文件重写
                if (hasDateExif && (ext == "webp" || ext == "jpg")) {
                    runCatching {
                        val outExif = ExifInterface(outFile.absolutePath)
                        outExif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
                        if (!dateTimeOriginal.isNullOrBlank()) {
                            outExif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, dateTimeOriginal)
                        }
                        if (!dateTime.isNullOrBlank()) {
                            outExif.setAttribute(ExifInterface.TAG_DATETIME, dateTime)
                        }
                        outExif.saveAttributes()
                    }
                }
                // 回写 EXIF 后再次校验体积上限，避免临近 25 MiB 边界加完 EXIF 后超限
                return outFile.exists() && outFile.length() in 1..maxBytes
            }

            if (writeAndTag(primaryFormat, primaryQuality, primaryExt)) {
                return primaryExt
            }
            // 超限降档重试：API 30+ 统一回退 WEBP_LOSSY Q85（仍保留透明通道），API 29 非透明回退 WEBP Q85，旧版非透明回退 JPEG Q82
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (writeAndTag(Bitmap.CompressFormat.WEBP_LOSSY, MediaCompressionPolicy.PHOTO_WEBP_FALLBACK_QUALITY, "webp")) {
                    return "webp"
                }
            } else if (!preserveAlpha && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                @Suppress("DEPRECATION")
                if (writeAndTag(Bitmap.CompressFormat.WEBP, MediaCompressionPolicy.PHOTO_WEBP_FALLBACK_QUALITY, "webp")) {
                    return "webp"
                }
            } else if (!preserveAlpha) {
                if (writeAndTag(Bitmap.CompressFormat.JPEG, 82, "jpg")) {
                    return "jpg"
                }
            }
            outFile.delete()
            return null
        } finally {
            if (finalBmp !== decoded) finalBmp.recycle()
            decoded.recycle()
        }
    }

    /**
     * 导入家庭成员自定义头像：按 EXIF 矫正方向、居中裁为正方形（<=512px）并保存至独立 avatars/ 目录，
     * 与 photos/、videos/ 隔离，确保旧版 v5.0 的 S3 孤儿清理器永不误删 v5.1 家庭成员头像。
     */
    suspend fun importAvatarFromUri(uri: Uri): String? = withContext(Dispatchers.IO) {
        val baseUuid = UUID.randomUUID().toString()
        val tmp = File(avatarsDir, "$baseUuid.part")
        var dest: File? = null
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            val orientation = runCatching {
                context.contentResolver.openInputStream(uri)?.use {
                    ExifInterface(it).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                }
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

            val sample = computeSafeSampleSize(bounds.outWidth, bounds.outHeight, AVATAR_MAX_EDGE_PX, MAX_DECODE_PIXELS)
            val decoded = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return@runCatching null

            var oriented: Bitmap = decoded
            var squared: Bitmap? = null
            try {
                val matrix = Matrix()
                when (orientation) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                    ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                    ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                    ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
                    ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
                    ExifInterface.ORIENTATION_TRANSPOSE -> {
                        matrix.postRotate(90f); matrix.postScale(-1f, 1f)
                    }
                    ExifInterface.ORIENTATION_TRANSVERSE -> {
                        matrix.postRotate(270f); matrix.postScale(-1f, 1f)
                    }
                }
                if (!matrix.isIdentity) {
                    oriented = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                }
                val side = minOf(oriented.width, oriented.height).coerceAtLeast(1)
                val x = ((oriented.width - side) / 2).coerceAtLeast(0)
                val y = ((oriented.height - side) / 2).coerceAtLeast(0)
                val cropped = Bitmap.createBitmap(oriented, x, y, side, side)
                squared = if (side > AVATAR_MAX_EDGE_PX) {
                    val scaled = cropped.scale(AVATAR_MAX_EDGE_PX, AVATAR_MAX_EDGE_PX, true)
                    if (scaled !== cropped) cropped.recycle()
                    scaled
                } else {
                    cropped
                }
                val ok = FileOutputStream(tmp).use { out ->
                    val written = squared.compress(Bitmap.CompressFormat.JPEG, AVATAR_JPEG_QUALITY, out)
                    if (written) out.flush()
                    written
                }
                if (!ok || !tmp.exists() || tmp.length() !in 1..MAX_AVATAR_BYTES) {
                    tmp.delete()
                    return@runCatching null
                }
            } finally {
                if (squared != null && squared !== oriented && squared !== decoded) squared.recycle()
                if (oriented !== decoded) oriented.recycle()
                decoded.recycle()
            }

            val finalFile = File(avatarsDir, "$baseUuid.jpg")
            dest = finalFile
            if (!tmp.renameTo(finalFile)) {
                tmp.copyTo(finalFile, overwrite = true)
                tmp.delete()
            }
            if (!finalFile.exists() || finalFile.length() <= 0L) {
                finalFile.delete()
                return@runCatching null
            }
            val rel = "avatars/$baseUuid.jpg"
            sha256OfCached(rel, finalFile)
            notifyMediaDownloaded(rel, localImport = true)
            rel
        }.onFailure {
            tmp.delete()
            dest?.delete()
            if (it is CancellationException) throw it
        }.getOrNull()
    }

    fun delete(relativePath: String) {
        shaCache.remove(relativePath)
        runCatching { fileOfOrNull(relativePath)?.delete() }
    }

    companion object {
        const val MAX_PASSTHROUGH_EDGE_PX = MediaCompressionPolicy.PHOTO_MAX_EDGE_PX
        const val MAX_IMPORT_EDGE_PX = MediaCompressionPolicy.PHOTO_MAX_EDGE_PX
        const val IMPORT_JPEG_QUALITY = MediaCompressionPolicy.PHOTO_JPEG_FALLBACK_QUALITY
        const val SMALL_JPEG_PASSTHROUGH_BYTES = MediaCompressionPolicy.PHOTO_PASSTHROUGH_MAX_BYTES
        const val MAX_DECODE_PIXELS = 16_000_000L
        const val PHOTO_MAX_DECODE_PIXELS = MediaCompressionPolicy.PHOTO_FALLBACK_DECODE_MAX_PIXELS
        const val MAX_VIDEO_BYTES = MediaCompressionPolicy.VIDEO_HARD_MAX_BYTES
        const val VIDEO_POSTER_MAX_EDGE_PX = MediaCompressionPolicy.VIDEO_POSTER_MAX_EDGE_PX
        const val AVATAR_MAX_EDGE_PX = 512
        const val AVATAR_JPEG_QUALITY = 90
        const val MAX_AVATAR_BYTES = 10L * 1024L * 1024L
        private const val MIN_HEIC_EDGE_PX = 64
        private const val HEIC_ENCODE_TIMEOUT_MS = 10_000L

        private val SAFE_PHOTO_PATH = Regex("^photos/[A-Za-z0-9._-]+$")
        private val SAFE_VIDEO_PATH = Regex("^videos/[A-Za-z0-9._-]+$")
        private val SAFE_AVATAR_PATH = Regex("^avatars/[A-Za-z0-9._-]+$")

        fun computeSafeSampleSize(width: Int, height: Int, maxEdge: Int, maxDecodePixels: Long = MAX_DECODE_PIXELS): Int {
            var sample = 1
            while (
                max(width / sample, height / sample) > maxEdge * 2 ||
                (width.toLong() / sample) * (height.toLong() / sample) > maxDecodePixels
            ) {
                sample *= 2
            }
            return sample
        }

        fun isValidRelativePath(relativePath: String): Boolean =
            SAFE_PHOTO_PATH.matches(relativePath) &&
                !relativePath.contains("..") &&
                relativePath != "photos/." &&
                relativePath != "photos/.."

        fun isValidVideoPath(relativePath: String): Boolean =
            SAFE_VIDEO_PATH.matches(relativePath) &&
                !relativePath.contains("..") &&
                relativePath != "videos/." &&
                relativePath != "videos/.."

        fun isValidAvatarPath(relativePath: String): Boolean =
            SAFE_AVATAR_PATH.matches(relativePath) &&
                !relativePath.contains("..") &&
                relativePath != "avatars/." &&
                relativePath != "avatars/.."

        fun isValidMediaPath(relativePath: String): Boolean =
            isValidRelativePath(relativePath) || isValidVideoPath(relativePath) || isValidAvatarPath(relativePath)
    }
}
