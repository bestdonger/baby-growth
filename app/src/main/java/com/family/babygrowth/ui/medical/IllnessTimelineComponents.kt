package com.family.babygrowth.ui.medical

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.family.babygrowth.data.BabyRepository
import com.family.babygrowth.data.CareTimeHelper
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.IllnessCodec
import com.family.babygrowth.data.IllnessDetails
import com.family.babygrowth.data.IllnessHelper
import com.family.babygrowth.data.IllnessPreset
import com.family.babygrowth.data.MeasureSite
import com.family.babygrowth.data.db.MedicalRecord
import com.family.babygrowth.ui.components.DateTimePickerField
import com.family.babygrowth.ui.components.KeepsakePrimaryButton
import com.family.babygrowth.ui.components.KeepsakeSurfaceCard
import com.family.babygrowth.ui.components.StatusBadge
import com.family.babygrowth.ui.theme.AppTheme
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TemperatureCurveCard(
    records: List<MedicalRecord>,
    nowMillis: Long,
    rangeHours: Int,
    onRangeHoursChange: (Int) -> Unit,
    onQuickAddTemp: () -> Unit,
    onQuickAddMed: () -> Unit,
    onCopySummary: () -> Unit,
) {
    val sem = AppTheme.colors
    val cfg = LocalConfiguration.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val windowWidthDp = with(density) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp().value }
    val stackActions = cfg.fontScale >= 1.25f || windowWidthDp < 360f
    val tempPoints = remember(records, nowMillis, rangeHours) {
        IllnessHelper.temperatureSeries(records, nowMillis, rangeHours)
    }
    val medPoints = remember(records, nowMillis, rangeHours) {
        IllnessHelper.medicationSeries(records, nowMillis, rangeHours)
    }
    val maxTemp = tempPoints.maxOfOrNull { it.tempC }
    val chipBorder = FilterChipDefaults.filterChipBorder(
        enabled = true,
        selected = false,
        borderColor = MaterialTheme.colorScheme.outline,
        selectedBorderColor = MaterialTheme.colorScheme.primary,
    )

    KeepsakeSurfaceCard {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("体温与用药时间线", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "仅客观记录体温、症状与实际给药时间",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(
                    onClick = onCopySummary,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.heightIn(min = 40.dp),
                ) {
                    Text("复制就诊摘要", style = MaterialTheme.typography.labelMedium)
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(24 to "近24小时", 72 to "近72小时", 168 to "近7天").forEach { (hrs, label) ->
                    val isSelected = rangeHours == hrs
                    FilterChip(
                        selected = isSelected,
                        onClick = { onRangeHoursChange(hrs) },
                        border = chipBorder,
                        leadingIcon = if (isSelected) {
                            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        } else null,
                        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (maxTemp != null) {
                    val fg = when {
                        maxTemp >= IllnessPreset.HIGH_FEVER_REF_C -> sem.statusOverdue
                        maxTemp >= IllnessPreset.FEVER_THRESHOLD_C -> sem.statusSoon
                        else -> sem.statusDone
                    }
                    val bg = when {
                        maxTemp >= IllnessPreset.HIGH_FEVER_REF_C -> sem.statusOverdueBg
                        maxTemp >= IllnessPreset.FEVER_THRESHOLD_C -> sem.statusSoonBg
                        else -> sem.statusDoneBg
                    }
                    StatusBadge(text = "最高 ${String.format(Locale.US, "%.1f", maxTemp)}℃", fg = fg, bg = bg)
                }
                if (medPoints.isNotEmpty()) {
                    val lastMed = medPoints.last()
                    val elapsedMin = ((nowMillis - lastMed.timeMillis) / 60_000L).coerceAtLeast(0L)
                    StatusBadge(
                        text = "最近用药：${lastMed.medName} · ${Formatters.durationMinutes(elapsedMin)}前",
                        fg = sem.brandText,
                        bg = sem.brandContainer,
                    )
                }
            }

            if (tempPoints.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "当前时间段暂无体温记录，点击下方「记体温」或「记用药 / 症状」开始记录病程。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            } else {
                TemperatureTrendCanvas(
                    tempPoints = tempPoints,
                    medPoints = medPoints,
                    nowMillis = nowMillis,
                    rangeHours = rangeHours,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(184.dp),
                )
                Text(
                    text = "虚线为 37.5℃ / 38.5℃ 客观刻度参考；◆ 为给药时间点",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (stackActions) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    KeepsakePrimaryButton(
                        onClick = onQuickAddTemp,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text("+ 记体温", style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = onQuickAddMed,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text("+ 记用药 / 症状", style = MaterialTheme.typography.labelLarge)
                    }
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    KeepsakePrimaryButton(
                        onClick = onQuickAddTemp,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text("+ 记体温", style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = onQuickAddMed,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text("+ 记用药 / 症状", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun TemperatureTrendCanvas(
    tempPoints: List<com.family.babygrowth.data.TempPoint>,
    medPoints: List<com.family.babygrowth.data.MedPoint>,
    nowMillis: Long,
    rangeHours: Int,
    modifier: Modifier = Modifier,
) {
    val sem = AppTheme.colors
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val gridColor = sem.chartGrid
    val lineColor = sem.chartBabyLine
    val haloColor = sem.chartPointHalo
    val ref375Color = sem.statusSoon
    val ref385Color = sem.statusOverdue
    val medMarkerColor = sem.brandText

    // 无障碍读屏摘要：完整播报趋势图中的体温点与用药时间点
    val accessibleSummary = remember(tempPoints, medPoints, rangeHours) {
        buildString {
            val maxT = tempPoints.maxOfOrNull { it.tempC }
            val latestT = tempPoints.lastOrNull()
            append("近${rangeHours}小时体温趋势图，共${tempPoints.size}次体温记录")
            if (maxT != null) append("，最高${String.format(Locale.US, "%.1f", maxT)}摄氏度")
            if (latestT != null) {
                append("，最近一次${Formatters.dateTime(latestT.timeMillis)}为${String.format(Locale.US, "%.1f", latestT.tempC)}摄氏度")
            }
            if (medPoints.isNotEmpty()) {
                val meds = medPoints.joinToString("、") { mp ->
                    "${Formatters.time(mp.timeMillis)} ${mp.medName}${mp.medDose?.let { " $it" } ?: ""}"
                }
                append("；期间用药${medPoints.size}次：$meds")
            }
        }
    }

    Canvas(
        modifier = modifier.semantics {
            contentDescription = accessibleSummary
        },
    ) {
        val axisFontPx = 10.sp.toPx()
        val axisPaint = android.graphics.Paint().apply {
            isAntiAlias = true
            color = labelColor.toArgb()
            textSize = axisFontPx
            textAlign = android.graphics.Paint.Align.RIGHT
        }
        val xPaint = android.graphics.Paint().apply {
            isAntiAlias = true
            color = labelColor.toArgb()
            textSize = axisFontPx
            textAlign = android.graphics.Paint.Align.CENTER
        }

        val rangeMs = rangeHours.toLong() * 3_600_000L
        val startMs = nowMillis - rangeMs
        val endMs = nowMillis

        val minRaw = tempPoints.minOf { it.tempC }
        val maxRaw = tempPoints.maxOf { it.tempC }
        val minY = floor(minOf(36.0, minRaw - 0.3) * 2.0) / 2.0
        val maxY = ceil(maxOf(39.5, maxRaw + 0.3) * 2.0) / 2.0
        val spanY = (maxY - minY).coerceAtLeast(1.0)

        // 按缩放后 sp 字体实际测量留白，防止大字号裁切刻度
        val measuredLeft = axisPaint.measureText("43℃") + 10.dp.toPx()
        val padLeft = measuredLeft.coerceAtLeast(40.dp.toPx())
        val padRight = 16.dp.toPx()
        val padTop = (axisFontPx * 0.8f).coerceAtLeast(14.dp.toPx())
        val padBottom = (axisFontPx * 2.2f).coerceAtLeast(26.dp.toPx())
        val chartW = (size.width - padLeft - padRight).coerceAtLeast(1f)
        val chartH = (size.height - padTop - padBottom).coerceAtLeast(1f)

        fun xOf(ms: Long): Float {
            val f = ((ms - startMs).toDouble() / rangeMs.toDouble()).toFloat().coerceIn(0f, 1f)
            return padLeft + f * chartW
        }

        fun yOf(temp: Double): Float {
            val f = ((temp - minY) / spanY).toFloat().coerceIn(0f, 1f)
            return padTop + (1f - f) * chartH
        }

        // 整数℃网格线
        val firstTick = ceil(minY).toInt()
        val lastTick = floor(maxY).toInt()
        for (deg in firstTick..lastTick) {
            val y = yOf(deg.toDouble())
            drawLine(
                color = gridColor.copy(alpha = 0.28f),
                start = Offset(padLeft, y),
                end = Offset(padLeft + chartW, y),
                strokeWidth = 1.dp.toPx(),
            )
            drawContext.canvas.nativeCanvas.drawText("${deg}℃", padLeft - 6.dp.toPx(), y + axisFontPx * 0.35f, axisPaint)
        }

        // 37.5℃ 与 38.5℃ 客观参考虚线
        val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
        listOf(
            IllnessPreset.FEVER_THRESHOLD_C to ref375Color,
            IllnessPreset.HIGH_FEVER_REF_C to ref385Color,
        ).forEach { (refTemp, col) ->
            if (refTemp in minY..maxY) {
                val y = yOf(refTemp)
                drawLine(
                    color = col,
                    start = Offset(padLeft, y),
                    end = Offset(padLeft + chartW, y),
                    strokeWidth = 1.3.dp.toPx(),
                    pathEffect = dash,
                )
            }
        }

        // 体温折线（描边光晕 + 实线）
        if (tempPoints.size >= 2) {
            val path = Path()
            tempPoints.forEachIndexed { idx, pt ->
                val p = Offset(xOf(pt.timeMillis), yOf(pt.tempC))
                if (idx == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            }
            drawPath(
                path = path,
                color = haloColor,
                style = Stroke(width = 4.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            drawPath(
                path = path,
                color = lineColor,
                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }

        // 体温数据点
        tempPoints.forEach { pt ->
            val center = Offset(xOf(pt.timeMillis), yOf(pt.tempC))
            drawCircle(color = haloColor, radius = 5.2.dp.toPx(), center = center)
            val dotColor = when {
                pt.tempC >= IllnessPreset.HIGH_FEVER_REF_C -> ref385Color
                pt.tempC >= IllnessPreset.FEVER_THRESHOLD_C -> ref375Color
                else -> lineColor
            }
            drawCircle(color = dotColor, radius = 3.5.dp.toPx(), center = center)
        }

        // 给药时间菱形标记
        val medY = padTop + chartH - 6.dp.toPx()
        val r = 4.5.dp.toPx()
        medPoints.forEach { mp ->
            val cx = xOf(mp.timeMillis)
            val diamond = Path().apply {
                moveTo(cx, medY - r)
                lineTo(cx + r, medY)
                lineTo(cx, medY + r)
                lineTo(cx - r, medY)
                close()
            }
            drawPath(diamond, color = haloColor, style = Stroke(width = 2.5.dp.toPx()))
            drawPath(diamond, color = medMarkerColor)
        }

        // X 轴时间刻度（起点 / 中点 / 现在）
        val zone = ZoneId.systemDefault()
        fun fmtTick(ms: Long): String {
            val zdt = Instant.ofEpochMilli(ms).atZone(zone)
            return if (rangeHours <= 24) {
                String.format(Locale.US, "%02d:%02d", zdt.hour, zdt.minute)
            } else {
                String.format(Locale.US, "%d/%d %02d时", zdt.monthValue, zdt.dayOfMonth, zdt.hour)
            }
        }
        val ticks = listOf(startMs, startMs + rangeMs / 2, endMs)
        ticks.forEachIndexed { idx, ts ->
            val label = if (idx == 2) "现在" else fmtTick(ts)
            val halfW = xPaint.measureText(label) / 2f
            val x = when (idx) {
                0 -> (padLeft + halfW).coerceAtMost(padLeft + chartW / 3f)
                2 -> (padLeft + chartW - halfW).coerceAtLeast(padLeft + chartW * 2f / 3f)
                else -> padLeft + chartW / 2f
            }
            drawContext.canvas.nativeCanvas.drawText(
                label,
                x,
                padTop + chartH + axisFontPx * 1.6f,
                xPaint,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun IllnessEventEditorSheet(
    childId: Long,
    initial: MedicalRecord?,
    initialFocusMed: Boolean,
    latestMedHint: String? = null,
    isSaving: Boolean,
    saveErrorText: String?,
    onDismiss: () -> Unit,
    onSave: (
        record: MedicalRecord,
        expectedSyncId: String?,
        expectedUpdatedAt: Long?,
        expectedRevisedAt: Long?,
    ) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { !isSaving },
    )
    val lifecycleOwner = LocalLifecycleOwner.current
    val draftKey = "${childId}_${initial?.id ?: 0L}_${initialFocusMed}"
    val initDetails = initial?.illnessDetails

    // 记录打开编辑器时的版本快照，供事务乐观锁校验，避免覆盖家人并发同步的最新内容
    val originalSyncId = rememberSaveable(draftKey) {
        mutableStateOf<String?>(initial?.syncId?.takeIf { it.isNotBlank() })
    }.value
    val originalUpdatedAt = rememberSaveable(draftKey) {
        mutableStateOf<Long?>(initial?.updatedAt)
    }.value
    val originalRevisedAt = rememberSaveable(draftKey) {
        mutableStateOf<Long?>(
            if (initial == null) null else (initDetails?.revisedAt ?: BabyRepository.NO_SOLID_REVISION)
        )
    }.value

    val initialMillis = rememberSaveable(draftKey) {
        initDetails?.eventTime ?: System.currentTimeMillis()
    }
    val initialTime = remember(initialMillis) { CareTimeHelper.fromEpochMillis(initialMillis) }
    var recordDateEpochDay by rememberSaveable(draftKey) { mutableLongStateOf(initialTime.date.toEpochDay()) }
    val recordDate = LocalDate.ofEpochDay(recordDateEpochDay)
    var recordHour by rememberSaveable(draftKey) { mutableIntStateOf(initialTime.hour) }
    var recordMinute by rememberSaveable(draftKey) { mutableIntStateOf(initialTime.minute) }
    var timeModified by rememberSaveable(draftKey) { mutableStateOf(false) }

    // 实时时钟状态：避免打开弹窗停留或切回前台后“未来时间”按钮状态陈旧
    var sheetNowMillis by remember(draftKey) { mutableLongStateOf(System.currentTimeMillis()) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                sheetNowMillis = System.currentTimeMillis()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(lifecycleOwner, draftKey) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                sheetNowMillis = System.currentTimeMillis()
                delay(15_000L)
            }
        }
    }

    var tempText by rememberSaveable(draftKey) {
        mutableStateOf(initDetails?.tempC?.let { String.format(Locale.US, "%.1f", it) } ?: "")
    }
    // 严格保留原始可空测量部位（null 表示未记录），绝不擅自预选“耳温”伪造数据
    var measureSite by rememberSaveable(draftKey) {
        mutableStateOf(initDetails?.measureSite)
    }
    var medName by rememberSaveable(draftKey) {
        mutableStateOf(initDetails?.medName ?: "")
    }
    var medDose by rememberSaveable(draftKey) {
        mutableStateOf(initDetails?.medDose ?: "")
    }
    var symptoms by rememberSaveable(draftKey) {
        mutableStateOf(initDetails?.symptoms ?: emptyList())
    }
    var note by rememberSaveable(draftKey) {
        mutableStateOf(initial?.note ?: "")
    }

    fun updateMedNameSafely(newRawName: String) {
        val prevTrimmed = medName.trim()
        val nextTrimmed = newRawName.trim()
        // 只要更换成不同药品，立即清空上次剂量，防止把布洛芬剂量误带到对乙酰氨基酚等其他药品上
        if (prevTrimmed != nextTrimmed) {
            medDose = ""
        }
        medName = newRawName
    }

    fun resolveMillis(): Long = if (timeModified) {
        CareTimeHelper.toEpochMillis(recordDate, recordHour, recordMinute)
    } else {
        initialMillis
    }

    val selectedMillis = resolveMillis()
    val isFutureTime = (timeModified || initial != null) && selectedMillis > sheetNowMillis

    val parsedTemp = if (tempText.isBlank()) null else IllnessCodec.parseTempInput(tempText)
    val tempInvalid = tempText.isNotBlank() && parsedTemp == null
    val hasValidContent = parsedTemp != null || medName.isNotBlank() || symptoms.isNotEmpty()

    val chipBorder = FilterChipDefaults.filterChipBorder(
        enabled = true,
        selected = false,
        borderColor = MaterialTheme.colorScheme.outline,
        selectedBorderColor = MaterialTheme.colorScheme.primary,
    )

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
            Text(
                text = when {
                    initial != null -> "编辑病程记录"
                    initialFocusMed -> "记录用药 / 症状"
                    else -> "记录体温 / 病程"
                },
                style = MaterialTheme.typography.titleLarge,
            )

            if (!latestMedHint.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = latestMedHint,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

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

            DateTimePickerField(
                label = "记录时间",
                date = recordDate,
                hour = recordHour,
                minute = recordMinute,
                onDateChange = {
                    sheetNowMillis = System.currentTimeMillis()
                    recordDateEpochDay = it.toEpochDay()
                    timeModified = true
                },
                onTimeChange = { h, m ->
                    sheetNowMillis = System.currentTimeMillis()
                    recordHour = h
                    recordMinute = m
                    timeModified = true
                },
                errorText = if (isFutureTime) "记录时间不能晚于当前时间" else null,
            )

            // 体温输入区
            Text("体温（可选，34.0 ~ 43.0℃）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(
                value = tempText,
                onValueChange = { tempText = it },
                label = { Text("体温（℃）") },
                placeholder = { Text("如 38.4") },
                isError = tempInvalid,
                supportingText = if (tempInvalid) {
                    { Text("请输入 34.0 ~ 43.0 之间的有效体温") }
                } else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                enabled = !isSaving,
                modifier = Modifier.fillMaxWidth(),
            )
            if (tempText.isNotBlank()) {
                Text("测量部位（可选）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val siteOptions: List<Pair<String?, String>> = listOf(null to "未记录") +
                        MeasureSite.ALL.map { it to MeasureSite.label(it) }
                    siteOptions.forEach { (siteVal, label) ->
                        val selected = measureSite == siteVal
                        FilterChip(
                            selected = selected,
                            onClick = { if (!isSaving) measureSite = siteVal },
                            border = chipBorder,
                            leadingIcon = if (selected) {
                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else null,
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
            }

            // 用药输入区（仅记录事实，不推算剂量）
            Text("实际给药（可选，仅记录事实，不推算剂量）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IllnessPreset.COMMON_MEDS.forEach { preset ->
                    val selected = medName.trim() == preset
                    FilterChip(
                        selected = selected,
                        onClick = {
                            if (!isSaving) {
                                updateMedNameSafely(if (selected) "" else preset)
                            }
                        },
                        border = chipBorder,
                        leadingIcon = if (selected) {
                            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp)) }
                        } else null,
                        label = { Text(preset, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = medName,
                    onValueChange = { updateMedNameSafely(it) },
                    label = { Text("药品名称") },
                    placeholder = { Text("点上方或输入") },
                    singleLine = true,
                    enabled = !isSaving,
                    modifier = Modifier.weight(1.2f),
                )
                OutlinedTextField(
                    value = medDose,
                    onValueChange = { medDose = it },
                    label = { Text("实际剂量") },
                    placeholder = { Text("如 2.5ml") },
                    singleLine = true,
                    enabled = !isSaving && medName.isNotBlank(),
                    modifier = Modifier.weight(1f),
                )
            }

            // 症状标签多选
            Text("伴随症状 / 精神状态（可多选）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IllnessPreset.COMMON_SYMPTOMS.forEach { tag ->
                    val selected = tag in symptoms
                    FilterChip(
                        selected = selected,
                        onClick = {
                            if (!isSaving) {
                                symptoms = if (selected) symptoms - tag else symptoms + tag
                            }
                        },
                        border = chipBorder,
                        leadingIcon = if (selected) {
                            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp)) }
                        } else null,
                        label = { Text(tag, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("补充备注（可选）", maxLines = 1) },
                placeholder = {
                    Text(
                        text = "如：物理降温、精神状态、喝水情况",
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                },
                minLines = 2,
                enabled = !isSaving,
                modifier = Modifier.fillMaxWidth(),
            )

            KeepsakePrimaryButton(
                onClick = {
                    val now = System.currentTimeMillis()
                    sheetNowMillis = now
                    val eventMs = resolveMillis()
                    if (eventMs > now) return@KeepsakePrimaryButton
                    val details = IllnessCodec.sanitize(
                        IllnessDetails(
                            eventTime = eventMs,
                            tempC = parsedTemp,
                            measureSite = if (parsedTemp != null) measureSite else null,
                            medName = medName.trim().ifEmpty { null },
                            medDose = if (medName.isNotBlank()) medDose.trim().ifEmpty { null } else null,
                            symptoms = symptoms,
                            revisedAt = now,
                        )
                    )
                    val eventDate = Instant.ofEpochMilli(eventMs).atZone(ZoneId.systemDefault()).toLocalDate()
                    val record = MedicalRecord(
                        id = initial?.id ?: 0L,
                        childId = childId,
                        day = eventDate.toEpochDay(),
                        kind = MedicalRecord.ILLNESS,
                        hospital = initial?.hospital ?: "",
                        title = IllnessHelper.buildLegacyReadableTitle(details),
                        note = note.trim(),
                        syncId = initial?.syncId ?: "",
                        illnessDetails = details,
                    )
                    onSave(record, originalSyncId, originalUpdatedAt, originalRevisedAt)
                },
                enabled = !isSaving && !isFutureTime && !tempInvalid && hasValidContent,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(if (initial == null) "保存病程记录" else "保存修改")
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
