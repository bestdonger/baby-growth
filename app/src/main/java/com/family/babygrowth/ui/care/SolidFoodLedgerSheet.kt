package com.family.babygrowth.ui.care

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.SolidFoodLedger
import com.family.babygrowth.data.SolidFoodSummary
import com.family.babygrowth.data.SolidLedgerFilter
import com.family.babygrowth.data.SolidLedgerSnapshot
import com.family.babygrowth.data.SolidReaction
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.ui.components.EmptyPlaceholder
import com.family.babygrowth.ui.components.StatusBadge
import com.family.babygrowth.ui.theme.AppTheme

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SolidFoodLedgerSheet(
    snapshot: SolidLedgerSnapshot,
    onEditMeal: (CareLog) -> Unit,
    onAddSolidMeal: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sem = AppTheme.colors
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(SolidLedgerFilter.ALL) }
    var expandedFoodKey by remember { mutableStateOf<String?>(null) }

    val searchRes = remember(snapshot, query, filter) {
        SolidFoodLedger.filterAndSearch(snapshot, query, filter)
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    Text("辅食排敏台账", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "已尝 ${snapshot.foods.size} 种食材 · 共 ${snapshot.totalSolidMeals} 餐（客观事实记录，不作医疗诊断）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onAddSolidMeal) {
                    Text("+ 记辅食", fontWeight = FontWeight.SemiBold)
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("搜索食材名或旧备注（如：蛋黄、南瓜）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SolidLedgerFilter.entries.forEach { f ->
                    val countSuffix = when (f) {
                        SolidLedgerFilter.ALL -> " (${snapshot.foods.size})"
                        SolidLedgerFilter.FIRST_TRY -> ""
                        SolidLedgerFilter.WITH_REACTION -> {
                            val n = snapshot.foods.count { it.hasAnyAdverseReaction } +
                                snapshot.untaggedLegacyLogs.count { SolidReaction.isAdverse(it.solidDetails?.reaction) }
                            if (n > 0) " ($n)" else ""
                        }
                        SolidLedgerFilter.UNTAGGED -> {
                            val n = snapshot.untaggedLegacyLogs.size
                            if (n > 0) " ($n)" else ""
                        }
                    }
                    FilterChip(
                        selected = filter == f,
                        onClick = { filter = f },
                        label = { Text("${f.label}$countSuffix", style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                if (searchRes.foods.isEmpty() && searchRes.untaggedLegacyLogs.isEmpty()) {
                    item(key = "ledger_empty") {
                        EmptyPlaceholder(
                            title = if (query.isNotBlank()) "已标注记录中未见「${query.trim()}」" else "暂无匹配的辅食记录",
                            subtitle = if (query.isNotBlank()) {
                                "可检查拼写，或点击右上角「+ 记辅食」为宝宝记录首次尝试。"
                            } else {
                                "记录辅食时选择食材与观察到的反应，即可在此自动生成排敏台账。"
                            },
                        )
                    }
                } else {
                    if (query.isNotBlank() && searchRes.foods.isEmpty() && searchRes.untaggedLegacyLogs.isNotEmpty()) {
                        item(key = "untagged_only_hint") {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "已标注记录中未见「${query.trim()}」，以下未标注旧备注中包含相关关键词：",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }
                    }

                    items(searchRes.foods, key = { "food_${it.key}" }) { summary ->
                        SolidFoodSummaryCard(
                            summary = summary,
                            expanded = expandedFoodKey == summary.key,
                            onToggleExpand = {
                                expandedFoodKey = if (expandedFoodKey == summary.key) null else summary.key
                            },
                            onEditMeal = onEditMeal,
                        )
                    }

                    if (searchRes.untaggedLegacyLogs.isNotEmpty()) {
                        item(key = "untagged_header") {
                            Text(
                                text = "未标注旧记录（${searchRes.untaggedLegacyLogs.size} 条，点此补标食材）",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        items(searchRes.untaggedLegacyLogs, key = { "legacy_${it.id}" }) { log ->
                            val legacyReaction = SolidReaction.normalize(log.solidDetails?.reaction)
                            Card(
                                onClick = { onEditMeal(log) },
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (legacyReaction != null) {
                                            val isAdverse = SolidReaction.isAdverse(legacyReaction)
                                            StatusBadge(
                                                text = "餐次反应：${SolidReaction.label(legacyReaction)}",
                                                fg = if (isAdverse) sem.statusOverdue else sem.statusDone,
                                                bg = if (isAdverse) sem.statusOverdueBg else sem.statusDoneBg,
                                            )
                                        }
                                        Text(
                                            text = log.note.ifBlank { if (legacyReaction != null) "未标注具体食材" else "（无备注）" },
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                        Text(
                                            text = Formatters.dateTime(log.start),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Text(
                                        text = "去补标 ›",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = sem.accentSolid,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }
                item(key = "ledger_bottom_spacer") { Spacer(Modifier.height(20.dp)) }
            }
        }
    }
}

@Composable
private fun SolidFoodSummaryCard(
    summary: SolidFoodSummary,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onEditMeal: (CareLog) -> Unit,
) {
    val sem = AppTheme.colors

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleExpand),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = summary.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    StatusBadge(
                        text = "吃过 ${summary.mealCount} 次",
                        fg = sem.accentSolid,
                        bg = sem.accentSolidBg,
                    )
                }
                when {
                    summary.directReactions.isNotEmpty() -> {
                        val labels = summary.directReactions.map { SolidReaction.label(it.reaction) }.distinct().joinToString("/")
                        StatusBadge(text = "记录：$labels", fg = sem.statusOverdue, bg = sem.statusOverdueBg)
                    }
                    summary.sharedMealReactions.isNotEmpty() -> {
                        StatusBadge(text = "同餐记录过反应", fg = sem.statusSoon, bg = sem.statusSoonBg)
                    }
                    summary.explicitNoneMealCount > 0 -> {
                        StatusBadge(
                            text = "${summary.explicitNoneMealCount} 餐未观察到反应",
                            fg = sem.statusDone,
                            bg = sem.statusDoneBg,
                        )
                    }
                }
            }

            Text(
                text = "首次记录 ${Formatters.dateTime(summary.firstTriedAt)} · 最近 ${Formatters.dateTime(summary.lastTriedAt)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (expanded) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                summary.meals.forEach { meal ->
                    val reactionCode = SolidReaction.normalize(meal.solidDetails?.reaction)
                    val mealItems = meal.solidDetails?.items.orEmpty().map { it.name }
                    val multiMeal = mealItems.size > 1
                    Surface(
                        onClick = { onEditMeal(meal) },
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(Formatters.dateTime(meal.start), style = MaterialTheme.typography.labelMedium)
                                if (reactionCode != null) {
                                    val prefix = if (multiMeal && SolidReaction.isAdverse(reactionCode)) "同餐：" else ""
                                    val fg = if (SolidReaction.isAdverse(reactionCode)) sem.statusOverdue else sem.statusDone
                                    val bg = if (SolidReaction.isAdverse(reactionCode)) sem.statusOverdueBg else sem.statusDoneBg
                                    StatusBadge(text = "$prefix${SolidReaction.label(reactionCode)}", fg = fg, bg = bg)
                                }
                            }
                            if (multiMeal) {
                                Text(
                                    text = "同餐食材：${mealItems.joinToString(" + ")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (meal.note.isNotBlank()) {
                                Text(
                                    text = meal.note,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
