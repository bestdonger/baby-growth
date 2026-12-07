package com.family.babygrowth.ui.diary

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 大图浏览器打开来源：严格区分从照片墙、手记卡片、里程碑卡片还是日记详情弹层进入，
 * 确保关闭缩回时精准定位到对应来源页面上的真实缩略图。
 */
internal enum class ViewerSource {
    WALL,
    DIARY_CARD,
    MILESTONE_CARD,
    DETAIL_SHEET,
}

internal data class PhotoViewerSession(
    val photos: List<DiaryGalleryPhoto>,
    val initialIndex: Int,
    val source: ViewerSource,
    val sourceInstanceId: Long = 0L,
    val openingAnchor: MediaAnchorSnapshot? = null,
)

internal data class MediaAnchorKey(
    val source: ViewerSource,
    val sourceInstanceId: Long,
    val identity: PhotoIdentity,
)

internal data class OverflowAnchorKey(
    val source: ViewerSource,
    val sourceInstanceId: Long,
    val entryId: Long,
)

/**
 * 缩略图在屏幕坐标系下的实时快照（用于跨 Window 的打开/关闭精准飞入飞回）。
 */
internal data class MediaAnchorSnapshot(
    val screenLeft: Float,
    val screenTop: Float,
    val width: Float,
    val height: Float,
    val cornerRadiusPx: Float,
    val visibleRatio: Float,
    val desiredCenterScreenY: Float = 0f,
    val isOverflowFallback: Boolean = false,
) {
    val screenRect: Rect get() = Rect(screenLeft, screenTop, screenLeft + width, screenTop + height)
    val isUsableForTransition: Boolean
        get() = width > 4f && height > 4f &&
            screenLeft.isFinite() && screenTop.isFinite() &&
            width.isFinite() && height.isFinite() &&
            visibleRatio >= 0.92f
}

private data class RegisteredAnchor(
    val token: Long,
    val coordinates: LayoutCoordinates,
    val cornerRadiusPx: Float,
)

/**
 * 零重组开销的多来源缩略图坐标注册表：
 * - 布局回调只写普通主线程 HashMap，快速滚动列表时不会触发任何多余 Compose 重组；
 * - 卸载时按实例 token 校验清理，杜绝 LazyColumn 复用时旧节点误删新节点注册；
 * - 仅对当前参与开合/下滑动画的那 1 张目标缩略图控制绘制层 alpha=0 防双影。
 */
@Stable
internal class MediaAnchorRegistry {
    private val tokenSeq = AtomicLong(1L)
    private val anchors = HashMap<MediaAnchorKey, RegisteredAnchor>()
    private val overflowAnchors = HashMap<OverflowAnchorKey, RegisteredAnchor>()

    var hiddenAnchorKey by mutableStateOf<MediaAnchorKey?>(null)
    var hiddenOverflowKey by mutableStateOf<OverflowAnchorKey?>(null)
    var mainTabBottomOcclusionPx: Float = 0f
    var diaryTopOcclusionWindowY: Float = 0f
    var milestoneTopOcclusionWindowY: Float = 0f

    fun nextToken(): Long = tokenSeq.incrementAndGet()

    fun register(
        key: MediaAnchorKey,
        token: Long,
        coordinates: LayoutCoordinates,
        cornerRadiusPx: Float,
    ) {
        anchors[key] = RegisteredAnchor(token, coordinates, cornerRadiusPx)
    }

    fun unregister(key: MediaAnchorKey, token: Long) {
        if (anchors[key]?.token == token) {
            anchors.remove(key)
        }
    }

    fun registerOverflow(
        key: OverflowAnchorKey,
        token: Long,
        coordinates: LayoutCoordinates,
        cornerRadiusPx: Float,
    ) {
        overflowAnchors[key] = RegisteredAnchor(token, coordinates, cornerRadiusPx)
    }

    fun unregisterOverflow(key: OverflowAnchorKey, token: Long) {
        if (overflowAnchors[key]?.token == token) {
            overflowAnchors.remove(key)
        }
    }

    fun setHiddenTarget(
        source: ViewerSource,
        sourceInstanceId: Long,
        identity: PhotoIdentity,
        entryId: Long,
        useOverflowSlot: Boolean,
    ) {
        if (useOverflowSlot) {
            hiddenAnchorKey = null
            hiddenOverflowKey = OverflowAnchorKey(source, sourceInstanceId, entryId)
        } else {
            hiddenOverflowKey = null
            hiddenAnchorKey = MediaAnchorKey(source, sourceInstanceId, identity)
        }
    }

    fun clearHiddenTarget() {
        hiddenAnchorKey = null
        hiddenOverflowKey = null
    }

    fun resolveAnchor(
        source: ViewerSource,
        sourceInstanceId: Long,
        identity: PhotoIdentity,
        entryId: Long,
        allowOverflowFallback: Boolean = true,
    ): MediaAnchorSnapshot? {
        val bottomOcclusion = if (source == ViewerSource.DETAIL_SHEET) 0f else mainTabBottomOcclusionPx
        val topOcclusionWindowY = when (source) {
            ViewerSource.DIARY_CARD -> diaryTopOcclusionWindowY
            ViewerSource.MILESTONE_CARD -> milestoneTopOcclusionWindowY
            else -> 0f
        }
        val exact = anchors[MediaAnchorKey(source, sourceInstanceId, identity)]
        if (exact != null) {
            snapshotCoordinates(
                entry = exact,
                topOcclusionWindowY = topOcclusionWindowY,
                bottomOcclusionPx = bottomOcclusion,
                isOverflowFallback = false,
            )?.let { return it }
        }
        if (allowOverflowFallback && source != ViewerSource.WALL) {
            val overflow = overflowAnchors[OverflowAnchorKey(source, sourceInstanceId, entryId)]
            if (overflow != null) {
                snapshotCoordinates(
                    entry = overflow,
                    topOcclusionWindowY = topOcclusionWindowY,
                    bottomOcclusionPx = bottomOcclusion,
                    isOverflowFallback = true,
                )?.let { return it }
            }
        }
        return null
    }

    fun isAnchorCurrentlyVisible(
        source: ViewerSource,
        sourceInstanceId: Long,
        identity: PhotoIdentity,
        entryId: Long,
    ): Boolean {
        val snap = resolveAnchor(source, sourceInstanceId, identity, entryId, allowOverflowFallback = true)
        return snap != null && snap.visibleRatio >= 0.92f
    }

    private fun snapshotCoordinates(
        entry: RegisteredAnchor,
        topOcclusionWindowY: Float,
        bottomOcclusionPx: Float,
        isOverflowFallback: Boolean,
    ): MediaAnchorSnapshot? {
        val coords = entry.coordinates
        if (!coords.isAttached) return null
        val w = coords.size.width.toFloat()
        val h = coords.size.height.toFloat()
        if (w <= 1f || h <= 1f) return null
        return runCatching {
            val tl = coords.localToScreen(Offset.Zero)
            val br = coords.localToScreen(Offset(w, h))
            val actualW = abs(br.x - tl.x)
            val actualH = abs(br.y - tl.y)
            val fullArea = actualW * actualH
            if (fullArea <= 1f) return@runCatching null
            val visibleBounds = coords.boundsInWindow()
            val root = coords.findRootCoordinates()
            val rootHeight = root.size.height.toFloat().coerceAtLeast(1f)
            val rootScreenTop = root.localToScreen(Offset.Zero).y
            val safeBottomInWindow = (rootHeight - bottomOcclusionPx.coerceAtLeast(0f)).coerceAtLeast(0f)
            val safeTopInWindow = topOcclusionWindowY.coerceIn(0f, safeBottomInWindow)
            val effectiveTop = max(visibleBounds.top, safeTopInWindow)
            val effectiveBottom = min(visibleBounds.bottom, safeBottomInWindow)
            val effectiveVisibleH = (effectiveBottom - effectiveTop).coerceAtLeast(0f)
            val visibleArea = visibleBounds.width.coerceAtLeast(0f) * effectiveVisibleH
            val visibleRatio = (visibleArea / fullArea).coerceIn(0f, 1f)
            val desiredCenterScreenY = rootScreenTop + safeTopInWindow + (safeBottomInWindow - safeTopInWindow) * 0.45f
            MediaAnchorSnapshot(
                screenLeft = min(tl.x, br.x),
                screenTop = min(tl.y, br.y),
                width = actualW,
                height = actualH,
                cornerRadiusPx = entry.cornerRadiusPx,
                visibleRatio = visibleRatio,
                desiredCenterScreenY = desiredCenterScreenY,
                isOverflowFallback = isOverflowFallback,
            )
        }.getOrNull()
    }
}

internal fun Modifier.registerMediaAnchor(
    registry: MediaAnchorRegistry?,
    source: ViewerSource,
    sourceInstanceId: Long,
    identity: PhotoIdentity,
    cornerRadius: Dp,
    isOverflowSlot: Boolean = false,
): Modifier {
    if (registry == null) return this
    return composed {
        val density = LocalDensity.current
        val cornerPx = with(density) { cornerRadius.toPx() }
        val key = remember(source, sourceInstanceId, identity) {
            MediaAnchorKey(source, sourceInstanceId, identity)
        }
        val overflowKey = remember(source, sourceInstanceId, identity.entryId, isOverflowSlot) {
            if (isOverflowSlot) OverflowAnchorKey(source, sourceInstanceId, identity.entryId) else null
        }
        val token = remember(registry) { registry.nextToken() }

        DisposableEffect(registry, key, overflowKey, token) {
            onDispose {
                registry.unregister(key, token)
                if (overflowKey != null) {
                    registry.unregisterOverflow(overflowKey, token)
                }
            }
        }

        this
            .onGloballyPositioned { coords ->
                if (coords.isAttached) {
                    registry.register(key, token, coords, cornerPx)
                    if (overflowKey != null) {
                        registry.registerOverflow(overflowKey, token, coords, cornerPx)
                    }
                }
            }
            .graphicsLayer {
                val hideSelf = registry.hiddenAnchorKey == key ||
                    (overflowKey != null && registry.hiddenOverflowKey == overflowKey)
                alpha = if (hideSelf) 0f else 1f
            }
    }
}

/**
 * 纯 Kotlin 几何与滚动策略计算核（无 Android 依赖，纯 JVM 完整单测）：
 * 1. 分离插值「外层圆角裁剪框」与「内部等比图像」（Crop <-> Fit），保证竖图/宽图/全景图绝不压扁或闪跳；
 * 2. 下滑拖拽缩放、背景透明度与提交/回弹阈值计算；
 * 3. 长列表远跳近滑回顶锚点与悬浮按钮显隐判定。
 */
internal data class RectF(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
    val centerX: Float get() = left + width / 2f
    val centerY: Float get() = top + height / 2f
}

internal data class TransitionFrame(
    val clipRect: RectF,
    val cornerRadiusPx: Float,
    val contentWidth: Float,
    val contentHeight: Float,
)

internal data class DragDismissVisuals(
    val scale: Float,
    val backdropAlpha: Float,
    val cornerFraction: Float,
)

internal object MediaTransitionGeometry {

    fun lerp(start: Float, stop: Float, fraction: Float): Float = start + (stop - start) * fraction

    /**
     * 计算媒体在视口内按 ContentScale.Fit 居中展示时的真实矩形。
     */
    fun computeFitRect(
        viewportWidth: Float,
        viewportHeight: Float,
        contentAspectRatio: Float,
    ): RectF {
        if (viewportWidth <= 0f || viewportHeight <= 0f) return RectF(0f, 0f, 0f, 0f)
        val safeRatio = if (contentAspectRatio.isFinite() && contentAspectRatio > 0.01f) {
            contentAspectRatio.coerceIn(0.02f, 50f)
        } else {
            viewportWidth / viewportHeight
        }
        val viewRatio = viewportWidth / viewportHeight
        val fitW: Float
        val fitH: Float
        if (safeRatio > viewRatio) {
            fitW = viewportWidth
            fitH = viewportWidth / safeRatio
        } else {
            fitH = viewportHeight
            fitW = viewportHeight * safeRatio
        }
        return RectF(
            left = (viewportWidth - fitW) / 2f,
            top = (viewportHeight - fitH) / 2f,
            width = fitW,
            height = fitH,
        )
    }

    /**
     * 计算任意进度 t ∈ [0f, 1f] 下的裁剪框与内部等比内容尺寸：
     * - t = 0f：精准重合于缩略图矩形（Crop 填满 + 缩略图圆角）；
     * - t = 1f：精准重合于全屏/松手态 Fit 矩形（完整显示 + 目标圆角）；
     * - 任意中间帧均严格满足 contentWidth/contentHeight == safeRatio 且完全覆盖 clipRect，绝不露黑边或拉伸变形。
     */
    fun computeTransitionFrame(
        thumbnailRect: RectF,
        thumbnailCornerPx: Float,
        expandedRect: RectF,
        expandedCornerPx: Float,
        contentAspectRatio: Float,
        progress: Float,
    ): TransitionFrame {
        val t = progress.coerceIn(0f, 1f)
        val safeRatio = if (contentAspectRatio.isFinite() && contentAspectRatio > 0.01f) {
            contentAspectRatio.coerceIn(0.02f, 50f)
        } else if (expandedRect.height > 0f && expandedRect.width > 0f) {
            (expandedRect.width / expandedRect.height).coerceIn(0.02f, 50f)
        } else {
            1f
        }

        val clipLeft = lerp(thumbnailRect.left, expandedRect.left, t)
        val clipTop = lerp(thumbnailRect.top, expandedRect.top, t)
        val clipW = lerp(thumbnailRect.width.coerceAtLeast(1f), expandedRect.width.coerceAtLeast(1f), t)
        val clipH = lerp(thumbnailRect.height.coerceAtLeast(1f), expandedRect.height.coerceAtLeast(1f), t)
        val corner = lerp(thumbnailCornerPx.coerceAtLeast(0f), expandedCornerPx.coerceAtLeast(0f), t)

        // 缩略图端采用 Crop 比例（宽或高贴边，另一边等比超出以填满缩略图框）
        val cropHeight = max(thumbnailRect.height.coerceAtLeast(1f), thumbnailRect.width.coerceAtLeast(1f) / safeRatio)
        val cropWidth = cropHeight * safeRatio

        // 展开端保证至少覆盖 expandedRect 且严格保持原纵横比
        val expHeight = max(expandedRect.height.coerceAtLeast(1f), expandedRect.width.coerceAtLeast(1f) / safeRatio)
        val expWidth = expHeight * safeRatio

        val contentW = lerp(cropWidth, expWidth, t).coerceAtLeast(clipW)
        val contentH = (contentW / safeRatio).coerceAtLeast(clipH)

        return TransitionFrame(
            clipRect = RectF(clipLeft, clipTop, clipW, clipH),
            cornerRadiusPx = corner,
            contentWidth = contentW,
            contentHeight = contentH,
        )
    }

    /**
     * 计算下滑拖拽过程中的等比缩放、背景遮罩透明度与圆角过渡比例。
     */
    fun computeDragVisuals(
        dragOffsetY: Float,
        viewportHeight: Float,
    ): DragDismissVisuals {
        if (viewportHeight <= 0f || dragOffsetY <= 0f) {
            return DragDismissVisuals(scale = 1f, backdropAlpha = 1f, cornerFraction = 0f)
        }
        val normY = (dragOffsetY / viewportHeight).coerceAtLeast(0f)
        val scale = (1f - normY * 0.55f).coerceIn(0.45f, 1f)
        val backdropAlpha = (1f - dragOffsetY / (viewportHeight * 0.65f)).coerceIn(0f, 1f)
        val cornerFraction = (dragOffsetY / (viewportHeight * 0.22f)).coerceIn(0f, 1f)
        return DragDismissVisuals(
            scale = scale,
            backdropAlpha = backdropAlpha,
            cornerFraction = cornerFraction,
        )
    }

    /**
     * 下滑松手提交判定：超过距离阈值或达到向下甩动速度即提交关闭。
     */
    fun shouldCommitDragDismiss(
        dragOffsetY: Float,
        velocityY: Float,
        dismissDistancePx: Float,
        dismissVelocityPxPerSec: Float,
    ): Boolean {
        if (dragOffsetY <= 0f) return false
        return dragOffsetY >= dismissDistancePx || velocityY >= dismissVelocityPxPerSec
    }

    /**
     * 将拖拽后的 Fit 画面中心与缩放还原为拖拽态真实屏幕矩形，作为退场飞回缩略图的无缝起点。
     */
    fun computeDraggedMediaRect(
        fitRect: RectF,
        viewportWidth: Float,
        viewportHeight: Float,
        dragOffsetX: Float,
        dragOffsetY: Float,
        dragScale: Float,
    ): RectF {
        val safeScale = dragScale.coerceIn(0.1f, 4.5f)
        val cx = viewportWidth / 2f + dragOffsetX + (fitRect.centerX - viewportWidth / 2f) * safeScale
        val cy = viewportHeight / 2f + dragOffsetY + (fitRect.centerY - viewportHeight / 2f) * safeScale
        val w = fitRect.width * safeScale
        val h = fitRect.height * safeScale
        return RectF(cx - w / 2f, cy - h / 2f, w, h)
    }

    /**
     * 悬浮「回到顶部」按钮显示判定（严格单调不闪烁）：
     * - 当开启首项像素阈值（手记/里程碑长卡片）时：首项偏移达标或滑过首项进入 index >= 1 后持续显示；
     * - 当按索引阈值（照片墙紧凑网格）时：传入 minOffsetPxThreshold = Int.MAX_VALUE，严格在 index >= minIndexThreshold 时显示。
     */
    fun shouldShowScrollToTop(
        firstVisibleIndex: Int,
        firstVisibleScrollOffsetPx: Int,
        minIndexThreshold: Int,
        minOffsetPxThreshold: Int = Int.MAX_VALUE,
    ): Boolean {
        val safeMinIndex = minIndexThreshold.coerceAtLeast(1)
        return if (minOffsetPxThreshold < Int.MAX_VALUE) {
            firstVisibleIndex >= 1 || firstVisibleScrollOffsetPx >= minOffsetPxThreshold
        } else {
            firstVisibleIndex >= safeMinIndex
        }
    }

    /**
     * 远跳近滑回顶锚点：距顶较远时先瞬移到 anchor，再平滑 animateScrollToItem(0)；较近时返回 null 直接平滑回顶。
     */
    fun computeJumpBeforeAnimateAnchor(
        firstVisibleIndex: Int,
        jumpAnchorIndex: Int,
    ): Int? {
        val safeAnchor = jumpAnchorIndex.coerceAtLeast(1)
        return if (firstVisibleIndex > safeAnchor) safeAnchor else null
    }
}
