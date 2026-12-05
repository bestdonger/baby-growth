package com.family.babygrowth.ui.diary

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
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
import androidx.compose.ui.unit.IntSize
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
import kotlinx.coroutines.flow.map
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


internal enum class ViewerSource {
    WALL,
    DIARY_CARD,
    MILESTONE_CARD,
}

internal data class PhotoViewerSession(
    val photos: List<DiaryGalleryPhoto>,
    val initialIndex: Int,
    val source: ViewerSource,
)


@Composable
internal fun DiaryPhotoViewerDialog(
    session: PhotoViewerSession,
    photoStore: PhotoStore,
    authorLabelForEntry: (Long) -> String = { "" },
    commentCountForEntry: (Long, String) -> Int = { _, _ -> 0 },
    onOpenComments: ((Long) -> Unit)? = null,
    onDismiss: (Int) -> Unit,
    onJumpToEntry: ((Long, String) -> Unit)? = null,
) {
    val initialPage = session.initialIndex.coerceIn(0, (session.photos.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(initialPage = initialPage) { session.photos.size }
    var activePageZoomed by remember { mutableStateOf(false) }
    var showOverlay by remember { mutableStateOf(true) }
    val videoBridge = remember { ActiveVideoControlBridge() }

    LaunchedEffect(pagerState.currentPage) {
        activePageZoomed = false
    }

    val currentItem = session.photos.getOrNull(pagerState.currentPage)
    val isCurrentVideoPlayable = currentItem?.isVideo == true &&
        videoBridge.identity == currentItem.identity &&
        videoBridge.isPrepared

    // 播放中且未拖动进度条时，2.5 秒后自动隐藏顶部/底部控制栏，还给宝宝纯净全屏画面
    LaunchedEffect(showOverlay, currentItem?.identity, videoBridge.isPlaying, videoBridge.isScrubbing, isCurrentVideoPlayable) {
        if (showOverlay && isCurrentVideoPlayable && videoBridge.isPlaying && !videoBridge.isScrubbing) {
            delay(2_500L)
            showOverlay = false
        }
    }

    fun resolveDismissIndex(): Int {
        val page = if (pagerState.isScrollInProgress) pagerState.currentPage else pagerState.settledPage
        return page.coerceIn(0, (session.photos.size - 1).coerceAtLeast(0))
    }

    Dialog(
        onDismissRequest = { onDismiss(resolveDismissIndex()) },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        // 确保弹窗自身窗口真正边到边全黑覆盖（含底部导航手势条与刘海区），彻底杜绝底部透出白条日记内容
        val dialogView = LocalView.current
        DisposableEffect(dialogView) {
            val window = (dialogView.parent as? DialogWindowProvider)?.window
            if (window != null) {
                WindowCompat.setDecorFitsSystemWindows(window, false)
                window.setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                )
                window.setBackgroundDrawableResource(android.R.color.black)
                WindowCompat.getInsetsController(window, dialogView).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            }
            onDispose {}
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !activePageZoomed,
                beyondViewportPageCount = 1,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val item = session.photos[page]
                if (item.isVideo) {
                    val isSettledActive = pagerState.settledPage == page && !pagerState.isScrollInProgress
                    FullscreenVideoPlayerPage(
                        item = item,
                        photoStore = photoStore,
                        isSettledActive = isSettledActive,
                        videoBridge = videoBridge,
                        onSingleTap = { showOverlay = !showOverlay },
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
                        onSingleTap = { showOverlay = !showOverlay },
                    )
                }
            }

            // 顶部信息栏：柔和渐变遮罩 + 页码 + 关闭按钮
            AnimatedVisibility(
                visible = showOverlay,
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
                    IconButton(onClick = { onDismiss(resolveDismissIndex()) }) {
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
                visible = showOverlay && (isCurrentVideoPlayable || hasMetaOrActions),
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                @Composable
                fun ViewerActionButtons() {
                    if (onOpenComments != null && currentItem != null) {
                        val commentActionLabel = if (currentCommentCount > 0) "查看 $currentCommentCount 条评论" else "写评论"
                        Surface(
                            onClick = { onOpenComments(currentItem.entryId) },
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
private fun ZoomablePhotoPage(
    item: DiaryGalleryPhoto,
    photoStore: PhotoStore,
    isCurrentPage: Boolean,
    onZoomedChanged: (Boolean) -> Unit,
    onSingleTap: () -> Unit,
) {
    val context = LocalContext.current
    val file = remember(item.path) {
        photoStore.fileOfOrNull(item.path)?.takeIf { it.exists() && it.isFile && it.length() > 0L }
    }
    var loadFailed by remember(item.identity) { mutableStateOf(false) }
    var baseLoaded by remember(item.identity) { mutableStateOf(false) }
    var baseMemoryCacheKey by remember(item.identity) { mutableStateOf<MemoryCache.Key?>(null) }
    var basePainter by remember(item.identity) { mutableStateOf<Painter?>(null) }
    var loadFullRes by remember(item.identity) { mutableStateOf(false) }
    var fullResFailed by remember(item.identity) { mutableStateOf(false) }
    var imageIntrinsicSize by remember(item.identity) { mutableStateOf(Size.Zero) }
    var scale by remember(item.identity) { mutableFloatStateOf(1f) }
    var offset by remember(item.identity) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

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

    LaunchedEffect(isCurrentPage) {
        if (!isCurrentPage) {
            if (scale != 1f) {
                scale = 1f
                offset = Offset.Zero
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
            scale = 1f
            offset = Offset.Zero
            if (isCurrentPage) onZoomedChanged(false)
        }
    }

    LaunchedEffect(scale, isCurrentPage, loadFailed) {
        if (isCurrentPage) {
            onZoomedChanged(!loadFailed && scale > 1.01f)
        }
    }

    val transformableState = rememberTransformableState { centroid, zoomChange, panChange, _ ->
        if (file == null || loadFailed) return@rememberTransformableState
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
    }

    // 仅在捏合手势结束后将微小残余缩放吸附回 1f，避免慢速双指捏合被逐帧清零
    LaunchedEffect(transformableState.isTransformInProgress) {
        if (!transformableState.isTransformInProgress && scale < 1.03f && scale != 1f) {
            scale = 1f
            offset = Offset.Zero
        }
    }

    // 仅在基础屏幕图加载成功后再按需升级 4K 原图；回到 1x 且手势结束后释放 4K 位图缓冲
    LaunchedEffect(scale, isCurrentPage, baseLoaded, loadFailed, fullResFailed, transformableState.isTransformInProgress) {
        if (isCurrentPage && baseLoaded && !loadFailed && !fullResFailed && scale > 1.25f && !loadFullRes) {
            loadFullRes = true
        } else if (loadFullRes && !transformableState.isTransformInProgress && scale <= 1.01f) {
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
                        if (scale > 1.01f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            val targetScale = 2.5f
                            val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
                            val desiredOffset = (center - tapOffset) * (targetScale - 1f)
                            scale = targetScale
                            offset = clampOffset(desiredOffset, targetScale)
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
                    }
                    val sz = state.painter.intrinsicSize
                    if (sz.isSpecified && sz.width > 0f && sz.height > 0f) {
                        imageIntrinsicSize = sz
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
}

@Composable
private fun FullscreenVideoPlayerPage(
    item: DiaryGalleryPhoto,
    photoStore: PhotoStore,
    isSettledActive: Boolean,
    videoBridge: ActiveVideoControlBridge,
    onSingleTap: () -> Unit,
) {
    val context = LocalContext.current
    val videoFile: File? = remember(item.videoPath) {
        item.videoPath?.let { photoStore.fileOfOrNull(it) }?.takeIf { it.exists() && it.isFile && it.length() > 0L }
    }
    val posterFile: File? = remember(item.path) {
        item.path.takeIf { it.isNotBlank() }?.let { photoStore.fileOfOrNull(it) }?.takeIf { it.exists() && it.isFile }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestIsSettledActive by rememberUpdatedState(isSettledActive)
    var isPrepared by remember(item.identity) { mutableStateOf(false) }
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

            private fun requestAudioFocus(): Boolean {
                val am = audioManager ?: return true
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(audioAttrs)
                    .setOnAudioFocusChangeListener { change ->
                        if (change == AudioManager.AUDIOFOCUS_LOSS ||
                            change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                        ) {
                            pauseInternal(fromUser = false)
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
                mediaPlayer?.let { mp ->
                    runCatching {
                        if (mp.isPlaying) {
                            resumePositionMs = mp.currentPosition
                            mp.pause()
                        }
                    }
                    runCatching { mp.setSurface(null) }
                    runCatching { mp.release() }
                }
                mediaPlayer = null
                abandonAudioFocus()
                runCatching { surface?.release() }
                surface = null
                pendingSeek = false
                isPrepared = false
                isPlaying = false
            }

            fun openOnSurface(st: SurfaceTexture) {
                val file = videoFile ?: return
                releasePlayer()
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
                    mp.setOnVideoSizeChangedListener { _, width, height ->
                        if (width > 0 && height > 0) {
                            videoWidth = width
                            videoHeight = height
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
        } else if (videoBridge.identity == item.identity) {
            videoBridge.isPrepared = false
            videoBridge.isPlaying = false
            videoBridge.togglePlayPause = null
            videoBridge.seekToMs = null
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

                                override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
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
            if ((!isSettledActive || !isPrepared) && posterFile != null) {
                AsyncImage(
                    model = posterFile,
                    contentDescription = item.caption,
                    contentScale = ContentScale.Fit,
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

