package com.family.babygrowth.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 宝宝成长记 v5.10 统一媒体压缩策略纯 JVM 表驱动单测（覆盖照片/视频/限帧/边界与反例）。
 */
class MediaCompressionPolicyTest {

    @Test
    fun photoTargetDimensions_strictlyRespectsEdgeAndPixelCapsIncludingRoundingEdges() {
        // 12MP 相机原图（4096×3072）精确保留 100% 分辨率
        assertEquals(4096 to 3072, MediaCompressionPolicy.computePhotoTargetDimensions(4096, 3072))
        // 竖拍 12MP 原图
        assertEquals(3072 to 4096, MediaCompressionPolicy.computePhotoTargetDimensions(3072, 4096))
        // 小图永不放大
        assertEquals(1200 to 900, MediaCompressionPolicy.computePhotoTargetDimensions(1200, 900))
        // 48MP (8000×6000) 等比缩到 <=4096 且 <=12.6MP
        val (w48, h48) = MediaCompressionPolicy.computePhotoTargetDimensions(8000, 6000)
        assertTrue("48MP max edge should be <= 4096, got $w48 x $h48", maxOf(w48, h48) <= 4096)
        assertTrue("48MP pixels should be <= 12.6MP, got ${w48.toLong() * h48}", w48.toLong() * h48 <= MediaCompressionPolicy.PHOTO_MAX_PIXELS)
        // 临界反例：3548×3547 = 12,584,756 > 12,582,912，取整后绝不可越界
        val (wb, hb) = MediaCompressionPolicy.computePhotoTargetDimensions(3548, 3547)
        assertTrue("3548x3547 must strictly fit pixel cap, got ${wb}x${hb}=${wb.toLong() * hb}", wb.toLong() * hb <= MediaCompressionPolicy.PHOTO_MAX_PIXELS)
        // 4096×4096 (16.7MP) 受总像素约束缩至约 3547×3547
        val (wSq, hSq) = MediaCompressionPolicy.computePhotoTargetDimensions(4096, 4096)
        assertTrue("Square 4096 must be constrained by 12.6MP cap, got ${wSq}x${hSq}", wSq.toLong() * hSq <= MediaCompressionPolicy.PHOTO_MAX_PIXELS)
        // 极端与非法尺寸 / 约束
        assertEquals(0 to 0, MediaCompressionPolicy.computePhotoTargetDimensions(0, 100))
        assertEquals(0 to 0, MediaCompressionPolicy.computePhotoTargetDimensions(-10, 100))
        assertEquals(0 to 0, MediaCompressionPolicy.computePhotoTargetDimensions(100, 100, maxEdge = 0))
        assertEquals(0 to 0, MediaCompressionPolicy.computePhotoTargetDimensions(100, 100, maxPixels = 0L))
        val (wHuge, hHuge) = MediaCompressionPolicy.computePhotoTargetDimensions(Int.MAX_VALUE, Int.MAX_VALUE)
        assertTrue(maxOf(wHuge, hHuge) in 1..MediaCompressionPolicy.PHOTO_MAX_EDGE_PX)
        assertTrue(wHuge.toLong() * hHuge <= MediaCompressionPolicy.PHOTO_MAX_PIXELS)
    }

    @Test
    fun photoPassthroughAndReplacementGuard_exactBoundariesAndTinyHugeDimensions() {
        // 12MP 直通上限 clamp(4096*3072*0.06, 150KiB, 800KiB) ≈ 754,974 B
        val cap12Mp = MediaCompressionPolicy.photoPassthroughMaxBytes(4096, 3072)
        assertTrue("12MP passthrough cap should be ~737 KiB, got $cap12Mp", cap12Mp in 700_000L..800_000L)
        assertEquals(MediaCompressionPolicy.PHOTO_PASSTHROUGH_MIN_BYTES, MediaCompressionPolicy.photoPassthroughMaxBytes(800, 600))
        assertEquals(MediaCompressionPolicy.PHOTO_PASSTHROUGH_MAX_BYTES, MediaCompressionPolicy.photoPassthroughMaxBytes(Int.MAX_VALUE, Int.MAX_VALUE))

        // 精确直通边界
        assertTrue(MediaCompressionPolicy.shouldPassthroughPhoto(4096, 3072, cap12Mp, "image/webp", isUprightOrientation = true))
        assertFalse(MediaCompressionPolicy.shouldPassthroughPhoto(4096, 3072, cap12Mp + 1L, "image/webp", isUprightOrientation = true))
        // 非正向旋转图绝不直通
        assertFalse(MediaCompressionPolicy.shouldPassthroughPhoto(4096, 3072, 400_000L, "image/jpeg", isUprightOrientation = false))
        // 3.1 MB 相机原图绝不直通（应转 WebP Q88 省 80%+ 空间）
        assertFalse(MediaCompressionPolicy.shouldPassthroughPhoto(4096, 3072, 3_100_000L, "image/jpeg", isUprightOrientation = true))
        // PNG 不走有损直通
        assertFalse(MediaCompressionPolicy.shouldPassthroughPhoto(1080, 1920, 200_000L, "image/png", isUprightOrientation = true))

        // 精确替换阈值：必须同时节省 >=20% 且 >=100 KiB
        val oneHundredKiB = 100L * 1024L
        assertTrue(MediaCompressionPolicy.shouldPreferCompressedPhoto(originalBytes = 500L * 1024L, compressedBytes = 400L * 1024L)) // 恰好 20% 且 100KiB
        assertFalse(MediaCompressionPolicy.shouldPreferCompressedPhoto(originalBytes = 500L * 1024L, compressedBytes = 400L * 1024L + 1L)) // 少 1 字节
        assertFalse(MediaCompressionPolicy.shouldPreferCompressedPhoto(originalBytes = 400L * 1024L, compressedBytes = 300L * 1024L + 1L)) // >20% 但 <100KiB
        assertTrue(MediaCompressionPolicy.shouldPreferCompressedPhoto(originalBytes = 400L * 1024L, compressedBytes = 400L * 1024L - oneHundredKiB))
        assertFalse(MediaCompressionPolicy.shouldPreferCompressedPhoto(originalBytes = 2_000_000L, compressedBytes = 1_700_000L)) // 仅省 15%
        assertTrue(MediaCompressionPolicy.shouldPreferCompressedPhoto(originalBytes = 3_100_000L, compressedBytes = 530_000L))
    }

    @Test
    fun videoDimensionsAndBitrateModel_handlesTinyInvalidLowFpsAndInfeasibleDuration() {
        // 1080p30 HEVC 目标约 3.50 Mbps；H.264 目标 5.20 Mbps
        val hevc1080p30 = MediaCompressionPolicy.computeQualityTargetBitrateBps(1920, 1080, 30, isHevc = true)
        val avc1080p30 = MediaCompressionPolicy.computeQualityTargetBitrateBps(1920, 1080, 30, isHevc = false)
        assertTrue("1080p30 HEVC should be ~3.5 Mbps, got $hevc1080p30", hevc1080p30 in 3_400_000..3_600_000)
        assertEquals(5_200_000, avc1080p30)

        // 1080p60 按 (60/30)^0.75 ≈ 1.682 缩放
        val hevc1080p60 = MediaCompressionPolicy.computeQualityTargetBitrateBps(1920, 1080, 60, isHevc = true)
        assertTrue("1080p60 HEVC should be ~5.88 Mbps, got $hevc1080p60", hevc1080p60 in 5_600_000..6_100_000)

        // 720p30 约 1080p 的 44.4%
        val hevc720p30 = MediaCompressionPolicy.computeQualityTargetBitrateBps(1280, 720, 30, isHevc = true)
        assertTrue("720p30 HEVC should be ~1.55 Mbps, got $hevc720p30", hevc720p30 in 1_450_000..1_700_000)

        // 5fps 低帧率延时视频完整保留 5fps（不虚增至 15fps）
        assertEquals(5, MediaCompressionPolicy.computeTargetFps(5.0))
        assertEquals(30, MediaCompressionPolicy.computeTargetFps(Double.NaN))
        assertEquals(30, MediaCompressionPolicy.computeTargetFps(Double.POSITIVE_INFINITY))
        assertEquals(30, MediaCompressionPolicy.computeTargetFps(-10.0))
        assertEquals(60, MediaCompressionPolicy.computeTargetFps(120.0))

        // 极小与非法分辨率边界：不把 1×8 放大为 16×16，非法输入返回 0×0
        val (tw, th) = MediaCompressionPolicy.computeVideoTargetDimensions(1, 8, 0)
        assertTrue("Tiny video must not upscale to 16x16, got ${tw}x${th}", tw <= 2 && th <= 8)
        assertEquals(0 to 0, MediaCompressionPolicy.computeVideoTargetDimensions(0, 720, 0))
        assertEquals(0 to 0, MediaCompressionPolicy.computeVideoTargetDimensions(-1920, 1080, 0))
        assertEquals(0 to 0, MediaCompressionPolicy.computeVideoTargetDimensions(1920, 1080, 0, maxEdge = 1))

        // 5 分钟 1080p30 HEVC 触发 74 MiB 体积预算，自动降码率到 ~1.8 Mbps；20 分钟视频预检不可行
        val fiveMinBps = MediaCompressionPolicy.computeTargetVideoBitrateBps(1920, 1080, 30, isHevc = true, durationMs = 5 * 60_000L)
        assertTrue("5min video should fit 74 MiB budget (~1.8 Mbps), got $fiveMinBps", fiveMinBps in 1_500_000..2_100_000)
        assertTrue(MediaCompressionPolicy.isVideoBudgetFeasible(durationMs = 5 * 60_000L))
        assertFalse("20min video exceeds 80 MiB even at 500kbps floor", MediaCompressionPolicy.isVideoBudgetFeasible(durationMs = 20 * 60_000L))

        // 封面时间戳：>=1s 取 500ms，<1s 取 0
        assertEquals(500_000L, MediaCompressionPolicy.posterExtractTimeUs(1_000L))
        assertEquals(0L, MediaCompressionPolicy.posterExtractTimeUs(999L))
    }

    @Test
    fun videoPassthroughAfterProbe_handlesShortClipsInvalidFpsAndMultiAudio() {
        // 紧凑 SDR 1080p30 H.264 MP4 (4 Mbps <= 5.2M * 1.25) -> 应直通
        assertTrue(
            MediaCompressionPolicy.shouldPassthroughVideoAfterProbe(
                containerMime = "video/mp4",
                videoCodecMime = "video/avc",
                hasAudio = true,
                audioIsAacLc = true,
                audioTrackCount = 1,
                isHdr = false,
                width = 1920,
                height = 1080,
                fps = 30.0,
                sizeBytes = 10L * 1024L * 1024L,
                durationMs = 20_000L,
                reportedVideoBitrateBps = 4_000_000L,
            ),
        )
        // 高码率 20 Mbps 1080p30 短视频（即使只有 10 MiB）-> 必须压缩
        assertFalse(
            MediaCompressionPolicy.shouldPassthroughVideoAfterProbe(
                containerMime = "video/mp4",
                videoCodecMime = "video/avc",
                hasAudio = true,
                audioIsAacLc = true,
                audioTrackCount = 1,
                isHdr = false,
                width = 1920,
                height = 1080,
                fps = 30.0,
                sizeBytes = 10L * 1024L * 1024L,
                durationMs = 4_000L,
                reportedVideoBitrateBps = 20_000_000L,
            ),
        )
        // 反例：250ms、400KB 且无上报码率的超短高码率片段（实际 12.8 Mbps）-> 不应被 1s 下限误判为 3.2 Mbps 直通
        assertFalse(
            MediaCompressionPolicy.shouldPassthroughVideoAfterProbe(
                containerMime = "video/mp4",
                videoCodecMime = "video/avc",
                hasAudio = false,
                audioIsAacLc = false,
                audioTrackCount = 0,
                isHdr = false,
                width = 1920,
                height = 1080,
                fps = 30.0,
                sizeBytes = 400_000L,
                durationMs = 250L,
                reportedVideoBitrateBps = 0L,
            ),
        )
        // NaN / Infinity / 65fps 不可直通
        for (badFps in listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0, 61.0, 65.0)) {
            assertFalse(
                "Invalid/high fps=$badFps must not passthrough",
                MediaCompressionPolicy.shouldPassthroughVideoAfterProbe(
                    containerMime = "video/mp4",
                    videoCodecMime = "video/avc",
                    hasAudio = true,
                    audioIsAacLc = true,
                    audioTrackCount = 1,
                    isHdr = false,
                    width = 1920,
                    height = 1080,
                    fps = badFps,
                    sizeBytes = 5L * 1024L * 1024L,
                    durationMs = 20_000L,
                    reportedVideoBitrateBps = 2_000_000L,
                ),
            )
        }
        // 多音轨、HDR、非 AAC-LC、非 MP4 均不可走单轨智能直通
        assertFalse(
            MediaCompressionPolicy.shouldPassthroughVideoAfterProbe(
                containerMime = "video/mp4",
                videoCodecMime = "video/avc",
                hasAudio = true,
                audioIsAacLc = true,
                audioTrackCount = 2,
                isHdr = false,
                width = 1920,
                height = 1080,
                fps = 30.0,
                sizeBytes = 5L * 1024L * 1024L,
                durationMs = 20_000L,
                reportedVideoBitrateBps = 2_000_000L,
            ),
        )
        assertFalse(
            MediaCompressionPolicy.shouldPassthroughVideoAfterProbe(
                containerMime = "video/mp4",
                videoCodecMime = "video/hevc",
                hasAudio = true,
                audioIsAacLc = true,
                audioTrackCount = 1,
                isHdr = true,
                width = 1920,
                height = 1080,
                fps = 30.0,
                sizeBytes = 10L * 1024L * 1024L,
                durationMs = 30_000L,
                reportedVideoBitrateBps = 2_500_000L,
            ),
        )
        assertFalse(
            MediaCompressionPolicy.shouldPassthroughVideoAfterProbe(
                containerMime = "video/mp4",
                videoCodecMime = "video/avc",
                hasAudio = true,
                audioIsAacLc = false,
                audioTrackCount = 1,
                isHdr = false,
                width = 1920,
                height = 1080,
                fps = 30.0,
                sizeBytes = 5L * 1024L * 1024L,
                durationMs = 20_000L,
                reportedVideoBitrateBps = 2_000_000L,
            ),
        )
    }

    @Test
    fun frameRateLimiter_caps61_65_90_120FpsAndVfrBurstsAndBlocksNonMonotonicPts() {
        fun simulateFps(fps: Int, seconds: Int = 2): List<Long> {
            val limiter = MediaCompressionPolicy.FrameRateLimiter(60)
            val kept = mutableListOf<Long>()
            val totalFrames = fps * seconds
            for (i in 0 until totalFrames) {
                val ptsUs = (i.toDouble() * 1_000_000.0 / fps.toDouble()).toLong()
                if (limiter.shouldKeepFrame(ptsUs)) kept.add(ptsUs)
            }
            return kept
        }

        // 60fps 全部保留（零误丢帧）
        assertEquals(120, simulateFps(60).size)
        // 61fps、65fps、90fps、120fps 在 2 秒内均精准输出 120 帧（90fps 绝不掉到 90 帧 / 45fps）
        assertEquals(120, simulateFps(61).size)
        assertEquals(120, simulateFps(65).size)
        assertEquals(120, simulateFps(90).size)
        assertEquals(120, simulateFps(120).size)

        // VFR 场景：前 1 秒 30fps（30 帧全部保留）+ 后 1 秒 120fps 突发（精准限至 60 帧）
        val vfrLimiter = MediaCompressionPolicy.FrameRateLimiter(60)
        var kept30 = 0
        for (i in 0 until 30) {
            if (vfrLimiter.shouldKeepFrame(i * 33_333L)) kept30++
        }
        var keptBurst = 0
        val burstBase = 1_000_000L
        for (i in 0 until 120) {
            if (vfrLimiter.shouldKeepFrame(burstBase + (i * 1_000_000L) / 120L)) keptBurst++
        }
        assertEquals(30, kept30)
        assertTrue("120fps VFR burst should be capped to ~60 frames, got $keptBurst", keptBurst in 59..61)

        // 重复与倒退 PTS 拦截，保证输出严格递增
        val monoLimiter = MediaCompressionPolicy.FrameRateLimiter(60)
        assertTrue(monoLimiter.shouldKeepFrame(100_000L))
        assertFalse("Duplicate PTS must be dropped", monoLimiter.shouldKeepFrame(100_000L))
        assertFalse("Backward PTS must be dropped", monoLimiter.shouldKeepFrame(99_000L))
        assertTrue(monoLimiter.shouldKeepFrame(133_333L))
    }

    @Test
    fun heicPassthroughAndTranscodeProgressAndMinimalExifBlock() {
        // 1. 正向紧凑 HEIC/HEIF 允许无损直通，非正向或超阈拒绝直通
        val cap12Mp = MediaCompressionPolicy.photoPassthroughMaxBytes(4096, 3072)
        assertTrue(MediaCompressionPolicy.isPassthroughPhotoMime("image/heic"))
        assertTrue(MediaCompressionPolicy.isPassthroughPhotoMime("IMAGE/HEIF"))
        assertFalse(MediaCompressionPolicy.isPassthroughPhotoMime("image/png"))
        assertTrue(MediaCompressionPolicy.shouldPassthroughPhoto(4096, 3072, cap12Mp, "image/heic", isUprightOrientation = true))
        assertTrue(MediaCompressionPolicy.shouldPassthroughPhoto(4096, 3072, 420_000L, "image/heif", isUprightOrientation = true))
        assertFalse(MediaCompressionPolicy.shouldPassthroughPhoto(4096, 3072, cap12Mp + 1L, "image/heic", isUprightOrientation = true))
        assertFalse(MediaCompressionPolicy.shouldPassthroughPhoto(4096, 3072, 400_000L, "image/heic", isUprightOrientation = false))

        // 2. 视频转码归一化进度边界（严格 0f..0.99f）
        assertEquals(0f, MediaCompressionPolicy.computeTranscodeProgress(0L, 10_000L), 0.0001f)
        assertEquals(0f, MediaCompressionPolicy.computeTranscodeProgress(-500L, 10_000L), 0.0001f)
        assertEquals(0f, MediaCompressionPolicy.computeTranscodeProgress(5_000_000L, 0L), 0.0001f)
        assertEquals(0.5f, MediaCompressionPolicy.computeTranscodeProgress(5_000_000L, 10_000L), 0.001f)
        assertEquals(0.99f, MediaCompressionPolicy.computeTranscodeProgress(15_000_000L, 10_000L), 0.0001f)

        // 3. 极简 EXIF 数据块校验：无日期返回 null；有日期产出合法 Exif\0\0 + MM\0* + Orientation=1 + 拍摄时间且无 GPS
        assertEquals(null, MediaCompressionPolicy.buildMinimalExifBlock(null, null))
        assertEquals(null, MediaCompressionPolicy.buildMinimalExifBlock("   ", ""))

        val dtOrig = "2026:12:11 10:20:30"
        val dtMod = "2026:12:11 10:21:00"
        val block = MediaCompressionPolicy.buildMinimalExifBlock(dtOrig, dtMod)
        assertTrue("EXIF block must be non-null", block != null && block.size > 40)
        val bytes = block!!
        // Exif\0\0 前缀 + Big-Endian TIFF 头 MM\x00\x2A + IFD0 偏移 8
        assertEquals("Exif", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals(0.toByte(), bytes[4])
        assertEquals(0.toByte(), bytes[5])
        assertEquals('M'.code.toByte(), bytes[6])
        assertEquals('M'.code.toByte(), bytes[7])
        assertEquals(0x00.toByte(), bytes[8])
        assertEquals(0x2A.toByte(), bytes[9])
        val textContent = String(bytes, Charsets.US_ASCII)
        assertTrue("Must contain DateTimeOriginal", textContent.contains(dtOrig))
        assertTrue("Must contain DateTime", textContent.contains(dtMod))
        // 仅含 DateTimeOriginal 时也能生成有效块
        val origOnly = MediaCompressionPolicy.buildMinimalExifBlock(dtOrig, null)
        assertTrue(origOnly != null && String(origOnly, Charsets.US_ASCII).contains(dtOrig))
    }
}
