package com.family.babygrowth.data.vaccine

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class VaccineCatalog(
    val version: String,
    val note: String = "",
    val options: List<VaccineOptionDef> = emptyList(),
    val vaccines: List<VaccineDef> = emptyList(),
)

@Serializable
data class VaccineOptionDef(
    val key: String,
    val name: String,
    val desc: String = "",
    val category: String = "PAID", // PAID / ALT
)

@Serializable
data class VaccineDef(
    val id: String,
    val name: String,
    val free: Boolean,
    val optionKey: String? = null,
    val gender: String? = null, // null=全部, "M", "F"
    val prevents: String = "",
    val tips: String = "",
    val replacedBy: List<ReplacementRule> = emptyList(),
    val doses: List<DoseDef> = emptyList(),
) {
    fun isReplaced(doseN: Int, enabledOptions: Set<String>): Boolean =
        replacedBy.any { it.option in enabledOptions && doseN in it.doses }
}

@Serializable
data class ReplacementRule(
    val option: String,
    val doses: List<Int>,
)

@Serializable
data class DoseDef(
    val n: Int,
    val ageMonths: Int,
    val ageDays: Int = 0,
    val minIntervalDays: Int = 0,
    val afterDose: String? = null,    // 跨疫苗前置剂次，如 "IPV#2"
    val maxAgeDays: Int? = null,      // 严格最大接种日龄，超过则不可补种
    val seasonalMonth: Int? = null,   // 季节性疫苗目标月份（1-12，如流感 10 月）
)

object VaccineCatalogLoader {
    private val json = Json { ignoreUnknownKeys = true }

    fun fromJson(text: String): VaccineCatalog = json.decodeFromString(text)

    fun fromAssets(context: Context): VaccineCatalog =
        context.assets.open("vaccines.json").bufferedReader().use { fromJson(it.readText()) }
}
