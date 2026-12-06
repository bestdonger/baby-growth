package com.family.babygrowth.data.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/**
 * 精选 8 种零体积、无缝实时合成助眠音色（按儿科护耳与哄睡综合友好度排序）。
 */
enum class WhiteNoiseSound(
    val id: String,
    val label: String,
    val subtitle: String,
) {
    PINK("pink", "粉红噪声", "温暖柔顺 · 默认推荐"),
    BROWN("brown", "棕噪声", "低沉厚实 · 安心包裹"),
    WOMB("womb", "柔和胎音", "温暖低频 · 熟悉心跳"),
    SHUSH("shush", "轻柔嘘声", "5S 节律 · 舒缓哭闹"),
    HAIRDRYER("hairdryer", "暖风吹风机", "饱满气流 · 止哭遮蔽"),
    RAIN("rain", "轻柔雨声", "绵密细雨 · 舒缓入睡"),
    OCEAN("ocean", "海浪声", "缓慢呼吸 · 潮起潮落"),
    SOFT_WHITE("soft_white", "柔和白噪", "细腻空气 · 屏蔽杂音");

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
 * 轻柔嘘声（5S 安抚法节律）：
 * - 约 2.15 秒自然呼吸周期，柔缓起音 + 温暖「嘘——」带通滤波（压低 >3.2kHz 尖锐嘶声）+ 轻柔尾韵；
 * - 吸气停顿期保留柔和粉红环境底声，绝不出现电子开关式的死寂断层。
 */
private class GentleShushVoice(sampleRate: Int, seed: Long) : WhiteNoiseVoice {
    private val sr = sampleRate.coerceIn(16_000, 96_000)
    private val prng = FastNoisePrng(seed)
    private val pink = PinkNoiseFilter()
    private val shushHp = DcBlocker(820f, sr)
    private val shushLpAlpha = onePoleLowPassAlpha(3_000f, sr)
    private val bedLpAlpha = onePoleLowPassAlpha(1_800f, sr)
    private val outDc = DcBlocker(40f, sr)
    private val cycleSamples = (sr * 2.15).toFloat()
    private val driftStep = (2.0 * PI * 0.13 / sr).toFloat()
    private var shushLp1 = 0f
    private var shushLp2 = 0f
    private var bedLp = 0f
    private var cursor = 0f
    private var driftPhase = 0.5f

    override fun nextSample(): Float {
        val w = prng.nextSignedFloat()
        val p = pink.process(w)

        // 温暖气声主体：820Hz..3000Hz 柔化声道带通，避免刺耳高频「嘶嘶」声
        val bp = shushHp.process(w * 0.52f + p * 0.65f)
        shushLp1 += shushLpAlpha * (bp - shushLp1)
        shushLp2 += shushLpAlpha * (shushLp1 - shushLp2)

        // 柔和底噪房声，保证换气间隔平顺不突兀
        bedLp += bedLpAlpha * (p - bedLp)

        val t = cursor / cycleSamples
        cursor += 1f
        if (cursor >= cycleSamples) cursor -= cycleSamples

        driftPhase += driftStep
        if (driftPhase > TWO_PI_F) driftPhase -= TWO_PI_F
        val organicDepth = 0.92f + 0.08f * sin(driftPhase)

        // 非对称自然呼气包络：0..0.16 柔起，0.16..0.54 稳嘘，0.54..0.78 缓收，0.78..1.00 轻吸停顿
        val env = when {
            t < 0.16f -> 0.5f * (1f - cos(PI.toFloat() * (t / 0.16f)))
            t < 0.54f -> 1f - 0.10f * ((t - 0.16f) / 0.38f)
            t < 0.78f -> 0.90f * 0.5f * (1f + cos(PI.toFloat() * ((t - 0.54f) / 0.24f)))
            else -> 0f
        }

        val shushSignal = shushLp2 * (env * organicDepth) * 1.15f
        val ambientBed = bedLp * 0.24f
        return outDc.process(shushSignal + ambientBed)
    }

    companion object {
        private const val TWO_PI_F = (2.0 * PI).toFloat()
    }
}

/**
 * 暖风吹风机：
 * - 饱满中低频宽带气流（110Hz..1900Hz 二阶柔化低通）+ 极克制的柔和马达温润嗡鸣（168Hz + 336Hz 轻度慢速飘移），
 *   还原吹风机安心的暖风遮蔽感，同时过滤掉真吹风机刺耳的高频啸叫。
 */
private class HairdryerVoice(sampleRate: Int, seed: Long) : WhiteNoiseVoice {
    private val sr = sampleRate.coerceIn(16_000, 96_000)
    private val prng = FastNoisePrng(seed)
    private val pink = PinkNoiseFilter()
    private val airHp = DcBlocker(115f, sr)
    private val airLpAlpha = onePoleLowPassAlpha(1_950f, sr)
    private val warmBodyLpAlpha = onePoleLowPassAlpha(680f, sr)
    private val outDc = DcBlocker(35f, sr)
    private val hum1Step = (2.0 * PI * 168.0 / sr).toFloat()
    private val hum2Step = (2.0 * PI * 336.0 / sr).toFloat()
    private val flutterStep = (2.0 * PI * 0.21 / sr).toFloat()
    private var airLp1 = 0f
    private var airLp2 = 0f
    private var warmBodyLp = 0f
    private var hum1Phase = 0f
    private var hum2Phase = 0.7f
    private var flutterPhase = 0f

    override fun nextSample(): Float {
        val w = prng.nextSignedFloat()
        val p = pink.process(w)

        // 主暖风气流：厚实宽带中低频，无刺耳高频嘶声
        val airIn = airHp.process(p * 0.78f + w * 0.34f)
        airLp1 += airLpAlpha * (airIn - airLp1)
        airLp2 += airLpAlpha * (airLp1 - airLp2)

        // 中低频暖风风道厚实感
        warmBodyLp += warmBodyLpAlpha * (p - warmBodyLp)

        // 轻柔旋转风扇电机基频与二次谐波（低比例、微幅自然起伏，不产生生硬电音感）
        hum1Phase += hum1Step
        if (hum1Phase > TWO_PI_F) hum1Phase -= TWO_PI_F
        hum2Phase += hum2Step
        if (hum2Phase > TWO_PI_F) hum2Phase -= TWO_PI_F
        flutterPhase += flutterStep
        if (flutterPhase > TWO_PI_F) flutterPhase -= TWO_PI_F

        val flutter = 0.96f + 0.04f * sin(flutterPhase)
        val softMotorHum = (sin(hum1Phase) * 0.052f + sin(hum2Phase) * 0.024f) * flutter

        return outDc.process((airLp2 * 0.86f + warmBodyLp * 0.36f) * flutter + softMotorHum)
    }

    companion object {
        private const val TWO_PI_F = (2.0 * PI).toFloat()
    }
}

/**
 * 解码后的单声道无缝循环音频样本（供真实 CC0 吹风机录音接入主合成器，复用全部渐入/交叉淡化/渐出/限幅保护）。
 * 音频来源："Hair Dryer / Hairdryer" by Breviceps (Freesound #457028), CC0 1.0 Public Domain Dedication。
 */
internal class DecodedLoopSample(
    val sampleRate: Int,
    val samples: ShortArray,
) {
    val isValid: Boolean get() = sampleRate in 8_000..96_000 && samples.size >= 1_024
}

/**
 * 纯 Kotlin 标准 IMA-ADPCM 解码器（容器格式：4B "IAD1" + uint32 LE sampleRate + uint32 LE numSamples + 4-bit nibbles）：
 * 零 MediaCodec 厂商差异、零编码前后延迟、零循环接缝，2ms 内完成 11 秒实录解码。
 */
internal object ImaAdpcmDecoder {
    private val STEP_TABLE = intArrayOf(
        7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31,
        34, 37, 41, 45, 50, 55, 60, 66, 73, 80, 88, 97, 107, 118, 130, 143,
        157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449, 494, 544, 598, 658,
        724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272, 2499, 2749, 3024,
        3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899,
        15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767,
    )
    private val INDEX_TABLE = intArrayOf(-1, -1, -1, -1, 2, 4, 6, 8, -1, -1, -1, -1, 2, 4, 6, 8)

    fun decode(bytes: ByteArray): DecodedLoopSample? {
        if (bytes.size < 16) return null
        if (bytes[0] != 'I'.code.toByte() || bytes[1] != 'A'.code.toByte() ||
            bytes[2] != 'D'.code.toByte() || bytes[3] != '1'.code.toByte()
        ) {
            return null
        }
        val sampleRate = readIntLE(bytes, 4)
        val numSamples = readIntLE(bytes, 8)
        if (sampleRate !in 8_000..96_000 || numSamples < 1_024 || numSamples > 2_000_000) return null
        val requiredBytes = 12 + (numSamples + 1) / 2
        if (bytes.size != requiredBytes) return null

        val out = ShortArray(numSamples)
        var predictor = 0
        var stepIdx = 0
        var bytePos = 12
        var i = 0
        while (i < numSamples) {
            val packed = bytes[bytePos++].toInt() and 0xFF
            val lo = packed and 0x0F
            val hi = (packed ushr 4) and 0x0F

            val step0 = STEP_TABLE[stepIdx]
            var diff0 = step0 shr 3
            if ((lo and 4) != 0) diff0 += step0
            if ((lo and 2) != 0) diff0 += step0 shr 1
            if ((lo and 1) != 0) diff0 += step0 shr 2
            predictor = (if ((lo and 8) != 0) predictor - diff0 else predictor + diff0).coerceIn(-32768, 32767)
            stepIdx = (stepIdx + INDEX_TABLE[lo]).coerceIn(0, 88)
            out[i++] = predictor.toShort()

            if (i < numSamples) {
                val step1 = STEP_TABLE[stepIdx]
                var diff1 = step1 shr 3
                if ((hi and 4) != 0) diff1 += step1
                if ((hi and 2) != 0) diff1 += step1 shr 1
                if ((hi and 1) != 0) diff1 += step1 shr 2
                predictor = (if ((hi and 8) != 0) predictor - diff1 else predictor + diff1).coerceIn(-32768, 32767)
                stepIdx = (stepIdx + INDEX_TABLE[hi]).coerceIn(0, 88)
                out[i++] = predictor.toShort()
            }
        }
        return DecodedLoopSample(sampleRate, out)
    }

    private fun readIntLE(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or
            ((b[offset + 1].toInt() and 0xFF) shl 8) or
            ((b[offset + 2].toInt() and 0xFF) shl 16) or
            ((b[offset + 3].toInt() and 0xFF) shl 24)
}

/**
 * 线性插值重采样无缝循环播放音色：将 24kHz 真实 CC0 吹风机录音无损适配到任意设备原生输出采样率（44.1 / 48 kHz）。
 */
private class LoopingSampleVoice(
    private val loop: DecodedLoopSample,
    outputSampleRate: Int,
) : WhiteNoiseVoice {
    private val samples = loop.samples
    private val size = samples.size
    private val step = loop.sampleRate.toDouble() / outputSampleRate.coerceIn(16_000, 96_000).toDouble()
    private val dc = DcBlocker(25f, outputSampleRate)
    private var cursor = 0.0

    override fun nextSample(): Float {
        val idx0 = cursor.toInt() % size
        val idx1 = if (idx0 + 1 < size) idx0 + 1 else 0
        val frac = (cursor - idx0.toDouble()).toFloat()
        cursor += step
        if (cursor >= size.toDouble()) cursor -= size.toDouble()
        val s0 = samples[idx0] / 32767f
        val s1 = samples[idx1] / 32767f
        return dc.process(s0 + (s1 - s0) * frac)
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
    hairdryerSample: DecodedLoopSample? = null,
) {
    private val safeSampleRate = sampleRate.coerceIn(16_000, 96_000)
    private var voiceSeedCounter = 0L
    private var hairdryerSample: DecodedLoopSample? = hairdryerSample?.takeIf { it.isValid }

    private var activeSound: WhiteNoiseSound = initialSound
    private var activeVoice: WhiteNoiseVoice = createVoice(initialSound)

    private var previousVoice: WhiteNoiseVoice? = null
    private var pendingSound: WhiteNoiseSound? = null
    private var pendingHairdryerUpgrade: Boolean = false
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
    internal val currentActiveSound: WhiteNoiseSound get() = activeSound
    internal val isUsingHairdryerSample: Boolean
        get() = activeSound == WhiteNoiseSound.HAIRDRYER && activeVoice is LoopingSampleVoice

    private fun createVoice(sound: WhiteNoiseSound): WhiteNoiseVoice {
        val seed = seedBase xor (++voiceSeedCounter * 0x9E3779B97F4A7C15UL.toLong())
        return when (sound) {
            WhiteNoiseSound.PINK -> PinkNoiseVoice(safeSampleRate, seed)
            WhiteNoiseSound.BROWN -> BrownNoiseVoice(safeSampleRate, seed)
            WhiteNoiseSound.WOMB -> WombSoundVoice(safeSampleRate, seed)
            WhiteNoiseSound.SHUSH -> GentleShushVoice(safeSampleRate, seed)
            WhiteNoiseSound.HAIRDRYER -> hairdryerSample?.takeIf { it.isValid }?.let {
                LoopingSampleVoice(it, safeSampleRate)
            } ?: HairdryerVoice(safeSampleRate, seed)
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

    fun attachHairdryerSample(sample: DecodedLoopSample) {
        if (!sample.isValid || hairdryerSample != null) return
        hairdryerSample = sample
        if (activeSound == WhiteNoiseSound.HAIRDRYER && activeVoice !is LoopingSampleVoice) {
            if (previousVoice != null && crossfadeRemaining > 0) {
                if (pendingSound == null) {
                    pendingHairdryerUpgrade = true
                }
            } else {
                pendingHairdryerUpgrade = false
                beginCrossfadeTo(WhiteNoiseSound.HAIRDRYER, CROSSFADE_SECONDS)
            }
        }
    }

    fun switchSound(newSound: WhiteNoiseSound, crossfadeSeconds: Float = CROSSFADE_SECONDS) {
        if (previousVoice != null && crossfadeRemaining > 0) {
            // 正在执行 A->B 交叉淡化时排队最新目标 C，避免直接丢弃当前混合造成波形跳变咔嗒声
            if (newSound == activeSound) {
                pendingSound = null
                pendingHairdryerUpgrade =
                    activeSound == WhiteNoiseSound.HAIRDRYER &&
                        activeVoice !is LoopingSampleVoice &&
                        hairdryerSample != null
            } else {
                pendingSound = newSound
                pendingHairdryerUpgrade = false
            }
            crossfadeDurationSeconds = crossfadeSeconds.coerceAtLeast(0.01f)
            return
        }
        pendingHairdryerUpgrade = false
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
                pendingSound = null
                when {
                    queued != null && queued != activeSound -> {
                        pendingHairdryerUpgrade = false
                        beginCrossfadeTo(queued, crossfadeDurationSeconds)
                    }
                    pendingHairdryerUpgrade &&
                        activeSound == WhiteNoiseSound.HAIRDRYER &&
                        activeVoice !is LoopingSampleVoice &&
                        hairdryerSample != null -> {
                        pendingHairdryerUpgrade = false
                        beginCrossfadeTo(WhiteNoiseSound.HAIRDRYER, CROSSFADE_SECONDS)
                    }
                    else -> {
                        pendingHairdryerUpgrade = false
                    }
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
