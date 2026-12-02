package com.family.babygrowth.ui.care

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.family.babygrowth.AppContainer
import com.family.babygrowth.data.BabyRepository
import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.CareQuickHelper
import com.family.babygrowth.data.CareTimeHelper
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.SolidDetails
import com.family.babygrowth.data.SolidFoodCodec
import com.family.babygrowth.data.SolidFoodItem
import com.family.babygrowth.data.SolidFoodLedger
import com.family.babygrowth.data.SolidFoodPresets
import com.family.babygrowth.data.SolidReaction
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.ui.components.AppDatePickerDialog
import com.family.babygrowth.ui.components.DateTimePickerField
import com.family.babygrowth.ui.components.EmptyPlaceholder
import com.family.babygrowth.ui.components.StatusBadge
import com.family.babygrowth.ui.components.rememberCurrentDate
import com.family.babygrowth.ui.theme.AppTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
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
    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val today = rememberCurrentDate()
    val zone = ZoneId.systemDefault()
    val listState = rememberLazyListState()
    var filter by rememberSaveable(child.id) { mutableStateOf(CareFilter.ALL) }
    var jumpDateEpochDay by rememberSaveable(child.id) { mutableStateOf<Long?>(null) }
    var visibleLimit by rememberSaveable(child.id) { mutableIntStateOf(CareHistoryHelper.DEFAULT_PAGE_SIZE) }
    var showJumpDatePicker by remember { mutableStateOf(false) }
    var showSolidLedger by remember { mutableStateOf(false) }

    val jumpDate = jumpDateEpochDay?.let(LocalDate::ofEpochDay)
    val beforeExclusive = remember(jumpDate, zone) { CareHistoryHelper.beforeExclusiveMillis(jumpDate, zone) }
    val pageQueryKey = remember(child.id, filter, beforeExclusive) { Triple(child.id, filter, beforeExclusive) }
    val earliestQueryKey = remember(child.id, filter) { child.id to filter }

    val activeSleepFlow = remember(child.id) { container.repo.activeSleepLogs(child.id) }
    val pageLogsFlow = remember(child.id, filter, beforeExclusive, visibleLimit) {
        container.repo.careLogsPage(
            childId = child.id,
            kinds = filter.kinds,
            beforeExclusive = beforeExclusive,
            limitPlusOne = visibleLimit + 1,
        ).map { pageQueryKey to it }
    }
    val earliestStartFlow = remember(child.id, filter) {
        container.repo.earliestCareStart(child.id, filter.kinds).map { earliestQueryKey to it }
    }
    val allSolidFlow = remember(child.id) {
        container.repo.allSolidLogs(child.id).map { child.id to it }
    }
    val recentMilkFlow = remember(child.id) { container.repo.recentMilk(child.id, 30) }

    val rawActiveSleep by activeSleepFlow.collectAsState(initial = emptyList())
    val rawPageEmission by pageLogsFlow.collectAsState(initial = null)
    val rawEarliestEmission by earliestStartFlow.collectAsState(initial = null)
    val rawSolidEmission by allSolidFlow.collectAsState(initial = null)
    val rawRecentMilk by recentMilkFlow.collectAsState(initial = emptyList())

    // 同一查询键下加载更多时保留当前前缀避免闪烁；切换宝宝/分类/日期直达时严格隔离旧数据
    var stablePageRows by remember(pageQueryKey) { mutableStateOf<List<CareLog>?>(null) }
    if (rawPageEmission != null && rawPageEmission!!.first == pageQueryKey) {
        stablePageRows = rawPageEmission!!.second
    }
    val isPageLoading = stablePageRows == null
    val earliestStart = if (rawEarliestEmission?.first == earliestQueryKey) rawEarliestEmission!!.second else null
    val solidHistoryLoaded = rawSolidEmission?.first == child.id
    val allSolidLogs = remember(rawSolidEmission, child.id) {
        if (rawSolidEmission?.first == child.id) {
            rawSolidEmission!!.second.filter { it.childId == child.id && it.kind == CareKind.SOLID }
        } else {
            emptyList()
        }
    }

    val activeSleepTimers = remember(rawActiveSleep, child.id) {
        rawActiveSleep.filter { it.childId == child.id && it.end == null && it.kind == CareKind.SLEEP }
    }
    val pageSlice = remember(stablePageRows, child.id, filter, visibleLimit, jumpDate, beforeExclusive, zone) {
        CareHistoryHelper.slicePage(
            rawRows = stablePageRows.orEmpty(),
            expectedChildId = child.id,
            kinds = filter.kinds,
            visibleLimit = visibleLimit,
            jumpDate = jumpDate,
            zone = zone,
            beforeExclusive = beforeExclusive,
        )
    }
    val solidLedger = remember(allSolidLogs) { SolidFoodLedger.build(allSolidLogs) }
    val firstMonthDate = remember(earliestStart, today, zone) {
        CareHistoryHelper.firstMonthJumpDate(earliestStart, today, zone)
    }
    val recentMilk = remember(rawRecentMilk, child.id) { rawRecentMilk.filter { it.childId == child.id } }
    val topMilkAmounts = remember(recentMilk) { CareQuickHelper.topThreeMilkAmounts(recentMilk) }
    val nextBreastSide = remember(recentMilk) { CareQuickHelper.nextBreastSide(recentMilk) }

    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                nowMillis = System.currentTimeMillis()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(activeSleepTimers.size) {
        nowMillis = System.currentTimeMillis()
        if (activeSleepTimers.isNotEmpty()) {
            while (true) {
                delay(1000)
                nowMillis = System.currentTimeMillis()
            }
        } else {
            // 无活跃计时器时在 08:00 夜间结算边界与 00:00 跨日边界自动刷新时钟，避免「统计中」停滞
            while (true) {
                val cur = System.currentTimeMillis()
                nowMillis = cur
                val zdt = Instant.ofEpochMilli(cur).atZone(zone)
                val todayEight = CareAnalytics.localClockToEpochMillis(zdt.toLocalDate(), CareAnalytics.NIGHT_END_HOUR, 0, zone)
                val nextMidnight = zdt.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                val nextTarget = if (cur < todayEight) todayEight else nextMidnight
                val waitMs = (nextTarget - cur + 500L).coerceIn(1_000L, 60_000L * 15L)
                delay(waitMs)
            }
        }
    }

    var sheetKind by remember(child.id, initialDialog) { mutableStateOf(initialDialog) }
    var editingLog by remember(child.id) { mutableStateOf<CareLog?>(null) }

    val groupedByDay = remember(pageSlice.items, zone) {
        pageSlice.items.groupBy {
            Instant.ofEpochMilli(it.start).atZone(zone).toLocalDate()
        }.entries.toList()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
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
            state = listState,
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
                            onClick = {
                                if (filter != f) {
                                    filter = f
                                    visibleLimit = CareHistoryHelper.DEFAULT_PAGE_SIZE
                                }
                            },
                            label = { Text(f.label, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
            }

            // 历史直达与辅食排敏台账工具栏
            item(key = "history_bar") {
                val sem = AppTheme.colors
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        FilterChip(
                            selected = jumpDate != null,
                            onClick = { showJumpDatePicker = true },
                            label = {
                                Text(
                                    jumpDate?.let { "直达 ${Formatters.date(it)}" } ?: "按日期直达",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            },
                        )
                        if (firstMonthDate != null) {
                            FilterChip(
                                selected = jumpDate == firstMonthDate,
                                onClick = {
                                    jumpDateEpochDay = firstMonthDate.toEpochDay()
                                    visibleLimit = CareHistoryHelper.DEFAULT_PAGE_SIZE
                                },
                                label = { Text("首个记录月", style = MaterialTheme.typography.labelMedium) },
                            )
                        }
                        Surface(
                            onClick = { showSolidLedger = true },
                            shape = RoundedCornerShape(10.dp),
                            color = sem.accentSolidBg,
                        ) {
                            Text(
                                text = if (solidLedger.foods.isNotEmpty()) {
                                    "辅食台账 (${solidLedger.foods.size}种)"
                                } else {
                                    "辅食台账"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = sem.accentSolid,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    }

                    if (jumpDate != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "正在查看 ${Formatters.date(jumpDate)} 及更早记录",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    if (!pageSlice.jumpDateHasRecords && pageSlice.items.isNotEmpty()) {
                                        Text(
                                            text = "当天暂无${if (filter == CareFilter.ALL) "" else filter.label}记录，已展示更早记录",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = {
                                        jumpDateEpochDay = null
                                        visibleLimit = CareHistoryHelper.DEFAULT_PAGE_SIZE
                                    },
                                ) {
                                    Text("回到最新")
                                }
                            }
                        }
                    }
                }
            }

            if (isPageLoading) {
                item(key = "loading") {
                    Text(
                        text = "正在加载记录…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    )
                }
            } else if (groupedByDay.isEmpty()) {
                item(key = "empty") {
                    EmptyPlaceholder(
                        title = when {
                            jumpDate != null -> "${Formatters.date(jumpDate)} 及之前暂无记录"
                            filter == CareFilter.ALL -> "还没有日常记录"
                            else -> "暂无「${filter.label}」记录"
                        },
                        subtitle = when {
                            jumpDate != null -> "点上方「回到最新」恢复查看全部最新记录，或改选其他日期。"
                            filter == CareFilter.ALL -> "点上方按钮可以快速记录母乳、奶粉、睡眠、辅食和换尿布。"
                            else -> "切换到「全部」或点上方按钮新增一条${filter.label}记录。"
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

                item(key = "history_footer") {
                    if (pageSlice.hasMore) {
                        OutlinedButton(
                            onClick = { visibleLimit += CareHistoryHelper.DEFAULT_PAGE_SIZE },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        ) {
                            Text("加载更早记录（已显示 ${pageSlice.items.size} 条）")
                        }
                    } else {
                        Text(
                            text = if (jumpDate != null) {
                                "已显示 ${Formatters.date(jumpDate)} 及之前全部 ${pageSlice.items.size} 条记录"
                            } else {
                                "已显示全部 ${pageSlice.items.size} 条记录"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }

    if (showJumpDatePicker) {
        AppDatePickerDialog(
            initialDate = jumpDate ?: today,
            onDismiss = { showJumpDatePicker = false },
            onConfirm = { selected ->
                jumpDateEpochDay = selected.toEpochDay()
                visibleLimit = CareHistoryHelper.DEFAULT_PAGE_SIZE
                showJumpDatePicker = false
            },
        )
    }

    if (showSolidLedger) {
        SolidFoodLedgerSheet(
            snapshot = solidLedger,
            onEditMeal = { meal ->
                showSolidLedger = false
                editingLog = meal
                sheetKind = CareKind.SOLID
            },
            onAddSolidMeal = {
                showSolidLedger = false
                editingLog = null
                sheetKind = CareKind.SOLID
            },
            onDismiss = { showSolidLedger = false },
        )
    }

    sheetKind?.let { kind ->
        CareAddSheet(
            childId = child.id,
            kind = kind,
            editing = editingLog,
            suggestedMilkAmounts = topMilkAmounts,
            defaultBreastSide = nextBreastSide,
            hasActiveSleepTimer = activeSleepTimers.isNotEmpty(),
            existingSolidLogs = allSolidLogs,
            solidHistoryLoaded = solidHistoryLoaded,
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
            onSaveSolid = { log, structureEdited, expectedSolidRevisedAt ->
                scope.launch {
                    val savedId = container.repo.saveCare(
                        log = log,
                        solidStructureEdited = structureEdited,
                        expectedSolidRevisedAt = expectedSolidRevisedAt,
                    )
                    sheetKind = null
                    editingLog = null
                    if (savedId == BabyRepository.SAVE_CARE_SOLID_CONFLICT) {
                        snackbarHostState.showSnackbar("该辅食记录刚被家人同步更新，请重新打开查看后再修改")
                    }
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

@OptIn(ExperimentalLayoutApi::class)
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
    val solidClean = remember(log.solidDetails) { log.solidDetails?.let(SolidFoodCodec::sanitize) }
    val solidItems = solidClean?.items.orEmpty()
    val solidReaction = solidClean?.reaction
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
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusBadge(text = CareKind.label(log.kind), fg = accent, bg = badgeBg)
                    Text(Formatters.time(log.start), style = MaterialTheme.typography.titleSmall)
                    if (log.kind == CareKind.SOLID && solidReaction != null) {
                        val isAdverse = SolidReaction.isAdverse(solidReaction)
                        val fg = if (isAdverse) sem.statusOverdue else sem.statusDone
                        val bg = if (isAdverse) sem.statusOverdueBg else sem.statusDoneBg
                        StatusBadge(text = SolidReaction.label(solidReaction), fg = fg, bg = bg)
                    }
                }
                if (log.kind == CareKind.SOLID && solidItems.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        solidItems.forEach { item ->
                            val tag = if (item.firstTry) "${item.name} · 首次" else item.name
                            StatusBadge(text = tag, fg = sem.accentSolid, bg = sem.accentSolidBg)
                        }
                    }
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
    existingSolidLogs: List<CareLog> = emptyList(),
    solidHistoryLoaded: Boolean = true,
    onDismiss: () -> Unit,
    onSave: (CareLog) -> Unit,
    onSaveSolid: ((log: CareLog, structureEdited: Boolean, expectedSolidRevisedAt: Long?) -> Unit)? = null,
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
    var solidItems by remember(editing, kind) {
        mutableStateOf(
            editing?.solidDetails?.let { SolidFoodCodec.sanitize(it).items } ?: emptyList()
        )
    }
    var solidReaction by remember(editing, kind) {
        mutableStateOf(SolidReaction.normalize(editing?.solidDetails?.reaction))
    }
    var customFoodInput by remember(editing, kind) { mutableStateOf("") }
    var solidStructureEdited by remember(editing, kind) { mutableStateOf(false) }
    var userToggledFirstTryKeys by remember(editing, kind) {
        mutableStateOf(
            // 编辑已有记录时，原记录里的首次标记视作已确认，不因改时间而擅自覆盖
            editing?.solidDetails?.items.orEmpty().map { SolidFoodCodec.normalizeKey(it.name) }.toSet()
        )
    }
    val originalSolidRevisedAt = remember(editing, kind) {
        if (editing == null) null else (editing.solidDetails?.revisedAt ?: BabyRepository.NO_SOLID_REVISION)
    }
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
                    val sem = AppTheme.colors
                    val excludeId = editing?.id ?: 0L
                    fun suggestFirstTry(foodName: String, mealMillis: Long): Boolean {
                        if (!solidHistoryLoaded) return false
                        return !SolidFoodLedger.hasTriedBefore(
                            solidLogs = existingSolidLogs,
                            foodName = foodName,
                            excludeLogId = excludeId,
                            beforeMillis = mealMillis,
                        )
                    }
                    // 当历史加载完成或用户改选补录日期时，自动更新未手动覆盖的新增食材首次提示
                    LaunchedEffect(solidHistoryLoaded, existingSolidLogs, selectedRecordMillis) {
                        if (!solidHistoryLoaded || solidItems.isEmpty()) return@LaunchedEffect
                        solidItems = solidItems.map { cur ->
                            val k = SolidFoodCodec.normalizeKey(cur.name)
                            if (k in userToggledFirstTryKeys) cur
                            else cur.copy(firstTry = suggestFirstTry(cur.name, selectedRecordMillis))
                        }
                    }
                    fun addSolidFood(rawName: String) {
                        val display = SolidFoodCodec.normalizeDisplayName(rawName)
                        if (display.isEmpty()) return
                        val key = SolidFoodCodec.normalizeKey(display)
                        if (solidItems.any { SolidFoodCodec.normalizeKey(it.name) == key }) return
                        solidStructureEdited = true
                        val autoFirstTry = suggestFirstTry(display, selectedRecordMillis)
                        solidItems = solidItems + SolidFoodItem(name = display, firstTry = autoFirstTry)
                    }
                    fun togglePresetFood(presetName: String) {
                        val key = SolidFoodCodec.normalizeKey(presetName)
                        if (solidItems.any { SolidFoodCodec.normalizeKey(it.name) == key }) {
                            solidStructureEdited = true
                            solidItems = solidItems.filterNot { SolidFoodCodec.normalizeKey(it.name) == key }
                            userToggledFirstTryKeys = userToggledFirstTryKeys - key
                        } else {
                            addSolidFood(presetName)
                        }
                    }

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

                    if (solidItems.isNotEmpty()) {
                        Text(
                            "已选食材（点「首次」可切换标记，点 × 移除）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            solidItems.forEach { item ->
                                val itemKey = SolidFoodCodec.normalizeKey(item.name)
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = sem.accentSolidBg,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    ) {
                                        Text(
                                            text = item.name,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = sem.accentSolid,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Surface(
                                            onClick = {
                                                solidStructureEdited = true
                                                userToggledFirstTryKeys = userToggledFirstTryKeys + itemKey
                                                solidItems = solidItems.map { cur ->
                                                    if (SolidFoodCodec.normalizeKey(cur.name) == itemKey) {
                                                        cur.copy(firstTry = !cur.firstTry)
                                                    } else cur
                                                }
                                            },
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (item.firstTry) sem.accentSolid else MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                                        ) {
                                            Text(
                                                text = if (item.firstTry) "首次 ✓" else "首次",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (item.firstTry) sem.onAccentSolid else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                        Text(
                                            text = "×",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier
                                                .clickable {
                                                    solidStructureEdited = true
                                                    solidItems = solidItems.filterNot { SolidFoodCodec.normalizeKey(it.name) == itemKey }
                                                    userToggledFirstTryKeys = userToggledFirstTryKeys - itemKey
                                                }
                                                .padding(horizontal = 2.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Text(
                        "常见食材（点击选择，首次尝试自动提示）",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        SolidFoodPresets.COMMON_FOODS.forEach { preset ->
                            val selected = solidItems.any { SolidFoodCodec.normalizeKey(it.name) == SolidFoodCodec.normalizeKey(preset) }
                            FilterChip(
                                selected = selected,
                                onClick = { togglePresetFood(preset) },
                                label = { Text(preset, style = MaterialTheme.typography.labelMedium) },
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        OutlinedTextField(
                            value = customFoodInput,
                            onValueChange = { customFoodInput = it },
                            label = { Text("自定义食材（如：猕猴桃）") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(
                            onClick = {
                                addSolidFood(customFoodInput)
                                customFoodInput = ""
                            },
                            enabled = customFoodInput.isNotBlank(),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("添加")
                        }
                    }

                    Text(
                        "观察到的反应（可选，仅记录客观现象）",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        SolidReaction.ALL_OPTIONS.forEach { (code, label) ->
                            FilterChip(
                                selected = solidReaction == code,
                                onClick = {
                                    solidStructureEdited = true
                                    solidReaction = if (solidReaction == code) null else code
                                },
                                label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                            )
                        }
                    }

                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("补充备注（食量、做法或观察时间，可选）") },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    val pendingCustom = SolidFoodCodec.normalizeDisplayName(customFoodInput)
                    val canSaveSolid = (solidItems.isNotEmpty() || pendingCustom.isNotEmpty() || note.isNotBlank() || solidReaction != null) && !isFutureRecordTime
                    Button(
                        onClick = {
                            val targetMillis = resolveRecordSaveMillis()
                            if (CareTimeHelper.isFutureTime(targetMillis, System.currentTimeMillis())) return@Button
                            val hasNewPending = pendingCustom.isNotEmpty() &&
                                solidItems.none { SolidFoodCodec.normalizeKey(it.name) == SolidFoodCodec.normalizeKey(pendingCustom) }
                            val effectiveStructureEdited = solidStructureEdited || hasNewPending
                            val finalItems = if (hasNewPending) {
                                solidItems + SolidFoodItem(
                                    name = pendingCustom,
                                    firstTry = suggestFirstTry(pendingCustom, targetMillis),
                                )
                            } else {
                                solidItems
                            }
                            val nextDetails = if (finalItems.isEmpty() && solidReaction == null) {
                                null
                            } else {
                                SolidDetails(
                                    items = finalItems,
                                    reaction = solidReaction,
                                    revisedAt = editing?.solidDetails?.revisedAt ?: 0L,
                                )
                            }
                            val targetLog = if (editing != null) {
                                editing.copy(
                                    start = targetMillis,
                                    end = targetMillis,
                                    note = note.trim(),
                                    solidDetails = nextDetails,
                                )
                            } else {
                                CareLog(
                                    childId = childId,
                                    kind = CareKind.SOLID,
                                    start = targetMillis,
                                    end = targetMillis,
                                    note = note.trim(),
                                    solidDetails = nextDetails,
                                )
                            }
                            if (onSaveSolid != null) {
                                onSaveSolid(targetLog, effectiveStructureEdited, originalSolidRevisedAt)
                            } else {
                                onSave(targetLog)
                            }
                        },
                        enabled = canSaveSolid,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) { Text(if (isEditing) "保存修改" else "保存") }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
