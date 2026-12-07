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
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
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
import androidx.compose.material.icons.filled.KeyboardArrowUp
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
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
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
import coil3.request.ImageRequest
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
import kotlin.math.abs


private data class DiaryJumpTarget(
    val entryId: Long,
    val entrySyncId: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiaryScreen(
    container: AppContainer,
    child: Child,
    allChildren: List<Child>,
    onSelectChild: (Long) -> Unit,
    openEditorImmediately: Boolean = false,
    onEditorConsumed: () -> Unit = {},
    onOpenYearbook: () -> Unit = {},
    onOpenShareCard: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val today = rememberCurrentDate()
    val zone = ZoneId.systemDefault()
    val entriesFlow = remember(child.id) { container.repo.diaryWithPhotos(child.id).map { child.id to it } }
    // 严格按 child.id 键控加载状态，切换多宝时不会短暂误显旧数据或空态
    val rawEmission by entriesFlow.collectAsState(initial = null)
    val isLoaded = rawEmission?.first == child.id
    val entries = remember(rawEmission, child.id) {
        if (rawEmission?.first == child.id) {
            rawEmission!!.second.filter { it.first.childId == child.id }
        } else {
            emptyList()
        }
    }
    val rawVideosEmission by remember(child.id) {
        container.repo.diaryVideos(child.id).map { child.id to it }
    }.collectAsState(initial = null)
    val videosLoaded = rawVideosEmission?.first == child.id
    val rawVideos = remember(rawVideosEmission, child.id) {
        if (rawVideosEmission?.first == child.id) {
            rawVideosEmission!!.second.filter { it.childId == child.id }
        } else {
            emptyList()
        }
    }
    val videosByDiarySyncId = remember(rawVideos) {
        rawVideos.groupBy { it.diarySyncId }
    }
    LaunchedEffect(Unit) {
        container.mediaSourceStore.prewarmAsync()
    }
    // 消除刚保存日记后 Room Flow 尚未发出新帧期间立刻重开选图面板的短暂漏标竞态
    var optimisticSavedMediaPaths by remember(child.id) { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(entries, rawVideos, optimisticSavedMediaPaths) {
        if (optimisticSavedMediaPaths.isNotEmpty()) {
            val committedInRoom = buildSet {
                entries.forEach { (_, ps) -> ps.forEach { if (it.path.isNotBlank()) add(it.path) } }
                rawVideos.forEach { if (it.videoPath.isNotBlank()) add(it.videoPath) }
            }
            val remaining = optimisticSavedMediaPaths - committedInRoom
            if (remaining.size != optimisticSavedMediaPaths.size) {
                optimisticSavedMediaPaths = remaining
            } else {
                // 兜底防云端瞬时删除导致未在 Room 出现过的乐观路径常驻
                delay(1_500L)
                optimisticSavedMediaPaths = emptySet()
            }
        }
    }
    val familyMembers by container.repo.familyMembers.collectAsState(initial = emptyList())
    val activeMember by container.repo.activeFamilyMember.collectAsState(initial = null)
    val membersBySyncId = remember(familyMembers) { familyMembers.associateBy { it.syncId } }
    val rawComments by remember(child.id) { container.repo.diaryComments(child.id) }.collectAsState(initial = emptyList())
    val commentsByDiarySyncId = remember(rawComments, child.id) {
        rawComments.filter { it.childId == child.id }.groupBy { it.diarySyncId }
    }
    var showIdentityPicker by remember { mutableStateOf(false) }
    var detailEntryId by remember(child.id) { mutableStateOf<Long?>(null) }
    var detailFocusCommentInput by remember(child.id) { mutableStateOf(false) }
    var detailSheetInstanceId by remember(child.id) { androidx.compose.runtime.mutableLongStateOf(0L) }
    val detailListState = remember(child.id, detailEntryId, detailSheetInstanceId) { LazyListState() }
    val anchorRegistry = remember(child.id) { MediaAnchorRegistry() }
    var scrollToTopJob by remember { mutableStateOf<Job?>(null) }

    fun openDetailSheet(entryId: Long, focusComment: Boolean) {
        if (detailEntryId != entryId) {
            detailSheetInstanceId += 1L
        }
        detailEntryId = entryId
        detailFocusCommentInput = focusComment
    }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 3 }) // 0=全部日记, 1=里程碑, 2=照片墙
    val selectedTab = pagerState.currentPage
    var searchOpen by rememberSaveable(child.id) { mutableStateOf(false) }
    var searchQuery by rememberSaveable(child.id) { mutableStateOf("") }
    var pendingSearchFocus by remember { mutableStateOf(false) }
    var showKeepsakeMenu by remember { mutableStateOf(false) }
    var dismissedMemoryEpochDay by rememberSaveable(child.id) { mutableStateOf<Long?>(null) }
    val searchFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val diaryListState = rememberSaveable(child.id, "diary_list", saver = LazyListState.Saver) { LazyListState() }
    val milestoneListState = rememberSaveable(child.id, "milestone_list", saver = LazyListState.Saver) { LazyListState() }
    val wallListState = rememberSaveable(child.id, "wall_list", saver = LazyListState.Saver) { LazyListState() }

    var lastChildId by rememberSaveable { androidx.compose.runtime.mutableLongStateOf(child.id) }
    LaunchedEffect(child.id) {
        scrollToTopJob?.cancel()
        anchorRegistry.clearHiddenTarget()
        if (lastChildId != child.id) {
            lastChildId = child.id
            if (pagerState.currentPage != 0) pagerState.scrollToPage(0)
        }
    }
    LaunchedEffect(pagerState.currentPage) {
        scrollToTopJob?.cancel()
        if (pagerState.currentPage == 2 && searchOpen) {
            searchQuery = ""
            searchOpen = false
            pendingSearchFocus = false
            keyboardController?.hide()
            focusManager.clearFocus()
        }
    }

    fun triggerScrollToTop(tabIndex: Int) {
        val targetState = when (tabIndex) {
            1 -> milestoneListState
            2 -> wallListState
            else -> diaryListState
        }
        if (targetState.firstVisibleItemIndex == 0 && targetState.firstVisibleItemScrollOffset == 0) return
        val jumpAnchor = if (tabIndex == 2) 8 else 4
        scrollToTopJob?.cancel()
        scrollToTopJob = scope.launch {
            val anchor = MediaTransitionGeometry.computeJumpBeforeAnimateAnchor(
                firstVisibleIndex = targetState.firstVisibleItemIndex,
                jumpAnchorIndex = jumpAnchor,
            )
            if (anchor != null) {
                targetState.scrollToItem(index = anchor, scrollOffset = 0)
            }
            targetState.animateScrollToItem(index = 0, scrollOffset = 0)
        }
    }

    var editing by remember(child.id) { mutableStateOf<Pair<DiaryEntry, List<Photo>>?>(null) }
    var showEditor by remember(child.id) { mutableStateOf(false) }
    var prefillMilestone by remember(child.id) { mutableStateOf("") }
    var showMilestoneGuide by remember(child.id) { mutableStateOf(false) }
    var deletingEntry by remember(child.id) { mutableStateOf<Pair<DiaryEntry, List<Photo>>?>(null) }
    var viewerSession by remember(child.id) { mutableStateOf<PhotoViewerSession?>(null) }
    var highlightedPhoto by remember(child.id) { mutableStateOf<PhotoIdentity?>(null) }
    var highlightedEntryId by remember(child.id) { mutableStateOf<Long?>(null) }
    var pendingDiaryJump by remember(child.id) { mutableStateOf<DiaryJumpTarget?>(null) }

    LaunchedEffect(child.id, openEditorImmediately) {
        if (openEditorImmediately) {
            editing = null
            showEditor = true
            onEditorConsumed()
        }
    }

    LaunchedEffect(highlightedPhoto) {
        if (highlightedPhoto != null) {
            delay(850)
            highlightedPhoto = null
        }
    }

    LaunchedEffect(highlightedEntryId) {
        if (highlightedEntryId != null) {
            delay(850)
            highlightedEntryId = null
        }
    }

    val milestoneEntries = remember(entries) { entries.filter { !it.first.milestone.isNullOrBlank() } }
    val memories = remember(entries, today, zone) { DiaryMemoryHelper.findMemories(entries, today = today, zone = zone) }
    val showMemoriesCard = dismissedMemoryEpochDay != today.toEpochDay() && searchQuery.isBlank() && memories.isNotEmpty()
    val displayedDiaryEntries = remember(entries, searchQuery, zone, commentsByDiarySyncId, membersBySyncId) {
        DiarySearchHelper.filter(entries, searchQuery, zone, commentsByDiarySyncId, membersBySyncId)
    }
    val displayedMilestoneEntries = remember(milestoneEntries, searchQuery, zone, commentsByDiarySyncId, membersBySyncId) {
        DiarySearchHelper.filter(milestoneEntries, searchQuery, zone, commentsByDiarySyncId, membersBySyncId)
    }
    val diaryTimelineLayout = remember(displayedDiaryEntries, child.birthDay, videosByDiarySyncId, zone) {
        DiaryGalleryHelper.buildTimelineLayout(
            entries = displayedDiaryEntries,
            childBirthDay = child.birthDay,
            videosByDiarySyncId = videosByDiarySyncId,
            zone = zone,
        )
    }
    val milestoneTimelineLayout = remember(displayedMilestoneEntries, child.birthDay, videosByDiarySyncId, zone) {
        DiaryGalleryHelper.buildTimelineLayout(
            entries = displayedMilestoneEntries,
            childBirthDay = child.birthDay,
            videosByDiarySyncId = videosByDiarySyncId,
            zone = zone,
        )
    }
    val totalMediaCount = remember(entries, videosByDiarySyncId) {
        entries.sumOf { (entry, photos) ->
            photos.size + if (entry.syncId.isNotBlank()) videosByDiarySyncId[entry.syncId].orEmpty().size else 0
        }
    }
    val shouldBuildWall = selectedTab == 2 || viewerSession?.source == ViewerSource.WALL
    val wallLayout = remember(shouldBuildWall, entries, videosByDiarySyncId, child.birthDay) {
        if (shouldBuildWall) {
            DiaryGalleryHelper.buildWallLayout(entries, child.birthDay, videosByDiarySyncId = videosByDiarySyncId)
        } else {
            WallLayout(emptyList(), emptyList(), emptyMap(), emptyList())
        }
    }

    // 照片墙底部「看原日记」切换回日记 Tab 后等待搜索清空且数据就绪并校验 syncId 精准定位到时间轴行
    LaunchedEffect(selectedTab, pendingDiaryJump, isLoaded, displayedDiaryEntries, diaryTimelineLayout, showMemoriesCard, searchQuery) {
        val target = pendingDiaryJump ?: return@LaunchedEffect
        if (selectedTab != 0 || !isLoaded || searchQuery.isNotBlank()) return@LaunchedEffect
        val resolved = DiaryGalleryHelper.resolveTimelineTarget(
            layout = diaryTimelineLayout,
            entries = displayedDiaryEntries,
            entryId = target.entryId,
            entrySyncId = target.entrySyncId,
        )
        pendingDiaryJump = null
        if (resolved != null) {
            val headerOffset = if (showMemoriesCard) 1 else 0
            scrollListToTargetIfNeeded(diaryListState, resolved.rowIndex + headerOffset)
            highlightedEntryId = resolved.entryId
        }
    }

    // 照片墙当前视口所处的月份（驱动顶部按月直达胶囊高亮）
    val activeWallMonth by remember(wallLayout, wallListState) {
        derivedStateOf {
            val firstIdx = wallListState.firstVisibleItemIndex
            wallLayout.months.lastOrNull { it.lazyIndex <= firstIdx }?.monthKey
                ?: wallLayout.months.firstOrNull()?.monthKey
        }
    }

    // 系统返回键在搜索态下优先退出搜索并收起键盘（不抢占弹窗/编辑器/大图浏览器的返回）
    BackHandler(enabled = searchOpen && viewerSession == null && !showEditor && deletingEntry == null && detailEntryId == null && !showIdentityPicker) {
        searchQuery = ""
        searchOpen = false
        pendingSearchFocus = false
        keyboardController?.hide()
        focusManager.clearFocus()
    }

    // 仅在用户主动手指拖动结果列表时收起软键盘，避免残余惯性滑动或程序滚动干扰自动聚焦
    val hideKeyboardOnUserDrag = remember(keyboardController, focusManager) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) {
                    keyboardController?.hide()
                    focusManager.clearFocus()
                }
                return Offset.Zero
            }
        }
    }

    val dockPadding = LocalFloatingDockPadding.current
    val sem = AppTheme.colors
    val diaryCfg = LocalConfiguration.current
    val diaryDensity = LocalDensity.current
    val dockPaddingPx = with(diaryDensity) { dockPadding.toPx() }
    SideEffect {
        anchorRegistry.mainTabBottomOcclusionPx = dockPaddingPx
    }
    val scrollTopOffsetThresholdPx = with(diaryDensity) { 420.dp.roundToPx() }
    val showScrollToTopButton by remember(selectedTab, diaryListState, milestoneListState, wallListState, scrollTopOffsetThresholdPx) {
        derivedStateOf {
            val activeState = when (selectedTab) {
                1 -> milestoneListState
                2 -> wallListState
                else -> diaryListState
            }
            MediaTransitionGeometry.shouldShowScrollToTop(
                firstVisibleIndex = activeState.firstVisibleItemIndex,
                firstVisibleScrollOffsetPx = activeState.firstVisibleItemScrollOffset,
                minIndexThreshold = if (selectedTab == 2) 3 else 2,
                minOffsetPxThreshold = if (selectedTab == 2) Int.MAX_VALUE else scrollTopOffsetThresholdPx,
            )
        }
    }
    val cancelScrollToTopOnUserDrag = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) {
                    scrollToTopJob?.cancel()
                }
                return Offset.Zero
            }
        }
    }
    val diaryWindowWidthDp = with(diaryDensity) {
        androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp().value
    }
    val compactTopBar = diaryWindowWidthDp < 380f || diaryCfg.fontScale >= 1.25f
    val ultraCompactTopBar = diaryWindowWidthDp < 350f || diaryCfg.fontScale >= 1.4f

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
                        if (!ultraCompactTopBar) {
                            FamilyIdentitySwitcherChip(
                                activeMember = activeMember,
                                photoStore = container.photoStore,
                                onClick = { showIdentityPicker = true },
                            )
                        }
                        IconButton(
                            onClick = {
                                if (searchOpen) {
                                    searchQuery = ""
                                    searchOpen = false
                                    pendingSearchFocus = false
                                    keyboardController?.hide()
                                    focusManager.clearFocus()
                                } else {
                                    searchOpen = true
                                    pendingSearchFocus = true
                                    if (selectedTab == 2) scope.launch { pagerState.animateScrollToPage(0) }
                                }
                            },
                        ) {
                            Icon(
                                imageVector = if (searchOpen) Icons.Default.Close else Icons.Default.Search,
                                contentDescription = if (searchOpen) "关闭搜索" else "搜索日记",
                            )
                        }
                        Box {
                            if (compactTopBar) {
                                IconButton(onClick = { showKeepsakeMenu = true }) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = "纪念与更多",
                                    )
                                }
                            } else {
                                TextButton(onClick = { showKeepsakeMenu = true }) {
                                    Text("纪念", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                                }
                            }
                            DropdownMenu(
                                expanded = showKeepsakeMenu,
                                onDismissRequest = { showKeepsakeMenu = false },
                            ) {
                                if (ultraCompactTopBar) {
                                    DropdownMenuItem(
                                        text = { Text("切换家庭身份（${activeMember?.displayName ?: "未选"}）") },
                                        onClick = {
                                            showKeepsakeMenu = false
                                            showIdentityPicker = true
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("年度成长海报（0–12月）") },
                                    onClick = {
                                        showKeepsakeMenu = false
                                        onOpenYearbook()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("分享卡片") },
                                    onClick = {
                                        showKeepsakeMenu = false
                                        onOpenShareCard()
                                    },
                                )
                            }
                        }
                        // T3 唯一主动作：右上角流光写手记按钮（彻底避免底部 FAB 与悬浮 Dock 冲突）
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Brush.verticalGradient(listOf(sem.primaryTop, sem.primaryBottom)))
                                .specularTopRim(sem.specular, alpha = 0.30f, insetHorizontal = 6.dp)
                                .clickable {
                                    editing = null
                                    prefillMilestone = ""
                                    showEditor = true
                                },
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "写日记",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                )
            },
        ) { innerPadding ->
            Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                EditorialDiaryTabs(
                    tabs = listOf(
                        "手记" to entries.size,
                        "里程碑" to milestoneEntries.size,
                        "照片墙" to totalMediaCount,
                    ),
                    selectedIndex = selectedTab,
                    onSelect = { idx ->
                        if (idx == pagerState.settledPage && !pagerState.isScrollInProgress) {
                            triggerScrollToTop(idx)
                        } else {
                            if (idx == 2 && searchOpen) {
                                searchQuery = ""
                                searchOpen = false
                                pendingSearchFocus = false
                                keyboardController?.hide()
                                focusManager.clearFocus()
                            }
                            scope.launch { pagerState.animateScrollToPage(idx) }
                        }
                    },
                    pagerProgress = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
                    modifier = Modifier.padding(horizontal = 16.dp),
                )

            if (searchOpen && selectedTab != 2) {
                // 仅在用户主动点击打开搜索时自动聚焦拉起键盘；切回 Tab 或旋转恢复不重复弹键盘
                LaunchedEffect(pendingSearchFocus) {
                    if (pendingSearchFocus) {
                        pendingSearchFocus = false
                        searchFocusRequester.requestFocus()
                        keyboardController?.show()
                    }
                }
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { if (it.length <= 60) searchQuery = it },
                    label = { Text("搜索日记", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    placeholder = { Text("搜标题、正文、发布人、评论或日期", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "清空搜索")
                            }
                        }
                    } else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                        },
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .focusRequester(searchFocusRequester)
                        .semantics { contentDescription = "搜索日记，支持空格分隔多个关键词" },
                )
            }

            if (!isLoaded) {
                Box(modifier = Modifier.fillMaxSize())
            } else {
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 0,
                    modifier = Modifier
                        .fillMaxSize()
                        .weight(1f),
                ) { page ->
                    if (page == 2) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            // 超过 1 个月份时，顶部提供轻量「按月直达」横向胶囊条
                            if (wallLayout.months.size > 1) {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    items(wallLayout.months, key = { it.monthKey }) { m ->
                                        FilterChip(
                                            selected = activeWallMonth == m.monthKey,
                                onClick = {
                                    scope.launch {
                                        wallListState.animateScrollToItem(m.lazyIndex)
                                    }
                                },
                                label = {
                                    Text(
                                        text = "${m.monthKey} (${m.count})",
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
                            )
                        }
                    }
                }

                LazyColumn(
                    state = wallListState,
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = if (wallLayout.months.size > 1) 4.dp else 12.dp,
                        bottom = 24.dp + dockPadding,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(cancelScrollToTopOnUserDrag),
                ) {
                    if (wallLayout.rows.isEmpty()) {
                        item(key = "wall_empty") {
                            EmptyPlaceholder(
                                title = "照片墙还是空的",
                                subtitle = "写日记时给宝宝附上照片，这里会自动按月整理成成长相册墙。",
                            )
                        }
                    } else {
                        items(wallLayout.rows, key = { it.key }) { row ->
                            when (row) {
                                is WallRow.MonthHeader -> {
                                    Text(
                                        text = "${row.monthKey}（${row.count}张）",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }

                                is WallRow.PhotoRow -> {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        row.photos.forEach { item ->
                                            val isHighlighted = highlightedPhoto == item.identity
                                            val borderColor by animateColorAsState(
                                                targetValue = if (isHighlighted) MaterialTheme.colorScheme.primary else Color.Transparent,
                                                label = "wall_highlight",
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .aspectRatio(1f)
                                                    .registerMediaAnchor(
                                                        registry = anchorRegistry,
                                                        source = ViewerSource.WALL,
                                                        sourceInstanceId = 0L,
                                                        identity = item.identity,
                                                        cornerRadius = 12.dp,
                                                    )
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .then(
                                                        if (borderColor != Color.Transparent) {
                                                            Modifier.border(3.dp, borderColor, RoundedCornerShape(12.dp))
                                                        } else {
                                                            Modifier
                                                        }
                                                    )
                                                    .clickable {
                                                        val idx = wallLayout.photos.indexOfFirst { it.identity == item.identity }
                                                        if (idx >= 0) {
                                                            val openingAnchor = anchorRegistry.resolveAnchor(
                                                                source = ViewerSource.WALL,
                                                                sourceInstanceId = 0L,
                                                                identity = item.identity,
                                                                entryId = item.entryId,
                                                            )
                                                            viewerSession = PhotoViewerSession(
                                                                photos = wallLayout.photos,
                                                                initialIndex = idx,
                                                                source = ViewerSource.WALL,
                                                                sourceInstanceId = 0L,
                                                                openingAnchor = openingAnchor,
                                                            )
                                                        }
                                                    },
                                            ) {
                                                val posterFile = container.photoStore.fileOfOrNull(item.path)
                                                if (posterFile != null) {
                                                    val wallCtx = LocalContext.current
                                                    AsyncImage(
                                                        model = remember(posterFile) {
                                                            ImageRequest.Builder(wallCtx)
                                                                .data(posterFile)
                                                                .size(360)
                                                                .build()
                                                        },
                                                        contentDescription = item.caption,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize(),
                                                    )
                                                } else {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .background(Color(0xFF1F242D)),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Default.PlayArrow,
                                                            contentDescription = null,
                                                            tint = Color.White.copy(alpha = 0.8f),
                                                            modifier = Modifier.size(28.dp),
                                                        )
                                                    }
                                                }
                                                if (item.isVideo) {
                                                    val sec = (item.durationMs / 1000L).coerceAtLeast(1L)
                                                    Box(
                                                        modifier = Modifier
                                                            .align(Alignment.TopStart)
                                                            .padding(4.dp)
                                                            .clip(RoundedCornerShape(6.dp))
                                                            .background(Color.Black.copy(alpha = 0.62f))
                                                            .padding(horizontal = 5.dp, vertical = 2.dp),
                                                    ) {
                                                        Text(
                                                            text = "▶ %d:%02d".format(sec / 60L, sec % 60L),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = Color.White,
                                                            maxLines = 1,
                                                        )
                                                    }
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.BottomEnd)
                                                        .padding(4.dp)
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(Color.Black.copy(alpha = 0.52f))
                                                        .padding(horizontal = 5.dp, vertical = 2.dp),
                                                ) {
                                                    Text(
                                                        text = "%02d/%02d".format(item.date.monthValue, item.date.dayOfMonth),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = Color.White,
                                                    )
                                                }
                                            }
                                        }
                                        repeat(3 - row.photos.size) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                        }
                    } else {
                        val isMilestoneTab = page == 1
                        val showMilestoneGuideCard = isMilestoneTab && searchQuery.isBlank()
                        val activeTimeline = if (isMilestoneTab) milestoneTimelineLayout else diaryTimelineLayout
                        val activeListState = if (isMilestoneTab) milestoneListState else diaryListState
                        val headerOffset = if ((!isMilestoneTab && showMemoriesCard) || showMilestoneGuideCard) 1 else 0
                        val dayHeaderThresholdPx = with(diaryDensity) {
                            (26f * diaryCfg.fontScale.coerceIn(1f, 2f)).dp.roundToPx()
                        }
                        val stickyDate by remember(activeTimeline, activeListState, headerOffset, dayHeaderThresholdPx) {
                            derivedStateOf {
                                DiaryGalleryHelper.resolveStickyTimelineDate(
                                    layout = activeTimeline,
                                    headerOffset = headerOffset,
                                    firstVisibleItemIndex = activeListState.firstVisibleItemIndex,
                                    firstVisibleItemScrollOffsetPx = activeListState.firstVisibleItemScrollOffset,
                                    dayHeaderThresholdPx = dayHeaderThresholdPx,
                                )
                            }
                        }
                        var lastStickyDate by remember(child.id, isMilestoneTab) { mutableStateOf<StickyTimelineDate?>(null) }
                        LaunchedEffect(stickyDate, activeTimeline.rows.isEmpty()) {
                            if (stickyDate != null) {
                                lastStickyDate = stickyDate
                            } else if (activeTimeline.rows.isEmpty()) {
                                lastStickyDate = null
                            }
                        }
                Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = activeListState,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp + dockPadding),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(cancelScrollToTopOnUserDrag)
                        .then(if (searchOpen) Modifier.nestedScroll(hideKeyboardOnUserDrag) else Modifier),
                ) {
                    if (!isMilestoneTab && showMemoriesCard) {
                        item(key = "on_this_day_memories") {
                            Box(modifier = Modifier.padding(top = 6.dp, bottom = 14.dp)) {
                                DiaryMemoriesCard(
                                    memories = memories,
                                    photoStore = container.photoStore,
                                    onOpenMemory = { mem -> openDetailSheet(mem.entry.id, focusComment = false) },
                                    onDismiss = { dismissedMemoryEpochDay = today.toEpochDay() },
                                )
                            }
                        }
                    }

                    if (showMilestoneGuideCard) {
                        item(key = "milestone_reference_guide") {
                            Box(modifier = Modifier.padding(top = 6.dp, bottom = 14.dp)) {
                                MilestoneReferenceEntryCard(
                                    childBirthDay = child.birthDay,
                                    entries = entries.map { it.first },
                                    todayEpochDay = today.toEpochDay(),
                                    onOpenGuide = { showMilestoneGuide = true },
                                )
                            }
                        }
                    }

                    if (activeTimeline.rows.isEmpty()) {
                        item(key = "empty") {
                            Box(modifier = Modifier.padding(top = 12.dp)) {
                                EmptyPlaceholder(
                                    title = when {
                                        searchQuery.isNotBlank() -> "未找到包含「${searchQuery.trim()}」的记录"
                                        isMilestoneTab -> "还没有里程碑记录"
                                        else -> "还没有成长日记"
                                    },
                                    subtitle = when {
                                        searchQuery.isNotBlank() -> "换个关键词试试，或点右上角清空搜索。"
                                        else -> "点右上角 + 号，记录宝宝的照片、第一次翻身或自定义里程碑吧。"
                                    },
                                )
                            }
                        }
                    } else {
                        items(activeTimeline.rows, key = { it.key }) { row ->
                            when (row) {
                                is DiaryTimelineRow.MonthChapter -> {
                                    DiaryMonthChapterHeader(chapter = row)
                                }

                                is DiaryTimelineRow.EntryItem -> {
                                    val entry = row.entry
                                    val photos = row.photos
                                    val entryVideos = if (entry.syncId.isNotBlank()) videosByDiarySyncId[entry.syncId].orEmpty() else emptyList()
                                    val entryGallery = remember(entry, photos, entryVideos, child.birthDay) {
                                        DiaryGalleryHelper.buildEntryGallery(entry, photos, child.birthDay, videos = entryVideos)
                                    }
                                    val isCardHighlighted = highlightedEntryId == entry.id
                                    val entryComments = if (entry.syncId.isNotBlank()) commentsByDiarySyncId[entry.syncId].orEmpty() else emptyList()
                                    val cardSource = if (isMilestoneTab) ViewerSource.MILESTONE_CARD else ViewerSource.DIARY_CARD
                                    DiaryTimelineEntryRow(
                                        child = child,
                                        item = row,
                                        galleryItems = entryGallery,
                                        comments = entryComments,
                                        membersBySyncId = membersBySyncId,
                                        searchQuery = searchQuery,
                                        photoStore = container.photoStore,
                                        isHighlighted = isCardHighlighted,
                                        anchorRegistry = anchorRegistry,
                                        anchorSource = cardSource,
                                        onClick = { openDetailSheet(entry.id, focusComment = false) },
                                        onCommentClick = { openDetailSheet(entry.id, focusComment = true) },
                                        onEdit = {
                                            editing = entry to photos
                                            showEditor = true
                                        },
                                        onPhotoClick = { photoIndex ->
                                            if (entryGallery.isNotEmpty()) {
                                                val safeIdx = photoIndex.coerceIn(0, entryGallery.lastIndex)
                                                val clicked = entryGallery[safeIdx]
                                                val openingAnchor = anchorRegistry.resolveAnchor(
                                                    source = cardSource,
                                                    sourceInstanceId = 0L,
                                                    identity = clicked.identity,
                                                    entryId = clicked.entryId,
                                                )
                                                viewerSession = PhotoViewerSession(
                                                    photos = entryGallery,
                                                    initialIndex = safeIdx,
                                                    source = cardSource,
                                                    sourceInstanceId = 0L,
                                                    openingAnchor = openingAnchor,
                                                )
                                            }
                                        },
                                        onDelete = { deletingEntry = entry to photos },
                                    )
                                }
                            }
                        }
                    }
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = stickyDate != null,
                    enter = fadeIn(tween(150)) + slideInVertically(tween(150)) { -it / 2 },
                    exit = fadeOut(tween(130)) + slideOutVertically(tween(130)) { -it / 2 },
                    modifier = Modifier.align(Alignment.TopCenter),
                ) {
                    val displayedSticky = stickyDate ?: lastStickyDate
                    if (displayedSticky != null) {
                        StickyTimelineDateBar(
                            sticky = displayedSticky,
                            childBirthDay = child.birthDay,
                            todayYear = today.year,
                            enabled = stickyDate != null,
                            onJumpToDayStart = {
                                val liveSticky = stickyDate ?: return@StickyTimelineDateBar
                                scrollToTopJob?.cancel()
                                val targetLazyIdx = (liveSticky.dayFirstRowIndex + headerOffset).coerceAtLeast(0)
                                scrollToTopJob = scope.launch {
                                    activeListState.animateScrollToItem(index = targetLazyIdx, scrollOffset = 0)
                                }
                            },
                            onBottomWindowYChanged = { bottomY ->
                                if (isMilestoneTab) {
                                    anchorRegistry.milestoneTopOcclusionWindowY = bottomY
                                } else {
                                    anchorRegistry.diaryTopOcclusionWindowY = bottomY
                                }
                            },
                        )
                    }
                }
                }
                    }
                }
            }
        }
        }

        // 右下角悬浮「回到顶部」按钮：复用 LocalFloatingDockPadding 紧贴悬浮 Dock 上方，48dp 触控区
        AnimatedVisibility(
            visible = isLoaded && showScrollToTopButton && viewerSession == null && !showEditor && detailEntryId == null,
            enter = fadeIn() + scaleIn(initialScale = 0.85f),
            exit = fadeOut() + scaleOut(targetScale = 0.85f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 18.dp, bottom = 14.dp + dockPadding),
        ) {
            Surface(
                onClick = { triggerScrollToTop(selectedTab) },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                shadowElevation = 6.dp,
                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                modifier = Modifier
                    .size(48.dp)
                    .semantics { contentDescription = "回到顶部" },
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }

    // 删除日记二次确认弹窗
    deletingEntry?.let { (entry, photos) ->
        val dateStr = Formatters.dateTimeWithSeconds(entry.time)
        val entryVideoCount = if (entry.syncId.isNotBlank()) videosByDiarySyncId[entry.syncId].orEmpty().size else 0
        val summaryParts = buildList {
            add(dateStr)
            if (entry.title.isNotBlank()) add("「${entry.title}」")
            else if (!entry.milestone.isNullOrBlank()) add("★ ${entry.milestone}")
            if (photos.isNotEmpty()) add("含 ${photos.size} 张照片")
            if (entryVideoCount > 0) add("含 $entryVideoCount 段视频")
        }
        AlertDialog(
            onDismissRequest = { deletingEntry = null },
            title = { Text("删除这篇日记？") },
            text = { Text("将删除 ${summaryParts.joinToString(" · ")}，删除后会同步到家庭云端且无法恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val idToDelete = entry.id
                        val deletedPaths = buildSet {
                            photos.forEach { if (it.path.isNotBlank()) add(it.path) }
                            if (entry.syncId.isNotBlank()) {
                                videosByDiarySyncId[entry.syncId].orEmpty().forEach {
                                    if (it.videoPath.isNotBlank()) add(it.videoPath)
                                }
                            }
                        }
                        if (deletedPaths.isNotEmpty()) {
                            optimisticSavedMediaPaths = optimisticSavedMediaPaths - deletedPaths
                        }
                        deletingEntry = null
                        scope.launch { container.repo.deleteDiary(idToDelete) }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { deletingEntry = null }) { Text("取消") }
            },
        )
    }

    if (showMilestoneGuide) {
        MilestoneReferenceSheet(
            childBirthDay = child.birthDay,
            focusEpochDay = today.toEpochDay(),
            entries = entries.map { it.first },
            pickerMode = false,
            onDismiss = { showMilestoneGuide = false },
            onSelectMilestoneTag = { ref ->
                showMilestoneGuide = false
                editing = null
                prefillMilestone = ref.diaryTag
                showEditor = true
            },
            onOpenAchievedEntry = { achieved ->
                showMilestoneGuide = false
                if (entries.any { it.first.id == achieved.id }) {
                    openDetailSheet(achieved.id, focusComment = false)
                }
            },
        )
    }

    if (showEditor) {
        val editingEntryId = editing?.first?.id
        val editingEntrySyncId = editing?.first?.syncId?.takeIf { it.isNotBlank() }
        val editingVideos = editingEntrySyncId
            ?.let { videosByDiarySyncId[it].orEmpty() }
            .orEmpty()
        val otherSavedMediaPaths = remember(entries, rawVideos, optimisticSavedMediaPaths, editingEntryId, editingEntrySyncId) {
            val currentEditingPaths = buildSet {
                editing?.second?.forEach { if (it.path.isNotBlank()) add(it.path) }
                editingVideos.forEach { if (it.videoPath.isNotBlank()) add(it.videoPath) }
            }
            buildSet {
                for ((e, ps) in entries) {
                    if (editingEntryId != null && e.id == editingEntryId) continue
                    for (p in ps) {
                        if (p.path.isNotBlank()) add(p.path)
                    }
                }
                for (v in rawVideos) {
                    if (editingEntrySyncId != null && v.diarySyncId == editingEntrySyncId) continue
                    if (v.videoPath.isNotBlank()) add(v.videoPath)
                }
                for (p in optimisticSavedMediaPaths) {
                    if (p !in currentEditingPaths) add(p)
                }
            }
        }
        DiaryEditorSheet(
            childId = child.id,
            childBirthDay = child.birthDay,
            initial = editing,
            initialVideos = editingVideos,
            prefillMilestone = if (editing == null) prefillMilestone else "",
            allChildEntries = entries.map { it.first },
            familyMembers = familyMembers,
            activeMember = activeMember,
            onEnsureMember = { role, customName -> container.repo.selectOrEnsureRole(role, customName, setLocalActive = false) },
            photoStore = container.photoStore,
            mediaSourceStore = container.mediaSourceStore,
            otherSavedMediaPaths = otherSavedMediaPaths,
            savedMediaLoaded = isLoaded && videosLoaded,
            onCleanupDraftPhotos = container.repo::scheduleCleanupUnreferencedPhotos,
            onDismiss = {
                showEditor = false
                editing = null
                prefillMilestone = ""
            },
            onSave = { entry, paths, addedPhotoPaths, removedPhotoPaths, addedVideos, removedVideoSyncIds, overrideAuthorSyncId, authorChanged ->
                val ok = container.repo.saveDiary(
                    entry = entry,
                    photoPaths = paths,
                    addedPhotoPaths = addedPhotoPaths,
                    removedPhotoPaths = removedPhotoPaths,
                    addedVideos = addedVideos,
                    removedVideoSyncIds = removedVideoSyncIds,
                    overrideAuthorMemberSyncId = overrideAuthorSyncId,
                    authorExplicitlyChanged = authorChanged,
                )
                if (ok) {
                    val savedNow = buildSet {
                        paths.forEach { if (it.isNotBlank()) add(it) }
                        addedVideos.forEach { if (it.videoPath.isNotBlank()) add(it.videoPath) }
                    }
                    val removedVideoPaths = editingVideos
                        .filter { it.syncId in removedVideoSyncIds }
                        .map { it.videoPath }
                        .toSet()
                    optimisticSavedMediaPaths = (optimisticSavedMediaPaths - removedPhotoPaths - removedVideoPaths) + savedNow
                }
                ok
            },
            onSaveSucceeded = {
                showEditor = false
                editing = null
                prefillMilestone = ""
            },
        )
    }

    viewerSession?.let { session ->
        val entriesById = remember(entries) { entries.associateBy { it.first.id } }

        // 按来源在背景全黑时预先将目标行/卡片与目标缩略图滚动至无遮挡视口内，确保下拉露底或关闭飞回时目标缩略图已就位
        suspend fun ensureSourceTargetMounted(targetIndex: Int): MediaAnchorSnapshot? {
            val photo = session.photos.getOrNull(targetIndex) ?: return null
            if (!anchorRegistry.isAnchorCurrentlyVisible(session.source, session.sourceInstanceId, photo.identity, photo.entryId)) {
                val targetListState: LazyListState
                val targetLazyIndex: Int?
                when (session.source) {
                    ViewerSource.WALL -> {
                        val target = DiaryGalleryHelper.resolveWallReturnTarget(
                            layout = wallLayout,
                            snapshotGallery = session.photos,
                            dismissedIndex = targetIndex,
                        )
                        targetListState = wallListState
                        targetLazyIndex = target?.rowIndex
                    }
                    ViewerSource.DIARY_CARD -> {
                        val target = DiaryGalleryHelper.resolveTimelineTarget(
                            layout = diaryTimelineLayout,
                            entries = displayedDiaryEntries,
                            entryId = photo.entryId,
                            entrySyncId = photo.entrySyncId,
                        )
                        val headerOffset = if (showMemoriesCard) 1 else 0
                        targetListState = diaryListState
                        targetLazyIndex = target?.let { it.rowIndex + headerOffset }
                    }
                    ViewerSource.MILESTONE_CARD -> {
                        val target = DiaryGalleryHelper.resolveTimelineTarget(
                            layout = milestoneTimelineLayout,
                            entries = displayedMilestoneEntries,
                            entryId = photo.entryId,
                            entrySyncId = photo.entrySyncId,
                        )
                        val headerOffset = if (searchQuery.isBlank()) 1 else 0
                        targetListState = milestoneListState
                        targetLazyIndex = target?.let { it.rowIndex + headerOffset }
                    }
                    ViewerSource.DETAIL_SHEET -> {
                        targetListState = detailListState
                        targetLazyIndex = 0
                    }
                }
                if (targetLazyIndex != null) {
                    var currentSnap = anchorRegistry.resolveAnchor(
                        source = session.source,
                        sourceInstanceId = session.sourceInstanceId,
                        identity = photo.identity,
                        entryId = photo.entryId,
                    )
                    if (currentSnap == null) {
                        scrollListToTargetIfNeeded(targetListState, targetLazyIndex)
                        withFrameNanos {}
                        withFrameNanos {}
                        currentSnap = anchorRegistry.resolveAnchor(
                            source = session.source,
                            sourceInstanceId = session.sourceInstanceId,
                            identity = photo.identity,
                            entryId = photo.entryId,
                        )
                    }
                    // 超长手记卡片或详情页已挂载但具体某张缩略图被顶部栏/底部 Dock 裁剪：按真实像素差滚入完整无遮挡视口
                    if (currentSnap != null && currentSnap.visibleRatio < 0.92f) {
                        val deltaY = (currentSnap.screenTop + currentSnap.height / 2f) - currentSnap.desiredCenterScreenY
                        if (deltaY.isFinite() && abs(deltaY) > 12f) {
                            targetListState.scrollBy(deltaY)
                            withFrameNanos {}
                            withFrameNanos {}
                        }
                    }
                }
            }
            return anchorRegistry.resolveAnchor(
                source = session.source,
                sourceInstanceId = session.sourceInstanceId,
                identity = photo.identity,
                entryId = photo.entryId,
            )
        }

        DiaryPhotoViewerDialog(
            session = session,
            photoStore = container.photoStore,
            anchorRegistry = anchorRegistry,
            authorLabelForEntry = { entryId ->
                val e = entriesById[entryId]?.first
                if (e != null) {
                    FamilyRole.resolveDisplayName(
                        member = e.authorMemberSyncId?.let(membersBySyncId::get),
                        snapshotLabel = e.authorLabelSnapshot,
                    )
                } else ""
            },
            commentCountForEntry = { entryId, entrySyncId ->
                val sid = entrySyncId.ifBlank { entriesById[entryId]?.first?.syncId.orEmpty() }
                if (sid.isNotBlank()) commentsByDiarySyncId[sid].orEmpty().size else 0
            },
            onSettledPageChanged = { settledIndex ->
                ensureSourceTargetMounted(settledIndex)
            },
            onPrepareCloseAnchor = { closingIndex ->
                ensureSourceTargetMounted(closingIndex)
            },
            onOpenComments = { entryId, focusInput ->
                anchorRegistry.clearHiddenTarget()
                if (detailEntryId == entryId) {
                    viewerSession = null
                    detailFocusCommentInput = focusInput
                } else if (entriesById.containsKey(entryId)) {
                    viewerSession = null
                    openDetailSheet(entryId, focusComment = focusInput)
                }
            },
            onDismiss = { dismissedIndex, didMorphToAnchor ->
                anchorRegistry.clearHiddenTarget()
                viewerSession = null
                when (session.source) {
                    ViewerSource.WALL -> {
                        val target = DiaryGalleryHelper.resolveWallReturnTarget(
                            layout = wallLayout,
                            snapshotGallery = session.photos,
                            dismissedIndex = dismissedIndex,
                        )
                        if (target != null) {
                            if (didMorphToAnchor) {
                                highlightedPhoto = target.highlightIdentity
                            } else {
                                scope.launch {
                                    scrollListToTargetIfNeeded(wallListState, target.rowIndex)
                                    highlightedPhoto = target.highlightIdentity
                                }
                            }
                        }
                    }

                    ViewerSource.DIARY_CARD -> {
                        val photo = session.photos.getOrNull(dismissedIndex)
                        if (photo != null) {
                            val target = DiaryGalleryHelper.resolveTimelineTarget(
                                layout = diaryTimelineLayout,
                                entries = displayedDiaryEntries,
                                entryId = photo.entryId,
                                entrySyncId = photo.entrySyncId,
                            )
                            if (target != null) {
                                if (didMorphToAnchor) {
                                    highlightedEntryId = target.entryId
                                } else {
                                    val headerOffset = if (showMemoriesCard) 1 else 0
                                    scope.launch {
                                        scrollListToTargetIfNeeded(diaryListState, target.rowIndex + headerOffset)
                                        highlightedEntryId = target.entryId
                                    }
                                }
                            }
                        }
                    }

                    ViewerSource.MILESTONE_CARD -> {
                        val photo = session.photos.getOrNull(dismissedIndex)
                        if (photo != null) {
                            val target = DiaryGalleryHelper.resolveTimelineTarget(
                                layout = milestoneTimelineLayout,
                                entries = displayedMilestoneEntries,
                                entryId = photo.entryId,
                                entrySyncId = photo.entrySyncId,
                            )
                            if (target != null) {
                                if (didMorphToAnchor) {
                                    highlightedEntryId = target.entryId
                                } else {
                                    val headerOffset = if (searchQuery.isBlank()) 1 else 0
                                    scope.launch {
                                        scrollListToTargetIfNeeded(milestoneListState, target.rowIndex + headerOffset)
                                        highlightedEntryId = target.entryId
                                    }
                                }
                            }
                        }
                    }

                    ViewerSource.DETAIL_SHEET -> Unit
                }
            },
            onJumpToEntry = if (session.source == ViewerSource.WALL) {
                { entryId, entrySyncId ->
                    anchorRegistry.clearHiddenTarget()
                    viewerSession = null
                    searchQuery = ""
                    searchOpen = false
                    pendingDiaryJump = DiaryJumpTarget(entryId = entryId, entrySyncId = entrySyncId)
                    scope.launch { pagerState.animateScrollToPage(0) }
                }
            } else {
                null
            },
        )
    }

    detailEntryId?.let { targetId ->
        val livePair = entries.firstOrNull { it.first.id == targetId }
        if (livePair == null) {
            LaunchedEffect(targetId) { detailEntryId = null }
        } else {
            val (entry, photos) = livePair
            val entryVideos = if (entry.syncId.isNotBlank()) videosByDiarySyncId[entry.syncId].orEmpty() else emptyList()
            val entryGallery = remember(entry, photos, entryVideos, child.birthDay) {
                DiaryGalleryHelper.buildEntryGallery(entry, photos, child.birthDay, videos = entryVideos)
            }
            val entryComments = if (entry.syncId.isNotBlank()) commentsByDiarySyncId[entry.syncId].orEmpty() else emptyList()
            DiaryDetailAndCommentSheet(
                child = child,
                entry = entry,
                galleryItems = entryGallery,
                comments = entryComments,
                familyMembers = familyMembers,
                membersBySyncId = membersBySyncId,
                activeMember = activeMember,
                focusCommentInput = detailFocusCommentInput,
                photoStore = container.photoStore,
                anchorRegistry = anchorRegistry,
                detailInstanceId = detailSheetInstanceId,
                listState = detailListState,
                onDismiss = {
                    detailEntryId = null
                    detailFocusCommentInput = false
                },
                onEditDiary = {
                    detailEntryId = null
                    detailFocusCommentInput = false
                    editing = entry to photos
                    showEditor = true
                },
                onPhotoClick = { idx ->
                    if (entryGallery.isNotEmpty() && viewerSession == null) {
                        val safeIdx = idx.coerceIn(0, entryGallery.lastIndex)
                        val clicked = entryGallery[safeIdx]
                        val openingAnchor = anchorRegistry.resolveAnchor(
                            source = ViewerSource.DETAIL_SHEET,
                            sourceInstanceId = detailSheetInstanceId,
                            identity = clicked.identity,
                            entryId = clicked.entryId,
                        )
                        viewerSession = PhotoViewerSession(
                            photos = entryGallery,
                            initialIndex = safeIdx,
                            source = ViewerSource.DETAIL_SHEET,
                            sourceInstanceId = detailSheetInstanceId,
                            openingAnchor = openingAnchor,
                        )
                    }
                },
                onAddComment = { body, replyToSyncId, authorOverrideSyncId ->
                    container.repo.addDiaryComment(
                        childId = child.id,
                        diaryId = entry.id,
                        rawBody = body,
                        replyToSyncId = replyToSyncId,
                        authorSyncIdOverride = authorOverrideSyncId,
                    )
                },
                onEditComment = { commentSyncId, newBody ->
                    container.repo.editDiaryComment(commentSyncId, newBody)
                },
                onDeleteComment = { commentSyncId ->
                    container.repo.deleteDiaryComment(commentSyncId)
                },
                onSelectExistingIdentity = { member ->
                    container.repo.selectLocalMember(member.syncId)
                    member
                },
                onSelectPresetIdentity = { role ->
                    container.repo.selectOrEnsureRole(role)
                },
                onCreateCustomIdentity = { role, customName ->
                    container.repo.selectOrEnsureRole(role, customName)
                },
            )
        }
    }

    if (showIdentityPicker) {
        FamilyIdentityPickerSheet(
            members = familyMembers,
            activeMemberSyncId = activeMember?.syncId,
            photoStore = container.photoStore,
            onSelectExisting = { member ->
                container.repo.selectLocalMember(member.syncId)
                showIdentityPicker = false
            },
            onSelectPresetRole = { role ->
                showIdentityPicker = false
                scope.launch { container.repo.selectOrEnsureRole(role) }
            },
            onCreateCustomRole = { role, customName ->
                showIdentityPicker = false
                scope.launch { container.repo.selectOrEnsureRole(role, customName) }
            },
            onClearIdentity = if (activeMember != null) {
                {
                    container.repo.selectLocalMember(null)
                    showIdentityPicker = false
                }
            } else null,
            onDismiss = { showIdentityPicker = false },
        )
    }
}

private suspend fun scrollListToTargetIfNeeded(
    listState: LazyListState,
    targetIndex: Int,
) {
    val totalCount = listState.layoutInfo.totalItemsCount
    if (totalCount > 0 && targetIndex !in 0 until totalCount) return
    val visible = listState.layoutInfo.visibleItemsInfo
    val viewportStart = listState.layoutInfo.viewportStartOffset
    val viewportEnd = listState.layoutInfo.viewportEndOffset
    val viewportHeight = (viewportEnd - viewportStart).coerceAtLeast(0)
    val existing = visible.firstOrNull { it.index == targetIndex }
    val alreadyVisible = existing != null && (
        // 普通高度行/卡片：完整在视口内则保留原偏移
        (existing.offset >= viewportStart && (existing.offset + existing.size) <= viewportEnd) ||
            // 超高卡片（高度超过视口，如长图文日记）：当前已经在视口内阅读则不回弹到顶部
            (existing.size > viewportHeight && existing.offset < viewportEnd && (existing.offset + existing.size) > viewportStart)
        )
    if (!alreadyVisible) {
        // 直接定位到目标行本身，确保横屏或短视口下也不会把目标行顶出屏幕
        listState.scrollToItem(index = targetIndex, scrollOffset = 0)
    }
}


@Composable
private fun EditorialDiaryTabs(
    tabs: List<Pair<String, Int>>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    pagerProgress: (() -> Float)? = null,
) {
    if (tabs.isEmpty()) return
    val count = tabs.size
    val cs = MaterialTheme.colorScheme
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current
    val fontScale = LocalConfiguration.current.fontScale
    val animatedIndex by animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "editorial_tab_indicator",
    )
    var trackWidthPx by remember { mutableIntStateOf(0) }
    val scrollState = rememberScrollState()

    Column(modifier = modifier.fillMaxWidth()) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val scaleFactor = fontScale.coerceIn(1f, 1.6f)
            val minTabWidthDp = (92f * scaleFactor).dp
            val narrowScrollable = maxWidth < minTabWidthDp * count
            val fixedSlotDp = (108f * scaleFactor).dp
            val viewportWidthPx = with(density) { maxWidth.toPx() }
            val fixedSlotPx = with(density) { fixedSlotDp.toPx() }

            LaunchedEffect(selectedIndex, narrowScrollable, fixedSlotPx, viewportWidthPx) {
                if (narrowScrollable && fixedSlotPx > 0f && viewportWidthPx > 0f) {
                    val targetCenterPx = (selectedIndex + 0.5f) * fixedSlotPx
                    val desiredScroll = (targetCenterPx - viewportWidthPx / 2f)
                        .toInt()
                        .coerceIn(0, scrollState.maxValue)
                    scrollState.animateScrollTo(desiredScroll)
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (narrowScrollable) Modifier.horizontalScroll(scrollState) else Modifier)
                    .onSizeChanged { trackWidthPx = it.width }
                    .selectableGroup(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = if (narrowScrollable) Modifier else Modifier.fillMaxWidth(),
                ) {
                    tabs.forEachIndexed { idx, (label, badgeCount) ->
                        val selected = idx == selectedIndex
                        val titleColor by animateColorAsState(
                            targetValue = if (selected) cs.onBackground else cs.onSurfaceVariant,
                            label = "editorial_tab_color_$idx",
                        )
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = (if (narrowScrollable) Modifier.width(fixedSlotDp) else Modifier.weight(1f))
                                .heightIn(min = 42.dp)
                                .selectable(
                                    selected = selected,
                                    role = Role.Tab,
                                    onClick = { onSelect(idx) },
                                )
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontSize = 14.sp,
                                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                                    ),
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = titleColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (badgeCount > 0) {
                                    Text(
                                        text = badgeCount.toString(),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 11.sp,
                                            fontFeatureSettings = "tnum",
                                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                                        ),
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (selected) cs.primary else cs.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }

                val slotWidthPx = when {
                    narrowScrollable -> fixedSlotPx
                    count > 0 && trackWidthPx > 0 -> trackWidthPx.toFloat() / count
                    else -> 0f
                }
                if (slotWidthPx > 0f) {
                    val slotWidthDp = with(density) { slotWidthPx.toDp() }
                    val indicatorWidthDp = (slotWidthDp * 0.38f).coerceIn(24.dp, 46.dp)
                    Box(
                        contentAlignment = Alignment.BottomCenter,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .width(slotWidthDp)
                            .height(3.dp)
                            .graphicsLayer {
                                val rawPos = pagerProgress?.invoke() ?: animatedIndex
                                val clamped = rawPos.coerceIn(0f, (count - 1).toFloat())
                                val direction = if (isRtl) -1f else 1f
                                translationX = direction * clamped * slotWidthPx
                            },
                    ) {
                        Box(
                            modifier = Modifier
                                .width(indicatorWidthDp)
                                .height(2.5.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(cs.primary),
                        )
                    }
                }
            }
        }
        HorizontalDivider(
            thickness = 0.6.dp,
            color = cs.outlineVariant.copy(alpha = 0.48f),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StickyTimelineDateBar(
    sticky: StickyTimelineDate,
    childBirthDay: Long,
    todayYear: Int,
    enabled: Boolean,
    onJumpToDayStart: () -> Unit,
    onBottomWindowYChanged: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val sem = AppTheme.colors
    val primaryColor = cs.primary
    val bgColor = cs.background
    val (weekdayLabel, ageLabel) = remember(sticky.date, childBirthDay) {
        DiaryGalleryHelper.formatEditorDateHeader(sticky.date, childBirthDay)
    }
    val dateText = if (sticky.date.year != todayYear) {
        "${sticky.date.year}年${sticky.date.monthValue}月${sticky.date.dayOfMonth}日"
    } else {
        "${sticky.date.monthValue}月${sticky.date.dayOfMonth}日"
    }
    val accessibleDesc = buildString {
        append(dateText).append("，").append(weekdayLabel).append("，").append(ageLabel)
        if (sticky.dayEntryCount > 1) append("，当天共").append(sticky.dayEntryCount).append("篇")
        append("，点击回到当天第一条")
    }

    DisposableEffect(Unit) {
        onDispose { onBottomWindowYChanged(0f) }
    }

    Surface(
        onClick = onJumpToDayStart,
        enabled = enabled,
        color = cs.background.copy(alpha = if (sem.isDark) 0.94f else 0.95f),
        shadowElevation = if (sem.isDark) 3.dp else 1.5.dp,
        modifier = modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords ->
                if (coords.isAttached) {
                    onBottomWindowYChanged(coords.boundsInWindow().bottom)
                }
            }
            .semantics(mergeDescendants = true) {
                contentDescription = accessibleDesc
            },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 38.dp)
                    .padding(horizontal = 16.dp, vertical = 7.dp),
            ) {
                // 节点水平中线与下方时间轴 1.5dp 轨线（x = 7.dp）严格垂直对齐
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .drawBehind {
                            val center = Offset(size.width / 2f, size.height / 2f)
                            if (sticky.dayHasMilestone) {
                                drawCircle(
                                    color = primaryColor.copy(alpha = if (sem.isDark) 0.24f else 0.16f),
                                    radius = 7.dp.toPx(),
                                    center = center,
                                )
                                drawCircle(
                                    color = primaryColor,
                                    radius = 4.2.dp.toPx(),
                                    center = center,
                                )
                            } else {
                                drawCircle(
                                    color = bgColor,
                                    radius = 3.8.dp.toPx(),
                                    center = center,
                                )
                                drawCircle(
                                    color = primaryColor.copy(alpha = 0.82f),
                                    radius = 3.8.dp.toPx(),
                                    center = center,
                                    style = Stroke(width = 2.dp.toPx()),
                                )
                            }
                        },
                )
                Spacer(Modifier.width(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = dateText,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 14.sp,
                            lineHeight = 18.sp,
                            fontFeatureSettings = "tnum",
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                        ),
                        fontWeight = FontWeight.Bold,
                        color = cs.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.alignByBaseline(),
                    )
                    Text(
                        text = "$weekdayLabel · $ageLabel",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                        ),
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.alignByBaseline(),
                    )
                }
                if (sticky.dayEntryCount > 1) {
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = sem.brandContainer,
                    ) {
                        Text(
                            text = "当天 ${sticky.dayEntryCount} 篇",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontFeatureSettings = "tnum",
                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = sem.brandText,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
            HorizontalDivider(
                thickness = 0.6.dp,
                color = cs.outlineVariant.copy(alpha = 0.50f),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiaryMonthChapterHeader(
    chapter: DiaryTimelineRow.MonthChapter,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val countSummary = if (chapter.mediaCount > 0) {
        "${chapter.entryCount}篇 · ${chapter.mediaCount}张"
    } else {
        "${chapter.entryCount}篇"
    }
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
        modifier = modifier
            .fillMaxWidth()
            .padding(
                top = if (chapter.isFirstChapter) 8.dp else 24.dp,
                bottom = 12.dp,
            )
            .semantics(mergeDescendants = true) { heading() },
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.weight(1f, fill = false),
        ) {
            Text(
                text = chapter.ageChapterLabel,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 22.sp,
                    lineHeight = 26.sp,
                    letterSpacing = (-0.3).sp,
                    fontFeatureSettings = "tnum",
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                ),
                fontWeight = FontWeight.ExtraBold,
                color = cs.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alignByBaseline(),
            )
            Text(
                text = chapter.yearMonthLabel,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 13.sp,
                    fontFeatureSettings = "tnum",
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                ),
                fontWeight = FontWeight.Medium,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alignByBaseline(),
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = countSummary,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.5.sp,
                fontFeatureSettings = "tnum",
                platformStyle = PlatformTextStyle(includeFontPadding = false),
            ),
            color = cs.onSurfaceVariant.copy(alpha = 0.84f),
            maxLines = 1,
            softWrap = false,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiaryTimelineEntryRow(
    child: Child,
    item: DiaryTimelineRow.EntryItem,
    galleryItems: List<DiaryGalleryPhoto>,
    comments: List<DiaryComment>,
    membersBySyncId: Map<String, FamilyMember>,
    searchQuery: String,
    photoStore: PhotoStore,
    isHighlighted: Boolean,
    onClick: () -> Unit,
    onCommentClick: () -> Unit,
    onEdit: () -> Unit,
    onPhotoClick: (Int) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    anchorRegistry: MediaAnchorRegistry? = null,
    anchorSource: ViewerSource = ViewerSource.DIARY_CARD,
) {
    val entry = item.entry
    val entryDate = item.dayDate
    val (weekdayLabel, entryAgeLabel) = remember(entryDate, child.birthDay) {
        DiaryGalleryHelper.formatEditorDateHeader(entryDate, child.birthDay)
    }
    val authorMember = entry.authorMemberSyncId?.let(membersBySyncId::get)
    val authorName = FamilyRole.resolveDisplayName(authorMember, entry.authorLabelSnapshot)
    var menuExpanded by remember { mutableStateOf(false) }
    var headerRowHeightPx by remember { mutableFloatStateOf(0f) }
    val isMilestone = !entry.milestone.isNullOrBlank()
    val highlightProgress by animateFloatAsState(
        targetValue = if (isHighlighted) 1f else 0f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "card_highlight_progress",
    )
    val entryTimeSeconds = remember(entry.time) { Formatters.timeWithSeconds(entry.time) }
    val cs = MaterialTheme.colorScheme
    val sem = AppTheme.colors
    val railColor = cs.outlineVariant.copy(alpha = if (sem.isDark) 0.52f else 0.72f)
    val primaryColor = cs.primary
    val bgColor = cs.background
    val subDotColor = cs.outlineVariant.copy(alpha = if (sem.isDark) 0.90f else 1.0f)

    val bottomGap = when {
        item.isLastInMonth -> 10.dp
        item.isLastInDay -> 18.dp
        else -> 12.dp
    }

    // 极细 1.5dp 连续时间轴由 drawBehind 直接绘制，支持 RTL 镜像、零双重测量开销、同日/同月间无断点
    Box(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                val railInset = 7.dp.toPx()
                val railX = if (layoutDirection == LayoutDirection.Rtl) size.width - railInset else railInset
                val railStroke = 1.5.dp.toPx()
                val tailFadePad = 4.dp.toPx()
                if (item.isFirstInDay) {
                    val nodeY = 10.dp.toPx()
                    val nodeRadius = if (item.dayHasMilestone) 4.4.dp.toPx() else 3.8.dp.toPx()
                    val gapPx = 2.dp.toPx()

                    if (!item.isFirstInMonth) {
                        val upperEndY = (nodeY - nodeRadius - gapPx).coerceAtLeast(0f)
                        if (upperEndY > 0f) {
                            drawLine(
                                color = railColor,
                                start = Offset(railX, 0f),
                                end = Offset(railX, upperEndY),
                                strokeWidth = railStroke,
                            )
                        }
                    }

                    val lowerStartY = nodeY + nodeRadius + gapPx
                    if (size.height > lowerStartY) {
                        if (item.isLastInMonth) {
                            val fadeEndY = (size.height - tailFadePad).coerceAtLeast(lowerStartY + 1f)
                            drawLine(
                                brush = Brush.verticalGradient(
                                    colors = listOf(railColor, Color.Transparent),
                                    startY = lowerStartY,
                                    endY = fadeEndY,
                                ),
                                start = Offset(railX, lowerStartY),
                                end = Offset(railX, fadeEndY),
                                strokeWidth = railStroke,
                                cap = StrokeCap.Round,
                            )
                        } else {
                            drawLine(
                                color = railColor,
                                start = Offset(railX, lowerStartY),
                                end = Offset(railX, size.height),
                                strokeWidth = railStroke,
                            )
                        }
                    }

                    if (item.dayHasMilestone) {
                        drawCircle(
                            color = primaryColor.copy(alpha = if (sem.isDark) 0.24f else 0.16f),
                            radius = 8.dp.toPx(),
                            center = Offset(railX, nodeY),
                        )
                        drawCircle(
                            color = primaryColor,
                            radius = nodeRadius,
                            center = Offset(railX, nodeY),
                        )
                    } else {
                        drawCircle(
                            color = bgColor,
                            radius = nodeRadius,
                            center = Offset(railX, nodeY),
                        )
                        drawCircle(
                            color = primaryColor.copy(alpha = 0.78f),
                            radius = nodeRadius,
                            center = Offset(railX, nodeY),
                            style = Stroke(width = 2.dp.toPx()),
                        )
                    }
                } else {
                    val subNodeY = 13.dp.toPx() + if (headerRowHeightPx > 0f) headerRowHeightPx / 2f else 15.dp.toPx()
                    if (item.isLastInMonth) {
                        drawLine(
                            color = railColor,
                            start = Offset(railX, 0f),
                            end = Offset(railX, subNodeY),
                            strokeWidth = railStroke,
                        )
                        val fadeEndY = (size.height - tailFadePad).coerceAtLeast(subNodeY + 1f)
                        if (fadeEndY > subNodeY) {
                            drawLine(
                                brush = Brush.verticalGradient(
                                    colors = listOf(railColor, Color.Transparent),
                                    startY = subNodeY,
                                    endY = fadeEndY,
                                ),
                                start = Offset(railX, subNodeY),
                                end = Offset(railX, fadeEndY),
                                strokeWidth = railStroke,
                                cap = StrokeCap.Round,
                            )
                        }
                    } else {
                        drawLine(
                            color = railColor,
                            start = Offset(railX, 0f),
                            end = Offset(railX, size.height),
                            strokeWidth = railStroke,
                        )
                    }
                    // 同日次条轻量微节点（与卡片顶部信息行中线对齐）
                    drawCircle(
                        color = bgColor,
                        radius = 4.5.dp.toPx(),
                        center = Offset(railX, subNodeY),
                    )
                    drawCircle(
                        color = if (isMilestone) primaryColor else subDotColor,
                        radius = 2.6.dp.toPx(),
                        center = Offset(railX, subNodeY),
                    )
                }
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, bottom = bottomGap),
        ) {
            // 同日仅在第一条展示横排日期头（去掉卡片内左侧灰框日期块，把宽幅留给卡片和照片）
            if (item.isFirstInDay) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                ) {
                    Text(
                        text = "${entryDate.monthValue}月${entryDate.dayOfMonth}日",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            fontFeatureSettings = "tnum",
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                        ),
                        fontWeight = FontWeight.Bold,
                        color = cs.onBackground,
                        maxLines = 1,
                        modifier = Modifier.alignByBaseline(),
                    )
                    Text(
                        text = "$weekdayLabel · $entryAgeLabel",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                        ),
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.alignByBaseline(),
                    )
                }
            }

            // 精致纸感卡片与时间线融合：普通手记保留温柔纸感悬浮卡，里程碑叠主题微晕高光；回跳高亮平滑插值且零重排
            val cardShape = RoundedCornerShape(18.dp)
            val baseBorderColor = if (isMilestone) {
                cs.primary.copy(alpha = if (sem.isDark) 0.30f else 0.22f)
            } else {
                cs.outlineVariant.copy(alpha = if (sem.isDark) 0.52f else 0.58f)
            }
            val cardBorderColor = lerp(baseBorderColor, cs.primary, highlightProgress)
            val cardBorderWidth = (0.85f + (1.5f - 0.85f) * highlightProgress).dp
            val highlightWashMaxAlpha = if (sem.isDark) 0.22f else 0.16f
            val highlightWashColor = cs.primaryContainer
            KeepsakeSurfaceCard(
                onClick = onClick,
                shape = cardShape,
                borderColor = cardBorderColor,
                borderWidth = cardBorderWidth,
                accentWash = if (isMilestone) sem.brandContainer else null,
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            if (highlightProgress > 0.001f) {
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        colors = listOf(
                                            highlightWashColor.copy(alpha = highlightProgress * highlightWashMaxAlpha),
                                            Color.Transparent,
                                        ),
                                        endY = 180f,
                                    ),
                                )
                            }
                        }
                        .padding(13.dp),
                ) {
                    if (isMilestone) {
                        // 里程碑顶部：印章徽章 + 精确时分秒 + 更多菜单
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .onSizeChanged { headerRowHeightPx = it.height.toFloat() },
                        ) {
                            DiaryMilestoneBadge(
                                text = entry.milestone.orEmpty(),
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Spacer(Modifier.width(8.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = entryTimeSeconds,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFeatureSettings = "tnum",
                                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                                    ),
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                DiaryEntryMoreMenu(
                                    expanded = menuExpanded,
                                    onExpandedChange = { menuExpanded = it },
                                    onEdit = onEdit,
                                    onDelete = onDelete,
                                )
                            }
                        }
                    } else {
                        // 普通手记顶部：发布人小头像 + 姓名 | 精确 HH:mm:ss + 更多菜单
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .onSizeChanged { headerRowHeightPx = it.height.toFloat() },
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f, fill = false),
                            ) {
                                if (authorName.isNotBlank()) {
                                    FamilyMemberAvatar(
                                        member = authorMember,
                                        fallbackLabel = authorName,
                                        photoStore = photoStore,
                                        size = 20.dp,
                                        decorative = true,
                                    )
                                    Text(
                                        text = authorName,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontSize = 12.5.sp,
                                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                                        ),
                                        fontWeight = FontWeight.Medium,
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = entryTimeSeconds,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFeatureSettings = "tnum",
                                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                                    ),
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                DiaryEntryMoreMenu(
                                    expanded = menuExpanded,
                                    onExpandedChange = { menuExpanded = it },
                                    onEdit = onEdit,
                                    onDelete = onDelete,
                                )
                            }
                        }
                    }

                    // 宽幅自适应杂志拼图（与卡片 18dp 外圆角同心呼应）
                    if (galleryItems.isNotEmpty()) {
                        DiaryMediaGrid(
                            items = galleryItems,
                            photoStore = photoStore,
                            onMediaClick = onPhotoClick,
                            outerCornerRadius = 14.dp,
                            anchorRegistry = anchorRegistry,
                            anchorSource = anchorSource,
                            sourceInstanceId = 0L,
                        )
                    }

                    DiaryEditorialCopy(
                        title = entry.title,
                        content = entry.content,
                    )

                    DiaryEntryFooter(
                        authorMember = authorMember,
                        authorName = authorName,
                        showAuthor = isMilestone && authorName.isNotBlank(),
                        comments = comments,
                        membersBySyncId = membersBySyncId,
                        searchQuery = searchQuery,
                        photoStore = photoStore,
                        onCommentClick = onCommentClick,
                    )
                }
            }
        }
    }
}

@Composable
private fun DiaryEntryMoreMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Box {
        IconButton(
            onClick = { onExpandedChange(true) },
            modifier = Modifier.size(30.dp),
        ) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = "更多操作",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                modifier = Modifier.size(16.dp),
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
        ) {
            DropdownMenuItem(
                text = { Text("编辑日记") },
                onClick = {
                    onExpandedChange(false)
                    onEdit()
                },
            )
            DropdownMenuItem(
                text = { Text("删除日记", color = MaterialTheme.colorScheme.error) },
                onClick = {
                    onExpandedChange(false)
                    onDelete()
                },
            )
        }
    }
}

@Composable
private fun DiaryEditorialCopy(
    title: String,
    content: String,
    modifier: Modifier = Modifier,
) {
    if (title.isBlank() && content.isBlank()) return
    val cs = MaterialTheme.colorScheme
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        if (title.isNotBlank()) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 15.5.sp,
                    lineHeight = 22.sp,
                ),
                fontWeight = FontWeight.Bold,
                color = cs.onBackground,
            )
        }
        if (content.isNotBlank()) {
            Text(
                text = content,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    lineHeight = 21.5.sp,
                ),
                color = cs.onSurface.copy(alpha = 0.82f),
            )
        }
    }
}

@Composable
private fun DiaryEntryFooter(
    authorMember: FamilyMember?,
    authorName: String,
    showAuthor: Boolean,
    comments: List<DiaryComment>,
    membersBySyncId: Map<String, FamilyMember>,
    searchQuery: String,
    photoStore: PhotoStore,
    onCommentClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val commentPillTextStyle = MaterialTheme.typography.labelMedium.copy(
        fontSize = 11.5.sp,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.Both,
        ),
    )

    if (comments.isEmpty()) {
        Row(
            horizontalArrangement = if (showAuthor) Arrangement.SpaceBetween else Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
            modifier = modifier.fillMaxWidth(),
        ) {
            if (showAuthor) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    FamilyMemberAvatar(
                        member = authorMember,
                        fallbackLabel = authorName,
                        photoStore = photoStore,
                        size = 18.dp,
                        decorative = true,
                    )
                    Text(
                        text = authorName,
                        style = MaterialTheme.typography.labelSmall.copy(
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                        ),
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
            }
            Surface(
                onClick = onCommentClick,
                shape = RoundedCornerShape(999.dp),
                color = cs.surfaceContainerLow.copy(alpha = 0.82f),
                modifier = Modifier
                    .heightIn(min = 30.dp)
                    .semantics { contentDescription = "查看或发表评论" },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Icon(
                        imageVector = JournalIcons.CommentBubble,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = "评论",
                        style = commentPillTextStyle,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    } else {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = modifier.fillMaxWidth(),
        ) {
            if (showAuthor) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FamilyMemberAvatar(
                        member = authorMember,
                        fallbackLabel = authorName,
                        photoStore = photoStore,
                        size = 18.dp,
                        decorative = true,
                    )
                    Text(
                        text = authorName,
                        style = MaterialTheme.typography.labelSmall.copy(
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                        ),
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            val commentsById = remember(comments) { comments.associateBy { it.syncId } }
            val previewComments = remember(comments, searchQuery, membersBySyncId) {
                val trimmed = searchQuery.trim().lowercase()
                if (trimmed.isEmpty()) {
                    comments.takeLast(2)
                } else {
                    val tokens = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
                    val matched = comments.firstOrNull { c ->
                        val cName = FamilyRole.resolveDisplayName(c.authorMemberSyncId?.let(membersBySyncId::get), c.authorLabelSnapshot).lowercase()
                        val hay = "$cName ${c.body.lowercase()}"
                        tokens.any { it in hay }
                    }
                    if (matched != null && matched !in comments.takeLast(2)) {
                        listOf(matched, comments.last())
                    } else {
                        comments.takeLast(2)
                    }
                }
            }
            val density = LocalDensity.current
            val avatarSize = 18.dp
            val avatarPx = with(density) { avatarSize.toPx() }
            Surface(
                onClick = onCommentClick,
                shape = RoundedCornerShape(12.dp),
                color = cs.surfaceContainerLow.copy(alpha = 0.80f),
                border = BorderStroke(0.5.dp, cs.outlineVariant.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    previewComments.forEach { c ->
                        val cMember = c.authorMemberSyncId?.let(membersBySyncId::get)
                        val cAuthor = FamilyRole.resolveDisplayName(cMember, c.authorLabelSnapshot).ifBlank { "家人" }
                        val parentComment = c.replyToSyncId?.let(commentsById::get)
                        val replyMember = parentComment?.authorMemberSyncId?.let(membersBySyncId::get)
                        val replyAuthor = parentComment?.let {
                            FamilyRole.resolveDisplayName(replyMember, it.authorLabelSnapshot).ifBlank { "家人" }
                        }
                        val isReply = c.replyToSyncId != null
                        var avatarTopDp by remember(c.syncId) { mutableStateOf(0.dp) }
                        val replyColor = cs.primary
                        val mutedReplyColor = cs.onSurfaceVariant
                        val bodyColor = cs.onSurface.copy(alpha = 0.88f)
                        val formattedComment = remember(isReply, parentComment?.syncId, replyAuthor, c.body, replyColor, mutedReplyColor, bodyColor) {
                            buildAnnotatedString {
                                if (isReply) {
                                    if (parentComment != null) {
                                        withStyle(SpanStyle(color = replyColor, fontWeight = FontWeight.Medium)) {
                                            append("回复 ")
                                        }
                                        appendInlineContent("reply_avatar", "[${replyAuthor ?: "家人"}]")
                                        append(" ")
                                    } else {
                                        withStyle(SpanStyle(color = mutedReplyColor, fontWeight = FontWeight.Medium)) {
                                            append("回复 原评论已删除：")
                                        }
                                    }
                                }
                                withStyle(SpanStyle(color = bodyColor)) {
                                    append(c.body)
                                }
                            }
                        }
                        val replyInlineContent = remember(replyMember, replyAuthor, photoStore) {
                            if (parentComment != null) {
                                mapOf(
                                    "reply_avatar" to InlineTextContent(
                                        placeholder = Placeholder(
                                            width = 16.sp,
                                            height = 16.sp,
                                            placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
                                        ),
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.fillMaxSize(),
                                        ) {
                                            FamilyMemberAvatar(
                                                member = replyMember,
                                                fallbackLabel = replyAuthor.orEmpty(),
                                                photoStore = photoStore,
                                                size = 16.dp,
                                                decorative = true,
                                            )
                                        }
                                    },
                                )
                            } else {
                                emptyMap()
                            }
                        }
                        val accessibleCommentText = if (isReply) {
                            "$cAuthor 回复 ${replyAuthor ?: "原评论已删除"}：${c.body}"
                        } else {
                            "$cAuthor：${c.body}"
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics(mergeDescendants = true) {
                                    contentDescription = accessibleCommentText
                                },
                        ) {
                            FamilyMemberAvatar(
                                member = cMember,
                                fallbackLabel = cAuthor,
                                photoStore = photoStore,
                                size = avatarSize,
                                decorative = true,
                                modifier = Modifier.padding(top = avatarTopDp),
                            )
                            Text(
                                text = formattedComment,
                                inlineContent = replyInlineContent,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 12.5.sp,
                                    lineHeight = 19.sp,
                                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                                    lineHeightStyle = LineHeightStyle(
                                        alignment = LineHeightStyle.Alignment.Center,
                                        trim = LineHeightStyle.Trim.None,
                                    ),
                                ),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                onTextLayout = { layout ->
                                    if (layout.lineCount > 0) {
                                        val lineCenterPx = (layout.getLineTop(0) + layout.getLineBottom(0)) / 2f
                                        val topPx = (lineCenterPx - avatarPx / 2f).coerceAtLeast(0f)
                                        avatarTopDp = with(density) { topPx.toDp() }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 25.dp, top = 1.dp),
                    ) {
                        Text(
                            text = "共 ${comments.size} 条评论",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "写评论",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                                ),
                                color = cs.primary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                            Icon(
                                imageVector = JournalIcons.ChevronRight,
                                contentDescription = null,
                                tint = cs.primary,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DiaryMediaTile(
    item: DiaryGalleryPhoto,
    photoStore: PhotoStore,
    decodeWidth: Int,
    decodeHeight: Int,
    modifier: Modifier,
    onClick: () -> Unit,
    overflowCount: Int = 0,
    compactOverlay: Boolean = false,
) {
    val ctx = LocalContext.current
    val mediaFile = remember(item.path) { photoStore.fileOfOrNull(item.path) }
    Box(
        modifier = modifier.clickable(onClick = onClick),
    ) {
        if (mediaFile != null) {
            AsyncImage(
                model = remember(mediaFile, decodeWidth, decodeHeight) {
                    ImageRequest.Builder(ctx)
                        .data(mediaFile)
                        .size(decodeWidth, decodeHeight)
                        .build()
                },
                contentDescription = if (item.isVideo) "日记视频" else "日记照片",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF1F242D)),
            )
        }
        if (item.isVideo && overflowCount <= 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(if (compactOverlay) 30.dp else 40.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.50f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "播放视频",
                    tint = Color.White,
                    modifier = Modifier.size(if (compactOverlay) 18.dp else 24.dp),
                )
            }
            val sec = (item.durationMs / 1000L).coerceAtLeast(1L)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(if (compactOverlay) 4.dp else 6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = if (compactOverlay) 5.dp else 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "%d:%02d".format(sec / 60L, sec % 60L),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = if (compactOverlay) 10.sp else 11.sp,
                        fontFeatureSettings = "tnum",
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                    color = Color.White,
                    maxLines = 1,
                )
            }
        }
        if (overflowCount > 0) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.52f)),
            ) {
                Text(
                    text = "+$overflowCount",
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
        }
    }
}

/**
 * 杂志画册自适应媒体拼图：
 * 1~9+ 张全部拼成无空洞的完整画册构图（3 张为「左大图 + 右双叠图」，5/7/8/9+ 均无孤格），
 * 每格裁剪圆角与 MediaAnchorRegistry 上报圆角严格一致，确保全屏飞入/飞回零折角跳变。
 */
@Composable
internal fun DiaryMediaGrid(
    items: List<DiaryGalleryPhoto>,
    photoStore: PhotoStore,
    onMediaClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    outerCornerRadius: Dp = 16.dp,
    anchorRegistry: MediaAnchorRegistry? = null,
    anchorSource: ViewerSource = ViewerSource.DIARY_CARD,
    sourceInstanceId: Long = 0L,
) {
    if (items.isEmpty()) return
    val seam = 4.dp

    when (items.size) {
        1 -> {
            val single = items.first()
            DiaryMediaTile(
                item = single,
                photoStore = photoStore,
                decodeWidth = 1080,
                decodeHeight = 675,
                modifier = modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
                    .registerMediaAnchor(anchorRegistry, anchorSource, sourceInstanceId, single.identity, outerCornerRadius)
                    .clip(RoundedCornerShape(outerCornerRadius)),
                onClick = { onMediaClick(0) },
            )
        }

        2 -> {
            val tileCorner = 12.dp
            val tileShape = RoundedCornerShape(tileCorner)
            Row(
                horizontalArrangement = Arrangement.spacedBy(seam),
                modifier = modifier
                    .fillMaxWidth()
                    .height(172.dp),
            ) {
                items.forEachIndexed { idx, item ->
                    DiaryMediaTile(
                        item = item,
                        photoStore = photoStore,
                        decodeWidth = 540,
                        decodeHeight = 540,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .registerMediaAnchor(anchorRegistry, anchorSource, sourceInstanceId, item.identity, tileCorner)
                            .clip(tileShape),
                        onClick = { onMediaClick(idx) },
                    )
                }
            }
        }

        3 -> {
            val tileCorner = 12.dp
            val tileShape = RoundedCornerShape(tileCorner)
            Row(
                horizontalArrangement = Arrangement.spacedBy(seam),
                modifier = modifier
                    .fillMaxWidth()
                    .height(194.dp),
            ) {
                DiaryMediaTile(
                    item = items[0],
                    photoStore = photoStore,
                    decodeWidth = 720,
                    decodeHeight = 580,
                    modifier = Modifier
                        .weight(1.85f)
                        .fillMaxHeight()
                        .registerMediaAnchor(anchorRegistry, anchorSource, sourceInstanceId, items[0].identity, tileCorner)
                        .clip(tileShape),
                    onClick = { onMediaClick(0) },
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(seam),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    for (idx in 1..2) {
                        DiaryMediaTile(
                            item = items[idx],
                            photoStore = photoStore,
                            decodeWidth = 400,
                            decodeHeight = 360,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .registerMediaAnchor(anchorRegistry, anchorSource, sourceInstanceId, items[idx].identity, tileCorner)
                                .clip(tileShape),
                            onClick = { onMediaClick(idx) },
                            compactOverlay = true,
                        )
                    }
                }
            }
        }

        4 -> {
            val tileCorner = 10.dp
            val tileShape = RoundedCornerShape(tileCorner)
            Column(
                verticalArrangement = Arrangement.spacedBy(seam),
                modifier = modifier
                    .widthIn(max = 420.dp)
                    .fillMaxWidth(),
            ) {
                items.chunked(2).forEachIndexed { rowIdx, row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(seam),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        row.forEachIndexed { colIdx, item ->
                            val idx = rowIdx * 2 + colIdx
                            DiaryMediaTile(
                                item = item,
                                photoStore = photoStore,
                                decodeWidth = 480,
                                decodeHeight = 420,
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1.15f)
                                    .registerMediaAnchor(anchorRegistry, anchorSource, sourceInstanceId, item.identity, tileCorner)
                                    .clip(tileShape),
                                onClick = { onMediaClick(idx) },
                            )
                        }
                    }
                }
            }
        }

        else -> {
            val shown = items.take(9)
            val extraCount = items.size - shown.size
            val tileCorner = 9.dp
            val tileShape = RoundedCornerShape(tileCorner)
            // 按总数拼出无空洞的完整画册行：5=[2,3], 6=[3,3], 7=[1,3,3], 8=[2,3,3], 9+=[3,3,3]
            val rowGroups: List<List<Pair<Int, DiaryGalleryPhoto>>> = buildList {
                val indexed = shown.mapIndexed { i, p -> i to p }
                when (shown.size) {
                    5 -> {
                        add(indexed.subList(0, 2))
                        add(indexed.subList(2, 5))
                    }
                    7 -> {
                        add(indexed.subList(0, 1))
                        add(indexed.subList(1, 4))
                        add(indexed.subList(4, 7))
                    }
                    8 -> {
                        add(indexed.subList(0, 2))
                        add(indexed.subList(2, 5))
                        add(indexed.subList(5, 8))
                    }
                    else -> {
                        indexed.chunked(3).forEach { add(it) }
                    }
                }
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(seam),
                modifier = modifier.fillMaxWidth(),
            ) {
                rowGroups.forEach { row ->
                    val ratio = when (row.size) {
                        1 -> 2.05f
                        2 -> 1.24f
                        else -> 1f
                    }
                    val decodeDim = when (row.size) {
                        1 -> 900 to 440
                        2 -> 500 to 400
                        else -> 360 to 360
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(seam),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        row.forEach { (idx, item) ->
                            val isLastOverflow = extraCount > 0 && idx == shown.lastIndex
                            DiaryMediaTile(
                                item = item,
                                photoStore = photoStore,
                                decodeWidth = decodeDim.first,
                                decodeHeight = decodeDim.second,
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(ratio)
                                    .registerMediaAnchor(
                                        registry = anchorRegistry,
                                        source = anchorSource,
                                        sourceInstanceId = sourceInstanceId,
                                        identity = item.identity,
                                        cornerRadius = tileCorner,
                                        isOverflowSlot = isLastOverflow,
                                    )
                                    .clip(tileShape),
                                onClick = { onMediaClick(idx) },
                                overflowCount = if (isLastOverflow) extraCount else 0,
                                compactOverlay = row.size >= 3,
                            )
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun DiaryMemoriesCard(
    memories: List<DiaryMemoryItem>,
    photoStore: PhotoStore,
    onOpenMemory: (DiaryMemoryItem) -> Unit,
    onDismiss: () -> Unit,
) {
    val sem = AppTheme.colors
    KeepsakeSurfaceCard(
        shape = RoundedCornerShape(AppRadius.Card),
        accentWash = sem.brandContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "那年今日 · 成长回顾",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.semantics { heading() },
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "暂时收起成长回顾",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            memories.take(3).forEach { mem ->
                Surface(
                    onClick = { onOpenMemory(mem) },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val thumbPath = mem.photos.firstOrNull()?.path
                        if (thumbPath != null) {
                            AsyncImage(
                                model = photoStore.fileOfOrNull(thumbPath),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(10.dp)),
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${mem.label} · ${Formatters.date(mem.date)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            val preview = listOfNotNull(
                                mem.entry.milestone?.takeIf { it.isNotBlank() }?.let { "★ $it" },
                                mem.entry.title.takeIf { it.isNotBlank() },
                                mem.entry.content.takeIf { it.isNotBlank() },
                            ).joinToString(" · ").ifBlank { "查看当时留下的成长瞬间" }
                            Text(
                                text = preview,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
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


@Composable
internal fun DiaryMilestoneBadge(
    text: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = AppTheme.colors.brandContainer,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Icon(
                imageVector = JournalIcons.MilestoneStar,
                contentDescription = null,
                tint = AppTheme.colors.brandText,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.copy(
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = LineHeightStyle(
                        alignment = LineHeightStyle.Alignment.Center,
                        trim = LineHeightStyle.Trim.Both,
                    ),
                ),
                color = AppTheme.colors.brandText,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

