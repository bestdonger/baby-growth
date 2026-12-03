package com.family.babygrowth.ui.care

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CareHistoryDateRangePicker(
    initialStart: LocalDate?,
    initialEnd: LocalDate?,
    today: LocalDate,
    earliestDate: LocalDate?,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate, LocalDate) -> Unit,
) {
    val defaultStart = initialStart ?: today
    val defaultEnd = initialEnd ?: defaultStart
    val (normStart, normEnd) = CareHistoryHelper.normalizeRange(defaultStart, defaultEnd)

    var draftStart by remember { mutableStateOf(normStart) }
    var draftEnd by remember { mutableStateOf(normEnd) }
    var awaitingSecondTap by remember { mutableStateOf(false) }
    var displayedMonth by remember { mutableStateOf(YearMonth.from(normEnd)) }

    val maxMonth = YearMonth.from(today)
    val minMonth = earliestDate?.let { YearMonth.from(it) }?.let { if (it.isAfter(maxMonth)) maxMonth else it }
    val weekdays = remember { listOf("一", "二", "三", "四", "五", "六", "日") }

    fun applyQuickRange(start: LocalDate, end: LocalDate) {
        val (s, e) = CareHistoryHelper.normalizeRange(start, end)
        draftStart = s
        draftEnd = e
        awaitingSecondTap = false
        displayedMonth = YearMonth.from(e)
    }

    fun onDayClick(clicked: LocalDate) {
        if (clicked.isAfter(today)) return
        if (!awaitingSecondTap) {
            draftStart = clicked
            draftEnd = clicked
            awaitingSecondTap = true
        } else {
            val (s, e) = CareHistoryHelper.normalizeRange(draftStart, clicked)
            draftStart = s
            draftEnd = e
            awaitingSecondTap = false
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 20.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 16.dp),
            ) {
                Text(
                    text = "选择日期区间",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = CareHistoryHelper.formatRangeLabel(draftStart, draftEnd) +
                        if (awaitingSecondTap) " · 可再点一天组成区间" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                )

                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val quickOptions = buildList {
                        add("今天" to (today to today))
                        add("近 7 天" to (today.minusDays(6) to today))
                        add("近 30 天" to (today.minusDays(29) to today))
                        if (earliestDate != null) {
                            add("最早记录月" to CareHistoryHelper.firstMonthRange(earliestDate, today))
                        }
                    }
                    quickOptions.forEach { (label, range) ->
                        val isMatch = draftStart == range.first && draftEnd == range.second
                        FilterChip(
                            selected = isMatch,
                            onClick = { applyQuickRange(range.first, range.second) },
                            label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // 月份切换行
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val canPrev = minMonth == null || displayedMonth.isAfter(minMonth.minusMonths(12))
                    IconButton(
                        enabled = canPrev,
                        onClick = { displayedMonth = displayedMonth.minusMonths(1) },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "上个月")
                    }
                    Text(
                        text = "${displayedMonth.year}年 ${displayedMonth.monthValue}月",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    val canNext = displayedMonth.isBefore(maxMonth)
                    IconButton(
                        enabled = canNext,
                        onClick = { displayedMonth = displayedMonth.plusMonths(1) },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "下个月")
                    }
                }

                Spacer(Modifier.height(6.dp))

                // 星期表头（与下方第一行日期严格分离 10dp，杜绝任何选中态遮挡）
                Row(modifier = Modifier.fillMaxWidth()) {
                    weekdays.forEach { dayName ->
                        Text(
                            text = dayName,
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // 月历日期网格（固定 44dp 行高，36dp 选中圆居中，永不与表头或邻行重叠）
                val firstOfMonth = displayedMonth.atDay(1)
                val leadingBlanks = firstOfMonth.dayOfWeek.value - 1 // Monday=1 -> 0
                val daysInMonth = displayedMonth.lengthOfMonth()
                val totalCells = leadingBlanks + daysInMonth
                val rowCount = (totalCells + 6) / 7

                val rangeBgColor = MaterialTheme.colorScheme.primaryContainer
                val endpointBgColor = MaterialTheme.colorScheme.primary
                val endpointTextColor = MaterialTheme.colorScheme.onPrimary
                val inRangeTextColor = MaterialTheme.colorScheme.onPrimaryContainer
                val normalTextColor = MaterialTheme.colorScheme.onSurface
                val disabledTextColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f)
                val todayRingColor = MaterialTheme.colorScheme.primary

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (row in 0 until rowCount) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            for (col in 0 until 7) {
                                val cellIndex = row * 7 + col
                                val dayNum = cellIndex - leadingBlanks + 1
                                if (dayNum !in 1..daysInMonth) {
                                    Box(modifier = Modifier.weight(1f).fillMaxHeight())
                                } else {
                                    val date = displayedMonth.atDay(dayNum)
                                    val isFuture = date.isAfter(today)
                                    val isStart = date == draftStart
                                    val isEnd = date == draftEnd
                                    val isSingle = isStart && isEnd
                                    val isInBetween = !isStart && !isEnd && date.isAfter(draftStart) && date.isBefore(draftEnd)
                                    val isToday = date == today

                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .semantics {
                                                contentDescription = "${date.monthValue}月${date.dayOfMonth}日" +
                                                    when {
                                                        isSingle -> "，已选当天"
                                                        isStart -> "，区间开始"
                                                        isEnd -> "，区间结束"
                                                        isInBetween -> "，区间内"
                                                        isFuture -> "，不可选"
                                                        else -> ""
                                                    }
                                            }
                                            .clickable(
                                                enabled = !isFuture,
                                                role = Role.Button,
                                                onClick = { onDayClick(date) },
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        // 连续区间背景带（仅跨天区间显示）
                                        if (!isSingle && (isStart || isEnd || isInBetween)) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(36.dp),
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .fillMaxHeight()
                                                        .background(if (isInBetween || isEnd) rangeBgColor else Color.Transparent),
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .fillMaxHeight()
                                                        .background(if (isInBetween || isStart) rangeBgColor else Color.Transparent),
                                                )
                                            }
                                        }

                                        // 选中端点实心圆 / 今日边框（作为背景层独立绘制，文字不受 36dp 裁切，大字号下依然清晰完整）
                                        if (isStart || isEnd || isToday) {
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(CircleShape)
                                                    .then(
                                                        when {
                                                            isStart || isEnd -> Modifier.background(endpointBgColor)
                                                            else -> Modifier.border(1.5.dp, todayRingColor, CircleShape)
                                                        }
                                                    ),
                                            )
                                        }
                                        Text(
                                            text = dayNum.toString(),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (isStart || isEnd || isToday) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 1,
                                            color = when {
                                                isFuture -> disabledTextColor
                                                isStart || isEnd -> endpointTextColor
                                                isInBetween -> inRangeTextColor
                                                isToday -> todayRingColor
                                                else -> normalTextColor
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("取消")
                    }
                    Button(
                        onClick = { onConfirm(draftStart, draftEnd) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = if (draftStart == draftEnd) {
                                "查看 ${draftStart.monthValue}月${draftStart.dayOfMonth}日"
                            } else {
                                "查看 ${draftStart.monthValue}/${draftStart.dayOfMonth}~${draftEnd.monthValue}/${draftEnd.dayOfMonth}"
                            },
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}
