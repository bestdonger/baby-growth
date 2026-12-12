package com.family.babygrowth.ui.care

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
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
import com.family.babygrowth.data.audio.BoundSleepTarget
import com.family.babygrowth.data.audio.WhiteNoisePlaybackStatus
import com.family.babygrowth.data.audio.WhiteNoiseTimerMode
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.ui.components.AmbientTopWash
import com.family.babygrowth.ui.components.AppIcons
import com.family.babygrowth.ui.components.DateTimePickerField
import com.family.babygrowth.ui.components.EmptyPlaceholder
import com.family.babygrowth.ui.components.KeepsakeSurfaceCard
import com.family.babygrowth.ui.components.LiveElapsedDurationText
import com.family.babygrowth.ui.components.LocalFloatingDockPadding
import com.family.babygrowth.ui.components.StatusBadge
import com.family.babygrowth.ui.components.rememberCurrentDate
import com.family.babygrowth.ui.theme.AppTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class CareFilter(val label: String, val kinds: List<String>?) {
    ALL("全部", null),
    FORMULA("奶粉", listOf(CareKind.FORMULA, CareKind.BOTTLE)),
    BREAST("母乳", listOf(CareKind.BREAST)),
    SLEEP("睡眠", listOf(CareKind.SLEEP)),
    DIAPER("尿布", listOf(CareKind.DIAPER)),
    SOLID("辅食", listOf(CareKind.SOLID));
}

private data class CarePageEmission(
    val childId: Long,
    val filter: CareFilter,
    val startInclusive: Long?,
    val beforeExclusive: Long?,
    val requestedLimit: Int,
    val rows: List<CareLog>,
)

const val CARE_ACTION_FILTER_SLEEP = "FILTER_SLEEP"

sealed interface CareOpenAction {
    data class OpenSheet(val kind: String) : CareOpenAction
    data class FocusFilter(val filter: CareFilter) : CareOpenAction
}

object CareEntryActionPolicy {
    fun resolve(raw: String?): CareOpenAction? = when (raw) {
        null -> null
        CARE_ACTION_FILTER_SLEEP -> CareOpenAction.FocusFilter(CareFilter.SLEEP)
        CareKind.FORMULA, CareKind.BOTTLE, CareKind.SLEEP, CareKind.DIAPER, CareKind.SOLID, CareKind.BREAST -> CareOpenAction.OpenSheet(raw)
        else -> null
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun CareScreen(
    container: AppContainer,
    child: Child,
    initialDialog: String? = null,
    onInitialDialogConsumed: () -> Unit = {},
    onOpenSolidLedger: () -> Unit = {},
    onOpenWhiteNoise: () -> Unit = {},
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val today = rememberCurrentDate()
    val zone = ZoneId.systemDefault()
    val listState = rememberLazyListState()
    var filter by rememberSaveable(child.id) { mutableStateOf(CareFilter.ALL) }
    var rangeStartEpochDay by rememberSaveable(child.id) { mutableStateOf<Long?>(null) }
    var rangeEndEpochDay by rememberSaveable(child.id) { mutableStateOf<Long?>(null) }
    var visibleLimit by rememberSaveable(child.id) { mutableIntStateOf(CareHistoryHelper.DEFAULT_PAGE_SIZE) }
    var showJumpDatePicker by remember { mutableStateOf(false) }
    var sheetKind by rememberSaveable(child.id) { mutableStateOf<String?>(null) }
    var editingLogId by rememberSaveable(child.id) { mutableStateOf<Long?>(null) }
    var editingLog by remember(child.id) { mutableStateOf<CareLog?>(null) }
    var isSaving by remember(child.id) { mutableStateOf(false) }
    var saveErrorText by remember(child.id) { mutableStateOf<String?>(null) }
    var pendingScrollToHistory by remember(child.id) { mutableStateOf(false) }

    // 一次性消费外部预开弹窗或定位筛选请求（避免从辅食台账返回或系统返回时再次触发）
    LaunchedEffect(initialDialog) {
        when (val action = CareEntryActionPolicy.resolve(initialDialog)) {
            is CareOpenAction.OpenSheet -> {
                editingLogId = null
                editingLog = null
                saveErrorText = null
                sheetKind = action.kind
                onInitialDialogConsumed()
            }
            is CareOpenAction.FocusFilter -> {
                filter = action.filter
                pendingScrollToHistory = true
                onInitialDialogConsumed()
            }
            null -> Unit
        }
    }

    val rangeStartDate = rangeStartEpochDay?.let(LocalDate::ofEpochDay)
    val rangeEndDate = (rangeEndEpochDay ?: rangeStartEpochDay)?.let(LocalDate::ofEpochDay)
    val hasDateRange = rangeStartDate != null && rangeEndDate != null
    val startInclusive = remember(rangeStartDate, zone) { CareHistoryHelper.rangeStartMillis(rangeStartDate, zone) }
    val beforeExclusive = remember(rangeEndDate, zone) { CareHistoryHelper.beforeExclusiveMillis(rangeEndDate, zone) }
    val pageQueryKey = remember(child.id, filter, startInclusive, beforeExclusive) {
        listOf(child.id, filter, startInclusive, beforeExclusive)
    }
    val earliestQueryKey = remember(child.id, filter) { child.id to filter }
    val needSolidHistory = filter == CareFilter.SOLID || sheetKind == CareKind.SOLID

    val activeSleepFlow = remember(child.id) { container.repo.activeSleepLogs(child.id) }
    val pageLogsFlow = remember(child.id, filter, startInclusive, beforeExclusive, visibleLimit) {
        container.repo.careLogsPage(
            childId = child.id,
            kinds = filter.kinds,
            startInclusive = startInclusive,
            beforeExclusive = beforeExclusive,
            limitPlusOne = visibleLimit + 1,
        ).map { CarePageEmission(child.id, filter, startInclusive, beforeExclusive, visibleLimit, it) }
    }
    val earliestStartFlow = remember(child.id, filter) {
        container.repo.earliestCareStart(child.id, filter.kinds).map { earliestQueryKey to it }
    }
    val allSolidFlow = remember(child.id, needSolidHistory) {
        if (needSolidHistory) container.repo.allSolidLogs(child.id).map { child.id to it }
        else flowOf(null)
    }
    val recentMilkFlow = remember(child.id) { container.repo.recentMilk(child.id, 30) }

    val rawActiveSleep by activeSleepFlow.collectAsState(initial = emptyList())
    val rawPageEmission by pageLogsFlow.collectAsState(initial = null)
    val rawEarliestEmission by earliestStartFlow.collectAsState(initial = null)
    val rawSolidEmission by allSolidFlow.collectAsState(initial = null)
    val rawRecentMilk by recentMilkFlow.collectAsState(initial = emptyList())

    // 同一查询键下加载更多时保留当前前缀；切换分类/日期区间时保留上一帧切片占位（不塌陷为 0 高度），彻底消除上下跳动
    var stablePageRows by remember(pageQueryKey) { mutableStateOf<List<CareLog>?>(null) }
    var loadedLimitForKey by remember(pageQueryKey) { mutableIntStateOf(0) }
    var lastRenderedSlice by remember(child.id) { mutableStateOf<CarePageSlice?>(null) }
    if (
        rawPageEmission != null &&
        rawPageEmission!!.childId == child.id &&
        rawPageEmission!!.filter == filter &&
        rawPageEmission!!.startInclusive == startInclusive &&
        rawPageEmission!!.beforeExclusive == beforeExclusive
    ) {
        stablePageRows = rawPageEmission!!.rows
        loadedLimitForKey = rawPageEmission!!.requestedLimit
    }
    val isInitialLoading = stablePageRows == null && lastRenderedSlice == null
    val isSwitchingQuery = stablePageRows == null && lastRenderedSlice != null
    val isLoadingMore = stablePageRows != null && loadedLimitForKey < visibleLimit
    val earliestStart = if (rawEarliestEmission?.first == earliestQueryKey) rawEarliestEmission!!.second else null
    val earliestDate = remember(earliestStart, zone) {
        CareHistoryHelper.earliestRecordDate(earliestStart, zone)
    }
    val solidHistoryLoaded = needSolidHistory && rawSolidEmission?.first == child.id
    val allSolidLogs = remember(rawSolidEmission, child.id, needSolidHistory) {
        if (needSolidHistory && rawSolidEmission?.first == child.id) {
            rawSolidEmission!!.second.filter { it.childId == child.id && it.kind == CareKind.SOLID }
        } else {
            emptyList()
        }
    }

    val activeSleepTimers = remember(rawActiveSleep, child.id) {
        rawActiveSleep.filter { it.childId == child.id && it.end == null && it.kind == CareKind.SLEEP }
    }
    // 使用本次发射对应的已加载上限切片，避免点击「加载更早记录」在查询返回前把哨兵行误算为最后一条
    val effectiveSliceLimit = loadedLimitForKey.coerceAtLeast(1)
    val freshSlice = remember(stablePageRows, child.id, filter, effectiveSliceLimit, startInclusive, beforeExclusive, zone) {
        stablePageRows?.let { rows ->
            CareHistoryHelper.slicePage(
                rawRows = rows,
                expectedChildId = child.id,
                kinds = filter.kinds,
                visibleLimit = effectiveSliceLimit,
                zone = zone,
                startInclusive = startInclusive,
                beforeExclusive = beforeExclusive,
            )
        }
    }
    if (freshSlice != null) {
        lastRenderedSlice = freshSlice
    }
    val pageSlice = freshSlice ?: lastRenderedSlice ?: CarePageSlice(emptyList(), hasMore = false, jumpDateHasRecords = true)
    val resolvedEditingLog: CareLog? = editingLog ?: editingLogId?.let { id ->
        pageSlice.items.firstOrNull { it.id == id } ?: allSolidLogs.firstOrNull { it.id == id }
    }
    val solidLedger = remember(allSolidLogs) { SolidFoodLedger.build(allSolidLogs) }
    val recentMilk = remember(rawRecentMilk, child.id) { rawRecentMilk.filter { it.childId == child.id } }
    val topMilkAmounts = remember(recentMilk) { CareQuickHelper.topThreeMilkAmounts(recentMilk) }
    val nextBreastSide = remember(recentMilk) { CareQuickHelper.nextBreastSide(recentMilk) }

    // 仅在用户从日历确认日期区间且表头不在视口内时温和滚动至 history_header
    LaunchedEffect(pendingScrollToHistory, isSwitchingQuery, isInitialLoading, pageQueryKey) {
        if (pendingScrollToHistory && !isSwitchingQuery && !isInitialLoading) {
            val headerIdx = listState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.key == "history_header" }?.index
                ?: (activeSleepTimers.size + 2)
            if (listState.firstVisibleItemIndex > headerIdx) {
                listState.animateScrollToItem(headerIdx)
            }
            pendingScrollToHistory = false
        }
    }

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
    LaunchedEffect(lifecycleOwner) {
        // 仅在 08:00 夜间结算边界与 00:00 跨日边界自动刷新时钟，避免活跃计时器每秒触发整页 CareScreen 重组
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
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

    val groupedByDay = remember(pageSlice.items, zone) {
        pageSlice.items.groupBy {
            Instant.ofEpochMilli(it.start).atZone(zone).toLocalDate()
        }.entries.toList()
    }
    val whiteNoiseState by container.whiteNoiseController.state.collectAsState()
    val autoPlayWhiteNoiseOnSleep by container.prefs.whiteNoiseAutoPlayOnSleep.collectAsState()
    val bottomOverlayPadding = LocalFloatingDockPadding.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        AmbientTopWash(height = 180.dp)

        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(bottom = bottomOverlayPadding),
                )
            },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = "日常记录",
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    actions = {
                        val wnActive = whiteNoiseState.status == WhiteNoisePlaybackStatus.PLAYING ||
                            whiteNoiseState.status == WhiteNoisePlaybackStatus.STARTING
                        val sleepAccent = AppTheme.colors.accentSleep
                        IconButton(onClick = onOpenWhiteNoise) {
                            Icon(
                                imageVector = AppIcons.SoundWave,
                                contentDescription = if (wnActive) "白噪声播放中，点击调整" else "睡眠白噪声",
                                tint = if (wnActive) sleepAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = onOpenSolidLedger) {
                            Text("辅食台账", fontWeight = FontWeight.SemiBold)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                )
            },
        ) { innerPadding ->
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp + bottomOverlayPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().padding(innerPadding),
        ) {
            // 进行中的睡眠计时器（1秒跳动严格隔离在子组件内部，外层列表零重组）
            items(activeSleepTimers, key = { "timer_${it.id}" }) { timer ->
                val sem = AppTheme.colors
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = sem.accentSleepBg,
                    border = BorderStroke(0.8.dp, sem.accentSleep.copy(alpha = if (sem.isDark) 0.42f else 0.30f)),
                    shadowElevation = if (sem.isDark) 3.dp else 2.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        sem.accentSleepBg,
                                        MaterialTheme.colorScheme.surface.copy(alpha = if (sem.isDark) 0.25f else 0.35f),
                                    ),
                                ),
                            ),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("睡眠计时中", style = MaterialTheme.typography.titleSmall, color = sem.accentSleep)
                                LiveElapsedDurationText(
                                    startMs = timer.start,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = sem.accentSleep,
                                )
                                Text(
                                    "开始于 ${CareTimeHelper.formatSleepStartShort(timer.start, today)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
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
                                Text("醒来了", fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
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
                                editingLogId = null
                                editingLog = null
                                saveErrorText = null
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
                                editingLogId = null
                                editingLog = null
                                saveErrorText = null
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
                                editingLogId = null
                                editingLog = null
                                saveErrorText = null
                                sheetKind = CareKind.SLEEP
                            },
                        )
                        QuickCareButton(
                            title = "换尿布",
                            subtitle = "嘘嘘、便便",
                            color = sem.accentDiaper,
                            containerBg = sem.accentDiaperBg,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                editingLogId = null
                                editingLog = null
                                saveErrorText = null
                                sheetKind = CareKind.DIAPER
                            },
                        )
                        QuickCareButton(
                            title = "记辅食",
                            subtitle = "食材与反应",
                            color = sem.accentSolid,
                            containerBg = sem.accentSolidBg,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                editingLogId = null
                                editingLog = null
                                saveErrorText = null
                                sheetKind = CareKind.SOLID
                            },
                        )
                    }
                }
            }

            // 吸顶记录明细区段头：整合分类筛选栏与日期区间筛选，切换分类零跳动
            stickyHeader(key = "history_header") {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(top = 4.dp, bottom = 6.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "记录明细",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        TextButton(onClick = { showJumpDatePicker = true }) {
                            Icon(
                                imageVector = Icons.Default.DateRange,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (hasDateRange) "修改区间" else "选择日期",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    // 单行稳定横向分类条：宽屏/常规字号等宽平铺；窄屏或大字号自动折行防裁切
                    val filterSpacing = 5.dp
                    val filterLabelStyle = MaterialTheme.typography.labelMedium
                    val maxFilterChars = remember { CareFilter.entries.maxOf { it.label.length } }
                    val chipMinWidth = with(LocalDensity.current) {
                        maxOf(48.dp, filterLabelStyle.fontSize.toDp() * maxFilterChars + 12.dp)
                    }
                    val singleRowMinWidth = chipMinWidth * CareFilter.entries.size +
                        filterSpacing * (CareFilter.entries.size - 1)
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val useSingleRow = maxWidth >= singleRowMinWidth
                        val renderFilterChip: @Composable (CareFilter, Modifier) -> Unit = { f, chipModifier ->
                            val isSelected = filter == f
                            Surface(
                                onClick = {
                                    if (filter != f) {
                                        filter = f
                                        visibleLimit = CareHistoryHelper.DEFAULT_PAGE_SIZE
                                    }
                                },
                                shape = RoundedCornerShape(999.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    width = if (isSelected) 1.2.dp else 0.8.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                ),
                                modifier = chipModifier,
                            ) {
                                Text(
                                    text = f.label,
                                    style = filterLabelStyle,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(
                                        horizontal = if (useSingleRow) 4.dp else 10.dp,
                                        vertical = 8.dp,
                                    ),
                                )
                            }
                        }
                        if (useSingleRow) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(filterSpacing),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                CareFilter.entries.forEach { f ->
                                    renderFilterChip(f, Modifier.weight(1f))
                                }
                            }
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(filterSpacing),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                CareFilter.entries.forEach { f ->
                                    renderFilterChip(f, Modifier.sizeIn(minWidth = 48.dp))
                                }
                            }
                        }
                    }

                    if (rangeStartDate != null && rangeEndDate != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                            ) {
                                Text(
                                    text = "区间：${CareHistoryHelper.formatRangeLabel(rangeStartDate, rangeEndDate)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = {
                                        rangeStartEpochDay = null
                                        rangeEndEpochDay = null
                                        visibleLimit = CareHistoryHelper.DEFAULT_PAGE_SIZE
                                    },
                                ) {
                                    Text("清除")
                                }
                            }
                        }
                    }
                }
            }

            // 仅在「辅食」分类上下文中提供「辅食台账」入口卡片，彻底与日期导航解耦
            if (filter == CareFilter.SOLID) {
                item(key = "solid_ledger_context") {
                    val sem = AppTheme.colors
                    val subtitleText = when {
                        !solidHistoryLoaded -> "正在整理已尝食材与反应记录…"
                        solidLedger.foods.isEmpty() && solidLedger.untaggedLegacyLogs.isEmpty() ->
                            "按食材汇总首次尝试与观察到的反应"
                        else -> buildString {
                            append("已尝 ${solidLedger.foods.size} 种食材 · 共 ${solidLedger.totalSolidMeals} 餐")
                            if (solidLedger.adverseMealCount > 0) append(" · ${solidLedger.adverseMealCount} 餐记录过反应")
                        }
                    }
                    Surface(
                        onClick = onOpenSolidLedger,
                        shape = RoundedCornerShape(14.dp),
                        color = sem.accentSolidBg,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "辅食台账",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = sem.accentSolid,
                                )
                                Text(
                                    text = subtitleText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = "查看 ›",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = sem.accentSolid,
                            )
                        }
                    }
                }
            }

            if (isInitialLoading) {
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
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillParentMaxHeight(0.68f)
                            .alpha(if (isSwitchingQuery) 0.55f else 1f),
                    ) {
                        EmptyPlaceholder(
                            title = when {
                                rangeStartDate != null && rangeEndDate != null ->
                                    "${CareHistoryHelper.formatRangeLabel(rangeStartDate, rangeEndDate)} 暂无${if (filter == CareFilter.ALL) "" else filter.label}记录"
                                filter == CareFilter.ALL -> "还没有日常记录"
                                else -> "暂无「${filter.label}」记录"
                            },
                            subtitle = when {
                                hasDateRange -> "可调整日期区间，或点下方按钮查看全部最新记录。"
                                filter == CareFilter.ALL -> "点上方按钮可以快速记录母乳、奶粉、睡眠、辅食和换尿布。"
                                else -> "切换到「全部」或点上方按钮新增一条${filter.label}记录。"
                            },
                        )
                        if (hasDateRange) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(onClick = { showJumpDatePicker = true }) {
                                    Text("修改区间")
                                }
                                Button(
                                    onClick = {
                                        rangeStartEpochDay = null
                                        rangeEndEpochDay = null
                                        visibleLimit = CareHistoryHelper.DEFAULT_PAGE_SIZE
                                    },
                                ) {
                                    Text("查看全部")
                                }
                            }
                        }
                    }
                }
            } else {
                groupedByDay.forEach { (date, dayLogs) ->
                    item(key = "day_$date") {
                        Text(
                            "${Formatters.date(date)}（点记录可修改）",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .alpha(if (isSwitchingQuery) 0.55f else 1f),
                        )
                    }
                    items(dayLogs, key = { it.id }) { log ->
                        val timelineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .alpha(if (isSwitchingQuery) 0.55f else 1f),
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.width(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(1.dp)
                                        .height(14.dp)
                                        .background(timelineColor),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                                )
                                Box(
                                    modifier = Modifier
                                        .width(1.dp)
                                        .height(14.dp)
                                        .background(timelineColor),
                                )
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                CareLogCard(
                                    log = log,
                                    onClick = {
                                        if (!isSwitchingQuery) {
                                            editingLogId = log.id
                                            editingLog = log
                                            saveErrorText = null
                                            sheetKind = if (log.kind == CareKind.BOTTLE) CareKind.FORMULA else log.kind
                                        }
                                    },
                                    onDelete = {
                                        if (!isSwitchingQuery) {
                                            scope.launch { container.repo.deleteCare(log) }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }

                item(key = "history_footer") {
                    if (pageSlice.hasMore || isLoadingMore) {
                        OutlinedButton(
                            onClick = {
                                if (!isLoadingMore && !isSwitchingQuery) visibleLimit += CareHistoryHelper.DEFAULT_PAGE_SIZE
                            },
                            enabled = !isLoadingMore && !isSwitchingQuery,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        ) {
                            Text(
                                if (isLoadingMore) "正在加载更早记录…"
                                else "加载更早记录（已显示 ${pageSlice.items.size} 条）"
                            )
                        }
                    } else {
                        Text(
                            text = if (hasDateRange) {
                                "已显示该区间内全部 ${pageSlice.items.size} 条记录"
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
                // 短结果列表时补充底部留白，防止吸顶表头在切到少量记录分类时被反向拉离顶部造成跳动
                if (pageSlice.items.size < 6) {
                    item(key = "history_short_pad") {
                        Spacer(Modifier.fillParentMaxHeight(0.55f))
                    }
                }
            }
        }
    }
    }

    if (showJumpDatePicker) {
        CareHistoryDateRangePicker(
            initialStart = rangeStartDate,
            initialEnd = rangeEndDate,
            today = today,
            earliestDate = earliestDate,
            onDismiss = { showJumpDatePicker = false },
            onConfirm = { start, end ->
                val (s, e) = CareHistoryHelper.normalizeRange(start, end)
                val nextStart = s.toEpochDay()
                val nextEnd = e.toEpochDay()
                val unchanged = nextStart == rangeStartEpochDay && nextEnd == rangeEndEpochDay
                showJumpDatePicker = false
                if (!unchanged) {
                    rangeStartEpochDay = nextStart
                    rangeEndEpochDay = nextEnd
                    visibleLimit = CareHistoryHelper.DEFAULT_PAGE_SIZE
                    pendingScrollToHistory = true
                }
            },
        )
    }

    sheetKind?.takeIf { editingLogId == null || resolvedEditingLog != null }?.let { kind ->
        CareAddSheet(
            childId = child.id,
            kind = kind,
            editing = resolvedEditingLog,
            suggestedMilkAmounts = topMilkAmounts,
            defaultBreastSide = nextBreastSide,
            hasActiveSleepTimer = activeSleepTimers.isNotEmpty(),
            existingSolidLogs = allSolidLogs,
            solidHistoryLoaded = solidHistoryLoaded,
            isSaving = isSaving,
            saveErrorText = saveErrorText,
            autoPlayWhiteNoiseOnSleep = autoPlayWhiteNoiseOnSleep,
            onAutoPlayWhiteNoiseOnSleepChanged = { enabled ->
                container.prefs.setWhiteNoiseAutoPlayOnSleep(enabled)
            },
            onStartSleepTimer = { log, playWhiteNoise ->
                if (isSaving) return@CareAddSheet
                scope.launch {
                    isSaving = true
                    saveErrorText = null
                    val saved = try {
                        container.repo.startActiveSleepIfNone(
                            childId = log.childId,
                            startMillis = log.start,
                            note = log.note,
                        )
                    } catch (e: CancellationException) {
                        isSaving = false
                        throw e
                    } catch (t: Throwable) {
                        isSaving = false
                        saveErrorText = "保存失败，请重试：${t.message ?: "未知错误"}"
                        return@launch
                    }
                    isSaving = false
                    sheetKind = null
                    editingLogId = null
                    editingLog = null
                    if (saved == null) {
                        snackbarHostState.showSnackbar("当前已有进行中的睡眠计时")
                    } else if (playWhiteNoise && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                        val ok = container.whiteNoiseController.play(
                            timerMode = WhiteNoiseTimerMode.FOLLOW_SLEEP,
                            boundSleep = BoundSleepTarget(
                                childId = saved.childId,
                                careLogId = saved.id,
                                careLogSyncId = saved.syncId,
                                childName = child.name,
                            ),
                        )
                        if (!ok) {
                            snackbarHostState.showSnackbar("睡眠已记录，白噪声未能播放")
                        }
                    }
                }
            },
            onDismiss = {
                if (!isSaving) {
                    sheetKind = null
                    editingLogId = null
                    editingLog = null
                    saveErrorText = null
                }
            },
            onQuickSave = { log, label ->
                if (isSaving) return@CareAddSheet
                scope.launch {
                    isSaving = true
                    saveErrorText = null
                    val savedId = try {
                        container.repo.saveCare(log)
                    } catch (e: CancellationException) {
                        isSaving = false
                        throw e
                    } catch (t: Throwable) {
                        isSaving = false
                        saveErrorText = "保存失败，请重试：${t.message ?: "未知错误"}"
                        return@launch
                    }
                    isSaving = false
                    sheetKind = null
                    editingLogId = null
                    editingLog = null
                    if (savedId <= 0L) {
                        snackbarHostState.showSnackbar("该记录已被同步删除")
                        return@launch
                    }
                    val persisted = log.copy(id = savedId)
                    snackbarHostState.currentSnackbarData?.dismiss()
                    val res = snackbarHostState.showSnackbar(
                        message = "已记录：$label",
                        actionLabel = "撤销",
                        duration = SnackbarDuration.Short,
                    )
                    if (res == SnackbarResult.ActionPerformed && persisted.id > 0L) {
                        container.repo.deleteCare(persisted)
                    }
                }
            },
            onSave = { log ->
                if (isSaving) return@CareAddSheet
                val wasHistoryAnchored = hasDateRange && resolvedEditingLog == null
                scope.launch {
                    isSaving = true
                    saveErrorText = null
                    val savedId = try {
                        container.repo.saveCare(log)
                    } catch (e: CancellationException) {
                        isSaving = false
                        throw e
                    } catch (t: Throwable) {
                        isSaving = false
                        saveErrorText = "保存失败，请重试：${t.message ?: "未知错误"}"
                        return@launch
                    }
                    isSaving = false
                    if (savedId == BabyRepository.SAVE_CARE_CONFLICT) {
                        saveErrorText = "该记录已被修改，请重新打开核对后再保存"
                        return@launch
                    }
                    sheetKind = null
                    editingLogId = null
                    editingLog = null
                    when {
                        savedId <= 0L -> {
                            snackbarHostState.showSnackbar("该记录已被同步删除")
                        }
                        wasHistoryAnchored -> {
                            val res = snackbarHostState.showSnackbar(
                                message = "已保存记录",
                                actionLabel = "查看最新",
                                duration = SnackbarDuration.Short,
                            )
                            if (res == SnackbarResult.ActionPerformed) {
                                rangeStartEpochDay = null
                                rangeEndEpochDay = null
                                visibleLimit = CareHistoryHelper.DEFAULT_PAGE_SIZE
                                pendingScrollToHistory = true
                            }
                        }
                    }
                }
            },
            onSaveSolid = { log, structureEdited, expectedSolidRevisedAt, baseFieldsEdited, expectedBaseUpdatedAt ->
                if (isSaving) return@CareAddSheet
                val wasHistoryAnchored = hasDateRange && resolvedEditingLog == null
                scope.launch {
                    isSaving = true
                    saveErrorText = null
                    val savedId = try {
                        container.repo.saveCare(
                            log = log,
                            solidStructureEdited = structureEdited,
                            expectedSolidRevisedAt = expectedSolidRevisedAt,
                            baseFieldsEdited = baseFieldsEdited,
                            expectedBaseUpdatedAt = expectedBaseUpdatedAt,
                        )
                    } catch (e: CancellationException) {
                        isSaving = false
                        throw e
                    } catch (t: Throwable) {
                        isSaving = false
                        saveErrorText = "保存失败，请重试：${t.message ?: "未知错误"}"
                        return@launch
                    }
                    isSaving = false
                    sheetKind = null
                    editingLogId = null
                    editingLog = null
                    when {
                        savedId == BabyRepository.SAVE_CARE_CONFLICT -> {
                            snackbarHostState.showSnackbar("该辅食记录刚被家人同步更新，请重新打开查看后再修改")
                        }
                        savedId <= 0L -> {
                            snackbarHostState.showSnackbar("该记录已被同步删除")
                        }
                        wasHistoryAnchored -> {
                            val res = snackbarHostState.showSnackbar(
                                message = "已保存辅食记录",
                                actionLabel = "查看最新",
                                duration = SnackbarDuration.Short,
                            )
                            if (res == SnackbarResult.ActionPerformed) {
                                rangeStartEpochDay = null
                                rangeEndEpochDay = null
                                visibleLimit = CareHistoryHelper.DEFAULT_PAGE_SIZE
                                pendingScrollToHistory = true
                            }
                        }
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
    val sem = AppTheme.colors
    val tileGradient = Brush.verticalGradient(
        colors = listOf(
            containerBg,
            containerBg.copy(alpha = if (sem.isDark) 0.78f else 0.58f),
        ),
    )
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.8.dp, color.copy(alpha = if (sem.isDark) 0.28f else 0.18f)),
        shadowElevation = if (sem.isDark) 3.dp else 1.5.dp,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(tileGradient)
                .padding(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = color,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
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

    KeepsakeSurfaceCard(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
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

internal fun sleepDurationMillis(originalMillis: Long?, minutes: Long?): Long? {
    if (minutes == null) return originalMillis
    // 分钟输入框只展示整分钟，未改时长时保留计时器记录的秒和毫秒。
    if (originalMillis != null && minutes == (originalMillis / 60_000L).coerceAtLeast(1L)) return originalMillis
    return minutes * 60_000L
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
    isSaving: Boolean = false,
    saveErrorText: String? = null,
    autoPlayWhiteNoiseOnSleep: Boolean = false,
    onAutoPlayWhiteNoiseOnSleepChanged: ((Boolean) -> Unit)? = null,
    onStartSleepTimer: ((CareLog, Boolean) -> Unit)? = null,
    onDismiss: () -> Unit,
    onQuickSave: ((CareLog, String) -> Unit)? = null,
    onSave: (CareLog) -> Unit,
    onSaveSolid: ((
        log: CareLog,
        structureEdited: Boolean,
        expectedSolidRevisedAt: Long?,
        baseFieldsEdited: Boolean,
        expectedBaseUpdatedAt: Long?,
    ) -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { !isSaving },
    )
    val isEditing = editing != null
    val draftKey = "${childId}_${kind}_${editing?.id ?: 0L}"
    val initialNormalizedKind = when (editing?.kind ?: kind) {
        CareKind.BOTTLE, CareKind.FORMULA -> CareKind.FORMULA
        else -> editing?.kind ?: kind
    }
    var activeKind by rememberSaveable(draftKey) { mutableStateOf(initialNormalizedKind) }
    var side by rememberSaveable(draftKey) {
        mutableStateOf(editing?.side?.takeIf { it == "L" || it == "R" } ?: defaultBreastSide)
    }
    var durationMin by rememberSaveable(draftKey) {
        mutableStateOf(
            if (editing != null && editing.end != null && editing.kind == CareKind.SLEEP) {
                ((editing.end - editing.start) / 60_000L).coerceAtLeast(1).toString()
            } else {
                ""
            }
        )
    }
    var amountText by rememberSaveable(draftKey) {
        mutableStateOf((editing?.amountMl ?: suggestedMilkAmounts.lastOrNull() ?: 120).toString())
    }
    var diaperType by rememberSaveable(draftKey) { mutableStateOf(editing?.diaper ?: "WET") }
    var note by rememberSaveable(draftKey) { mutableStateOf(editing?.note ?: "") }
    var solidItemsJson by rememberSaveable(draftKey) {
        mutableStateOf(
            SolidFoodCodec.encodeToJson(
                SolidDetails(items = editing?.solidDetails?.let { SolidFoodCodec.sanitize(it).items } ?: emptyList())
            ).orEmpty()
        )
    }
    val solidItems = remember(solidItemsJson) {
        SolidFoodCodec.decodeFromJson(solidItemsJson)?.items.orEmpty()
    }
    fun updateSolidItems(next: List<SolidFoodItem>) {
        solidItemsJson = SolidFoodCodec.encodeToJson(SolidDetails(items = next)).orEmpty()
    }
    var solidReaction by rememberSaveable(draftKey) {
        mutableStateOf(SolidReaction.normalize(editing?.solidDetails?.reaction))
    }
    var customFoodInput by rememberSaveable(draftKey) { mutableStateOf("") }
    var solidStructureEdited by rememberSaveable(draftKey) { mutableStateOf(false) }
    var userToggledFirstTryKeys by rememberSaveable(draftKey) {
        mutableStateOf(
            // 编辑已有记录时，原记录里的首次标记视作已确认，不因改时间而擅自覆盖
            editing?.solidDetails?.items.orEmpty().map { SolidFoodCodec.normalizeKey(it.name) }
        )
    }
    val originalSolidRevisedAt = rememberSaveable(draftKey) {
        mutableStateOf<Long?>(
            if (editing == null) null else (editing.solidDetails?.revisedAt ?: BabyRepository.NO_SOLID_REVISION)
        )
    }.value
    val originalBaseUpdatedAt = rememberSaveable(draftKey) {
        mutableStateOf<Long?>(editing?.updatedAt)
    }.value
    fun saveEdit(log: CareLog) = onSave(log.copy(updatedAt = originalBaseUpdatedAt ?: log.updatedAt))
    val originalNote = rememberSaveable(draftKey) {
        editing?.note ?: ""
    }
    val today = rememberCurrentDate()
    val initialOpenedMillis = rememberSaveable(draftKey) {
        editing?.start ?: System.currentTimeMillis()
    }
    val initialRecordTime = remember(initialOpenedMillis) {
        CareTimeHelper.fromEpochMillis(initialOpenedMillis)
    }
    var recordDateEpochDay by rememberSaveable(draftKey) { mutableLongStateOf(initialRecordTime.date.toEpochDay()) }
    val recordDate = LocalDate.ofEpochDay(recordDateEpochDay)
    var recordHour by rememberSaveable(draftKey) { mutableIntStateOf(initialRecordTime.hour) }
    var recordMinute by rememberSaveable(draftKey) { mutableIntStateOf(initialRecordTime.minute) }
    var recordTimeModified by rememberSaveable(draftKey) { mutableStateOf(false) }
    var selectedQuickMinutesAgo by rememberSaveable(draftKey) { mutableStateOf<Int?>(if (isEditing) null else 0) }
    var quickExactMillis by rememberSaveable(draftKey) { mutableStateOf<Long?>(null) }
    var sheetNowMillis by remember(draftKey) { mutableLongStateOf(System.currentTimeMillis()) }

    val onRecordDateChange: (LocalDate) -> Unit = { newDate ->
        sheetNowMillis = System.currentTimeMillis()
        if (newDate != recordDate) {
            recordDateEpochDay = newDate.toEpochDay()
            recordTimeModified = true
            selectedQuickMinutesAgo = null
            quickExactMillis = null
        }
    }
    val onRecordTimeChange: (Int, Int) -> Unit = { h, m ->
        sheetNowMillis = System.currentTimeMillis()
        if (h != recordHour || m != recordMinute) {
            recordHour = h
            recordMinute = m
            recordTimeModified = true
            selectedQuickMinutesAgo = null
            quickExactMillis = null
        }
    }
    val onSelectQuickMinutesAgo: (Int) -> Unit = { minsAgo ->
        val now = System.currentTimeMillis()
        sheetNowMillis = now
        val targetMs = now - minsAgo * 60_000L
        val parts = CareTimeHelper.fromEpochMillis(targetMs)
        recordDateEpochDay = parts.date.toEpochDay()
        recordHour = parts.hour
        recordMinute = parts.minute
        selectedQuickMinutesAgo = minsAgo
        quickExactMillis = targetMs
        recordTimeModified = minsAgo > 0
    }

    fun resolveRecordSaveMillis(
        useLiveNowIfSelected: Boolean = false,
        nowMillis: Long = System.currentTimeMillis(),
    ): Long = when {
        useLiveNowIfSelected && !isEditing && selectedQuickMinutesAgo == 0 -> nowMillis
        quickExactMillis != null -> quickExactMillis!!
        recordTimeModified -> CareTimeHelper.toEpochMillis(recordDate, recordHour, recordMinute)
        else -> initialOpenedMillis
    }

    val selectedRecordMillis = resolveRecordSaveMillis()
    val isFutureRecordTime = (recordTimeModified || isEditing) &&
        CareTimeHelper.isFutureTime(selectedRecordMillis, sheetNowMillis)

    val maxSleepMinutes = 1_440L
    val rawMins = durationMin.trim().toLongOrNull()
    val durationOutOfRange = durationMin.isNotBlank() && (rawMins == null || rawMins !in 1L..maxSleepMinutes)
    val mins = rawMins?.takeIf { it in 1L..maxSleepMinutes }
    val plannedSleepEndMillis = if (activeKind == CareKind.SLEEP && (editing == null || editing.end != null)) {
        val durationMs = sleepDurationMillis(editing?.end?.let { it - editing.start }, mins)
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

    val isSlightlyFutureWithinTolerance = !isFutureRecordTime &&
        recordTimeModified &&
        selectedRecordMillis > sheetNowMillis
    val sheetClockTargetMs = listOfNotNull(
        (selectedRecordMillis - CareTimeHelper.FUTURE_TOLERANCE_MS).takeIf { isFutureRecordTime },
        plannedSleepEndMillis?.let { it - CareTimeHelper.FUTURE_TOLERANCE_MS }?.takeIf { sleepEndTooFuture },
        selectedRecordMillis.takeIf { isSlightlyFutureWithinTolerance },
    ).minOrNull()
    LaunchedEffect(sheetClockTargetMs) {
        if (sheetClockTargetMs != null) {
            while (true) {
                val now = System.currentTimeMillis()
                sheetNowMillis = now
                val remaining = sheetClockTargetMs - now
                if (remaining <= 0L) break
                delay(minOf(remaining + 250L, 15_000L))
            }
        }
    }

    val amountChips = remember(suggestedMilkAmounts) {
        (CareQuickHelper.DEFAULT_MILK_AMOUNTS + suggestedMilkAmounts).distinct().sorted()
    }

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
            if (!saveErrorText.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = saveErrorText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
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
                    if (!isEditing) {
                        QuickTimeOffsetRow(
                            selectedMinutesAgo = selectedQuickMinutesAgo,
                            onSelectMinutesAgo = onSelectQuickMinutesAgo,
                        )
                    }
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
                            val targetMillis = resolveRecordSaveMillis(useLiveNowIfSelected = true)
                            if (CareTimeHelper.isFutureTime(targetMillis, System.currentTimeMillis())) return@Button
                            if (editing != null) {
                                saveEdit(editing.copy(side = side, start = targetMillis, end = targetMillis, note = note.trim()))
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
                        enabled = !isFutureRecordTime && !isSaving,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) { Text(if (isEditing) "保存修改" else "记录母乳（${CareKind.sideLabel(side)}）") }
                }

                CareKind.FORMULA, CareKind.BOTTLE -> {
                    Text(if (isEditing) "修改奶粉记录" else "记录奶粉", style = MaterialTheme.typography.titleLarge)

                    if (!isEditing && onQuickSave != null) {
                        val trimmedAmount = amountText.trim()
                        val parsedQuickMl = trimmedAmount.toIntOrNull()
                        val hasInvalidTypedMl = trimmedAmount.isNotEmpty() && (parsedQuickMl == null || parsedQuickMl !in 1..1_000)
                        val quickMl = parsedQuickMl?.takeIf { it in 1..1_000 }
                            ?: suggestedMilkAmounts.lastOrNull()?.coerceIn(1, 1_000)
                            ?: 120
                        val timeTag = when (selectedQuickMinutesAgo) {
                            0 -> "现在"
                            10 -> "10分前"
                            30 -> "30分前"
                            else -> Formatters.time(selectedRecordMillis)
                        }
                        FilledTonalButton(
                            onClick = {
                                val ts = resolveRecordSaveMillis(useLiveNowIfSelected = true)
                                if (CareTimeHelper.isFutureTime(ts, System.currentTimeMillis())) return@FilledTonalButton
                                onQuickSave(
                                    CareLog(
                                        childId = childId,
                                        kind = CareKind.FORMULA,
                                        start = ts,
                                        end = ts,
                                        amountMl = quickMl,
                                        note = note.trim(),
                                    ),
                                    "奶粉 ${quickMl}ml",
                                )
                            },
                            enabled = !isFutureRecordTime && !isSaving && !hasInvalidTypedMl,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp),
                        ) {
                            Text(
                                text = "一键记奶粉 ${quickMl}ml（$timeTag）",
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        }
                    }

                    DateTimePickerField(
                        label = "喂奶时间",
                        date = recordDate,
                        hour = recordHour,
                        minute = recordMinute,
                        onDateChange = onRecordDateChange,
                        onTimeChange = onRecordTimeChange,
                        errorText = if (isFutureRecordTime) "喂奶时间不能晚于当前时间" else null,
                    )
                    if (!isEditing) {
                        QuickTimeOffsetRow(
                            selectedMinutesAgo = selectedQuickMinutesAgo,
                            onSelectMinutesAgo = onSelectQuickMinutesAgo,
                        )
                    }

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
                        label = { Text("备注（可选）", maxLines = 1) },
                        placeholder = {
                            Text(
                                text = "如：没喝完剩 30ml",
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val ml = amountText.trim().toIntOrNull()?.takeIf { it in 1..1_000 }
                    Button(
                        onClick = {
                            val targetMillis = resolveRecordSaveMillis(useLiveNowIfSelected = true)
                            if (CareTimeHelper.isFutureTime(targetMillis, System.currentTimeMillis())) return@Button
                            if (editing != null) {
                                saveEdit(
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
                        enabled = ml != null && ml > 0 && !isFutureRecordTime && !isSaving,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) { Text(if (isEditing) "保存修改（${ml ?: 0}ml）" else "保存") }
                }

                CareKind.SLEEP -> {
                    Text(if (isEditing) "修改睡眠记录" else "记录睡眠", style = MaterialTheme.typography.titleLarge)

                    val sleepTimeError = when {
                        isFutureRecordTime -> "入睡时间不能晚于当前时间"
                        durationOutOfRange -> "睡眠时长请输入 1–1440 分钟"
                        sleepEndTooFuture -> "入睡时间 + 睡眠时长晚于当前时间，请调整"
                        else -> null
                    }
                    val hasDurationInput = durationMin.isNotBlank()

                    DateTimePickerField(
                        label = if (isEditing || recordTimeModified || !hasDurationInput) "入睡时间" else "入睡时间（不改则按刚醒反推）",
                        date = recordDate,
                        hour = recordHour,
                        minute = recordMinute,
                        onDateChange = onRecordDateChange,
                        onTimeChange = onRecordTimeChange,
                        errorText = sleepTimeError,
                    )
                    if (!isEditing) {
                        QuickTimeOffsetRow(
                            selectedMinutesAgo = selectedQuickMinutesAgo,
                            onSelectMinutesAgo = onSelectQuickMinutesAgo,
                        )
                    }

                    if (!isEditing) {
                        if (hasActiveSleepTimer) {
                            Text(
                                text = "当前已有睡眠计时进行中，请先结束当前计时；下方仍可补录历史睡眠。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            val startButtonText = when {
                                selectedQuickMinutesAgo == 0 -> "宝宝睡着了（开始计时）"
                                selectedQuickMinutesAgo == 10 -> "开始睡眠计时（从10分前）"
                                selectedQuickMinutesAgo == 30 -> "开始睡眠计时（从30分前）"
                                isSlightlyFutureWithinTolerance -> "开始睡眠计时（按当前时间）"
                                else -> "开始睡眠计时（从${CareTimeHelper.formatSleepStartShort(selectedRecordMillis, today)}）"
                            }
                            Button(
                                onClick = {
                                    val now = System.currentTimeMillis()
                                    sheetNowMillis = now
                                    val rawStart = resolveRecordSaveMillis(useLiveNowIfSelected = true, nowMillis = now)
                                    val resolvedStart = CareTimeHelper.resolveActiveSleepStartMillis(rawStart, now)
                                        ?: return@Button
                                    val newSleep = CareLog(
                                        childId = childId,
                                        kind = CareKind.SLEEP,
                                        start = resolvedStart,
                                        end = null,
                                        note = note.trim(),
                                    )
                                    if (onStartSleepTimer != null) {
                                        onStartSleepTimer(newSleep, autoPlayWhiteNoiseOnSleep)
                                    } else {
                                        onSave(newSleep)
                                    }
                                },
                                enabled = !isFutureRecordTime && !hasDurationInput && !isSaving,
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text(
                                    text = startButtonText,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                            }
                            if (hasDurationInput) {
                                Text(
                                    text = if (mins != null) {
                                        "已填写时长，请点击下方「保存补录」；清空时长即可开始实时计时。"
                                    } else {
                                        "请输入大于 0 的睡眠分钟数，或清空时长以开始实时计时。"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else if (isSlightlyFutureWithinTolerance) {
                                Text(
                                    text = "所选时间略晚于当前，开始计时将按当前时间起算。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (onAutoPlayWhiteNoiseOnSleepChanged != null && !hasDurationInput) {
                                val sleepAccent = AppTheme.colors.accentSleep
                                Surface(
                                    onClick = { onAutoPlayWhiteNoiseOnSleepChanged(!autoPlayWhiteNoiseOnSleep) },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (autoPlayWhiteNoiseOnSleep) AppTheme.colors.accentSleepBg else MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(
                                        0.8.dp,
                                        if (autoPlayWhiteNoiseOnSleep) sleepAccent.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Checkbox(
                                            checked = autoPlayWhiteNoiseOnSleep,
                                            onCheckedChange = onAutoPlayWhiteNoiseOnSleepChanged,
                                            colors = CheckboxDefaults.colors(checkedColor = sleepAccent),
                                        )
                                        Icon(
                                            imageVector = AppIcons.SoundWave,
                                            contentDescription = null,
                                            tint = sleepAccent,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = "同时播白噪声（睡醒自动渐弱）",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (editing == null || editing.end != null) {
                        OutlinedTextField(
                            value = durationMin,
                            onValueChange = {
                                durationMin = it
                                sheetNowMillis = System.currentTimeMillis()
                            },
                            label = { Text(if (isEditing) "睡眠时长（分钟）" else "睡眠时长（分钟，已醒补录选填）", maxLines = 1) },
                            placeholder = if (!isEditing) {
                                {
                                    Text(
                                        text = "如：90（直接补录）",
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    )
                                }
                            } else null,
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
                                    val candidateEnd = plannedSleepEndMillis ?: return@Button
                                    if (CareTimeHelper.isFutureTime(candidateEnd, now)) return@Button
                                    candidateEnd
                                }
                                saveEdit(editing.copy(start = newStart, end = updatedEnd, note = note.trim()))
                            },
                            enabled = sleepTimeError == null && !isSaving,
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
                            enabled = sleepTimeError == null && !isSaving,
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                        ) { Text("保存补录（${Formatters.durationMinutes(mins)}）") }
                    }
                }

                CareKind.DIAPER -> {
                    Text(if (isEditing) "修改尿布记录" else "记录换尿布", style = MaterialTheme.typography.titleLarge)
                    if (!isEditing && onQuickSave != null) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            listOf("WET" to "嘘嘘", "DIRTY" to "便便", "BOTH" to "嘘+便").forEach { (code, shortLabel) ->
                                FilledTonalButton(
                                    onClick = {
                                        val ts = resolveRecordSaveMillis(useLiveNowIfSelected = true)
                                        if (CareTimeHelper.isFutureTime(ts, System.currentTimeMillis())) return@FilledTonalButton
                                        onQuickSave(
                                            CareLog(
                                                childId = childId,
                                                kind = CareKind.DIAPER,
                                                start = ts,
                                                end = ts,
                                                diaper = code,
                                                note = note.trim(),
                                            ),
                                            "换尿布·${CareKind.diaperLabel(code)}",
                                        )
                                    },
                                    enabled = !isFutureRecordTime && !isSaving,
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                                    modifier = Modifier.weight(1f).sizeIn(minHeight = 48.dp),
                                ) {
                                    Text(
                                        text = "记$shortLabel",
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    DateTimePickerField(
                        label = "换尿布时间",
                        date = recordDate,
                        hour = recordHour,
                        minute = recordMinute,
                        onDateChange = onRecordDateChange,
                        onTimeChange = onRecordTimeChange,
                        errorText = if (isFutureRecordTime) "记录时间不能晚于当前时间" else null,
                    )
                    if (!isEditing) {
                        QuickTimeOffsetRow(
                            selectedMinutesAgo = selectedQuickMinutesAgo,
                            onSelectMinutesAgo = onSelectQuickMinutesAgo,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("WET" to "嘘嘘", "DIRTY" to "便便", "BOTH" to "嘘嘘+便便").forEach { (code, label) ->
                            FilterChip(selected = diaperType == code, onClick = { diaperType = code }, label = { Text(label) })
                        }
                    }
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("备注（可选）", maxLines = 1) },
                        placeholder = {
                            Text(
                                text = "如：颜色、性状",
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            val targetMillis = resolveRecordSaveMillis(useLiveNowIfSelected = true)
                            if (CareTimeHelper.isFutureTime(targetMillis, System.currentTimeMillis())) return@Button
                            if (editing != null) {
                                saveEdit(editing.copy(start = targetMillis, end = targetMillis, diaper = diaperType, note = note.trim()))
                            } else {
                                onSave(CareLog(childId = childId, kind = CareKind.DIAPER, start = targetMillis, end = targetMillis, diaper = diaperType, note = note.trim()))
                            }
                        },
                        enabled = !isFutureRecordTime && !isSaving,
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
                        updateSolidItems(
                            solidItems.map { cur ->
                                val k = SolidFoodCodec.normalizeKey(cur.name)
                                if (k in userToggledFirstTryKeys) cur
                                else cur.copy(firstTry = suggestFirstTry(cur.name, selectedRecordMillis))
                            }
                        )
                    }
                    fun addSolidFood(rawName: String) {
                        val display = SolidFoodCodec.normalizeDisplayName(rawName)
                        if (display.isEmpty()) return
                        val key = SolidFoodCodec.normalizeKey(display)
                        if (solidItems.any { SolidFoodCodec.normalizeKey(it.name) == key }) return
                        solidStructureEdited = true
                        val autoFirstTry = suggestFirstTry(display, selectedRecordMillis)
                        updateSolidItems(solidItems + SolidFoodItem(name = display, firstTry = autoFirstTry))
                    }
                    fun togglePresetFood(presetName: String) {
                        val key = SolidFoodCodec.normalizeKey(presetName)
                        if (solidItems.any { SolidFoodCodec.normalizeKey(it.name) == key }) {
                            solidStructureEdited = true
                            updateSolidItems(solidItems.filterNot { SolidFoodCodec.normalizeKey(it.name) == key })
                            userToggledFirstTryKeys = userToggledFirstTryKeys.filterNot { it == key }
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
                    if (!isEditing) {
                        QuickTimeOffsetRow(
                            selectedMinutesAgo = selectedQuickMinutesAgo,
                            onSelectMinutesAgo = onSelectQuickMinutesAgo,
                        )
                        val lastMealItems = remember(existingSolidLogs) {
                            SolidFoodLedger.latestTaggedMealItems(existingSolidLogs)
                        }
                        if (solidHistoryLoaded && lastMealItems.isNotEmpty()) {
                            val reuseLabel = lastMealItems.joinToString("+") { it.name }
                            AssistChip(
                                onClick = {
                                    solidStructureEdited = true
                                    userToggledFirstTryKeys = emptyList()
                                    updateSolidItems(
                                        lastMealItems.map { item ->
                                            val disp = SolidFoodCodec.normalizeDisplayName(item.name)
                                            SolidFoodItem(
                                                name = disp,
                                                firstTry = suggestFirstTry(disp, selectedRecordMillis),
                                            )
                                        }
                                    )
                                },
                                label = {
                                    Text(
                                        text = "复用上餐：$reuseLabel",
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    )
                                },
                            )
                        }
                    }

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
                                                if (itemKey !in userToggledFirstTryKeys) {
                                                    userToggledFirstTryKeys = userToggledFirstTryKeys + itemKey
                                                }
                                                updateSolidItems(
                                                    solidItems.map { cur ->
                                                        if (SolidFoodCodec.normalizeKey(cur.name) == itemKey) {
                                                            cur.copy(firstTry = !cur.firstTry)
                                                        } else cur
                                                    }
                                                )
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
                                                    updateSolidItems(solidItems.filterNot { SolidFoodCodec.normalizeKey(it.name) == itemKey })
                                                    userToggledFirstTryKeys = userToggledFirstTryKeys.filterNot { it == itemKey }
                                                }
                                                .padding(horizontal = 2.dp),
                                        )
                                    }
                                }
                            }
                        }

                        // 若已选食材中存在历史不良反应记录，给出非诊断性的客观事实提示
                        val historyNotices = remember(solidItems, existingSolidLogs, excludeId, solidHistoryLoaded) {
                            if (!solidHistoryLoaded || solidItems.isEmpty()) emptyList()
                            else {
                                val prior = existingSolidLogs.filter { excludeId == 0L || it.id != excludeId }
                                val snap = SolidFoodLedger.build(prior)
                                val byKey = snap.foods.associateBy { it.key }
                                solidItems.mapNotNull { item ->
                                    val summary = byKey[SolidFoodCodec.normalizeKey(item.name)] ?: return@mapNotNull null
                                    val direct = summary.directReactions.firstOrNull()
                                    val shared = summary.sharedMealReactions.firstOrNull()
                                    when {
                                        direct != null -> "${summary.displayName} 曾在 ${Formatters.dateTime(direct.time)} 餐次记录「${SolidReaction.label(direct.reaction)}」"
                                        shared != null -> "${summary.displayName} 曾在 ${Formatters.dateTime(shared.time)} 同餐记录「${SolidReaction.label(shared.reaction)}」"
                                        else -> null
                                    }
                                }
                            }
                        }
                        if (historyNotices.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = sem.statusSoonBg,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "历史观察提示：" + historyNotices.joinToString("；"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = sem.statusSoon,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                )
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
                            label = { Text("自定义食材", maxLines = 1) },
                            placeholder = {
                                Text(
                                    text = "如：猕猴桃",
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                            },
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
                        label = { Text("备注（可选）", maxLines = 1) },
                        placeholder = {
                            Text(
                                text = "如：食量、做法、观察时间",
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    val pendingCustom = SolidFoodCodec.normalizeDisplayName(customFoodInput)
                    val hasAnyFoodTag = solidItems.isNotEmpty() || pendingCustom.isNotEmpty()
                    val waitingSolidHistory = hasAnyFoodTag && !solidHistoryLoaded
                    if (waitingSolidHistory) {
                        Text(
                            text = "正在读取过往辅食记录，用于判断首次尝试与历史反应提示…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val canSaveSolid = (hasAnyFoodTag || note.isNotBlank() || solidReaction != null) &&
                        !isFutureRecordTime &&
                        !isSaving &&
                        !waitingSolidHistory
                    Button(
                        onClick = {
                            if (isSaving || waitingSolidHistory) return@Button
                            val targetMillis = resolveRecordSaveMillis(useLiveNowIfSelected = true)
                            if (CareTimeHelper.isFutureTime(targetMillis, System.currentTimeMillis())) return@Button
                            val hasNewPending = pendingCustom.isNotEmpty() &&
                                solidItems.none { SolidFoodCodec.normalizeKey(it.name) == SolidFoodCodec.normalizeKey(pendingCustom) }
                            val effectiveStructureEdited = solidStructureEdited || hasNewPending
                            val baseFieldsEdited = !isEditing || recordTimeModified || note.trim() != originalNote
                            // 提交时按已加载的历史重新计算未手动覆盖项的首次标记，确保准确
                            val refreshedItems = solidItems.map { cur ->
                                val k = SolidFoodCodec.normalizeKey(cur.name)
                                if (k in userToggledFirstTryKeys) cur
                                else cur.copy(firstTry = suggestFirstTry(cur.name, targetMillis))
                            }
                            val finalItems = if (hasNewPending) {
                                refreshedItems + SolidFoodItem(
                                    name = pendingCustom,
                                    firstTry = suggestFirstTry(pendingCustom, targetMillis),
                                )
                            } else {
                                refreshedItems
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
                                onSaveSolid(
                                    targetLog,
                                    effectiveStructureEdited,
                                    originalSolidRevisedAt,
                                    baseFieldsEdited,
                                    originalBaseUpdatedAt,
                                )
                            } else {
                                onSave(targetLog)
                            }
                        },
                        enabled = canSaveSolid,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) { Text(if (isSaving) "保存中…" else if (isEditing) "保存修改" else "保存") }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun QuickTimeOffsetRow(
    selectedMinutesAgo: Int?,
    onSelectMinutesAgo: (Int) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        listOf(0 to "现在", 10 to "10分钟前", 30 to "30分钟前").forEach { (minsAgo, label) ->
            val selected = selectedMinutesAgo == minsAgo
            FilterChip(
                selected = selected,
                onClick = { onSelectMinutesAgo(minsAgo) },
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
                    )
                },
            )
        }
    }
}
