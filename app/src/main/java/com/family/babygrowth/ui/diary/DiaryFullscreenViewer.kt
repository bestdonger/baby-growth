package com.family.babygrowth.ui.diary

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import androidx.exifinterface.media.ExifInterface
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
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
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import coil3.memory.MemoryCache
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.size.Size as CoilSize
import com.family.babygrowth.AppContainer
import com.family.babygrowth.data.FamilyRole
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.Milestones
import com.family.babygrowth.data.PhotoStore
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.DiaryComment
import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.DiaryVideo
import com.family.babygrowth.data.db.FamilyMember
import com.family.babygrowth.data.db.Photo
import java.io.File
import com.family.babygrowth.ui.components.AmbientTopWash
import com.family.babygrowth.ui.components.AppDatePickerDialog
import com.family.babygrowth.ui.components.rememberExistingMediaFile
import com.family.babygrowth.ui.components.AppRadius
import com.family.babygrowth.ui.components.KeepsakeSegmentedTabs
import com.family.babygrowth.ui.components.KeepsakeSurfaceCard
import com.family.babygrowth.ui.components.LocalFloatingDockPadding
import com.family.babygrowth.ui.components.specularTopRim
import com.family.babygrowth.ui.components.ChildSwitcherChip
import com.family.babygrowth.ui.components.EmptyPlaceholder
import com.family.babygrowth.ui.components.FamilyIdentityPickerSheet
import com.family.babygrowth.ui.components.FamilyIdentitySwitcherChip
import com.family.babygrowth.ui.components.FamilyMemberAvatar
import com.family.babygrowth.ui.components.JournalIcons
import com.family.babygrowth.ui.components.StatusBadge
import com.family.babygrowth.ui.components.rememberCurrentDate
import com.family.babygrowth.ui.theme.AppTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt


private enum class ViewerPhase {
    ENTERING,
    OPEN,
    EXITING,
}

private data class ActiveTransitionSpec(
    val item: DiaryGalleryPhoto,
    val thumbnailLocalRect: RectF,
    val thumbnailCornerPx: Float,
    val expandedLocalRect: RectF,
    val expandedCornerPx: Float,
    val contentAspectRatio: Float,
    val cachedPainter: Painter? = null,
    val capturedVideoFrame: Bitmap? = null,
    val fadeIntoOverflowSlot: Boolean = false,
)

private data class FallbackExitSpec(
    val startDragX: Float = 0f,
    val startDragY: Float = 0f,
    val startScale: Float = 1f,
    val startCornerPx: Float = 0f,
    val startBackdropAlpha: Float = 1f,
    val capturedVideoFrame: Bitmap? = null,
)

@Composable
internal fun DiaryPhotoViewerDialog(
    session: PhotoViewerSession,
    photoStore: PhotoStore,
    anchorRegistry: MediaAnchorRegistry? = null,
    authorLabelForEntry: (Long) -> String = { "" },
    commentCountForEntry: (Long, String) -> Int = { _, _ -> 0 },
    onSettledPageChanged: (suspend (Int) -> Unit)? = null,
    onPrepareCloseAnchor: (suspend (Int) -> MediaAnchorSnapshot?)? = null,
    onOpenComments: ((entryId: Long, focusInput: Boolean) -> Unit)? = null,
    onDismiss: (dismissedIndex: Int, didMorphToAnchor: Boolean) -> Unit,
    onJumpToEntry: ((Long, String) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val viewConfig = LocalViewConfiguration.current
    val latestOnSettledPageChanged by rememberUpdatedState(onSettledPageChanged)
    val latestOnPrepareCloseAnchor by rememberUpdatedState(onPrepareCloseAnchor)
    val latestOnDismiss by rememberUpdatedState(onDismiss)

    val initialPage = session.initialIndex.coerceIn(0, (session.photos.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(initialPage = initialPage) { session.photos.size }
    var activePageZoomed by remember { mutableStateOf(false) }
    val realtimeScaleRef = remember { floatArrayOf(1f) }
    val realtimeOffsetRef = remember { arrayOf(Offset.Zero) }
    var showOverlay by remember { mutableStateOf(true) }
    val videoBridge = remember { ActiveVideoControlBridge() }

    var phase by remember(session) { mutableStateOf(ViewerPhase.ENTERING) }
    var closeCommitted by remember(session) { mutableStateOf(false) }
    var entryJob by remember(session) { mutableStateOf<Job?>(null) }
    var preScrollJob by remember(session) { mutableStateOf<Job?>(null) }
    var reboundJob by remember(session) { mutableStateOf<Job?>(null) }

    val transitionProgress = remember(session) { Animatable(0f) }
    val fallbackExitAlpha = remember(session) { Animatable(1f) }
    var activeTransition by remember(session) { mutableStateOf<ActiveTransitionSpec?>(null) }
    var fallbackExitSpec by remember(session) { mutableStateOf<FallbackExitSpec?>(null) }
    var transitionBackdropStartAlpha by remember(session) { mutableFloatStateOf(1f) }

    var isDraggingDown by remember(session) { mutableStateOf(false) }
    var dragGeneration by remember(session) { mutableIntStateOf(0) }
    var liveDragOffsetX by remember(session) { mutableFloatStateOf(0f) }
    var liveDragOffsetY by remember(session) { mutableFloatStateOf(0f) }

    var viewerRootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    val pageAspectRatios = remember(session) { mutableStateMapOf<PhotoIdentity, Float>() }
    // 仅保留当前页 1 张 Painter 引用，避免在照片墙大图会话中连续翻页累积位图内存
    var currentPagePainter by remember(session) { mutableStateOf<Pair<PhotoIdentity, Painter>?>(null) }
    var entryOverlayImageReady by remember(session) { mutableStateOf(false) }

    val dragCornerMaxPx = with(density) { 14.dp.toPx() }
    val dismissDistancePx = with(density) { 110.dp.toPx() }
    val dismissVelocityPx = with(density) { 800.dp.toPx() }

    LaunchedEffect(pagerState.currentPage) {
        activePageZoomed = false
        realtimeScaleRef[0] = 1f
        realtimeOffsetRef[0] = Offset.Zero
        val activeId = session.photos.getOrNull(pagerState.currentPage)?.identity
        if (currentPagePainter?.first != activeId) {
            currentPagePainter = null
        }
    }

    fun screenAnchorToLocalRect(anchor: MediaAnchorSnapshot): RectF? {
        val root = viewerRootCoords?.takeIf { it.isAttached } ?: return null
        return runCatching {
            val tl = root.screenToLocal(Offset(anchor.screenLeft, anchor.screenTop))
            val br = root.screenToLocal(Offset(anchor.screenLeft + anchor.width, anchor.screenTop + anchor.height))
            val w = abs(br.x - tl.x)
            val h = abs(br.y - tl.y)
            if (w <= 4f || h <= 4f || !tl.x.isFinite() || !tl.y.isFinite()) null
            else RectF(min(tl.x, br.x), min(tl.y, br.y), w, h)
        }.getOrNull()
    }

    suspend fun probeImageAspectRatio(item: DiaryGalleryPhoto): Float? = withContext(Dispatchers.IO) {
        val file = item.path.takeIf { it.isNotBlank() }
            ?.let { photoStore.fileOfOrNull(it) }
            ?.takeIf { it.exists() && it.isFile }
            ?: return@withContext null
        runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            var w = opts.outWidth
            var h = opts.outHeight
            if (w <= 0 || h <= 0) return@runCatching null
            val orientation = runCatching {
                ExifInterface(file.absolutePath).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            if (orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
                orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
                orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
                orientation == ExifInterface.ORIENTATION_TRANSVERSE
            ) {
                val tmp = w; w = h; h = tmp
            }
            (w.toFloat() / h.toFloat()).takeIf { it.isFinite() && it > 0.01f }
        }.getOrNull()
    }

    suspend fun resolveContentAspectRatio(item: DiaryGalleryPhoto, fallbackRect: RectF?): Float {
        val known = pageAspectRatios[item.identity]
        if (known != null && known.isFinite() && known > 0.01f) return known
        val probed = probeImageAspectRatio(item)
        if (probed != null) {
            pageAspectRatios[item.identity] = probed
            return probed
        }
        if (fallbackRect != null && fallbackRect.width > 0f && fallbackRect.height > 0f) {
            return (fallbackRect.width / fallbackRect.height).coerceIn(0.02f, 50f)
        }
        return 0.75f
    }

    // 1. 开场动画：等浏览器根节点完成首帧布局后，从来源缩略图平滑展开到全屏（无锚点则轻淡入）
    LaunchedEffect(session) {
        entryJob = coroutineContext[Job]
        try {
            val firstItem = session.photos.getOrNull(initialPage)
            var waitFrames = 0
            while ((viewportSize.width <= 0 || viewerRootCoords == null) && waitFrames < 6) {
                withFrameNanos {}
                waitFrames++
            }
            if (!isActive || closeCommitted) return@LaunchedEffect
            val anchor = session.openingAnchor?.takeIf { it.isUsableForTransition }
            val localThumb = anchor?.let(::screenAnchorToLocalRect)
            if (firstItem != null && anchor != null && localThumb != null && viewportSize.width > 0 && viewportSize.height > 0) {
                val aspect = resolveContentAspectRatio(firstItem, localThumb)
                if (!isActive || closeCommitted) return@LaunchedEffect
                val fitRect = MediaTransitionGeometry.computeFitRect(
                    viewportWidth = viewportSize.width.toFloat(),
                    viewportHeight = viewportSize.height.toFloat(),
                    contentAspectRatio = aspect,
                )
                val entryCachedPainter = currentPagePainter?.takeIf { it.first == firstItem.identity }?.second
                entryOverlayImageReady = entryCachedPainter != null
                activeTransition = ActiveTransitionSpec(
                    item = firstItem,
                    thumbnailLocalRect = localThumb,
                    thumbnailCornerPx = anchor.cornerRadiusPx,
                    expandedLocalRect = fitRect,
                    expandedCornerPx = 0f,
                    contentAspectRatio = aspect,
                    cachedPainter = entryCachedPainter,
                    fadeIntoOverflowSlot = anchor.isOverflowFallback,
                )
                transitionBackdropStartAlpha = 1f
                transitionProgress.snapTo(0f)
                transitionProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = 0.88f,
                        stiffness = 520f,
                    ),
                )
            } else {
                transitionProgress.snapTo(0f)
                transitionProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
                )
            }
            if (isActive && !closeCommitted && phase == ViewerPhase.ENTERING) {
                phase = ViewerPhase.OPEN
            }
        } finally {
            if (!closeCommitted) {
                activeTransition = null
                anchorRegistry?.clearHiddenTarget()
            }
        }
    }

    // 仅在开场过渡层图像真正解码就绪后隐藏来源缩略图，避免冷缓存开场出现空白洞
    LaunchedEffect(phase, activeTransition, entryOverlayImageReady, closeCommitted) {
        val spec = activeTransition
        if (phase == ViewerPhase.ENTERING && !closeCommitted && spec != null && !spec.fadeIntoOverflowSlot && entryOverlayImageReady) {
            anchorRegistry?.setHiddenTarget(
                source = session.source,
                sourceInstanceId = session.sourceInstanceId,
                identity = spec.item.identity,
                entryId = spec.item.entryId,
                useOverflowSlot = false,
            )
        }
    }

    // 2. 后台静默预滚：联合监听就绪态、翻页态与落定页，确保首次进入及每次翻页都能提前定位来源列表
    LaunchedEffect(session, pagerState) {
        snapshotFlow {
            Triple(
                phase == ViewerPhase.OPEN && !isDraggingDown && !closeCommitted,
                pagerState.isScrollInProgress,
                pagerState.settledPage,
            )
        }
            .distinctUntilChanged()
            .collect { (ready, scrolling, settled) ->
                if (ready && !scrolling) {
                    preScrollJob?.cancel()
                    preScrollJob = launch {
                        latestOnSettledPageChanged?.invoke(settled)
                    }
                }
            }
    }

    val currentItem = session.photos.getOrNull(pagerState.currentPage)
    val isCurrentVideoPlayable = currentItem?.isVideo == true &&
        videoBridge.identity == currentItem.identity &&
        videoBridge.isPrepared

    // 播放中且未拖动进度条时，2.5 秒后自动隐藏顶部/底部控制栏，还给宝宝纯净全屏画面
    LaunchedEffect(showOverlay, currentItem?.identity, videoBridge.isPlaying, videoBridge.isScrubbing, isCurrentVideoPlayable, isDraggingDown, phase) {
        if (phase == ViewerPhase.OPEN && !isDraggingDown && showOverlay && isCurrentVideoPlayable && videoBridge.isPlaying && !videoBridge.isScrubbing) {
            delay(2_500L)
            showOverlay = false
        }
    }

    fun resolveDismissIndex(): Int {
        val page = if (pagerState.isScrollInProgress) pagerState.currentPage else pagerState.settledPage
        return page.coerceIn(0, (session.photos.size - 1).coerceAtLeast(0))
    }

    // 3. 统一退场动画（顶部关闭按钮、系统返回键、下滑松手均汇入此处，单事务拥有者杜绝重入与状态错乱）
    fun requestAnimatedClose(
        fromDrag: Boolean,
        startDragX: Float = 0f,
        startDragY: Float = 0f,
    ) {
        if (closeCommitted || phase == ViewerPhase.EXITING) return
        closeCommitted = true
        val wasEntering = phase == ViewerPhase.ENTERING
        val entrySnap = activeTransition
        val entryProgress = transitionProgress.value.coerceIn(0f, 1f)
        phase = ViewerPhase.EXITING
        showOverlay = false

        entryJob?.cancel()
        preScrollJob?.cancel()
        reboundJob?.cancel()

        val closingIndex = resolveDismissIndex()
        val closingItem = session.photos.getOrNull(closingIndex)

        scope.launch {
            var didMorphToAnchor = false
            try {
                // 若是视频，先抓取轻量当前静帧并立即暂停音频，保证缩回丝滑无杂音
                val capturedFrame = if (closingItem?.isVideo == true && videoBridge.identity == closingItem.identity) {
                    val bmp = runCatching { videoBridge.captureFrame?.invoke() }.getOrNull()
                    videoBridge.pauseImmediately?.invoke()
                    bmp
                } else {
                    null
                }

                // 若在开场半途点返回：已有开场过渡帧则从当前进度顺滑反向缩回；尚未显影则直接按当前透明进度收尾，绝不闪出全屏
                if (wasEntering && !fromDrag) {
                    if (entrySnap != null) {
                        didMorphToAnchor = true
                        if (!entrySnap.fadeIntoOverflowSlot && entryOverlayImageReady) {
                            anchorRegistry?.setHiddenTarget(
                                source = session.source,
                                sourceInstanceId = session.sourceInstanceId,
                                identity = entrySnap.item.identity,
                                entryId = entrySnap.item.entryId,
                                useOverflowSlot = false,
                            )
                        }
                        activeTransition = entrySnap
                        transitionBackdropStartAlpha = 1f
                        transitionProgress.snapTo(entryProgress)
                        transitionProgress.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(dampingRatio = 0.90f, stiffness = 560f),
                        )
                    } else if (entryProgress > 0.02f) {
                        fallbackExitSpec = FallbackExitSpec(startBackdropAlpha = 1f)
                        fallbackExitAlpha.snapTo(entryProgress)
                        fallbackExitAlpha.animateTo(
                            targetValue = 0f,
                            animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
                        )
                    }
                } else {
                    // 下拉已露底时冻结背景列表不再跳滚；点按钮/返回键（背景全黑）时先补滚确保目标缩略图就位
                    val targetAnchor = if (closingItem != null) {
                        if (!fromDrag && latestOnPrepareCloseAnchor != null) {
                            latestOnPrepareCloseAnchor?.invoke(closingIndex)
                        } else {
                            anchorRegistry?.resolveAnchor(
                                source = session.source,
                                sourceInstanceId = session.sourceInstanceId,
                                identity = closingItem.identity,
                                entryId = closingItem.entryId,
                            )
                        }
                    } else {
                        null
                    }

                    val localThumb = targetAnchor?.takeIf { it.isUsableForTransition }?.let(::screenAnchorToLocalRect)
                    val vw = viewportSize.width.toFloat()
                    val vh = viewportSize.height.toFloat()

                    if (closingItem != null && targetAnchor != null && localThumb != null && vw > 0f && vh > 0f) {
                        didMorphToAnchor = true
                        val aspect = resolveContentAspectRatio(closingItem, localThumb)
                        val fitRect = MediaTransitionGeometry.computeFitRect(vw, vh, aspect)
                        val startRect: RectF
                        val startCornerPx: Float
                        val startBackdrop: Float
                        if (fromDrag) {
                            val visuals = MediaTransitionGeometry.computeDragVisuals(startDragY, vh)
                            startRect = MediaTransitionGeometry.computeDraggedMediaRect(
                                fitRect = fitRect,
                                viewportWidth = vw,
                                viewportHeight = vh,
                                dragOffsetX = startDragX,
                                dragOffsetY = startDragY,
                                dragScale = visuals.scale,
                            )
                            startCornerPx = dragCornerMaxPx * visuals.cornerFraction
                            startBackdrop = visuals.backdropAlpha
                        } else if (realtimeScaleRef[0] > 1.01f) {
                            // 放大浏览时按返回键：从当前缩放与平移真实位置顺滑飞回缩略图，绝不先闪回 1x
                            startRect = MediaTransitionGeometry.computeDraggedMediaRect(
                                fitRect = fitRect,
                                viewportWidth = vw,
                                viewportHeight = vh,
                                dragOffsetX = realtimeOffsetRef[0].x,
                                dragOffsetY = realtimeOffsetRef[0].y,
                                dragScale = realtimeScaleRef[0],
                            )
                            startCornerPx = 0f
                            startBackdrop = 1f
                        } else {
                            startRect = fitRect
                            startCornerPx = 0f
                            startBackdrop = 1f
                        }

                        // +N 溢出回落（第10+张图）时保持真实 +N 瓦片可见，让来图在上方缩入淡出，避免空洞闪切
                        if (targetAnchor.isOverflowFallback) {
                            anchorRegistry?.clearHiddenTarget()
                        } else {
                            anchorRegistry?.setHiddenTarget(
                                source = session.source,
                                sourceInstanceId = session.sourceInstanceId,
                                identity = closingItem.identity,
                                entryId = closingItem.entryId,
                                useOverflowSlot = false,
                            )
                        }
                        transitionBackdropStartAlpha = startBackdrop
                        activeTransition = ActiveTransitionSpec(
                            item = closingItem,
                            thumbnailLocalRect = localThumb,
                            thumbnailCornerPx = targetAnchor.cornerRadiusPx,
                            expandedLocalRect = startRect,
                            expandedCornerPx = startCornerPx,
                            contentAspectRatio = aspect,
                            cachedPainter = currentPagePainter?.takeIf { it.first == closingItem.identity }?.second,
                            capturedVideoFrame = capturedFrame,
                            fadeIntoOverflowSlot = targetAnchor.isOverflowFallback,
                        )
                        isDraggingDown = false
                        liveDragOffsetX = 0f
                        liveDragOffsetY = 0f
                        transitionProgress.snapTo(1f)
                        transitionProgress.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(
                                dampingRatio = 0.90f,
                                stiffness = 560f,
                            ),
                        )
                    } else {
                        // 目标被删除或已离屏：保留当前拖拽姿态/视频静帧就地缩放淡出，绝不跳回居中黑屏或闪回封面
                        val dragVisuals = if (fromDrag && vh > 0f) {
                            MediaTransitionGeometry.computeDragVisuals(startDragY, vh)
                        } else {
                            DragDismissVisuals(scale = 1f, backdropAlpha = 1f, cornerFraction = 0f)
                        }
                        fallbackExitSpec = FallbackExitSpec(
                            startDragX = if (fromDrag) startDragX else 0f,
                            startDragY = if (fromDrag) startDragY else 0f,
                            startScale = dragVisuals.scale,
                            startCornerPx = dragCornerMaxPx * dragVisuals.cornerFraction,
                            startBackdropAlpha = dragVisuals.backdropAlpha,
                            capturedVideoFrame = capturedFrame,
                        )
                        isDraggingDown = false
                        liveDragOffsetX = 0f
                        liveDragOffsetY = 0f
                        fallbackExitAlpha.snapTo(1f)
                        fallbackExitAlpha.animateTo(
                            targetValue = 0f,
                            animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                        )
                    }
                }
            } finally {
                withContext(NonCancellable) {
                    activeTransition = null
                    fallbackExitSpec = null
                    anchorRegistry?.clearHiddenTarget()
                }
            }
            latestOnDismiss(closingIndex, didMorphToAnchor)
        }
    }

    Dialog(
        onDismissRequest = { requestAnimatedClose(fromDrag = false) },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        // 透明边到边窗口 + 清除系统 dim 与弹窗动画，由 Compose 绘制唯一背景遮罩，下滑时实时透出下方列表
        val dialogView = LocalView.current
        DisposableEffect(dialogView) {
            val window = (dialogView.parent as? DialogWindowProvider)?.window
            if (window != null) {
                WindowCompat.setDecorFitsSystemWindows(window, false)
                window.setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                )
                window.setBackgroundDrawableResource(android.R.color.transparent)
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                window.setDimAmount(0f)
                window.setWindowAnimations(0)
                WindowCompat.getInsetsController(window, dialogView).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            }
            onDispose {
                anchorRegistry?.clearHiddenTarget()
            }
        }

        val currentDragVisuals = if (isDraggingDown && viewportSize.height > 0) {
            MediaTransitionGeometry.computeDragVisuals(liveDragOffsetY, viewportSize.height.toFloat())
        } else {
            DragDismissVisuals(scale = 1f, backdropAlpha = 1f, cornerFraction = 0f)
        }
        val activeFallback = fallbackExitSpec
        val effectiveBackdropAlpha = when {
            activeTransition != null -> (transitionBackdropStartAlpha * transitionProgress.value).coerceIn(0f, 1f)
            phase == ViewerPhase.ENTERING -> transitionProgress.value.coerceIn(0f, 1f)
            phase == ViewerPhase.EXITING -> ((activeFallback?.startBackdropAlpha ?: 1f) * fallbackExitAlpha.value).coerceIn(0f, 1f)
            isDraggingDown -> currentDragVisuals.backdropAlpha
            else -> 1f
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    if (coords.isAttached) viewerRootCoords = coords
                }
                .onSizeChanged { viewportSize = it }
                .background(Color.Black.copy(alpha = effectiveBackdropAlpha)),
        ) {
            val showPagerContent = activeTransition == null
            val fallbackT = fallbackExitAlpha.value.coerceIn(0f, 1f)
            val pagerLayerAlpha = when {
                !showPagerContent -> 0f
                phase == ViewerPhase.ENTERING -> transitionProgress.value.coerceIn(0f, 1f)
                phase == ViewerPhase.EXITING -> fallbackT
                else -> 1f
            }
            val pagerLayerScale = when {
                phase == ViewerPhase.EXITING && activeTransition == null ->
                    (activeFallback?.startScale ?: 1f) * MediaTransitionGeometry.lerp(0.84f, 1f, fallbackT)
                isDraggingDown -> currentDragVisuals.scale
                else -> 1f
            }
            val pagerTranslationX = when {
                phase == ViewerPhase.EXITING && activeTransition == null -> activeFallback?.startDragX ?: 0f
                isDraggingDown -> liveDragOffsetX
                else -> 0f
            }
            val pagerTranslationY = when {
                phase == ViewerPhase.EXITING && activeTransition == null -> activeFallback?.startDragY ?: 0f
                isDraggingDown -> liveDragOffsetY
                else -> 0f
            }
            val pagerCornerPx = when {
                phase == ViewerPhase.EXITING && activeTransition == null -> activeFallback?.startCornerPx ?: 0f
                isDraggingDown -> dragCornerMaxPx * currentDragVisuals.cornerFraction
                else -> 0f
            }

            // 媒体主容器：仅包裹 Pager（顶部/底部 HUD 与视频进度条位于外层兄弟节点，触控绝不互抢）
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(session, dismissDistancePx, dismissVelocityPx) {
                        // 单指 1x 下滑关闭手势仲裁（Initial 阶段主轴裁决）：斜向下拉可靠锁定退场，横向翻页/双指缩放零干扰
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            if (phase != ViewerPhase.OPEN ||
                                closeCommitted ||
                                activePageZoomed ||
                                realtimeScaleRef[0] > 1.01f ||
                                pagerState.isScrollInProgress ||
                                videoBridge.isScrubbing
                            ) {
                                return@awaitEachGesture
                            }
                            val pointerId = down.id
                            val touchSlop = viewConfig.touchSlop
                            var totalDx = 0f
                            var totalDy = 0f
                            var lockedVertical = false
                            var aborted = false
                            val velocityTracker = VelocityTracker()
                            velocityTracker.addPosition(down.uptimeMillis, down.position)

                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val activePointers = event.changes.count { it.pressed }
                                val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                if (!change.pressed) {
                                    // 系统取消手势会以已消费的抬起事件送达，绝不可误提交关闭
                                    if (change.isConsumed) aborted = true
                                    break
                                }
                                if (activePointers > 1 ||
                                    realtimeScaleRef[0] > 1.01f ||
                                    videoBridge.isScrubbing ||
                                    phase != ViewerPhase.OPEN ||
                                    closeCommitted
                                ) {
                                    aborted = true
                                    break
                                }
                                val delta = change.positionChange()
                                totalDx += delta.x
                                totalDy += delta.y
                                velocityTracker.addPosition(change.uptimeMillis, change.position)

                                if (!lockedVertical) {
                                    if (pagerState.isScrollInProgress) {
                                        aborted = true
                                        break
                                    }
                                    val absX = abs(totalDx)
                                    val absY = abs(totalDy)
                                    if (absX > touchSlop || absY > touchSlop) {
                                        if (totalDy > touchSlop && totalDy > absX * 1.15f) {
                                            lockedVertical = true
                                            dragGeneration += 1
                                            reboundJob?.cancel()
                                            preScrollJob?.cancel()
                                            isDraggingDown = true
                                            liveDragOffsetX = totalDx
                                            liveDragOffsetY = totalDy.coerceAtLeast(0f)
                                            // 开始下拉即隐藏非溢出目标缩略图，透出下方列表时绝不出现双影
                                            val draggingItem = session.photos.getOrNull(pagerState.currentPage)
                                            if (draggingItem != null) {
                                                val liveAnchor = anchorRegistry?.resolveAnchor(
                                                    source = session.source,
                                                    sourceInstanceId = session.sourceInstanceId,
                                                    identity = draggingItem.identity,
                                                    entryId = draggingItem.entryId,
                                                )
                                                if (liveAnchor != null && liveAnchor.isUsableForTransition && !liveAnchor.isOverflowFallback) {
                                                    anchorRegistry.setHiddenTarget(
                                                        source = session.source,
                                                        sourceInstanceId = session.sourceInstanceId,
                                                        identity = draggingItem.identity,
                                                        entryId = draggingItem.entryId,
                                                        useOverflowSlot = false,
                                                    )
                                                }
                                            }
                                            change.consume()
                                        } else {
                                            // 水平滑动或向上滑动：立即放手交给 HorizontalPager / 子组件
                                            aborted = true
                                            break
                                        }
                                    }
                                } else {
                                    change.consume()
                                    liveDragOffsetX = totalDx
                                    liveDragOffsetY = totalDy.coerceAtLeast(0f)
                                }
                            }

                            if (lockedVertical) {
                                val finalX = liveDragOffsetX
                                val finalY = liveDragOffsetY
                                val vy = if (aborted) 0f else velocityTracker.calculateVelocity().y
                                if (!aborted && MediaTransitionGeometry.shouldCommitDragDismiss(
                                        dragOffsetY = finalY,
                                        velocityY = vy,
                                        dismissDistancePx = dismissDistancePx,
                                        dismissVelocityPxPerSec = dismissVelocityPx,
                                    )
                                ) {
                                    requestAnimatedClose(
                                        fromDrag = true,
                                        startDragX = finalX,
                                        startDragY = finalY,
                                    )
                                } else {
                                    // 未达关闭阈值或手势被取消：带代数令牌的单一可取消弹性回弹，绝不会被后续新拖拽的取消竞争误清状态
                                    val myGen = dragGeneration
                                    reboundJob?.cancel()
                                    reboundJob = scope.launch {
                                        val anim = Animatable(1f)
                                        try {
                                            anim.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 500f)) {
                                                if (myGen == dragGeneration) {
                                                    liveDragOffsetX = finalX * value
                                                    liveDragOffsetY = finalY * value
                                                }
                                            }
                                        } finally {
                                            if (myGen == dragGeneration && phase == ViewerPhase.OPEN && !closeCommitted) {
                                                liveDragOffsetX = 0f
                                                liveDragOffsetY = 0f
                                                isDraggingDown = false
                                                anchorRegistry?.clearHiddenTarget()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    },
            ) {
                val fallbackVideoBmp = activeFallback?.capturedVideoFrame
                if (phase == ViewerPhase.EXITING && activeTransition == null && fallbackVideoBmp != null && !fallbackVideoBmp.isRecycled) {
                    Image(
                        bitmap = fallbackVideoBmp.asImageBitmap(),
                        contentDescription = currentItem?.caption,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = pagerLayerAlpha
                                translationX = pagerTranslationX
                                translationY = pagerTranslationY
                                scaleX = pagerLayerScale
                                scaleY = pagerLayerScale
                                if (pagerCornerPx > 0.5f) {
                                    clip = true
                                    shape = RoundedCornerShape(pagerCornerPx)
                                }
                            },
                    )
                } else {
                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = phase == ViewerPhase.OPEN && !activePageZoomed && !isDraggingDown,
                        beyondViewportPageCount = 1,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = pagerLayerAlpha
                                translationX = pagerTranslationX
                                translationY = pagerTranslationY
                                scaleX = pagerLayerScale
                                scaleY = pagerLayerScale
                                if (pagerCornerPx > 0.5f) {
                                    clip = true
                                    shape = RoundedCornerShape(pagerCornerPx)
                                }
                            },
                    ) { page ->
                        val item = session.photos[page]
                        if (item.isVideo) {
                            val isSettledActive = phase == ViewerPhase.OPEN &&
                                pagerState.settledPage == page &&
                                !pagerState.isScrollInProgress
                            FullscreenVideoPlayerPage(
                                item = item,
                                photoStore = photoStore,
                                isSettledActive = isSettledActive,
                                videoBridge = videoBridge,
                                onAspectRatioKnown = { ratio ->
                                    if (ratio.isFinite() && ratio > 0.01f) {
                                        pageAspectRatios[item.identity] = ratio
                                    }
                                },
                                onSingleTap = {
                                    if (phase == ViewerPhase.OPEN && !isDraggingDown) {
                                        showOverlay = !showOverlay
                                    }
                                },
                            )
                        } else {
                            ZoomablePhotoPage(
                                item = item,
                                photoStore = photoStore,
                                isCurrentPage = pagerState.currentPage == page,
                                onZoomedChanged = { zoomed ->
                                    if (pagerState.currentPage == page) {
                                        activePageZoomed = zoomed
                                    }
                                },
                                onRealtimeTransformChanged = { liveScale, liveOffset ->
                                    if (pagerState.currentPage == page) {
                                        realtimeScaleRef[0] = liveScale
                                        realtimeOffsetRef[0] = liveOffset
                                    }
                                },
                                onIntrinsicAspectRatio = { ratio ->
                                    if (ratio.isFinite() && ratio > 0.01f) {
                                        pageAspectRatios[item.identity] = ratio
                                    }
                                },
                                onBasePainterReady = { painter ->
                                    if (pagerState.currentPage == page) {
                                        currentPagePainter = item.identity to painter
                                    }
                                },
                                onSingleTap = {
                                    if (phase == ViewerPhase.OPEN && !isDraggingDown) {
                                        showOverlay = !showOverlay
                                    }
                                },
                            )
                        }
                    }
                }
            }

            // 开场展开 / 退场飞回专属过渡层（Crop <-> Fit 裁剪框与等比内容分离插值，强制 LTR 绝对定位防 RTL 镜像）
            activeTransition?.let { spec ->
                val progress = transitionProgress.value.coerceIn(0f, 1f)
                val frame = MediaTransitionGeometry.computeTransitionFrame(
                    thumbnailRect = spec.thumbnailLocalRect,
                    thumbnailCornerPx = spec.thumbnailCornerPx,
                    expandedRect = spec.expandedLocalRect,
                    expandedCornerPx = spec.expandedCornerPx,
                    contentAspectRatio = spec.contentAspectRatio,
                    progress = progress,
                )
                val overflowAlpha = if (spec.fadeIntoOverflowSlot && progress < 0.35f) {
                    (progress / 0.35f).coerceIn(0f, 1f)
                } else {
                    1f
                }
                TransitionMediaOverlay(
                    item = spec.item,
                    photoStore = photoStore,
                    frame = frame,
                    cachedPainter = spec.cachedPainter,
                    capturedVideoFrame = spec.capturedVideoFrame,
                    contentAlpha = overflowAlpha,
                    onImageReady = { entryOverlayImageReady = true },
                )
            }

            val hudVisible = phase == ViewerPhase.OPEN && !isDraggingDown && showOverlay

            // 顶部信息栏：柔和渐变遮罩 + 页码 + 关闭按钮
            AnimatedVisibility(
                visible = hudVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.68f),
                                    Color.Black.copy(alpha = 0.28f),
                                    Color.Transparent,
                                ),
                            ),
                        )
                        .statusBarsPadding()
                        .displayCutoutPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = "${pagerState.currentPage + 1} / ${session.photos.size}",
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        fontWeight = FontWeight.Medium,
                    )
                    IconButton(onClick = { requestAnimatedClose(fromDrag = false) }) {
                        Icon(Icons.Default.Close, contentDescription = "关闭大图", tint = Color.White)
                    }
                }
            }

            // 统一底部控制与说明栏（放在 HorizontalPager 外部，避免进度条拖动与左右翻页冲突、彻底消除与日期重叠）
            val currentAuthor = currentItem?.let { authorLabelForEntry(it.entryId) }.orEmpty()
            val currentCommentCount = currentItem?.let { commentCountForEntry(it.entryId, it.entrySyncId) } ?: 0
            val viewerFontScale = LocalConfiguration.current.fontScale
            val viewerWidthDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
            val stackViewerActions = (onOpenComments != null && onJumpToEntry != null) ||
                viewerFontScale >= 1.2f ||
                viewerWidthDp < 380.dp
            val viewerPillLabelStyle = MaterialTheme.typography.labelMedium.copy(
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.Both,
                ),
            )
            val hasMetaOrActions = currentItem != null &&
                (currentItem.caption.isNotBlank() || currentAuthor.isNotBlank() || onOpenComments != null || onJumpToEntry != null)
            AnimatedVisibility(
                visible = hudVisible && (isCurrentVideoPlayable || hasMetaOrActions),
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                @Composable
                fun ViewerActionButtons() {
                    if (onOpenComments != null && currentItem != null) {
                        val commentActionLabel = if (currentCommentCount > 0) "查看 $currentCommentCount 条评论" else "写评论"
                        Surface(
                            onClick = { onOpenComments(currentItem.entryId, currentCommentCount == 0) },
                            shape = RoundedCornerShape(999.dp),
                            color = Color.White.copy(alpha = 0.18f),
                            modifier = Modifier
                                .heightIn(min = 32.dp)
                                .semantics { contentDescription = commentActionLabel },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Icon(
                                    imageVector = JournalIcons.CommentBubble,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = if (currentCommentCount > 0) "$currentCommentCount" else "评论",
                                    style = viewerPillLabelStyle,
                                    color = Color.White,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                    if (onJumpToEntry != null && currentItem != null) {
                        Surface(
                            onClick = { onJumpToEntry(currentItem.entryId, currentItem.entrySyncId) },
                            shape = RoundedCornerShape(999.dp),
                            color = Color.White.copy(alpha = 0.18f),
                            modifier = Modifier.heightIn(min = 32.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                            ) {
                                Text(
                                    text = "看原日记",
                                    style = viewerPillLabelStyle,
                                    color = Color.White,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                Icon(
                                    imageVector = JournalIcons.ChevronRight,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.56f),
                                    Color.Black.copy(alpha = 0.84f),
                                ),
                            ),
                        )
                        .navigationBarsPadding()
                        .displayCutoutPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 14.dp),
                ) {
                    // 1. 视频播放控制条（进度可拖动 + 播放/暂停 + 时间），永远位于元信息上方，绝不重叠
                    if (isCurrentVideoPlayable) {
                        val durMs = videoBridge.durationMs.coerceAtLeast(1)
                        var dragFraction by remember(currentItem.identity) { mutableStateOf<Float?>(null) }
                        val shownPosMs = dragFraction?.let { (it * durMs).toInt().coerceIn(0, durMs) }
                            ?: videoBridge.positionMs.coerceIn(0, durMs)
                        val curSec = shownPosMs / 1000
                        val totalSec = durMs / 1000
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Surface(
                                onClick = { videoBridge.togglePlayPause?.invoke() },
                                shape = CircleShape,
                                color = Color.White.copy(alpha = 0.18f),
                                modifier = Modifier.size(36.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (videoBridge.isPlaying) {
                                        Text(
                                            text = "❚❚",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = Color.White,
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = "播放视频",
                                            tint = Color.White,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                }
                            }
                            Slider(
                                value = (dragFraction ?: (shownPosMs.toFloat() / durMs.toFloat())).coerceIn(0f, 1f),
                                onValueChange = { frac ->
                                    videoBridge.isScrubbing = true
                                    dragFraction = frac.coerceIn(0f, 1f)
                                },
                                onValueChangeFinished = {
                                    val targetMs = ((dragFraction ?: 0f) * durMs).toInt().coerceIn(0, durMs)
                                    dragFraction = null
                                    videoBridge.isScrubbing = false
                                    videoBridge.positionMs = targetMs
                                    videoBridge.seekToMs?.invoke(targetMs)
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = Color.White,
                                    activeTrackColor = Color.White,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.32f),
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "%d:%02d / %d:%02d".format(curSec / 60, curSec % 60, totalSec / 60, totalSec % 60),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.9f),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }

                    // 2. 元信息与评论/看原日记操作区
                    if (hasMetaOrActions) {
                        if (stackViewerActions) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (currentAuthor.isNotBlank()) {
                                        Text(
                                            text = "$currentAuthor 发布",
                                            color = Color.White.copy(alpha = 0.8f),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (currentItem != null && currentItem.caption.isNotBlank()) {
                                        Text(
                                            text = currentItem.caption,
                                            color = Color.White,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    ViewerActionButtons()
                                }
                            }
                        } else {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    if (currentAuthor.isNotBlank()) {
                                        Text(
                                            text = "$currentAuthor 发布",
                                            color = Color.White.copy(alpha = 0.8f),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (currentItem != null && currentItem.caption.isNotBlank()) {
                                        Text(
                                            text = currentItem.caption,
                                            color = Color.White,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                ViewerActionButtons()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TransitionMediaOverlay(
    item: DiaryGalleryPhoto,
    photoStore: PhotoStore,
    frame: TransitionFrame,
    cachedPainter: Painter?,
    capturedVideoFrame: Bitmap?,
    contentAlpha: Float,
    onImageReady: () -> Unit = {},
) {
    val density = LocalDensity.current
    val mediaFile = rememberExistingMediaFile(photoStore, item.path)
    val clipWidthDp = with(density) { frame.clipRect.width.toDp() }
    val clipHeightDp = with(density) { frame.clipRect.height.toDp() }
    val contentWidthDp = with(density) { frame.contentWidth.toDp() }
    val contentHeightDp = with(density) { frame.contentHeight.toDp() }
    val cornerDp = with(density) { frame.cornerRadiusPx.coerceAtLeast(0f).toDp() }

    LaunchedEffect(item.identity, cachedPainter, capturedVideoFrame, mediaFile) {
        if ((capturedVideoFrame != null && !capturedVideoFrame.isRecycled) || cachedPainter != null || mediaFile == null) {
            onImageReady()
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .wrapContentSize(align = Alignment.TopStart, unbounded = true),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .absoluteOffset {
                        IntOffset(
                            x = frame.clipRect.left.roundToInt(),
                            y = frame.clipRect.top.roundToInt(),
                        )
                    }
                    .size(clipWidthDp, clipHeightDp)
                    .graphicsLayer { alpha = contentAlpha }
                    .clip(RoundedCornerShape(cornerDp)),
            ) {
                if (capturedVideoFrame != null && !capturedVideoFrame.isRecycled) {
                    Image(
                        bitmap = capturedVideoFrame.asImageBitmap(),
                        contentDescription = item.caption,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.requiredSize(contentWidthDp, contentHeightDp),
                    )
                } else if (cachedPainter != null) {
                    Image(
                        painter = cachedPainter,
                        contentDescription = item.caption,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.requiredSize(contentWidthDp, contentHeightDp),
                    )
                } else if (mediaFile != null) {
                    AsyncImage(
                        model = mediaFile,
                        contentDescription = item.caption,
                        contentScale = ContentScale.FillBounds,
                        onSuccess = { onImageReady() },
                        modifier = Modifier.requiredSize(contentWidthDp, contentHeightDp),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF1F242D)),
                    )
                }
            }
        }
    }
}

@Composable
private fun ZoomablePhotoPage(
    item: DiaryGalleryPhoto,
    photoStore: PhotoStore,
    isCurrentPage: Boolean,
    onZoomedChanged: (Boolean) -> Unit,
    onRealtimeTransformChanged: (Float, Offset) -> Unit,
    onIntrinsicAspectRatio: (Float) -> Unit,
    onBasePainterReady: (Painter) -> Unit,
    onSingleTap: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = rememberExistingMediaFile(photoStore, item.path)
    var loadFailed by remember(item.identity, file?.absolutePath) { mutableStateOf(false) }
    var baseLoaded by remember(item.identity) { mutableStateOf(false) }
    var baseMemoryCacheKey by remember(item.identity) { mutableStateOf<MemoryCache.Key?>(null) }
    var basePainter by remember(item.identity) { mutableStateOf<Painter?>(null) }
    var loadFullRes by remember(item.identity) { mutableStateOf(false) }
    var fullResFailed by remember(item.identity) { mutableStateOf(false) }
    var imageIntrinsicSize by remember(item.identity) { mutableStateOf(Size.Zero) }
    var scale by remember(item.identity) { mutableFloatStateOf(1f) }
    var offset by remember(item.identity) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var zoomAnimJob by remember(item.identity) { mutableStateOf<Job?>(null) }
    var zoomAnimTargetScale by remember(item.identity) { mutableStateOf<Float?>(null) }

    fun cancelZoomAnim() {
        zoomAnimJob?.cancel()
        zoomAnimJob = null
        zoomAnimTargetScale = null
    }

    DisposableEffect(item.identity) {
        onDispose { cancelZoomAnim() }
    }

    fun clampOffset(raw: Offset, targetScale: Float): Offset {
        if (targetScale <= 1f || containerSize.width <= 0 || containerSize.height <= 0) {
            return Offset.Zero
        }
        val cw = containerSize.width.toFloat()
        val ch = containerSize.height.toFloat()
        val drawnW: Float
        val drawnH: Float
        if (imageIntrinsicSize.width > 0f && imageIntrinsicSize.height > 0f) {
            val fit = minOf(cw / imageIntrinsicSize.width, ch / imageIntrinsicSize.height)
            drawnW = imageIntrinsicSize.width * fit
            drawnH = imageIntrinsicSize.height * fit
        } else {
            drawnW = cw
            drawnH = ch
        }
        val maxX = ((drawnW * targetScale - cw) / 2f).coerceAtLeast(0f)
        val maxY = ((drawnH * targetScale - ch) / 2f).coerceAtLeast(0f)
        return Offset(
            x = raw.x.coerceIn(-maxX, maxX),
            y = raw.y.coerceIn(-maxY, maxY),
        )
    }

    /**
     * 以单一进度标量同步插值 scale 与 offset，确保双击放大的落点在整段物理弹簧动画中始终钉在指尖下方、
     * 零飘移零过冲；且逐帧仅驱动 graphicsLayer 渲染节点，不触发 Compose 重组。
     */
    fun animateTransformTo(
        targetScale: Float,
        targetOffset: Offset,
        stiffness: Float,
    ) {
        cancelZoomAnim()
        val startScale = scale
        val startOffset = offset
        if (kotlin.math.abs(startScale - targetScale) < 0.001f &&
            kotlin.math.abs(startOffset.x - targetOffset.x) < 0.5f &&
            kotlin.math.abs(startOffset.y - targetOffset.y) < 0.5f
        ) {
            scale = targetScale
            offset = targetOffset
            onRealtimeTransformChanged(targetScale, targetOffset)
            return
        }
        zoomAnimTargetScale = targetScale
        zoomAnimJob = scope.launch {
            try {
                val progress = Animatable(0f)
                progress.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = stiffness,
                    ),
                ) {
                    val t = value
                    val curScale = startScale + (targetScale - startScale) * t
                    val curOffset = Offset(
                        x = startOffset.x + (targetOffset.x - startOffset.x) * t,
                        y = startOffset.y + (targetOffset.y - startOffset.y) * t,
                    )
                    scale = curScale
                    offset = curOffset
                    onRealtimeTransformChanged(curScale, curOffset)
                }
                scale = targetScale
                offset = targetOffset
                onRealtimeTransformChanged(targetScale, targetOffset)
            } finally {
                if (zoomAnimJob === coroutineContext[Job]) {
                    zoomAnimJob = null
                    zoomAnimTargetScale = null
                }
            }
        }
    }

    LaunchedEffect(isCurrentPage) {
        if (!isCurrentPage) {
            cancelZoomAnim()
            if (scale != 1f || offset != Offset.Zero) {
                scale = 1f
                offset = Offset.Zero
                onRealtimeTransformChanged(1f, Offset.Zero)
            }
            // 滑离当前页后释放 4K 原图解码缓冲，避免多页同时驻留高分辨率位图
            if (loadFullRes) {
                loadFullRes = false
            }
        }
    }

    // 坏图解码失败时立即复位缩放并解锁 Pager，防止被卡死在失效页面
    LaunchedEffect(loadFailed) {
        if (loadFailed) {
            cancelZoomAnim()
            scale = 1f
            offset = Offset.Zero
            onRealtimeTransformChanged(1f, Offset.Zero)
            if (isCurrentPage) onZoomedChanged(false)
        }
    }

    val isZoomedState by remember(item.identity) {
        derivedStateOf { !loadFailed && (scale > 1.01f || (zoomAnimTargetScale ?: 1f) > 1.01f) }
    }
    val wantsFullRes by remember(item.identity) {
        derivedStateOf { scale > 1.25f }
    }
    val isAtOneX by remember(item.identity) {
        derivedStateOf { scale <= 1.01f }
    }
    val isZoomAnimating by remember(item.identity) {
        derivedStateOf { zoomAnimJob != null }
    }

    LaunchedEffect(isZoomedState, isCurrentPage) {
        if (isCurrentPage) {
            onZoomedChanged(isZoomedState)
        }
    }

    LaunchedEffect(isCurrentPage, basePainter) {
        if (isCurrentPage) {
            basePainter?.let(onBasePainterReady)
        }
    }

    val transformableState = rememberTransformableState { centroid, zoomChange, panChange, _ ->
        if (file == null || loadFailed) return@rememberTransformableState
        cancelZoomAnim()
        val prevScale = scale
        val nextScale = (prevScale * zoomChange).coerceIn(1f, 4f)
        val effectiveZoom = if (prevScale > 0f) nextScale / prevScale else 1f
        val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
        val centroidOffset = if (centroid.isSpecified) centroid - center else Offset.Zero
        val nextOffset = if (nextScale <= 1f) {
            Offset.Zero
        } else {
            val zoomedOffset = (offset - centroidOffset) * effectiveZoom + centroidOffset + panChange
            clampOffset(zoomedOffset, nextScale)
        }
        scale = nextScale
        offset = nextOffset
        onRealtimeTransformChanged(nextScale, nextOffset)
    }

    // 仅在捏合手势结束后将微小残余缩放柔和弹回 1f，避免慢速双指捏合被逐帧清零
    LaunchedEffect(transformableState.isTransformInProgress) {
        if (!transformableState.isTransformInProgress && zoomAnimJob == null && scale < 1.03f && scale != 1f) {
            animateTransformTo(
                targetScale = 1f,
                targetOffset = Offset.Zero,
                stiffness = 460f,
            )
        }
    }

    // 仅在基础屏幕图加载成功且双击动画落定后再按需升级 4K 原图，保证动画过程全程满帧零卡顿；回到 1x 落定后释放 4K 缓冲
    LaunchedEffect(wantsFullRes, isAtOneX, isZoomAnimating, isCurrentPage, baseLoaded, loadFailed, fullResFailed, transformableState.isTransformInProgress) {
        if (isCurrentPage && baseLoaded && !loadFailed && !fullResFailed && wantsFullRes && !isZoomAnimating && !loadFullRes) {
            loadFullRes = true
        } else if (loadFullRes && !transformableState.isTransformInProgress && !isZoomAnimating && isAtOneX) {
            loadFullRes = false
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(item.identity, file, loadFailed) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = { tapOffset ->
                        if (file == null || loadFailed) return@detectTapGestures
                        val effectiveScale = zoomAnimTargetScale ?: scale
                        if (effectiveScale > 1.01f) {
                            animateTransformTo(
                                targetScale = 1f,
                                targetOffset = Offset.Zero,
                                stiffness = 400f,
                            )
                        } else {
                            val targetScale = 2.5f
                            val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
                            val tapFromCenter = tapOffset - center
                            val curScale = scale.coerceAtLeast(1f)
                            val desiredOffset = tapFromCenter - (tapFromCenter - offset) * (targetScale / curScale)
                            val clamped = clampOffset(desiredOffset, targetScale)
                            animateTransformTo(
                                targetScale = targetScale,
                                targetOffset = clamped,
                                stiffness = 360f,
                            )
                        }
                    },
                )
            }
            .transformable(
                state = transformableState,
                canPan = { !loadFailed && scale > 1.01f },
            ),
    ) {
        if (file == null || loadFailed) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(32.dp),
            ) {
                Text(
                    text = "照片暂不可用",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
                Text(
                    text = "原图可能正在云端同步中或已被清理，左右滑动可继续查看其他照片。",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.72f),
                )
            }
        } else {
            val imageRequest = remember(file, loadFullRes, baseMemoryCacheKey) {
                ImageRequest.Builder(context)
                    .data(file)
                    .apply {
                        if (loadFullRes) {
                            size(CoilSize(PhotoStore.MAX_IMPORT_EDGE_PX, PhotoStore.MAX_IMPORT_EDGE_PX))
                            // 复用已加载的屏幕尺寸缓存作占位图，避免切换原图时闪烁，且不把 4K 位图写入全局内存缓存挤占缩略图
                            placeholderMemoryCacheKey(baseMemoryCacheKey)
                            memoryCachePolicy(CachePolicy.READ_ONLY)
                        }
                    }
                    .build()
            }
            AsyncImage(
                model = imageRequest,
                placeholder = if (loadFullRes) basePainter else null,
                contentDescription = item.caption,
                contentScale = ContentScale.Fit,
                onSuccess = { state ->
                    if (!loadFullRes) {
                        baseLoaded = true
                        baseMemoryCacheKey = state.result.memoryCacheKey
                        basePainter = state.painter
                        onBasePainterReady(state.painter)
                    }
                    val sz = state.painter.intrinsicSize
                    if (sz.isSpecified && sz.width > 0f && sz.height > 0f) {
                        imageIntrinsicSize = sz
                        onIntrinsicAspectRatio(sz.width / sz.height)
                    }
                },
                onError = {
                    if (loadFullRes) {
                        // 原图升级失败时始终回退到基础屏幕图，绝不误判整张图不可用
                        fullResFailed = true
                        loadFullRes = false
                    } else {
                        loadFailed = true
                        scale = 1f
                        offset = Offset.Zero
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
            )
        }
    }
}

private class ActiveVideoControlBridge {
    var identity by mutableStateOf<PhotoIdentity?>(null)
    var isPrepared by mutableStateOf(false)
    var isPlaying by mutableStateOf(false)
    var positionMs by mutableIntStateOf(0)
    var durationMs by mutableIntStateOf(0)
    var isScrubbing by mutableStateOf(false)
    var togglePlayPause: (() -> Unit)? = null
    var seekToMs: ((Int) -> Unit)? = null
    var pauseImmediately: (() -> Unit)? = null
    var captureFrame: (() -> Bitmap?)? = null
}

private val videoReleaseDispatcher = kotlinx.coroutines.Dispatchers.IO.limitedParallelism(1)
private val lastVideoReleaseJob = java.util.concurrent.atomic.AtomicReference<kotlinx.coroutines.Job?>(null)

@Composable
private fun FullscreenVideoPlayerPage(
    item: DiaryGalleryPhoto,
    photoStore: PhotoStore,
    isSettledActive: Boolean,
    videoBridge: ActiveVideoControlBridge,
    onAspectRatioKnown: (Float) -> Unit,
    onSingleTap: () -> Unit,
) {
    val context = LocalContext.current
    val videoFile: File? = rememberExistingMediaFile(photoStore, item.videoPath)
    val posterFile: File? = rememberExistingMediaFile(photoStore, item.path)
    val lifecycleOwner = LocalLifecycleOwner.current
    val playerScope = rememberCoroutineScope()
    val latestIsSettledActive by rememberUpdatedState(isSettledActive)
    var isPrepared by remember(item.identity) { mutableStateOf(false) }
    var hasFirstVideoFrame by remember(item.identity) { mutableStateOf(false) }
    var isPlaying by remember(item.identity) { mutableStateOf(false) }
    var userPaused by remember(item.identity) { mutableStateOf(false) }
    var playbackError by remember(item.identity) { mutableStateOf(false) }
    var positionMs by remember(item.identity) { mutableIntStateOf(0) }
    var durationMs by remember(item.identity) { mutableIntStateOf(item.durationMs.toInt().coerceAtLeast(0)) }

    // TextureView + MediaPlayer 控制器：仅在当前落定页占用解码器，支持音频焦点、seek 锁与前后台无缝恢复
    val playerHolder = remember(item.identity, videoFile?.absolutePath) {
        object {
            private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            private val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                .build()
            private var audioFocusReq: AudioFocusRequest? = null
            var mediaPlayer: MediaPlayer? = null
            var surface: Surface? = null
            var textureView: TextureView? = null
            var videoWidth: Int = 0
            var videoHeight: Int = 0
            var resumePositionMs: Int = 0
            var pendingSeek: Boolean = false
            var openGeneration: Long = 0L

            private fun requestAudioFocus(): Boolean {
                val am = audioManager ?: return true
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(audioAttrs)
                    .setOnAudioFocusChangeListener { change ->
                        when (change) {
                            AudioManager.AUDIOFOCUS_LOSS,
                            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                            -> pauseInternal(fromUser = false)
                            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                                runCatching { mediaPlayer?.setVolume(0.25f, 0.25f) }
                            }
                            AudioManager.AUDIOFOCUS_GAIN -> {
                                runCatching { mediaPlayer?.setVolume(1f, 1f) }
                            }
                        }
                    }
                    .build()
                audioFocusReq = req
                return am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }

            private fun abandonAudioFocus() {
                val am = audioManager ?: return
                audioFocusReq?.let { runCatching { am.abandonAudioFocusRequest(it) } }
                audioFocusReq = null
            }

            fun applyFitTransform() {
                val tv = textureView ?: return
                val viewW = tv.width.toFloat()
                val viewH = tv.height.toFloat()
                if (viewW <= 0f || viewH <= 0f || videoWidth <= 0 || videoHeight <= 0) return
                val viewRatio = viewW / viewH
                val videoRatio = videoWidth.toFloat() / videoHeight.toFloat()
                val sx: Float
                val sy: Float
                if (videoRatio > viewRatio) {
                    sx = 1f
                    sy = viewRatio / videoRatio
                } else {
                    sx = videoRatio / viewRatio
                    sy = 1f
                }
                val matrix = Matrix()
                matrix.setScale(sx, sy, viewW / 2f, viewH / 2f)
                tv.setTransform(matrix)
            }

            fun startIfAllowed() {
                val mp = mediaPlayer ?: return
                if (!isPrepared || playbackError) return
                if (!latestIsSettledActive || !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
                if (!requestAudioFocus()) return
                runCatching {
                    // 闪避降音后若期间暂停/切后台并放弃了音频焦点，恢复播放时确保音量回归 100%
                    mp.setVolume(1f, 1f)
                    if (!mp.isPlaying) mp.start()
                    isPlaying = mp.isPlaying
                }
            }

            fun pauseInternal(fromUser: Boolean) {
                if (fromUser) userPaused = true
                mediaPlayer?.let { mp ->
                    runCatching {
                        if (mp.isPlaying) {
                            resumePositionMs = mp.currentPosition
                            mp.pause()
                        }
                    }
                }
                abandonAudioFocus()
                isPlaying = false
            }

            fun togglePlayPause() {
                val mp = mediaPlayer
                if (mp == null) {
                    val st = textureView?.surfaceTexture
                    if (st != null) {
                        userPaused = false
                        openOnSurface(st)
                    }
                    return
                }
                if (!isPrepared) return
                if (runCatching { mp.isPlaying }.getOrDefault(false)) {
                    pauseInternal(fromUser = true)
                } else {
                    userPaused = false
                    startIfAllowed()
                }
            }

            fun seekTo(targetMs: Int) {
                val mp = mediaPlayer ?: return
                if (!isPrepared) return
                val clamped = targetMs.coerceIn(0, durationMs.coerceAtLeast(1))
                pendingSeek = true
                resumePositionMs = clamped
                positionMs = clamped
                runCatching { mp.seekTo(clamped) }
            }

            fun releasePlayer() {
                openGeneration++
                val mpToRelease = mediaPlayer
                val surfToRelease = surface
                mediaPlayer = null
                surface = null
                mpToRelease?.let { mp ->
                    runCatching {
                        if (mp.isPlaying) {
                            resumePositionMs = mp.currentPosition
                            mp.pause()
                        }
                    }
                    runCatching { mp.setSurface(null) }
                }
                abandonAudioFocus()
                pendingSeek = false
                isPrepared = false
                hasFirstVideoFrame = false
                isPlaying = false
                if (mpToRelease != null || surfToRelease != null) {
                    // 将 mediaserver IPC release 串行移出主线程，避免快滑或退场阻塞 UI 及新旧解码器争抢
                    val prevJob = lastVideoReleaseJob.get()
                    val nextJob = kotlinx.coroutines.CoroutineScope(videoReleaseDispatcher).launch {
                        runCatching { prevJob?.join() }
                        runCatching { mpToRelease?.release() }
                        runCatching { surfToRelease?.release() }
                    }
                    lastVideoReleaseJob.set(nextJob)
                }
            }

            fun captureSmallFrame(): Bitmap? {
                val tv = textureView ?: return null
                if (!tv.isAvailable || !hasFirstVideoFrame || videoWidth <= 0 || videoHeight <= 0) return null
                val maxDim = 540
                val ratio = videoWidth.toFloat() / videoHeight.toFloat()
                val cw: Int
                val ch: Int
                if (ratio >= 1f) {
                    cw = maxDim
                    ch = (maxDim / ratio).roundToInt().coerceAtLeast(1)
                } else {
                    ch = maxDim
                    cw = (maxDim * ratio).roundToInt().coerceAtLeast(1)
                }
                return runCatching { tv.getBitmap(cw, ch) }.getOrNull()
            }

            fun openOnSurface(st: SurfaceTexture) {
                if (videoFile == null) return
                releasePlayer()
                val gen = ++openGeneration
                val pendingRelease = lastVideoReleaseJob.get()
                if (pendingRelease != null && pendingRelease.isActive) {
                    playerScope.launch {
                        kotlinx.coroutines.withTimeoutOrNull(300L) {
                            pendingRelease.join()
                        }
                        if (gen == openGeneration && latestIsSettledActive && textureView?.surfaceTexture === st) {
                            openOnSurfaceNow(st)
                        }
                    }
                } else {
                    openOnSurfaceNow(st)
                }
            }

            private fun openOnSurfaceNow(st: SurfaceTexture) {
                val file = videoFile ?: return
                playbackError = false
                val surf = Surface(st)
                surface = surf
                val mp = MediaPlayer()
                mediaPlayer = mp
                try {
                    mp.setAudioAttributes(audioAttrs)
                    mp.setDataSource(file.absolutePath)
                    mp.setSurface(surf)
                    mp.isLooping = true
                    mp.setOnVideoSizeChangedListener { sizeMp, width, height ->
                        if (mediaPlayer !== sizeMp) return@setOnVideoSizeChangedListener
                        if (width > 0 && height > 0) {
                            videoWidth = width
                            videoHeight = height
                            onAspectRatioKnown(width.toFloat() / height.toFloat())
                            applyFitTransform()
                        }
                    }
                    mp.setOnSeekCompleteListener { seekMp ->
                        if (mediaPlayer !== seekMp) return@setOnSeekCompleteListener
                        pendingSeek = false
                        val p = runCatching { seekMp.currentPosition }.getOrDefault(positionMs)
                        positionMs = p
                        resumePositionMs = p
                    }
                    mp.setOnPreparedListener { preparedMp ->
                        if (mediaPlayer !== preparedMp) return@setOnPreparedListener
                        val d = preparedMp.duration.coerceAtLeast(0)
                        if (d > 0) durationMs = d
                        if (preparedMp.videoWidth > 0 && preparedMp.videoHeight > 0) {
                            videoWidth = preparedMp.videoWidth
                            videoHeight = preparedMp.videoHeight
                            onAspectRatioKnown(videoWidth.toFloat() / videoHeight.toFloat())
                            applyFitTransform()
                        }
                        if (resumePositionMs > 0 && (d <= 0 || resumePositionMs < d)) {
                            pendingSeek = true
                            runCatching { preparedMp.seekTo(resumePositionMs) }
                        }
                        isPrepared = true
                        if (!userPaused) {
                            startIfAllowed()
                        }
                    }
                    mp.setOnCompletionListener { doneMp ->
                        if (mediaPlayer !== doneMp || doneMp.isLooping) return@setOnCompletionListener
                        isPlaying = false
                        abandonAudioFocus()
                    }
                    mp.setOnErrorListener { errorMp, _, _ ->
                        if (mediaPlayer !== errorMp) return@setOnErrorListener true
                        playbackError = true
                        isPrepared = false
                        isPlaying = false
                        abandonAudioFocus()
                        true
                    }
                    mp.prepareAsync()
                } catch (_: Throwable) {
                    releasePlayer()
                    playbackError = true
                }
            }
        }
    }

    // 同步当前视频状态到弹窗级统一底部控制条
    LaunchedEffect(isSettledActive, item.identity, isPrepared, isPlaying, positionMs, durationMs) {
        if (isSettledActive) {
            videoBridge.identity = item.identity
            videoBridge.isPrepared = isPrepared
            videoBridge.isPlaying = isPlaying
            if (!videoBridge.isScrubbing && !playerHolder.pendingSeek) {
                videoBridge.positionMs = positionMs
            }
            videoBridge.durationMs = durationMs
            videoBridge.togglePlayPause = { playerHolder.togglePlayPause() }
            videoBridge.seekToMs = { ms -> playerHolder.seekTo(ms) }
            videoBridge.pauseImmediately = { playerHolder.pauseInternal(fromUser = false) }
            videoBridge.captureFrame = { playerHolder.captureSmallFrame() }
        } else if (videoBridge.identity == item.identity) {
            videoBridge.isPrepared = false
            videoBridge.isPlaying = false
            videoBridge.togglePlayPause = null
            videoBridge.seekToMs = null
            videoBridge.pauseImmediately = null
            videoBridge.captureFrame = null
        }
    }

    // 仅当前落定页激活解码器；开始滑动切页时立即释放，避免邻页预加载占用多个硬件解码实例
    LaunchedEffect(isSettledActive, playerHolder) {
        if (!isSettledActive) {
            playerHolder.releasePlayer()
        } else if (playerHolder.mediaPlayer == null) {
            val st = playerHolder.textureView?.surfaceTexture
            if (st != null) {
                playerHolder.openOnSurface(st)
            }
        } else if (isPrepared && !userPaused) {
            playerHolder.startIfAllowed()
        }
    }

    // 播放中每 250ms 刷新进度文本（拖动或 seek 未完成期间不回写旧进度）
    LaunchedEffect(isPlaying, isSettledActive, playerHolder) {
        while (isPlaying && isSettledActive) {
            val mp = playerHolder.mediaPlayer ?: break
            if (!videoBridge.isScrubbing && !playerHolder.pendingSeek) {
                positionMs = runCatching { mp.currentPosition }.getOrDefault(positionMs)
            }
            val d = runCatching { mp.duration }.getOrDefault(durationMs)
            if (d > 0) durationMs = d
            delay(250L)
        }
    }

    DisposableEffect(lifecycleOwner, playerHolder) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    playerHolder.pauseInternal(fromUser = false)
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (latestIsSettledActive && !userPaused) {
                        if (playerHolder.mediaPlayer == null) {
                            playerHolder.textureView?.surfaceTexture?.let { playerHolder.openOnSurface(it) }
                        } else {
                            playerHolder.startIfAllowed()
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (videoBridge.identity == item.identity) {
                videoBridge.isPrepared = false
                videoBridge.isPlaying = false
                videoBridge.togglePlayPause = null
                videoBridge.seekToMs = null
                videoBridge.pauseImmediately = null
                videoBridge.captureFrame = null
            }
            playerHolder.releasePlayer()
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .clickable { onSingleTap() },
    ) {
        if (videoFile == null || playbackError) {
            if (posterFile != null) {
                AsyncImage(
                    model = posterFile,
                    contentDescription = item.caption,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.Black.copy(alpha = 0.72f),
            ) {
                Text(
                    text = if (playbackError) "视频暂无法播放，请检查格式" else "高清视频待云端同步下载",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        } else {
            if (isSettledActive) {
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            isOpaque = false
                            playerHolder.textureView = this
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                                    if (latestIsSettledActive) {
                                        playerHolder.openOnSurface(st)
                                    }
                                }

                                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                                    playerHolder.applyFitTransform()
                                }

                                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                    playerHolder.releasePlayer()
                                    return true
                                }

                                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                                    if (!hasFirstVideoFrame && isPrepared) {
                                        hasFirstVideoFrame = true
                                    }
                                }
                            }
                        }
                    },
                    onRelease = { view ->
                        if (playerHolder.textureView === view) {
                            playerHolder.textureView = null
                        }
                        view.surfaceTextureListener = null
                        playerHolder.releasePlayer()
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            // 保持封面可见直至 TextureView 真正绘制出首帧，彻底消除视频开场闪黑
            if ((!isSettledActive || !isPrepared || !hasFirstVideoFrame) && posterFile != null) {
                AsyncImage(
                    model = posterFile,
                    contentDescription = item.caption,
                    contentScale = ContentScale.Fit,
                    onSuccess = { state ->
                        val sz = state.painter.intrinsicSize
                        if (sz.isSpecified && sz.width > 0f && sz.height > 0f) {
                            onAspectRatioKnown(sz.width / sz.height)
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            // 仅在暂停态居中显示柔和播放图标，播放中绝不遮挡宝宝画面
            AnimatedVisibility(
                visible = isSettledActive && isPrepared && !isPlaying,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.56f))
                        .clickable { playerHolder.togglePlayPause() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "播放视频",
                        tint = Color.White,
                        modifier = Modifier.size(36.dp),
                    )
                }
            }
        }
    }
}

