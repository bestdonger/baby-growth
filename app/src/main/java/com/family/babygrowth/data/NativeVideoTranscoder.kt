package com.family.babygrowth.data

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.Build
import android.view.Surface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 兼容旧入口的视频转码策略委托层：全部口径统一收口至 [MediaCompressionPolicy]。
 */
object VideoTranscodePolicy {
    const val MAX_TARGET_EDGE_PX = MediaCompressionPolicy.VIDEO_MAX_EDGE_PX
    const val PASSTHROUGH_MAX_BYTES = 15L * 1024L * 1024L
    const val TARGET_MAX_BYTES = MediaCompressionPolicy.VIDEO_TARGET_MAX_BYTES
    const val HARD_MAX_BYTES = MediaCompressionPolicy.VIDEO_HARD_MAX_BYTES
    const val DEFAULT_MAX_VIDEO_BITRATE = MediaCompressionPolicy.VIDEO_H264_1080P30_BPS.toInt()
    const val MIN_VIDEO_BITRATE = MediaCompressionPolicy.VIDEO_MIN_BITRATE_BPS
    const val DEFAULT_AUDIO_BITRATE = MediaCompressionPolicy.VIDEO_DEFAULT_AUDIO_STEREO_BPS

    fun shouldPassthrough(
        sizeBytes: Long,
        width: Int,
        height: Int,
        mimeType: String,
    ): Boolean {
        if (sizeBytes !in 1..PASSTHROUGH_MAX_BYTES) return false
        if (width <= 0 || height <= 0) return false
        if (max(width, height) > MAX_TARGET_EDGE_PX) return false
        return mimeType.equals("video/mp4", ignoreCase = true)
    }

    fun computeTargetDimensions(
        srcWidth: Int,
        srcHeight: Int,
        rotationDegrees: Int,
        maxEdge: Int = MAX_TARGET_EDGE_PX,
        align: Int = 16,
    ): Pair<Int, Int> = MediaCompressionPolicy.computeVideoTargetDimensions(
        srcWidth = srcWidth,
        srcHeight = srcHeight,
        rotationDegrees = rotationDegrees,
        maxEdge = maxEdge,
        align = align,
    )

    fun computeTargetVideoBitrate(
        durationMs: Long,
        targetTotalBytes: Long = TARGET_MAX_BYTES,
        audioBitrateBps: Long = DEFAULT_AUDIO_BITRATE,
        maxVideoBitrateBps: Int = DEFAULT_MAX_VIDEO_BITRATE,
    ): Int {
        if (durationMs <= 0L) return maxVideoBitrateBps
        val durationSec = (durationMs / 1000.0).coerceAtLeast(1.0)
        val usableBits = (targetTotalBytes * 0.95 * 8.0) - (audioBitrateBps * durationSec)
        val videoBps = (usableBits / durationSec).toLong()
        return videoBps.coerceIn(MIN_VIDEO_BITRATE.toLong(), maxVideoBitrateBps.toLong()).toInt()
    }
}

sealed interface VideoTranscodeOutcome {
    data object Transcoded : VideoTranscodeOutcome
    data object PassthroughRecommended : VideoTranscodeOutcome
    data class Failed(val reason: String) : VideoTranscodeOutcome
}

private class HdrToneMappingUnsupportedException : IllegalStateException("设备解码器不支持硬件 HDR→SDR 色调映射")

private data class SelectedVideoEncoder(
    val codecName: String?,
    val mime: String,
    val isHevc: Boolean,
    val supportsVbr: Boolean,
    val profile: Int,
    val level: Int,
)

private data class TranscodedAudioStaging(
    val file: File,
    val bitrateBps: Long,
    val startPtsUs: Long,
)

/**
 * 零第三方依赖的 Android 原生硬件视频转码器（minSdk 26+）：
 * - 嗅探真实容器（ftyp）并探测完整音视频轨道后再决策直通/转码，避免非 MP4 误直通，也避免紧凑视频二次损画质；
 * - 首选硬件 HEVC Main 8-bit (1080p30 ≈ 3.5 Mbps)，能力校验后回退 H.264 High (5.2 Mbps)；
 * - 采用误差累积 60 Hz 限帧器 + 严格单调 PTS 守卫，保留 ≤60fps VFR 节奏并精准限帧 >60fps；
 * - API 31+ 对 HLG/PQ 10-bit HDR 启用硬件 KEY_COLOR_TRANSFER_REQUEST=SDR，并强校验 inputFormat 与每次 outputFormat 防灰片；
 * - 标准单轨 AAC-LC 原样直通；非 AAC 音轨基于真实解码器输出格式先行流式转为 AAC-LC 临时轨（支持多声道下混立体声与整帧对齐），多音轨绝不静默丢弃。
 */
object NativeVideoTranscoder {
    private val transcodeMutex = Mutex()
    private const val POLL_NON_BLOCKING_US = 0L
    private const val IDLE_WAIT_US = 2_000L
    private const val MAX_INPUT_BATCH_PER_ITER = 4
    private const val PROGRESS_EMIT_MIN_DELTA = 0.01f
    private const val PROGRESS_EMIT_MIN_INTERVAL_MS = 80L

    /** 嗅探文件头是否为真实 ISO-BMFF MP4（排除 QuickTime qt 等非 MP4 容器，避免 provider 空 MIME 误判） */
    private fun sniffIsMp4Container(context: Context, uri: Uri): Boolean {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val header = ByteArray(12)
                var read = 0
                while (read < header.size) {
                    val n = input.read(header, read, header.size - read)
                    if (n <= 0) break
                    read += n
                }
                if (read < 12) return@use false
                val isFtyp = header[4] == 'f'.code.toByte() &&
                    header[5] == 't'.code.toByte() &&
                    header[6] == 'y'.code.toByte() &&
                    header[7] == 'p'.code.toByte()
                if (!isFtyp) return@use false
                val brand = String(header, 8, 4, Charsets.US_ASCII)
                // QuickTime (.mov) 使用 "qt  "，其余主流 MP4/M4V/3GP 品牌兼容标准 MP4 直通
                brand != "qt  "
            } ?: false
        }.getOrDefault(false)
    }

    /** 校验音轨是否为标准 AAC-LC（audioObjectType == 2），避免把 HE-AAC/xHE-AAC 误当 AAC-LC 直通 */
    private fun isAacLcFormat(fmt: MediaFormat): Boolean {
        val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
        if (!mime.equals(MediaFormat.MIMETYPE_AUDIO_AAC, ignoreCase = true)) return false
        if (fmt.containsKey(MediaFormat.KEY_AAC_PROFILE)) {
            return fmt.getInteger(MediaFormat.KEY_AAC_PROFILE) == MediaCodecInfo.CodecProfileLevel.AACObjectLC
        }
        val csd0 = fmt.getByteBuffer("csd-0") ?: return false
        if (csd0.remaining() < 2) return false
        val firstByte = csd0.get(csd0.position()).toInt() and 0xFF
        val audioObjectType = firstByte ushr 3
        return audioObjectType == MediaCodecInfo.CodecProfileLevel.AACObjectLC
    }

    private fun selectVideoEncoderForMime(
        codecList: Array<out MediaCodecInfo>,
        mime: String,
        isHevc: Boolean,
        targetW: Int,
        targetH: Int,
        targetFps: Int,
        targetBitrateBps: Int,
    ): SelectedVideoEncoder? {
        var best: SelectedVideoEncoder? = null
        var bestScore = -1
        for (info in codecList) {
            if (!info.isEncoder) continue
            if (!info.supportedTypes.any { it.equals(mime, ignoreCase = true) }) continue
            val isHardware = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                info.isHardwareAccelerated
            } else {
                !info.name.startsWith("OMX.google.", ignoreCase = true) &&
                    !info.name.startsWith("c2.android.", ignoreCase = true)
            }
            // HEVC 仅允许硬件编码器，杜绝软件 HEVC 卡死手机
            if (isHevc && !isHardware) continue

            val caps = runCatching { info.getCapabilitiesForType(mime) }.getOrNull() ?: continue
            if (!caps.colorFormats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)) continue
            val vCaps = caps.videoCapabilities ?: continue
            if (!vCaps.isSizeSupported(targetW, targetH)) continue
            val rateSupported = vCaps.areSizeAndRateSupported(targetW, targetH, targetFps.toDouble())
            if (isHevc && !rateSupported) continue
            val bitrateSupported = vCaps.bitrateRange.contains(targetBitrateBps)
            if (isHevc && !bitrateSupported) continue

            val (chosenProfile, chosenLevel) = selectProfileAndLevel(caps.profileLevels, isHevc)
            // HEVC 严格要求支持 8-bit Main Profile
            if (isHevc && chosenProfile != MediaCodecInfo.CodecProfileLevel.HEVCProfileMain) continue

            val supportsVbr = caps.encoderCapabilities?.isBitrateModeSupported(
                MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR,
            ) == true
            var score = 0
            if (isHardware) score += 100
            if (rateSupported) score += 40
            if (bitrateSupported) score += 20
            if (supportsVbr) score += 10
            if (!isHevc && chosenProfile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh) score += 15
            else if (!isHevc && chosenProfile == MediaCodecInfo.CodecProfileLevel.AVCProfileMain) score += 8

            if (score > bestScore) {
                bestScore = score
                best = SelectedVideoEncoder(
                    codecName = info.name,
                    mime = mime,
                    isHevc = isHevc,
                    supportsVbr = supportsVbr,
                    profile = chosenProfile,
                    level = chosenLevel,
                )
            }
        }
        return best
    }

    private fun selectProfileAndLevel(
        profileLevels: Array<MediaCodecInfo.CodecProfileLevel>?,
        isHevc: Boolean,
    ): Pair<Int, Int> {
        if (profileLevels.isNullOrEmpty()) return 0 to 0
        val preferredProfiles = if (isHevc) {
            intArrayOf(MediaCodecInfo.CodecProfileLevel.HEVCProfileMain)
        } else {
            intArrayOf(
                MediaCodecInfo.CodecProfileLevel.AVCProfileHigh,
                MediaCodecInfo.CodecProfileLevel.AVCProfileMain,
                MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline,
            )
        }
        for (wanted in preferredProfiles) {
            var maxLevel = 0
            var found = false
            for (pl in profileLevels) {
                if (pl.profile == wanted) {
                    found = true
                    if (pl.level > maxLevel) maxLevel = pl.level
                }
            }
            if (found) return wanted to maxLevel
        }
        return 0 to 0
    }

    suspend fun transcodeTo1080pMp4(
        context: Context,
        sourceUri: Uri,
        sourceMime: String,
        sourceSizeBytes: Long,
        outputMp4: File,
        onProgress: ((Float) -> Unit)? = null,
    ): VideoTranscodeOutcome = withContext(Dispatchers.Default) {
        transcodeMutex.withLock {
            currentCoroutineContext().ensureActive()
            val isRealMp4Container = sniffIsMp4Container(context, sourceUri)
            val effectiveContainerMime = when {
                isRealMp4Container -> "video/mp4"
                sourceMime.equals("video/mp4", ignoreCase = true) -> "application/octet-stream"
                else -> sourceMime
            }

            val pfd = runCatching { context.contentResolver.openFileDescriptor(sourceUri, "r") }.getOrNull()
                ?: return@withLock VideoTranscodeOutcome.Failed("无法打开视频文件描述符")

            var tempAudioStaging: TranscodedAudioStaging? = null
            try {
                pfd.use { fdHolder ->
                    val fd = fdHolder.fileDescriptor
                    var srcWidth = 0
                    var srcHeight = 0
                    var rotation = 0
                    var durationMs = 0L
                    var metaBitrate = 0L
                    var metaFps = 0.0
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(fd)
                        srcWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                        srcHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                        rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                        durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                        metaBitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
                        metaFps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toDoubleOrNull() ?: 0.0
                        if (metaFps <= 0.0 && durationMs > 0L) {
                            val frameCount = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull() ?: 0L
                            if (frameCount > 0L) {
                                metaFps = frameCount.toDouble() / (durationMs / 1000.0)
                            }
                        }
                    } catch (t: Throwable) {
                        if (t is CancellationException) throw t
                        return@withLock VideoTranscodeOutcome.Failed("读取视频元信息失败：${t.message}")
                    } finally {
                        runCatching { retriever.release() }
                    }

                    // 探测完整轨道后再做直通/转码决策
                    val probeExtractor = MediaExtractor()
                    var videoTrackIndex = -1
                    var audioTrackIndex = -1
                    var audioTrackCount = 0
                    var probedVideoFormat: MediaFormat? = null
                    var probedAudioFormat: MediaFormat? = null
                    try {
                        probeExtractor.setDataSource(fd)
                        for (i in 0 until probeExtractor.trackCount) {
                            val fmt = probeExtractor.getTrackFormat(i)
                            val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                            if (videoTrackIndex < 0 && mime.startsWith("video/")) {
                                videoTrackIndex = i
                                probedVideoFormat = fmt
                            } else if (mime.startsWith("audio/")) {
                                audioTrackCount++
                                if (audioTrackIndex < 0) {
                                    audioTrackIndex = i
                                    probedAudioFormat = fmt
                                }
                            }
                        }
                    } catch (t: Throwable) {
                        if (t is CancellationException) throw t
                        return@withLock VideoTranscodeOutcome.Failed("解析视频轨道失败：${t.message}")
                    } finally {
                        runCatching { probeExtractor.release() }
                    }

                    val vFmtProbe = probedVideoFormat ?: return@withLock VideoTranscodeOutcome.Failed("未找到视频轨")
                    val vMime = vFmtProbe.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (srcWidth <= 0 && vFmtProbe.containsKey(MediaFormat.KEY_WIDTH)) {
                        srcWidth = vFmtProbe.getInteger(MediaFormat.KEY_WIDTH)
                    }
                    if (srcHeight <= 0 && vFmtProbe.containsKey(MediaFormat.KEY_HEIGHT)) {
                        srcHeight = vFmtProbe.getInteger(MediaFormat.KEY_HEIGHT)
                    }
                    if (durationMs <= 0L && vFmtProbe.containsKey(MediaFormat.KEY_DURATION)) {
                        durationMs = vFmtProbe.getLong(MediaFormat.KEY_DURATION) / 1000L
                    }
                    val trackFps = if (vFmtProbe.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        runCatching { vFmtProbe.getInteger(MediaFormat.KEY_FRAME_RATE).toDouble() }
                            .recoverCatching { vFmtProbe.getFloat(MediaFormat.KEY_FRAME_RATE).toDouble() }
                            .getOrDefault(0.0)
                    } else {
                        0.0
                    }
                    val sourceFps = if (trackFps.isFinite() && trackFps > 0.0) trackFps else metaFps
                    val targetFps = MediaCompressionPolicy.computeTargetFps(sourceFps)
                    val reportedVideoBitrate = if (vFmtProbe.containsKey(MediaFormat.KEY_BIT_RATE)) {
                        vFmtProbe.getInteger(MediaFormat.KEY_BIT_RATE).toLong()
                    } else {
                        metaBitrate
                    }

                    val colorTransfer = if (vFmtProbe.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
                        vFmtProbe.getInteger(MediaFormat.KEY_COLOR_TRANSFER)
                    } else {
                        0
                    }
                    val isHdr = colorTransfer == MediaFormat.COLOR_TRANSFER_HLG ||
                        colorTransfer == MediaFormat.COLOR_TRANSFER_ST2084

                    // 多音轨视频绝不静默丢弃第 2..N 轨：在上限内保留原件，超限显式报错
                    if (audioTrackCount > 1) {
                        return@withLock if (sourceSizeBytes in 1..MediaCompressionPolicy.VIDEO_HARD_MAX_BYTES) {
                            VideoTranscodeOutcome.PassthroughRecommended
                        } else {
                            VideoTranscodeOutcome.Failed("该视频包含多条音轨且超过 80 MB，为防止丢失音轨暂不支持压缩导入")
                        }
                    }

                    val passthroughAudioFormat = probedAudioFormat?.takeIf { isAacLcFormat(it) }
                    val needsAudioTranscode = audioTrackIndex >= 0 && passthroughAudioFormat == null
                    val estimatedAudioChannels = probedAudioFormat?.takeIf { it.containsKey(MediaFormat.KEY_CHANNEL_COUNT) }
                        ?.getInteger(MediaFormat.KEY_CHANNEL_COUNT)?.coerceIn(1, 2) ?: 2
                    var audioBitrate = when {
                        passthroughAudioFormat != null -> {
                            if (passthroughAudioFormat.containsKey(MediaFormat.KEY_BIT_RATE)) {
                                passthroughAudioFormat.getInteger(MediaFormat.KEY_BIT_RATE).toLong().coerceIn(32_000L, 320_000L)
                            } else {
                                MediaCompressionPolicy.VIDEO_DEFAULT_AUDIO_STEREO_BPS
                            }
                        }
                        needsAudioTranscode -> MediaCompressionPolicy.targetAudioBitrateBps(estimatedAudioChannels).toLong()
                        else -> 0L
                    }

                    // 1. 探测后智能直通：已是真实合规紧凑 SDR MP4 时零二次编码
                    if (MediaCompressionPolicy.shouldPassthroughVideoAfterProbe(
                            containerMime = effectiveContainerMime,
                            videoCodecMime = vMime,
                            hasAudio = audioTrackIndex >= 0,
                            audioIsAacLc = passthroughAudioFormat != null,
                            audioTrackCount = audioTrackCount,
                            isHdr = isHdr,
                            width = srcWidth,
                            height = srcHeight,
                            fps = sourceFps,
                            sizeBytes = sourceSizeBytes,
                            durationMs = durationMs,
                            reportedVideoBitrateBps = reportedVideoBitrate,
                        )
                    ) {
                        return@withLock VideoTranscodeOutcome.PassthroughRecommended
                    }

                    // 2. API < 31 不支持解码器硬件 HDR->SDR 映射：原件在上限内则保留，超限显式报错防灰片
                    if (isHdr && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                        return@withLock if (sourceSizeBytes in 1..MediaCompressionPolicy.VIDEO_HARD_MAX_BYTES) {
                            VideoTranscodeOutcome.PassthroughRecommended
                        } else {
                            VideoTranscodeOutcome.Failed("当前系统版本不支持超过 80 MB 的 HDR 视频硬件转换，请先裁剪或转为 SDR 后再导入")
                        }
                    }

                    // 3. 目标分辨率合法性校验与时长硬上限可行性预检（在耗时的编解码前快速止损）
                    val (targetW, targetH) = MediaCompressionPolicy.computeVideoTargetDimensions(srcWidth, srcHeight, rotation)
                    if (targetW <= 0 || targetH <= 0) {
                        return@withLock VideoTranscodeOutcome.Failed("视频分辨率异常（${srcWidth}x${srcHeight}），无法转码")
                    }
                    if (!MediaCompressionPolicy.isVideoBudgetFeasible(durationMs, audioBitrate)) {
                        return@withLock if (sourceSizeBytes in 1..MediaCompressionPolicy.VIDEO_HARD_MAX_BYTES) {
                            VideoTranscodeOutcome.PassthroughRecommended
                        } else {
                            VideoTranscodeOutcome.Failed("视频时长过长，最低码率下仍超过 80 MB 上限，请分段裁剪后再导入")
                        }
                    }

                    // 4. 非 AAC 音轨先行流式转为独立 AAC-LC 临时轨：读取真实解码器输出采样率/声道/PCM 位深，
                    //    由 AAC 编码器产出真实 outputFormat(csd-0) 封装，杜绝静默声道错位或无声
                    if (needsAudioTranscode) {
                        onProgress?.invoke(0.02f)
                        val stagingAudioFile = File(outputMp4.parentFile, "${outputMp4.name}.audio.m4a")
                        val staged = transcodeAudioTrackToTempM4a(
                            fd = fd,
                            audioTrackIndex = audioTrackIndex,
                            outputM4a = stagingAudioFile,
                        )
                        if (staged == null) {
                            stagingAudioFile.delete()
                            return@withLock if (sourceSizeBytes in 1..MediaCompressionPolicy.VIDEO_HARD_MAX_BYTES) {
                                VideoTranscodeOutcome.PassthroughRecommended
                            } else {
                                VideoTranscodeOutcome.Failed("非 AAC 音轨转码失败，为避免无声或音质损坏已中止导入")
                            }
                        }
                        tempAudioStaging = staged
                        audioBitrate = staged.bitrateBps
                        onProgress?.invoke(0.12f)
                        if (!MediaCompressionPolicy.isVideoBudgetFeasible(durationMs, audioBitrate)) {
                            return@withLock if (sourceSizeBytes in 1..MediaCompressionPolicy.VIDEO_HARD_MAX_BYTES) {
                                VideoTranscodeOutcome.PassthroughRecommended
                            } else {
                                VideoTranscodeOutcome.Failed("视频时长过长，无法压缩至 80 MB 以内")
                            }
                        }
                    }

                    val codecList = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos }.getOrNull().orEmpty()
                    val hevcBitrate = MediaCompressionPolicy.computeTargetVideoBitrateBps(
                        width = targetW,
                        height = targetH,
                        fps = targetFps,
                        isHevc = true,
                        durationMs = durationMs,
                        audioBitrateBps = audioBitrate,
                    )
                    val avcBitrate = MediaCompressionPolicy.computeTargetVideoBitrateBps(
                        width = targetW,
                        height = targetH,
                        fps = targetFps,
                        isHevc = false,
                        durationMs = durationMs,
                        audioBitrateBps = audioBitrate,
                    )
                    val hevcCandidate = selectVideoEncoderForMime(
                        codecList = codecList,
                        mime = MediaFormat.MIMETYPE_VIDEO_HEVC,
                        isHevc = true,
                        targetW = targetW,
                        targetH = targetH,
                        targetFps = targetFps,
                        targetBitrateBps = hevcBitrate,
                    )
                    val avcCandidate = selectVideoEncoderForMime(
                        codecList = codecList,
                        mime = MediaFormat.MIMETYPE_VIDEO_AVC,
                        isHevc = false,
                        targetW = targetW,
                        targetH = targetH,
                        targetFps = targetFps,
                        targetBitrateBps = avcBitrate,
                    ) ?: SelectedVideoEncoder(
                        codecName = null,
                        mime = MediaFormat.MIMETYPE_VIDEO_AVC,
                        isHevc = false,
                        supportsVbr = false,
                        profile = 0,
                        level = 0,
                    )

                    // 执行转码（先首选 HEVC Main 8-bit，异常时按能力校验回退 H.264 High；每遍独立 staging 文件）
                    val encodersToTry = buildList {
                        if (hevcCandidate != null) add(hevcCandidate to hevcBitrate)
                        add(avcCandidate to avcBitrate)
                    }

                    var lastFailureReason = "硬件转码失败"
                    for ((encIdx, pair) in encodersToTry.withIndex()) {
                        val (encChoice, initialReqBitrate) = pair
                        var reqBitrate = initialReqBitrate

                        for (pass in 0..1) {
                            val passStaging = File(outputMp4.parentFile, "${outputMp4.name}.p${encIdx}_${pass}.tmp")
                            val progressBase = if (needsAudioTranscode) 0.12f else 0f
                            val progressSpan = 0.99f - progressBase
                            if (encIdx > 0 || pass > 0) {
                                onProgress?.invoke(progressBase)
                            }
                            val passResult = runSingleTranscodePass(
                                fd = fd,
                                videoTrackIndex = videoTrackIndex,
                                audioTrackIndex = audioTrackIndex,
                                vMime = vMime,
                                isHdr = isHdr,
                                durationMs = durationMs,
                                targetW = targetW,
                                targetH = targetH,
                                targetFps = targetFps,
                                encoderChoice = encChoice,
                                requestedBitrate = reqBitrate,
                                passthroughAudioFormat = passthroughAudioFormat,
                                stagedAudioFile = tempAudioStaging?.file,
                                stagedAudioStartPtsUs = tempAudioStaging?.startPtsUs ?: 0L,
                                outputStagingMp4 = passStaging,
                                onProgress = onProgress?.let { cb ->
                                    { raw ->
                                        cb((progressBase + raw * progressSpan).coerceIn(0f, 0.99f))
                                    }
                                },
                            )
                            when (passResult) {
                                is PassResult.Success -> {
                                    outputMp4.delete()
                                    if (!passStaging.renameTo(outputMp4)) {
                                        passStaging.copyTo(outputMp4, overwrite = true)
                                        passStaging.delete()
                                    }
                                    return@withLock VideoTranscodeOutcome.Transcoded
                                }
                                is PassResult.Oversized -> {
                                    passStaging.delete()
                                    if (pass == 0 && passResult.actualBytes > 0L) {
                                        val ratio = (MediaCompressionPolicy.VIDEO_TARGET_MAX_BYTES.toDouble() / passResult.actualBytes.toDouble()) * 0.92
                                        val nextBitrate = (reqBitrate * ratio).roundToInt()
                                            .coerceAtLeast(MediaCompressionPolicy.VIDEO_MIN_BITRATE_BPS)
                                        if (nextBitrate < reqBitrate) {
                                            reqBitrate = nextBitrate
                                            continue
                                        }
                                    }
                                    lastFailureReason = "转码后视频体积仍超过 80 MB 上限"
                                    break
                                }
                                is PassResult.HdrUnsupported -> {
                                    passStaging.delete()
                                    return@withLock if (sourceSizeBytes in 1..MediaCompressionPolicy.VIDEO_HARD_MAX_BYTES) {
                                        VideoTranscodeOutcome.PassthroughRecommended
                                    } else {
                                        VideoTranscodeOutcome.Failed("当前设备解码器不支持 HDR→SDR 硬件色调映射，请先在相册转换或裁剪后再导入")
                                    }
                                }
                                is PassResult.Failed -> {
                                    passStaging.delete()
                                    lastFailureReason = passResult.reason
                                    break // 换下一个回退编码器（如 HEVC -> H.264）
                                }
                            }
                        }
                    }
                    VideoTranscodeOutcome.Failed(lastFailureReason)
                }
            } finally {
                tempAudioStaging?.file?.delete()
            }
        }
    }

    private sealed interface PassResult {
        data object Success : PassResult
        data class Oversized(val actualBytes: Long) : PassResult
        data object HdrUnsupported : PassResult
        data class Failed(val reason: String) : PassResult
    }

    private fun configureVideoEncoder(
        encoderChoice: SelectedVideoEncoder,
        targetW: Int,
        targetH: Int,
        targetFps: Int,
        requestedBitrate: Int,
    ): MediaCodec {
        fun buildFormat(includeProfile: Boolean, includeLevel: Boolean, fastOfflineMode: Boolean): MediaFormat =
            MediaFormat.createVideoFormat(encoderChoice.mime, targetW, targetH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, requestedBitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, targetFps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
                setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
                setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
                setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                if (encoderChoice.supportsVbr) {
                    setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
                }
                if (fastOfflineMode) {
                    setInteger(MediaFormat.KEY_OPERATING_RATE, Short.MAX_VALUE.toInt())
                    setInteger(MediaFormat.KEY_PRIORITY, 1)
                }
                if (includeProfile && encoderChoice.profile > 0) {
                    setInteger(MediaFormat.KEY_PROFILE, encoderChoice.profile)
                    if (includeLevel && encoderChoice.level > 0) {
                        setInteger(MediaFormat.KEY_LEVEL, encoderChoice.level)
                    }
                }
            }

        val profileAttempts = buildList {
            if (encoderChoice.profile > 0 && encoderChoice.level > 0) {
                add(true to true)
                add(true to false)
            } else if (encoderChoice.profile > 0) {
                add(true to false)
            }
            // AVC 兜底可省略 profile；HEVC 必须保留 Main 8-bit profile 以免误落 Main10
            if (!encoderChoice.isHevc) {
                add(false to false)
            }
        }
        // 优先启用离线高速模式（KEY_OPERATING_RATE=Short.MAX_VALUE），部分 OEM 拒绝时自动剥离重配
        val attempts = buildList {
            for ((p, l) in profileAttempts) add(Triple(p, l, true))
            for ((p, l) in profileAttempts) add(Triple(p, l, false))
        }
        var lastError: Throwable? = null
        for ((useProfile, useLevel, fastOfflineMode) in attempts) {
            val codec = if (encoderChoice.codecName != null) {
                MediaCodec.createByCodecName(encoderChoice.codecName)
            } else {
                MediaCodec.createEncoderByType(encoderChoice.mime)
            }
            try {
                codec.configure(buildFormat(useProfile, useLevel, fastOfflineMode), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                return codec
            } catch (t: Throwable) {
                lastError = t
                runCatching { codec.release() }
            }
        }
        throw lastError ?: IllegalStateException("无法配置视频编码器 ${encoderChoice.mime}")
    }

    private fun configureVideoDecoder(
        vMime: String,
        formatProvider: () -> MediaFormat,
        decoderSurface: Surface,
        isHdr: Boolean,
    ): MediaCodec {
        val fastModes = booleanArrayOf(true, false)
        var lastError: Throwable? = null
        for (fastOfflineMode in fastModes) {
            val fmt = formatProvider()
            if (isHdr && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                fmt.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            }
            if (fastOfflineMode) {
                fmt.setInteger(MediaFormat.KEY_OPERATING_RATE, Short.MAX_VALUE.toInt())
                fmt.setInteger(MediaFormat.KEY_PRIORITY, 1)
            }
            val codec = MediaCodec.createDecoderByType(vMime)
            try {
                codec.configure(fmt, decoderSurface, null, 0)
                return codec
            } catch (t: Throwable) {
                lastError = t
                runCatching { codec.release() }
            }
        }
        throw lastError ?: IllegalStateException("无法配置视频解码器 $vMime")
    }

    private suspend fun runSingleTranscodePass(
        fd: java.io.FileDescriptor,
        videoTrackIndex: Int,
        audioTrackIndex: Int,
        vMime: String,
        isHdr: Boolean,
        durationMs: Long,
        targetW: Int,
        targetH: Int,
        targetFps: Int,
        encoderChoice: SelectedVideoEncoder,
        requestedBitrate: Int,
        passthroughAudioFormat: MediaFormat?,
        stagedAudioFile: File?,
        stagedAudioStartPtsUs: Long,
        outputStagingMp4: File,
        onProgress: ((Float) -> Unit)? = null,
    ): PassResult {
        val extractor = MediaExtractor()
        var stagedAudioExtractor: MediaExtractor? = null
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var encInputSurface: Surface? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var eglState: EglSurfaceContext? = null
        var decoderSurface: Surface? = null
        var surfaceTexture: SurfaceTexture? = null
        var textureRenderer: OesTextureRenderer? = null
        var result: PassResult = PassResult.Failed("硬件转码失败")
        var passSucceeded = false

        try {
            extractor.setDataSource(fd)

            // 若有先行转码好的 AAC-LC 音频 staging 文件，提前打开并读取其真实封装格式
            var stagedAudioTrackIdx = -1
            var stagedAudioFormat: MediaFormat? = null
            if (stagedAudioFile != null && stagedAudioFile.exists()) {
                val sae = MediaExtractor()
                stagedAudioExtractor = sae
                sae.setDataSource(stagedAudioFile.absolutePath)
                for (i in 0 until sae.trackCount) {
                    val f = sae.getTrackFormat(i)
                    if (f.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                        stagedAudioTrackIdx = i
                        stagedAudioFormat = f
                        break
                    }
                }
                if (stagedAudioFormat == null) {
                    return PassResult.Failed("暂存 AAC 音轨无效")
                }
            }

            encoder = configureVideoEncoder(
                encoderChoice = encoderChoice,
                targetW = targetW,
                targetH = targetH,
                targetFps = targetFps,
                requestedBitrate = requestedBitrate,
            )
            encInputSurface = encoder.createInputSurface()
            encoder.start()

            eglState = EglSurfaceContext(encInputSurface)
            eglState.makeCurrent()
            textureRenderer = OesTextureRenderer().apply { init() }
            surfaceTexture = SurfaceTexture(textureRenderer.textureId)
            val frameWaiter = SurfaceTextureFrameWaiter(surfaceTexture)
            decoderSurface = Surface(surfaceTexture)

            decoder = configureVideoDecoder(
                vMime = vMime,
                formatProvider = { extractor.getTrackFormat(videoTrackIndex) },
                decoderSurface = decoderSurface,
                isHdr = isHdr,
            )
            // API 31+ 按 Android 官方契约在 configure 后立即检查 inputFormat 是否接受了 HDR->SDR 请求
            if (isHdr) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                    throw HdrToneMappingUnsupportedException()
                }
                val acceptedReq = runCatching {
                    val inFmt = decoder.inputFormat
                    if (inFmt.containsKey(MediaFormat.KEY_COLOR_TRANSFER_REQUEST)) {
                        inFmt.getInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST)
                    } else {
                        0
                    }
                }.getOrDefault(0)
                if (acceptedReq != MediaFormat.COLOR_TRANSFER_SDR_VIDEO) {
                    throw HdrToneMappingUnsupportedException()
                }
            }
            decoder.start()

            outputStagingMp4.delete()
            val activeMuxer = MediaMuxer(outputStagingMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = activeMuxer
            // 旋转已通过 SurfaceTexture OES 矩阵烘焙进正向像素，muxer 恒写 0 杜绝二次旋转
            activeMuxer.setOrientationHint(0)

            extractor.selectTrack(videoTrackIndex)
            val decBufInfo = MediaCodec.BufferInfo()
            val encBufInfo = MediaCodec.BufferInfo()
            var muxerVideoTrack = -1
            var muxerAudioTrack = -1
            var inputDone = false
            var decoderDone = false
            var encoderDone = false
            var videoSamplesWritten = 0
            var lastProgressMs = android.os.SystemClock.elapsedRealtime()
            var lastReportedProgress = -1f
            var lastReportedTimeMs = 0L
            val frameLimiter = MediaCompressionPolicy.FrameRateLimiter(MediaCompressionPolicy.VIDEO_MAX_FPS)
            var sdrOutputConfirmed = !isHdr

            fun maybeEmitProgress(ptsUs: Long) {
                val cb = onProgress ?: return
                val raw = MediaCompressionPolicy.computeTranscodeProgress(ptsUs, durationMs)
                // 预留尾部 3% 给音轨封装与落盘收尾
                val scaled = (raw * 0.96f).coerceIn(0f, 0.96f)
                val now = android.os.SystemClock.elapsedRealtime()
                if (scaled > lastReportedProgress &&
                    (scaled - lastReportedProgress >= PROGRESS_EMIT_MIN_DELTA || now - lastReportedTimeMs >= PROGRESS_EMIT_MIN_INTERVAL_MS)
                ) {
                    lastReportedProgress = scaled
                    lastReportedTimeMs = now
                    cb(scaled)
                }
            }

            fun verifyDecoderOutputColor(outFmt: MediaFormat) {
                val outTransfer = if (outFmt.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
                    outFmt.getInteger(MediaFormat.KEY_COLOR_TRANSFER)
                } else {
                    0
                }
                // 无论 extractor 是否提前标出 HDR，只要解码器输出 HLG/PQ 一律中止防止产出灰片
                if (outTransfer == MediaFormat.COLOR_TRANSFER_HLG ||
                    outTransfer == MediaFormat.COLOR_TRANSFER_ST2084
                ) {
                    throw HdrToneMappingUnsupportedException()
                }
                // 已知 HDR 视频必须获得解码器明确的 SDR 色彩传输确认（不能把缺失字段 0 当成 SDR）
                if (isHdr && outTransfer != MediaFormat.COLOR_TRANSFER_SDR_VIDEO) {
                    throw HdrToneMappingUnsupportedException()
                }
                sdrOutputConfirmed = true
            }

            suspend fun drainEncoderOutput(initialWaitUs: Long = POLL_NON_BLOCKING_US): Boolean {
                var progressed = false
                var waitUs = initialWaitUs
                var draining = true
                while (draining) {
                    currentCoroutineContext().ensureActive()
                    val encStatus = encoder.dequeueOutputBuffer(encBufInfo, waitUs)
                    waitUs = POLL_NON_BLOCKING_US
                    when {
                        encStatus == MediaCodec.INFO_TRY_AGAIN_LATER -> draining = false
                        encStatus == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            progressed = true
                            val outFmt = encoder.outputFormat
                            val emittedMime = outFmt.getString(MediaFormat.KEY_MIME).orEmpty()
                            if (emittedMime.isNotBlank() && !emittedMime.equals(encoderChoice.mime, ignoreCase = true)) {
                                throw IllegalStateException("编码器输出格式不符：期望 ${encoderChoice.mime}，实际 $emittedMime")
                            }
                            if (encoderChoice.isHevc && outFmt.containsKey(MediaFormat.KEY_PROFILE)) {
                                val emittedProfile = outFmt.getInteger(MediaFormat.KEY_PROFILE)
                                if (emittedProfile != MediaCodecInfo.CodecProfileLevel.HEVCProfileMain) {
                                    throw IllegalStateException("HEVC 编码器未输出 8-bit Main Profile（profile=$emittedProfile）")
                                }
                            }
                            if (muxerVideoTrack < 0) {
                                muxerVideoTrack = activeMuxer.addTrack(outFmt)
                                val audioMuxFmt = passthroughAudioFormat ?: stagedAudioFormat
                                if (audioMuxFmt != null) {
                                    muxerAudioTrack = activeMuxer.addTrack(audioMuxFmt)
                                }
                                activeMuxer.start()
                                muxerStarted = true
                            }
                        }
                        encStatus >= 0 -> {
                            progressed = true
                            val encodedBuf = encoder.getOutputBuffer(encStatus)
                            if (encodedBuf != null && (encBufInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && encBufInfo.size > 0 && muxerStarted) {
                                encodedBuf.position(encBufInfo.offset)
                                encodedBuf.limit(encBufInfo.offset + encBufInfo.size)
                                activeMuxer.writeSampleData(muxerVideoTrack, encodedBuf, encBufInfo)
                                videoSamplesWritten++
                                maybeEmitProgress(encBufInfo.presentationTimeUs)
                            }
                            val isEos = (encBufInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            encoder.releaseOutputBuffer(encStatus, false)
                            if (isEos) {
                                encoderDone = true
                                draining = false
                            }
                        }
                    }
                }
                return progressed
            }

            while (!encoderDone) {
                currentCoroutineContext().ensureActive()
                var madeProgress = false

                // 1. 先非阻塞排空编码器输出，杜绝表面背压
                if (drainEncoderOutput(POLL_NON_BLOCKING_US)) madeProgress = true
                if (encoderDone) break

                // 2. 批量喂满解码器输入队列（非阻塞），保持硬件解码满载
                if (!inputDone) {
                    var fed = 0
                    while (!inputDone && fed < MAX_INPUT_BATCH_PER_ITER) {
                        val inIdx = decoder.dequeueInputBuffer(POLL_NON_BLOCKING_US)
                        if (inIdx < 0) break
                        madeProgress = true
                        fed++
                        val buf = decoder.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(buf, 0)
                        if (sampleSize < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                // 3. 取出已解码帧渲染到编码器 Surface（优先非阻塞；整轮无进展时再短等 2ms 避免空转或 20ms 睡眠）
                if (!decoderDone) {
                    val decWaitUs = if (madeProgress) POLL_NON_BLOCKING_US else IDLE_WAIT_US
                    val decStatus = decoder.dequeueOutputBuffer(decBufInfo, decWaitUs)
                    when {
                        decStatus == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            madeProgress = true
                            verifyDecoderOutputColor(decoder.outputFormat)
                        }
                        decStatus >= 0 -> {
                            madeProgress = true
                            val isEos = (decBufInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            if (decBufInfo.size > 0 && !sdrOutputConfirmed) {
                                verifyDecoderOutputColor(decoder.outputFormat)
                            }
                            val doRender = decBufInfo.size > 0 && frameLimiter.shouldKeepFrame(decBufInfo.presentationTimeUs)
                            decoder.releaseOutputBuffer(decStatus, doRender)
                            if (doRender) {
                                if (!frameWaiter.awaitNewFrame(2_500L)) {
                                    throw IllegalStateException("视频解码帧等待超时")
                                }
                                surfaceTexture.updateTexImage()
                                textureRenderer.drawFrame(surfaceTexture, targetW, targetH)
                                eglState.setPresentationTime(decBufInfo.presentationTimeUs * 1_000L)
                                eglState.swapBuffers()
                            }
                            if (isEos) {
                                encoder.signalEndOfInputStream()
                                decoderDone = true
                            }
                        }
                    }
                }

                // 4. 仅在编码器收尾或本轮双端均无进展时短等 2ms，彻底消除每帧 20ms 固定超时空等
                val postDrainWaitUs = if (decoderDone || !madeProgress) IDLE_WAIT_US else POLL_NON_BLOCKING_US
                if (drainEncoderOutput(postDrainWaitUs)) madeProgress = true

                val nowMs = android.os.SystemClock.elapsedRealtime()
                if (madeProgress) {
                    lastProgressMs = nowMs
                } else if (nowMs - lastProgressMs > 15_000L) {
                    throw IllegalStateException("视频转码长时间无进展，已中止")
                }
            }

            onProgress?.invoke(0.97f)

            // 音轨封装：标准 AAC-LC 直接拷贝原轨；非 AAC 音轨从已验证的 staging AAC-LC 文件拷贝并还原原始起始时间戳偏移
            if (muxerStarted && muxerAudioTrack >= 0) {
                val audioBuf = ByteBuffer.allocateDirect(256 * 1024)
                val audioInfo = MediaCodec.BufferInfo()
                val isFromStagedAudio: Boolean
                val activeAudioExtractor = if (passthroughAudioFormat != null && audioTrackIndex >= 0) {
                    isFromStagedAudio = false
                    extractor.unselectTrack(videoTrackIndex)
                    extractor.selectTrack(audioTrackIndex)
                    extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    extractor
                } else if (stagedAudioExtractor != null && stagedAudioTrackIdx >= 0) {
                    isFromStagedAudio = true
                    stagedAudioExtractor.selectTrack(stagedAudioTrackIdx)
                    stagedAudioExtractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    stagedAudioExtractor
                } else {
                    isFromStagedAudio = false
                    null
                }
                if (activeAudioExtractor != null) {
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val sz = activeAudioExtractor.readSampleData(audioBuf, 0)
                        if (sz < 0) break
                        audioInfo.offset = 0
                        audioInfo.size = sz
                        val rawSampleTime = activeAudioExtractor.sampleTime
                        audioInfo.presentationTimeUs = if (isFromStagedAudio) {
                            (rawSampleTime + stagedAudioStartPtsUs).coerceAtLeast(0L)
                        } else {
                            rawSampleTime
                        }
                        val sampleFlags = activeAudioExtractor.sampleFlags
                        var codecFlags = 0
                        if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                            codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                        }
                        if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
                            codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
                        }
                        audioInfo.flags = codecFlags
                        muxer.writeSampleData(muxerAudioTrack, audioBuf, audioInfo)
                        activeAudioExtractor.advance()
                    }
                }
            }

            if (!muxerStarted || videoSamplesWritten <= 0) {
                result = PassResult.Failed("视频编码器未产出有效帧")
                return result
            }
            muxer.stop()
            muxerStarted = false
            muxer.release()
            muxer = null

            val outLen = outputStagingMp4.length()
            result = when {
                outLen <= 0L -> PassResult.Failed("转码产物为空")
                outLen > MediaCompressionPolicy.VIDEO_HARD_MAX_BYTES -> PassResult.Oversized(outLen)
                else -> {
                    passSucceeded = true
                    PassResult.Success
                }
            }
            return result
        } catch (e: CancellationException) {
            throw e
        } catch (_: HdrToneMappingUnsupportedException) {
            result = PassResult.HdrUnsupported
            return result
        } catch (t: Throwable) {
            result = PassResult.Failed(t.message ?: "硬件转码失败")
            return result
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { if (muxerStarted) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { stagedAudioExtractor?.release() }
            runCatching { extractor.release() }
            runCatching { decoderSurface?.release() }
            runCatching { surfaceTexture?.release() }
            runCatching { textureRenderer?.release() }
            runCatching { eglState?.release() }
            runCatching { encInputSurface?.release() }
            // 在 muxer 完全释放后再清理失败/取消的临时文件，确保文件句柄已关闭
            if (!passSucceeded) {
                runCatching { outputStagingMp4.delete() }
            }
        }
    }

    /**
     * 将多声道 16-bit 小端交错 PCM 下混为立体声（逐帧取平均并钳位到 Short 范围），绝不直接截取或错位字节。
     */
    private fun downmixInterleavedPcm16ToStereo(src: ByteArray, srcChannels: Int): ByteArray {
        val srcFrameBytes = srcChannels * 2
        val frameCount = src.size / srcFrameBytes
        if (frameCount <= 0) return ByteArray(0)
        val out = ByteArray(frameCount * 4)
        val inBuf = ByteBuffer.wrap(src).order(ByteOrder.LITTLE_ENDIAN)
        val outBuf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        for (f in 0 until frameCount) {
            val base = f * srcFrameBytes
            var leftAcc = 0
            var rightAcc = 0
            var leftCount = 0
            var rightCount = 0
            for (ch in 0 until srcChannels) {
                val sample = inBuf.getShort(base + ch * 2).toInt()
                when {
                    // 常见 5.1 / 7.1 布局：ch0=FL, ch1=FR, ch2=FC(同时混入左右), ch3=LFE(略减权重), 其余偶左奇右
                    srcChannels >= 6 && ch == 2 -> {
                        leftAcc += (sample * 7) / 10
                        rightAcc += (sample * 7) / 10
                        leftCount++
                        rightCount++
                    }
                    srcChannels >= 6 && ch == 3 -> {
                        // 跳过纯低频 LFE 避免失真削波
                    }
                    ch % 2 == 0 -> {
                        leftAcc += sample
                        leftCount++
                    }
                    else -> {
                        rightAcc += sample
                        rightCount++
                    }
                }
            }
            val l = (if (leftCount > 0) leftAcc / leftCount else 0).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            val r = (if (rightCount > 0) rightAcc / rightCount else l).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            outBuf.putShort(l.toShort())
            outBuf.putShort(r.toShort())
        }
        return out
    }

    /**
     * 将非 AAC 音轨独立流式转码为标准 AAC-LC 临时 .m4a：
     * - 先解码取得解码器真实输出的 sampleRate / channelCount / pcmEncoding，再配置 AAC 编码器；
     * - 严格校验 PCM_16BIT 与中途格式不变，超双声道显式下混立体声，只喂完整 PCM 帧；
     * - 使用 AAC 编码器真实 INFO_OUTPUT_FORMAT_CHANGED 产出的 MediaFormat 添加 MediaMuxer 轨道，至少写出 1 帧才判成功。
     */
    private suspend fun transcodeAudioTrackToTempM4a(
        fd: java.io.FileDescriptor,
        audioTrackIndex: Int,
        outputM4a: File,
    ): TranscodedAudioStaging? {
        val audioExtractor = MediaExtractor()
        var audioDec: MediaCodec? = null
        var audioEnc: MediaCodec? = null
        var audioMuxer: MediaMuxer? = null
        var audioMuxerStarted = false
        var success = false
        var configuredBitrateBps = MediaCompressionPolicy.VIDEO_DEFAULT_AUDIO_STEREO_BPS

        try {
            audioExtractor.setDataSource(fd)
            val srcAudioFormat = audioExtractor.getTrackFormat(audioTrackIndex)
            val srcMime = srcAudioFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            if (srcMime.isBlank()) return null
            audioExtractor.selectTrack(audioTrackIndex)

            audioDec = MediaCodec.createDecoderByType(srcMime)
            audioDec.configure(srcAudioFormat, null, null, 0)
            audioDec.start()

            outputM4a.delete()
            audioMuxer = MediaMuxer(outputM4a.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var extDone = false
            var decDone = false
            var encDone = false

            var configuredSampleRate = 0
            var configuredDecChannels = 0
            var configuredOutChannels = 0
            var configuredPcmEncoding = AudioFormat.ENCODING_PCM_16BIT
            var muxerTrack = -1
            var aacSamplesWritten = 0
            var firstAacSamplePtsUs = Long.MIN_VALUE

            var pendingPcm: ByteArray? = null
            var pendingPcmOffset = 0
            var pendingPcmPtsUs = 0L
            var pendingPcmEos = false
            var lastProgressMs = android.os.SystemClock.elapsedRealtime()

            fun ensureAudioEncoderConfigured(decOutFmt: MediaFormat): Boolean {
                val sr = if (decOutFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                    decOutFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                } else if (srcAudioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                    srcAudioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                } else {
                    0
                }
                val ch = if (decOutFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                    decOutFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else if (srcAudioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                    srcAudioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else {
                    0
                }
                val pcmEnc = if (decOutFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                    decOutFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                } else {
                    AudioFormat.ENCODING_PCM_16BIT
                }
                // 仅接受标准 16-bit PCM，拒绝浮点或 8-bit 字节错解
                if (sr <= 0 || ch <= 0 || pcmEnc != AudioFormat.ENCODING_PCM_16BIT) return false

                if (audioEnc != null) {
                    // 拒绝流中途不兼容的采样率/声道/位深变化
                    return sr == configuredSampleRate && ch == configuredDecChannels && pcmEnc == configuredPcmEncoding
                }

                configuredSampleRate = sr
                configuredDecChannels = ch
                configuredOutChannels = if (ch <= 1) 1 else 2
                configuredPcmEncoding = pcmEnc
                configuredBitrateBps = MediaCompressionPolicy.targetAudioBitrateBps(configuredOutChannels).toLong()

                val aacEncFmt = MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_AAC,
                    configuredSampleRate,
                    configuredOutChannels,
                ).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, configuredBitrateBps.toInt())
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
                }
                val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                enc.configure(aacEncFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                enc.start()
                audioEnc = enc
                return true
            }

            while (!encDone) {
                currentCoroutineContext().ensureActive()
                var progressed = false

                // 1. Feed extractor -> audio decoder (non-blocking)
                if (!extDone) {
                    val inIdx = audioDec.dequeueInputBuffer(POLL_NON_BLOCKING_US)
                    if (inIdx >= 0) {
                        progressed = true
                        val inBuf = audioDec.getInputBuffer(inIdx)!!
                        val sz = audioExtractor.readSampleData(inBuf, 0)
                        if (sz < 0) {
                            audioDec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            extDone = true
                        } else {
                            audioDec.queueInputBuffer(inIdx, 0, sz, audioExtractor.sampleTime, 0)
                            audioExtractor.advance()
                        }
                    }
                }

                // 2. Drain audio decoder -> verify real output format -> prepare aligned PCM
                if (!decDone && pendingPcm == null) {
                    val decWaitUs = if (progressed) POLL_NON_BLOCKING_US else IDLE_WAIT_US
                    val outIdx = audioDec.dequeueOutputBuffer(decInfo, decWaitUs)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            progressed = true
                            if (!ensureAudioEncoderConfigured(audioDec.outputFormat)) return null
                        }
                        outIdx >= 0 -> {
                            progressed = true
                            val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            if (decInfo.size > 0) {
                                if (!ensureAudioEncoderConfigured(audioDec.outputFormat)) {
                                    audioDec.releaseOutputBuffer(outIdx, false)
                                    return null
                                }
                                val outBuf = audioDec.getOutputBuffer(outIdx)
                                if (outBuf != null) {
                                    outBuf.position(decInfo.offset)
                                    outBuf.limit(decInfo.offset + decInfo.size)
                                    val rawPcm = ByteArray(decInfo.size)
                                    outBuf.get(rawPcm)
                                    val alignedPcm = if (configuredDecChannels > 2) {
                                        downmixInterleavedPcm16ToStereo(rawPcm, configuredDecChannels)
                                    } else {
                                        val frameBytes = configuredOutChannels * 2
                                        val validBytes = (rawPcm.size / frameBytes) * frameBytes
                                        if (validBytes == rawPcm.size) rawPcm else rawPcm.copyOf(validBytes)
                                    }
                                    pendingPcm = alignedPcm
                                    pendingPcmOffset = 0
                                    pendingPcmPtsUs = decInfo.presentationTimeUs
                                    pendingPcmEos = isEos
                                }
                            } else if (isEos) {
                                if (audioEnc == null) {
                                    // 整个音轨无任何有效解码 PCM 样本，直接失败防空音轨
                                    audioDec.releaseOutputBuffer(outIdx, false)
                                    return null
                                }
                                pendingPcm = ByteArray(0)
                                pendingPcmOffset = 0
                                pendingPcmPtsUs = decInfo.presentationTimeUs
                                pendingPcmEos = true
                            }
                            audioDec.releaseOutputBuffer(outIdx, false)
                            if (isEos) decDone = true
                        }
                    }
                }

                // 3. Feed whole PCM frames -> AAC encoder
                val enc = audioEnc
                val pcm = pendingPcm
                if (enc != null && pcm != null) {
                    val encInIdx = enc.dequeueInputBuffer(POLL_NON_BLOCKING_US)
                    if (encInIdx >= 0) {
                        progressed = true
                        val encInBuf = enc.getInputBuffer(encInIdx)!!
                        encInBuf.clear()
                        val remaining = pcm.size - pendingPcmOffset
                        val frameBytes = (configuredOutChannels * 2).coerceAtLeast(2)
                        if (remaining < frameBytes) {
                            enc.queueInputBuffer(
                                encInIdx,
                                0,
                                0,
                                pendingPcmPtsUs,
                                if (pendingPcmEos) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0,
                            )
                            pendingPcm = null
                        } else {
                            val maxAligned = (minOf(remaining, encInBuf.capacity()) / frameBytes) * frameBytes
                            val chunk = maxAligned.coerceAtLeast(frameBytes)
                            encInBuf.put(pcm, pendingPcmOffset, chunk)
                            val chunkPtsUs = pendingPcmPtsUs +
                                ((pendingPcmOffset.toLong() / frameBytes.toLong()) * 1_000_000L / configuredSampleRate.coerceAtLeast(1))
                            pendingPcmOffset += chunk
                            val noMoreWholeFrames = (pcm.size - pendingPcmOffset) < frameBytes
                            val isLastChunkEos = noMoreWholeFrames && pendingPcmEos
                            enc.queueInputBuffer(
                                encInIdx,
                                0,
                                chunk,
                                chunkPtsUs,
                                if (isLastChunkEos) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0,
                            )
                            if (noMoreWholeFrames) {
                                pendingPcm = null
                            }
                        }
                    }
                }

                // 4. Drain AAC encoder -> real outputFormat -> MediaMuxer
                if (enc != null) {
                    var waitUs = if (!progressed || decDone) IDLE_WAIT_US else POLL_NON_BLOCKING_US
                    var draining = true
                    while (draining) {
                        val encOutIdx = enc.dequeueOutputBuffer(encInfo, waitUs)
                        waitUs = POLL_NON_BLOCKING_US
                        when {
                            encOutIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> draining = false
                            encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                progressed = true
                                if (muxerTrack < 0) {
                                    muxerTrack = audioMuxer.addTrack(enc.outputFormat)
                                    audioMuxer.start()
                                    audioMuxerStarted = true
                                }
                            }
                            encOutIdx >= 0 -> {
                                progressed = true
                                val outBuf = enc.getOutputBuffer(encOutIdx)
                                if (outBuf != null && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && encInfo.size > 0 && audioMuxerStarted) {
                                    outBuf.position(encInfo.offset)
                                    outBuf.limit(encInfo.offset + encInfo.size)
                                    if (firstAacSamplePtsUs == Long.MIN_VALUE) {
                                        firstAacSamplePtsUs = encInfo.presentationTimeUs.coerceAtLeast(0L)
                                    }
                                    audioMuxer.writeSampleData(muxerTrack, outBuf, encInfo)
                                    aacSamplesWritten++
                                }
                                val isEos = (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                                enc.releaseOutputBuffer(encOutIdx, false)
                                if (isEos) {
                                    encDone = true
                                    draining = false
                                }
                            }
                        }
                    }
                }

                val nowMs = android.os.SystemClock.elapsedRealtime()
                if (progressed) {
                    lastProgressMs = nowMs
                } else if (nowMs - lastProgressMs > 15_000L) {
                    return null
                }
            }

            if (!audioMuxerStarted || aacSamplesWritten <= 0) return null
            audioMuxer.stop()
            audioMuxerStarted = false
            audioMuxer.release()
            audioMuxer = null

            if (!outputM4a.exists() || outputM4a.length() <= 0L) return null
            success = true
            val startOffsetUs = if (firstAacSamplePtsUs == Long.MIN_VALUE) 0L else firstAacSamplePtsUs
            return TranscodedAudioStaging(
                file = outputM4a,
                bitrateBps = configuredBitrateBps,
                startPtsUs = startOffsetUs,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return null
        } finally {
            runCatching { audioDec?.stop() }
            runCatching { audioDec?.release() }
            runCatching { audioEnc?.stop() }
            runCatching { audioEnc?.release() }
            runCatching { if (audioMuxerStarted) audioMuxer?.stop() }
            runCatching { audioMuxer?.release() }
            runCatching { audioExtractor.release() }
            if (!success) {
                runCatching { outputM4a.delete() }
            }
        }
    }
}

private class SurfaceTextureFrameWaiter(st: SurfaceTexture) : SurfaceTexture.OnFrameAvailableListener {
    private val lock = java.util.concurrent.locks.ReentrantLock()
    private val frameCond = lock.newCondition()
    private var frameAvailable = false

    init {
        st.setOnFrameAvailableListener(this)
    }

    override fun onFrameAvailable(surfaceTexture: SurfaceTexture?) {
        lock.lock()
        try {
            frameAvailable = true
            frameCond.signalAll()
        } finally {
            lock.unlock()
        }
    }

    fun awaitNewFrame(timeoutMs: Long): Boolean {
        var remainingNanos = timeoutMs * 1_000_000L
        lock.lock()
        try {
            while (!frameAvailable) {
                if (remainingNanos <= 0L) return false
                remainingNanos = frameCond.awaitNanos(remainingNanos)
            }
            frameAvailable = false
            return true
        } finally {
            lock.unlock()
        }
    }
}

private class EglSurfaceContext(inputSurface: Surface) {
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE

    init {
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            require(display != EGL14.EGL_NO_DISPLAY) { "eglGetDisplay failed" }
            val version = IntArray(2)
            require(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize failed" }
            val attribList = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                0x3142, 1, // EGL_RECORDABLE_ANDROID
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            require(EGL14.eglChooseConfig(display, attribList, 0, configs, 0, configs.size, numConfigs, 0) && numConfigs[0] > 0) {
                "eglChooseConfig failed"
            }
            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            require(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext failed" }
            surface = EGL14.eglCreateWindowSurface(display, configs[0], inputSurface, intArrayOf(EGL14.EGL_NONE), 0)
            require(surface != EGL14.EGL_NO_SURFACE) { "eglCreateWindowSurface failed" }
        } catch (t: Throwable) {
            release()
            throw t
        }
    }

    fun makeCurrent() {
        require(EGL14.eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent failed" }
    }

    fun setPresentationTime(nsecs: Long) {
        EGLExt.eglPresentationTimeANDROID(display, surface, nsecs)
    }

    fun swapBuffers() {
        require(EGL14.eglSwapBuffers(display, surface)) { "eglSwapBuffers failed" }
    }

    fun release() {
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            EGL14.eglReleaseThread()
            EGL14.eglTerminate(display)
        }
        display = EGL14.EGL_NO_DISPLAY
        context = EGL14.EGL_NO_CONTEXT
        surface = EGL14.EGL_NO_SURFACE
    }
}

private class OesTextureRenderer {
    private val vertices = floatArrayOf(
        -1f, -1f, 0f, 0f, 0f,
         1f, -1f, 0f, 1f, 0f,
        -1f,  1f, 0f, 0f, 1f,
         1f,  1f, 0f, 1f, 1f,
    )
    private val vertexBuf: FloatBuffer = ByteBuffer.allocateDirect(vertices.size * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(vertices); position(0) }
    private val mvpMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val stMatrix = FloatArray(16)
    private var program = 0
    private var aPosition = 0
    private var aTexCoord = 0
    private var uMvpMatrix = 0
    private var uStMatrix = 0
    var textureId: Int = 0
        private set

    fun init() {
        val vs = compileShader(
            GLES20.GL_VERTEX_SHADER,
            """
            uniform mat4 uMVPMatrix;
            uniform mat4 uSTMatrix;
            attribute vec4 aPosition;
            attribute vec4 aTextureCoord;
            varying vec2 vTextureCoord;
            void main() {
                gl_Position = uMVPMatrix * aPosition;
                vTextureCoord = (uSTMatrix * aTextureCoord).xy;
            }
            """.trimIndent(),
        )
        val fs = compileShader(
            GLES20.GL_FRAGMENT_SHADER,
            """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTextureCoord;
            uniform samplerExternalOES sTexture;
            void main() {
                gl_FragColor = texture2D(sTexture, vTextureCoord);
            }
            """.trimIndent(),
        )
        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)

        aPosition = GLES20.glGetAttribLocation(program, "aPosition")
        aTexCoord = GLES20.glGetAttribLocation(program, "aTextureCoord")
        uMvpMatrix = GLES20.glGetUniformLocation(program, "uMVPMatrix")
        uStMatrix = GLES20.glGetUniformLocation(program, "uSTMatrix")

        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        textureId = textures[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    fun drawFrame(st: SurfaceTexture, width: Int, height: Int) {
        st.getTransformMatrix(stMatrix)
        GLES20.glViewport(0, 0, width, height)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)

        vertexBuf.position(0)
        GLES20.glVertexAttribPointer(aPosition, 3, GLES20.GL_FLOAT, false, 20, vertexBuf)
        GLES20.glEnableVertexAttribArray(aPosition)
        vertexBuf.position(3)
        GLES20.glVertexAttribPointer(aTexCoord, 2, GLES20.GL_FLOAT, false, 20, vertexBuf)
        GLES20.glEnableVertexAttribArray(aTexCoord)

        GLES20.glUniformMatrix4fv(uMvpMatrix, 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(uStMatrix, 1, false, stMatrix, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        // 不调用 glFinish()：eglSwapBuffers 自带 GPU Fence 同步，避免每帧卡死 CPU-GPU-VPU 流水线
    }

    fun release() {
        if (textureId != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(textureId), 0)
            textureId = 0
        }
        if (program != 0) {
            GLES20.glDeleteProgram(program)
            program = 0
        }
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        return shader
    }
}
