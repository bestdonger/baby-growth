package com.family.babygrowth.data.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/**
 * 精选 6 种零体积、无缝实时合成助眠音色。
 */
enum class WhiteNoiseSound(
    val id: String,
    val label: String,
    val subtitle: String,
) {
    PINK("pink", "粉红噪声", "温暖柔顺 · 默认推荐"),
    BROWN("brown", "棕噪声", "低沉厚实 · 安心包裹"),
    SOFT_WHITE("soft_white", "柔和白噪", "细腻空气 · 屏蔽杂音"),
    RAIN("rain", "轻柔雨声", "绵密细雨 · 舒缓入睡"),
    OCEAN("ocean", "海浪声", "缓慢呼吸 · 潮起潮落"),
    WOMB("womb", "柔和胎音", "温暖低频 · 熟悉心跳");

    companion object {
        fun fromId(raw: String?): WhiteNoiseSound {
            val cleaned = raw?.trim().orEmpty()
            return entries.firstOrNull { it.id.equals(cleaned, ignoreCase = true) || it.name.equals(cleaned, ignoreCase = true) }
                ?: PINK
        }
    }
}

/**
 * 确定性无锁 XorShift64 伪随机数生成器：音频线程零锁开销、纯 JVM 单测可复现。
 */
internal class FastNoisePrng(seed: Long = 0x5EED_BABE_1234_5678L) {
    private var state: Long = if (seed == 0L) 0x9E3779B97F4A7C15UL.toLong() else seed

    fun nextLong(): Long {
        var x = state
        x = x xor (x shl 13)
        x = x xor (x ushr 7)
        x = x xor (x shl 17)
        state = x
        return x
    }

    /** 返回均匀分布在 [-1f, 1f] 的浮点样本。 */
    fun nextSignedFloat(): Float {
        val bits = (nextLong() ushr 40).toInt() // 24-bit precision
        return (bits.toFloat() / 8_388_608f) - 1f
    }

    /** 返回均匀分布在 [0f, 1f) 的浮点值。 */
    fun nextUnitFloat(): Float {
        val bits = (nextLong() ushr 40).toInt()
        return bits.toFloat() / 16_777_216f
    }
}

internal interface WhiteNoiseVoice {
    fun nextSample(): Float
}

private fun onePoleLowPassAlpha(cutoffHz: Float, sampleRate: Int): Float {
    val sr = sampleRate.coerceIn(16_000, 96_000).toDouble()
    val fc = cutoffHz.toDouble().coerceIn(5.0, sr * 0.45)
    return (1.0 - exp(-2.0 * PI * fc / sr)).toFloat().coerceIn(0.0001f, 0.9999f)
}

private fun onePoleHighPassCoeff(cutoffHz: Float, sampleRate: Int): Float {
    val sr = sampleRate.coerceIn(16_000, 96_000).toDouble()
    val fc = cutoffHz.toDouble().coerceIn(5.0, sr * 0.40)
    return exp(-2.0 * PI * fc / sr).toFloat().coerceIn(0.01f, 0.9999f)
}

/** 一阶直流隔直高通滤波器，防止积分/低频滤波器产生长时间直流偏移。 */
private class DcBlocker(cutoffHz: Float, sampleRate: Int) {
    private val r = onePoleHighPassCoeff(cutoffHz, sampleRate)
    private var prevX = 0f
    private var prevY = 0f

    fun process(x: Float): Float {
        val y = x - prevX + r * prevY
        prevX = x
        prevY = y
        return y
    }
}

/** Paul Kellet 7 阶 1/f 粉红噪声滤波器，音色柔和温暖。 */
private class PinkNoiseFilter {
    private var b0 = 0f
    private var b1 = 0f
    private var b2 = 0f
    private var b3 = 0f
    private var b4 = 0f
    private var b5 = 0f
    private var b6 = 0f

    fun process(white: Float): Float {
        b0 = 0.99886f * b0 + white * 0.0555179f
        b1 = 0.99332f * b1 + white * 0.0750759f
        b2 = 0.96900f * b2 + white * 0.1538520f
        b3 = 0.86650f * b3 + white * 0.3104856f
        b4 = 0.55000f * b4 + white * 0.5329522f
        b5 = -0.7616f * b5 - white * 0.0168980f
        val pink = b0 + b1 + b2 + b3 + b4 + b5 + b6 + white * 0.5362f
        b6 = white * 0.115926f
        return pink * 0.125f
    }
}

private class PinkNoiseVoice(sampleRate: Int, seed: Long) : WhiteNoiseVoice {
    private val prng = FastNoisePrng(seed)
    private val pink = PinkNoiseFilter()
    private val lpfAlpha = onePoleLowPassAlpha(6_200f, sampleRate)
    private val dc = DcBlocker(25f, sampleRate)
    private var lp = 0f

    override fun nextSample(): Float {
        val raw = pink.process(prng.nextSignedFloat())
        lp += lpfAlpha * (raw - lp)
        return dc.process(lp) * 0.92f
    }
}

private class BrownNoiseVoice(sampleRate: Int, seed: Long) : WhiteNoiseVoice {
    private val prng = FastNoisePrng(seed)
    private val leak = onePoleHighPassCoeff(30f, sampleRate)
    private val step = (0.048 * (44_100.0 / sampleRate.coerceIn(16_000, 96_000))).toFloat()
    private val lpfAlpha = onePoleLowPassAlpha(850f, sampleRate)
    private val dc = DcBlocker(38f, sampleRate)
    private var integrated = 0f
    private var lp = 0f

    override fun nextSample(): Float {
        integrated = (integrated * leak + prng.nextSignedFloat() * step).coerceIn(-1.5f, 1.5f)
        lp += lpfAlpha * (integrated - lp)
        return dc.process(lp) * 1.18f
    }
}

private class SoftWhiteNoiseVoice(sampleRate: Int, seed: Long) : WhiteNoiseVoice {
    private val prng = FastNoisePrng(seed)
    private val lpfAlpha = onePoleLowPassAlpha(3_600f, sampleRate)
    private val dc = DcBlocker(60f, sampleRate)
    private var lp1 = 0f
    private var lp2 = 0f

    override fun nextSample(): Float {
        val w = prng.nextSignedFloat() * 0.62f
        lp1 += lpfAlpha * (w - lp1)
        lp2 += lpfAlpha * (lp1 - lp2)
        return dc.process(lp2)
    }
}

private class GentleRainVoice(sampleRate: Int, seed: Long) : WhiteNoiseVoice {
    private val prng = FastNoisePrng(seed)
    private val pink = PinkNoiseFilter()
    private val bedLpfAlpha = onePoleLowPassAlpha(4_200f, sampleRate)
    private val bedDc = DcBlocker(180f, sampleRate)
    private val dropLpfAlpha = onePoleLowPassAlpha(2_400f, sampleRate)
    private val dropTriggerProb = (18.0 / sampleRate.coerceIn(16_000, 96_000)).toFloat()
    private val dropDecay = exp(-1.0 / (0.018 * sampleRate.coerceIn(16_000, 96_000))).toFloat()
    private val shimmerStep = (2.0 * PI * 0.14 / sampleRate.coerceIn(16_000, 96_000)).toFloat()
    private var bedLp = 0f
    private var dropEnv = 0f
    private var dropLp = 0f
    private var shimmerPhase = 0f

    override fun nextSample(): Float {
        val w = prng.nextSignedFloat()
        val bedRaw = pink.process(w)
        bedLp += bedLpfAlpha * (bedRaw - bedLp)
        val bed = bedDc.process(bedLp)

        // 稀疏微弱雨滴调制（严格限幅，杜绝突发大声惊醒宝宝）
        if (prng.nextUnitFloat() < dropTriggerProb) {
            dropEnv = (dropEnv + 0.06f + prng.nextUnitFloat() * 0.07f).coerceAtMost(0.14f)
        }
        dropEnv *= dropDecay
        val dropNoise = prng.nextSignedFloat() * dropEnv
        dropLp += dropLpfAlpha * (dropNoise - dropLp)

        shimmerPhase += shimmerStep
        if (shimmerPhase > TWO_PI_F) shimmerPhase -= TWO_PI_F
        val subtleSwell = 0.90f + 0.10f * sin(shimmerPhase)

        return (bed * 0.84f * subtleSwell + dropLp * 0.85f)
    }

    companion object {
        private const val TWO_PI_F = (2.0 * PI).toFloat()
    }
}

private class OceanWavesVoice(sampleRate: Int, seed: Long) : WhiteNoiseVoice {
    private val sr = sampleRate.coerceIn(16_000, 96_000)
    private val prng = FastNoisePrng(seed)
    private val pink = PinkNoiseFilter()
    private val dc = DcBlocker(35f, sr)
    private val lfo1Step = (2.0 * PI * 0.085 / sr).toFloat() // ~11.8s 主浪周期
    private val lfo2Step = (2.0 * PI * 0.037 / sr).toFloat() // ~27s 非谐波起伏，避免听出机械周期
    private var lfo1Phase = 0.6f
    private var lfo2Phase = 1.9f
    private var lp1 = 0f
    private var lp2 = 0f

    override fun nextSample(): Float {
        lfo1Phase += lfo1Step
        if (lfo1Phase > TWO_PI_F) lfo1Phase -= TWO_PI_F
        lfo2Phase += lfo2Step
        if (lfo2Phase > TWO_PI_F) lfo2Phase -= TWO_PI_F

        // 归一化浪涌包络 [0, 1]，波谷保留 >= 0.30 声底防断层
        val wave = (0.5f + 0.36f * sin(lfo1Phase) + 0.14f * sin(lfo2Phase)).coerceIn(0f, 1f)
        val cutoffHz = 360f + wave * wave * 2_200f
        val alpha = (2.0f * PI.toFloat() * cutoffHz / (sr.toFloat() + 2.0f * PI.toFloat() * cutoffHz)).coerceIn(0.01f, 0.65f)
        val gain = 0.32f + 0.68f * wave

        val raw = pink.process(prng.nextSignedFloat())
        lp1 += alpha * (raw - lp1)
        lp2 += alpha * (lp1 - lp2)
        return dc.process(lp2) * gain * 1.15f
    }

    companion object {
        private const val TWO_PI_F = (2.0 * PI).toFloat()
    }
}

private class WombSoundVoice(sampleRate: Int, seed: Long) : WhiteNoiseVoice {
    private val sr = sampleRate.coerceIn(16_000, 96_000)
    private val prng = FastNoisePrng(seed)
    private val pink = PinkNoiseFilter()
    private val leak = onePoleHighPassCoeff(28f, sr)
    private val step = (0.042 * (44_100.0 / sr)).toFloat()
    private val lpfAlpha = onePoleLowPassAlpha(340f, sr)
    private val dc = DcBlocker(32f, sr)
    private val beatPeriodSamples = (sr * 60.0 / 70.0).toFloat() // 柔和 70 BPM 胎音律动
    private val thumpOmega = (2.0 * PI * 72.0 / sr).toFloat()
    private var brown = 0f
    private var lp1 = 0f
    private var lp2 = 0f
    private var beatCursor = 0f
    private var thumpPhase = 0f

    override fun nextSample(): Float {
        val w = prng.nextSignedFloat()
        brown = (brown * leak + w * step).coerceIn(-1.5f, 1.5f)
        val raw = brown * 0.72f + pink.process(w) * 0.45f
        lp1 += lpfAlpha * (raw - lp1)
        lp2 += lpfAlpha * (lp1 - lp2)
        val bed = dc.process(lp2)

        // 双拍圆滑余弦包络（第一拍柔和，第二拍更轻），避免生硬电音脉冲
        val norm = beatCursor / beatPeriodSamples
        beatCursor += 1f
        if (beatCursor >= beatPeriodSamples) beatCursor -= beatPeriodSamples

        val s1 = raisedCosinePulse(norm, start = 0.00f, width = 0.13f)
        val s2 = raisedCosinePulse(norm, start = 0.27f, width = 0.12f) * 0.56f
        val pulse = (s1 + s2).coerceIn(0f, 1f)

        thumpPhase += thumpOmega
        if (thumpPhase > TWO_PI_F) thumpPhase -= TWO_PI_F
        val softThump = sin(thumpPhase) * pulse * 0.14f

        val modulatedBed = bed * (0.86f + 0.22f * pulse)
        return modulatedBed * 1.08f + softThump
    }

    private fun raisedCosinePulse(t: Float, start: Float, width: Float): Float {
        if (t < start || t > start + width) return 0f
        val u = (t - start) / width
        return 0.5f * (1f - cos(TWO_PI_F * u))
    }

    companion object {
        private const val TWO_PI_F = (2.0 * PI).toFloat()
    }
}

/**
 * 宝宝睡眠白噪声主合成器：
 * - 单实例复用，支持 1.5s 渐入、4.0s 渐出、0.4s 等功率音色交叉淡化与 40ms 音量平滑防拉链声；
 * - 全链路数字增益软上限（MAX_DIGITAL_GAIN = 0.65f）与末端 tanh 软限幅，杜绝削波和突发尖峰。
 */
internal class WhiteNoiseSynthesizer(
    val sampleRate: Int = DEFAULT_SAMPLE_RATE,
    initialSound: WhiteNoiseSound = WhiteNoiseSound.PINK,
    initialVolume: Float = DEFAULT_VOLUME,
    private val seedBase: Long = 0x5EED_BABE_1234_5678L,
) {
    private val safeSampleRate = sampleRate.coerceIn(16_000, 96_000)
    private var voiceSeedCounter = 0L

    private var activeSound: WhiteNoiseSound = initialSound
    private var activeVoice: WhiteNoiseVoice = createVoice(initialSound)

    private var previousVoice: WhiteNoiseVoice? = null
    private var pendingSound: WhiteNoiseSound? = null
    private var crossfadeRemaining = 0
    private var crossfadeTotal = 0
    private var crossfadeDurationSeconds = CROSSFADE_SECONDS

    private var targetGain: Float = mapUserVolumeToGain(initialVolume)
    private var smoothedGain: Float = targetGain
    private val volumeSmoothAlpha = onePoleLowPassAlpha(12f, safeSampleRate)

    private var envelope: Float = 0f
    private var envelopeTarget: Float = 1f
    private var envelopeStepPerSample: Float = 0f
    private var fadingOut: Boolean = false

    val isFadingOut: Boolean get() = fadingOut
    val isFadeOutCompleted: Boolean get() = fadingOut && envelope <= 0.0001f

    private fun createVoice(sound: WhiteNoiseSound): WhiteNoiseVoice {
        val seed = seedBase xor (++voiceSeedCounter * 0x9E3779B97F4A7C15UL.toLong())
        return when (sound) {
            WhiteNoiseSound.PINK -> PinkNoiseVoice(safeSampleRate, seed)
            WhiteNoiseSound.BROWN -> BrownNoiseVoice(safeSampleRate, seed)
            WhiteNoiseSound.SOFT_WHITE -> SoftWhiteNoiseVoice(safeSampleRate, seed)
            WhiteNoiseSound.RAIN -> GentleRainVoice(safeSampleRate, seed)
            WhiteNoiseSound.OCEAN -> OceanWavesVoice(safeSampleRate, seed)
            WhiteNoiseSound.WOMB -> WombSoundVoice(safeSampleRate, seed)
        }
    }

    fun startFadeIn(durationSeconds: Float = FADE_IN_SECONDS, fromZero: Boolean = true) {
        if (fromZero) {
            envelope = 0f
        }
        fadingOut = false
        envelopeTarget = 1f
        val samples = (durationSeconds.coerceAtLeast(0.01f) * safeSampleRate).roundToInt().coerceAtLeast(1)
        envelopeStepPerSample = ((1f - envelope) / samples.toFloat()).coerceAtLeast(1e-7f)
    }

    fun startFadeOut(durationSeconds: Float = FADE_OUT_SECONDS) {
        fadingOut = true
        envelopeTarget = 0f
        val samples = (durationSeconds.coerceAtLeast(0.01f) * safeSampleRate).roundToInt().coerceAtLeast(1)
        envelopeStepPerSample = -(envelope / samples.toFloat()).coerceAtLeast(1e-7f)
    }

    fun setVolume(userVolume: Float) {
        targetGain = mapUserVolumeToGain(userVolume)
    }

    fun switchSound(newSound: WhiteNoiseSound, crossfadeSeconds: Float = CROSSFADE_SECONDS) {
        if (previousVoice != null && crossfadeRemaining > 0) {
            // 正在执行 A->B 交叉淡化时排队最新目标 C，避免直接丢弃当前混合造成波形跳变咔嗒声
            pendingSound = if (newSound == activeSound) null else newSound
            crossfadeDurationSeconds = crossfadeSeconds.coerceAtLeast(0.01f)
            return
        }
        if (newSound == activeSound) {
            pendingSound = null
            return
        }
        beginCrossfadeTo(newSound, crossfadeSeconds)
    }

    private fun beginCrossfadeTo(newSound: WhiteNoiseSound, crossfadeSeconds: Float) {
        previousVoice = activeVoice
        activeSound = newSound
        activeVoice = createVoice(newSound)
        val total = (crossfadeSeconds.coerceAtLeast(0.01f) * safeSampleRate).roundToInt().coerceAtLeast(1)
        crossfadeTotal = total
        crossfadeRemaining = total
    }

    /** 填充 16-bit 单声道 PCM 缓冲区；返回本次写入后是否已完成渐出静音。 */
    fun renderPcm16(out: ShortArray, count: Int = out.size): Boolean {
        val n = count.coerceIn(0, out.size)
        for (i in 0 until n) {
            val s = nextNormalizedSample()
            val scaled = (s * 32767f).roundToInt().coerceIn(-32767, 32767)
            out[i] = scaled.toShort()
        }
        return isFadeOutCompleted
    }

    internal fun nextNormalizedSample(): Float {
        // 1. 音色采样（支持 0.4s 等功率交叉淡化，避免切换音色产生突变咔嗒声）
        val raw = if (previousVoice != null && crossfadeRemaining > 0 && crossfadeTotal > 0) {
            val progress = 1f - (crossfadeRemaining.toFloat() / crossfadeTotal.toFloat())
            val angle = (progress.coerceIn(0f, 1f) * (PI / 2.0)).toFloat()
            val oldGain = cos(angle)
            val newGain = sin(angle)
            val mixed = previousVoice!!.nextSample() * oldGain + activeVoice.nextSample() * newGain
            crossfadeRemaining -= 1
            if (crossfadeRemaining <= 0) {
                previousVoice = null
                val queued = pendingSound
                if (queued != null && queued != activeSound) {
                    pendingSound = null
                    beginCrossfadeTo(queued, crossfadeDurationSeconds)
                } else {
                    pendingSound = null
                }
            }
            mixed
        } else {
            activeVoice.nextSample()
        }

        // 2. 平滑音量与渐入/渐出包络
        smoothedGain += volumeSmoothAlpha * (targetGain - smoothedGain)
        if (envelopeStepPerSample > 0f) {
            envelope = (envelope + envelopeStepPerSample).coerceAtMost(envelopeTarget)
            if (envelope >= envelopeTarget) envelopeStepPerSample = 0f
        } else if (envelopeStepPerSample < 0f) {
            envelope = (envelope + envelopeStepPerSample).coerceAtLeast(envelopeTarget)
            if (envelope <= envelopeTarget) envelopeStepPerSample = 0f
        }

        // 3. 末端 tanh 软限幅与有限值兜底
        val gained = raw * smoothedGain * envelope
        if (!gained.isFinite()) return 0f
        val limited = (tanh(gained * 1.15f) / 1.15f)
        return limited.coerceIn(-0.98f, 0.98f)
    }

    companion object {
        const val DEFAULT_SAMPLE_RATE = 48_000
        const val DEFAULT_VOLUME = 0.45f
        const val MAX_DIGITAL_GAIN = 0.65f
        const val FADE_IN_SECONDS = 1.5f
        const val FADE_OUT_SECONDS = 4.0f
        const val CROSSFADE_SECONDS = 0.4f

        /** 感知对数音量映射：低音量区间调节更细腻，满格仍严格受 MAX_DIGITAL_GAIN 保护。 */
        fun mapUserVolumeToGain(userVolume: Float): Float {
            val clamped = userVolume.coerceIn(0f, 1f)
            if (clamped <= 0.001f) return 0f
            return clamped.toDouble().pow(1.5).toFloat() * MAX_DIGITAL_GAIN
        }
    }
}
