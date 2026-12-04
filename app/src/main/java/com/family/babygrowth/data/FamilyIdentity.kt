package com.family.babygrowth.data

import com.family.babygrowth.data.db.FamilyMember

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

        /** 提取内置圆标头像显示短字（1~2 字，长辈易读） */
        fun resolveBadgeText(roleCode: String?, displayName: String?): String {
            val cleanName = displayName?.trim().orEmpty()
            val role = byCode(roleCode)
            if (role != CUSTOM && (cleanName.isEmpty() || cleanName == role.defaultLabel)) {
                return role.badgeText
            }
            if (cleanName.isNotEmpty()) {
                return if (cleanName.length <= 2) cleanName else cleanName.take(1)
            }
            return role.badgeText
        }
    }
}
