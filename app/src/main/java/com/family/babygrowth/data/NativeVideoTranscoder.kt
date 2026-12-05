package com.family.babygrowth.data

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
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
 * 纯 Kotlin 视频转码策略与预算计算（纯 JVM 可单测）。
 */
object VideoTranscodePolicy {
    const val MAX_TARGET_EDGE_PX = 1920
    const val PASSTHROUGH_MAX_BYTES = 15L * 1024L * 1024L
    const val TARGET_MAX_BYTES = 72L * 1024L * 1024L
    const val HARD_MAX_BYTES = PhotoStore.MAX_VIDEO_BYTES
    const val DEFAULT_MAX_VIDEO_BITRATE = 6_000_000
    const val MIN_VIDEO_BITRATE = 500_000
    const val DEFAULT_AUDIO_BITRATE = 128_000L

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

    /**
     * 按显示方向（烘焙旋转角）等比缩放至长边 <= maxEdge，不放大且按编码器对齐粒度（默认 16px）向下对齐。
     */
    fun computeTargetDimensions(
        srcWidth: Int,
        srcHeight: Int,
        rotationDegrees: Int,
        maxEdge: Int = MAX_TARGET_EDGE_PX,
        align: Int = 16,
    ): Pair<Int, Int> {
        val normRot = ((rotationDegrees % 360) + 360) % 360
        val dispW = if (normRot == 90 || normRot == 270) srcHeight else srcWidth
        val dispH = if (normRot == 90 || normRot == 270) srcWidth else srcHeight
        if (dispW <= 0 || dispH <= 0) return 1280 to 720

        val longest = max(dispW, dispH)
        val scale = if (longest > maxEdge) maxEdge.toDouble() / longest.toDouble() else 1.0
        val safeAlign = align.coerceAtLeast(2)
        val rawW = (dispW * scale).roundToInt().coerceAtLeast(safeAlign)
        val rawH = (dispH * scale).roundToInt().coerceAtLeast(safeAlign)
        val alignedW = (rawW / safeAlign) * safeAlign
        val alignedH = (rawH / safeAlign) * safeAlign
        return alignedW.coerceAtLeast(safeAlign) to alignedH.coerceAtLeast(safeAlign)
    }

    /**
     * 按目标总体积（默认 72 MiB）扣除音频与 4% MP4 容器开销后，自适应计算安全视频码率。
     */
    fun computeTargetVideoBitrate(
        durationMs: Long,
        targetTotalBytes: Long = TARGET_MAX_BYTES,
        audioBitrateBps: Long = DEFAULT_AUDIO_BITRATE,
        maxVideoBitrateBps: Int = DEFAULT_MAX_VIDEO_BITRATE,
    ): Int {
        if (durationMs <= 0L) return maxVideoBitrateBps
        val durationSec = (durationMs / 1000.0).coerceAtLeast(1.0)
        val usableBits = (targetTotalBytes * 0.96 * 8.0) - (audioBitrateBps * durationSec)
        val videoBps = (usableBits / durationSec).toLong()
        return videoBps.coerceIn(MIN_VIDEO_BITRATE.toLong(), maxVideoBitrateBps.toLong()).toInt()
    }
}

sealed interface VideoTranscodeOutcome {
    data object Transcoded : VideoTranscodeOutcome
    data object PassthroughRecommended : VideoTranscodeOutcome
    data class Failed(val reason: String) : VideoTranscodeOutcome
}

/**
 * 零第三方依赖的 Android 原生硬件视频转码器（minSdk 26+）：
 * - 直接从可 seek ParcelFileDescriptor 读取，支持将 >80 MiB 的 4K60fps 手机原视频压缩为 1080p H.264 MP4；
 * - 单 EGL 线程 SurfaceTexture -> COLOR_FormatSurface 烘焙旋转角（muxer orientationHint = 0），杜绝二次旋转；
 * - 无 B 帧 H.264 保证单调 PTS，AAC 音轨直通，HDR/10-bit 自动回退原件保护防灰片。
 */
object NativeVideoTranscoder {
    private val transcodeMutex = Mutex()
    private const val TIMEOUT_US = 10_000L

    suspend fun transcodeTo1080pMp4(
        context: Context,
        sourceUri: Uri,
        sourceMime: String,
        sourceSizeBytes: Long,
        outputMp4: File,
    ): VideoTranscodeOutcome = withContext(Dispatchers.Default) {
        transcodeMutex.withLock {
            currentCoroutineContext().ensureActive()
            val pfd = runCatching { context.contentResolver.openFileDescriptor(sourceUri, "r") }.getOrNull()
                ?: return@withLock VideoTranscodeOutcome.Failed("无法打开视频文件描述符")

            pfd.use { fdHolder ->
                val fd = fdHolder.fileDescriptor
                var srcWidth = 0
                var srcHeight = 0
                var rotation = 0
                var durationMs = 0L
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(fd)
                    srcWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    srcHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                } catch (t: Throwable) {
                    if (t is CancellationException) throw t
                    return@withLock VideoTranscodeOutcome.Failed("读取视频元信息失败：${t.message}")
                } finally {
                    runCatching { retriever.release() }
                }

                if (VideoTranscodePolicy.shouldPassthrough(sourceSizeBytes, srcWidth, srcHeight, sourceMime)) {
                    return@withLock VideoTranscodeOutcome.PassthroughRecommended
                }

                val extractor = MediaExtractor()
                var decoder: MediaCodec? = null
                var encoder: MediaCodec? = null
                var encInputSurface: Surface? = null
                var muxer: MediaMuxer? = null
                var muxerStarted = false
                var eglState: EglSurfaceContext? = null
                var decoderSurface: Surface? = null
                var surfaceTexture: SurfaceTexture? = null
                var textureRenderer: OesTextureRenderer? = null

                try {
                    extractor.setDataSource(fd)
                    var videoTrackIndex = -1
                    var audioTrackIndex = -1
                    var videoFormat: MediaFormat? = null
                    var audioFormat: MediaFormat? = null

                    for (i in 0 until extractor.trackCount) {
                        val fmt = extractor.getTrackFormat(i)
                        val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                        if (videoTrackIndex < 0 && mime.startsWith("video/")) {
                            videoTrackIndex = i
                            videoFormat = fmt
                        } else if (audioTrackIndex < 0 && mime.startsWith("audio/")) {
                            audioTrackIndex = i
                            audioFormat = fmt
                        }
                    }

                    val vFmt = videoFormat ?: return@withLock VideoTranscodeOutcome.Failed("未找到视频轨")
                    val vMime = vFmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (srcWidth <= 0 && vFmt.containsKey(MediaFormat.KEY_WIDTH)) {
                        srcWidth = vFmt.getInteger(MediaFormat.KEY_WIDTH)
                    }
                    if (srcHeight <= 0 && vFmt.containsKey(MediaFormat.KEY_HEIGHT)) {
                        srcHeight = vFmt.getInteger(MediaFormat.KEY_HEIGHT)
                    }
                    if (durationMs <= 0L && vFmt.containsKey(MediaFormat.KEY_DURATION)) {
                        durationMs = vFmt.getLong(MediaFormat.KEY_DURATION) / 1000L
                    }

                    // HDR / 10-bit 保护：避免未做色调映射直接转 SDR 发灰；若原件在 80 MiB 内或未知体积交由上层有界直通拷贝，明确超限则报错
                    if (vFmt.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
                        val transfer = vFmt.getInteger(MediaFormat.KEY_COLOR_TRANSFER)
                        val isHdr = transfer == MediaFormat.COLOR_TRANSFER_HLG || transfer == MediaFormat.COLOR_TRANSFER_ST2084
                        if (isHdr) {
                            return@withLock if (sourceSizeBytes <= VideoTranscodePolicy.HARD_MAX_BYTES) {
                                VideoTranscodeOutcome.PassthroughRecommended
                            } else {
                                VideoTranscodeOutcome.Failed("暂不支持对超过 80 MB 的 HDR 视频进行转码，请先裁剪或转为 SDR 后再导入")
                            }
                        }
                    }

                    // 音轨直通策略：MP4 原生兼容 AAC 音轨直接直通，避免音频重编码失真；无音轨也完整支持
                    val passthroughAudioFormat = audioFormat?.takeIf { af ->
                        val aMime = af.getString(MediaFormat.KEY_MIME).orEmpty()
                        aMime.equals(MediaFormat.MIMETYPE_AUDIO_AAC, ignoreCase = true)
                    }
                    val audioBitrate = if (passthroughAudioFormat != null) {
                        if (passthroughAudioFormat.containsKey(MediaFormat.KEY_BIT_RATE)) {
                            passthroughAudioFormat.getInteger(MediaFormat.KEY_BIT_RATE).toLong().coerceIn(32_000L, 320_000L)
                        } else {
                            VideoTranscodePolicy.DEFAULT_AUDIO_BITRATE
                        }
                    } else {
                        0L
                    }
                    // 若存在非 AAC 音轨：<= 80 MiB 或未知体积交由上层有界直通保留声音，明确超限则显式失败，绝不静默丢声音
                    if (audioTrackIndex >= 0 && passthroughAudioFormat == null) {
                        return@withLock if (sourceSizeBytes <= VideoTranscodePolicy.HARD_MAX_BYTES) {
                            VideoTranscodeOutcome.PassthroughRecommended
                        } else {
                            VideoTranscodeOutcome.Failed("暂不支持对超过 80 MB 的非 AAC 音轨视频进行转码")
                        }
                    }

                    val (targetW, targetH) = VideoTranscodePolicy.computeTargetDimensions(srcWidth, srcHeight, rotation)
                    val targetBitrate = VideoTranscodePolicy.computeTargetVideoBitrate(
                        durationMs = durationMs,
                        audioBitrateBps = audioBitrate,
                    )

                    val encFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, targetW, targetH).apply {
                        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                        setInteger(MediaFormat.KEY_BIT_RATE, targetBitrate)
                        setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
                        }
                    }

                    encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                    encoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    encInputSurface = encoder.createInputSurface()
                    encoder.start()

                    eglState = EglSurfaceContext(encInputSurface)
                    eglState.makeCurrent()
                    textureRenderer = OesTextureRenderer().apply { init() }
                    surfaceTexture = SurfaceTexture(textureRenderer.textureId)
                    val frameWaiter = SurfaceTextureFrameWaiter(surfaceTexture)
                    decoderSurface = Surface(surfaceTexture)

                    decoder = MediaCodec.createDecoderByType(vMime)
                    decoder.configure(vFmt, decoderSurface, null, 0)
                    decoder.start()

                    outputMp4.delete()
                    muxer = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                    // 旋转已通过 SurfaceTexture OES 矩阵烘焙进正向像素，muxer 恒写 0 杜绝二次旋转
                    muxer.setOrientationHint(0)

                    extractor.selectTrack(videoTrackIndex)
                    val decBufInfo = MediaCodec.BufferInfo()
                    val encBufInfo = MediaCodec.BufferInfo()
                    var muxerVideoTrack = -1
                    var muxerAudioTrack = -1
                    var inputDone = false
                    var decoderDone = false
                    var encoderDone = false
                    var lastProgressMs = android.os.SystemClock.elapsedRealtime()

                    suspend fun drainEncoderOutput(): Boolean {
                        var progressed = false
                        var draining = true
                        while (draining) {
                            currentCoroutineContext().ensureActive()
                            val encStatus = encoder.dequeueOutputBuffer(encBufInfo, TIMEOUT_US)
                            when {
                                encStatus == MediaCodec.INFO_TRY_AGAIN_LATER -> draining = false
                                encStatus == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                    progressed = true
                                    if (muxerVideoTrack < 0) {
                                        muxerVideoTrack = muxer.addTrack(encoder.outputFormat)
                                        if (passthroughAudioFormat != null) {
                                            muxerAudioTrack = muxer.addTrack(passthroughAudioFormat)
                                        }
                                        muxer.start()
                                        muxerStarted = true
                                    }
                                }
                                encStatus >= 0 -> {
                                    progressed = true
                                    val encodedBuf = encoder.getOutputBuffer(encStatus)
                                    if (encodedBuf != null && (encBufInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && encBufInfo.size > 0 && muxerStarted) {
                                        encodedBuf.position(encBufInfo.offset)
                                        encodedBuf.limit(encBufInfo.offset + encBufInfo.size)
                                        muxer.writeSampleData(muxerVideoTrack, encodedBuf, encBufInfo)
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

                        // 先排空编码器输出，避免输入 Surface 因下游缓冲区满在 eglSwapBuffers 处阻塞
                        if (drainEncoderOutput()) {
                            madeProgress = true
                        }
                        if (encoderDone) break

                        // 1. Feed extractor -> decoder
                        if (!inputDone) {
                            val inIdx = decoder.dequeueInputBuffer(TIMEOUT_US)
                            if (inIdx >= 0) {
                                madeProgress = true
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

                        // 2. Drain decoder -> SurfaceTexture -> EGL -> encoder input Surface
                        if (!decoderDone) {
                            val decStatus = decoder.dequeueOutputBuffer(decBufInfo, TIMEOUT_US)
                            if (decStatus >= 0) {
                                madeProgress = true
                                val isEos = (decBufInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                                val doRender = decBufInfo.size > 0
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

                        // 3. Drain encoder -> MediaMuxer
                        if (drainEncoderOutput()) {
                            madeProgress = true
                        }

                        val nowMs = android.os.SystemClock.elapsedRealtime()
                        if (madeProgress) {
                            lastProgressMs = nowMs
                        } else if (nowMs - lastProgressMs > 15_000L) {
                            throw IllegalStateException("视频转码长时间无进展，已中止")
                        }
                    }

                    // 4. Passthrough AAC audio track into muxer
                    if (passthroughAudioFormat != null && muxerStarted && muxerAudioTrack >= 0 && audioTrackIndex >= 0) {
                        extractor.unselectTrack(videoTrackIndex)
                        extractor.selectTrack(audioTrackIndex)
                        extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                        val audioBuf = ByteBuffer.allocateDirect(256 * 1024)
                        val audioInfo = MediaCodec.BufferInfo()
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val sz = extractor.readSampleData(audioBuf, 0)
                            if (sz < 0) break
                            audioInfo.offset = 0
                            audioInfo.size = sz
                            audioInfo.presentationTimeUs = extractor.sampleTime
                            val sampleFlags = extractor.sampleFlags
                            var codecFlags = 0
                            if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                                codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                            }
                            if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
                                codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
                            }
                            audioInfo.flags = codecFlags
                            muxer.writeSampleData(muxerAudioTrack, audioBuf, audioInfo)
                            extractor.advance()
                        }
                    }

                    if (!muxerStarted) {
                        outputMp4.delete()
                        return@withLock VideoTranscodeOutcome.Failed("视频编码器未产出有效轨道")
                    }
                    muxer.stop()
                    muxerStarted = false

                    val outLen = outputMp4.length()
                    if (outLen !in 1..VideoTranscodePolicy.HARD_MAX_BYTES) {
                        outputMp4.delete()
                        return@withLock VideoTranscodeOutcome.Failed("转码后视频体积仍超过 80 MB 上限")
                    }
                    VideoTranscodeOutcome.Transcoded
                } catch (e: CancellationException) {
                    outputMp4.delete()
                    throw e
                } catch (t: Throwable) {
                    outputMp4.delete()
                    VideoTranscodeOutcome.Failed(t.message ?: "硬件转码失败")
                } finally {
                    runCatching { decoder?.stop() }
                    runCatching { decoder?.release() }
                    runCatching { encoder?.stop() }
                    runCatching { encoder?.release() }
                    runCatching { if (muxerStarted) muxer?.stop() }
                    runCatching { muxer?.release() }
                    runCatching { extractor.release() }
                    runCatching { decoderSurface?.release() }
                    runCatching { surfaceTexture?.release() }
                    runCatching { textureRenderer?.release() }
                    runCatching { eglState?.release() }
                    runCatching { encInputSurface?.release() }
                }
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
        GLES20.glFinish()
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
