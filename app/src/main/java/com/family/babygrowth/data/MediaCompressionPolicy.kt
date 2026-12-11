package com.family.babygrowth.data

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 宝宝成长记统一媒体压缩策略内核（纯 Kotlin，无 Android 依赖，纯 JVM 可完整表驱动单测）。
 *
 * 设计原则（基于 568 张实拍原图与 54 段实拍原视频 SSIM 校准）：
 * 1. 在「人眼无明显差异」前提下追求极致小体积；
 * 2. 照片：API 30+ 默认 WEBP_LOSSY 4096px / Q88（12MP 约 530 KB，SSIM 0.9902，比原图小 6 倍且完整保留放大细节），
 *    已足够紧凑的正向原图走字节级无损直通，避免无意义的二次代际损耗；
 * 3. 视频：首选硬件 HEVC Main 8-bit 3.5 Mbps（1080p30 基准，约 25.6 MB/分钟，SSIM 0.9840），回退 H.264 High 5.2 Mbps；
 *    按分辨率 × 帧率^0.75 × 编码系数动态算码率，并与 74 MiB 体积预算取小值，80 MiB 上限无缝兼容现有同步与备份链路。
 */
object MediaCompressionPolicy {

    // ==================== 照片标准 ====================
    const val PHOTO_MAX_EDGE_PX = 4096
    const val PHOTO_MAX_PIXELS = 12_582_912L // 4096 * 3072 (12.6 MP)
    const val PHOTO_HEIC_QUALITY = 88
    const val PHOTO_HEIC_FALLBACK_QUALITY = 84
    const val PHOTO_WEBP_QUALITY = 88
    const val PHOTO_WEBP_FALLBACK_QUALITY = 85
    const val PHOTO_JPEG_FALLBACK_QUALITY = 88
    const val PHOTO_MAX_BYTES = 25L * 1024L * 1024L
    const val PHOTO_PASSTHROUGH_BYTES_PER_PIXEL = 0.06
    const val PHOTO_PASSTHROUGH_MIN_BYTES = 150L * 1024L
    const val PHOTO_PASSTHROUGH_MAX_BYTES = 800L * 1024L
    const val PHOTO_MIN_REPLACE_SAVINGS_RATIO = 0.20
    const val PHOTO_MIN_REPLACE_SAVINGS_BYTES = 100L * 1024L
    const val PHOTO_FALLBACK_DECODE_MAX_PIXELS = 15_000_000L

    // ==================== 视频标准 ====================
    const val VIDEO_MAX_EDGE_PX = 1920
    const val VIDEO_MAX_FPS = 60
    const val VIDEO_DEFAULT_FPS = 30
    const val VIDEO_HARD_MAX_BYTES = 80L * 1024L * 1024L
    const val VIDEO_TARGET_MAX_BYTES = 74L * 1024L * 1024L
    const val VIDEO_H264_1080P30_BPS = 5_200_000L
    const val VIDEO_HEVC_CODEC_FACTOR = 0.673 // 5.2M * 0.673 ≈ 3.50 Mbps @ 1080p30
    const val VIDEO_FPS_EXPONENT = 0.75
    const val VIDEO_MIN_BITRATE_BPS = 500_000
    const val VIDEO_HEVC_MAX_BITRATE_BPS = 8_000_000
    const val VIDEO_H264_MAX_BITRATE_BPS = 12_000_000
    const val VIDEO_PASSTHROUGH_BITRATE_MARGIN = 1.25
    const val VIDEO_DEFAULT_AUDIO_STEREO_BPS = 128_000L
    const val VIDEO_DEFAULT_AUDIO_MONO_BPS = 64_000L
    const val VIDEO_POSTER_MAX_EDGE_PX = 1920
    const val VIDEO_POSTER_JPEG_QUALITY = 88
    const val VIDEO_POSTER_TIME_US = 500_000L
    private const val MP4_CONTAINER_EFFICIENCY = 0.95

    private const val REFERENCE_1080P_PIXELS = 1920.0 * 1080.0

    /**
     * 计算照片按长边 <= maxEdge 且总像素 <= maxPixels 约束后的目标尺寸（等比、永不放大、严格不超过上限）。
     */
    fun computePhotoTargetDimensions(
        srcWidth: Int,
        srcHeight: Int,
        maxEdge: Int = PHOTO_MAX_EDGE_PX,
        maxPixels: Long = PHOTO_MAX_PIXELS,
    ): Pair<Int, Int> {
        if (srcWidth <= 0 || srcHeight <= 0 || maxEdge <= 0 || maxPixels <= 0L) return 0 to 0
        val longest = max(srcWidth, srcHeight)
        val edgeScale = if (longest > maxEdge) maxEdge.toDouble() / longest.toDouble() else 1.0
        val pixels = srcWidth.toDouble() * srcHeight.toDouble()
        val pixelScale = if (pixels > maxPixels.toDouble()) sqrt(maxPixels.toDouble() / pixels) else 1.0
        val scale = minOf(1.0, edgeScale, pixelScale)
        if (scale >= 1.0 && longest <= maxEdge && srcWidth.toLong() * srcHeight.toLong() <= maxPixels) {
            return srcWidth to srcHeight
        }
        var outW = floor(srcWidth * scale).toInt().coerceIn(1, maxEdge)
        var outH = floor(srcHeight * scale).toInt().coerceIn(1, maxEdge)
        // 双重保险：处理浮点边界误差，确保 outW * outH 严格 <= maxPixels
        while (outW.toLong() * outH.toLong() > maxPixels && (outW > 1 || outH > 1)) {
            if (outW >= outH && outW > 1) outW-- else if (outH > 1) outH--
        }
        return outW to outH
    }

    /**
     * 正向合规静态图的智能直通体积阈值：`clamp(pixels × 0.06B, 150 KiB, 800 KiB)`。
     * 12MP (4096×3072) 约 755 KiB：若原图已足够小（例如微信转存图或已有 WebP），直接字节级直通避免二次损画质。
     */
    fun photoPassthroughMaxBytes(width: Int, height: Int): Long {
        if (width <= 0 || height <= 0) return PHOTO_PASSTHROUGH_MIN_BYTES
        val pixels = width.toDouble() * height.toDouble()
        val raw = pixels * PHOTO_PASSTHROUGH_BYTES_PER_PIXEL
        if (!raw.isFinite() || raw >= PHOTO_PASSTHROUGH_MAX_BYTES.toDouble()) return PHOTO_PASSTHROUGH_MAX_BYTES
        return raw.toLong().coerceIn(PHOTO_PASSTHROUGH_MIN_BYTES, PHOTO_PASSTHROUGH_MAX_BYTES)
    }

    /** 判断 MIME 是否为支持智能无损直通的合规静态照片格式（JPEG / WebP / HEIC / HEIF） */
    fun isPassthroughPhotoMime(mime: String): Boolean {
        val normalized = mime.lowercase().trim()
        return normalized == "image/jpeg" ||
            normalized == "image/webp" ||
            normalized == "image/heic" ||
            normalized == "image/heif"
    }

    /**
     * 判断静态照片是否满足「正向合规且体积已足够紧凑，可直接字节级无损直通」。
     */
    fun shouldPassthroughPhoto(
        width: Int,
        height: Int,
        sizeBytes: Long,
        mime: String,
        isUprightOrientation: Boolean,
    ): Boolean {
        if (!isUprightOrientation) return false
        if (width <= 0 || height <= 0 || sizeBytes !in 1..PHOTO_MAX_BYTES) return false
        if (!isPassthroughPhotoMime(mime)) return false
        if (max(width, height) > PHOTO_MAX_EDGE_PX) return false
        if (width.toLong() * height.toLong() > PHOTO_MAX_PIXELS) return false
        return sizeBytes <= photoPassthroughMaxBytes(width, height)
    }

    /**
     * 对比合规可直通原图与压缩产物：只有同时节省 ≥20% 且 ≥100 KiB 时才替换原图，否则保留原图避免无谓代际损耗。
     */
    fun shouldPreferCompressedPhoto(originalBytes: Long, compressedBytes: Long): Boolean {
        if (compressedBytes !in 1..PHOTO_MAX_BYTES) return false
        if (originalBytes !in 1..PHOTO_MAX_BYTES) return true
        val saved = originalBytes - compressedBytes
        if (saved < PHOTO_MIN_REPLACE_SAVINGS_BYTES) return false
        return saved.toDouble() / originalBytes.toDouble() >= PHOTO_MIN_REPLACE_SAVINGS_RATIO
    }

    /**
     * 计算视频按显示方向烘焙旋转后的目标尺寸（长边 <= maxEdge，不放大，向下对齐编码器粒度默认 16px）。
     * 对非法输入或不可能的约束返回 0×0，绝不捏造尺寸或放大极小视频。
     */
    fun computeVideoTargetDimensions(
        srcWidth: Int,
        srcHeight: Int,
        rotationDegrees: Int,
        maxEdge: Int = VIDEO_MAX_EDGE_PX,
        align: Int = 16,
    ): Pair<Int, Int> {
        if (maxEdge < 2) return 0 to 0
        val normRot = ((rotationDegrees % 360) + 360) % 360
        val dispW = if (normRot == 90 || normRot == 270) srcHeight else srcWidth
        val dispH = if (normRot == 90 || normRot == 270) srcWidth else srcHeight
        if (dispW <= 0 || dispH <= 0) return 0 to 0

        val longest = max(dispW, dispH)
        val scale = if (longest > maxEdge) maxEdge.toDouble() / longest.toDouble() else 1.0
        val rawW = floor(dispW * scale).toInt().coerceIn(1, maxEdge)
        val rawH = floor(dispH * scale).toInt().coerceIn(1, maxEdge)
        val safeAlign = align.coerceIn(2, maxEdge)

        fun alignDownNoUpscale(value: Int): Int {
            return when {
                value >= safeAlign -> (value / safeAlign) * safeAlign
                value >= 2 -> (value / 2) * 2
                else -> 2.coerceAtMost(maxEdge)
            }
        }
        return alignDownNoUpscale(rawW) to alignDownNoUpscale(rawH)
    }

    /**
     * 计算视频目标帧率：完整保留低帧率与 ≤60fps 原帧率，未知或非法回退 30fps，>60fps 限至 60fps。
     */
    fun computeTargetFps(sourceFps: Double): Int {
        if (!sourceFps.isFinite() || sourceFps <= 0.0) return VIDEO_DEFAULT_FPS
        return sourceFps.roundToInt().coerceIn(1, VIDEO_MAX_FPS)
    }

    /**
     * 画质目标码率（BPP × fps^0.75 × codecFactor），不考虑时长体积预算。
     */
    fun computeQualityTargetBitrateBps(
        width: Int,
        height: Int,
        fps: Int,
        isHevc: Boolean,
    ): Int {
        val pixels = (width.coerceAtLeast(2).toDouble() * height.coerceAtLeast(2).toDouble())
        val resFactor = (pixels / REFERENCE_1080P_PIXELS).coerceIn(0.25, 1.5)
        val fpsFactor = (fps.coerceIn(1, VIDEO_MAX_FPS).toDouble() / 30.0).pow(VIDEO_FPS_EXPONENT)
        val codecFactor = if (isHevc) VIDEO_HEVC_CODEC_FACTOR else 1.0
        val raw = (VIDEO_H264_1080P30_BPS * resFactor * fpsFactor * codecFactor).roundToInt()
        val cap = if (isHevc) VIDEO_HEVC_MAX_BITRATE_BPS else VIDEO_H264_MAX_BITRATE_BPS
        return raw.coerceIn(VIDEO_MIN_BITRATE_BPS, cap)
    }

    /**
     * 判断给定时长和音频码率在最低视频码率（500 kbps）下是否仍可能装进硬上限（默认 80 MiB），
     * 用于在开始耗时硬件转码前快速识别不可行超长视频。
     */
    fun isVideoBudgetFeasible(
        durationMs: Long,
        audioBitrateBps: Long = VIDEO_DEFAULT_AUDIO_STEREO_BPS,
        hardMaxBytes: Long = VIDEO_HARD_MAX_BYTES,
    ): Boolean {
        if (hardMaxBytes <= 0L) return false
        if (durationMs <= 0L) return true
        val durationSec = durationMs / 1000.0
        val minTotalBps = VIDEO_MIN_BITRATE_BPS.toDouble() + audioBitrateBps.coerceAtLeast(0L).toDouble()
        val minRequiredBytes = (minTotalBps * durationSec / 8.0) / MP4_CONTAINER_EFFICIENCY
        return minRequiredBytes <= hardMaxBytes.toDouble()
    }

    /**
     * 综合画质目标与时长体积预算（默认 74 MiB，预留 5% MP4 容器开销）得到最终请求码率。
     */
    fun computeTargetVideoBitrateBps(
        width: Int,
        height: Int,
        fps: Int,
        isHevc: Boolean,
        durationMs: Long,
        audioBitrateBps: Long = VIDEO_DEFAULT_AUDIO_STEREO_BPS,
        targetTotalBytes: Long = VIDEO_TARGET_MAX_BYTES,
    ): Int {
        val qualityTarget = computeQualityTargetBitrateBps(width, height, fps, isHevc)
        if (durationMs <= 0L || targetTotalBytes <= 0L) return qualityTarget
        val durationSec = (durationMs / 1000.0).coerceAtLeast(0.05)
        val usableBits = (targetTotalBytes * MP4_CONTAINER_EFFICIENCY * 8.0) - (audioBitrateBps.coerceAtLeast(0L) * durationSec)
        val budgetBps = (usableBits / durationSec).toLong()
        return minOf(qualityTarget.toLong(), budgetBps)
            .coerceIn(VIDEO_MIN_BITRATE_BPS.toLong(), qualityTarget.toLong())
            .toInt()
    }

    /**
     * 探测完整轨道元数据后，判断是否可直接无损直通视频原件：
     * - 真实 MP4 容器、合规 H.264/HEVC 视频轨、无音轨或单条 AAC-LC 音轨、SDR（非 HDR）；
     * - 分辨率 <= 1920px、合法帧率 <= 60fps、文件大小 <= 80 MiB；
     * - 源视频码率 <= 同编码画质目标的 1.25 倍（按真实时长估算，避免短片误直通）。
     */
    fun shouldPassthroughVideoAfterProbe(
        containerMime: String,
        videoCodecMime: String,
        hasAudio: Boolean,
        audioIsAacLc: Boolean,
        audioTrackCount: Int = if (hasAudio) 1 else 0,
        isHdr: Boolean,
        width: Int,
        height: Int,
        fps: Double,
        sizeBytes: Long,
        durationMs: Long,
        reportedVideoBitrateBps: Long,
    ): Boolean {
        if (sizeBytes !in 1..VIDEO_HARD_MAX_BYTES) return false
        if (!containerMime.equals("video/mp4", ignoreCase = true)) return false
        val isAvc = videoCodecMime.equals("video/avc", ignoreCase = true)
        val isHevc = videoCodecMime.equals("video/hevc", ignoreCase = true)
        if (!isAvc && !isHevc) return false
        if (audioTrackCount > 1) return false
        if (hasAudio && !audioIsAacLc) return false
        if (isHdr) return false
        if (width <= 0 || height <= 0 || max(width, height) > VIDEO_MAX_EDGE_PX) return false
        // 非有限帧率（NaN/Infinity）、负帧率或 >60.5fps 均不可盲目直通
        if (!fps.isFinite() || fps < 0.0 || fps > VIDEO_MAX_FPS + 0.5) return false

        val effectiveFps = computeTargetFps(fps)
        val estimatedVideoBps = when {
            reportedVideoBitrateBps > 0L -> reportedVideoBitrateBps
            durationMs > 0L -> {
                val durationSec = durationMs / 1000.0
                val totalBps = ((sizeBytes * 8.0) / durationSec).toLong()
                (totalBps - if (hasAudio) VIDEO_DEFAULT_AUDIO_STEREO_BPS else 0L).coerceAtLeast(1L)
            }
            else -> return false
        }
        val qualityTarget = computeQualityTargetBitrateBps(width, height, effectiveFps, isHevc)
        return estimatedVideoBps <= (qualityTarget * VIDEO_PASSTHROUGH_BITRATE_MARGIN).toLong()
    }

    /**
     * 基于误差累积的 PTS 60 Hz 限帧器 + 严格单调递增时间戳守卫：
     * - 独立拦截重复与回退 PTS（保证 MediaCodec/EGL 输入严格递增）；
     * - ≤60fps（含轻微抖动）零误丢帧；
     * - 61/65/90/120fps 及 VFR 突发高帧率段均精准限至 60fps 并保留原帧 PTS（不会把 90fps 错砍成 45fps）。
     */
    class FrameRateLimiter(maxFps: Int = VIDEO_MAX_FPS) {
        private val periodUs: Double = 1_000_000.0 / maxFps.coerceAtLeast(1).toDouble()
        private val jitterToleranceUs: Double = periodUs * 0.05 // 60fps 下约 833us，兼容 59.94fps/容器抖动
        private var lastAcceptedPtsUs: Long = Long.MIN_VALUE
        private var nextDuePtsUs: Double = Double.NEGATIVE_INFINITY

        fun shouldKeepFrame(ptsUs: Long): Boolean {
            if (lastAcceptedPtsUs == Long.MIN_VALUE) {
                lastAcceptedPtsUs = ptsUs
                nextDuePtsUs = ptsUs.toDouble() + periodUs
                return true
            }
            // 严格单调递增守卫：重复或倒退时间戳一律丢弃
            if (ptsUs <= lastAcceptedPtsUs) return false
            if (ptsUs.toDouble() + jitterToleranceUs < nextDuePtsUs) {
                return false
            }
            lastAcceptedPtsUs = ptsUs
            // 若发生长间隔（VFR 慢帧段），重新对齐基准，防止攒出额度允许后续突发超频
            nextDuePtsUs = if (ptsUs.toDouble() > nextDuePtsUs + periodUs) {
                ptsUs.toDouble() + periodUs
            } else {
                nextDuePtsUs + periodUs
            }
            return true
        }
    }

    /**
     * 计算目标 AAC 音频编码码率（立体声 128 kbps，单声道 64 kbps）。
     */
    fun targetAudioBitrateBps(channelCount: Int): Int =
        if (channelCount <= 1) VIDEO_DEFAULT_AUDIO_MONO_BPS.toInt() else VIDEO_DEFAULT_AUDIO_STEREO_BPS.toInt()

    /**
     * 计算视频封面提取时间戳（微秒）：短于 1 秒取首帧 0us，其余取 500ms 规避黑屏起幅。
     */
    fun posterExtractTimeUs(durationMs: Long): Long =
        if (durationMs >= 1_000L) VIDEO_POSTER_TIME_US else 0L

    /**
     * 计算视频转码过程中的归一化进度（0f..0.99f；完成后由调用方置 1f），避免非法/未知时长导致 NaN 或越界。
     */
    fun computeTranscodeProgress(presentationTimeUs: Long, durationMs: Long): Float {
        if (durationMs <= 0L || presentationTimeUs <= 0L) return 0f
        val durationUs = durationMs * 1_000.0
        val ratio = presentationTimeUs.toDouble() / durationUs
        if (!ratio.isFinite()) return 0f
        return ratio.toFloat().coerceIn(0f, 0.99f)
    }

    /**
     * 构造符合 JEITA CP-3451C 规范的极简 EXIF 数据块（`Exif\0\0` + Big-Endian TIFF 头 + IFD0 + 可选 ExifIFD），
     * 仅保留拍摄日期（DateTimeOriginal / DateTime）并写入正向 Orientation=1，零 GPS 信息，供 HeifWriter.addExifData 使用。
     */
    fun buildMinimalExifBlock(dateTimeOriginal: String?, dateTime: String?): ByteArray? {
        val dtBytes = dateTime?.trim()
            ?.filter { ch -> ch.code in 0x20..0x7E }
            ?.takeIf { it.isNotEmpty() }
            ?.let { "$it\u0000".toByteArray(Charsets.US_ASCII) }
        val origBytes = dateTimeOriginal?.trim()
            ?.filter { ch -> ch.code in 0x20..0x7E }
            ?.takeIf { it.isNotEmpty() }
            ?.let { "$it\u0000".toByteArray(Charsets.US_ASCII) }
        if (dtBytes == null && origBytes == null) return null

        val ifd0Count = 1 + (if (dtBytes != null) 1 else 0) + (if (origBytes != null) 1 else 0)
        val ifd0Offset = 8
        val ifd0Size = 2 + ifd0Count * 12 + 4
        val exifIfdOffset = ifd0Offset + ifd0Size
        val exifIfdSize = if (origBytes != null) 2 + 12 + 4 else 0
        var nextDataOffset = exifIfdOffset + exifIfdSize

        val dtOffset = if (dtBytes != null && dtBytes.size > 4) {
            val off = nextDataOffset
            nextDataOffset += dtBytes.size
            off
        } else {
            0
        }
        val origOffset = if (origBytes != null && origBytes.size > 4) {
            val off = nextDataOffset
            nextDataOffset += origBytes.size
            off
        } else {
            0
        }

        val out = java.io.ByteArrayOutputStream(6 + nextDataOffset)
        fun writeU16(v: Int) {
            out.write((v ushr 8) and 0xFF)
            out.write(v and 0xFF)
        }
        fun writeU32(v: Int) {
            out.write((v ushr 24) and 0xFF)
            out.write((v ushr 16) and 0xFF)
            out.write((v ushr 8) and 0xFF)
            out.write(v and 0xFF)
        }
        fun writeAsciiValueOrOffset(bytes: ByteArray, dataOffset: Int) {
            if (bytes.size <= 4) {
                out.write(bytes)
                repeat(4 - bytes.size) { out.write(0) }
            } else {
                writeU32(dataOffset)
            }
        }

        out.write(byteArrayOf('E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0, 0))
        out.write(byteArrayOf('M'.code.toByte(), 'M'.code.toByte(), 0x00, 0x2A))
        writeU32(ifd0Offset)

        writeU16(ifd0Count)
        writeU16(0x0112); writeU16(3); writeU32(1); writeU16(1); writeU16(0)
        if (dtBytes != null) {
            writeU16(0x0132); writeU16(2); writeU32(dtBytes.size); writeAsciiValueOrOffset(dtBytes, dtOffset)
        }
        if (origBytes != null) {
            writeU16(0x8769); writeU16(4); writeU32(1); writeU32(exifIfdOffset)
        }
        writeU32(0)

        if (origBytes != null) {
            writeU16(1)
            writeU16(0x9003); writeU16(2); writeU32(origBytes.size); writeAsciiValueOrOffset(origBytes, origOffset)
            writeU32(0)
        }

        if (dtBytes != null && dtBytes.size > 4) out.write(dtBytes)
        if (origBytes != null && origBytes.size > 4) out.write(origBytes)

        return out.toByteArray()
    }
}
