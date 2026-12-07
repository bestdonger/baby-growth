package com.family.babygrowth.data

import com.family.babygrowth.data.db.DiaryEntry
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

enum class MilestoneDomain(val label: String) {
    GROSS_MOTOR("大运动"),
    FINE_MOTOR("精细动作"),
    LANGUAGE("语言沟通"),
    SOCIAL_COGNITIVE("社交认知"),
    TEETHING("出牙"),
}

enum class MilestoneAgeStage(
    val id: String,
    val label: String,
    val minMonthsInclusive: Double,
    val maxMonthsExclusive: Double,
) {
    M0_2("m0_2", "0–2月", 0.0, 2.5),
    M3_4("m3_4", "3–4月", 2.5, 5.0),
    M6("m6", "6月", 5.0, 7.5),
    M8_9("m8_9", "8–9月", 7.5, 10.5),
    M12("m12", "12月", 10.5, 13.5),
    M15_18("m15_18", "15–18月", 13.5, 21.0),
    M24("m24", "24月", 21.0, 27.0),
    M30_36("m30_36", "30–36月", 27.0, 120.0),
}

data class DevelopmentalMilestoneRef(
    val id: String,
    val stage: MilestoneAgeStage,
    val domain: MilestoneDomain,
    val title: String,
    val description: String,
    val typicalRangeText: String,
    val typicalSortMonth: Double,
    val compactWindowText: String,
    val sourceTag: String,
    val diaryTag: String,
    val warningNote: String? = null,
    val matchKeywords: List<String> = emptyList(),
)

/**
 * 0–36 月龄权威儿童发育里程碑参考目录（纯本地内置，零数据库迁移）。
 *
 * 综合口径：
 * - WHO MGRS 6 项大运动达成区间（第 1–99 百分位窗口）
 * - 国家卫健委《3岁以下婴幼儿健康养育照护指南（试行）》及《儿童心理行为发育问题预警征象筛查表》
 * - CDC & AAP 2022《Learn the Signs. Act Early.》（≥75% 同龄儿童达标口径）
 * - 中华口腔医学会 / ADA 乳牙萌出参考月龄
 */
object DevelopmentalMilestoneCatalog {
    const val CATALOG_VERSION = "2026.1 (WHO · 国家卫健委 · CDC 2022)"

    val ITEMS: List<DevelopmentalMilestoneRef> = listOf(
        // ==================== 0–2 月 ====================
        DevelopmentalMilestoneRef(
            id = "social_first_smile",
            stage = MilestoneAgeStage.M0_2,
            domain = MilestoneDomain.SOCIAL_COGNITIVE,
            title = "第一次社交微笑",
            description = "看着大人说话或逗引时，主动露出有回应的微笑。",
            typicalRangeText = "常见 1–2 月龄",
            typicalSortMonth = 1.5,
            compactWindowText = "常见 1–2月",
            sourceTag = "CDC 2022 (≥75%) · 国家卫健委",
            diaryTag = "第一次微笑",
            warningNote = "3 月龄逗引时仍不微笑或不发音，建议儿保评估",
            matchKeywords = listOf("微笑", "笑了", "社交笑"),
        ),
        DevelopmentalMilestoneRef(
            id = "motor_tummy_head_brief",
            stage = MilestoneAgeStage.M0_2,
            domain = MilestoneDomain.GROSS_MOTOR,
            title = "俯卧短暂抬头",
            description = "清醒俯卧（Tummy Time）时能短暂抬起下巴和头部，并左右转头。",
            typicalRangeText = "常见 1–2 月龄",
            typicalSortMonth = 1.5,
            compactWindowText = "常见 1–2月",
            sourceTag = "CDC 2022 (≥75%)",
            diaryTag = "俯卧短暂抬头",
            matchKeywords = listOf("短暂抬头", "俯卧转头"),
        ),
        DevelopmentalMilestoneRef(
            id = "lang_cooing",
            stage = MilestoneAgeStage.M0_2,
            domain = MilestoneDomain.LANGUAGE,
            title = "发出哭声以外的咕咕声",
            description = "清醒愉快时会发出“哦、啊”等元音，对较响的声音有转头或眨眼反应。",
            typicalRangeText = "常见 2 月龄左右",
            typicalSortMonth = 2.0,
            compactWindowText = "常见 约2月",
            sourceTag = "CDC 2022 (≥75%) · 国家卫健委",
            diaryTag = "第一次咿呀发声",
            warningNote = "3 月龄对较大声音无反应，建议及时做听力与发育评估",
            matchKeywords = listOf("咿呀", "发声", "咕咕"),
        ),

        // ==================== 3–4 月 ====================
        DevelopmentalMilestoneRef(
            id = "motor_head_steady",
            stage = MilestoneAgeStage.M3_4,
            domain = MilestoneDomain.GROSS_MOTOR,
            title = "俯卧稳定抬头 · 竖抱头稳",
            description = "俯卧时可用前臂支撑抬头 45°–90°，竖抱时头部能稳定竖直不摇晃。",
            typicalRangeText = "常见 3–4 月龄",
            typicalSortMonth = 3.5,
            compactWindowText = "常见 3–4月",
            sourceTag = "国家卫健委 · CDC 2022",
            diaryTag = "第一次抬头",
            warningNote = "3 月龄俯卧仍不会抬头，属于国家卫健委预警征象，建议儿保评估",
            matchKeywords = listOf("抬头", "竖头"),
        ),
        DevelopmentalMilestoneRef(
            id = "fine_reach_grasp",
            stage = MilestoneAgeStage.M3_4,
            domain = MilestoneDomain.FINE_MOTOR,
            title = "张开小手 · 主动抓握玩具",
            description = "双手不再总是紧握拳，看到眼前玩具会伸手拍打或主动抓握。",
            typicalRangeText = "常见 3–5 月龄",
            typicalSortMonth = 4.0,
            compactWindowText = "常见 3–5月",
            sourceTag = "国家卫健委 · CDC 2022",
            diaryTag = "第一次抓握",
            warningNote = "6 月龄仍紧握拳不松开或不会伸手抓物，建议儿保评估",
            matchKeywords = listOf("抓握", "抓玩具", "拿玩具"),
        ),
        DevelopmentalMilestoneRef(
            id = "social_laugh_out_loud",
            stage = MilestoneAgeStage.M3_4,
            domain = MilestoneDomain.SOCIAL_COGNITIVE,
            title = "逗引时笑出声",
            description = "面对熟悉照护者逗引时会咯咯笑出声，开始和大人轮流“对话”发声。",
            typicalRangeText = "常见 4–6 月龄",
            typicalSortMonth = 5.0,
            compactWindowText = "常见 4–6月",
            sourceTag = "CDC 2022 (≥75%) · 国家卫健委",
            diaryTag = "第一次笑出声",
            warningNote = "6 月龄发音少、不会笑出声，建议儿保评估",
            matchKeywords = listOf("笑出声", "咯咯笑", "大笑"),
        ),

        // ==================== 6 月 ====================
        DevelopmentalMilestoneRef(
            id = "motor_roll_over",
            stage = MilestoneAgeStage.M6,
            domain = MilestoneDomain.GROSS_MOTOR,
            title = "第一次翻身",
            description = "能从俯卧翻到仰卧，或从仰卧灵活翻至俯卧，俯卧时能伸直手臂撑起上半身。",
            typicalRangeText = "常见 4–6 月龄",
            typicalSortMonth = 5.0,
            compactWindowText = "常见 4–6月",
            sourceTag = "CDC 2022 (≥75%) · 国家卫健委",
            diaryTag = "第一次翻身",
            warningNote = "6 月龄不能扶坐、紧握拳不松开或不会伸手抓物，属于国家卫健委预警征象，建议儿保评估",
            matchKeywords = listOf("第一次翻身", "会翻身", "翻身成功"),
        ),
        DevelopmentalMilestoneRef(
            id = "tooth_first_incisor",
            stage = MilestoneAgeStage.M6,
            domain = MilestoneDomain.TEETHING,
            title = "第一颗乳牙萌出",
            description = "通常最先萌出下颌中切牙（下门牙），出牙先后存在明显个体差异。",
            typicalRangeText = "常见 4–10 月龄（平均 6–8 月）",
            typicalSortMonth = 7.0,
            compactWindowText = "常见 4–10月",
            sourceTag = "中华口腔医学会 · ADA",
            diaryTag = "第一颗乳牙",
            warningNote = "满 12 月龄仍未萌出第一颗牙，建议口腔科或儿保检查",
            matchKeywords = listOf("第一颗乳牙", "第一颗牙", "长牙", "萌出"),
        ),
        DevelopmentalMilestoneRef(
            id = "social_solid_food",
            stage = MilestoneAgeStage.M6,
            domain = MilestoneDomain.SOCIAL_COGNITIVE,
            title = "尝试第一口辅食",
            description = "头颈稳定、能扶坐、对大人食物有兴趣且挺舌反射减弱，满 6 月龄起引入高铁辅食。",
            typicalRangeText = "推荐满 6 月龄",
            typicalSortMonth = 6.0,
            compactWindowText = "推荐满 6月",
            sourceTag = "WHO · 国家卫健委",
            diaryTag = "第一次吃辅食",
            matchKeywords = listOf("辅食", "米粉"),
        ),

        // ==================== 8–9 月 ====================
        DevelopmentalMilestoneRef(
            id = "motor_sit_alone",
            stage = MilestoneAgeStage.M8_9,
            domain = MilestoneDomain.GROSS_MOTOR,
            title = "独立坐稳（无支撑）",
            description = "无需大人扶或靠垫支撑，双手解放可以拿玩具玩耍并保持坐姿稳定。",
            typicalRangeText = "WHO 窗口 3.8–9.2 月（常见 6–8 月）",
            typicalSortMonth = 7.0,
            compactWindowText = "常见 6–8月",
            sourceTag = "WHO 大运动窗口 · 国家卫健委",
            diaryTag = "第一次独坐",
            warningNote = "8 月龄仍不会独坐，属于国家卫健委预警征象，建议儿保评估",
            matchKeywords = listOf("独坐", "会坐", "坐稳"),
        ),
        DevelopmentalMilestoneRef(
            id = "motor_hands_knees_crawl",
            stage = MilestoneAgeStage.M8_9,
            domain = MilestoneDomain.GROSS_MOTOR,
            title = "手膝爬行",
            description = "用手掌和膝盖支撑腹部离地向前爬行（注：少数健康宝宝会以匍匐/挪臀替代后直接站走）。",
            typicalRangeText = "WHO 窗口 5.2–13.5 月（常见 7–10 月）",
            typicalSortMonth = 8.5,
            compactWindowText = "常见 7–10月",
            sourceTag = "WHO 大运动窗口",
            diaryTag = "第一次爬行",
            matchKeywords = listOf("爬行", "会爬"),
        ),
        DevelopmentalMilestoneRef(
            id = "motor_stand_with_assistance",
            stage = MilestoneAgeStage.M8_9,
            domain = MilestoneDomain.GROSS_MOTOR,
            title = "扶物站立",
            description = "抓着床栏、沙发或大人双手可以自己拉起并站稳。",
            typicalRangeText = "WHO 窗口 4.8–11.4 月（常见 8–10 月）",
            typicalSortMonth = 9.0,
            compactWindowText = "常见 8–10月",
            sourceTag = "WHO 大运动窗口 · 国家卫健委",
            diaryTag = "第一次扶站",
            warningNote = "12 月龄仍不会扶物站立，属于国家卫健委预警征象，建议儿保评估",
            matchKeywords = listOf("扶站", "扶着站"),
        ),
        DevelopmentalMilestoneRef(
            id = "social_respond_name",
            stage = MilestoneAgeStage.M8_9,
            domain = MilestoneDomain.SOCIAL_COGNITIVE,
            title = "听懂自己名字 · 玩躲猫猫",
            description = "呼唤宝宝小名时会转头看你，会寻找藏起来的玩具，开始认生或表达多种情绪。",
            typicalRangeText = "常见 8–9 月龄",
            typicalSortMonth = 8.5,
            compactWindowText = "常见 8–9月",
            sourceTag = "CDC 2022 (≥75%) · 国家卫健委",
            diaryTag = "听懂自己名字",
            warningNote = "12 月龄呼唤名字无反应，属于国家卫健委预警征象，建议评估",
            matchKeywords = listOf("名字", "躲猫猫"),
        ),

        // ==================== 12 月 ====================
        DevelopmentalMilestoneRef(
            id = "motor_walk_with_assistance",
            stage = MilestoneAgeStage.M12,
            domain = MilestoneDomain.GROSS_MOTOR,
            title = "扶物行走（扶走）",
            description = "扶着沙发、茶几边沿横向挪步，或牵着大人手迈步前行。",
            typicalRangeText = "WHO 窗口 6.0–13.7 月（常见 9–12 月）",
            typicalSortMonth = 10.5,
            compactWindowText = "常见 9–12月",
            sourceTag = "WHO 大运动窗口 · CDC 2022",
            diaryTag = "第一次扶走",
            matchKeywords = listOf("扶走", "扶着走", "牵手走"),
        ),
        DevelopmentalMilestoneRef(
            id = "social_wave_clap",
            stage = MilestoneAgeStage.M12,
            domain = MilestoneDomain.SOCIAL_COGNITIVE,
            title = "挥手再见 · 拍手欢迎",
            description = "能模仿并主动做出“再见”挥手、拍手欢迎等社交手势，听懂简单的“不要”。",
            typicalRangeText = "常见 9–12 月龄",
            typicalSortMonth = 10.5,
            compactWindowText = "常见 9–12月",
            sourceTag = "国家卫健委 · CDC 2022",
            diaryTag = "第一次挥手再见",
            warningNote = "12 月龄不会模仿“再见”或“欢迎”动作，属于国家卫健委预警征象",
            matchKeywords = listOf("挥手", "再见", "拍手", "欢迎"),
        ),
        DevelopmentalMilestoneRef(
            id = "fine_straw_cup",
            stage = MilestoneAgeStage.M12,
            domain = MilestoneDomain.FINE_MOTOR,
            title = "拇食指捏取 · 学用吸管杯",
            description = "能用拇指和食指精细捏起小颗粒食物，尝试用吸管杯或大人扶着的敞口杯喝水。",
            typicalRangeText = "常见 9–12 月龄",
            typicalSortMonth = 10.5,
            compactWindowText = "常见 9–12月",
            sourceTag = "CDC 2022 (≥75%)",
            diaryTag = "第一次用吸管杯",
            matchKeywords = listOf("吸管杯", "敞口杯", "捏取"),
        ),
        DevelopmentalMilestoneRef(
            id = "lang_first_mama_papa",
            stage = MilestoneAgeStage.M12,
            domain = MilestoneDomain.LANGUAGE,
            title = "叫出“爸爸 / 妈妈”",
            description = "开始发出清晰叠音并逐渐有意识地叫“爸爸”“妈妈”等亲近称呼。",
            typicalRangeText = "常见 10–15 月龄",
            typicalSortMonth = 12.5,
            compactWindowText = "常见 10–15月",
            sourceTag = "CDC 2022 · 国家卫健委",
            diaryTag = "第一次叫妈妈",
            warningNote = "18 月龄仍不会有意识叫“爸爸”或“妈妈”，属于国家卫健委预警征象",
            matchKeywords = listOf("叫妈妈", "叫爸爸", "爸妈", "开口说话"),
        ),

        // ==================== 15–18 月 ====================
        DevelopmentalMilestoneRef(
            id = "motor_stand_alone",
            stage = MilestoneAgeStage.M15_18,
            domain = MilestoneDomain.GROSS_MOTOR,
            title = "独立站立",
            description = "不扶任何物体，可以自己稳稳站立数秒以上。",
            typicalRangeText = "WHO 窗口 6.9–16.9 月（常见 11–14 月）",
            typicalSortMonth = 12.5,
            compactWindowText = "常见 11–14月",
            sourceTag = "WHO 大运动窗口",
            diaryTag = "第一次站立",
            matchKeywords = listOf("独站", "第一次站立", "自己站"),
        ),
        DevelopmentalMilestoneRef(
            id = "motor_walk_alone",
            stage = MilestoneAgeStage.M15_18,
            domain = MilestoneDomain.GROSS_MOTOR,
            title = "第一次独立行走（独走）",
            description = "无需搀扶，独立迈出数步并逐渐走稳。正常达成月龄跨度非常宽，无需盲目焦虑。",
            typicalRangeText = "WHO 窗口 8.2–17.6 月（常见 12–15 月）",
            typicalSortMonth = 13.5,
            compactWindowText = "常见 12–15月",
            sourceTag = "WHO 大运动窗口 · 国家卫健委",
            diaryTag = "第一次迈步",
            warningNote = "18 月龄仍不会独走，属于国家卫健委预警征象，建议儿保评估",
            matchKeywords = listOf("第一次迈步", "第一次独走", "独立行走", "自己走路", "会走路啦"),
        ),
        DevelopmentalMilestoneRef(
            id = "tooth_first_molar",
            stage = MilestoneAgeStage.M15_18,
            domain = MilestoneDomain.TEETHING,
            title = "长出第一乳磨牙",
            description = "上下第一乳磨牙陆续萌出，咀嚼能力明显提升，可过渡到更丰富块状家庭餐。",
            typicalRangeText = "常见 13–19 月龄",
            typicalSortMonth = 16.0,
            compactWindowText = "常见 13–19月",
            sourceTag = "中华口腔医学会 · ADA",
            diaryTag = "第一次长出磨牙",
            matchKeywords = listOf("长出磨牙", "萌出磨牙", "第一乳磨牙"),
        ),
        DevelopmentalMilestoneRef(
            id = "lang_point_and_words",
            stage = MilestoneAgeStage.M15_18,
            domain = MilestoneDomain.LANGUAGE,
            title = "指认物品 · 说出多个单字词",
            description = "会用食指指向想要的东西或感兴趣的事物，除了爸妈外能说出数个有意义单字词。",
            typicalRangeText = "常见 15–18 月龄",
            typicalSortMonth = 16.5,
            compactWindowText = "常见 15–18月",
            sourceTag = "国家卫健委 · CDC 2022",
            diaryTag = "第一次会说话",
            warningNote = "18 月龄不会按要求指人/指物或与人无目光对视，建议尽快评估",
            matchKeywords = listOf("会说话", "指物", "说话", "说单词"),
        ),
        DevelopmentalMilestoneRef(
            id = "fine_use_spoon",
            stage = MilestoneAgeStage.M15_18,
            domain = MilestoneDomain.FINE_MOTOR,
            title = "尝试用勺子自己吃饭 · 乱画",
            description = "能自己握勺舀食物送进嘴里，会用蜡笔涂鸦，能把 2 块积木叠起来。",
            typicalRangeText = "常见 15–18 月龄",
            typicalSortMonth = 16.5,
            compactWindowText = "常见 15–18月",
            sourceTag = "CDC 2022 (≥75%)",
            diaryTag = "第一次用勺子吃饭",
            matchKeywords = listOf("勺子", "自己吃饭", "涂鸦"),
        ),

        // ==================== 24 月 ====================
        DevelopmentalMilestoneRef(
            id = "lang_two_word_phrases",
            stage = MilestoneAgeStage.M24,
            domain = MilestoneDomain.LANGUAGE,
            title = "说出 2–3 字短语 · 命名物品",
            description = "能说出至少 3 个以上常见物品名称，开始把两个词组合表达需求（如“要喝水”“妈妈抱”）。",
            typicalRangeText = "常见 18–24 月龄",
            typicalSortMonth = 21.0,
            compactWindowText = "常见 18–24月",
            sourceTag = "国家卫健委 · CDC 2022",
            diaryTag = "第一次说短句",
            warningNote = "24 月龄无有意义语言或不会说 3 个物品名称，属于国家卫健委预警征象",
            matchKeywords = listOf("短句", "短语", "连词", "表达"),
        ),
        DevelopmentalMilestoneRef(
            id = "motor_run_kick_ball",
            stage = MilestoneAgeStage.M24,
            domain = MilestoneDomain.GROSS_MOTOR,
            title = "稳稳奔跑 · 向前踢球",
            description = "可以小跑、向前踢球，在扶手或大人牵手下上下楼梯。",
            typicalRangeText = "常见 18–24 月龄",
            typicalSortMonth = 21.0,
            compactWindowText = "常见 18–24月",
            sourceTag = "CDC 2022 (≥75%)",
            diaryTag = "第一次奔跑踢球",
            matchKeywords = listOf("奔跑", "跑步", "踢球"),
        ),
        DevelopmentalMilestoneRef(
            id = "social_empathy_pretend",
            stage = MilestoneAgeStage.M24,
            domain = MilestoneDomain.SOCIAL_COGNITIVE,
            title = "注意到他人情绪 · 过家家模仿",
            description = "看到别人哭泣或受伤会停下来观察关心，会模仿喂娃娃吃饭等简单假装游戏。",
            typicalRangeText = "常见 20–24 月龄",
            typicalSortMonth = 22.0,
            compactWindowText = "常见 20–24月",
            sourceTag = "CDC 2022 (≥75%)",
            diaryTag = "第一次过家家",
            matchKeywords = listOf("过家家", "模仿", "关心"),
        ),

        // ==================== 30–36 月 ====================
        DevelopmentalMilestoneRef(
            id = "lang_conversation",
            stage = MilestoneAgeStage.M30_36,
            domain = MilestoneDomain.LANGUAGE,
            title = "简单来回对话 · 问“为什么”",
            description = "能和大人进行至少两个来回的对话，会问“谁、什么、哪里、为什么”，陌生人大多能听懂。",
            typicalRangeText = "常见 30–36 月龄",
            typicalSortMonth = 33.0,
            compactWindowText = "常见 30–36月",
            sourceTag = "CDC 2022 (≥75%) · 国家卫健委",
            diaryTag = "第一次完整对话",
            warningNote = "36 月龄仍不能清晰交流或出现语言社交倒退，建议及时儿保评估",
            matchKeywords = listOf("对话", "为什么", "完整句子"),
        ),
        DevelopmentalMilestoneRef(
            id = "fine_draw_circle_dress",
            stage = MilestoneAgeStage.M30_36,
            domain = MilestoneDomain.FINE_MOTOR,
            title = "学画圆圈 · 自己穿脱宽松衣物",
            description = "经示范后会画封闭圆圈、串大珠子，能自己穿脱松紧裤或外套，能熟练用勺叉进食。",
            typicalRangeText = "常见 30–36 月龄",
            typicalSortMonth = 33.0,
            compactWindowText = "常见 30–36月",
            sourceTag = "CDC 2022 (≥75%)",
            diaryTag = "第一次自己穿衣服",
            matchKeywords = listOf("穿衣", "穿裤", "画圆"),
        ),
        DevelopmentalMilestoneRef(
            id = "tooth_all_20_primary",
            stage = MilestoneAgeStage.M30_36,
            domain = MilestoneDomain.TEETHING,
            title = "20 颗乳牙全部萌齐",
            description = "上下第二乳磨牙萌出完成，20 颗乳牙齐备，坚持早晚含氟牙膏刷牙与定期涂氟。",
            typicalRangeText = "常见 24–33 月龄",
            typicalSortMonth = 28.5,
            compactWindowText = "常见 24–33月",
            sourceTag = "中华口腔医学会 · ADA",
            diaryTag = "20颗乳牙萌齐",
            matchKeywords = listOf("乳牙萌齐", "20颗", "长齐"),
        ),
        DevelopmentalMilestoneRef(
            id = "social_play_with_peers",
            stage = MilestoneAgeStage.M30_36,
            domain = MilestoneDomain.SOCIAL_COGNITIVE,
            title = "和小伙伴一起玩耍",
            description = "注意到其他小朋友并主动加入一起玩，与父母短暂分离后约 10 分钟内可安抚平静。",
            typicalRangeText = "常见 30–36 月龄",
            typicalSortMonth = 33.0,
            compactWindowText = "常见 30–36月",
            sourceTag = "CDC 2022 (≥75%) · 国家卫健委",
            diaryTag = "第一次和小伙伴玩",
            matchKeywords = listOf("小伙伴", "朋友", "幼儿园"),
        ),
    )

    fun ageMonthsAt(birthDay: Long, targetDay: Long): Double {
        val days = ChronoUnit.DAYS.between(LocalDate.ofEpochDay(birthDay), LocalDate.ofEpochDay(targetDay))
        return (days.coerceAtLeast(0L) / 30.4375)
    }

    /**
     * 按日历月龄计算连续月龄值（与 [formatAgeAtEpochDay] 的 Period 口径完全一致），
     * 避免出现显示「6个月1天」但按天数/30.4375 得 5.98 导致当前线插在「6月」之前的错位。
     */
    fun calendarAgeMonthsAt(birthDay: Long, targetDay: Long): Double {
        if (targetDay <= birthDay) return 0.0
        val birth = LocalDate.ofEpochDay(birthDay)
        val target = LocalDate.ofEpochDay(targetDay)
        val p = Period.between(birth, target)
        val wholeMonths = p.years * 12 + p.months
        val monthStart = birth.plusYears(p.years.toLong()).plusMonths(p.months.toLong())
        val monthLengthDays = ChronoUnit.DAYS.between(monthStart, monthStart.plusMonths(1)).coerceAtLeast(1L)
        return wholeMonths + (p.days.toDouble() / monthLengthDays.toDouble())
    }

    fun recommendedStageForAge(ageMonths: Double): MilestoneAgeStage {
        val safe = ageMonths.coerceAtLeast(0.0)
        return MilestoneAgeStage.entries.firstOrNull {
            safe >= it.minMonthsInclusive && safe < it.maxMonthsExclusive
        } ?: MilestoneAgeStage.M30_36
    }

    fun itemsForStage(stage: MilestoneAgeStage, domain: MilestoneDomain? = null): List<DevelopmentalMilestoneRef> =
        ITEMS.filter { it.stage == stage && (domain == null || it.domain == domain) }

    fun timelineItems(
        domain: MilestoneDomain? = null,
        onlyUnachieved: Boolean = false,
        achievedIds: Set<String> = emptySet(),
    ): List<DevelopmentalMilestoneRef> =
        ITEMS
            .filter { (domain == null || it.domain == domain) && (!onlyUnachieved || it.id !in achievedIds) }
            .sortedBy { it.typicalSortMonth }

    fun currentAgeMarkerInsertionIndex(
        items: List<DevelopmentalMilestoneRef>,
        focusAgeMonths: Double,
    ): Int {
        val idx = items.indexOfFirst { it.typicalSortMonth >= focusAgeMonths }
        return if (idx >= 0) idx else items.size
    }

    fun formatMonthTick(typicalSortMonth: Double): String =
        if (typicalSortMonth % 1.0 == 0.0) {
            "${typicalSortMonth.toInt()}月"
        } else {
            "${String.format(Locale.US, "%.1f", typicalSortMonth)}月"
        }

    fun formatAgeAtEpochDay(birthDay: Long, targetDay: Long): String {
        if (targetDay < birthDay) return "出生前"
        val birth = LocalDate.ofEpochDay(birthDay)
        val target = LocalDate.ofEpochDay(targetDay)
        val p = Period.between(birth, target)
        return when {
            p.years > 0 && p.months > 0 -> "${p.years}岁${p.months}个月"
            p.years > 0 && p.days > 0 -> "${p.years}岁零${p.days}天"
            p.years > 0 -> "${p.years}岁"
            p.months > 0 && p.days > 0 -> "${p.months}个月${p.days}天"
            p.months > 0 -> "${p.months}个月"
            else -> "${p.days}天"
        }
    }

    fun formatCompactAchievedAge(
        birthDay: Long,
        entryEpochMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val birth = LocalDate.ofEpochDay(birthDay)
        val date = Instant.ofEpochMilli(entryEpochMillis).atZone(zone).toLocalDate()
        if (date.isBefore(birth)) return "出生前"
        val p = Period.between(birth, date)
        return when {
            p.years > 0 && p.months > 0 -> "${p.years}岁${p.months}月"
            p.years > 0 -> "${p.years}岁"
            p.months > 0 && p.days > 0 -> "${p.months}月${p.days}天"
            p.months > 0 -> "${p.months}月"
            else -> "${p.days}天"
        }
    }

    private val NEGATION_PREFIXES = listOf("不会", "还没", "尚未", "不能", "没有", "未见", "尚未")

    fun isAgeBeforeBirth(birthDay: Long, targetDay: Long): Boolean = targetDay < birthDay

    fun isAgeBeyondReference(birthDay: Long, targetDay: Long): Boolean =
        ageMonthsAt(birthDay, targetDay) >= 36.5

    /**
     * 在宝宝的真实日记中查找是否已记录对应里程碑（精确标签或明确正向别名匹配，自动排除否定表述，取最早记录日期）。
     */
    fun matchAchievedEntry(
        item: DevelopmentalMilestoneRef,
        entries: List<DiaryEntry>,
    ): DiaryEntry? {
        val tagLower = item.diaryTag.trim().lowercase()
        val keywords = item.matchKeywords.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        return entries
            .asSequence()
            .filter { entry ->
                val raw = entry.milestone?.trim()?.lowercase().orEmpty()
                if (raw.isEmpty()) return@filter false
                if (NEGATION_PREFIXES.any { raw.contains(it) }) return@filter false
                raw == tagLower || raw.contains(tagLower) || keywords.any { raw.contains(it) }
            }
            .minWithOrNull(compareBy<DiaryEntry>({ it.effectiveCreatedAt() }, { it.syncId }, { it.id }))
    }

    fun formatAchievedAge(
        birthDay: Long,
        entryEpochMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val birth = LocalDate.ofEpochDay(birthDay)
        val date = Instant.ofEpochMilli(entryEpochMillis).atZone(zone).toLocalDate()
        if (date.isBefore(birth)) return "出生前"
        val p = Period.between(birth, date)
        return when {
            p.years > 0 && p.months > 0 -> "${p.years}岁${p.months}个月"
            p.years > 0 -> "${p.years}岁"
            p.months > 0 && p.days > 0 -> "${p.months}个月${p.days}天"
            p.months > 0 -> "${p.months}个月"
            else -> "${p.days}天"
        }
    }
}
