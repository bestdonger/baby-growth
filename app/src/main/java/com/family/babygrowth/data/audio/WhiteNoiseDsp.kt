package com.family.babygrowth.data.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/**
 * 精选 8 种 100% 纯实时 DSP 无缝合成助眠音色（零音频体积、无限不循环，已针对手机外放频响与切换等响度调优）。
 */
enum class WhiteNoiseSound(
    val id: String,
    val label: String,
    val subtitle: String,
) {
    PINK("pink", "粉红噪声", "温暖平稳 · 默认推荐"),
    BROWN("brown", "棕噪声", "低沉厚实 · 偏暗柔和"),
    WOMB("womb", "柔和胎音", "温暖低频 · 轻柔心跳"),
    SHUSH("shush", "轻柔嘘声", "轻缓气声 · 柔和节律"),
    HAIRDRYER("hairdryer", "吹风机", "饱满气流 · 平稳遮蔽"),
    RAIN("rain", "轻柔雨声", "绵密细雨 · 轻柔持续"),
    OCEAN("ocean", "海浪声", "缓慢呼吸 · 平缓潮声"),
    SOFT_WHITE("soft_white", "柔和白噪", "细腻明亮 · 遮蔽杂音");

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

/**
 * 标准二阶双二次滤波器（RBJ Direct Form II Transposed）：
 * 零堆分配、全采样率数值稳定，用于护耳高频滚降与风道/声道共振塑形。
 */
private class BiquadFilter(
    private val b0: Float,
    private val b1: Float,
    private val b2: Float,
    private val a1: Float,
    private val a2: Float,
) {
    private var z1 = 0f
    private var z2 = 0f

    fun process(x: Float): Float {
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        return y
    }

    companion object {
        fun lowPass(cutoffHz: Float, q: Float = 0.7071f, sampleRate: Int): BiquadFilter {
            val sr = sampleRate.coerceIn(16_000, 96_000).toDouble()
            val fc = cutoffHz.toDouble().coerceIn(20.0, sr * 0.42)
            val w0 = 2.0 * PI * fc / sr
            val cosW = cos(w0)
            val alpha = sin(w0) / (2.0 * q.toDouble().coerceIn(0.3, 6.0))
            val a0 = 1.0 + alpha
            val b0 = ((1.0 - cosW) * 0.5) / a0
            val b1 = (1.0 - cosW) / a0
            val b2 = b0
            val a1 = (-2.0 * cosW) / a0
            val a2 = (1.0 - alpha) / a0
            return BiquadFilter(b0.toFloat(), b1.toFloat(), b2.toFloat(), a1.toFloat(), a2.toFloat())
        }

        /** 恒定 0 dB 峰值增益带通滤波器，用于风道/声道宽共振塑形。 */
        fun bandPass(centerHz: Float, q: Float, sampleRate: Int): BiquadFilter {
            val sr = sampleRate.coerceIn(16_000, 96_000).toDouble()
            val fc = centerHz.toDouble().coerceIn(40.0, sr * 0.42)
            val w0 = 2.0 * PI * fc / sr
            val cosW = cos(w0)
            val alpha = sin(w0) / (2.0 * q.toDouble().coerceIn(0.3, 6.0))
            val a0 = 1.0 + alpha
            val b0 = alpha / a0
            val b2 = -alpha / a0
            val a1 = (-2.0 * cosW) / a0
            val a2 = (1.0 - alpha) / a0
            return BiquadFilter(b0.toFloat(), 0f, b2.toFloat(), a1.toFloat(), a2.toFloat())
        }
    }
}

/** Paul Kellet 7 阶 1/f 粉红噪声滤波器，按采样率缩放极点衰减系数，44.1kHz 保持原值，48k/96k 滚降一致。 */
private class PinkNoiseFilter(sampleRate: Int = 44_100) {
    private val ratio = 44_100.0 / sampleRate.coerceIn(16_000, 96_000).toDouble()
    private val c0 = if (sampleRate == 44_100) 0.99886f else Math.pow(0.99886, ratio).toFloat()
    private val c1 = if (sampleRate == 44_100) 0.99332f else Math.pow(0.99332, ratio).toFloat()
    private val c2 = if (sampleRate == 44_100) 0.96900f else Math.pow(0.96900, ratio).toFloat()
    private val c3 = if (sampleRate == 44_100) 0.86650f else Math.pow(0.86650, ratio).toFloat()
    private val c4 = if (sampleRate == 44_100) 0.55000f else Math.pow(0.55000, ratio).toFloat()
    private val gScale = Math.sqrt(ratio).toFloat()

    private var b0 = 0f
    private var b1 = 0f
    private var b2 = 0f
    private var b3 = 0f
    private var b4 = 0f
    private var b5 = 0f
    private var b6 = 0f

    fun process(white: Float): Float {
        b0 = c0 * b0 + white * (0.0555179f * gScale)
        b1 = c1 * b1 + white * (0.0750759f * gScale)
        b2 = c2 * b2 + white * (0.1538520f * gScale)
        b3 = c3 * b3 + white * (0.3104856f * gScale)
        b4 = c4 * b4 + white * (0.5329522f * gScale)
        b5 = -0.7616f * b5 - white * 0.0168980f
        val pink = b0 + b1 + b2 + b3 + b4 + b5 + b6 + white * 0.5362f
        b6 = white * 0.115926f
        return pink * 0.125f
    }
}

/** 粉红噪声：4.2 kHz 二阶 Butterworth 柔和滚降，削弱手机扬声器 4 kHz 以上尖锐嘶感。 */
private class PinkNoiseVoice(sampleRate: Int, seed: Long) : WhiteNoiseVoice {
    private val prng = FastNoisePrng(seed)
    private val pink = PinkNoiseFilter(sampleRate)
    private val lpf = BiquadFilter.lowPass(4_200f, 0.7071f, sampleRate)
    private val dc = DcBlocker(25f, sampleRate)

    override fun nextSample(): Float {
        val raw = pink.process(prng.nextSignedFloat())
        return dc.process(lpf.process(raw)) * 0.96f
    }
}

/** 棕噪声：保留温暖低沉底声，并补充适量 300–800 Hz 宽带纹理以适配手机小扬声器外放。 */
private class BrownNoiseVoice(sampleRate: Int, seed: Long) : WhiteNoiseVoice {
    private val sr = sampleRate.coerceIn(16_000, 96_000)
    private val prng = FastNoisePrng(seed)
    private val pink = PinkNoiseFilter(sr)
    private val leak = onePoleHighPassCoeff(32f, sr)
    private val step = (0.048 * (44_100.0 / sr)).toFloat()
    private val lpf = BiquadFilter.lowPass(1_050f, 0.7071f, sr)
    private val warmTextureBp = BiquadFilter.bandPass(480f, 0.85f, sr)
    private val dc = DcBlocker(60f, sr)
    private var integrated = 0f

    override fun nextSample(): Float {
        val w = prng.nextSignedFloat()
        integrated = (integrated * leak + w * step).coerceIn(-1.5f, 1.5f)
        val deepBed = lpf.process(integrated)
        val lowMidWarmth = warmTextureBp.process(pink.process(w))
        return dc.process(deepBed * 0.84f + lowMidWarmth * 0.88f) * 1.18f
    }
}

/** 柔和白噪：四阶 3.4 kHz 柔和低通，保留偏亮的环境遮蔽能力同时大幅收紧 >4 kHz 刺耳能量。 */
private class SoftWhiteNoiseVoice(sampleRate: Int, seed: Long) : WhiteNoiseVoice {
    private val prng = FastNoisePrng(seed)
    private val lpf1 = BiquadFilter.lowPass(3_400f, 0.7071f, sampleRate)
    private val lpf2 = BiquadFilter.lowPass(3_400f, 0.7071f, sampleRate)
    private val dc = DcBlocker(90f, sampleRate)

    override fun nextSample(): Float {
        val w = prng.nextSignedFloat() * 0.56f
        return dc.process(lpf2.process(lpf1.process(w)))
    }
}

/** 轻柔雨声：柔和粉噪雨幕 + 带柔起音缓冲的细密雨滴纹理，避免细碎静电颗粒感。 */
private class GentleRainVoice(sampleRate: Int, seed: Long) : WhiteNoiseVoice {
    private val sr = sampleRate.coerceIn(16_000, 96_000)
    private val prng = FastNoisePrng(seed)
    private val pink = PinkNoiseFilter(sr)
    private val bedLpf = BiquadFilter.lowPass(3_300f, 0.7071f, sr)
    private val bedDc = DcBlocker(160f, sr)
    private val dropBp = BiquadFilter.bandPass(1_850f, 1.2f, sr)
    private val dropTriggerProb = (14.0 / sr).toFloat()
    private val dropAttackAlpha = onePoleLowPassAlpha(180f, sr)
    private val dropDecay = exp(-1.0 / (0.024 * sr)).toFloat()
    private val shimmerStep = (2.0 * PI * 0.14 / sr).toFloat()
    private var dropRawEnv = 0f
    private var dropSmoothEnv = 0f
    private var shimmerPhase = 0f

    override fun nextSample(): Float {
        val w = prng.nextSignedFloat()
        val bed = bedDc.process(bedLpf.process(pink.process(w)))

        // 柔起音细雨滴：经一阶包络平滑，杜绝 0 采样突变毛刺
        if (prng.nextUnitFloat() < dropTriggerProb) {
            dropRawEnv = (dropRawEnv + 0.045f + prng.nextUnitFloat() * 0.045f).coerceAtMost(0.11f)
        }
        dropRawEnv *= dropDecay
        dropSmoothEnv += dropAttackAlpha * (dropRawEnv - dropSmoothEnv)
        val drop = dropBp.process(prng.nextSignedFloat() * dropSmoothEnv)

        shimmerPhase += shimmerStep
        if (shimmerPhase > TWO_PI_F) shimmerPhase -= TWO_PI_F
        val subtleSwell = 0.94f + 0.06f * sin(shimmerPhase)

        return (bed * 1.08f * subtleSwell + drop * 0.72f)
    }

    companion object {
        private const val TWO_PI_F = (2.0 * PI).toFloat()
    }
}

/** 海浪声：收敛增益与低通摆幅，保持 3.5–4.5 dB 温和呼吸潮声，避免低谷断层与浪峰突涌。 */
private class OceanWavesVoice(sampleRate: Int, seed: Long) : WhiteNoiseVoice {
    private val sr = sampleRate.coerceIn(16_000, 96_000)
    private val prng = FastNoisePrng(seed)
    private val pink = PinkNoiseFilter(sr)
    private val dc = DcBlocker(45f, sr)
    private val lfo1Step = (2.0 * PI * 0.082 / sr).toFloat() // ~12.2s 主潮周期
    private val lfo2Step = (2.0 * PI * 0.035 / sr).toFloat() // ~28.5s 非谐波起伏
    private var lfo1Phase = 0.6f
    private var lfo2Phase = 1.9f
    private var lp1 = 0f
    private var lp2 = 0f

    override fun nextSample(): Float {
        lfo1Phase += lfo1Step
        if (lfo1Phase > TWO_PI_F) lfo1Phase -= TWO_PI_F
        lfo2Phase += lfo2Step
        if (lfo2Phase > TWO_PI_F) lfo2Phase -= TWO_PI_F

        val wave = (0.5f + 0.36f * sin(lfo1Phase) + 0.14f * sin(lfo2Phase)).coerceIn(0f, 1f)
        val cutoffHz = 1_020f + wave * 920f
        val alpha = (2.0f * PI.toFloat() * cutoffHz / (sr.toFloat() + 2.0f * PI.toFloat() * cutoffHz)).coerceIn(0.02f, 0.55f)
        val gain = 0.72f + 0.28f * wave

        val raw = pink.process(prng.nextSignedFloat())
        lp1 += alpha * (raw - lp1)
        lp2 += alpha * (lp1 - lp2)
        return dc.process(lp2) * gain * 1.68f
    }

    companion object {
        private const val TWO_PI_F = (2.0 * PI).toFloat()
    }
}

/**
 * 柔和胎音：
 * - 温暖低频包裹声底（580 Hz 二阶低通 + 中低频血流纹理，兼顾手机小扬声器可听度）；
 * - 采用 260 Hz / 430 Hz 柔和带限噪声双拍模拟闷沉心跳（~68 BPM + 微幅自然节律漂移），替代手机播不出的纯低频正弦波。
 */
private class WombSoundVoice(sampleRate: Int, seed: Long) : WhiteNoiseVoice {
    private val sr = sampleRate.coerceIn(16_000, 96_000)
    private val prng = FastNoisePrng(seed)
    private val pink = PinkNoiseFilter(sr)
    private val leak = onePoleHighPassCoeff(30f, sr)
    private val step = (0.044 * (44_100.0 / sr)).toFloat()
    private val bedLpf = BiquadFilter.lowPass(580f, 0.7071f, sr)
    private val bedMidBp = BiquadFilter.bandPass(440f, 0.85f, sr)
    private val heartLowBp = BiquadFilter.bandPass(260f, 1.35f, sr)
    private val heartUpperBp = BiquadFilter.bandPass(430f, 1.45f, sr)
    private val dc = DcBlocker(55f, sr)
    private val baseBeatPeriod = (sr * 60.0 / 68.0).toFloat()
    private val hrvStep = (2.0 * PI * 0.11 / sr).toFloat()
    private var brown = 0f
    private var beatPhase = 0f // [0, 1)
    private var hrvPhase = 0.4f

    override fun nextSample(): Float {
        val w = prng.nextSignedFloat()
        val p = pink.process(w)
        brown = (brown * leak + w * step).coerceIn(-1.5f, 1.5f)
        val bed = bedLpf.process(brown * 0.50f + p * 0.62f) + bedMidBp.process(p) * 0.88f

        hrvPhase += hrvStep
        if (hrvPhase > TWO_PI_F) hrvPhase -= TWO_PI_F
        val currentPeriod = baseBeatPeriod * (1f + 0.025f * sin(hrvPhase))
        val norm = beatPhase
        beatPhase += 1f / currentPeriod
        if (beatPhase >= 1f) beatPhase -= 1f

        val s1 = raisedCosinePulse(norm, start = 0.00f, width = 0.14f)
        val s2 = raisedCosinePulse(norm, start = 0.27f, width = 0.12f) * 0.58f
        val pulse = (s1 + s2).coerceIn(0f, 1f)

        val heartNoise = prng.nextSignedFloat() * pulse
        val softHeart = heartLowBp.process(heartNoise) * 0.72f + heartUpperBp.process(heartNoise) * 0.48f

        val modulatedBed = bed * (0.89f + 0.16f * pulse)
        return dc.process(modulatedBed * 1.24f + softHeart)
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
 * 轻柔嘘声：
 * - 双声道宽共振（1.6 kHz + 2.55 kHz）还原柔和「嘘——」气声，3.2 kHz 二阶滚降去掉刺耳嘶声；
 * - 呼吸周期带缓慢非周期微漂移（约 2.08–2.42 秒），同时抬高温暖环境底声收敛峰谷差，告别机械气泵感。
 */
private class GentleShushVoice(sampleRate: Int, seed: Long) : WhiteNoiseVoice {
    private val sr = sampleRate.coerceIn(16_000, 96_000)
    private val prng = FastNoisePrng(seed)
    private val pink = PinkNoiseFilter(sr)
    private val formant1 = BiquadFilter.bandPass(1_580f, 1.05f, sr)
    private val formant2 = BiquadFilter.bandPass(2_480f, 1.35f, sr)
    private val shushLpf = BiquadFilter.lowPass(3_200f, 0.7071f, sr)
    private val bedLpf = BiquadFilter.lowPass(1_800f, 0.7071f, sr)
    private val outDc = DcBlocker(45f, sr)
    private val baseCycleSamples = (sr * 2.25).toFloat()
    private val rateDriftStep = (2.0 * PI * 0.067 / sr).toFloat()
    private val depthDriftStep = (2.0 * PI * 0.13 / sr).toFloat()
    private var cyclePhase = 0f // [0, 1)
    private var rateDriftPhase = 1.1f
    private var depthDriftPhase = 0.5f

    override fun nextSample(): Float {
        val w = prng.nextSignedFloat()
        val p = pink.process(w)

        val breathSrc = p * 0.74f + w * 0.30f
        val shushTone = shushLpf.process(formant1.process(breathSrc) * 0.88f + formant2.process(breathSrc) * 0.38f)
        val ambientBed = bedLpf.process(p)

        rateDriftPhase += rateDriftStep
        if (rateDriftPhase > TWO_PI_F) rateDriftPhase -= TWO_PI_F
        depthDriftPhase += depthDriftStep
        if (depthDriftPhase > TWO_PI_F) depthDriftPhase -= TWO_PI_F

        val currentCycle = baseCycleSamples * (1f + 0.075f * sin(rateDriftPhase))
        val t = cyclePhase
        cyclePhase += 1f / currentCycle
        if (cyclePhase >= 1f) cyclePhase -= 1f

        val organicDepth = 0.90f + 0.10f * sin(depthDriftPhase)
        val env = when {
            t < 0.18f -> 0.5f * (1f - cos(PI.toFloat() * (t / 0.18f)))
            t < 0.56f -> 1f - 0.12f * ((t - 0.18f) / 0.38f)
            t < 0.82f -> 0.88f * 0.5f * (1f + cos(PI.toFloat() * ((t - 0.56f) / 0.26f)))
            else -> 0f
        }

        val shushSignal = shushTone * (env * organicDepth) * 1.24f
        val warmBed = ambientBed * 0.68f
        return outDc.process(shushSignal + warmBed)
    }

    companion object {
        private const val TWO_PI_F = (2.0 * PI).toFloat()
    }
}

/**
 * 吹风机（100% 实时宽带湍流合成，无生硬正弦电机音）：
 * - 参考真实吹风机能量分布（500–1500 Hz 主风道 + 2–3 kHz 轻柔气流感，>4 kHz 严格滚降）；
 * - 以两处有阻尼风道宽共振（820 Hz、1.38 kHz）+ 克制气流层 + 极浅非周期湍流微调幅还原柔和真实的持续风声。
 */
private class HairdryerVoice(sampleRate: Int, seed: Long) : WhiteNoiseVoice {
    private val sr = sampleRate.coerceIn(16_000, 96_000)
    private val prng = FastNoisePrng(seed)
    private val pink = PinkNoiseFilter(sr)
    private val airHp = DcBlocker(120f, sr)
    private val mainLpf = BiquadFilter.lowPass(2_900f, 0.7071f, sr)
    private val ductLowBp = BiquadFilter.bandPass(820f, 1.55f, sr)
    private val ductMidBp = BiquadFilter.bandPass(1_380f, 1.90f, sr)
    private val breezeBp = BiquadFilter.bandPass(2_350f, 1.25f, sr)
    private val outLpf = BiquadFilter.lowPass(3_200f, 0.7071f, sr)
    private val outDc = DcBlocker(40f, sr)
    private val flutter1Step = (2.0 * PI * 0.19 / sr).toFloat()
    private val flutter2Step = (2.0 * PI * 0.53 / sr).toFloat()
    private var flutter1Phase = 0.3f
    private var flutter2Phase = 1.7f

    override fun nextSample(): Float {
        val w = prng.nextSignedFloat()
        val p = pink.process(w)
        val airflow = airHp.process(p * 0.80f + w * 0.36f)

        val coreAir = mainLpf.process(airflow)
        val ductLow = ductLowBp.process(coreAir)
        val ductMid = ductMidBp.process(coreAir)
        val nozzleBreeze = breezeBp.process(coreAir)

        flutter1Phase += flutter1Step
        if (flutter1Phase > TWO_PI_F) flutter1Phase -= TWO_PI_F
        flutter2Phase += flutter2Step
        if (flutter2Phase > TWO_PI_F) flutter2Phase -= TWO_PI_F

        val modBody = 0.975f + 0.025f * sin(flutter1Phase)
        val modDuct = 0.975f + 0.025f * sin(flutter2Phase)

        val mixed = (coreAir * 0.50f + nozzleBreeze * 0.24f) * modBody +
            (ductLow * 0.50f + ductMid * 0.34f) * modDuct
        return outDc.process(outLpf.process(mixed)) * 0.92f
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
            WhiteNoiseSound.WOMB -> WombSoundVoice(safeSampleRate, seed)
            WhiteNoiseSound.SHUSH -> GentleShushVoice(safeSampleRate, seed)
            WhiteNoiseSound.HAIRDRYER -> HairdryerVoice(safeSampleRate, seed)
            WhiteNoiseSound.RAIN -> GentleRainVoice(safeSampleRate, seed)
            WhiteNoiseSound.OCEAN -> OceanWavesVoice(safeSampleRate, seed)
            WhiteNoiseSound.SOFT_WHITE -> SoftWhiteNoiseVoice(safeSampleRate, seed)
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
        const val CROSSFADE_SECONDS = 0.40f

        /**
         * 知觉非线性音量映射：低音量段更细腻可控（方便微调至轻柔背景音），满格仍受 MAX_DIGITAL_GAIN 保护。
         */
        fun mapUserVolumeToGain(userVolume: Float): Float {
            val v = userVolume.coerceIn(0f, 1f)
            if (v <= 0.001f) return 0f
            return (v.toDouble().pow(1.65) * MAX_DIGITAL_GAIN).toFloat()
        }
    }
}
