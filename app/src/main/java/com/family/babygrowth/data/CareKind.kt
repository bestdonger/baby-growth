package com.family.babygrowth.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.Period
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

object CareKind {
    const val BREAST = "BREAST"
    const val BOTTLE = "BOTTLE"
    const val FORMULA = "FORMULA"
    const val SOLID = "SOLID"
    const val SLEEP = "SLEEP"
    const val DIAPER = "DIAPER"

    fun label(kind: String): String = when (kind) {
        BREAST -> "母乳"
        BOTTLE, FORMULA -> "奶粉"
        SOLID -> "辅食"
        SLEEP -> "睡眠"
        DIAPER -> "换尿布"
        else -> kind
    }

    fun isMilk(kind: String): Boolean = kind == BREAST || kind == BOTTLE || kind == FORMULA

    fun sideLabel(side: String?): String = when (side) {
        "L" -> "左侧"
        "R" -> "右侧"
        "B" -> "双侧"
        else -> ""
    }

    fun diaperLabel(diaper: String?): String = when (diaper) {
        "WET" -> "嘘嘘"
        "DIRTY" -> "便便"
        "BOTH" -> "嘘嘘+便便"
        else -> ""
    }
}

object Milestones {
    val PRESETS = listOf(
        "出生啦",
        "满月",
        "百天",
        "第一次微笑",
        "第一次抬头",
        "第一次翻身",
        "第一次抓握",
        "第一颗乳牙",
        "第一次吃辅食",
        "第一次独坐",
        "第一次爬行",
        "第一次扶站",
        "第一次拍手",
        "第一次挥手再见",
        "第一次用吸管杯",
        "第一次叫妈妈",
        "第一次叫爸爸",
        "第一次站立",
        "第一次迈步",
        "第一次长出磨牙",
        "一周岁",
    )
}

object Formatters {
    private val dateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val dateShortFmt = DateTimeFormatter.ofPattern("MM月dd日")
    private val dateTimeFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val dateTimeSecondsFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
    private val timeSecondsFmt = DateTimeFormatter.ofPattern("HH:mm:ss")

    fun date(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).format(dateFmt)
    fun date(d: LocalDate): String = d.format(dateFmt)
    fun dateShort(d: LocalDate): String = d.format(dateShortFmt)
    fun dateTime(epochMillis: Long): String =
        Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(dateTimeFmt)
    fun dateTimeWithSeconds(epochMillis: Long, zoneId: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(epochMillis).atZone(zoneId).format(dateTimeSecondsFmt)
    fun time(epochMillis: Long): String =
        Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(timeFmt)
    fun timeWithSeconds(epochMillis: Long, zoneId: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(epochMillis).atZone(zoneId).format(timeSecondsFmt)

    /**
     * 统一计算日记编辑预览与落库的精确毫秒时间（含 HH:mm:ss）：
     * - 编辑已有日记且日期未改：原样保留 originalTimeMillis；
     * - 编辑已有日记且日期改动：将原本地钟点（时分秒毫秒）合并到 selectedDate，保持展示与落库一致；
     * - 新建日记：单次取 nowInstant，选今天直接用 nowInstant，补记历史日期则用 selectedDate + 当前本地钟点。
     */
    fun resolveDiaryTimeMillis(
        originalTimeMillis: Long?,
        selectedDate: LocalDate,
        nowInstant: Instant = Instant.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Long {
        if (originalTimeMillis != null) {
            val origZdt = Instant.ofEpochMilli(originalTimeMillis).atZone(zoneId)
            if (origZdt.toLocalDate() == selectedDate) return originalTimeMillis
            return atDatePreservingCalendarDay(selectedDate, origZdt.toLocalTime(), zoneId)
        }
        val nowZdt = nowInstant.atZone(zoneId)
        return if (nowZdt.toLocalDate() == selectedDate) {
            nowInstant.toEpochMilli()
        } else {
            atDatePreservingCalendarDay(selectedDate, nowZdt.toLocalTime(), zoneId)
        }
    }

    private fun atDatePreservingCalendarDay(
        selectedDate: LocalDate,
        localTime: LocalTime,
        zoneId: ZoneId,
    ): Long {
        val resolved = selectedDate.atTime(localTime).atZone(zoneId)
        if (resolved.toLocalDate() == selectedDate) {
            return resolved.toInstant().toEpochMilli()
        }
        // 极少数跨午夜夏令时跳时缺口（如 America/Nuuk 23:00 跳至次日 00:00）回退到所选日期最后一个有效时刻
        return selectedDate.plusDays(1).atStartOfDay(zoneId).toInstant().minusSeconds(1).toEpochMilli()
    }

    fun durationMinutes(minutes: Long): String {
        val m = minutes.coerceAtLeast(0)
        val h = m / 60
        val rem = m % 60
        return when {
            h == 0L -> "${rem}分钟"
            rem == 0L -> "${h}小时"
            else -> "${h}小时${rem}分"
        }
    }

    fun timerSeconds(totalSeconds: Long): String {
        val s = totalSeconds.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
    }

    fun ageText(birthDay: Long, onDate: LocalDate = LocalDate.now()): String {
        val birth = LocalDate.ofEpochDay(birthDay)
        if (onDate.isBefore(birth)) return "即将到来"
        val totalDays = ChronoUnit.DAYS.between(birth, onDate)
        if (totalDays == 0L) return "今天出生"
        if (totalDays < 30) return "出生第${totalDays}天"
        val p = Period.between(birth, onDate)
        return when {
            p.years == 0 -> "${p.months}个月${if (p.days > 0) "${p.days}天" else ""}"
            p.months == 0 -> "${p.years}岁${if (p.days > 0) "${p.days}天" else ""}"
            else -> "${p.years}岁${p.months}个月"
        }
    }

    fun startOfTodayMillis(): Long =
        LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
}
