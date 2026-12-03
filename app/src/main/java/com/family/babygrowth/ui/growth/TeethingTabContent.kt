package com.family.babygrowth.ui.growth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.ToothArchLayout
import com.family.babygrowth.data.ToothCatalog
import com.family.babygrowth.data.ToothDef
import com.family.babygrowth.data.ToothShape
import com.family.babygrowth.data.ToothSlot
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.ToothRecord
import com.family.babygrowth.ui.components.DatePickerField
import com.family.babygrowth.ui.components.EmptyPlaceholder
import com.family.babygrowth.ui.components.StatusBadge
import com.family.babygrowth.ui.components.rememberCurrentDate
import com.family.babygrowth.ui.theme.AppTheme
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TeethingArchCard(
    childId: Long,
    teeth: List<ToothRecord>,
    onToothClick: (ToothDef, ToothRecord?) -> Unit,
) {
    val sem = AppTheme.colors
    val haptic = LocalHapticFeedback.current
    val byKey = remember(teeth) { teeth.associateBy { it.toothKey } }
    val orderMap = remember(teeth) {
        teeth.sortedWith(compareBy<ToothRecord> { it.eruptedDay }.thenBy { it.toothKey })
            .mapIndexed { idx, r -> r.toothKey to (idx + 1) }
            .toMap()
    }
    var selectedToothKey by rememberSaveable(childId) { mutableStateOf<String?>("81") }
    var showAllListSheet by rememberSaveable(childId) { mutableStateOf(false) }

    val selectedDef = remember(selectedToothKey) {
        selectedToothKey?.let(ToothCatalog::byKey)
    }
    val cardBorder = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = cardBorder,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("20 颗乳牙萌出图谱", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "轻点小牙齿查看月龄，再点一次或点下方按钮记录",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusBadge(
                        text = "已萌出 ${teeth.size}/20",
                        fg = sem.brandText,
                        bg = sem.brandContainer,
                    )
                    TextButton(
                        onClick = { showAllListSheet = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.heightIn(min = 40.dp),
                    ) {
                        Text("列表 ›", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            // 可随大字体缩放的真实 Compose 方位标签 + 居中马蹄形宝宝口腔插画
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.widthIn(max = 340.dp).fillMaxWidth().padding(horizontal = 6.dp),
                ) {
                    Text("宝宝右侧", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("上牙", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("宝宝左侧", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                BabyMouthToothChart(
                    childId = childId,
                    byKey = byKey,
                    orderMap = orderMap,
                    selectedKey = selectedToothKey,
                    onTapTooth = { tapped ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (selectedToothKey == tapped.key) {
                            onToothClick(tapped, byKey[tapped.key])
                        } else {
                            selectedToothKey = tapped.key
                        }
                    },
                    modifier = Modifier
                        .widthIn(max = 340.dp)
                        .fillMaxWidth()
                        .aspectRatio(0.96f),
                )

                Text("下牙", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            // 选中牙齿实时预览与 >= 48dp 主操作条（防误触 + 随手查参考月龄）
            SelectedToothActionBar(
                toothDef = selectedDef,
                record = selectedDef?.let { byKey[it.key] },
                order = selectedDef?.let { orderMap[it.key] },
                onAction = { def -> onToothClick(def, byKey[def.key]) },
            )

            // 简洁图例
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val enamelColor = if (sem.isDark) Color(0xFFF7F2E8) else Color(0xFFFFFDF8)
                val toothBorder = if (sem.isDark) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary
                val socketLegendBorder = if (sem.isDark) MaterialTheme.colorScheme.outline else Color(0xFF655E78)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(13.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(enamelColor)
                            .border(1.5.dp, toothBorder, RoundedCornerShape(4.dp)),
                    )
                    Text("已萌出（奶白牙 + 顺序号）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(13.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .border(1.dp, socketLegendBorder, RoundedCornerShape(4.dp)),
                    )
                    Text("未萌出牙槽", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    if (showAllListSheet) {
        AllTeethListSheet(
            byKey = byKey,
            orderMap = orderMap,
            onPreview = { def ->
                selectedToothKey = def.key
                showAllListSheet = false
            },
            onEdit = { def ->
                selectedToothKey = def.key
                showAllListSheet = false
                onToothClick(def, byKey[def.key])
            },
            onDismiss = { showAllListSheet = false },
        )
    }
}

@Composable
private fun BabyMouthToothChart(
    childId: Long,
    byKey: Map<String, ToothRecord>,
    orderMap: Map<String, Int>,
    selectedKey: String?,
    onTapTooth: (ToothDef) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sem = AppTheme.colors
    val cs = MaterialTheme.colorScheme
    val isDark = sem.isDark

    // 口腔与牙龈柔和粉色系：兼顾 5 套主题浅色与深色模式，绝不刺眼
    val mouthLipBg = if (isDark) Color(0xFF33202A) else Color(0xFFFDEAF0)
    val mouthLipStroke = if (isDark) Color(0xFF6B4254) else Color(0xFFE7B6C5)
    val oralCavityBg = if (isDark) Color(0xFF23151C) else Color(0xFFF6D5DF)
    val gumArcColor = if (isDark) Color(0xFF5A3142) else Color(0xFFF2BBCB)
    val tongueColor = if (isDark) Color(0xFF472534) else Color(0xFFEDAFC0)
    val tongueCrease = if (isDark) Color(0xFF6A3B50) else Color(0xFFD995A8)

    // 奶白色逼真小牙齿 + 深主题色轮廓与序号（全 10 套色板对比度均 >= 6.4:1）
    val enamelFill = if (isDark) Color(0xFFF7F2E8) else Color(0xFFFFFDF8)
    val enamelHighlight = Color.White.copy(alpha = if (isDark) 0.55f else 0.88f)
    val toothInkColor = if (isDark) cs.onPrimary else cs.primary
    val molarGrooveColor = toothInkColor.copy(alpha = 0.16f)
    val socketFill = if (isDark) cs.surface.copy(alpha = 0.52f) else cs.surface.copy(alpha = 0.68f)
    // 浅色下确保全 5 套主题牙槽虚线对牙龈与槽内两侧均 >= 3.3:1（覆盖 Rosé Pine 浅色边界）
    val socketStroke = if (isDark) cs.outline else Color(0xFF655E78)
    val selectionAccent = cs.primary

    val latestOnTapTooth by rememberUpdatedState(onTapTooth)

    val accessibleSummary = remember(byKey, orderMap) {
        val eruptedNames = ToothCatalog.ALL.mapNotNull { def ->
            byKey[def.key] ?: return@mapNotNull null
            val ord = orderMap[def.key] ?: 0
            "第${ord}颗${def.fullName}"
        }
        if (eruptedNames.isEmpty()) {
            "宝宝 20 颗乳牙口腔图谱，目前尚未记录已萌出乳牙，可点击右侧列表按钮逐颗预览或记录"
        } else {
            "宝宝 20 颗乳牙口腔图谱，已萌出 ${eruptedNames.size} 颗：${eruptedNames.joinToString("、")}"
        }
    }

    Canvas(
        modifier = modifier
            .semantics { contentDescription = accessibleSummary }
            .pointerInput(childId) {
                detectTapGestures { offset ->
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    if (w <= 0f || h <= 0f) return@detectTapGestures
                    val slots = ToothArchLayout.layoutSlots(widthPx = w, heightPx = h)
                    val hit = ToothArchLayout.hitTest(
                        tapX = offset.x,
                        tapY = offset.y,
                        slots = slots,
                        tolerancePx = 4.dp.toPx(),
                    )
                    if (hit != null) {
                        latestOnTapTooth(hit)
                    }
                }
            },
    ) {
        val w = size.width
        val h = size.height
        val unit = minOf(w, h)
        val cx = w * 0.5f
        val cy = h * 0.5f

        // 1. 外层柔粉唇廓椭圆
        val lipMarginX = w * 0.03f
        val lipMarginY = h * 0.03f
        val lipRect = Rect(lipMarginX, lipMarginY, w - lipMarginX, h - lipMarginY)
        drawOval(
            color = mouthLipBg,
            topLeft = lipRect.topLeft,
            size = lipRect.size,
        )
        drawOval(
            color = mouthLipStroke,
            topLeft = lipRect.topLeft,
            size = lipRect.size,
            style = Stroke(width = 1.4.dp.toPx()),
        )

        // 2. 内层口腔腔体椭圆
        val cavMarginX = w * 0.085f
        val cavMarginY = h * 0.085f
        val cavRect = Rect(cavMarginX, cavMarginY, w - cavMarginX, h - cavMarginY)
        drawOval(
            color = oralCavityBg,
            topLeft = cavRect.topLeft,
            size = cavRect.size,
        )

        // 3. 可爱小舌头轮廓（位于下颌偏中下方）
        val tongueW = w * 0.34f
        val tongueH = h * 0.16f
        val tongueTop = cy - h * 0.025f
        drawOval(
            color = tongueColor,
            topLeft = Offset(cx - tongueW / 2f, tongueTop),
            size = Size(tongueW, tongueH),
        )
        drawLine(
            color = tongueCrease,
            start = Offset(cx, tongueTop + tongueH * 0.25f),
            end = Offset(cx, tongueTop + tongueH * 0.72f),
            strokeWidth = 1.4.dp.toPx(),
            cap = StrokeCap.Round,
        )

        // 4. 上下马蹄形粉嫩牙龈弧
        val gumStrokeW = unit * 0.125f
        val rx = w * 0.365f
        val ry = h * 0.295f
        val upperGumRect = Rect(cx - rx, h * 0.435f - ry, cx + rx, h * 0.435f + ry)
        drawArc(
            color = gumArcColor,
            startAngle = 185f,
            sweepAngle = 170f,
            useCenter = false,
            topLeft = upperGumRect.topLeft,
            size = upperGumRect.size,
            style = Stroke(width = gumStrokeW, cap = StrokeCap.Round),
        )
        val lowerGumRect = Rect(cx - rx, h * 0.565f - ry, cx + rx, h * 0.565f + ry)
        drawArc(
            color = gumArcColor,
            startAngle = 5f,
            sweepAngle = 170f,
            useCenter = false,
            topLeft = lowerGumRect.topLeft,
            size = lowerGumRect.size,
            style = Stroke(width = gumStrokeW, cap = StrokeCap.Round),
        )

        // 轻量垂直中线参考虚线（极淡不抢戏）
        val midDash = PathEffect.dashPathEffect(floatArrayOf(5f, 6f), 0f)
        drawLine(
            color = mouthLipStroke.copy(alpha = 0.65f),
            start = Offset(cx, h * 0.19f),
            end = Offset(cx, h * 0.81f),
            strokeWidth = 1.dp.toPx(),
            pathEffect = midDash,
        )

        // 5. 20 颗差异化形态小乳牙（选中态严格绘制于牙齿轮廓内/边上，绝不侵入邻牙）
        val slots = ToothArchLayout.layoutSlots(w, h)
        val socketDash = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f)
        val baseOrderFontPx = (unit * 0.039f).coerceAtMost(13.sp.toPx())
        val shadowOffsetPx = 1.5.dp.toPx()

        for (slot in slots) {
            val rec = byKey[slot.def.key]
            val erupted = rec != null
            val isSelected = selectedKey == slot.def.key
            val order = orderMap[slot.def.key]
            val toothPath = buildCuteToothPath(slot, insetRatio = 1f)
            val innerSelectedPath = if (isSelected) buildCuteToothPath(slot, insetRatio = 0.78f) else null

            withTransform({
                translate(left = slot.cx, top = slot.cy)
                rotate(degrees = slot.rotationDeg, pivot = Offset.Zero)
            }) {
                if (erupted) {
                    // 轻微立体阴影
                    withTransform({ translate(left = 0f, top = shadowOffsetPx) }) {
                        drawPath(path = toothPath, color = Color.Black.copy(alpha = 0.14f))
                    }
                    // 奶白色釉质牙冠
                    drawPath(path = toothPath, color = enamelFill)
                    // 磨牙轻淡十字窝沟细节（仅画在牙冠外缘区域，中心由序号底托保持纯釉质对比度）
                    if (slot.def.shape == ToothShape.FIRST_MOLAR || slot.def.shape == ToothShape.SECOND_MOLAR) {
                        val gw = slot.halfWidth * 0.44f
                        val gh = slot.halfHeight * 0.36f
                        drawLine(molarGrooveColor, Offset(-gw, 0f), Offset(gw, 0f), strokeWidth = 1.1.dp.toPx(), cap = StrokeCap.Round)
                        drawLine(molarGrooveColor, Offset(0f, -gh), Offset(0f, gh), strokeWidth = 1.1.dp.toPx(), cap = StrokeCap.Round)
                    }
                    // 左上釉质小高光
                    drawOval(
                        color = enamelHighlight,
                        topLeft = Offset(-slot.halfWidth * 0.56f, -slot.halfHeight * 0.58f),
                        size = Size(slot.halfWidth * 0.50f, slot.halfHeight * 0.26f),
                    )
                    // 清晰主题色牙冠轮廓（选中时加粗并用内圈高对比提示，不向外扩散侵入邻牙）
                    drawPath(
                        path = toothPath,
                        color = toothInkColor,
                        style = Stroke(width = if (isSelected) 2.4.dp.toPx() else 1.6.dp.toPx(), join = StrokeJoin.Round),
                    )
                    if (innerSelectedPath != null) {
                        drawPath(
                            path = innerSelectedPath,
                            color = toothInkColor.copy(alpha = 0.35f),
                            style = Stroke(width = 1.2.dp.toPx(), join = StrokeJoin.Round),
                        )
                    }
                } else {
                    // 未萌出淡色虚线牙槽（选中时实线高亮 + 柔和内填色，严格保持在轮廓内部）
                    drawPath(
                        path = toothPath,
                        color = if (isSelected) selectionAccent.copy(alpha = 0.22f) else socketFill,
                    )
                    drawPath(
                        path = toothPath,
                        color = if (isSelected) selectionAccent else socketStroke,
                        style = Stroke(
                            width = if (isSelected) 2.2.dp.toPx() else 1.25.dp.toPx(),
                            pathEffect = if (isSelected) null else socketDash,
                            join = StrokeJoin.Round,
                        ),
                    )
                    if (innerSelectedPath != null) {
                        drawPath(
                            path = innerSelectedPath,
                            color = selectionAccent.copy(alpha = 0.45f),
                            style = Stroke(width = 1.dp.toPx(), join = StrokeJoin.Round),
                        )
                    }
                }
            }

            // 已萌出序号保持正立绘制：先在正中恢复一块纯釉质底托，保证磨牙窝沟不拉低对比度，且自适应牙冠宽度不溢出
            if (erupted && order != null) {
                val orderText = order.toString()
                val orderPaint = android.graphics.Paint().apply {
                    isAntiAlias = true
                    color = toothInkColor.toArgb()
                    textSize = baseOrderFontPx
                    textAlign = android.graphics.Paint.Align.CENTER
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                }
                val maxLabelW = slot.halfWidth * 1.38f
                val measuredW = orderPaint.measureText(orderText)
                if (measuredW > maxLabelW && measuredW > 0f) {
                    orderPaint.textSize = (baseOrderFontPx * (maxLabelW / measuredW)).coerceAtLeast(8.dp.toPx())
                }
                if (slot.def.shape == ToothShape.FIRST_MOLAR || slot.def.shape == ToothShape.SECOND_MOLAR) {
                    drawCircle(
                        color = enamelFill,
                        radius = minOf(slot.halfWidth, slot.halfHeight) * 0.52f,
                        center = Offset(slot.cx, slot.cy),
                    )
                }
                val fm = orderPaint.fontMetrics
                val baseline = slot.cy - (fm.ascent + fm.descent) / 2f
                drawContext.canvas.nativeCanvas.drawText(orderText, slot.cx, baseline, orderPaint)
            }
        }
    }
}

/** 按牙型绘制圆润可爱的小乳牙轮廓（局部坐标系，中心在 0,0，+Y 指向口腔内侧切缘/尖端） */
private fun DrawScope.buildCuteToothPath(slot: ToothSlot, insetRatio: Float = 1f): Path {
    val hw = slot.halfWidth * insetRatio
    val hh = slot.halfHeight * insetRatio
    return Path().apply {
        when (slot.def.shape) {
            ToothShape.CANINE -> {
                // 尖牙：微圆钝的可爱小犬牙冠，尖端位于 +Y（指向口腔内侧）
                moveTo(0f, hh * 1.04f)
                cubicTo(hw * 0.92f, hh * 0.76f, hw * 1.02f, -hh * 0.25f, hw * 0.72f, -hh * 0.90f)
                quadraticTo(0f, -hh * 1.10f, -hw * 0.72f, -hh * 0.90f)
                cubicTo(-hw * 1.02f, -hh * 0.25f, -hw * 0.92f, hh * 0.76f, 0f, hh * 1.04f)
                close()
            }
            ToothShape.FIRST_MOLAR, ToothShape.SECOND_MOLAR -> {
                // 磨牙：饱满圆润大牙
                addRoundRect(
                    androidx.compose.ui.geometry.RoundRect(
                        left = -hw,
                        top = -hh,
                        right = hw,
                        bottom = hh,
                        cornerRadius = CornerRadius(hw * 0.56f, hh * 0.56f),
                    )
                )
            }
            ToothShape.CENTRAL_INCISOR, ToothShape.LATERAL_INCISOR -> {
                // 切牙（小门牙）：圆滚滚的小乳牙轮廓（牙根侧圆润，切缘侧略平）
                addRoundRect(
                    androidx.compose.ui.geometry.RoundRect(
                        left = -hw,
                        top = -hh,
                        right = hw,
                        bottom = hh,
                        topLeftCornerRadius = CornerRadius(hw * 0.62f, hh * 0.62f),
                        topRightCornerRadius = CornerRadius(hw * 0.62f, hh * 0.62f),
                        bottomLeftCornerRadius = CornerRadius(hw * 0.42f, hh * 0.42f),
                        bottomRightCornerRadius = CornerRadius(hw * 0.42f, hh * 0.42f),
                    )
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectedToothActionBar(
    toothDef: ToothDef?,
    record: ToothRecord?,
    order: Int?,
    onAction: (ToothDef) -> Unit,
) {
    val sem = AppTheme.colors
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (toothDef == null) {
            Text(
                text = "轻点上方口腔图中的任意一颗小乳牙，查看参考月龄或记录萌出日期。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(12.dp),
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = toothDef.fullName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (record != null && order != null) {
                            StatusBadge(text = "第 $order 颗", fg = sem.brandText, bg = sem.brandContainer)
                        }
                    }
                    Text(
                        text = if (record != null) {
                            "已萌出 · ${Formatters.date(record.eruptedDay)}" +
                                if (record.note.isNotBlank()) " · ${record.note}" else ""
                        } else {
                            "未萌出 · 参考 ${toothDef.typicalMonths}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (record != null) {
                    OutlinedButton(
                        onClick = { onAction(toothDef) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("编辑记录", style = MaterialTheme.typography.labelLarge)
                    }
                } else {
                    Button(
                        onClick = { onAction(toothDef) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("标记萌出", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AllTeethListSheet(
    byKey: Map<String, ToothRecord>,
    orderMap: Map<String, Int>,
    onPreview: (ToothDef) -> Unit,
    onEdit: (ToothDef) -> Unit,
    onDismiss: () -> Unit,
) {
    val sem = AppTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("全部 20 颗乳牙列表", style = MaterialTheme.typography.titleLarge)
            Text(
                "点左侧可定位到口腔图预览，点右侧按钮可直接记录或编辑",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            listOf("上颌（10 颗）" to ToothCatalog.UPPER_ARCH, "下颌（10 颗）" to ToothCatalog.LOWER_ARCH).forEach { (sectionTitle, defs) ->
                Text(
                    text = sectionTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 4.dp),
                )
                defs.forEach { def ->
                    val rec = byKey[def.key]
                    val ord = orderMap[def.key]
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(vertical = 2.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = "在口腔图中选中${def.fullName}",
                                ) { onPreview(def) }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (rec != null) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant
                                    ),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(def.fullName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    text = if (rec != null) "第 ${ord ?: ""} 颗 · ${Formatters.date(rec.eruptedDay)}" else "未萌出 · ${def.typicalMonths}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        TextButton(
                            onClick = { onEdit(def) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = if (rec != null) "编辑" else "标记",
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
            }
            Spacer(Modifier.height(20.dp))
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
        subtitle = "大多数宝宝在 6–10 月龄萌出下中切牙，轻点上方口腔图里的下中切牙即可记录。",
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
        androidx.compose.runtime.mutableLongStateOf(existing?.eruptedDay ?: today.toEpochDay())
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
                label = { Text("备注（可选）", maxLines = 1) },
                placeholder = {
                    Text(
                        text = "如：爱咬牙胶、轻微流口水",
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                },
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
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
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
