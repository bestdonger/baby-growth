package com.family.babygrowth.ui.diary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.family.babygrowth.data.DevelopmentalMilestoneCatalog
import com.family.babygrowth.data.DevelopmentalMilestoneRef
import com.family.babygrowth.data.MilestoneAgeStage
import com.family.babygrowth.data.MilestoneDomain
import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.ui.theme.AppTheme
import java.time.LocalDate

@Composable
fun MilestoneReferenceEntryCard(
    childBirthDay: Long,
    entries: List<DiaryEntry>,
    todayEpochDay: Long = LocalDate.now().toEpochDay(),
    onOpenGuide: () -> Unit,
) {
    val ageMonths = remember(childBirthDay, todayEpochDay) {
        DevelopmentalMilestoneCatalog.ageMonthsAt(childBirthDay, todayEpochDay)
    }
    val currentStage = remember(ageMonths) {
        DevelopmentalMilestoneCatalog.recommendedStageForAge(ageMonths)
    }
    val achievedCount = remember(entries) {
        DevelopmentalMilestoneCatalog.ITEMS.count { item ->
            DevelopmentalMilestoneCatalog.matchAchievedEntry(item, entries) != null
        }
    }
    val totalCount = DevelopmentalMilestoneCatalog.ITEMS.size
    Surface(
        onClick = onOpenGuide,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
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
                    text = "0–36 月龄发育里程碑参考",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = "当前参考阶段：${currentStage.label} · 已记录 $achievedCount / $totalCount 项（WHO · 国家卫健委 · CDC 2022）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "查看 ›",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    val isBeforeBirth = remember(childBirthDay, focusEpochDay) {
        DevelopmentalMilestoneCatalog.isAgeBeforeBirth(childBirthDay, focusEpochDay)
    }
    val isBeyondReference = remember(childBirthDay, focusEpochDay) {
        DevelopmentalMilestoneCatalog.isAgeBeyondReference(childBirthDay, focusEpochDay)
    }
    val ageMonths = remember(childBirthDay, focusEpochDay) {
        DevelopmentalMilestoneCatalog.ageMonthsAt(childBirthDay, focusEpochDay)
    }
    val recommendedStage = remember(ageMonths) {
        DevelopmentalMilestoneCatalog.recommendedStageForAge(ageMonths)
    }
    val currentStageBadgeTarget = if (isBeforeBirth || isBeyondReference) null else recommendedStage

    var selectedStage by remember(recommendedStage) { mutableStateOf(recommendedStage) }
    var selectedDomain by remember { mutableStateOf<MilestoneDomain?>(null) }

    val stageRowState = rememberLazyListState()
    LaunchedEffect(recommendedStage) {
        val idx = MilestoneAgeStage.entries.indexOf(recommendedStage).coerceAtLeast(0)
        stageRowState.scrollToItem(idx)
    }

    val filteredItems = remember(selectedStage, selectedDomain) {
        DevelopmentalMilestoneCatalog.itemsForStage(selectedStage, selectedDomain)
    }
    val achievedById = remember(entries) {
        DevelopmentalMilestoneCatalog.ITEMS.associate { item ->
            item.id to DevelopmentalMilestoneCatalog.matchAchievedEntry(item, entries)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .padding(horizontal = 16.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (pickerMode) "按月龄选择发育里程碑" else "0–36 月龄发育里程碑参考",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = when {
                            isBeforeBirth -> "所选日期在出生前（可自由浏览 0–36 月参考）"
                            isBeyondReference -> "约 ${"%.1f".format(ageMonths)} 月龄（已超出 0–36 月参考范围）"
                            else -> "当前定位：${recommendedStage.label}阶段（约 ${"%.1f".format(ageMonths)} 月龄）"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text("关闭")
                }
            }

            // 月龄阶段横向切换
            LazyRow(
                state = stageRowState,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(MilestoneAgeStage.entries, key = { it.id }) { stage ->
                    val isRecommended = stage == currentStageBadgeTarget
                    FilterChip(
                        selected = selectedStage == stage,
                        onClick = { selectedStage = stage },
                        label = {
                            Text(
                                text = if (isRecommended) "${stage.label} · 当前" else stage.label,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        },
                    )
                }
            }

            // 领域筛选
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                FilterChip(
                    selected = selectedDomain == null,
                    onClick = { selectedDomain = null },
                    label = { Text("全部领域", style = MaterialTheme.typography.labelSmall) },
                )
                MilestoneDomain.entries.forEach { domain ->
                    FilterChip(
                        selected = selectedDomain == domain,
                        onClick = { selectedDomain = if (selectedDomain == domain) null else domain },
                        label = { Text(domain.label, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }

            HorizontalDivider()

            LazyColumn(
                contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                if (filteredItems.isEmpty()) {
                    item(key = "empty_stage_domain") {
                        Text(
                            text = "该月龄阶段在当前领域下暂无专项条目，可切换「全部领域」查看。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 20.dp),
                        )
                    }
                } else {
                    items(filteredItems, key = { it.id }) { item ->
                        MilestoneReferenceItemCard(
                            item = item,
                            childBirthDay = childBirthDay,
                            achievedEntry = achievedById[item.id],
                            pickerMode = pickerMode,
                            onSelectTag = { onSelectMilestoneTag(item) },
                            onOpenAchieved = { entry -> onOpenAchievedEntry?.invoke(entry) },
                        )
                    }
                }

                item(key = "disclaimer") {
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
private fun MilestoneReferenceItemCard(
    item: DevelopmentalMilestoneRef,
    childBirthDay: Long,
    achievedEntry: DiaryEntry?,
    pickerMode: Boolean,
    onSelectTag: () -> Unit,
    onOpenAchieved: (DiaryEntry) -> Unit,
) {
    val sem = AppTheme.colors
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(14.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = item.domain.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            Text(
                text = "${item.typicalRangeText} · ${item.sourceTag}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
            )

            Text(
                text = item.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (!item.warningNote.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = sem.accentPaidBg,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "关注提示：${item.warningNote}",
                        style = MaterialTheme.typography.labelSmall,
                        color = sem.accentPaid,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            Spacer(Modifier.height(2.dp))

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (achievedEntry != null) {
                    val ageLabel = remember(childBirthDay, achievedEntry.time) {
                        DevelopmentalMilestoneCatalog.formatAchievedAge(childBirthDay, achievedEntry.time)
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = sem.accentFreeBg,
                    ) {
                        Text(
                            text = "已记录 · $ageLabel",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = sem.accentFree,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                } else {
                    Text(
                        text = "标签：${item.diaryTag}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                when {
                    pickerMode -> {
                        FilledTonalButton(
                            onClick = onSelectTag,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Text("选用标签", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    achievedEntry != null -> {
                        TextButton(onClick = { onOpenAchieved(achievedEntry) }) {
                            Text("查看日记")
                        }
                    }
                    else -> {
                        FilledTonalButton(
                            onClick = onSelectTag,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Text("去记录", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}
