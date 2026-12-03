package com.family.babygrowth.data

import com.family.babygrowth.data.db.CareLog
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.Normalizer
import java.util.Locale

/**
 * 家长观察到的辅食后反应（仅作客观事实记录，不做医学诊断或过敏判定）。
 * `null` 表示未记录；`NONE` 表示家长明确勾选「未观察到反应」。
 */
object SolidReaction {
    const val NONE = "NONE"
    const val RASH = "RASH"
    const val DIARRHEA = "DIARRHEA"
    const val VOMITING = "VOMITING"
    const val OTHER = "OTHER"

    val ALL_OPTIONS: List<Pair<String, String>> = listOf(
        NONE to "未观察到反应",
        RASH to "红疹",
        DIARRHEA to "腹泻",
        VOMITING to "呕吐",
        OTHER to "其他不适",
    )

    private val VALID_CODES: Set<String> = ALL_OPTIONS.map { it.first }.toSet()

    fun normalize(raw: String?): String? {
        val cleaned = raw?.trim()?.uppercase(Locale.ROOT).orEmpty()
        return cleaned.takeIf { it in VALID_CODES }
    }

    fun isAdverse(code: String?): Boolean {
        val norm = normalize(code) ?: return false
        return norm != NONE
    }

    fun label(code: String?): String = when (normalize(code)) {
        NONE -> "未观察到反应"
        RASH -> "红疹"
        DIARRHEA -> "腹泻"
        VOMITING -> "呕吐"
        OTHER -> "其他不适"
        else -> ""
    }
}

@Serializable
data class SolidFoodItem(
    val name: String,
    val firstTry: Boolean = false,
)

@Serializable
data class SolidDetails(
    val items: List<SolidFoodItem> = emptyList(),
    val reaction: String? = null,
    val revisedAt: Long = 0L,
)

object SolidFoodPresets {
    val COMMON_FOODS: List<String> = listOf(
        "强化铁米粉", "南瓜", "胡萝卜", "土豆", "红薯",
        "西兰花", "菠菜", "苹果", "香蕉", "牛油果",
        "蛋黄", "全蛋", "猪肉", "牛肉", "三文鱼",
        "鳕鱼", "虾", "豆腐", "酸奶", "面条",
    )
}

object SolidFoodCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val whitespaceRegex = Regex("\\s+")

    fun normalizeDisplayName(raw: String): String =
        Normalizer.normalize(raw, Normalizer.Form.NFKC)
            .trim()
            .replace(whitespaceRegex, " ")

    fun normalizeKey(raw: String): String =
        normalizeDisplayName(raw).lowercase(Locale.ROOT)

    fun sanitize(details: SolidDetails): SolidDetails {
        val merged = linkedMapOf<String, SolidFoodItem>()
        for (item in details.items) {
            val display = normalizeDisplayName(item.name)
            if (display.isEmpty()) continue
            val key = normalizeKey(display)
            val prev = merged[key]
            if (prev == null) {
                merged[key] = SolidFoodItem(name = display, firstTry = item.firstTry)
            } else if (item.firstTry && !prev.firstTry) {
                merged[key] = prev.copy(firstTry = true)
            }
        }
        return SolidDetails(
            items = merged.values.toList(),
            reaction = SolidReaction.normalize(details.reaction),
            revisedAt = details.revisedAt.coerceAtLeast(0L),
        )
    }

    fun encodeToJson(details: SolidDetails?): String? {
        if (details == null) return null
        return json.encodeToString(sanitize(details))
    }

    fun decodeFromJson(raw: String?): SolidDetails? {
        if (raw.isNullOrBlank()) return null
        return runCatching { sanitize(json.decodeFromString<SolidDetails>(raw)) }.getOrNull()
    }

    /**
     * 规范化、无歧义签名字符串：
     * - `null`（旧版未知）编码为 `<UNKNOWN>`；
     * - 新版显式清空（items 空且 reaction 为 null，但有 revisedAt）与 `<UNKNOWN>` 明确区分；
     * - `reaction = null` 与 `reaction = NONE` 明确区分。
     */
    fun canonicalSignature(details: SolidDetails?): String {
        if (details == null) return "<UNKNOWN>"
        val clean = sanitize(details)
        val sortedItems = clean.items
            .sortedBy { normalizeKey(it.name) }
            .joinToString(",") { "${normalizeKey(it.name)}:${it.name}:${if (it.firstTry) 1 else 0}" }
        val reactToken = clean.reaction ?: "<UNSET>"
        return "V1|rev=${clean.revisedAt}|react=$reactToken|items=[$sortedItems]"
    }

    /** 忽略 revisedAt 的内容相等判断（用于判断用户编辑时是否真的修改了结构化辅食内容） */
    fun contentEquals(a: SolidDetails?, b: SolidDetails?): Boolean {
        if (a == null && b == null) return true
        if (a == null || b == null) return false
        val ca = sanitize(a)
        val cb = sanitize(b)
        return ca.reaction == cb.reaction &&
            ca.items.map { normalizeKey(it.name) to it.firstTry } == cb.items.map { normalizeKey(it.name) to it.firstTry }
    }
}

data class SolidReactionOccurrence(
    val logId: Long,
    val time: Long,
    val reaction: String,
    val note: String,
    val mealItems: List<String>,
)

data class SolidFoodSummary(
    val key: String,
    val displayName: String,
    val mealCount: Int,
    val firstTriedAt: Long,
    val lastTriedAt: Long,
    val hasParentFirstTryMark: Boolean,
    val explicitNoneMealCount: Int = 0,
    val directReactions: List<SolidReactionOccurrence>,
    val sharedMealReactions: List<SolidReactionOccurrence>,
    val meals: List<CareLog>,
) {
    val hasAnyAdverseReaction: Boolean
        get() = directReactions.isNotEmpty() || sharedMealReactions.isNotEmpty()
}

data class SolidLedgerSnapshot(
    val foods: List<SolidFoodSummary>,
    val untaggedLegacyLogs: List<CareLog>,
    val totalSolidMeals: Int,
    /** 按唯一餐次（CareLog.id）去重统计记录过不良反应的餐次数，避免多食材同餐被重复计数 */
    val adverseMealCount: Int = 0,
)

enum class SolidLedgerFilter(val label: String) {
    ALL("全部食材"),
    FIRST_TRY("含首次标记"),
    WITH_REACTION("有反应记录"),
    UNTAGGED("未标注旧记录"),
}

data class SolidLedgerSearchResult(
    val foods: List<SolidFoodSummary>,
    val untaggedLegacyLogs: List<CareLog>,
)

object SolidFoodLedger {

    fun build(logs: List<CareLog>): SolidLedgerSnapshot {
        val solidLogs = logs
            .filter { it.kind == CareKind.SOLID }
            .sortedWith(compareByDescending<CareLog> { it.start }.thenByDescending { it.id })

        data class MutableAcc(
            val key: String,
            var displayName: String,
            var firstTriedAt: Long,
            var lastTriedAt: Long,
            var hasFirstTryMark: Boolean = false,
            val directReactions: MutableList<SolidReactionOccurrence> = mutableListOf(),
            val sharedMealReactions: MutableList<SolidReactionOccurrence> = mutableListOf(),
            val meals: MutableList<CareLog> = mutableListOf(),
        )

        val foodMap = linkedMapOf<String, MutableAcc>()
        val untagged = mutableListOf<CareLog>()

        // 先按时间从早到晚收集 displayName，确保首次记录的显示名稳定
        for (log in solidLogs.asReversed()) {
            val clean = log.solidDetails?.let(SolidFoodCodec::sanitize)
            val items = clean?.items.orEmpty()
            if (items.isEmpty()) {
                if (log.note.isNotBlank() || clean?.reaction != null) {
                    untagged.add(log)
                }
                continue
            }
            val reaction = clean?.reaction
            val adverse = SolidReaction.isAdverse(reaction)
            val mealNames = items.map { it.name }
            val isSingleFoodMeal = items.size == 1

            for (item in items) {
                val key = SolidFoodCodec.normalizeKey(item.name)
                val acc = foodMap.getOrPut(key) {
                    MutableAcc(
                        key = key,
                        displayName = item.name,
                        firstTriedAt = log.start,
                        lastTriedAt = log.start,
                    )
                }
                acc.firstTriedAt = minOf(acc.firstTriedAt, log.start)
                acc.lastTriedAt = maxOf(acc.lastTriedAt, log.start)
                if (item.firstTry) acc.hasFirstTryMark = true
                acc.meals.add(log)
                if (adverse && reaction != null) {
                    val occ = SolidReactionOccurrence(
                        logId = log.id,
                        time = log.start,
                        reaction = reaction,
                        note = log.note,
                        mealItems = mealNames,
                    )
                    if (isSingleFoodMeal) acc.directReactions.add(occ)
                    else acc.sharedMealReactions.add(occ)
                }
            }
        }

        val summaries = foodMap.values.map { acc ->
            val explicitNoneCount = acc.meals.count {
                SolidReaction.normalize(it.solidDetails?.reaction) == SolidReaction.NONE
            }
            SolidFoodSummary(
                key = acc.key,
                displayName = acc.displayName,
                mealCount = acc.meals.size,
                firstTriedAt = acc.firstTriedAt,
                lastTriedAt = acc.lastTriedAt,
                hasParentFirstTryMark = acc.hasFirstTryMark,
                explicitNoneMealCount = explicitNoneCount,
                directReactions = acc.directReactions.sortedByDescending { it.time },
                sharedMealReactions = acc.sharedMealReactions.sortedByDescending { it.time },
                meals = acc.meals.sortedWith(compareByDescending<CareLog> { it.start }.thenByDescending { it.id }),
            )
        }.sortedWith(
            compareByDescending<SolidFoodSummary> { it.hasAnyAdverseReaction }
                .thenByDescending { it.lastTriedAt }
                .thenBy { it.key }
        )

        val adverseMealCount = solidLogs
            .filter { SolidReaction.isAdverse(it.solidDetails?.reaction) }
            .distinctBy { if (it.id != 0L) it.id else System.identityHashCode(it) }
            .size

        return SolidLedgerSnapshot(
            foods = summaries,
            untaggedLegacyLogs = untagged.sortedWith(compareByDescending<CareLog> { it.start }.thenByDescending { it.id }),
            totalSolidMeals = solidLogs.size,
            adverseMealCount = adverseMealCount,
        )
    }

    fun filterAndSearch(
        snapshot: SolidLedgerSnapshot,
        query: String,
        filter: SolidLedgerFilter,
    ): SolidLedgerSearchResult {
        val normQuery = SolidFoodCodec.normalizeKey(query)
        val matchedFoods = snapshot.foods.filter { summary ->
            val matchesFilter = when (filter) {
                SolidLedgerFilter.ALL -> true
                SolidLedgerFilter.FIRST_TRY -> summary.hasParentFirstTryMark
                SolidLedgerFilter.WITH_REACTION -> summary.hasAnyAdverseReaction
                SolidLedgerFilter.UNTAGGED -> false
            }
            // 结构化食材卡严格按食材名匹配，避免某餐仅标了南瓜但备注提到蛋黄时把南瓜卡误搜出来
            val matchesQuery = normQuery.isEmpty() || summary.key.contains(normQuery)
            matchesFilter && matchesQuery
        }
        val matchedUntagged = snapshot.untaggedLegacyLogs.filter { log ->
            val reactionCode = SolidReaction.normalize(log.solidDetails?.reaction)
            val includeInFilter = when (filter) {
                SolidLedgerFilter.ALL, SolidLedgerFilter.UNTAGGED -> true
                SolidLedgerFilter.WITH_REACTION -> SolidReaction.isAdverse(reactionCode)
                SolidLedgerFilter.FIRST_TRY -> false
            }
            val reactionLabel = SolidFoodCodec.normalizeKey(SolidReaction.label(reactionCode))
            val matchesQuery = normQuery.isEmpty() ||
                SolidFoodCodec.normalizeKey(log.note).contains(normQuery) ||
                (reactionLabel.isNotEmpty() && reactionLabel.contains(normQuery))
            includeInFilter && matchesQuery
        }
        return SolidLedgerSearchResult(
            foods = matchedFoods,
            untaggedLegacyLogs = matchedUntagged,
        )
    }

    /** 判断某食材在该宝宝指定时间之前的历史辅食中是否已吃过（排除正在编辑的那条记录） */
    fun hasTriedBefore(
        solidLogs: List<CareLog>,
        foodName: String,
        excludeLogId: Long = 0L,
        beforeMillis: Long? = null,
    ): Boolean {
        val targetKey = SolidFoodCodec.normalizeKey(foodName)
        if (targetKey.isEmpty()) return false
        return solidLogs.any { log ->
            log.kind == CareKind.SOLID &&
                (excludeLogId == 0L || log.id != excludeLogId) &&
                (beforeMillis == null || log.start < beforeMillis) &&
                log.solidDetails?.items.orEmpty().any { SolidFoodCodec.normalizeKey(it.name) == targetKey }
        }
    }

    /** 返回当前宝宝最近一顿已标注食材的辅食清单（供「复用上餐」一键带入） */
    fun latestTaggedMealItems(
        solidLogs: List<CareLog>,
        excludeLogId: Long = 0L,
    ): List<SolidFoodItem> {
        return solidLogs
            .asSequence()
            .filter { it.kind == CareKind.SOLID && (excludeLogId == 0L || it.id != excludeLogId) }
            .sortedWith(compareByDescending<CareLog> { it.start }.thenByDescending { it.id })
            .mapNotNull { log ->
                log.solidDetails?.let { SolidFoodCodec.sanitize(it).items }?.takeIf { it.isNotEmpty() }
            }
            .firstOrNull()
            .orEmpty()
    }
}
