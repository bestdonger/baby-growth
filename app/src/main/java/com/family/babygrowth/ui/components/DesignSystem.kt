package com.family.babygrowth.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.family.babygrowth.ui.theme.AppTheme

/** 严格 4 级圆角阶梯（消除全 App 13 种杂乱圆角） */
object AppRadius {
    val Hero: Dp = 24.dp
    val Card: Dp = 18.dp
    val Control: Dp = 12.dp
    val Pill: Dp = 999.dp
}

/**
 * 根部悬浮 Dock 实际占用的底部安全区高度（含系统导航栏与呼吸尾距），
 * 供所有一级可滚动页面统一加在 LazyColumn contentPadding.bottom 与 Snackbar/FAB 底部偏移上。
 */
val LocalFloatingDockPadding = compositionLocalOf { 0.dp }

/** 第一层：顶部柔和主题晨光环境漫射（drawWithCache 零每帧重绘分配，底沿平滑衰减至 0 透明无接缝） */
@Composable
fun AmbientTopWash(
    modifier: Modifier = Modifier,
    height: Dp = 200.dp,
) {
    val washColor = AppTheme.colors.wash
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val center = Offset(size.width * 0.25f, 0f)
                val radius = maxOf(size.width * 0.95f, size.height * 1.1f).coerceAtLeast(1f)
                val washBrush = Brush.radialGradient(
                    colors = listOf(washColor, Color.Transparent),
                    center = center,
                    radius = radius,
                )
                val fadeBrush = Brush.verticalGradient(
                    0f to Color.White,
                    0.55f to Color.White,
                    1f to Color.Transparent,
                )
                onDrawBehind {
                    drawRect(brush = washBrush)
                    drawRect(brush = fadeBrush, blendMode = BlendMode.DstIn)
                }
            },
    )
}

/**
 * 单次左上 45° 衰减丝绸高光边（T1 主琉璃 / T3 主动作专用，同一条边只画一次反光）。
 */
fun Modifier.specularTopRim(
    color: Color,
    alpha: Float,
    insetHorizontal: Dp = 12.dp,
): Modifier = drawWithCache {
    val startX = insetHorizontal.toPx().coerceAtMost(size.width * 0.25f)
    val endX = (size.width * 0.68f).coerceAtLeast(startX + 1f)
    val strokePx = 1.dp.toPx().coerceAtLeast(1f)
    val brush = Brush.horizontalGradient(
        colors = listOf(
            color.copy(alpha = alpha),
            color.copy(alpha = alpha * 0.35f),
            Color.Transparent,
        ),
        startX = startX,
        endX = endX,
    )
    onDrawWithContent {
        drawContent()
        drawLine(
            brush = brush,
            start = Offset(startX, strokePx * 0.5f),
            end = Offset(endX, strokePx * 0.5f),
            strokeWidth = strokePx,
            cap = StrokeCap.Round,
        )
    }
}

/** 物理 1px 精致分割线（替代笨重 1dp 粗线，适配各像素密度） */
@Composable
fun HairlineRule(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f),
) {
    val onePxDp = with(LocalDensity.current) { (1f / density).dp }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(onePxDp)
            .background(color),
    )
}

/**
 * T2 跟手滑动分段胶囊 Tabs：
 * - 哑光胶囊轨道 + 单颗带清晰轮廓的哑光滑块（传 pagerProgress 时直接绑定 HorizontalPager 手指位移，零每帧重排）
 * - 支持 RTL 镜像、大字号双行折行，替代笨重下划线 PrimaryTabRow。
 */
@Composable
fun KeepsakeSegmentedTabs(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    pagerProgress: (() -> Float)? = null,
) {
    if (labels.isEmpty()) return
    val count = labels.size
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val fontScale = LocalConfiguration.current.fontScale
    val animatedIndex by animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = tween(durationMillis = 210, easing = FastOutSlowInEasing),
        label = "segmented_tab_slider",
    )
    var trackWidthPx by remember { mutableIntStateOf(0) }
    val innerPad = 4.dp
    val density = LocalDensity.current

    val labelStyle = MaterialTheme.typography.labelMedium.copy(
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.Both,
        ),
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppRadius.Pill))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(innerPad),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val narrowScrollable = maxWidth < (count * 48).dp
            val fixedSlotDp = 56.dp
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (narrowScrollable) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
                    .onSizeChanged { trackWidthPx = it.width }
                    .selectableGroup(),
            ) {
                // 共享滑动胶囊（仅在绘制阶段通过 graphicsLayer 平移，零重排，兼容 RTL）
                val slotWidthPx = when {
                    narrowScrollable -> with(density) { fixedSlotDp.toPx() }
                    count > 0 && trackWidthPx > 0 -> trackWidthPx.toFloat() / count
                    else -> 0f
                }
                if (slotWidthPx > 0f) {
                    val slotWidthDp = with(density) { slotWidthPx.toDp() }
                    val pillShape = RoundedCornerShape(AppRadius.Pill)
                    Box(
                        modifier = Modifier
                            .width(slotWidthDp)
                            .matchParentSize()
                            .graphicsLayer {
                                val rawPos = pagerProgress?.invoke() ?: animatedIndex
                                val clamped = rawPos.coerceIn(0f, (count - 1).toFloat())
                                val direction = if (isRtl) -1f else 1f
                                translationX = direction * clamped * slotWidthPx
                            },
                    ) {
                        Box(
                            modifier = Modifier
                                .width(slotWidthDp)
                                .fillMaxHeight()
                                .shadow(elevation = 1.dp, shape = pillShape, clip = false)
                                .clip(pillShape)
                                .background(MaterialTheme.colorScheme.surface)
                                .border(1.dp, MaterialTheme.colorScheme.outline, pillShape),
                        )
                    }
                }

                Row(modifier = if (narrowScrollable) Modifier else Modifier.fillMaxWidth()) {
                    labels.forEachIndexed { idx, label ->
                        val isSelected = idx == selectedIndex
                        val displayLabel = if (fontScale >= 1.25f && label.contains(" (")) {
                            label.replace(" (", "\n(")
                        } else {
                            label
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .then(
                                    if (narrowScrollable) {
                                        Modifier.width(fixedSlotDp)
                                    } else {
                                        Modifier.weight(1f)
                                    }
                                )
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(RoundedCornerShape(AppRadius.Pill))
                                .selectable(
                                    selected = isSelected,
                                    role = Role.Tab,
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { onSelect(idx) },
                                )
                                .padding(horizontal = 6.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = displayLabel,
                                style = labelStyle,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                softWrap = true,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

data class DockTabItem(
    val label: String,
    val icon: ImageVector,
    val showBadge: Boolean = false,
    val contentDescription: String = label,
)

/**
 * T1 主琉璃悬浮 Dock + T2 纯净品牌色跟手滑动胶囊：
 * - 5 个入口始终带清晰中文标签（长辈零猜测，大字号自动双行，超窄屏保持 >= 48dp 触控宽度）
 * - 主题专属色相玻璃底 + 顶沿单次丝绸高光（外阴影不被裁切，滑块带清晰主题色描边）
 * - 自动回报真实占用高度给 LocalFloatingDockPadding，防止遮挡列表末条
 */
@Composable
fun KeepsakeFloatingDock(
    items: List<DockTabItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onHeightMeasured: (Dp) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val sem = AppTheme.colors
    val density = LocalDensity.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val windowWidthDp = with(density) { LocalWindowInfo.current.containerSize.width.toDp().value }
    val outerHorizontalPad = if (windowWidthDp < 300f) 6.dp else 14.dp
    val innerPad = if (windowWidthDp < 300f) 4.dp else 6.dp

    val animatedIndex by animateFloatAsState(
        targetValue = selectedIndex.coerceIn(0, items.lastIndex).toFloat(),
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "floating_dock_slider",
    )
    var innerRowWidthPx by remember { mutableIntStateOf(0) }
    val dockShape = RoundedCornerShape(26.dp)
    val activePillShape = RoundedCornerShape(20.dp)
    val labelStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 11.sp,
        lineHeight = 13.sp,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.Both,
        ),
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { size ->
                onHeightMeasured(with(density) { size.height.toDp() })
            }
            .navigationBarsPadding()
            .padding(horizontal = outerHorizontalPad, vertical = 10.dp),
    ) {
        Surface(
            shape = dockShape,
            color = sem.dockBg,
            border = BorderStroke(1.dp, sem.dockBorder.copy(alpha = 0.52f)),
            shadowElevation = if (sem.isDark) 8.dp else 6.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .specularTopRim(
                        color = sem.specular,
                        alpha = if (sem.isDark) 0.34f else 0.72f,
                        insetHorizontal = 18.dp,
                    )
                    .padding(innerPad),
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val count = items.size
                    val narrowScrollable = maxWidth < (count * 48).dp
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (narrowScrollable) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
                            .onSizeChanged { innerRowWidthPx = it.width }
                            .selectableGroup(),
                    ) {
                        val slotWidthPx = when {
                            narrowScrollable -> with(density) { 52.dp.toPx() }
                            count > 0 && innerRowWidthPx > 0 -> innerRowWidthPx.toFloat() / count
                            else -> 0f
                        }
                        if (slotWidthPx > 0f) {
                            val slotWidthDp = with(density) { slotWidthPx.toDp() }
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .graphicsLayer {
                                        val direction = if (isRtl) -1f else 1f
                                        translationX = direction * animatedIndex * slotWidthPx
                                    },
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(slotWidthDp)
                                        .fillMaxHeight()
                                        .clip(activePillShape)
                                        .background(sem.dockActiveBg)
                                        .border(1.dp, MaterialTheme.colorScheme.primary, activePillShape),
                                )
                            }
                        }

                        Row(modifier = if (narrowScrollable) Modifier else Modifier.fillMaxWidth()) {
                            items.forEachIndexed { idx, item ->
                                val isSelected = idx == selectedIndex
                                val tint = if (isSelected) sem.dockActiveFg else sem.dockFg
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                                    modifier = Modifier
                                        .then(
                                            if (narrowScrollable) {
                                                Modifier.width(52.dp)
                                            } else {
                                                Modifier.weight(1f).defaultMinSize(minWidth = 48.dp)
                                            }
                                        )
                                        .defaultMinSize(minHeight = 50.dp)
                                        .clip(activePillShape)
                                        .selectable(
                                            selected = isSelected,
                                            role = Role.Tab,
                                            onClick = { onSelect(idx) },
                                        )
                                        .semantics { contentDescription = item.contentDescription }
                                        .padding(vertical = 6.dp, horizontal = 2.dp),
                                ) {
                                    if (item.showBadge) {
                                        BadgedBox(
                                            badge = {
                                                Badge(containerColor = MaterialTheme.colorScheme.error)
                                            },
                                        ) {
                                            Icon(
                                                imageVector = item.icon,
                                                contentDescription = null,
                                                tint = tint,
                                                modifier = Modifier.size(19.dp),
                                            )
                                        }
                                    } else {
                                        Icon(
                                            imageVector = item.icon,
                                            contentDescription = null,
                                            tint = tint,
                                            modifier = Modifier.size(19.dp),
                                        )
                                    }
                                    Text(
                                        text = item.label,
                                        style = labelStyle,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = tint,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
