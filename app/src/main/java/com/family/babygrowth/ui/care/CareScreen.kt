package com.family.babygrowth.ui.care

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.family.babygrowth.AppContainer
import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.CareQuickHelper
import com.family.babygrowth.data.CareTimeHelper
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.ui.components.DateTimePickerField
import com.family.babygrowth.ui.components.EmptyPlaceholder
import com.family.babygrowth.ui.components.StatusBadge
import com.family.babygrowth.ui.components.rememberCurrentDate
import com.family.babygrowth.ui.theme.AppTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private enum class CareFilter(val label: String, val kinds: List<String>?) {
    ALL("全部", null),
    MILK("喂奶", listOf(CareKind.BREAST, CareKind.BOTTLE, CareKind.FORMULA)),
    SLEEP("睡眠", listOf(CareKind.SLEEP)),
    DIAPER("尿布", listOf(CareKind.DIAPER)),
    SOLID("辅食", listOf(CareKind.SOLID));
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CareScreen(
    container: AppContainer,
    child: Child,
    initialDialog: String? = null,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val today = rememberCurrentDate()
    var filter by rememberSaveable(child.id) { mutableStateOf(CareFilter.ALL) }
    val activeSleepFlow = remember(child.id) { container.repo.activeSleepLogs(child.id) }
    val filteredLogsFlow = remember(child.id, filter) {
        val kinds = filter.kinds
        if (kinds == null) container.repo.careLogs(child.id)
        else container.repo.careLogsByKinds(child.id, kinds)
    }
    val recentMilkFlow = remember(child.id) { container.repo.recentMilk(child.id, 30) }
    val rawActiveSleep by activeSleepFlow.collectAsState(initial = emptyList())
    val rawFilteredLogs by filteredLogsFlow.collectAsState(initial = emptyList())
    val rawRecentMilk by recentMilkFlow.collectAsState(initial = emptyList())
    val activeSleepTimers = remember(rawActiveSleep, child.id) {
        rawActiveSleep.filter { it.childId == child.id && it.end == null && it.kind == CareKind.SLEEP }
    }
    val filteredLogs = remember(rawFilteredLogs, child.id, filter) {
        val kinds = filter.kinds
        rawFilteredLogs.filter { it.childId == child.id && (kinds == null || it.kind in kinds) }
    }
    val recentMilk = remember(rawRecentMilk, child.id) { rawRecentMilk.filter { it.childId == child.id } }
    val topMilkAmounts = remember(recentMilk) { CareQuickHelper.topThreeMilkAmounts(recentMilk) }
    val nextBreastSide = remember(recentMilk) { CareQuickHelper.nextBreastSide(recentMilk) }

    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(activeSleepTimers.isNotEmpty()) {
        while (activeSleepTimers.isNotEmpty()) {
            nowMillis = System.currentTimeMillis()
            delay(1000)
        }
    }

    var sheetKind by remember(child.id, initialDialog) { mutableStateOf(initialDialog) }
    var editingLog by remember(child.id) { mutableStateOf<CareLog?>(null) }

    val groupedByDay = remember(filteredLogs) {
        filteredLogs.groupBy {
            Instant.ofEpochMilli(it.start).atZone(ZoneId.systemDefault()).toLocalDate()
        }.entries.toList()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("${child.name}的日常记录") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().padding(innerPadding),
        ) {
            // 进行中的睡眠计时器
            items(activeSleepTimers, key = { "timer_${it.id}" }) { timer ->
                val sem = AppTheme.colors
                val sec = ((nowMillis - timer.start) / 1000).coerceAtLeast(0)
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = sem.accentSleepBg),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    ) {
                        Column {
                            Text("睡眠计时中", style = MaterialTheme.typography.titleSmall, color = sem.accentSleep)
                            Text(
                                Formatters.timerSeconds(sec),
                                style = MaterialTheme.typography.headlineSmall,
                                color = sem.accentSleep,
                                fontWeight = FontWeight.Bold,
                            )
                            Text("开始于 ${Formatters.time(timer.start)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Button(
                            onClick = {
                                val timerId = timer.id
                                scope.launch {
                                    container.repo.stopActiveSleepTimer(timerId, System.currentTimeMillis())
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = sem.accentSleep, contentColor = sem.onAccentSleep),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("醒来了", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // 24小时昼夜节律条 + 近7天趋势图
            item(key = "rhythm") {
                CareRhythmAndTrendCard(container = container, childId = child.id, today = today, nowMillis = nowMillis)
            }

            // 快捷记录按钮区（母乳分左右、奶粉按ml）
            item(key = "actions") {
                val sem = AppTheme.colors
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        QuickCareButton(
                            title = "母乳",
                            subtitle = "选左/右侧记开始时间",
                            color = sem.accentMilk,
                            containerBg = sem.accentMilkBg,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                editingLog = null
                                sheetKind = CareKind.BREAST
                            },
                        )
                        QuickCareButton(
                            title = "奶粉",
                            subtitle = "按 ml 记录奶量",
                            color = sem.accentMilk,
                            containerBg = sem.accentMilkBg,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                editingLog = null
                                sheetKind = CareKind.FORMULA
                            },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        QuickCareButton(
                            title = "睡眠",
                            subtitle = "计时或补录",
                            color = sem.accentSleep,
                            containerBg = sem.accentSleepBg,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                editingLog = null
                                sheetKind = CareKind.SLEEP
                            },
                        )
                        QuickCareButton(
                            title = "换尿布",
                            subtitle = "嘘嘘 / 便便",
                            color = sem.accentDiaper,
                            containerBg = sem.accentDiaperBg,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                editingLog = null
                                sheetKind = CareKind.DIAPER
                            },
                        )
                        QuickCareButton(
                            title = "辅食",
                            subtitle = "食材记录",
                            color = sem.accentSolid,
                            containerBg = sem.accentSolidBg,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                editingLog = null
                                sheetKind = CareKind.SOLID
                            },
                        )
                    }
                }
            }

            // 分类筛选栏（全部 / 喂奶 / 睡眠 / 尿布 / 辅食）
            item(key = "filter") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    CareFilter.entries.forEach { f ->
                        FilterChip(
                            selected = filter == f,
                            onClick = { filter = f },
                            label = { Text(f.label, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
            }

            if (groupedByDay.isEmpty()) {
                item(key = "empty") {
                    EmptyPlaceholder(
                        title = if (filter == CareFilter.ALL) "还没有日常记录" else "暂无「${filter.label}」记录",
                        subtitle = if (filter == CareFilter.ALL) {
                            "点上方按钮可以快速记录母乳、奶粉、睡眠、辅食和换尿布。"
                        } else {
                            "切换到「全部」或点上方按钮新增一条${filter.label}记录。"
                        },
                    )
                }
            } else {
                groupedByDay.forEach { (date, dayLogs) ->
                    item(key = "day_$date") {
                        Text(
                            "${Formatters.date(date)}（点记录可修改）",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    items(dayLogs, key = { it.id }) { log ->
                        CareLogCard(
                            log = log,
                            onClick = {
                                editingLog = log
                                sheetKind = if (log.kind == CareKind.BOTTLE) CareKind.FORMULA else log.kind
                            },
                            onDelete = { scope.launch { container.repo.deleteCare(log) } },
                        )
                    }
                }
            }
        }
    }

    sheetKind?.let { kind ->
        CareAddSheet(
            childId = child.id,
            kind = kind,
            editing = editingLog,
            suggestedMilkAmounts = topMilkAmounts,
            defaultBreastSide = nextBreastSide,
            hasActiveSleepTimer = activeSleepTimers.isNotEmpty(),
            onDismiss = {
                sheetKind = null
                editingLog = null
            },
            onSave = { log ->
                scope.launch {
                    container.repo.saveCare(log)
                    sheetKind = null
                    editingLog = null
                }
            },
        )
    }
}

@Composable
private fun QuickCareButton(
    title: String,
    subtitle: String,
    color: Color,
    containerBg: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = containerBg,
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = color, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CareLogCard(
    log: CareLog,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val sem = AppTheme.colors
    val (accent, badgeBg) = when (log.kind) {
        CareKind.SLEEP -> sem.accentSleep to sem.accentSleepBg
        CareKind.DIAPER -> sem.accentDiaper to sem.accentDiaperBg
        CareKind.SOLID -> sem.accentSolid to sem.accentSolidBg
        else -> sem.accentMilk to sem.accentMilkBg
    }
    val detail = buildString {
        if (log.side != null) append(CareKind.sideLabel(log.side)).append(" · ")
        if (log.amountMl != null) append("${log.amountMl} ml · ")
        if (log.diaper != null) append(CareKind.diaperLabel(log.diaper)).append(" · ")
        if (log.kind == CareKind.SLEEP) {
            if (log.end != null) {
                val mins = ((log.end - log.start) / 60_000L).coerceAtLeast(1)
                append(Formatters.durationMinutes(mins)).append(" · ")
            } else {
                append("进行中 · ")
            }
        }
        if (log.note.isNotBlank()) append(log.note)
    }.trimEnd(' ', '·')

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusBadge(text = CareKind.label(log.kind), fg = accent, bg = badgeBg)
                    Text(Formatters.time(log.start), style = MaterialTheme.typography.titleSmall)
                }
                if (detail.isNotBlank()) {
                    Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "删除", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun CareAddSheet(
    childId: Long,
    kind: String,
    editing: CareLog? = null,
    suggestedMilkAmounts: List<Int> = CareQuickHelper.DEFAULT_MILK_AMOUNTS,
    defaultBreastSide: String = "L",
    hasActiveSleepTimer: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (CareLog) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isEditing = editing != null
    val initialNormalizedKind = when (editing?.kind ?: kind) {
        CareKind.BOTTLE, CareKind.FORMULA -> CareKind.FORMULA
        else -> editing?.kind ?: kind
    }
    var activeKind by remember(kind, editing) { mutableStateOf(initialNormalizedKind) }
    var side by remember(editing, defaultBreastSide) {
        mutableStateOf(editing?.side?.takeIf { it == "L" || it == "R" } ?: defaultBreastSide)
    }
    var durationMin by remember(editing) {
        mutableStateOf(
            if (editing != null && editing.end != null && editing.kind == CareKind.SLEEP) {
                ((editing.end - editing.start) / 60_000L).coerceAtLeast(1).toString()
            } else {
                ""
            }
        )
    }
    var amountText by remember(editing, suggestedMilkAmounts) {
        mutableStateOf((editing?.amountMl ?: suggestedMilkAmounts.lastOrNull() ?: 120).toString())
    }
    var diaperType by remember(editing) { mutableStateOf(editing?.diaper ?: "WET") }
    var note by remember(editing) { mutableStateOf(editing?.note ?: "") }
    val initialOpenedMillis = remember(editing, kind) {
        editing?.start ?: System.currentTimeMillis()
    }
    val initialRecordTime = remember(editing, kind) {
        CareTimeHelper.fromEpochMillis(initialOpenedMillis)
    }
    var recordDate by remember(editing, kind) { mutableStateOf(initialRecordTime.date) }
    var recordHour by remember(editing, kind) { mutableStateOf(initialRecordTime.hour) }
    var recordMinute by remember(editing, kind) { mutableStateOf(initialRecordTime.minute) }
    var recordTimeModified by remember(editing, kind) { mutableStateOf(false) }
    var sheetNowMillis by remember(editing, kind) { mutableLongStateOf(System.currentTimeMillis()) }

    val onRecordDateChange: (LocalDate) -> Unit = { newDate ->
        sheetNowMillis = System.currentTimeMillis()
        if (newDate != recordDate) {
            recordDate = newDate
            recordTimeModified = true
        }
    }
    val onRecordTimeChange: (Int, Int) -> Unit = { h, m ->
        sheetNowMillis = System.currentTimeMillis()
        if (h != recordHour || m != recordMinute) {
            recordHour = h
            recordMinute = m
            recordTimeModified = true
        }
    }

    fun resolveRecordSaveMillis(): Long = if (recordTimeModified) {
        CareTimeHelper.toEpochMillis(recordDate, recordHour, recordMinute)
    } else {
        initialOpenedMillis
    }

    val selectedRecordMillis = resolveRecordSaveMillis()
    val isFutureRecordTime = (recordTimeModified || isEditing) &&
        CareTimeHelper.isFutureTime(selectedRecordMillis, sheetNowMillis)

    val mins = durationMin.toLongOrNull()?.takeIf { it > 0L }
    val plannedSleepEndMillis = if (activeKind == CareKind.SLEEP && (editing == null || editing.end != null)) {
        val durationMs = mins?.times(60_000L)
            ?: editing?.end?.let { (it - editing.start).coerceAtLeast(60_000L) }
        if (durationMs != null && (recordTimeModified || editing != null)) {
            selectedRecordMillis + durationMs
        } else {
            null
        }
    } else {
        null
    }
    val sleepEndTooFuture = plannedSleepEndMillis != null &&
        CareTimeHelper.isFutureTime(plannedSleepEndMillis, sheetNowMillis)

    val futureDeadlineMs = listOfNotNull(
        selectedRecordMillis.takeIf { isFutureRecordTime },
        plannedSleepEndMillis?.takeIf { sleepEndTooFuture },
    ).maxOrNull()
    LaunchedEffect(futureDeadlineMs) {
        if (futureDeadlineMs != null) {
            while (true) {
                val now = System.currentTimeMillis()
                sheetNowMillis = now
                val remaining = (futureDeadlineMs - CareTimeHelper.FUTURE_TOLERANCE_MS) - now
                if (remaining <= 0L) break
                delay(minOf(remaining + 250L, 15_000L))
            }
        }
    }

    val amountChips = remember(suggestedMilkAmounts) {
        (CareQuickHelper.DEFAULT_MILK_AMOUNTS + suggestedMilkAmounts).distinct().sorted()
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!isEditing && (activeKind == CareKind.BREAST || activeKind == CareKind.FORMULA)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = activeKind == CareKind.FORMULA,
                        onClick = { activeKind = CareKind.FORMULA },
                        label = { Text("奶粉（ml）") },
                    )
                    FilterChip(
                        selected = activeKind == CareKind.BREAST,
                        onClick = { activeKind = CareKind.BREAST },
                        label = { Text("母乳（左/右）") },
                    )
                }
            }

            when (activeKind) {
                CareKind.BREAST -> {
                    Text(if (isEditing) "修改母乳记录" else "记录母乳", style = MaterialTheme.typography.titleLarge)
                    DateTimePickerField(
                        label = "喂奶时间",
                        date = recordDate,
                        hour = recordHour,
                        minute = recordMinute,
                        onDateChange = onRecordDateChange,
                        onTimeChange = onRecordTimeChange,
                        errorText = if (isFutureRecordTime) "喂奶时间不能晚于当前时间" else null,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf("L" to "左侧", "R" to "右侧").forEach { (code, label) ->
                            FilterChip(selected = side == code, onClick = { side = code }, label = { Text(label) })
                        }
                    }
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("备注（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            val targetMillis = resolveRecordSaveMillis()
                            if (CareTimeHelper.isFutureTime(targetMillis, System.currentTimeMillis())) return@Button
                            if (editing != null) {
                                onSave(editing.copy(side = side, start = targetMillis, end = targetMillis, note = note.trim()))
                            } else {
                                onSave(
                                    CareLog(
                                        childId = childId,
                                        kind = CareKind.BREAST,
                                        start = targetMillis,
                                        end = targetMillis,
                                        side = side,
                                        note = note.trim(),
                                    )
                                )
                            }
                        },
                        enabled = !isFutureRecordTime,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) { Text(if (isEditing) "保存修改" else "记录母乳（${CareKind.sideLabel(side)}）") }
                }

                CareKind.FORMULA, CareKind.BOTTLE -> {
                    Text(if (isEditing) "修改奶粉记录" else "记录奶粉", style = MaterialTheme.typography.titleLarge)

                    DateTimePickerField(
                        label = "喂奶时间",
                        date = recordDate,
                        hour = recordHour,
                        minute = recordMinute,
                        onDateChange = onRecordDateChange,
                        onTimeChange = onRecordTimeChange,
                        errorText = if (isFutureRecordTime) "喂奶时间不能晚于当前时间" else null,
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        amountChips.forEach { v ->
                            FilterChip(
                                selected = amountText == v.toString(),
                                onClick = { amountText = v.toString() },
                                label = { Text("${v}ml") },
                            )
                        }
                    }

                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it },
                        label = { Text("实际喝奶量 (ml)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("备注（如没喝完剩 30ml，可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val ml = amountText.toIntOrNull()
                    Button(
                        onClick = {
                            val targetMillis = resolveRecordSaveMillis()
                            if (CareTimeHelper.isFutureTime(targetMillis, System.currentTimeMillis())) return@Button
                            if (editing != null) {
                                onSave(
                                    editing.copy(
                                        kind = CareKind.FORMULA,
                                        start = targetMillis,
                                        end = targetMillis,
                                        amountMl = ml,
                                        note = note.trim(),
                                    )
                                )
                            } else {
                                onSave(
                                    CareLog(
                                        childId = childId,
                                        kind = CareKind.FORMULA,
                                        start = targetMillis,
                                        end = targetMillis,
                                        amountMl = ml,
                                        note = note.trim(),
                                    )
                                )
                            }
                        },
                        enabled = ml != null && ml > 0 && !isFutureRecordTime,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) { Text(if (isEditing) "保存修改（${ml ?: 0}ml）" else "保存") }
                }

                CareKind.SLEEP -> {
                    Text(if (isEditing) "修改睡眠记录" else "记录睡眠", style = MaterialTheme.typography.titleLarge)
                    if (!isEditing) {
                        if (hasActiveSleepTimer) {
                            Text(
                                text = "当前已有睡眠计时进行中，请先结束当前计时；下方仍可补录历史睡眠。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Button(
                                onClick = {
                                    onSave(CareLog(childId = childId, kind = CareKind.SLEEP, start = System.currentTimeMillis(), end = null, note = note.trim()))
                                },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                shape = RoundedCornerShape(12.dp),
                            ) { Text("宝宝睡着了（开始计时）") }
                        }
                    }

                    val sleepTimeError = when {
                        isFutureRecordTime -> "入睡时间不能晚于当前时间"
                        sleepEndTooFuture -> "入睡时间 + 睡眠时长晚于当前时间，请调整"
                        else -> null
                    }

                    DateTimePickerField(
                        label = if (isEditing || recordTimeModified) "入睡时间" else "补录入睡时间（不改则按刚醒反推）",
                        date = recordDate,
                        hour = recordHour,
                        minute = recordMinute,
                        onDateChange = onRecordDateChange,
                        onTimeChange = onRecordTimeChange,
                        errorText = sleepTimeError,
                    )

                    if (editing == null || editing.end != null) {
                        OutlinedTextField(
                            value = durationMin,
                            onValueChange = {
                                durationMin = it
                                sheetNowMillis = System.currentTimeMillis()
                            },
                            label = { Text(if (isEditing) "睡眠时长（分钟）" else "或直接补录睡眠时长（分钟）") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("备注（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (editing != null) {
                        Button(
                            onClick = {
                                val now = System.currentTimeMillis()
                                val newStart = resolveRecordSaveMillis()
                                if (CareTimeHelper.isFutureTime(newStart, now)) return@Button
                                val updatedEnd = if (editing.end == null) {
                                    null
                                } else {
                                    val prevDurationMs = (editing.end - editing.start).coerceAtLeast(60_000L)
                                    val durationMs = mins?.times(60_000L) ?: prevDurationMs
                                    val candidateEnd = newStart + durationMs
                                    if (CareTimeHelper.isFutureTime(candidateEnd, now)) return@Button
                                    candidateEnd
                                }
                                onSave(editing.copy(start = newStart, end = updatedEnd, note = note.trim()))
                            },
                            enabled = sleepTimeError == null,
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                        ) { Text("保存修改") }
                    } else if (mins != null) {
                        OutlinedButton(
                            onClick = {
                                val now = System.currentTimeMillis()
                                val (startMs, endMs) = if (recordTimeModified) {
                                    val s = resolveRecordSaveMillis()
                                    s to (s + mins * 60_000L)
                                } else {
                                    (now - mins * 60_000L) to now
                                }
                                if (CareTimeHelper.isFutureTime(startMs, now) || CareTimeHelper.isFutureTime(endMs, now)) return@OutlinedButton
                                onSave(CareLog(childId = childId, kind = CareKind.SLEEP, start = startMs, end = endMs, note = note.trim()))
                            },
                            enabled = sleepTimeError == null,
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                        ) { Text("保存补录（${Formatters.durationMinutes(mins)}）") }
                    }
                }

                CareKind.DIAPER -> {
                    Text(if (isEditing) "修改尿布记录" else "记录换尿布", style = MaterialTheme.typography.titleLarge)
                    DateTimePickerField(
                        label = "换尿布时间",
                        date = recordDate,
                        hour = recordHour,
                        minute = recordMinute,
                        onDateChange = onRecordDateChange,
                        onTimeChange = onRecordTimeChange,
                        errorText = if (isFutureRecordTime) "记录时间不能晚于当前时间" else null,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("WET" to "嘘嘘", "DIRTY" to "便便", "BOTH" to "嘘嘘+便便").forEach { (code, label) ->
                            FilterChip(selected = diaperType == code, onClick = { diaperType = code }, label = { Text(label) })
                        }
                    }
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("备注（颜色、性状等，可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            val targetMillis = resolveRecordSaveMillis()
                            if (CareTimeHelper.isFutureTime(targetMillis, System.currentTimeMillis())) return@Button
                            if (editing != null) {
                                onSave(editing.copy(start = targetMillis, end = targetMillis, diaper = diaperType, note = note.trim()))
                            } else {
                                onSave(CareLog(childId = childId, kind = CareKind.DIAPER, start = targetMillis, end = targetMillis, diaper = diaperType, note = note.trim()))
                            }
                        },
                        enabled = !isFutureRecordTime,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) { Text(if (isEditing) "保存修改" else "保存") }
                }

                CareKind.SOLID -> {
                    Text(if (isEditing) "修改辅食记录" else "记录辅食", style = MaterialTheme.typography.titleLarge)
                    DateTimePickerField(
                        label = "辅食时间",
                        date = recordDate,
                        hour = recordHour,
                        minute = recordMinute,
                        onDateChange = onRecordDateChange,
                        onTimeChange = onRecordTimeChange,
                        errorText = if (isFutureRecordTime) "记录时间不能晚于当前时间" else null,
                    )
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("吃了什么（如：强化铁米粉、南瓜泥）") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            val targetMillis = resolveRecordSaveMillis()
                            if (CareTimeHelper.isFutureTime(targetMillis, System.currentTimeMillis())) return@Button
                            if (editing != null) {
                                onSave(editing.copy(start = targetMillis, end = targetMillis, note = note.trim()))
                            } else {
                                onSave(CareLog(childId = childId, kind = CareKind.SOLID, start = targetMillis, end = targetMillis, note = note.trim()))
                            }
                        },
                        enabled = note.isNotBlank() && !isFutureRecordTime,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) { Text(if (isEditing) "保存修改" else "保存") }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
