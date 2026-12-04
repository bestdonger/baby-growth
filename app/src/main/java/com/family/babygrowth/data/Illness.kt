package com.family.babygrowth.data

import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.MedicalRecord
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

/** 体温测量部位（客观记录，不做医疗诊断） */
object MeasureSite {
    const val EAR = "EAR"
    const val FOREHEAD = "FOREHEAD"
    const val AXILLARY = "AXILLARY"
    const val RECTAL = "RECTAL"

    val ALL = listOf(EAR, FOREHEAD, AXILLARY, RECTAL)

    fun normalize(raw: String?): String? = when (raw?.trim()?.uppercase()) {
        EAR -> EAR
        FOREHEAD -> FOREHEAD
        AXILLARY -> AXILLARY
        RECTAL -> RECTAL
        else -> null
    }

    fun label(site: String?): String = when (normalize(site)) {
        EAR -> "耳温"
        FOREHEAD -> "额温"
        AXILLARY -> "腋温"
        RECTAL -> "肛温"
        else -> ""
    }
}

/** 生病/发烧常用快捷标签（均仅忠实记录家长观察与实际操作，不自动推算药量） */
object IllnessPreset {
    val COMMON_MEDS = listOf(
        "布洛芬",
        "对乙酰氨基酚",
        "生理盐水洗鼻",
        "口服补液盐",
        "蒙脱石散",
        "西替利嗪",
    )

    val COMMON_SYMPTOMS = listOf(
        "精神尚可",
        "嗜睡烦躁",
        "咳嗽",
        "流涕鼻塞",
        "呕吐",
        "腹泻",
        "皮疹",
        "食欲下降",
        "畏寒手脚凉",
    )

    const val FEVER_THRESHOLD_C = 37.5
    const val HIGH_FEVER_REF_C = 38.5
    const val MIN_VALID_TEMP_C = 34.0
    const val MAX_VALID_TEMP_C = 43.0
}

/**
 * 结构化生病/发烧事件详情，挂在 MedicalRecord.illnessDetails 上：
 * - 旧版 v3.5–v3.8 手机忽略该 JSON 字段并完整保留 MedicalRecord 文字行；
 * - v3.9+ 端独立按 revisedAt 合并该结构，旧端 null 永不覆盖新端已知结构。
 */
@Serializable
data class IllnessDetails(
    val eventTime: Long,
    val tempC: Double? = null,
    val measureSite: String? = null,
    val medName: String? = null,
    val medDose: String? = null,
    val symptoms: List<String> = emptyList(),
    val revisedAt: Long = 0L,
    val recordedBySyncId: String? = null,
    val recordedBySnapshot: String = "",
    val medRecordedBySyncId: String? = null,
    val medRecordedBySnapshot: String = "",
    val hasMedAttribution: Boolean = false,
) {
    fun hasAnyData(): Boolean =
        tempC != null || !medName.isNullOrBlank() || symptoms.isNotEmpty()
}

object IllnessCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    fun sanitizeTemp(raw: Double?): Double? {
        if (raw == null || !raw.isFinite()) return null
        val rounded = (raw * 10.0).roundToInt() / 10.0
        return rounded.takeIf { it in IllnessPreset.MIN_VALID_TEMP_C..IllnessPreset.MAX_VALID_TEMP_C }
    }

    fun parseTempInput(raw: String): Double? {
        val cleaned = raw.trim().replace('，', '.').replace(',', '.')
        if (cleaned.isEmpty()) return null
        return sanitizeTemp(cleaned.toDoubleOrNull())
    }

    fun sanitize(details: IllnessDetails): IllnessDetails {
        val cleanTemp = sanitizeTemp(details.tempC)
        val cleanSite = if (cleanTemp != null) MeasureSite.normalize(details.measureSite) else null
        val cleanMedName = details.medName?.trim()?.take(40)?.ifEmpty { null }
        val cleanMedDose = if (cleanMedName != null) details.medDose?.trim()?.take(32)?.ifEmpty { null } else null
        val cleanSymptoms = details.symptoms
            .map { it.trim().take(20) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(12)
        return IllnessDetails(
            eventTime = details.eventTime,
            tempC = cleanTemp,
            measureSite = cleanSite,
            medName = cleanMedName,
            medDose = cleanMedDose,
            symptoms = cleanSymptoms,
            revisedAt = details.revisedAt.coerceAtLeast(0L),
            recordedBySyncId = details.recordedBySyncId?.trim()?.ifEmpty { null },
            recordedBySnapshot = details.recordedBySnapshot.trim().take(24),
            medRecordedBySyncId = if (cleanMedName != null) details.medRecordedBySyncId?.trim()?.ifEmpty { null } else null,
            medRecordedBySnapshot = if (cleanMedName != null) details.medRecordedBySnapshot.trim().take(24) else "",
            hasMedAttribution = cleanMedName != null && details.hasMedAttribution,
        )
    }

    fun encodeToJson(value: IllnessDetails?): String? {
        if (value == null) return null
        val clean = sanitize(value)
        if (!clean.hasAnyData() && clean.revisedAt <= 0L) return null
        return json.encodeToString(clean)
    }

    fun decodeFromJson(raw: String?): IllnessDetails? {
        if (raw.isNullOrBlank()) return null
        return runCatching { sanitize(json.decodeFromString<IllnessDetails>(raw)) }.getOrNull()
    }

    fun canonicalSignature(value: IllnessDetails?): String {
        if (value == null) return ""
        val c = sanitize(value)
        // 使用规范 JSON（含转义），彻底杜绝 medName/medDose 含分隔符时的哈希碰撞，且与设备 Locale 无关
        return json.encodeToString(c)
    }
}

data class TempPoint(
    val recordId: Long,
    val timeMillis: Long,
    val tempC: Double,
    val measureSite: String?,
)

data class MedPoint(
    val recordId: Long,
    val timeMillis: Long,
    val medName: String,
    val medDose: String?,
)

/** 首页 24 小时生病/用药交接条摘要（健康期返回 null，不打扰首页） */
data class IllnessHandoverSummary(
    val latestTempC: Double?,
    val latestTempAt: Long?,
    val latestTempSite: String?,
    val latestMedName: String?,
    val latestMedDose: String?,
    val latestMedAt: Long?,
    val eventCount24h: Int,
    val latestTempRecordedBy: String = "",
    val latestMedRecordedBy: String = "",
) {
    fun elapsedMedMinutes(nowMillis: Long): Long? {
        val medAt = latestMedAt ?: return null
        return ((nowMillis - medAt) / 60_000L).coerceAtLeast(0L)
    }

    fun elapsedTempMinutes(nowMillis: Long): Long? {
        val tAt = latestTempAt ?: return null
        return ((nowMillis - tAt) / 60_000L).coerceAtLeast(0L)
    }
}

object IllnessHelper {
    const val HANDOVER_WINDOW_MS = 24L * 3_600_000L

    fun isIllnessRecord(record: MedicalRecord): Boolean =
        record.kind == MedicalRecord.ILLNESS || record.illnessDetails != null

    fun effectiveEventTime(record: MedicalRecord, zone: ZoneId = ZoneId.systemDefault()): Long {
        val details = record.illnessDetails
        if (details != null && details.eventTime > 0L) return details.eventTime
        return java.time.LocalDate.ofEpochDay(record.day).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    }

    /** 为旧版手机生成清晰可读的标题，确保旧版也能直接读懂体温与用药 */
    fun buildLegacyReadableTitle(details: IllnessDetails): String {
        val clean = IllnessCodec.sanitize(details)
        val parts = mutableListOf<String>()
        if (clean.tempC != null) {
            val site = MeasureSite.label(clean.measureSite)
            val siteSuffix = if (site.isNotEmpty()) "（$site）" else ""
            parts.add("体温 ${String.format(Locale.US, "%.1f", clean.tempC)}℃$siteSuffix")
        }
        if (!clean.medName.isNullOrBlank()) {
            val dose = clean.medDose?.let { " $it" } ?: ""
            parts.add("用药 ${clean.medName}$dose")
        }
        if (parts.isEmpty() && clean.symptoms.isNotEmpty()) {
            parts.add("症状：${clean.symptoms.take(3).joinToString("、")}")
        }
        return parts.joinToString(" · ").ifBlank { "病程观察" }
    }

    /**
     * 首页生病/用药交接条判定：
     * 仅在 [nowMillis - windowMs, nowMillis] 内存在 >= 37.5℃ 体温或任意用药记录时返回摘要，
     * 健康状态或仅测到正常体温且无用药时返回 null，做到健康期零打扰。
     */
    fun activeHandoverSummary(
        records: List<MedicalRecord>,
        nowMillis: Long,
        windowMs: Long = HANDOVER_WINDOW_MS,
    ): IllnessHandoverSummary? {
        val cutoff = nowMillis - windowMs
        val recent = records.mapNotNull { rec ->
            val d = rec.illnessDetails?.let(IllnessCodec::sanitize) ?: return@mapNotNull null
            if (!d.hasAnyData()) return@mapNotNull null
            if (d.eventTime < cutoff || d.eventTime > nowMillis) return@mapNotNull null
            rec to d
        }.sortedByDescending { it.second.eventTime }

        if (recent.isEmpty()) return null
        val hasFeverOrMed = recent.any { (_, d) ->
            (d.tempC != null && d.tempC >= IllnessPreset.FEVER_THRESHOLD_C) || !d.medName.isNullOrBlank()
        }
        if (!hasFeverOrMed) return null

        val latestTempPair = recent.firstOrNull { it.second.tempC != null }
        val latestMedPair = recent.firstOrNull { !it.second.medName.isNullOrBlank() }
        val latestTemp = latestTempPair?.second
        val latestMed = latestMedPair?.second
        fun resolveTempRecLabel(pair: Pair<MedicalRecord, IllnessDetails>?): String =
            pair?.first?.recordedBySnapshot?.trim()?.takeIf { it.isNotEmpty() }
                ?: pair?.second?.recordedBySnapshot?.trim().orEmpty()
        fun resolveMedRecLabel(pair: Pair<MedicalRecord, IllnessDetails>?): String {
            if (pair == null) return ""
            val (rec, det) = pair
            if (det.hasMedAttribution) return det.medRecordedBySnapshot.trim()
            return if (det.tempC == null) {
                rec.recordedBySnapshot.trim().takeIf { it.isNotEmpty() } ?: det.recordedBySnapshot.trim()
            } else {
                ""
            }
        }
        return IllnessHandoverSummary(
            latestTempC = latestTemp?.tempC,
            latestTempAt = latestTemp?.eventTime,
            latestTempSite = latestTemp?.measureSite,
            latestMedName = latestMed?.medName,
            latestMedDose = latestMed?.medDose,
            latestMedAt = latestMed?.eventTime,
            eventCount24h = recent.size,
            latestTempRecordedBy = resolveTempRecLabel(latestTempPair),
            latestMedRecordedBy = resolveMedRecLabel(latestMedPair),
        )
    }

    fun temperatureSeries(
        records: List<MedicalRecord>,
        nowMillis: Long,
        rangeHours: Int = 72,
    ): List<TempPoint> {
        val cutoff = nowMillis - rangeHours.toLong() * 3_600_000L
        return records.mapNotNull { rec ->
            val d = rec.illnessDetails?.let(IllnessCodec::sanitize) ?: return@mapNotNull null
            val t = d.tempC ?: return@mapNotNull null
            if (d.eventTime < cutoff || d.eventTime > nowMillis) return@mapNotNull null
            TempPoint(recordId = rec.id, timeMillis = d.eventTime, tempC = t, measureSite = d.measureSite)
        }.sortedBy { it.timeMillis }
    }

    fun medicationSeries(
        records: List<MedicalRecord>,
        nowMillis: Long,
        rangeHours: Int = 72,
    ): List<MedPoint> {
        val cutoff = nowMillis - rangeHours.toLong() * 3_600_000L
        return records.mapNotNull { rec ->
            val d = rec.illnessDetails?.let(IllnessCodec::sanitize) ?: return@mapNotNull null
            val name = d.medName ?: return@mapNotNull null
            if (d.eventTime < cutoff || d.eventTime > nowMillis) return@mapNotNull null
            MedPoint(recordId = rec.id, timeMillis = d.eventTime, medName = name, medDose = d.medDose)
        }.sortedBy { it.timeMillis }
    }

    /** 一键生成发给儿科医生的清爽纯文本就诊摘要 */
    fun buildDoctorVisitSummary(
        child: Child,
        latestWeightKg: Double?,
        records: List<MedicalRecord>,
        nowMillis: Long,
        rangeHours: Int = 72,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val cutoff = nowMillis - rangeHours.toLong() * 3_600_000L
        val events = records.mapNotNull { rec ->
            val d = rec.illnessDetails?.let(IllnessCodec::sanitize) ?: return@mapNotNull null
            if (!d.hasAnyData()) return@mapNotNull null
            if (d.eventTime < cutoff || d.eventTime > nowMillis) return@mapNotNull null
            rec to d
        }.sortedBy { it.second.eventTime }

        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val age = Formatters.ageText(child.birthDay, today)
        val gender = if (child.gender == "F") "女宝" else "男宝"
        val weightText = latestWeightKg?.let { "${String.format(Locale.US, "%.2f", it)} kg" } ?: "未记录"
        val maxTemp = events.mapNotNull { it.second.tempC }.maxOrNull()
        val allSymptoms = events.flatMap { it.second.symptoms }.distinct()

        return buildString {
            appendLine("【${child.name} · 病程记录摘要（近 ${rangeHours} 小时）】")
            appendLine("基本信息：$gender · $age · 最近体重 $weightText")
            if (maxTemp != null) {
                appendLine("最高体温：${String.format(Locale.US, "%.1f", maxTemp)}℃")
            }
            if (allSymptoms.isNotEmpty()) {
                appendLine("观察症状：${allSymptoms.joinToString("、")}")
            }
            if (events.isEmpty()) {
                appendLine("近 ${rangeHours} 小时内暂无体温或用药记录。")
            } else {
                appendLine("时间线明细（共 ${events.size} 条）：")
                for ((rec, d) in events) {
                    val timeLabel = Formatters.dateTime(d.eventTime)
                    val segs = mutableListOf<String>()
                    if (d.tempC != null) {
                        val site = MeasureSite.label(d.measureSite)
                        segs.add("体温 ${String.format(Locale.US, "%.1f", d.tempC)}℃${if (site.isNotEmpty()) "($site)" else ""}")
                    }
                    if (!d.medName.isNullOrBlank()) {
                        val dose = d.medDose?.let { " $it" } ?: ""
                        segs.add("用药 ${d.medName}$dose")
                    }
                    if (d.symptoms.isNotEmpty()) {
                        segs.add("症状 ${d.symptoms.joinToString("/")}")
                    }
                    if (rec.note.isNotBlank()) {
                        segs.add("备注：${rec.note.trim()}")
                    }
                    appendLine("- $timeLabel  ${segs.joinToString("；")}")
                }
            }
            append("（由家长客观记录，供就医沟通参考）")
        }
    }
}
