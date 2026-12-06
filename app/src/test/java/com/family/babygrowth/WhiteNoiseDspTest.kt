package com.family.babygrowth

import com.family.babygrowth.data.audio.ImaAdpcmDecoder
import com.family.babygrowth.data.audio.WhiteNoiseSound
import com.family.babygrowth.data.audio.WhiteNoiseSynthesizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

class WhiteNoiseDspTest {

    @Test
    fun allEightSounds_produceFiniteBoundedLowDcAudioAcrossSampleRates() {
        assertEquals(8, WhiteNoiseSound.entries.size)
        for (sampleRate in listOf(44_100, 48_000)) {
            for (sound in WhiteNoiseSound.entries) {
                val synth = WhiteNoiseSynthesizer(
                    sampleRate = sampleRate,
                    initialSound = sound,
                    initialVolume = 1.0f,
                    seedBase = 0x1234_5678_9ABC_DEF0L,
                )
                synth.startFadeIn(durationSeconds = 0.05f, fromZero = true)

                val chunk = ShortArray(1024)
                // 跳过前 0.2s 预热，再采样 ~2.5s 校验长期直流偏移、有效响度与峰值上限
                repeat(10) { synth.renderPcm16(chunk) }

                var sum = 0.0
                var sumSq = 0.0
                var peak = 0
                var total = 0L
                repeat(100) {
                    val done = synth.renderPcm16(chunk)
                    assertFalse("Unexpected fade-out completion for $sound", done)
                    for (s in chunk) {
                        val v = s.toInt()
                        sum += v
                        sumSq += v.toDouble() * v.toDouble()
                        val a = abs(v)
                        if (a > peak) peak = a
                    }
                    total += chunk.size
                }
                val meanNorm = abs(sum / total) / 32767.0
                val rmsNorm = sqrt(sumSq / total) / 32767.0
                assertTrue("$sound@$sampleRate DC offset too large: $meanNorm", meanNorm < 0.015)
                assertTrue("$sound@$sampleRate RMS unexpectedly silent: $rmsNorm", rmsNorm > 0.015)
                assertTrue("$sound@$sampleRate clipped peak: $peak", peak <= 32_200)
            }
        }
    }

    @Test
    fun spectralSlope_brownIsDarkerThanPinkAndPinkIsDarkerThanSoftWhite() {
        fun measureHighFreqRatio(sound: WhiteNoiseSound): Double {
            val synth = WhiteNoiseSynthesizer(
                sampleRate = 48_000,
                initialSound = sound,
                initialVolume = 0.8f,
                seedBase = 0x2AFE_BABE_1111_2222L,
            )
            synth.startFadeIn(durationSeconds = 0.02f, fromZero = true)
            val buf = ShortArray(2048)
            repeat(5) { synth.renderPcm16(buf) }
            var energy = 0.0
            var diffEnergy = 0.0
            var prev = 0.0
            repeat(40) {
                synth.renderPcm16(buf)
                for (s in buf) {
                    val x = s / 32767.0
                    energy += x * x
                    val d = x - prev
                    diffEnergy += d * d
                    prev = x
                }
            }
            return diffEnergy / energy.coerceAtLeast(1e-9)
        }

        val brownHf = measureHighFreqRatio(WhiteNoiseSound.BROWN)
        val pinkHf = measureHighFreqRatio(WhiteNoiseSound.PINK)
        val softWhiteHf = measureHighFreqRatio(WhiteNoiseSound.SOFT_WHITE)

        assertTrue("Expected brown ($brownHf) < pink ($pinkHf)", brownHf < pinkHf)
        assertTrue("Expected pink ($pinkHf) < softWhite ($softWhiteHf)", pinkHf < softWhiteHf)
    }

    @Test
    fun fadeIn_crossfade_andFadeOut_behaveSmoothlyAndTerminateAtSilence() {
        val sr = 48_000
        val synth = WhiteNoiseSynthesizer(
            sampleRate = sr,
            initialSound = WhiteNoiseSound.PINK,
            initialVolume = 0.6f,
            seedBase = 42L,
        )
        // 1. 渐入起点应为极低幅度，1.5s 后到达稳态
        synth.startFadeIn(durationSeconds = 1.5f, fromZero = true)
        val firstSample = abs(synth.nextNormalizedSample())
        assertTrue("Fade-in must start near silence, got $firstSample", firstSample < 0.01f)

        val buf = ShortArray(1200)
        repeat(70) { synth.renderPcm16(buf) } // ~1.75s

        // 2. 切换音色 0.4s 交叉淡化：不得出现尖峰或静音中断
        synth.switchSound(WhiteNoiseSound.OCEAN, crossfadeSeconds = 0.4f)
        var maxCrossfadePeak = 0
        repeat(20) {
            synth.renderPcm16(buf)
            for (s in buf) {
                val a = abs(s.toInt())
                if (a > maxCrossfadePeak) maxCrossfadePeak = a
            }
        }
        assertTrue("Crossfade peak must remain safely bounded: $maxCrossfadePeak", maxCrossfadePeak < 28_000)

        // 3. 4 秒渐出：在约 4s 内完成并最终归零
        synth.startFadeOut(durationSeconds = 4.0f)
        assertTrue(synth.isFadingOut)
        var completed = false
        var chunksRun = 0
        while (!completed && chunksRun < 200) { // max 5.0s
            completed = synth.renderPcm16(buf)
            chunksRun++
        }
        assertTrue("Fade-out must complete within 5s", completed)
        assertTrue("Fade-out should take close to 4s (chunks=$chunksRun)", chunksRun in 150..175)
        assertEquals(0, buf.last().toInt())
    }

    @Test
    fun rapidSoundSwitchesDuringCrossfade_queueSmoothlyWithoutDiscontinuity() {
        val sr = 48_000
        val synth = WhiteNoiseSynthesizer(
            sampleRate = sr,
            initialSound = WhiteNoiseSound.PINK,
            initialVolume = 0.7f,
            seedBase = 777L,
        )
        synth.startFadeIn(durationSeconds = 0.05f, fromZero = true)
        val buf = ShortArray(1200) // 25ms
        repeat(10) { synth.renderPcm16(buf) }

        // 连续每 50ms 切换音色（远小于 400ms 交叉淡化窗口），验证排队切换不丢混合、无大幅跃变
        val sequence = listOf(
            WhiteNoiseSound.WOMB,
            WhiteNoiseSound.SHUSH,
            WhiteNoiseSound.HAIRDRYER,
            WhiteNoiseSound.OCEAN,
            WhiteNoiseSound.BROWN,
            WhiteNoiseSound.RAIN,
            WhiteNoiseSound.SOFT_WHITE,
        )
        var prevSample = buf.last().toInt()
        var maxJump = 0
        for (target in sequence) {
            synth.switchSound(target, crossfadeSeconds = 0.4f)
            repeat(2) { // 50ms
                synth.renderPcm16(buf)
                for (s in buf) {
                    val cur = s.toInt()
                    val jump = abs(cur - prevSample)
                    if (jump > maxJump) maxJump = jump
                    prevSample = cur
                }
            }
        }
        // 继续跑到所有排队交叉淡化完成
        repeat(40) {
            synth.renderPcm16(buf)
            for (s in buf) {
                val cur = s.toInt()
                val jump = abs(cur - prevSample)
                if (jump > maxJump) maxJump = jump
                prevSample = cur
            }
        }
        assertTrue("Rapid sound switch produced suspicious click jump: $maxJump", maxJump < 16_000)
    }

    @Test
    fun shushAndHairdryer_exhibitExpectedAcousticEnvelopes() {
        val sr = 48_000
        // 1. 轻柔嘘声：呼气波峰 RMS 明显高于换气波谷，且波谷保留温和底噪而非数字零静音
        val shush = WhiteNoiseSynthesizer(sr, WhiteNoiseSound.SHUSH, initialVolume = 0.8f, seedBase = 101L)
        shush.startFadeIn(0.02f, fromZero = true)
        val win = ShortArray(sr / 10) // 100ms 窗口
        repeat(3) { shush.renderPcm16(win) }
        val windowRms = (0 until 30).map { // 覆盖 3.0s（完整 2.15s 呼吸周期）
            shush.renderPcm16(win)
            var sumSq = 0.0
            for (s in win) {
                val x = s / 32767.0
                sumSq += x * x
            }
            sqrt(sumSq / win.size)
        }
        val minRms = windowRms.min()
        val maxRms = windowRms.max()
        assertTrue("Shush trough should retain gentle ambient floor (>0.008): $minRms", minRms > 0.008)
        assertTrue("Shush crest ($maxRms) should clearly modulate above trough ($minRms)", maxRms > minRms * 1.8)

        // 2. 暖风吹风机：持续稳定饱满中低频输出，窗口波动平缓（标准差低）
        val dryer = WhiteNoiseSynthesizer(sr, WhiteNoiseSound.HAIRDRYER, initialVolume = 0.8f, seedBase = 202L)
        dryer.startFadeIn(0.02f, fromZero = true)
        repeat(3) { dryer.renderPcm16(win) }
        val dryerRms = (0 until 20).map {
            dryer.renderPcm16(win)
            var sumSq = 0.0
            for (s in win) {
                val x = s / 32767.0
                sumSq += x * x
            }
            sqrt(sumSq / win.size)
        }
        assertTrue("Hairdryer should be steady without big silence dips", dryerRms.min() > dryerRms.max() * 0.65)
    }

    @Test
    fun bundledCc0HairdryerAdpcmAsset_decodesCleanlyLoopsSeamlesslyAndResamples() {
        val candidates = listOf(
            File("src/main/assets/audio/hairdryer_cc0.adpcm"),
            File("app/src/main/assets/audio/hairdryer_cc0.adpcm"),
        )
        val assetFile = candidates.firstOrNull { it.exists() && it.isFile }
        assertNotNull("Missing hairdryer_cc0.adpcm asset", assetFile)
        val decoded = ImaAdpcmDecoder.decode(assetFile!!.readBytes())
        assertNotNull("Failed to decode hairdryer_cc0.adpcm", decoded)
        assertTrue(decoded!!.isValid)
        assertEquals(24_000, decoded.sampleRate)
        assertTrue("Expected >= 10s loop, got ${decoded.samples.size} samples", decoded.samples.size >= 240_000)

        // 校验零交叉无缝首尾衔接与直流偏移
        val seamJump = abs(decoded.samples.first().toInt() - decoded.samples.last().toInt()) / 32767.0
        assertTrue("Loop wrap seam jump too large: $seamJump", seamJump < 0.02)
        val meanNorm = abs(decoded.samples.sumOf { it.toLong() }.toDouble() / decoded.samples.size) / 32767.0
        assertTrue("Decoded hairdryer DC offset too large: $meanNorm", meanNorm < 0.005)

        // 校验 44.1kHz 与 48kHz 设备原生采样率下连续跨循环播放与热切换
        for (sr in listOf(44_100, 48_000)) {
            val synth = WhiteNoiseSynthesizer(
                sampleRate = sr,
                initialSound = WhiteNoiseSound.HAIRDRYER,
                initialVolume = 0.8f,
                seedBase = 303L,
                hairdryerSample = decoded,
            )
            synth.startFadeIn(0.05f, fromZero = true)
            val buf = ShortArray(2048)
            var peak = 0
            var sumSq = 0.0
            var total = 0L
            // 跑满 >12 秒（完整穿越循环接缝至少一次）
            val chunks = (sr * 12) / buf.size
            repeat(chunks) {
                assertFalse(synth.renderPcm16(buf))
                for (s in buf) {
                    val v = s.toInt()
                    val a = abs(v)
                    if (a > peak) peak = a
                    sumSq += v.toDouble() * v.toDouble()
                }
                total += buf.size
            }
            val rmsNorm = sqrt(sumSq / total) / 32767.0
            assertTrue("Sample hairdryer@$sr RMS out of range: $rmsNorm", rmsNorm in 0.04..0.28)
            assertTrue("Sample hairdryer@$sr peak clipped: $peak", peak <= 32_200)
        }
    }

    @Test
    fun imaAdpcmDecoder_rejectsCorruptTruncatedAndTrailingBytes_andHandlesOddSampleCount() {
        fun header(sampleRate: Int, numSamples: Int, payloadLen: Int): ByteArray {
            val out = ByteArray(12 + payloadLen)
            out[0] = 'I'.code.toByte()
            out[1] = 'A'.code.toByte()
            out[2] = 'D'.code.toByte()
            out[3] = '1'.code.toByte()
            out[4] = (sampleRate and 0xFF).toByte()
            out[5] = ((sampleRate ushr 8) and 0xFF).toByte()
            out[6] = ((sampleRate ushr 16) and 0xFF).toByte()
            out[7] = ((sampleRate ushr 24) and 0xFF).toByte()
            out[8] = (numSamples and 0xFF).toByte()
            out[9] = ((numSamples ushr 8) and 0xFF).toByte()
            out[10] = ((numSamples ushr 16) and 0xFF).toByte()
            out[11] = ((numSamples ushr 24) and 0xFF).toByte()
            return out
        }

        // 奇数采样数 1025 需要 (1025 + 1) / 2 = 513 字节负载
        val oddValid = header(24_000, 1_025, 513)
        val decodedOdd = ImaAdpcmDecoder.decode(oddValid)
        assertNotNull(decodedOdd)
        assertEquals(1_025, decodedOdd!!.samples.size)

        // 截断（少 1 字节）与尾随脏字节（多 1 字节）都应拒绝
        assertNull(ImaAdpcmDecoder.decode(header(24_000, 1_025, 512)))
        assertNull(ImaAdpcmDecoder.decode(header(24_000, 1_025, 514)))

        // 非法魔数、超界采样率与采样数应拒绝
        val badMagic = header(24_000, 1_024, 512).apply { this[0] = 'X'.code.toByte() }
        assertNull(ImaAdpcmDecoder.decode(badMagic))
        assertNull(ImaAdpcmDecoder.decode(header(4_000, 1_024, 512)))
        assertNull(ImaAdpcmDecoder.decode(header(24_000, 1_023, 512)))
    }

    @Test
    fun attachHairdryerSample_upgradesCleanlyWithoutOverwritingQueuedSound() {
        val sr = 48_000
        val dummySample = ImaAdpcmDecoder.decode(
            ByteArray(12 + 1_024).apply {
                this[0] = 'I'.code.toByte()
                this[1] = 'A'.code.toByte()
                this[2] = 'D'.code.toByte()
                this[3] = '1'.code.toByte()
                // 24000 = 0x5DC0
                this[4] = 0xC0.toByte()
                this[5] = 0x5D.toByte()
                // 2048 = 0x0800
                this[8] = 0x00.toByte()
                this[9] = 0x08.toByte()
            },
        )!!
        val chunk = ShortArray(4_800) // 100ms

        // 场景 1：稳定播放合成吹风机时挂载样本 -> 经 0.4s 淡化升级为实录
        val steady = WhiteNoiseSynthesizer(sr, WhiteNoiseSound.HAIRDRYER, 0.7f, seedBase = 1L)
        steady.startFadeIn(0.05f, fromZero = true)
        assertFalse(steady.isUsingHairdryerSample)
        steady.attachHairdryerSample(dummySample)
        assertTrue(steady.isUsingHairdryerSample)
        repeat(6) { steady.renderPcm16(chunk) }
        assertEquals(WhiteNoiseSound.HAIRDRYER, steady.currentActiveSound)
        assertTrue(steady.isUsingHairdryerSample)

        // 场景 2（P1 回归）：PINK -> HAIRDRYER 淡化中用户排队 RAIN，样本此时到达不得覆盖 RAIN
        val queuedRain = WhiteNoiseSynthesizer(sr, WhiteNoiseSound.PINK, 0.7f, seedBase = 2L)
        queuedRain.startFadeIn(0.05f, fromZero = true)
        queuedRain.switchSound(WhiteNoiseSound.HAIRDRYER, crossfadeSeconds = 0.4f)
        queuedRain.renderPcm16(chunk) // 走 100ms（仍在交叉淡化中）
        queuedRain.switchSound(WhiteNoiseSound.RAIN, crossfadeSeconds = 0.4f)
        queuedRain.attachHairdryerSample(dummySample)
        repeat(10) { queuedRain.renderPcm16(chunk) } // 1.0s，足够走完两段 0.4s 淡化
        assertEquals(WhiteNoiseSound.RAIN, queuedRain.currentActiveSound)
        assertFalse(queuedRain.isUsingHairdryerSample)
        // 之后用户再切回吹风机时，直接命中实录样本
        queuedRain.switchSound(WhiteNoiseSound.HAIRDRYER, crossfadeSeconds = 0.4f)
        assertEquals(WhiteNoiseSound.HAIRDRYER, queuedRain.currentActiveSound)
        assertTrue(queuedRain.isUsingHairdryerSample)

        // 场景 3（P2 回归）：PINK -> HAIRDRYER 淡化中（无排队）样本到达 -> 淡化完成后自动升级实录
        val midFadeUpgrade = WhiteNoiseSynthesizer(sr, WhiteNoiseSound.PINK, 0.7f, seedBase = 3L)
        midFadeUpgrade.startFadeIn(0.05f, fromZero = true)
        midFadeUpgrade.switchSound(WhiteNoiseSound.HAIRDRYER, crossfadeSeconds = 0.4f)
        midFadeUpgrade.renderPcm16(chunk) // 走 100ms
        assertFalse(midFadeUpgrade.isUsingHairdryerSample)
        midFadeUpgrade.attachHairdryerSample(dummySample)
        repeat(10) { midFadeUpgrade.renderPcm16(chunk) }
        assertEquals(WhiteNoiseSound.HAIRDRYER, midFadeUpgrade.currentActiveSound)
        assertTrue(midFadeUpgrade.isUsingHairdryerSample)

        // 场景 4：PINK -> HAIRDRYER 淡化中样本到达、先排队 RAIN 又改回 HAIRDRYER -> 完成后仍升级实录
        val flipBack = WhiteNoiseSynthesizer(sr, WhiteNoiseSound.PINK, 0.7f, seedBase = 4L)
        flipBack.startFadeIn(0.05f, fromZero = true)
        flipBack.switchSound(WhiteNoiseSound.HAIRDRYER, crossfadeSeconds = 0.4f)
        flipBack.renderPcm16(chunk)
        flipBack.attachHairdryerSample(dummySample)
        flipBack.switchSound(WhiteNoiseSound.RAIN, crossfadeSeconds = 0.4f)
        flipBack.switchSound(WhiteNoiseSound.HAIRDRYER, crossfadeSeconds = 0.4f)
        repeat(10) { flipBack.renderPcm16(chunk) }
        assertEquals(WhiteNoiseSound.HAIRDRYER, flipBack.currentActiveSound)
        assertTrue(flipBack.isUsingHairdryerSample)
    }

    @Test
    fun volumeMapping_isMonotonicAndCappedAtMaxDigitalGain() {
        assertEquals(0f, WhiteNoiseSynthesizer.mapUserVolumeToGain(0f), 0.0001f)
        val low = WhiteNoiseSynthesizer.mapUserVolumeToGain(0.25f)
        val mid = WhiteNoiseSynthesizer.mapUserVolumeToGain(0.50f)
        val full = WhiteNoiseSynthesizer.mapUserVolumeToGain(1.0f)
        val over = WhiteNoiseSynthesizer.mapUserVolumeToGain(2.0f)
        assertTrue(low in 0.01f..mid)
        assertTrue(mid < full)
        assertEquals(WhiteNoiseSynthesizer.MAX_DIGITAL_GAIN, full, 0.0001f)
        assertEquals(WhiteNoiseSynthesizer.MAX_DIGITAL_GAIN, over, 0.0001f)
    }
}
