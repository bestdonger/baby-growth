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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.graphics.Shape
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
import androidx.compose.ui.semantics.role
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

/** 严格 4 级圆角阶梯（消除全 App 杂乱圆角） */
object AppRadius {
    val Hero: Dp = 24.dp
    val Card: Dp = 20.dp
    val Control: Dp = 14.dp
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

/**
 * 统一精致纸感悬浮卡片：
 * - 柔和纸面纵向微渐变 + 精致 0.8dp 柔光细描边 + 轻盈环境阴影
 * - 可选顶部克制语义微晕（如逾期/临期提示）与动态高亮边框色
 */
@Composable
fun KeepsakeSurfaceCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    shape: Shape = RoundedCornerShape(AppRadius.Card),
    borderColor: Color? = null,
    borderWidth: Dp = 0.8.dp,
    accentWash: Color? = null,
    content: @Composable () -> Unit,
) {
    val sem = AppTheme.colors
    val cs = MaterialTheme.colorScheme
    val resolvedBorder = borderColor ?: cs.outlineVariant.copy(alpha = if (sem.isDark) 0.52f else 0.58f)
    val elevation = if (sem.isDark) 4.dp else 2.dp
    val surfaceTop = if (sem.isDark) cs.surfaceContainerLow else cs.surface
    val surfaceBottom = if (sem.isDark) cs.surface else cs.surfaceContainerLowest
    val bgBrush = Brush.verticalGradient(listOf(surfaceTop, surfaceBottom))

    val innerBody: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(bgBrush)
                .then(
                    if (accentWash != null) {
                        Modifier.background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    accentWash.copy(alpha = if (sem.isDark) 0.22f else 0.16f),
                                    Color.Transparent,
                                ),
                                endY = 180f,
                            ),
                        )
                    } else {
                        Modifier
                    },
                ),
        ) {
            content()
        }
    }

    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = shape,
            color = cs.surface,
            border = BorderStroke(borderWidth, resolvedBorder),
            shadowElevation = elevation,
            modifier = modifier.fillMaxWidth(),
            content = innerBody,
        )
    } else {
        Surface(
            shape = shape,
            color = cs.surface,
            border = BorderStroke(borderWidth, resolvedBorder),
            shadowElevation = elevation,
            modifier = modifier.fillMaxWidth(),
            content = innerBody,
        )
    }
}

/**
 * 统一悬浮主动作按钮（L2 流光渐变 + 顶部 28% 丝绸高光 + 柔光投影）：
 * 与底栏 Dock 选中胶囊、日记顶栏「+」100% 同源，替换扁平纯色 FAB。
 */
@Composable
fun KeepsakePrimaryFab(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Default.Add,
    shape: Shape = RoundedCornerShape(18.dp),
) {
    val sem = AppTheme.colors
    val cs = MaterialTheme.colorScheme
    val bgBrush = Brush.verticalGradient(listOf(sem.primaryTop, sem.primaryBottom))
    Surface(
        onClick = onClick,
        shape = shape,
        color = sem.primaryBottom,
        shadowElevation = if (sem.isDark) 8.dp else 6.dp,
        modifier = modifier
            .size(56.dp)
            .semantics { role = Role.Button },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(bgBrush)
                .specularTopRim(sem.specular, alpha = 0.28f, insetHorizontal = 12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = cs.onPrimary,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

/**
 * 统一主确认按钮（L2 流光渐变 + 顶部 26% 丝绸高光 + 轻盈投影）：
 * - 启用态使用已通过 12 套配色 WCAG AA 校验的 primaryTop→primaryBottom + onPrimary；
 * - 禁用态自动退回哑光 surfaceContainerHigh，无高光无阴影。
 */
@Composable
fun KeepsakePrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(AppRadius.Pill),
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 11.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val sem = AppTheme.colors
    val cs = MaterialTheme.colorScheme
    val bgBrush = Brush.verticalGradient(listOf(sem.primaryTop, sem.primaryBottom))
    val contentColor = if (enabled) cs.onPrimary else cs.onSurfaceVariant
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        color = if (enabled) sem.primaryBottom else cs.surfaceContainerHigh,
        shadowElevation = if (enabled) (if (sem.isDark) 4.dp else 2.5.dp) else 0.dp,
        modifier = modifier
            .defaultMinSize(minWidth = 64.dp, minHeight = 44.dp)
            .semantics { role = Role.Button },
    ) {
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .then(
                    if (enabled) {
                        Modifier
                            .background(bgBrush)
                            .specularTopRim(sem.specular, alpha = 0.26f, insetHorizontal = 14.dp)
                    } else {
                        Modifier
                    },
                )
                .padding(contentPadding),
        ) {
            CompositionLocalProvider(LocalContentColor provides contentColor) {
                ProvideTextStyle(
                    value = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                ) {
                    content()
                }
            }
        }
    }
}

/** 物理 1px 精致分割线（适配各像素密度） */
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
 * 轻盈柔雾圆角分段 Tabs（上 Tab）：
 * - 紧凑 40–42dp 柔方圆雾面轨道 + 浮起亮面微渐变滑块（无生硬深灰描边）
 * - 选中文字采用主题主色加粗；传 pagerProgress 时绑定 HorizontalPager 跟手滑动（零每帧重排）
 * - 支持 RTL 镜像、大字号双行与窄屏横向滚动保底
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
    val sem = AppTheme.colors
    val cs = MaterialTheme.colorScheme
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val fontScale = LocalConfiguration.current.fontScale
    val animatedIndex by animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "segmented_tab_slider",
    )
    var trackWidthPx by remember { mutableIntStateOf(0) }
    val innerPad = 3.dp
    val trackShape = RoundedCornerShape(14.dp)
    val pillShape = RoundedCornerShape(11.dp)
    val density = LocalDensity.current

    val labelStyle = MaterialTheme.typography.labelMedium.copy(
        fontSize = 13.sp,
        lineHeight = 16.sp,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.Both,
        ),
    )

    val pillGradient = if (sem.isDark) {
        Brush.verticalGradient(listOf(cs.surfaceContainer, cs.surface))
    } else {
        Brush.verticalGradient(listOf(cs.surface, cs.surfaceContainerLowest))
    }
    val trackBg = if (sem.isDark) {
        cs.surfaceContainerLowest.copy(alpha = 0.85f)
    } else {
        cs.surfaceContainerHigh.copy(alpha = 0.72f)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(trackShape)
            .background(trackBg)
            .border(0.6.dp, cs.outlineVariant.copy(alpha = 0.45f), trackShape)
            .padding(innerPad),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val narrowScrollable = maxWidth < (count * 48).dp
            val fixedSlotDp = 58.dp
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (narrowScrollable) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
                    .onSizeChanged { trackWidthPx = it.width }
                    .selectableGroup(),
            ) {
                val slotWidthPx = when {
                    narrowScrollable -> with(density) { fixedSlotDp.toPx() }
                    count > 0 && trackWidthPx > 0 -> trackWidthPx.toFloat() / count
                    else -> 0f
                }
                if (slotWidthPx > 0f) {
                    val slotWidthDp = with(density) { slotWidthPx.toDp() }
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
                                .shadow(elevation = if (sem.isDark) 3.dp else 2.dp, shape = pillShape, clip = false)
                                .clip(pillShape)
                                .background(pillGradient)
                                .border(
                                    width = 0.6.dp,
                                    color = cs.primary.copy(alpha = if (sem.isDark) 0.34f else 0.20f),
                                    shape = pillShape,
                                ),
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
                                    },
                                )
                                .defaultMinSize(minWidth = 48.dp, minHeight = 36.dp)
                                .clip(pillShape)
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
                                color = if (isSelected) cs.primary else cs.onSurfaceVariant,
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
 * 半透明磨砂玻璃悬浮 Dock + 主题色流光渐变滑块（底 Tab）：
 * - 真正半透明玻璃底座（列表滚动穿过底栏柔和透视）+ 顶亮底淡玻璃描边 + 柔和悬浮外阴影
 * - 选中态采用纯净主题色流光渐变胶囊（primaryTop → primaryBottom）配反色图标文字，彻底告别生硬线框
 * - 5 个中文标签常显，支持 RTL、大字号双行与窄屏 >= 48dp 滚动触控保底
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
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val windowWidthDp = with(density) { LocalWindowInfo.current.containerSize.width.toDp().value }
    val outerHorizontalPad = if (windowWidthDp < 300f) 6.dp else 14.dp
    val innerPad = if (windowWidthDp < 300f) 4.dp else 5.dp

    val animatedIndex by animateFloatAsState(
        targetValue = selectedIndex.coerceIn(0, items.lastIndex).toFloat(),
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "floating_dock_slider",
    )
    var innerRowWidthPx by remember { mutableIntStateOf(0) }
    val dockShape = RoundedCornerShape(28.dp)
    val activePillShape = RoundedCornerShape(22.dp)
    val labelStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 11.sp,
        lineHeight = 13.sp,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.Both,
        ),
    )

    val glassBorderBrush = Brush.verticalGradient(
        colors = listOf(
            sem.specular.copy(alpha = if (sem.isDark) 0.42f else 0.85f),
            sem.dockBorder.copy(alpha = if (sem.isDark) 0.34f else 0.32f),
        ),
    )
    val glassSheenBrush = Brush.verticalGradient(
        colors = listOf(
            sem.specular.copy(alpha = if (sem.isDark) 0.10f else 0.28f),
            Color.Transparent,
        ),
    )
    val activePillBrush = Brush.verticalGradient(listOf(sem.primaryTop, sem.primaryBottom))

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
            color = sem.dockBg.copy(alpha = if (sem.isDark) 0.88f else 0.84f),
            border = BorderStroke(0.9.dp, glassBorderBrush),
            shadowElevation = if (sem.isDark) 10.dp else 7.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(glassSheenBrush)
                    .specularTopRim(
                        color = sem.specular,
                        alpha = if (sem.isDark) 0.38f else 0.78f,
                        insetHorizontal = 20.dp,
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
                                        .shadow(elevation = if (sem.isDark) 4.dp else 2.dp, shape = activePillShape, clip = false)
                                        .clip(activePillShape)
                                        .background(activePillBrush)
                                        .specularTopRim(sem.specular, alpha = 0.28f, insetHorizontal = 10.dp),
                                )
                            }
                        }

                        Row(modifier = if (narrowScrollable) Modifier else Modifier.fillMaxWidth()) {
                            items.forEachIndexed { idx, item ->
                                val isSelected = idx == selectedIndex
                                val tint = if (isSelected) cs.onPrimary else sem.dockFg
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                                    modifier = Modifier
                                        .then(
                                            if (narrowScrollable) {
                                                Modifier.width(52.dp)
                                            } else {
                                                Modifier.weight(1f).defaultMinSize(minWidth = 48.dp)
                                            },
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
                                                Badge(containerColor = cs.error)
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
