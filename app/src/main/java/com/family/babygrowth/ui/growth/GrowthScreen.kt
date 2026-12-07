package com.family.babygrowth.ui.growth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.family.babygrowth.AppContainer
import com.family.babygrowth.data.BabyRepository
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.ToothCatalog
import com.family.babygrowth.data.ToothDef
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.GrowthRecord
import com.family.babygrowth.data.db.ToothRecord
import com.family.babygrowth.data.growth.GrowthMetric
import com.family.babygrowth.data.growth.WhoLmsTable
import com.family.babygrowth.ui.components.AmbientTopWash
import com.family.babygrowth.ui.components.ChildSwitcherChip
import com.family.babygrowth.ui.components.DatePickerField
import com.family.babygrowth.ui.components.EmptyPlaceholder
import com.family.babygrowth.ui.components.KeepsakePrimaryButton
import com.family.babygrowth.ui.components.KeepsakePrimaryFab
import com.family.babygrowth.ui.components.KeepsakeSegmentedTabs
import com.family.babygrowth.ui.components.KeepsakeSurfaceCard
import com.family.babygrowth.ui.components.LocalFloatingDockPadding
import com.family.babygrowth.ui.components.StatusBadge
import com.family.babygrowth.ui.theme.AppTheme
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot

data class GrowthPoint(
    val ageDays: Int,
    val day: Long,
    val value: Double,
    val deltaFromPrev: Double?,
)

object GrowthChartHelper {
    fun buildPoints(
        records: List<GrowthRecord>,
        birthDay: Long,
        metric: GrowthMetric,
    ): List<GrowthPoint> {
        val sorted = records.mapNotNull { r ->
            val v = when (metric) {
                GrowthMetric.WEIGHT -> r.weightKg
                GrowthMetric.HEIGHT -> r.heightCm
                GrowthMetric.HEAD -> r.headCm
            } ?: return@mapNotNull null
            val ageDays = (r.day - birthDay).toInt()
            if (ageDays < 0) null else Triple(ageDays, r, v)
        }.sortedWith(compareBy<Triple<Int, GrowthRecord, Double>>({ it.first }, { it.second.id }))

        var prevValue: Double? = null
        return sorted.map { (ageDays, rec, v) ->
            val delta = prevValue?.let { v - it }
            prevValue = v
            GrowthPoint(
                ageDays = ageDays,
                day = rec.day,
                value = v,
                deltaFromPrev = delta,
            )
        }
    }

    fun formatValue(metric: GrowthMetric, value: Double): String {
        val pattern = if (metric == GrowthMetric.WEIGHT) "%.2f" else "%.1f"
        return "${pattern.format(value)} ${metric.unit}"
    }

    fun formatDelta(metric: GrowthMetric, delta: Double): String {
        val sign = when {
            delta > 1e-6 -> "+"
            delta < -1e-6 -> "-"
            else -> "+"
        }
        val pattern = if (metric == GrowthMetric.WEIGHT) "%.2f" else "%.1f"
        return "较上次 $sign${pattern.format(abs(delta))} ${metric.unit}"
    }

    fun nearestPointIndex(
        tapX: Float,
        tapY: Float,
        coords: List<Pair<Float, Float>>,
        maxDistancePx: Float,
    ): Int? {
        if (coords.isEmpty() || maxDistancePx <= 0f) return null
        var bestIdx: Int? = null
        var bestDist = maxDistancePx
        coords.forEachIndexed { idx, (x, y) ->
            val dist = hypot((tapX - x).toDouble(), (tapY - y).toDouble()).toFloat()
            if (dist <= bestDist) {
                bestDist = dist
                bestIdx = idx
            }
        }
        return bestIdx
    }
}

private enum class GrowthTab(val label: String, val metric: GrowthMetric?) {
    WEIGHT("体重", GrowthMetric.WEIGHT),
    HEIGHT("身长", GrowthMetric.HEIGHT),
    HEAD("头围", GrowthMetric.HEAD),
    TEETH("乳牙", null),
}

private enum class AgeRangeOption(val label: String, val maxMonths: Int) {
    M6("0-6月", 6),
    M12("0-1岁", 12),
    M24("0-2岁", 24),
    M60("0-5岁", 60),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GrowthScreen(
    container: AppContainer,
    child: Child,
    allChildren: List<Child>,
    onSelectChild: (Long) -> Unit,
    onOpenCheckupSummary: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val rawRecords by remember(child.id) { container.repo.growth(child.id) }.collectAsState(initial = emptyList())
    val records = remember(rawRecords, child.id) { rawRecords.filter { it.childId == child.id } }
    val rawTeeth by remember(child.id) { container.repo.teeth(child.id) }.collectAsState(initial = emptyList())
    val teeth = remember(rawTeeth, child.id) { rawTeeth.filter { it.childId == child.id } }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { GrowthTab.entries.size })
    val activeTab = GrowthTab.entries[pagerState.currentPage]

    val childAgeMonths = remember(child.birthDay) {
        ChronoUnit.DAYS.between(LocalDate.ofEpochDay(child.birthDay), LocalDate.now()).coerceAtLeast(0) / 30
    }
    var range by remember(child.id) {
        mutableStateOf(
            when {
                childAgeMonths <= 5 -> AgeRangeOption.M6
                childAgeMonths <= 11 -> AgeRangeOption.M12
                childAgeMonths <= 23 -> AgeRangeOption.M24
                else -> AgeRangeOption.M60
            }
        )
    }

    var editingRecord by remember(child.id) { mutableStateOf<GrowthRecord?>(null) }
    var showAddSheet by remember(child.id) { mutableStateOf(false) }
    var editingToothPair by remember(child.id) { mutableStateOf<Pair<ToothDef, ToothRecord?>?>(null) }
    var isSavingTooth by remember { mutableStateOf(false) }

    val weightTable = remember { container.whoLms.table(GrowthMetric.WEIGHT) }
    val heightTable = remember { container.whoLms.table(GrowthMetric.HEIGHT) }
    val headTable = remember { container.whoLms.table(GrowthMetric.HEAD) }

    val weightListState = rememberSaveable(child.id, "growth_weight", saver = LazyListState.Saver) { LazyListState() }
    val heightListState = rememberSaveable(child.id, "growth_height", saver = LazyListState.Saver) { LazyListState() }
    val headListState = rememberSaveable(child.id, "growth_head", saver = LazyListState.Saver) { LazyListState() }
    val teethListState = rememberSaveable(child.id, "growth_teeth", saver = LazyListState.Saver) { LazyListState() }

    val dockPadding = LocalFloatingDockPadding.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        AmbientTopWash(height = 180.dp)

        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = if (dockPadding > 0.dp) {
                ScaffoldDefaults.contentWindowInsets.exclude(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
            } else {
                ScaffoldDefaults.contentWindowInsets
            },
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(bottom = dockPadding),
                )
            },
            topBar = {
                TopAppBar(
                    title = {
                        ChildSwitcherChip(
                            activeChild = child,
                            allChildren = allChildren,
                            onSelect = onSelectChild,
                            photoStore = container.photoStore,
                        )
                    },
                    actions = {
                        androidx.compose.material3.TextButton(onClick = onOpenCheckupSummary) {
                            Text("儿保总览", fontWeight = FontWeight.SemiBold)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                )
            },
            floatingActionButton = {
                if (activeTab != GrowthTab.TEETH) {
                    KeepsakePrimaryFab(
                        onClick = {
                            editingRecord = null
                            showAddSheet = true
                        },
                        contentDescription = "记一次生长",
                        modifier = Modifier.padding(bottom = dockPadding),
                    )
                }
            },
        ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            KeepsakeSegmentedTabs(
                labels = GrowthTab.entries.map { it.label },
                selectedIndex = pagerState.currentPage,
                onSelect = { idx -> scope.launch { pagerState.animateScrollToPage(idx) } },
                pagerProgress = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )

            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 0,
                modifier = Modifier
                    .fillMaxSize()
                    .weight(1f),
            ) { page ->
                val pageTab = GrowthTab.entries[page]
                val pageListState = when (pageTab) {
                    GrowthTab.WEIGHT -> weightListState
                    GrowthTab.HEIGHT -> heightListState
                    GrowthTab.HEAD -> headListState
                    GrowthTab.TEETH -> teethListState
                }
                val metric = pageTab.metric ?: GrowthMetric.WEIGHT
                val table = when (metric) {
                    GrowthMetric.WEIGHT -> weightTable
                    GrowthMetric.HEIGHT -> heightTable
                    GrowthMetric.HEAD -> headTable
                }
                val dataPoints = remember(records, metric, child.birthDay) {
                    GrowthChartHelper.buildPoints(records, child.birthDay, metric)
                }
                var selectedPoint by remember(child.id, metric, range) { mutableStateOf<GrowthPoint?>(null) }

                LazyColumn(
                    state = pageListState,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp + dockPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (pageTab == GrowthTab.TEETH) {
                item(key = "teething_arch_${child.id}") {
                    key(child.id) {
                        TeethingArchCard(
                            childId = child.id,
                            teeth = teeth,
                            onToothClick = { def, rec -> editingToothPair = def to rec },
                        )
                    }
                }
                item(key = "teething_header") {
                    EruptedTeethListHeader(count = teeth.size)
                }
                if (teeth.isEmpty()) {
                    item(key = "teething_empty") {
                        EruptedTeethEmptyPlaceholder()
                    }
                } else {
                    val ordered = teeth.sortedWith(compareBy<ToothRecord> { it.eruptedDay }.thenBy { it.toothKey })
                    items(ordered.size, key = { idx -> "tooth_${ordered[idx].toothKey}" }) { idx ->
                        val rec = ordered[idx]
                        EruptedToothCard(
                            order = idx + 1,
                            child = child,
                            record = rec,
                            onClick = {
                                ToothCatalog.byKey(rec.toothKey)?.let { def ->
                                    editingToothPair = def to rec
                                }
                            },
                        )
                    }
                }
            } else {
            item(key = "chart") {
                KeepsakeSurfaceCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "WHO ${if (child.gender == "F") "女宝" else "男宝"}${metric.label}曲线",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            val latest = dataPoints.lastOrNull()
                            if (latest != null) {
                                val assess = table.assess(child.gender, latest.ageDays, latest.value)
                                val label = GrowthChartHelper.formatValue(metric, latest.value) +
                                    (assess?.let { " · ${it.shortLabel()}" } ?: "")
                                val sem = AppTheme.colors
                                val isOutsideOuterBand = assess != null && (assess.percentile < 3.0 || assess.percentile > 97.0)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    StatusBadge(
                                        text = label,
                                        fg = if (isOutsideOuterBand) sem.statusSoon else sem.brandText,
                                        bg = if (isOutsideOuterBand) sem.statusSoonBg else sem.brandContainer,
                                    )
                                    latest.deltaFromPrev?.let { delta ->
                                        StatusBadge(
                                            text = GrowthChartHelper.formatDelta(metric, delta),
                                            fg = MaterialTheme.colorScheme.onSurfaceVariant,
                                            bg = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        )
                                    }
                                }
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            AgeRangeOption.entries.forEach { opt ->
                                FilterChip(
                                    selected = range == opt,
                                    onClick = { range = opt },
                                    label = { Text(opt.label, style = MaterialTheme.typography.labelSmall) },
                                )
                            }
                        }

                        val activeSelected = selectedPoint?.takeIf { sp -> dataPoints.any { it.day == sp.day && it.value == sp.value } }
                        if (activeSelected != null) {
                            val assess = table.assess(child.gender, activeSelected.ageDays, activeSelected.value)
                            val ageStr = Formatters.ageText(child.birthDay, LocalDate.ofEpochDay(activeSelected.day))
                            val detail = buildString {
                                append(Formatters.date(activeSelected.day))
                                append("（").append(ageStr).append("）· ")
                                append(GrowthChartHelper.formatValue(metric, activeSelected.value))
                                if (assess != null) append(" · ").append(assess.shortLabel())
                                activeSelected.deltaFromPrev?.let { d ->
                                    append(" · ").append(GrowthChartHelper.formatDelta(metric, d))
                                }
                            }
                            val sem = AppTheme.colors
                            Surface(
                                onClick = { selectedPoint = null },
                                shape = RoundedCornerShape(10.dp),
                                color = sem.brandContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = detail,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = sem.brandText,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                )
                            }
                        }

                        WhoGrowthChart(
                            table = table,
                            gender = child.gender,
                            unit = metric.unit,
                            maxMonths = range.maxMonths,
                            points = dataPoints,
                            selectedPoint = activeSelected,
                            onSelectPoint = { selectedPoint = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(250.dp),
                        )

                        Text(
                            text = "色带与虚线为 WHO 百分位（P3 / P15 / P50 / P85 / P97），粗实线为宝宝实测值；轻点圆点可看详情。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item(key = "list_header") {
                Text(
                    "历史测量记录（${records.size}条）",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            if (records.isEmpty()) {
                item(key = "empty") {
                    EmptyPlaceholder(
                        title = "还没有生长记录",
                        subtitle = "点右下角 + 号记录宝宝的体重、身长和头围，曲线会自动生成。",
                    )
                }
            } else {
                items(records, key = { it.id }) { rec ->
                    GrowthRecordCard(
                        child = child,
                        record = rec,
                        weightTable = weightTable,
                        heightTable = heightTable,
                        headTable = headTable,
                        onClick = {
                            editingRecord = rec
                            showAddSheet = true
                        },
                        onDelete = { scope.launch { container.repo.deleteGrowth(rec) } },
                    )
                }
            }
                    }
                }
            }
        }
    }
    }

    editingToothPair?.let { (def, existing) ->
        ToothEditorSheet(
            child = child,
            toothDef = def,
            existing = existing,
            existingEruptedCount = teeth.size,
            isSaving = isSavingTooth,
            onDismiss = { editingToothPair = null },
            onSave = { eruptedDay, note, alsoCreateDiary ->
                if (isSavingTooth) return@ToothEditorSheet
                scope.launch {
                    isSavingTooth = true
                    val code = try {
                        container.repo.saveTooth(
                            childId = child.id,
                            toothKey = def.key,
                            eruptedDay = eruptedDay,
                            note = note,
                            alsoCreateDiary = alsoCreateDiary,
                            expectedUpdatedAt = existing?.updatedAt,
                        )
                    } finally {
                        isSavingTooth = false
                    }
                    editingToothPair = null
                    when (code) {
                        BabyRepository.SAVE_OK -> {
                            if (alsoCreateDiary && existing == null) {
                                snackbarHostState.showSnackbar("已记录「${def.fullName}」并同步生成出牙日记")
                            }
                        }
                        BabyRepository.SAVE_CONFLICT -> {
                            snackbarHostState.showSnackbar("该乳牙记录刚被家人同步修改或撤销，请重新打开查看")
                        }
                        BabyRepository.SAVE_FUTURE_TIME -> {
                            snackbarHostState.showSnackbar("萌出日期不能晚于今天")
                        }
                    }
                }
            },
            onDelete = {
                if (isSavingTooth) return@ToothEditorSheet
                scope.launch {
                    isSavingTooth = true
                    try {
                        container.repo.deleteTooth(child.id, def.key)
                    } finally {
                        isSavingTooth = false
                    }
                    editingToothPair = null
                }
            },
        )
    }

    if (showAddSheet) {
        var isSavingGrowth by remember(editingRecord?.id) { mutableStateOf(false) }
        GrowthEditSheet(
            childId = child.id,
            initial = editingRecord,
            isSaving = isSavingGrowth,
            onDismiss = { if (!isSavingGrowth) showAddSheet = false },
            onSave = { rec ->
                if (isSavingGrowth) return@GrowthEditSheet
                isSavingGrowth = true
                scope.launch {
                    try {
                        container.repo.saveGrowth(rec)
                        showAddSheet = false
                    } finally {
                        isSavingGrowth = false
                    }
                }
            },
        )
    }
}

@Composable
private fun WhoGrowthChart(
    table: WhoLmsTable,
    gender: String,
    unit: String,
    maxMonths: Int,
    points: List<GrowthPoint>,
    selectedPoint: GrowthPoint?,
    onSelectPoint: (GrowthPoint?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val maxDays = (maxMonths * 30.4375).toInt().coerceAtMost(table.maxAgeDays())
    val visiblePoints = remember(points, maxDays) { points.filter { it.ageDays in 0..maxDays } }

    val curves = remember(table, gender, maxDays) {
        val steps = 48
        val sampleDays = (0..steps).map { (it.toDouble() / steps * maxDays).toInt() }
        WhoLmsTable.PERCENTILE_Z.map { (name, z) ->
            name to sampleDays.mapNotNull { d -> table.valueForZ(gender, d, z)?.let { d to it } }
        }
    }
    val yRange = remember(curves, visiblePoints) {
        val allValues = curves.flatMap { it.second.map { p -> p.second } } + visiblePoints.map { it.value }
        if (allValues.isEmpty()) null else {
            val minY = floor(allValues.min() - 0.5)
            val maxY = ceil(allValues.max() + 0.5)
            minY to (maxY - minY).coerceAtLeast(1.0)
        }
    }

    val density = LocalDensity.current
    val padLeftPx = with(density) { 42.dp.toPx() }
    val padRightPx = with(density) { 32.dp.toPx() }
    val padTopPx = with(density) { 14.dp.toPx() }
    val padBottomPx = with(density) { 26.dp.toPx() }
    val tapTolerancePx = with(density) { 40.dp.toPx() }
    var chartSize by remember { mutableStateOf(IntSize.Zero) }

    val sem = AppTheme.colors
    val bandColorOuter = sem.whoBandOuter
    val bandColorInner = sem.whoBandInner
    val medianColor = sem.whoRefMedian
    val refLineColor = sem.whoRefOuter
    val babyLineColor = sem.chartBabyLine
    val selectionLineColor = sem.chartSelectionLine
    val pointHaloColor = sem.chartPointHalo
    val gridColor = sem.chartGrid
    val labelTextColor = MaterialTheme.colorScheme.onSurfaceVariant

    Canvas(
        modifier = modifier
            .onSizeChanged { chartSize = it }
            .pointerInput(visiblePoints, maxDays, yRange, chartSize, selectedPoint) {
                detectTapGestures { tap ->
                    val rangeY = yRange ?: return@detectTapGestures
                    if (chartSize.width <= 0 || chartSize.height <= 0 || visiblePoints.isEmpty()) {
                        onSelectPoint(null)
                        return@detectTapGestures
                    }
                    val chartW = (chartSize.width - padLeftPx - padRightPx).coerceAtLeast(1f)
                    val chartH = (chartSize.height - padTopPx - padBottomPx).coerceAtLeast(1f)
                    val (minY, spanY) = rangeY
                    val coords = visiblePoints.map { pt ->
                        val x = padLeftPx + (pt.ageDays.toFloat() / maxDays.coerceAtLeast(1)) * chartW
                        val y = padTopPx + chartH - ((pt.value - minY) / spanY).toFloat() * chartH
                        x to y
                    }
                    val idx = GrowthChartHelper.nearestPointIndex(tap.x, tap.y, coords, tapTolerancePx)
                    val tapped = idx?.let { visiblePoints[it] }
                    onSelectPoint(if (tapped != null && tapped == selectedPoint) null else tapped)
                }
            },
    ) {
        val rangeY = yRange ?: return@Canvas
        val (minY, spanY) = rangeY
        val chartW = (size.width - padLeftPx - padRightPx).coerceAtLeast(1f)
        val chartH = (size.height - padTopPx - padBottomPx).coerceAtLeast(1f)

        fun xOf(day: Int): Float = padLeftPx + (day.toFloat() / maxDays.coerceAtLeast(1)) * chartW
        fun yOf(v: Double): Float = padTopPx + chartH - ((v - minY) / spanY).toFloat() * chartH

        // 1. 先绘制不透明 WHO 百分位参考带（P3..P97 与 P15..P85），确保后续网格与曲线清晰叠在色带之上
        fun fillBand(low: List<Pair<Int, Double>>, high: List<Pair<Int, Double>>, color: Color) {
            if (low.isEmpty() || high.isEmpty()) return
            val path = Path().apply {
                moveTo(xOf(low.first().first), yOf(low.first().second))
                low.forEach { lineTo(xOf(it.first), yOf(it.second)) }
                high.reversed().forEach { lineTo(xOf(it.first), yOf(it.second)) }
                close()
            }
            drawPath(path, color = color)
        }
        fillBand(curves[0].second, curves[4].second, bandColorOuter)
        fillBand(curves[1].second, curves[3].second, bandColorInner)

        // 2. 水平与纵向网格线 & 坐标刻度（叠于色带之上不再被覆盖）
        val textPaint = android.graphics.Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.argb(
                (labelTextColor.alpha * 255).toInt(),
                (labelTextColor.red * 255).toInt(),
                (labelTextColor.green * 255).toInt(),
                (labelTextColor.blue * 255).toInt(),
            )
            textSize = 10.dp.toPx()
        }
        val yTicks = 4
        for (i in 0..yTicks) {
            val v = minY + spanY * i / yTicks
            val y = yOf(v)
            drawLine(gridColor, Offset(padLeftPx, y), Offset(padLeftPx + chartW, y), strokeWidth = 1f)
            drawContext.canvas.nativeCanvas.drawText(
                if (i == yTicks) "${"%.0f".format(v)}$unit" else "${"%.0f".format(v)}",
                2.dp.toPx(),
                y + 4.dp.toPx(),
                textPaint,
            )
        }

        val monthStep = when (maxMonths) {
            6 -> 1
            12 -> 2
            24 -> 4
            else -> 12
        }
        var m = 0
        while (m <= maxMonths) {
            val x = xOf((m * 30.4375).toInt().coerceAtMost(maxDays))
            drawLine(gridColor, Offset(x, padTopPx), Offset(x, padTopPx + chartH), strokeWidth = 1f)
            val txt = if (m == 0) "出生" else if (maxMonths == 60) "${m / 12}岁" else "${m}月"
            drawContext.canvas.nativeCanvas.drawText(txt, x - 10.dp.toPx(), padTopPx + chartH + 16.dp.toPx(), textPaint)
            m += monthStep
        }

        // 3. 绘制 5 条百分位参考曲线（P50 采用长虚线、其余采用短虚线，与宝宝粗实线彻底区分）
        val shortDash = PathEffect.dashPathEffect(floatArrayOf(7f, 6f), 0f)
        val medianDash = PathEffect.dashPathEffect(floatArrayOf(15f, 7f), 0f)
        curves.forEachIndexed { idx, (name, pts) ->
            if (pts.size < 2) return@forEachIndexed
            val path = Path().apply {
                moveTo(xOf(pts.first().first), yOf(pts.first().second))
                pts.drop(1).forEach { lineTo(xOf(it.first), yOf(it.second)) }
            }
            val isMedian = idx == 2
            drawPath(
                path = path,
                color = if (isMedian) medianColor else refLineColor,
                style = Stroke(
                    width = if (isMedian) 1.9.dp.toPx() else 1.2.dp.toPx(),
                    pathEffect = if (isMedian) medianDash else shortDash,
                ),
            )
            val last = pts.last()
            drawContext.canvas.nativeCanvas.drawText(
                name,
                padLeftPx + chartW + 4.dp.toPx(),
                yOf(last.second) + 3.dp.toPx(),
                textPaint,
            )
        }

        // 选中点纵向参考线
        if (selectedPoint != null && selectedPoint.ageDays in 0..maxDays) {
            val sx = xOf(selectedPoint.ageDays)
            drawLine(
                color = selectionLineColor,
                start = Offset(sx, padTopPx),
                end = Offset(sx, padTopPx + chartH),
                strokeWidth = 1.4.dp.toPx(),
                pathEffect = shortDash,
            )
        }

        // 4. 绘制宝宝实测折线（先描浅底/暗底外轮廓，再绘粗实线，即使与 P50 重合也清晰可辨）与圆点
        if (visiblePoints.size >= 2) {
            val babyPath = Path().apply {
                moveTo(xOf(visiblePoints.first().ageDays), yOf(visiblePoints.first().value))
                visiblePoints.drop(1).forEach { lineTo(xOf(it.ageDays), yOf(it.value)) }
            }
            drawPath(babyPath, color = pointHaloColor, style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round))
            drawPath(babyPath, color = babyLineColor, style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round))
        }
        visiblePoints.forEach { pt ->
            val c = Offset(xOf(pt.ageDays), yOf(pt.value))
            val isSelected = selectedPoint != null && pt.day == selectedPoint.day && pt.value == selectedPoint.value
            if (isSelected) {
                drawCircle(babyLineColor.copy(alpha = 0.24f), radius = 11.dp.toPx(), center = c)
                drawCircle(pointHaloColor, radius = 6.8.dp.toPx(), center = c)
                drawCircle(babyLineColor, radius = 5.dp.toPx(), center = c)
            } else {
                drawCircle(pointHaloColor, radius = 5.5.dp.toPx(), center = c)
                drawCircle(babyLineColor, radius = 4.dp.toPx(), center = c)
            }
        }
    }
}

@Composable
private fun GrowthRecordCard(
    child: Child,
    record: GrowthRecord,
    weightTable: WhoLmsTable,
    heightTable: WhoLmsTable,
    headTable: WhoLmsTable,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val ageDays = (record.day - child.birthDay).toInt()
    val ageText = Formatters.ageText(child.birthDay, LocalDate.ofEpochDay(record.day))

    KeepsakeSurfaceCard(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(Formatters.date(record.day), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(ageText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    record.weightKg?.let { w ->
                        val p = weightTable.assess(child.gender, ageDays, w)?.shortLabel()
                        MetricValueChip("体重", "${"%.2f".format(w)}kg", p)
                    }
                    record.heightCm?.let { h ->
                        val p = heightTable.assess(child.gender, ageDays, h)?.shortLabel()
                        MetricValueChip("身长", "${"%.1f".format(h)}cm", p)
                    }
                    record.headCm?.let { hc ->
                        val p = headTable.assess(child.gender, ageDays, hc)?.shortLabel()
                        MetricValueChip("头围", "${"%.1f".format(hc)}cm", p)
                    }
                }
                if (record.note.isNotBlank()) {
                    Text(record.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "删除", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun MetricValueChip(label: String, value: String, percentile: String?) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            if (percentile != null) {
                Text(percentile, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

private sealed interface MetricParseResult {
    data object Blank : MetricParseResult
    data class Valid(val value: Double) : MetricParseResult
    data object Invalid : MetricParseResult
}

private fun parsePositiveMetric(raw: String): MetricParseResult {
    val t = raw.trim()
    if (t.isEmpty()) return MetricParseResult.Blank
    val v = t.toDoubleOrNull()
    return if (v != null && v.isFinite() && v > 0.0) MetricParseResult.Valid(v) else MetricParseResult.Invalid
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GrowthEditSheet(
    childId: Long,
    initial: GrowthRecord?,
    isSaving: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (GrowthRecord) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var date by remember(initial) { mutableStateOf(initial?.day?.let(LocalDate::ofEpochDay) ?: LocalDate.now()) }
    var weight by remember(initial) { mutableStateOf(initial?.weightKg?.toString() ?: "") }
    var height by remember(initial) { mutableStateOf(initial?.heightCm?.toString() ?: "") }
    var head by remember(initial) { mutableStateOf(initial?.headCm?.toString() ?: "") }
    var note by remember(initial) { mutableStateOf(initial?.note ?: "") }

    val wRes = parsePositiveMetric(weight)
    val hRes = parsePositiveMetric(height)
    val hcRes = parsePositiveMetric(head)
    val hasError = wRes is MetricParseResult.Invalid || hRes is MetricParseResult.Invalid || hcRes is MetricParseResult.Invalid
    val w = (wRes as? MetricParseResult.Valid)?.value
    val h = (hRes as? MetricParseResult.Valid)?.value
    val hc = (hcRes as? MetricParseResult.Valid)?.value

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (initial == null) "记录生长数据" else "编辑生长数据", style = MaterialTheme.typography.titleLarge)
            DatePickerField(label = "测量日期", date = date, onDateChange = { date = it })
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = weight,
                    onValueChange = { weight = it },
                    label = {
                        Text(
                            text = "体重 (kg)",
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    },
                    isError = wRes is MetricParseResult.Invalid,
                    supportingText = if (wRes is MetricParseResult.Invalid) ({ Text("请输入大于 0 的数字") }) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = height,
                    onValueChange = { height = it },
                    label = {
                        Text(
                            text = "身长 (cm)",
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    },
                    isError = hRes is MetricParseResult.Invalid,
                    supportingText = if (hRes is MetricParseResult.Invalid) ({ Text("请输入大于 0 的数字") }) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            OutlinedTextField(
                value = head,
                onValueChange = { head = it },
                label = { Text("头围 (cm，可选)", maxLines = 1) },
                isError = hcRes is MetricParseResult.Invalid,
                supportingText = if (hcRes is MetricParseResult.Invalid) ({ Text("请输入大于 0 的数字") }) else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("备注（可选）", maxLines = 1) },
                placeholder = {
                    Text(
                        text = "如：满月体检",
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
            KeepsakePrimaryButton(
                onClick = {
                    onSave(
                        GrowthRecord(
                            id = initial?.id ?: 0,
                            childId = childId,
                            day = date.toEpochDay(),
                            weightKg = w,
                            heightCm = h,
                            headCm = hc,
                            note = note.trim(),
                            syncId = initial?.syncId ?: "",
                        )
                    )
                },
                enabled = !isSaving && !hasError && (w != null || h != null || hc != null),
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("保存")
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
