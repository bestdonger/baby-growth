package com.family.babygrowth.data

import com.family.babygrowth.data.db.FamilyMember
import java.text.BreakIterator

/**
 * 家庭成员预设角色：
 * - 6 个核心直系角色（妈妈/爸爸/奶奶/爷爷/外婆/外公）使用确定性 singletonSyncId，
 *   确保两台离线手机分别选「妈妈」在首次云同步后自动归一为同一人，不会重复；
 * - 其余多人/自定义角色使用 UUID syncId，支持如「大姑 / 二姑」「育儿嫂」并存。
 */
enum class FamilyRole(
    val code: String,
    val defaultLabel: String,
    val badgeText: String,
    val singletonSyncId: String?,
    val sortOrder: Int,
) {
    MOM("MOM", "妈妈", "妈", "role_MOM", 1),
    DAD("DAD", "爸爸", "爸", "role_DAD", 2),
    PATERNAL_GRANDMA("PATERNAL_GRANDMA", "奶奶", "奶", "role_PATERNAL_GRANDMA", 3),
    PATERNAL_GRANDPA("PATERNAL_GRANDPA", "爷爷", "爷", "role_PATERNAL_GRANDPA", 4),
    MATERNAL_GRANDMA("MATERNAL_GRANDMA", "外婆", "外婆", "role_MATERNAL_GRANDMA", 5),
    MATERNAL_GRANDPA("MATERNAL_GRANDPA", "外公", "外公", "role_MATERNAL_GRANDPA", 6),
    AUNT_PATERNAL("AUNT_PATERNAL", "姑姑", "姑", null, 7),
    AUNT_MATERNAL("AUNT_MATERNAL", "小姨", "姨", null, 8),
    UNCLE_PATERNAL("UNCLE_PATERNAL", "叔叔", "叔", null, 9),
    UNCLE_MATERNAL("UNCLE_MATERNAL", "舅舅", "舅", null, 10),
    NANNY("NANNY", "育儿嫂", "阿姨", null, 11),
    CUSTOM("CUSTOM", "家人", "家", null, 12),
    ;

    companion object {
        val QUICK_PRESETS: List<FamilyRole> = listOf(
            MOM,
            DAD,
            PATERNAL_GRANDMA,
            PATERNAL_GRANDPA,
            MATERNAL_GRANDMA,
            MATERNAL_GRANDPA,
            AUNT_PATERNAL,
            AUNT_MATERNAL,
            UNCLE_PATERNAL,
            UNCLE_MATERNAL,
            NANNY,
        )

        fun byCode(code: String?): FamilyRole =
            entries.firstOrNull { it.code.equals(code?.trim(), ignoreCase = true) } ?: CUSTOM

        fun bySingletonSyncId(syncId: String?): FamilyRole? =
            entries.firstOrNull { it.singletonSyncId != null && it.singletonSyncId == syncId }

        /** 优先取成员最新昵称，成员不存在或尚未同步时回退到记录时的快照称呼 */
        fun resolveDisplayName(member: FamilyMember?, snapshotLabel: String?): String =
            member?.displayName?.trim()?.takeIf { it.isNotEmpty() }
                ?: snapshotLabel?.trim()?.takeIf { it.isNotEmpty() }
                ?: ""

        private fun isEmojiPictographicCodePoint(cp: Int): Boolean =
            cp in 0x1F000..0x1FAFF ||
                cp in 0x2600..0x27BF ||
                cp in 0x2300..0x23FF ||
                cp == 0x2B50 ||
                cp == 0x2B55 ||
                cp == 0x3030 ||
                cp == 0x303D ||
                cp == 0x3297 ||
                cp == 0x3299

        /** 按完整字素（grapheme，含代理对/变体选择符/ZWJ 组合 Emoji）拆分边界 */
        private fun graphemeClusters(text: String): List<String> {
            if (text.isEmpty()) return emptyList()
            val it = BreakIterator.getCharacterInstance()
            it.setText(text)
            val raw = mutableListOf<String>()
            var start = it.first()
            var end = it.next()
            while (end != BreakIterator.DONE) {
                raw.add(text.substring(start, end))
                start = end
                end = it.next()
            }
            if (raw.size <= 1) return raw
            // 兼容 JDK/旧版 ICU：归并 Emoji ZWJ 序列、变体选择符 (\uFE0F)、肤色修饰符、国旗区域指示符对及 Tag 序列
            val merged = mutableListOf<String>()
            var i = 0
            while (i < raw.size) {
                val sb = StringBuilder(raw[i])
                val firstCp = Character.codePointAt(raw[i], 0)
                var isUnpairedRegionalIndicator = firstCp in 0x1F1E6..0x1F1FF && raw[i].length == Character.charCount(firstCp)
                i++
                while (i < raw.size) {
                    val next = raw[i]
                    val nextCp = Character.codePointAt(next, 0)
                    val prevEndsWithZwj = sb.isNotEmpty() && sb[sb.length - 1] == '\u200D'
                    val nextIsZwjEmoji = prevEndsWithZwj && isEmojiPictographicCodePoint(nextCp)
                    val nextIsJoinerOrModifier =
                        next == "\u200D" ||
                            next == "\uFE0F" ||
                            next == "\u20E3" ||
                            nextCp in 0x1F3FB..0x1F3FF || // Fitzpatrick skin-tone modifiers
                            nextCp in 0xE0020..0xE007F // Emoji tag sequences
                    val nextCompletesFlag = isUnpairedRegionalIndicator && nextCp in 0x1F1E6..0x1F1FF
                    if (nextIsZwjEmoji || nextIsJoinerOrModifier || nextCompletesFlag) {
                        sb.append(next)
                        if (nextCompletesFlag) isUnpairedRegionalIndicator = false
                        i++
                    } else {
                        break
                    }
                }
                merged.add(sb.toString())
            }
            return merged
        }

        /** 按完整字素（grapheme）安全截取，防止含 Emoji / 代理对的昵称被截断成乱码 */
        fun takeGraphemes(text: String, maxCount: Int): String {
            if (maxCount <= 0 || text.isEmpty()) return ""
            return graphemeClusters(text).take(maxCount).joinToString("")
        }

        fun countGraphemes(text: String): Int = graphemeClusters(text).size

        /** 提取内置圆标头像显示短字（1~2 个完整字素，长辈易读） */
        fun resolveBadgeText(roleCode: String?, displayName: String?): String {
            val cleanName = displayName?.trim().orEmpty()
            val role = byCode(roleCode)
            if (role != CUSTOM && (cleanName.isEmpty() || cleanName == role.defaultLabel)) {
                return role.badgeText
            }
            if (cleanName.isNotEmpty()) {
                val graphemes = countGraphemes(cleanName)
                return if (graphemes <= 2) cleanName else takeGraphemes(cleanName, 1)
            }
            return role.badgeText
        }
    }
}
