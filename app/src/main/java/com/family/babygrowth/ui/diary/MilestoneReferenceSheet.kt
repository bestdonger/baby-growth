package com.family.babygrowth.ui.diary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.family.babygrowth.data.DevelopmentalMilestoneCatalog
import com.family.babygrowth.data.DevelopmentalMilestoneRef
import com.family.babygrowth.data.MilestoneDomain
import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.ui.components.KeepsakeSurfaceCard
import com.family.babygrowth.ui.theme.AppSemanticColors
import com.family.babygrowth.ui.theme.AppTheme
import kotlinx.coroutines.launch
import java.time.LocalDate

private val TimelineExpandEnter = expandVertically(
    expandFrom = Alignment.Top,
    clip = true,
    animationSpec = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
        visibilityThreshold = IntSize(1, 1),
    ),
) + fadeIn(animationSpec = tween(durationMillis = 140))

private val TimelineCollapseExit = shrinkVertically(
    shrinkTowards = Alignment.Top,
    clip = true,
    animationSpec = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
        visibilityThreshold = IntSize(1, 1),
    ),
) + fadeOut(animationSpec = tween(durationMillis = 100))

private sealed interface TimelineListEntry {
    val key: String

    data class MilestoneRow(
        val item: DevelopmentalMilestoneRef,
        val showMonthTick: Boolean,
        val isFirst: Boolean,
        val isLast: Boolean,
    ) : TimelineListEntry {
        override val key: String = "ms_${item.id}"
    }

    data class CurrentAgeDivider(
        val label: String,
        val isFirst: Boolean,
        val isLast: Boolean,
    ) : TimelineListEntry {
        override val key: String = "current_age_divider"
    }
}

@Composable
fun MilestoneReferenceEntryCard(
    childBirthDay: Long,
    entries: List<DiaryEntry>,
    todayEpochDay: Long = LocalDate.now().toEpochDay(),
    onOpenGuide: () -> Unit,
) {
    val achievedCount = remember(entries) {
        DevelopmentalMilestoneCatalog.ITEMS.count { item ->
            DevelopmentalMilestoneCatalog.matchAchievedEntry(item, entries) != null
        }
    }
    val totalCount = DevelopmentalMilestoneCatalog.ITEMS.size
    val ageText = remember(childBirthDay, todayEpochDay) {
        DevelopmentalMilestoneCatalog.formatAgeAtEpochDay(childBirthDay, todayEpochDay)
    }
    val sem = AppTheme.colors
    KeepsakeSurfaceCard(
        onClick = onOpenGuide,
        shape = RoundedCornerShape(16.dp),
        accentWash = sem.brandContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = "0–36 月发育里程碑时间线",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = "宝宝 $ageText · 已记录 $achievedCount / $totalCount 项",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "查看 ›",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MilestoneReferenceSheet(
    childBirthDay: Long,
    focusEpochDay: Long,
    entries: List<DiaryEntry>,
    pickerMode: Boolean = false,
    onDismiss: () -> Unit,
    onSelectMilestoneTag: (DevelopmentalMilestoneRef) -> Unit,
    onOpenAchievedEntry: ((DiaryEntry) -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val isBeforeBirth = remember(childBirthDay, focusEpochDay) {
        DevelopmentalMilestoneCatalog.isAgeBeforeBirth(childBirthDay, focusEpochDay)
    }
    val isBeyondReference = remember(childBirthDay, focusEpochDay) {
        DevelopmentalMilestoneCatalog.isAgeBeyondReference(childBirthDay, focusEpochDay)
    }
    val ageMonths = remember(childBirthDay, focusEpochDay) {
        DevelopmentalMilestoneCatalog.calendarAgeMonthsAt(childBirthDay, focusEpochDay)
    }
    val ageText = remember(childBirthDay, focusEpochDay) {
        DevelopmentalMilestoneCatalog.formatAgeAtEpochDay(childBirthDay, focusEpochDay)
    }

    var selectedDomain by rememberSaveable { mutableStateOf<MilestoneDomain?>(null) }
    var onlyUnachieved by rememberSaveable { mutableStateOf(false) }
    var expandedItemId by rememberSaveable { mutableStateOf<String?>(null) }

    val achievedById = remember(entries) {
        DevelopmentalMilestoneCatalog.ITEMS.associate { item ->
            item.id to DevelopmentalMilestoneCatalog.matchAchievedEntry(item, entries)
        }
    }
    val achievedIds = remember(achievedById) {
        achievedById.filterValues { it != null }.keys
    }

    val timelineItems = remember(selectedDomain, onlyUnachieved, achievedIds, pickerMode) {
        DevelopmentalMilestoneCatalog.timelineItems(
            domain = selectedDomain,
            onlyUnachieved = !pickerMode && onlyUnachieved,
            achievedIds = achievedIds,
        )
    }

    val showCurrentAgeMarker = !isBeforeBirth && !isBeyondReference && timelineItems.isNotEmpty()
    val timelineRows = remember(timelineItems, showCurrentAgeMarker, ageMonths, ageText, pickerMode) {
        if (timelineItems.isEmpty()) {
            emptyList()
        } else {
            val insertIdx = if (showCurrentAgeMarker) {
                DevelopmentalMilestoneCatalog.currentAgeMarkerInsertionIndex(timelineItems, ageMonths)
            } else {
                -1
            }
            val dividerLabel = if (pickerMode) "当天 · $ageText" else "当前 · $ageText"
            val totalRowCount = timelineItems.size + if (showCurrentAgeMarker) 1 else 0
            buildList(totalRowCount) {
                var rowIdx = 0
                timelineItems.forEachIndexed { idx, item ->
                    if (showCurrentAgeMarker && idx == insertIdx) {
                        add(
                            TimelineListEntry.CurrentAgeDivider(
                                label = dividerLabel,
                                isFirst = rowIdx == 0,
                                isLast = rowIdx == totalRowCount - 1,
                            ),
                        )
                        rowIdx++
                    }
                    val showTick = idx == 0 || timelineItems[idx - 1].typicalSortMonth != item.typicalSortMonth
                    add(
                        TimelineListEntry.MilestoneRow(
                            item = item,
                            showMonthTick = showTick,
                            isFirst = rowIdx == 0,
                            isLast = rowIdx == totalRowCount - 1,
                        ),
                    )
                    rowIdx++
                }
                if (showCurrentAgeMarker && insertIdx == timelineItems.size) {
                    add(
                        TimelineListEntry.CurrentAgeDivider(
                            label = dividerLabel,
                            isFirst = rowIdx == 0,
                            isLast = rowIdx == totalRowCount - 1,
                        ),
                    )
                }
            }
        }
    }

    val markerLazyIndex = remember(timelineRows) {
        timelineRows.indexOfFirst { it is TimelineListEntry.CurrentAgeDivider }
    }

    var didInitialScroll by remember { mutableStateOf(false) }
    LaunchedEffect(markerLazyIndex) {
        if (!didInitialScroll && markerLazyIndex >= 0) {
            listState.scrollToItem((markerLazyIndex - 1).coerceAtLeast(0))
            didInitialScroll = true
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.90f)
                .padding(horizontal = 16.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (pickerMode) "选里程碑标签" else "发育里程碑时间线",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = when {
                            isBeforeBirth -> "出生前日期 · 可自由浏览 0–36 月参考"
                            isBeyondReference -> "$ageText · 已记 ${achievedIds.size}/${DevelopmentalMilestoneCatalog.ITEMS.size} 项"
                            pickerMode -> "当天 $ageText · 点击右侧选用"
                            else -> "宝宝 $ageText · 已记 ${achievedIds.size}/${DevelopmentalMilestoneCatalog.ITEMS.size} 项"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (markerLazyIndex >= 0) {
                        TextButton(
                            onClick = {
                                scope.launch {
                                    listState.animateScrollToItem((markerLazyIndex - 1).coerceAtLeast(0))
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text("回到当前", maxLines = 1)
                        }
                    }
                    TextButton(
                        onClick = onDismiss,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text("关闭", maxLines = 1)
                    }
                }
            }

            // 单行零跳动筛选条
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                item(key = "filter_all") {
                    val isSelected = selectedDomain == null && (!onlyUnachieved || pickerMode)
                    TimelineFilterPill(
                        label = "全部",
                        selected = isSelected,
                        onClick = {
                            selectedDomain = null
                            onlyUnachieved = false
                        },
                    )
                }
                if (!pickerMode) {
                    item(key = "filter_unachieved") {
                        TimelineFilterPill(
                            label = "待记录",
                            selected = onlyUnachieved,
                            onClick = { onlyUnachieved = !onlyUnachieved },
                        )
                    }
                }
                items(MilestoneDomain.entries, key = { "domain_${it.name}" }) { domain ->
                    val isSelected = selectedDomain == domain
                    TimelineFilterPill(
                        label = domain.label,
                        selected = isSelected,
                        onClick = { selectedDomain = if (isSelected) null else domain },
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = 2.dp, bottom = 28.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                if (timelineRows.isEmpty()) {
                    item(key = "empty_timeline") {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp),
                        ) {
                            Text(
                                text = if (onlyUnachieved) "当前领域下的里程碑已全部记录啦" else "当前筛选下暂无条目",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(
                                onClick = {
                                    selectedDomain = null
                                    onlyUnachieved = false
                                },
                            ) {
                                Text("查看全部里程碑", maxLines = 1)
                            }
                        }
                    }
                } else {
                    items(timelineRows, key = { it.key }) { entry ->
                        when (entry) {
                            is TimelineListEntry.CurrentAgeDivider -> {
                                CurrentAgeTimelineDivider(
                                    label = entry.label,
                                    isFirst = entry.isFirst,
                                    isLast = entry.isLast,
                                )
                            }
                            is TimelineListEntry.MilestoneRow -> {
                                val achieved = achievedById[entry.item.id]
                                MilestoneTimelineRow(
                                    item = entry.item,
                                    showMonthTick = entry.showMonthTick,
                                    isFirst = entry.isFirst,
                                    isLast = entry.isLast,
                                    childBirthDay = childBirthDay,
                                    achievedEntry = achieved,
                                    pickerMode = pickerMode,
                                    expanded = expandedItemId == entry.item.id,
                                    onToggleExpand = {
                                        expandedItemId = if (expandedItemId == entry.item.id) null else entry.item.id
                                    },
                                    onSelectTag = { onSelectMilestoneTag(entry.item) },
                                    onOpenAchieved = { target -> onOpenAchievedEntry?.invoke(target) },
                                )
                            }
                        }
                    }
                }

                item(key = "disclaimer") {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "参考来源：世界卫生组织（WHO 6 项大运动窗口）、国家卫健委《3岁以下婴幼儿健康养育照护指南（试行）》及预警征象、CDC/AAP 2022 修订版（≥75% 达标口径）、中华口腔医学会乳牙萌出参考。\n" +
                                "每个宝宝发育节奏存在个体差异，本参考仅用于家庭日常观察与记录，不替代专业儿保评估；早产宝宝 2 岁内建议按矫正月龄对照。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        leadingIcon = null,
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = MaterialTheme.colorScheme.outlineVariant,
        ),
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

@Composable
private fun CurrentAgeTimelineDivider(
    label: String,
    isFirst: Boolean,
    isLast: Boolean,
) {
    val railColor = MaterialTheme.colorScheme.outlineVariant
    val primary = MaterialTheme.colorScheme.primary
    Box(modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.matchParentSize()) {
            Canvas(
                modifier = Modifier
                    .width(58.dp)
                    .fillMaxHeight()
                    .align(Alignment.TopStart),
            ) {
                val x = 50.dp.toPx()
                val cy = size.height / 2f
                val stroke = 1.5.dp.toPx()
                if (!isFirst) {
                    drawLine(color = railColor, start = Offset(x, 0f), end = Offset(x, cy), strokeWidth = stroke)
                }
                if (!isLast) {
                    drawLine(color = railColor, start = Offset(x, cy), end = Offset(x, size.height), strokeWidth = stroke)
                }
                drawCircle(color = primary, radius = 4.dp.toPx(), center = Offset(x, cy))
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 58.dp, top = 6.dp, bottom = 6.dp),
        ) {
            HorizontalDivider(
                modifier = Modifier.width(14.dp),
                thickness = 1.5.dp,
                color = primary.copy(alpha = 0.5f),
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            HorizontalDivider(
                modifier = Modifier.weight(1f),
                thickness = 1.5.dp,
                color = primary.copy(alpha = 0.5f),
            )
        }
    }
}

@Composable
private fun MilestoneTimelineRow(
    item: DevelopmentalMilestoneRef,
    showMonthTick: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    childBirthDay: Long,
    achievedEntry: DiaryEntry?,
    pickerMode: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onSelectTag: () -> Unit,
    onOpenAchieved: (DiaryEntry) -> Unit,
) {
    val sem = AppTheme.colors
    val railColor = MaterialTheme.colorScheme.outlineVariant
    val (domainFg, domainBg) = domainAccentPair(item.domain, sem)
    val tickText = remember(item.typicalSortMonth) {
        DevelopmentalMilestoneCatalog.formatMonthTick(item.typicalSortMonth)
    }

    // 用 Box + matchParentSize 替代 Row(IntrinsicSize.Min)，让右侧卡片决定每帧真实高度，
    // 消除 AnimatedVisibility 展开/收起时外层固有高度跳变导致的下方项僵硬位移。
    Box(modifier = Modifier.fillMaxWidth()) {
        // 左侧时间轴轨道：按父 Box 实时高度逐帧贴合绘制，零延迟零断缝
        Box(modifier = Modifier.matchParentSize()) {
            Canvas(
                modifier = Modifier
                    .width(58.dp)
                    .fillMaxHeight()
                    .align(Alignment.TopStart),
            ) {
                val x = 50.dp.toPx()
                val nodeY = 27.dp.toPx().coerceAtMost(size.height / 2f)
                val stroke = 1.5.dp.toPx()
                if (!isFirst) {
                    drawLine(color = railColor, start = Offset(x, 0f), end = Offset(x, nodeY), strokeWidth = stroke)
                }
                if (!isLast) {
                    drawLine(color = railColor, start = Offset(x, nodeY), end = Offset(x, size.height), strokeWidth = stroke)
                }
                if (achievedEntry == null) {
                    drawCircle(color = domainBg, radius = 6.dp.toPx(), center = Offset(x, nodeY))
                    drawCircle(color = domainFg, radius = 3.8.dp.toPx(), center = Offset(x, nodeY))
                }
            }
            if (showMonthTick) {
                Text(
                    text = tickText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .width(42.dp)
                        .padding(top = 19.dp),
                )
            }
            if (achievedEntry != null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset(x = 43.dp, y = 20.dp)
                        .size(14.dp)
                        .background(sem.statusDone, CircleShape),
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "已记录",
                        tint = sem.onStatusDone,
                        modifier = Modifier.size(10.dp),
                    )
                }
            }
        }

        // 右侧双行高密度内容卡（点击展开/收起详情）
        Surface(
            onClick = onToggleExpand,
            shape = RoundedCornerShape(12.dp),
            color = if (expanded) {
                MaterialTheme.colorScheme.surfaceContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 58.dp, top = 3.dp, bottom = 3.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 7.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (!item.warningNote.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = sem.accentPaidBg,
                                ) {
                                    Text(
                                        text = "提示",
                                        fontSize = 10.sp,
                                        lineHeight = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = sem.accentPaid,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                    )
                                }
                            }
                        }
                        val metaLine = remember(item.domain, item.compactWindowText, domainFg) {
                            buildAnnotatedString {
                                withStyle(SpanStyle(color = domainFg, fontWeight = FontWeight.SemiBold)) {
                                    append(item.domain.label)
                                }
                                append(" · ")
                                append(item.compactWindowText)
                            }
                        }
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    // 右侧紧凑操作胶囊（Surface onClick 自动满足 48dp 无障碍触控区）
                    when {
                        pickerMode -> {
                            Surface(
                                onClick = onSelectTag,
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Text(
                                    text = "选用",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }
                        achievedEntry != null -> {
                            val achievedCreatedAt = achievedEntry.effectiveCreatedAt()
                            val compactAge = remember(childBirthDay, achievedCreatedAt) {
                                DevelopmentalMilestoneCatalog.formatCompactAchievedAge(childBirthDay, achievedCreatedAt)
                            }
                            Surface(
                                onClick = { onOpenAchieved(achievedEntry) },
                                shape = RoundedCornerShape(999.dp),
                                color = sem.statusDoneBg,
                            ) {
                                Text(
                                    text = "已记·$compactAge",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = sem.statusDone,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                )
                            }
                        }
                        else -> {
                            Surface(
                                onClick = onSelectTag,
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                            ) {
                                Text(
                                    text = "去记录",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = expanded,
                    enter = TimelineExpandEnter,
                    exit = TimelineCollapseExit,
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        HorizontalDivider(
                            modifier = Modifier.padding(top = 7.dp, bottom = 1.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        )
                        Text(
                            text = item.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "${item.typicalRangeText} · ${item.sourceTag}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                        )
                        if (!item.warningNote.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = sem.accentPaidBg,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "儿保关注提示：${item.warningNote}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = sem.accentPaid,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                )
                            }
                        }
                        Text(
                            text = if (achievedEntry != null && !pickerMode) {
                                "日记标签：#${item.diaryTag} · 点击右侧「已记」可查看对应日记"
                            } else {
                                "日记标签：#${item.diaryTag}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private fun domainAccentPair(
    domain: MilestoneDomain,
    sem: AppSemanticColors,
): Pair<Color, Color> = when (domain) {
    MilestoneDomain.GROSS_MOTOR -> sem.accentMilk to sem.accentMilkBg
    MilestoneDomain.FINE_MOTOR -> sem.accentSolid to sem.accentSolidBg
    MilestoneDomain.LANGUAGE -> sem.statusUpcoming to sem.statusUpcomingBg
    MilestoneDomain.SOCIAL_COGNITIVE -> sem.accentSleep to sem.accentSleepBg
    MilestoneDomain.TEETHING -> sem.accentDiaper to sem.accentDiaperBg
}
