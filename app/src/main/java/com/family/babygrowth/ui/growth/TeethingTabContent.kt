package com.family.babygrowth.ui.growth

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.ToothCatalog
import com.family.babygrowth.data.ToothDef
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.ToothRecord
import com.family.babygrowth.ui.components.DatePickerField
import com.family.babygrowth.ui.components.EmptyPlaceholder
import com.family.babygrowth.ui.components.StatusBadge
import com.family.babygrowth.ui.components.rememberCurrentDate
import com.family.babygrowth.ui.theme.AppTheme
import java.time.LocalDate

@Composable
internal fun TeethingArchCard(
    teeth: List<ToothRecord>,
    onToothClick: (ToothDef, ToothRecord?) -> Unit,
) {
    val sem = AppTheme.colors
    val byKey = remember(teeth) { teeth.associateBy { it.toothKey } }
    val orderMap = remember(teeth) {
        teeth.sortedWith(compareBy<ToothRecord> { it.eruptedDay }.thenBy { it.toothKey })
            .mapIndexed { idx, r -> r.toothKey to (idx + 1) }
            .toMap()
    }
    val cardBorder = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = cardBorder,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                    Text("20 颗乳牙萌出图谱", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "点选任意牙齿记录萌出日期（图左为宝宝右侧）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusBadge(
                    text = "已萌出 ${teeth.size} / 20",
                    fg = sem.brandText,
                    bg = sem.brandContainer,
                )
            }

            // 上颌 10 颗（正弓形：中切牙靠上，磨牙略靠下）
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "上颌（10 颗）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ToothArchRow(
                    defs = ToothCatalog.UPPER_ARCH,
                    isUpper = true,
                    byKey = byKey,
                    orderMap = orderMap,
                    onToothClick = onToothClick,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                HorizontalDivider(modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = "宝宝右 ← 中线 → 宝宝左",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider(modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
            }

            // 下颌 10 颗（倒弓形：中切牙靠下，磨牙略靠上）
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                ToothArchRow(
                    defs = ToothCatalog.LOWER_ARCH,
                    isUpper = false,
                    byKey = byKey,
                    orderMap = orderMap,
                    onToothClick = onToothClick,
                )
                Text(
                    text = "下颌（10 颗）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.primary),
                    )
                    Text("已萌出（数字为萌出顺序）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp)),
                    )
                    Text("未萌出", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToothArchRow(
    defs: List<ToothDef>,
    isUpper: Boolean,
    byKey: Map<String, ToothRecord>,
    orderMap: Map<String, Int>,
    onToothClick: (ToothDef, ToothRecord?) -> Unit,
) {
    // 将每排 10 颗拆分为「宝宝右侧 5 颗」+「宝宝左侧 5 颗」两段可折行大触控网格，保证每颗牙齿 >= 48dp 高且完整展示牙名，不随大字号裁切
    val rightSide = defs.take(5)
    val leftSide = defs.drop(5)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        listOf("宝宝右侧" to rightSide, "宝宝左侧" to leftSide).forEach { (sideLabel, group) ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = sideLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    group.forEach { def ->
                        val rec = byKey[def.key]
                        val order = orderMap[def.key]
                        val erupted = rec != null
                        val bg = if (erupted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow
                        val fg = if (erupted) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        val subFg = if (erupted) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                        val borderCol = if (erupted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                        val shape = if (isUpper) {
                            RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 12.dp, bottomEnd = 12.dp)
                        } else {
                            RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp, bottomStart = 8.dp, bottomEnd = 8.dp)
                        }
                        val desc = if (rec != null) {
                            "${def.fullName}，第${order ?: ""}颗萌出，${Formatters.date(rec.eruptedDay)}"
                        } else {
                            "${def.fullName}，未萌出，${def.typicalMonths}"
                        }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .widthIn(min = 58.dp)
                                .heightIn(min = 48.dp)
                                .clip(shape)
                                .background(bg)
                                .border(if (erupted) 1.5.dp else 1.dp, borderCol, shape)
                                .clickable(role = Role.Button) { onToothClick(def, rec) }
                                .semantics(mergeDescendants = true) { contentDescription = desc }
                                .padding(horizontal = 6.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = def.shortName,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (erupted) FontWeight.SemiBold else FontWeight.Medium,
                                color = fg,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (erupted) "#${order ?: "✓"}" else def.key,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (erupted) FontWeight.Bold else FontWeight.Normal,
                                color = subFg,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun EruptedTeethListHeader(count: Int) {
    Text(
        text = if (count > 0) "已萌出乳牙记录（共 $count 颗）" else "出牙记录",
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
internal fun EruptedTeethEmptyPlaceholder() {
    EmptyPlaceholder(
        title = "还没有乳牙萌出记录",
        subtitle = "大多数宝宝在 6–10 月龄萌出下中切牙，点击上方牙弓图中的任意一颗牙齿即可记录。",
    )
}

@Composable
internal fun EruptedToothCard(
    order: Int,
    child: Child,
    record: ToothRecord,
    onClick: () -> Unit,
) {
    val sem = AppTheme.colors
    val def = ToothCatalog.byKey(record.toothKey)
    val eruptedDate = LocalDate.ofEpochDay(record.eruptedDay)
    val ageAtEruption = Formatters.ageText(child.birthDay, eruptedDate)
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            StatusBadge(text = "第 $order 颗", fg = sem.brandText, bg = sem.brandContainer)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                Text(
                    text = def?.fullName ?: "乳牙 ${record.toothKey}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${Formatters.date(eruptedDate)} · $ageAtEruption",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (record.note.isNotBlank()) {
                    Text(
                        text = record.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ToothEditorSheet(
    child: Child,
    toothDef: ToothDef,
    existing: ToothRecord?,
    existingEruptedCount: Int,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (eruptedDay: Long, note: String, alsoCreateDiary: Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { !isSaving },
    )
    val today = rememberCurrentDate()
    val birthDate = remember(child.birthDay) { LocalDate.ofEpochDay(child.birthDay) }
    val draftKey = "${child.id}_${toothDef.key}_${existing?.id ?: 0L}"
    var dateEpochDay by rememberSaveable(draftKey) {
        mutableStateOf(existing?.eruptedDay ?: today.toEpochDay())
    }
    val selectedDate = LocalDate.ofEpochDay(dateEpochDay)
    var note by rememberSaveable(draftKey) { mutableStateOf(existing?.note ?: "") }
    var alsoCreateDiary by rememberSaveable(draftKey) {
        mutableStateOf(existing == null && existingEruptedCount == 0)
    }

    val dateOutOfRange = selectedDate.isBefore(birthDate) || selectedDate.isAfter(today)

    ModalBottomSheet(
        onDismissRequest = { if (!isSaving) onDismiss() },
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(toothDef.fullName, style = MaterialTheme.typography.titleLarge)
            Text(
                text = "标准编号 ${toothDef.key} · 参考萌出时间：${toothDef.typicalMonths}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            DatePickerField(
                label = "萌出日期",
                date = selectedDate,
                onDateChange = { dateEpochDay = it.toEpochDay() },
            )
            if (dateOutOfRange) {
                Text(
                    text = "萌出日期需在宝宝出生日（${Formatters.date(birthDate)}）与今天之间",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("备注（如：爱咬牙胶、轻微流口水，可选）") },
                singleLine = false,
                minLines = 2,
                enabled = !isSaving,
                modifier = Modifier.fillMaxWidth(),
            )

            if (existing == null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = !isSaving) { alsoCreateDiary = !alsoCreateDiary }
                        .padding(vertical = 4.dp),
                ) {
                    Checkbox(
                        checked = alsoCreateDiary,
                        onCheckedChange = { if (!isSaving) alsoCreateDiary = it },
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text("同时生成一条出牙成长日记", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = if (existingEruptedCount == 0) "自动添加「第一颗乳牙」里程碑标签" else "自动添加「萌出新乳牙」里程碑标签",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Button(
                onClick = { onSave(selectedDate.toEpochDay(), note.trim(), alsoCreateDiary) },
                enabled = !isSaving && !dateOutOfRange,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(if (existing == null) "标记为已萌出" else "保存修改")
            }

            if (existing != null) {
                TextButton(
                    onClick = onDelete,
                    enabled = !isSaving,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("撤销已萌出标记", color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
