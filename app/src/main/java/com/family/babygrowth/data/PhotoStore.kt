package com.family.babygrowth.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import com.family.babygrowth.data.backup.BackupCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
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

class PhotoStore(private val context: Context) {
    val rootDir: File get() = context.filesDir
    private val cachedPhotosDir: File by lazy { File(context.filesDir, "photos").apply { mkdirs() } }
    private val cachedVideosDir: File by lazy { File(context.filesDir, "videos").apply { mkdirs() } }
    private val cachedAvatarsDir: File by lazy { File(context.filesDir, "avatars").apply { mkdirs() } }
    val photosDir: File get() = cachedPhotosDir.also { if (!it.exists()) it.mkdirs() }
    val videosDir: File get() = cachedVideosDir.also { if (!it.exists()) it.mkdirs() }
    val avatarsDir: File get() = cachedAvatarsDir.also { if (!it.exists()) it.mkdirs() }

    private val _avatarRefreshEpoch = MutableStateFlow(0)
    val avatarRefreshEpoch: StateFlow<Int> = _avatarRefreshEpoch.asStateFlow()

    fun notifyAvatarDownloaded() {
        _avatarRefreshEpoch.value = _avatarRefreshEpoch.value + 1
    }

    private val shaCache = java.util.concurrent.ConcurrentHashMap<String, Triple<Long, Long, String>>()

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

    fun isVideoUri(uri: Uri): Boolean =
        context.contentResolver.getType(uri)?.lowercase()?.startsWith("video/") == true

    /**
     * 在 IO 线程导入系统相册图片到应用私有目录（清晰度第一）：
     * - 正向 JPEG（<=4 MiB 且长边 <=3072px）直接字节级无损直通，零二次压缩；
     * - 带透明通道的 PNG/WebP 优先采用无损 WEBP_LOSSLESS（API 30+）或 PNG，仅在超 25 MiB 协议上限时温和降档；
     * - 其余相机超大图按 16MP 解码像素预算防 OOM 采样并矫正 EXIF 方向，缩放至长边 2560px / JPEG 92 高保真保存。
     */
    suspend fun importFromUri(uri: Uri): String? = withContext(Dispatchers.IO) {
        val baseUuid = UUID.randomUUID().toString()
        val tmp = File(photosDir, "$baseUuid.part")
        var dest: File? = null
        runCatching {
            val maxBytes = BackupCodec.DEFAULT_MAX_PHOTO_BYTES
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }

            val orientation = runCatching {
                context.contentResolver.openInputStream(uri)?.use {
                    ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                } ?: ExifInterface.ORIENTATION_NORMAL
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

            val mime = bounds.outMimeType?.lowercase().orEmpty()
            val isAlreadyCrispUprightJpeg = bounds.outWidth > 0 &&
                bounds.outHeight > 0 &&
                mime == "image/jpeg" &&
                max(bounds.outWidth, bounds.outHeight) <= MAX_PASSTHROUGH_EDGE_PX &&
                (orientation == ExifInterface.ORIENTATION_NORMAL || orientation == ExifInterface.ORIENTATION_UNDEFINED)

            var chosenExt = "jpg"
            var written = false
            if (isAlreadyCrispUprightJpeg) {
                written = copyBounded(uri, tmp, SMALL_JPEG_PASSTHROUGH_BYTES)
                if (!written) tmp.delete()
            }

            if (!written && bounds.outWidth > 0 && bounds.outHeight > 0) {
                val ext = compressToStandardImage(uri, bounds, mime, orientation, tmp, maxBytes)
                if (ext != null) {
                    chosenExt = ext
                    written = true
                } else {
                    tmp.delete()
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
            runCatching { sha256OfCached(rel, target) }
            rel
        }.onFailure {
            tmp.delete()
            dest?.delete()
            if (it is CancellationException) throw it
        }.getOrNull()
    }

    /**
     * 原画无损导入高清成长短视频（不转码、不压糊，上限 80 MiB），自动提取方向正确的高清 JPEG 封面海报（<=1920px）。
     * [onInstalled] 在文件原子落盘后立即触发，确保即便在协程切回调用方瞬间发生取消也能由调用方回收。
     */
    suspend fun importVideoFromUri(
        uri: Uri,
        onInstalled: ((videoPath: String, posterPath: String) -> Unit)? = null,
    ): ImportedVideoDraft? = withContext(Dispatchers.IO) {
        val videoUuid = UUID.randomUUID().toString()
        val rawMime = context.contentResolver.getType(uri)?.lowercase()?.trim().orEmpty()
            .ifBlank { "video/mp4" }
        var mime = rawMime
        var ext = when {
            rawMime.contains("quicktime") || rawMime.contains("mov") -> "mov"
            rawMime.contains("webm") -> "webm"
            rawMime.contains("matroska") || rawMime.contains("mkv") -> "mkv"
            rawMime.contains("3gpp") -> "3gp"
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

            // 优先通过原生硬件转码器把 4K / 大体积（含 >80 MiB）视频压至 1080p H.264 MP4；
            // 小于 15 MiB 的 1080p MP4 或 HDR/非 AAC 原件（<=80 MiB）自动直通拷贝
            val transcodeOutcome = NativeVideoTranscoder.transcodeTo1080pMp4(
                context = context,
                sourceUri = uri,
                sourceMime = rawMime,
                sourceSizeBytes = sourceSize,
                outputMp4 = tmpVideo,
            )

            var totalBytes: Long
            val sha256Hex: String
            if (transcodeOutcome is VideoTranscodeOutcome.Transcoded &&
                tmpVideo.exists() &&
                tmpVideo.length() in 1..MAX_VIDEO_BYTES
            ) {
                mime = "video/mp4"
                ext = "mp4"
                totalBytes = tmpVideo.length()
                sha256Hex = com.family.babygrowth.data.sync.S3SigV4.sha256Hex(tmpVideo)
            } else {
                tmpVideo.delete()
                val md = java.security.MessageDigest.getInstance("SHA-256")
                totalBytes = 0L
                val buf = ByteArray(32 * 1024)
                val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tmpVideo).use { output ->
                        while (true) {
                            if (!isActive) return@use false
                            val n = input.read(buf)
                            if (n <= 0) break
                            totalBytes += n
                            if (totalBytes > MAX_VIDEO_BYTES) return@use false
                            md.update(buf, 0, n)
                            output.write(buf, 0, n)
                        }
                        output.flush()
                    }
                    totalBytes > 0L
                } ?: false
                if (!copied || !tmpVideo.exists() || tmpVideo.length() !in 1..MAX_VIDEO_BYTES) {
                    tmpVideo.delete()
                    return@runCatching null
                }
                sha256Hex = md.digest().joinToString("") { "%02x".format(it) }
            }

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
                val rawFrame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(
                        0L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        VIDEO_POSTER_MAX_EDGE_PX,
                        VIDEO_POSTER_MAX_EDGE_PX,
                    ) ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } else {
                    retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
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
                            val ok = scaledFrame.compress(Bitmap.CompressFormat.JPEG, 90, out)
                            if (ok) out.flush()
                            ok
                        } && tmpPoster.exists() && tmpPoster.length() > 0L
                    } finally {
                        if (scaledFrame !== rawFrame) scaledFrame.recycle()
                        rawFrame.recycle()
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
            onInstalled?.invoke(videoRel, posterRel)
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

    private fun copyBounded(uri: Uri, outFile: File, limitBytes: Long): Boolean {
        val buf = ByteArray(16 * 1024)
        var total = 0L
        return context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(outFile).use { output ->
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > limitBytes) return false
                    output.write(buf, 0, n)
                }
                output.flush()
            }
            total > 0L
        } ?: false
    }

    private fun compressToStandardImage(
        uri: Uri,
        bounds: BitmapFactory.Options,
        mime: String,
        orientation: Int,
        outFile: File,
        maxBytes: Long,
    ): String? {
        val sample = computeSafeSampleSize(bounds.outWidth, bounds.outHeight, MAX_IMPORT_EDGE_PX, PHOTO_MAX_DECODE_PIXELS)
        val decoded = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null

        var finalBmp: Bitmap = decoded
        try {
            val maxEdge = max(decoded.width, decoded.height)
            val scale = if (maxEdge > MAX_IMPORT_EDGE_PX) MAX_IMPORT_EDGE_PX.toFloat() / maxEdge.toFloat() else 1f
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

            // 透明 PNG/WebP 优先无损保留透明通道；超 25 MiB 上限时降级为高质量 WEBP_LOSSY 92 保障同步成功
            val preserveAlpha = mime != "image/jpeg" && finalBmp.hasAlpha()
            val (format, quality, ext) = if (preserveAlpha) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Triple(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, "webp")
                } else {
                    Triple(Bitmap.CompressFormat.PNG, 100, "png")
                }
            } else {
                Triple(Bitmap.CompressFormat.JPEG, IMPORT_JPEG_QUALITY, "jpg")
            }

            var compressedOk = FileOutputStream(outFile).use { out ->
                val ok = finalBmp.compress(format, quality, out)
                if (ok) out.flush()
                ok
            }
            var finalExt = ext
            if (preserveAlpha && (!compressedOk || !outFile.exists() || outFile.length() !in 1..maxBytes) &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
            ) {
                compressedOk = FileOutputStream(outFile).use { out ->
                    val ok = finalBmp.compress(Bitmap.CompressFormat.WEBP_LOSSY, IMPORT_JPEG_QUALITY, out)
                    if (ok) out.flush()
                    ok
                }
                finalExt = "webp"
            }
            if (!compressedOk || !outFile.exists() || outFile.length() !in 1..maxBytes) {
                outFile.delete()
                return null
            }
            return finalExt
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
        const val MAX_PASSTHROUGH_EDGE_PX = 3840
        const val MAX_IMPORT_EDGE_PX = 3840
        const val IMPORT_JPEG_QUALITY = 92
        const val SMALL_JPEG_PASSTHROUGH_BYTES = 4L * 1024L * 1024L
        const val MAX_DECODE_PIXELS = 16_000_000L
        // 4K 照片单次解码像素上限：允许 4032×3024(12MP) / 3840×2880(11MP) 以 inSampleSize=1 解码，同时避免 5120×3840(20MP) 双份位图峰值 OOM
        const val PHOTO_MAX_DECODE_PIXELS = 15_000_000L
        const val MAX_VIDEO_BYTES = 80L * 1024L * 1024L
        const val VIDEO_POSTER_MAX_EDGE_PX = 1920
        const val AVATAR_MAX_EDGE_PX = 512
        const val AVATAR_JPEG_QUALITY = 90
        const val MAX_AVATAR_BYTES = 10L * 1024L * 1024L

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
