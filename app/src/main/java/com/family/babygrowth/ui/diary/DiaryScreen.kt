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

private enum class ViewerSource {
    WALL,
    DIARY_CARD,
    MILESTONE_CARD,
}

private data class PhotoViewerSession(
    val photos: List<DiaryGalleryPhoto>,
    val initialIndex: Int,
    val source: ViewerSource,
)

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
    val rawVideos by remember(child.id) { container.repo.diaryVideos(child.id) }.collectAsState(initial = emptyList())
    val videosByDiarySyncId = remember(rawVideos, child.id) {
        rawVideos.filter { it.childId == child.id }.groupBy { it.diarySyncId }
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
        if (lastChildId != child.id) {
            lastChildId = child.id
            if (pagerState.currentPage != 0) pagerState.scrollToPage(0)
        }
    }
    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage == 2 && searchOpen) {
            searchQuery = ""
            searchOpen = false
            pendingSearchFocus = false
            keyboardController?.hide()
            focusManager.clearFocus()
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

    // 照片墙底部「看原日记」切换回日记 Tab 后等待搜索清空且数据就绪并校验 syncId 定位
    LaunchedEffect(selectedTab, pendingDiaryJump, isLoaded, entries, showMemoriesCard, searchQuery) {
        val target = pendingDiaryJump ?: return@LaunchedEffect
        if (selectedTab != 0 || !isLoaded || searchQuery.isNotBlank()) return@LaunchedEffect
        val idx = DiaryGalleryHelper.resolveEntryIndex(entries, target.entryId, target.entrySyncId)
        pendingDiaryJump = null
        if (idx != null) {
            val matchedEntryId = entries[idx].first.id
            val headerOffset = if (showMemoriesCard) 1 else 0
            scrollListToTargetIfNeeded(diaryListState, idx + headerOffset)
            highlightedEntryId = matchedEntryId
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
                KeepsakeSegmentedTabs(
                    labels = listOf(
                        "手记 (${entries.size})",
                        "里程碑 (${milestoneEntries.size})",
                        "照片墙 ($totalMediaCount)",
                    ),
                    selectedIndex = selectedTab,
                    onSelect = { idx ->
                        if (idx == 2 && searchOpen) {
                            searchQuery = ""
                            searchOpen = false
                            pendingSearchFocus = false
                            keyboardController?.hide()
                            focusManager.clearFocus()
                        }
                        scope.launch { pagerState.animateScrollToPage(idx) }
                    },
                    pagerProgress = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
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
                    modifier = Modifier.fillMaxSize(),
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
                                                            viewerSession = PhotoViewerSession(
                                                                photos = wallLayout.photos,
                                                                initialIndex = idx,
                                                                source = ViewerSource.WALL,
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
                        val filtered = if (isMilestoneTab) displayedMilestoneEntries else displayedDiaryEntries
                        val activeListState = if (isMilestoneTab) milestoneListState else diaryListState
                LazyColumn(
                    state = activeListState,
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 24.dp + dockPadding),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (searchOpen) Modifier.nestedScroll(hideKeyboardOnUserDrag) else Modifier),
                ) {
                    if (!isMilestoneTab && showMemoriesCard) {
                        item(key = "on_this_day_memories") {
                            DiaryMemoriesCard(
                                memories = memories,
                                photoStore = container.photoStore,
                                onOpenMemory = { mem ->
                                    detailEntryId = mem.entry.id
                                    detailFocusCommentInput = false
                                },
                                onDismiss = { dismissedMemoryEpochDay = today.toEpochDay() },
                            )
                        }
                    }

                    if (showMilestoneGuideCard) {
                        item(key = "milestone_reference_guide") {
                            MilestoneReferenceEntryCard(
                                childBirthDay = child.birthDay,
                                entries = entries.map { it.first },
                                todayEpochDay = today.toEpochDay(),
                                onOpenGuide = { showMilestoneGuide = true },
                            )
                        }
                    }

                    if (filtered.isEmpty()) {
                        item(key = "empty") {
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
                    } else {
                        items(filtered, key = { it.first.id }) { (entry, photos) ->
                            val entryVideos = if (entry.syncId.isNotBlank()) videosByDiarySyncId[entry.syncId].orEmpty() else emptyList()
                            val entryGallery = remember(entry, photos, entryVideos, child.birthDay) {
                                DiaryGalleryHelper.buildEntryGallery(entry, photos, child.birthDay, videos = entryVideos)
                            }
                            val isCardHighlighted = highlightedEntryId == entry.id
                            val cardBorder by animateColorAsState(
                                targetValue = if (isCardHighlighted) MaterialTheme.colorScheme.primary else Color.Transparent,
                                label = "card_highlight",
                            )
                            val entryComments = if (entry.syncId.isNotBlank()) commentsByDiarySyncId[entry.syncId].orEmpty() else emptyList()
                            DiaryCard(
                                child = child,
                                entry = entry,
                                galleryItems = entryGallery,
                                comments = entryComments,
                                membersBySyncId = membersBySyncId,
                                searchQuery = searchQuery,
                                photoStore = container.photoStore,
                                highlightBorderColor = cardBorder,
                                onClick = {
                                    detailEntryId = entry.id
                                    detailFocusCommentInput = false
                                },
                                onCommentClick = {
                                    detailEntryId = entry.id
                                    detailFocusCommentInput = true
                                },
                                onEdit = {
                                    editing = entry to photos
                                    showEditor = true
                                },
                                onPhotoClick = { photoIndex ->
                                    if (entryGallery.isNotEmpty()) {
                                        viewerSession = PhotoViewerSession(
                                            photos = entryGallery,
                                            initialIndex = photoIndex.coerceIn(0, entryGallery.lastIndex),
                                            source = if (isMilestoneTab) ViewerSource.MILESTONE_CARD else ViewerSource.DIARY_CARD,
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
            }
        }
    }
    }

    // 删除日记二次确认弹窗
    deletingEntry?.let { (entry, photos) ->
        val dateStr = Formatters.date(Instant.ofEpochMilli(entry.time).atZone(ZoneId.systemDefault()).toLocalDate())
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
                    detailEntryId = achieved.id
                    detailFocusCommentInput = false
                }
            },
        )
    }

    if (showEditor) {
        val editingVideos = editing?.first?.syncId?.takeIf { it.isNotBlank() }
            ?.let { videosByDiarySyncId[it].orEmpty() }
            .orEmpty()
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
            onCleanupDraftPhotos = container.repo::scheduleCleanupUnreferencedPhotos,
            onDismiss = {
                showEditor = false
                editing = null
                prefillMilestone = ""
            },
            onSave = { entry, paths, addedVideos, removedVideoSyncIds, overrideAuthorSyncId, authorChanged ->
                container.repo.saveDiary(
                    entry = entry,
                    photoPaths = paths,
                    addedVideos = addedVideos,
                    removedVideoSyncIds = removedVideoSyncIds,
                    overrideAuthorMemberSyncId = overrideAuthorSyncId,
                    authorExplicitlyChanged = authorChanged,
                )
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
        DiaryPhotoViewerDialog(
            session = session,
            photoStore = container.photoStore,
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
            onOpenComments = { entryId ->
                if (detailEntryId == entryId) {
                    viewerSession = null
                    detailFocusCommentInput = true
                } else if (entriesById.containsKey(entryId)) {
                    detailEntryId = entryId
                    detailFocusCommentInput = false
                }
            },
            onDismiss = { dismissedIndex ->
                viewerSession = null
                when (session.source) {
                    ViewerSource.WALL -> {
                        val target = DiaryGalleryHelper.resolveWallReturnTarget(
                            layout = wallLayout,
                            snapshotGallery = session.photos,
                            dismissedIndex = dismissedIndex,
                        )
                        if (target != null) {
                            scope.launch {
                                scrollListToTargetIfNeeded(wallListState, target.rowIndex)
                                highlightedPhoto = target.highlightIdentity
                            }
                        }
                    }

                    ViewerSource.DIARY_CARD -> {
                        val photo = session.photos.getOrNull(dismissedIndex)
                        if (photo != null) {
                            val idx = DiaryGalleryHelper.resolveEntryIndex(displayedDiaryEntries, photo.entryId, photo.entrySyncId)
                            if (idx != null) {
                                val matchedEntryId = displayedDiaryEntries[idx].first.id
                                val headerOffset = if (showMemoriesCard) 1 else 0
                                scope.launch {
                                    scrollListToTargetIfNeeded(diaryListState, idx + headerOffset)
                                    highlightedEntryId = matchedEntryId
                                }
                            }
                        }
                    }

                    ViewerSource.MILESTONE_CARD -> {
                        val photo = session.photos.getOrNull(dismissedIndex)
                        if (photo != null) {
                            val idx = DiaryGalleryHelper.resolveEntryIndex(displayedMilestoneEntries, photo.entryId, photo.entrySyncId)
                            if (idx != null) {
                                val matchedEntryId = displayedMilestoneEntries[idx].first.id
                                val headerOffset = if (searchQuery.isBlank()) 1 else 0
                                scope.launch {
                                    scrollListToTargetIfNeeded(milestoneListState, idx + headerOffset)
                                    highlightedEntryId = matchedEntryId
                                }
                            }
                        }
                    }
                }
            },
            onJumpToEntry = if (session.source == ViewerSource.WALL) {
                { entryId, entrySyncId ->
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
                        viewerSession = PhotoViewerSession(
                            photos = entryGallery,
                            initialIndex = idx.coerceIn(0, entryGallery.lastIndex),
                            source = ViewerSource.DIARY_CARD,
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
private fun DiaryPhotoViewerDialog(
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
    val file = remember(item.path) {
        photoStore.fileOfOrNull(item.path)?.takeIf { it.exists() && it.isFile && it.length() > 0L }
    }
    var loadFailed by remember(item.identity) { mutableStateOf(false) }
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
        if (!isCurrentPage && scale != 1f) {
            scale = 1f
            offset = Offset.Zero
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
            AsyncImage(
                model = file,
                contentDescription = item.caption,
                contentScale = ContentScale.Fit,
                onSuccess = { state ->
                    val sz = state.painter.intrinsicSize
                    if (sz.isSpecified && sz.width > 0f && sz.height > 0f) {
                        imageIntrinsicSize = sz
                    }
                },
                onError = {
                    loadFailed = true
                    scale = 1f
                    offset = Offset.Zero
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

@Composable
private fun DiaryCard(
    child: Child,
    entry: DiaryEntry,
    galleryItems: List<DiaryGalleryPhoto>,
    comments: List<DiaryComment>,
    membersBySyncId: Map<String, FamilyMember>,
    searchQuery: String,
    photoStore: PhotoStore,
    highlightBorderColor: Color,
    onClick: () -> Unit,
    onCommentClick: () -> Unit,
    onEdit: () -> Unit,
    onPhotoClick: (Int) -> Unit,
    onDelete: () -> Unit,
) {
    val entryDate = Instant.ofEpochMilli(entry.time).atZone(ZoneId.systemDefault()).toLocalDate()
    val (weekdayLabel, _) = remember(entryDate, child.birthDay) {
        DiaryGalleryHelper.formatEditorDateHeader(entryDate, child.birthDay)
    }
    val authorMember = entry.authorMemberSyncId?.let(membersBySyncId::get)
    val authorName = FamilyRole.resolveDisplayName(authorMember, entry.authorLabelSnapshot)
    var menuExpanded by remember { mutableStateOf(false) }
    val cardFontScale = LocalConfiguration.current.fontScale
    val useCompactTopDate = cardFontScale >= 1.5f
    val isHighlighted = highlightBorderColor.alpha > 0.001f

    // 精致纸感卡片式日记条目（微渐变 + 柔边 + 轻投影；回跳高亮仅切换边框色与微晕，零重排）
    KeepsakeSurfaceCard(
        onClick = onClick,
        borderColor = if (isHighlighted) highlightBorderColor else null,
        borderWidth = if (isHighlighted) 1.5.dp else 0.8.dp,
        accentWash = if (isHighlighted) MaterialTheme.colorScheme.primaryContainer else null,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
        ) {
            if (!useCompactTopDate) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(vertical = 6.dp, horizontal = 2.dp),
                ) {
                    Text(
                        text = "%02d".format(entryDate.dayOfMonth),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                    )
                    Text(
                        text = "${entryDate.monthValue}月",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    Text(
                        text = "${entryDate.year}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                    )
                }
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (authorName.isNotBlank()) {
                            FamilyMemberAvatar(
                                member = authorMember,
                                fallbackLabel = authorName,
                                photoStore = photoStore,
                                size = 24.dp,
                                decorative = true,
                            )
                        }
                        Column(
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            if (useCompactTopDate) {
                                Text(
                                    text = "${Formatters.date(entryDate)} · $weekdayLabel",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    softWrap = true,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                if (authorName.isNotBlank()) {
                                    Text(
                                        text = authorName,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f, fill = false)
                                            .alignByBaseline(),
                                    )
                                }
                                Text(
                                    text = if (useCompactTopDate) {
                                        Formatters.ageText(child.birthDay, entryDate)
                                    } else {
                                        "$weekdayLabel · ${Formatters.ageText(child.birthDay, entryDate)}"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.alignByBaseline(),
                                )
                            }
                        }
                    }
                    Box {
                        IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "更多操作",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("编辑日记") },
                                onClick = {
                                    menuExpanded = false
                                    onEdit()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("删除日记", color = MaterialTheme.colorScheme.error) },
                                onClick = {
                                    menuExpanded = false
                                    onDelete()
                                },
                            )
                        }
                    }
                }

                if (!entry.milestone.isNullOrBlank()) {
                    DiaryMilestoneBadge(text = entry.milestone)
                }

                if (entry.title.isNotBlank()) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                if (entry.content.isNotBlank()) {
                    Text(
                        text = entry.content,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (galleryItems.isNotEmpty()) {
                    DiaryMediaGrid(
                        items = galleryItems,
                        photoStore = photoStore,
                        onMediaClick = onPhotoClick,
                    )
                }

            val commentPillTextStyle = MaterialTheme.typography.labelMedium.copy(
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.Both,
                ),
            )
            if (comments.isEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Surface(
                        onClick = onCommentClick,
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .heightIn(min = 32.dp)
                            .semantics { contentDescription = "查看或发表评论" },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                imageVector = JournalIcons.CommentBubble,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "评论",
                                style = commentPillTextStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            } else {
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
                val avatarSize = 20.dp
                val avatarPx = with(density) { avatarSize.toPx() }
                Surface(
                    onClick = onCommentClick,
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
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
                            val replyColor = MaterialTheme.colorScheme.primary
                            val mutedReplyColor = MaterialTheme.colorScheme.onSurfaceVariant
                            val bodyColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f)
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
                                                width = 18.sp,
                                                height = 18.sp,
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
                                                    size = 18.dp,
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
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                                        fontSize = 13.sp,
                                        lineHeight = 20.sp,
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
                                .padding(start = 28.dp, top = 2.dp),
                        ) {
                            Text(
                                text = "共 ${comments.size} 条评论",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                                Icon(
                                    imageVector = JournalIcons.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp),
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

@Composable
private fun DiaryMediaTile(
    item: DiaryGalleryPhoto,
    photoStore: PhotoStore,
    decodeWidth: Int,
    decodeHeight: Int,
    modifier: Modifier,
    onClick: () -> Unit,
    overflowCount: Int = 0,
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
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.52f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "播放视频",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }
            val sec = (item.durationMs / 1000L).coerceAtLeast(1L)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "▶ %d:%02d".format(sec / 60L, sec % 60L),
                    style = MaterialTheme.typography.labelSmall,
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
                    .background(Color.Black.copy(alpha = 0.55f)),
            ) {
                Text(
                    text = "+$overflowCount",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
        }
    }
}

@Composable
private fun DiaryMediaGrid(
    items: List<DiaryGalleryPhoto>,
    photoStore: PhotoStore,
    onMediaClick: (Int) -> Unit,
) {
    if (items.isEmpty()) return
    when (items.size) {
        1 -> {
            DiaryMediaTile(
                item = items.first(),
                photoStore = photoStore,
                decodeWidth = 960,
                decodeHeight = 600,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
                    .clip(RoundedCornerShape(16.dp)),
                onClick = { onMediaClick(0) },
            )
        }

        2 -> {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().height(152.dp),
            ) {
                DiaryMediaTile(
                    item = items[0],
                    photoStore = photoStore,
                    decodeWidth = 580,
                    decodeHeight = 435,
                    modifier = Modifier
                        .weight(1.45f)
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp)),
                    onClick = { onMediaClick(0) },
                )
                DiaryMediaTile(
                    item = items[1],
                    photoStore = photoStore,
                    decodeWidth = 420,
                    decodeHeight = 435,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp)),
                    onClick = { onMediaClick(1) },
                )
            }
        }

        4 -> {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.widthIn(max = 300.dp).fillMaxWidth(),
            ) {
                items.chunked(2).forEachIndexed { rowIdx, row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        row.forEachIndexed { colIdx, item ->
                            val idx = rowIdx * 2 + colIdx
                            DiaryMediaTile(
                                item = item,
                                photoStore = photoStore,
                                decodeWidth = 420,
                                decodeHeight = 420,
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(12.dp)),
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
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                shown.chunked(3).forEachIndexed { rowIdx, row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        row.forEachIndexed { colIdx, item ->
                            val idx = rowIdx * 3 + colIdx
                            val isLastOverflow = extraCount > 0 && rowIdx == 2 && colIdx == 2
                            DiaryMediaTile(
                                item = item,
                                photoStore = photoStore,
                                decodeWidth = 360,
                                decodeHeight = 360,
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(10.dp)),
                                onClick = { onMediaClick(idx) },
                                overflowCount = if (isLastOverflow) extraCount else 0,
                            )
                        }
                        repeat(3 - row.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun DiaryEditorSheet(
    childId: Long,
    childBirthDay: Long,
    initial: Pair<DiaryEntry, List<Photo>>?,
    initialVideos: List<DiaryVideo> = emptyList(),
    prefillMilestone: String = "",
    allChildEntries: List<DiaryEntry> = emptyList(),
    familyMembers: List<FamilyMember> = emptyList(),
    activeMember: FamilyMember? = null,
    onEnsureMember: suspend (FamilyRole, String?) -> FamilyMember,
    photoStore: PhotoStore,
    onCleanupDraftPhotos: (List<String>) -> Unit,
    onDismiss: () -> Unit,
    onSave: suspend (DiaryEntry, List<String>, List<DiaryVideo>, Set<String>, String?, Boolean) -> Boolean,
    onSaveSucceeded: () -> Unit,
) {
    val initialDate = remember(initial) {
        initial?.first?.time?.let {
            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate()
        } ?: LocalDate.now()
    }
    val initialTitle = remember(initial) { initial?.first?.title ?: "" }
    val initialContent = remember(initial) { initial?.first?.content ?: "" }
    val initialMilestone = remember(initial, prefillMilestone) {
        initial?.first?.milestone ?: prefillMilestone
    }
    val initialPhotos = remember(initial) { initial?.second?.map { it.path } ?: emptyList() }
    val initialVideoList = remember(initial) { initialVideos }
    val initialVideoSyncIds = remember(initial) { initialVideos.map { it.syncId }.filter { it.isNotBlank() }.toSet() }
    val membersBySyncId = remember(familyMembers) { familyMembers.associateBy { it.syncId } }

    var date by remember(initial) { mutableStateOf(initialDate) }
    var title by remember(initial) { mutableStateOf(initialTitle) }
    var content by remember(initial) { mutableStateOf(initialContent) }
    var milestone by remember(initial, prefillMilestone) { mutableStateOf(initialMilestone) }
    var showDatePicker by remember(initial) { mutableStateOf(false) }
    var showMilestoneSheet by remember(initial) { mutableStateOf(false) }
    var showMilestonePicker by remember(initial) { mutableStateOf(false) }
    var photoPaths by remember(initial) { mutableStateOf(initialPhotos) }
    var videoDrafts by remember(initial) { mutableStateOf(initialVideoList) }
    var explicitlyRemovedVideoSyncIds by remember(initial) { mutableStateOf<Set<String>>(emptySet()) }
    var selectedAuthorSyncId by remember(initial) {
        mutableStateOf(if (initial != null) initial.first.authorMemberSyncId else activeMember?.syncId)
    }
    var authorExplicitlyChanged by remember(initial) { mutableStateOf(false) }
    var showAuthorPicker by remember(initial) { mutableStateOf(false) }
    var isEnsuringAuthor by remember(initial) { mutableStateOf(false) }
    var authorEnsureError by remember(initial) { mutableStateOf<String?>(null) }
    val bodyFocusRequester = remember { FocusRequester() }
    LaunchedEffect(activeMember, initial, authorExplicitlyChanged) {
        if (initial == null && !authorExplicitlyChanged && selectedAuthorSyncId == null && activeMember != null) {
            selectedAuthorSyncId = activeMember.syncId
        }
    }

    val draftAdded = remember(initial) { mutableSetOf<String>() }
    var savedSuccessfully by remember(initial) { mutableStateOf(false) }
    var importingPhotos by remember(initial) { mutableStateOf(false) }
    var isSaving by remember(initial) { mutableStateOf(false) }
    var importNotice by remember(initial) { mutableStateOf<String?>(null) }
    var saveError by remember(initial) { mutableStateOf<String?>(null) }
    var showDiscardConfirm by remember(initial) { mutableStateOf(false) }
    val editorScope = rememberCoroutineScope()

    val hasUnsavedChanges = DiaryGalleryHelper.hasEditorUnsavedChanges(
        initialDate = initialDate,
        currentDate = date,
        initialTitle = initialTitle,
        currentTitle = title,
        initialContent = initialContent,
        currentContent = content,
        initialMilestone = initialMilestone,
        currentMilestone = milestone,
        initialPhotos = initialPhotos,
        currentPhotos = photoPaths,
    ) || videoDrafts != initialVideoList || authorExplicitlyChanged

    fun scheduleDraftCleanup() {
        val snapshot = draftAdded.toList()
        draftAdded.clear()
        if (snapshot.isNotEmpty()) {
            onCleanupDraftPhotos(snapshot)
        }
    }

    fun requestClose() {
        if (isSaving || importingPhotos) return
        if (hasUnsavedChanges) {
            showDiscardConfirm = true
        } else {
            scheduleDraftCleanup()
            onDismiss()
        }
    }

    // 兜底：若编辑器在非保存中离开组合且未保存成功，交由仓库按数据库引用安全清理未引用临时文件；
    // 若正在保存中离开组合，则交由保存协程的 NonCancellable 分支在提交结果明确后再决定是否清理，绝不误删已提交照片。
    DisposableEffect(initial) {
        onDispose {
            if (!savedSuccessfully && !isSaving) {
                scheduleDraftCleanup()
            }
        }
    }

    val editorContext = LocalContext.current
    var showSlidePhotoSheet by remember(initial) { mutableStateOf(false) }

    fun importSelectedUris(uris: List<android.net.Uri>) {
        if (uris.isEmpty()) return
        val maxPerBatch = 9
        val skippedExtra = (uris.size - maxPerBatch).coerceAtLeast(0)
        val cappedUris = if (skippedExtra > 0) uris.take(maxPerBatch) else uris
        editorScope.launch {
            importingPhotos = true
            importNotice = null
            saveError = null
            val importedPhotos = mutableListOf<String>()
            val importedVideos = mutableListOf<DiaryVideo>()
            val importedDraftPaths = java.util.Collections.synchronizedList(mutableListOf<String>())
            var failedPhotoCount = 0
            var failedVideoCount = 0
            var committedBatch = false
            try {
                for (uri in cappedUris) {
                    if (photoStore.isVideoUri(uri)) {
                        val draft = photoStore.importVideoFromUri(uri) { vPath, pPath ->
                            importedDraftPaths.add(vPath)
                            if (pPath.isNotBlank()) importedDraftPaths.add(pPath)
                        }
                        if (draft == null) {
                            failedVideoCount++
                        } else {
                            importedVideos.add(
                                DiaryVideo(
                                    childId = childId,
                                    diarySyncId = initial?.first?.syncId ?: "",
                                    videoPath = draft.videoPath,
                                    posterPath = draft.posterPath,
                                    durationMs = draft.durationMs,
                                    sizeBytes = draft.sizeBytes,
                                    sha256 = draft.sha256,
                                    mimeType = draft.mimeType,
                                    syncId = draft.syncId,
                                )
                            )
                        }
                    } else {
                        val path = photoStore.importFromUri(uri)
                        if (path == null) {
                            failedPhotoCount++
                        } else {
                            importedPhotos.add(path)
                            importedDraftPaths.add(path)
                        }
                    }
                }
                if (isActive) {
                    draftAdded.addAll(importedDraftPaths)
                    if (importedPhotos.isNotEmpty()) photoPaths = photoPaths + importedPhotos
                    if (importedVideos.isNotEmpty()) videoDrafts = videoDrafts + importedVideos
                    committedBatch = true
                    val addedCount = importedPhotos.size + importedVideos.size
                    val extraNote = if (skippedExtra > 0) "（单次最多导入 $maxPerBatch 项，已忽略多余 $skippedExtra 项）" else ""
                    importNotice = when {
                        failedVideoCount > 0 && addedCount > 0 ->
                            "已添加 $addedCount 项；$failedVideoCount 段视频超过 80MB 或无法读取$extraNote"
                        failedVideoCount > 0 ->
                            "视频超过 80MB 或无法读取，请裁剪后重试$extraNote"
                        failedPhotoCount > 0 && addedCount > 0 ->
                            "已添加 $addedCount 项，$failedPhotoCount 张照片导入失败$extraNote"
                        failedPhotoCount > 0 ->
                            "所选 $failedPhotoCount 张照片导入失败，请重试$extraNote"
                        skippedExtra > 0 ->
                            "已添加 $addedCount 项$extraNote"
                        else -> null
                    }
                }
            } finally {
                if (!committedBatch && importedDraftPaths.isNotEmpty()) {
                    val leftover = importedDraftPaths.toList()
                    importedDraftPaths.clear()
                    withContext(NonCancellable) {
                        onCleanupDraftPhotos(leftover)
                    }
                }
                importingPhotos = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 9),
    ) { uris ->
        importSelectedUris(uris)
    }

    val photoPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        if (PhotoLibraryPermissionHelper.hasAnyReadAccess(editorContext, includeVideo = true)) {
            showSlidePhotoSheet = true
        } else {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
        }
    }

    val canSave = !isSaving && !importingPhotos && !isEnsuringAuthor &&
        (title.isNotBlank() || content.isNotBlank() || milestone.isNotBlank() || photoPaths.isNotEmpty() || videoDrafts.isNotEmpty())
    val (weekdayLabel, editorAgeLabel) = remember(date, childBirthDay) {
        DiaryGalleryHelper.formatEditorDateHeader(date, childBirthDay)
    }
    val selectedAuthorMember = selectedAuthorSyncId?.let(membersBySyncId::get)
    val selectedAuthorLabel = FamilyRole.resolveDisplayName(
        member = selectedAuthorMember,
        snapshotLabel = if (!authorExplicitlyChanged) initial?.first?.authorLabelSnapshot.orEmpty() else "",
    )
    val totalMediaCount = photoPaths.size + videoDrafts.size

    fun triggerMediaPicker() {
        if (isSaving || importingPhotos) return
        if (PhotoLibraryPermissionHelper.hasAnyReadAccess(editorContext, includeVideo = true)) {
            showSlidePhotoSheet = true
        } else {
            photoPermLauncher.launch(PhotoLibraryPermissionHelper.requiredPermissions(includeVideo = true))
        }
    }

    fun triggerSave() {
        // 同步读取最新状态位，防止快速连点在重组前重入保存造成重复日记
        if (isSaving || importingPhotos || isEnsuringAuthor || !canSave) return
        isSaving = true
        saveError = null
        val draftSnapshot = draftAdded.toList()
        val entry = DiaryEntry(
            id = initial?.first?.id ?: 0,
            childId = childId,
            time = initial?.first?.takeIf {
                Instant.ofEpochMilli(it.time).atZone(ZoneId.systemDefault()).toLocalDate() == date
            }?.time ?: date.atTime(LocalTime.now()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            title = title.trim(),
            content = content.trim(),
            milestone = milestone.trim().ifEmpty { null },
            syncId = initial?.first?.syncId ?: "",
        )
        val pathsSnapshot = photoPaths
        val addedVideosSnapshot = videoDrafts.filter { it.syncId.isBlank() || it.syncId !in initialVideoSyncIds }
        val removedVideoSyncIdsSnapshot = explicitlyRemovedVideoSyncIds
        editorScope.launch {
            val saveJob = coroutineContext[Job]
            val ok = withContext(NonCancellable) {
                val saved = runCatching {
                    onSave(
                        entry,
                        pathsSnapshot,
                        addedVideosSnapshot,
                        removedVideoSyncIdsSnapshot,
                        selectedAuthorSyncId,
                        authorExplicitlyChanged,
                    )
                }.getOrDefault(false)
                if (!saved && saveJob?.isActive != true) {
                    onCleanupDraftPhotos(draftSnapshot)
                }
                saved
            }
            if (ok) {
                savedSuccessfully = true
                draftAdded.clear()
                isSaving = false
                if (isActive) {
                    onSaveSucceeded()
                }
            } else {
                isSaving = false
                if (isActive) {
                    saveError = "保存失败：该日记可能已被其他设备删除或覆盖，草稿已为你保留。"
                }
            }
        }
    }

    Dialog(
        onDismissRequest = ::requestClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                // 固定顶部手账工具栏：极简关闭 + 胶囊保存
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    IconButton(
                        onClick = ::requestClose,
                        enabled = !isSaving && !importingPhotos,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "关闭编辑器",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (initial != null) {
                        Text(
                            text = "编辑手记",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    Button(
                        onClick = ::triggerSave,
                        enabled = canSave,
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 0.dp),
                        modifier = Modifier.height(36.dp),
                    ) {
                        Text(
                            text = if (isSaving) "保存中…" else "保存",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }

                // 中部纸感留白手账写作区（宽屏居中限宽 560.dp）
                Box(
                    contentAlignment = Alignment.TopCenter,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 560.dp)
                            .padding(horizontal = 24.dp, vertical = 8.dp),
                    ) {
                        // 1. 视觉主角：大日期印章 + 实时月龄 + 发布人印章（大字号/窄屏自动上下分行避免裁切）
                        val editorFontScale = LocalConfiguration.current.fontScale
                        val editorWidthDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
                        val stackDateAndAuthor = editorFontScale >= 1.35f || editorWidthDp < 370.dp

                        @Composable
                        fun DateStampHeader(modifier: Modifier = Modifier) {
                            Surface(
                                onClick = { if (!isSaving) showDatePicker = true },
                                color = Color.Transparent,
                                shape = RoundedCornerShape(12.dp),
                                modifier = modifier,
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                    modifier = Modifier.padding(end = 8.dp, top = 2.dp, bottom = 2.dp),
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = "${date.monthValue}月${date.dayOfMonth}日",
                                            style = TextStyle(
                                                fontSize = 28.sp,
                                                lineHeight = 34.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.alignByBaseline(),
                                        )
                                        Text(
                                            text = weekdayLabel,
                                            style = TextStyle(
                                                fontSize = 14.sp,
                                                lineHeight = 20.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            ),
                                            maxLines = 1,
                                            modifier = Modifier.alignByBaseline(),
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = "${date.year}年 · $editorAgeLabel",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Icon(
                                            imageVector = Icons.Default.KeyboardArrowDown,
                                            contentDescription = "选择日期",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }

                        @Composable
                        fun AuthorSealControl(alignEnd: Boolean) {
                            Column(
                                horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
                            ) {
                                Surface(
                                    onClick = {
                                        if (!isSaving && !isEnsuringAuthor) {
                                            authorEnsureError = null
                                            showAuthorPicker = true
                                        }
                                    },
                                    enabled = !isSaving && !isEnsuringAuthor,
                                    shape = RoundedCornerShape(999.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        modifier = Modifier.padding(start = 5.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                                    ) {
                                        if (selectedAuthorLabel.isNotBlank()) {
                                            FamilyMemberAvatar(
                                                member = selectedAuthorMember,
                                                fallbackLabel = selectedAuthorLabel,
                                                photoStore = photoStore,
                                                size = 22.dp,
                                                decorative = true,
                                            )
                                            Text(
                                                text = selectedAuthorLabel,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.widthIn(max = if (alignEnd) 72.dp else 160.dp),
                                            )
                                        } else {
                                            Text(
                                                text = if (isEnsuringAuthor) "准备中…" else "选发布人",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1,
                                                modifier = Modifier.padding(start = 5.dp),
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Default.KeyboardArrowDown,
                                            contentDescription = "切换发布人",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(15.dp),
                                        )
                                    }
                                }
                                authorEnsureError?.let { err ->
                                    Text(
                                        text = err,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier
                                            .padding(top = 4.dp)
                                            .then(if (alignEnd) Modifier.widthIn(max = 160.dp) else Modifier),
                                    )
                                }
                            }
                        }

                        if (stackDateAndAuthor) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                DateStampHeader(modifier = Modifier.fillMaxWidth())
                                AuthorSealControl(alignEnd = false)
                            }
                        } else {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                DateStampHeader(modifier = Modifier.weight(1f, fill = false))
                                AuthorSealControl(alignEnd = true)
                            }
                        }

                        HorizontalDivider(
                            thickness = 0.6.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        )

                        // 2. 里程碑缎带胶囊（仅已选里程碑时柔和浮现，默认零干扰）
                        if (milestone.isNotBlank()) {
                            Surface(
                                onClick = { if (!isSaving) showMilestoneSheet = true },
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f),
                                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(start = 11.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                                ) {
                                    Icon(
                                        imageVector = JournalIcons.MilestoneStar,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = milestone,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 220.dp),
                                    )
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .clickable(enabled = !isSaving) {
                                                milestone = ""
                                                saveError = null
                                            },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "移除里程碑",
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                                            modifier = Modifier.size(13.dp),
                                        )
                                    }
                                }
                            }
                        }

                        // 3. 无边框纸墨写作区：标题 + 正文
                        val titleStyle = TextStyle(
                            fontSize = 24.sp,
                            lineHeight = 32.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        BasicTextField(
                            value = title,
                            onValueChange = { if (it.length <= 60 || it.length < title.length) { title = it; saveError = null } },
                            enabled = !isSaving,
                            textStyle = titleStyle,
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            maxLines = 2,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            keyboardActions = KeyboardActions(onNext = { bodyFocusRequester.requestFocus() }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { contentDescription = "日记标题" },
                            decorationBox = { innerTextField ->
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    if (title.isEmpty()) {
                                        Text(
                                            text = "给这一天起个标题",
                                            style = titleStyle.copy(
                                                color = AppTheme.colors.mutedInk,
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    innerTextField()
                                }
                            },
                        )

                        val bodyStyle = TextStyle(
                            fontSize = 16.5.sp,
                            lineHeight = 27.sp,
                            fontWeight = FontWeight.Normal,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f),
                        )
                        BasicTextField(
                            value = content,
                            onValueChange = { content = it; saveError = null },
                            enabled = !isSaving,
                            textStyle = bodyStyle,
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            minLines = 5,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 148.dp)
                                .focusRequester(bodyFocusRequester)
                                .semantics { contentDescription = "日记正文" },
                            decorationBox = { innerTextField ->
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    if (content.isEmpty()) {
                                        Text(
                                            text = "记下今天可爱的小事、奶香或悄悄长大的瞬间…",
                                            style = bodyStyle.copy(
                                                color = AppTheme.colors.mutedInk,
                                            ),
                                        )
                                    }
                                    innerTextField()
                                }
                            },
                        )

                        // 4. 照片与视频统一胶卷条（照片在前、视频在后，保留各自保存列表与显式增量）
                        if (importingPhotos || photoPaths.isNotEmpty() || videoDrafts.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = when {
                                        importingPhotos -> "正在原画导入照片与视频，请稍候…"
                                        videoDrafts.isNotEmpty() && photoPaths.isNotEmpty() ->
                                            "${photoPaths.size} 张照片 · ${videoDrafts.size} 段视频"
                                        videoDrafts.isNotEmpty() -> "${videoDrafts.size} 段原画短视频"
                                        else -> "${photoPaths.size} 张原画照片"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    itemsIndexed(
                                        items = photoPaths,
                                        key = { idx, path -> "p_${idx}_$path" },
                                    ) { _, path ->
                                        val file = remember(path) { photoStore.fileOfOrNull(path) }
                                        Box(
                                            modifier = Modifier
                                                .size(width = 108.dp, height = 84.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainerLow),
                                        ) {
                                            if (file != null) {
                                                AsyncImage(
                                                    model = file,
                                                    contentDescription = "已选照片",
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            }
                                            if (!isSaving && !importingPhotos) {
                                                Box(
                                                    contentAlignment = Alignment.TopEnd,
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .size(40.dp)
                                                        .clickable {
                                                            photoPaths = photoPaths - path
                                                            if (draftAdded.remove(path)) onCleanupDraftPhotos(listOf(path))
                                                        }
                                                        .padding(5.dp),
                                                ) {
                                                    Box(
                                                        contentAlignment = Alignment.Center,
                                                        modifier = Modifier
                                                            .size(22.dp)
                                                            .clip(CircleShape)
                                                            .background(Color.Black.copy(alpha = 0.62f)),
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Default.Close,
                                                            contentDescription = "移除照片",
                                                            tint = Color.White,
                                                            modifier = Modifier.size(13.dp),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    itemsIndexed(
                                        items = videoDrafts,
                                        key = { idx, vid -> "v_${idx}_${vid.syncId.ifBlank { vid.videoPath }}" },
                                    ) { _, vid ->
                                        val posterFile = remember(vid.posterPath) {
                                            vid.posterPath.takeIf { it.isNotBlank() }?.let { photoStore.fileOfOrNull(it) }
                                        }
                                        val sec = (vid.durationMs / 1000L).coerceAtLeast(1L)
                                        Box(
                                            modifier = Modifier
                                                .size(width = 108.dp, height = 84.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(Color(0xFF1F242D)),
                                        ) {
                                            if (posterFile != null) {
                                                AsyncImage(
                                                    model = posterFile,
                                                    contentDescription = "视频封面",
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Default.PlayArrow,
                                                    contentDescription = "视频占位",
                                                    tint = Color.White.copy(alpha = 0.75f),
                                                    modifier = Modifier
                                                        .align(Alignment.Center)
                                                        .size(28.dp),
                                                )
                                            }
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                                modifier = Modifier
                                                    .align(Alignment.BottomStart)
                                                    .padding(5.dp)
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(Color.Black.copy(alpha = 0.68f))
                                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.PlayArrow,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(11.dp),
                                                )
                                                Text(
                                                    text = "%d:%02d".format(sec / 60L, sec % 60L),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color.White,
                                                    maxLines = 1,
                                                )
                                            }
                                            if (!isSaving && !importingPhotos) {
                                                Box(
                                                    contentAlignment = Alignment.TopEnd,
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .size(40.dp)
                                                        .clickable {
                                                            videoDrafts = videoDrafts.filterNot { it == vid }
                                                            if (vid.syncId.isNotBlank() && vid.syncId in initialVideoSyncIds) {
                                                                explicitlyRemovedVideoSyncIds = explicitlyRemovedVideoSyncIds + vid.syncId
                                                            }
                                                            val toClean = mutableListOf<String>()
                                                            if (draftAdded.remove(vid.videoPath)) toClean.add(vid.videoPath)
                                                            if (vid.posterPath.isNotBlank() && draftAdded.remove(vid.posterPath)) toClean.add(vid.posterPath)
                                                            if (toClean.isNotEmpty()) onCleanupDraftPhotos(toClean)
                                                        }
                                                        .padding(5.dp),
                                                ) {
                                                    Box(
                                                        contentAlignment = Alignment.Center,
                                                        modifier = Modifier
                                                            .size(22.dp)
                                                            .clip(CircleShape)
                                                            .background(Color.Black.copy(alpha = 0.62f)),
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Default.Close,
                                                            contentDescription = "移除视频",
                                                            tint = Color.White,
                                                            modifier = Modifier.size(13.dp),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (!isSaving && !importingPhotos) {
                                        item(key = "add_more_media") {
                                            Surface(
                                                onClick = ::triggerMediaPicker,
                                                shape = RoundedCornerShape(14.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant),
                                                modifier = Modifier.size(width = 92.dp, height = 84.dp),
                                            ) {
                                                Column(
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.Center,
                                                    modifier = Modifier.fillMaxSize(),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Add,
                                                        contentDescription = "继续添加照片或视频",
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(22.dp),
                                                    )
                                                    Spacer(Modifier.height(2.dp))
                                                    Text(
                                                        text = "添加",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        importNotice?.let { notice ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = notice,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }

                        saveError?.let { err ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }

                        Spacer(Modifier.height(24.dp))
                    }
                }

                // 5. 贴键盘底部工具栏：照片/视频 + 里程碑 + 字数
                HorizontalDivider(
                    thickness = 0.6.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Surface(
                        onClick = ::triggerMediaPicker,
                        enabled = !isSaving && !importingPhotos,
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                        modifier = Modifier.heightIn(min = 40.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Icon(
                                imageVector = JournalIcons.PhotoLibrary,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (totalMediaCount > 0) "照片/视频 ($totalMediaCount)" else "照片/视频",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }

                    val hasMilestone = milestone.isNotBlank()
                    Surface(
                        onClick = { if (!isSaving) showMilestoneSheet = true },
                        enabled = !isSaving,
                        shape = RoundedCornerShape(999.dp),
                        color = if (hasMilestone) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        border = BorderStroke(
                            width = 0.6.dp,
                            color = if (hasMilestone) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                            },
                        ),
                        modifier = Modifier.heightIn(min = 40.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Icon(
                                imageVector = JournalIcons.MilestoneStar,
                                contentDescription = null,
                                tint = if (hasMilestone) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = if (hasMilestone) milestone else "里程碑",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (hasMilestone) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (hasMilestone) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 112.dp),
                            )
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    if (content.isNotBlank()) {
                        Text(
                            text = "${content.trim().length} 字",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        AppDatePickerDialog(
            initialDate = date,
            onDismiss = { showDatePicker = false },
            onConfirm = { picked ->
                date = picked
                showDatePicker = false
            },
        )
    }

    if (showMilestoneSheet) {
        MilestonePickerSheet(
            currentMilestone = milestone,
            onOpenAgeGuide = {
                showMilestoneSheet = false
                showMilestonePicker = true
            },
            onSelectMilestone = { picked ->
                milestone = picked
                saveError = null
                showMilestoneSheet = false
            },
            onClearMilestone = {
                milestone = ""
                saveError = null
                showMilestoneSheet = false
            },
            onDismiss = { showMilestoneSheet = false },
        )
    }

    if (showMilestonePicker) {
        MilestoneReferenceSheet(
            childBirthDay = childBirthDay,
            focusEpochDay = date.toEpochDay(),
            entries = allChildEntries,
            pickerMode = true,
            onDismiss = { showMilestonePicker = false },
            onSelectMilestoneTag = { ref ->
                milestone = ref.diaryTag
                saveError = null
                showMilestonePicker = false
            },
        )
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            title = { Text("放弃未保存的手记？") },
            text = { Text("当前编辑的文字或新添加的照片/视频尚未保存，关闭后不会保留。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardConfirm = false
                        scheduleDraftCleanup()
                        onDismiss()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("放弃并关闭") }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirm = false }) { Text("继续写") }
            },
        )
    }

    if (showAuthorPicker) {
        FamilyIdentityPickerSheet(
            title = "选择这篇日记的发布人",
            subtitle = "仅修改这篇日记的署名，不影响本机默认身份。",
            members = familyMembers,
            activeMemberSyncId = selectedAuthorSyncId,
            photoStore = photoStore,
            onSelectExisting = { member ->
                selectedAuthorSyncId = member.syncId
                authorExplicitlyChanged = true
                authorEnsureError = null
                showAuthorPicker = false
            },
            onSelectPresetRole = { role ->
                showAuthorPicker = false
                isEnsuringAuthor = true
                authorEnsureError = null
                editorScope.launch {
                    try {
                        val m = runCatching { onEnsureMember(role, null) }.getOrNull()
                        if (m != null) {
                            selectedAuthorSyncId = m.syncId
                            authorExplicitlyChanged = true
                        } else {
                            authorEnsureError = "设置发布人失败，请重试"
                        }
                    } finally {
                        isEnsuringAuthor = false
                    }
                }
            },
            onCreateCustomRole = { role, customName ->
                showAuthorPicker = false
                isEnsuringAuthor = true
                authorEnsureError = null
                editorScope.launch {
                    try {
                        val m = runCatching { onEnsureMember(role, customName) }.getOrNull()
                        if (m != null) {
                            selectedAuthorSyncId = m.syncId
                            authorExplicitlyChanged = true
                        } else {
                            authorEnsureError = "创建发布人失败，请重试"
                        }
                    } finally {
                        isEnsuringAuthor = false
                    }
                }
            },
            onClearIdentity = if (selectedAuthorSyncId != null || !initial?.first?.authorLabelSnapshot.isNullOrBlank()) {
                {
                    selectedAuthorSyncId = null
                    authorExplicitlyChanged = true
                    authorEnsureError = null
                    showAuthorPicker = false
                }
            } else null,
            onDismiss = { showAuthorPicker = false },
        )
    }

    if (showSlidePhotoSheet) {
        SlideSelectPhotoSheet(
            maxSelection = 9,
            allowVideos = true,
            onConfirm = { uris ->
                showSlidePhotoSheet = false
                importSelectedUris(uris)
            },
            onOpenSystemPicker = {
                showSlidePhotoSheet = false
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
            },
            onDismiss = { showSlidePhotoSheet = false },
        )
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiaryDetailAndCommentSheet(
    child: Child,
    entry: DiaryEntry,
    galleryItems: List<DiaryGalleryPhoto>,
    comments: List<DiaryComment>,
    familyMembers: List<FamilyMember>,
    membersBySyncId: Map<String, FamilyMember>,
    activeMember: FamilyMember?,
    focusCommentInput: Boolean,
    photoStore: PhotoStore,
    onDismiss: () -> Unit,
    onEditDiary: () -> Unit,
    onPhotoClick: (Int) -> Unit,
    onAddComment: suspend (body: String, replyToSyncId: String?, authorOverrideSyncId: String?) -> Boolean,
    onEditComment: suspend (commentSyncId: String, newBody: String) -> Boolean,
    onDeleteComment: suspend (commentSyncId: String) -> Unit,
    onSelectExistingIdentity: (FamilyMember) -> FamilyMember,
    onSelectPresetIdentity: suspend (FamilyRole) -> FamilyMember,
    onCreateCustomIdentity: suspend (FamilyRole, String) -> FamilyMember,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val commentFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    val entryDate = Instant.ofEpochMilli(entry.time).atZone(ZoneId.systemDefault()).toLocalDate()
    val authorMember = entry.authorMemberSyncId?.let(membersBySyncId::get)
    val authorName = FamilyRole.resolveDisplayName(authorMember, entry.authorLabelSnapshot)
    val commentsBySyncId = remember(comments) { comments.associateBy { it.syncId } }

    var draft by remember(entry.id) { mutableStateOf("") }
    var editDraft by remember(entry.id) { mutableStateOf("") }
    var replyingTo by remember(entry.id) { mutableStateOf<DiaryComment?>(null) }
    var editingComment by remember(entry.id) { mutableStateOf<DiaryComment?>(null) }
    var deletingComment by remember(entry.id) { mutableStateOf<DiaryComment?>(null) }
    var isSending by remember(entry.id) { mutableStateOf(false) }
    var commentError by remember(entry.id) { mutableStateOf<String?>(null) }

    // 未选身份点发送时：暂存草稿与回复目标，选完身份后自动提交
    var showIdentityGate by remember(entry.id) { mutableStateOf(false) }
    var pendingSendBody by remember(entry.id) { mutableStateOf<String?>(null) }
    var pendingSendReplyTo by remember(entry.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(focusCommentInput, entry.id) {
        if (focusCommentInput) {
            delay(180)
            runCatching {
                commentFocusRequester.requestFocus()
                keyboardController?.show()
            }
        }
    }

    fun submitWithMember(body: String, replyTo: String?, memberSyncId: String?) {
        if (isSending) return
        isSending = true
        commentError = null
        scope.launch {
            val ok = runCatching { onAddComment(body, replyTo, memberSyncId) }.getOrDefault(false)
            isSending = false
            if (ok) {
                draft = ""
                replyingTo = null
                pendingSendBody = null
                pendingSendReplyTo = null
                keyboardController?.hide()
            } else {
                commentError = "发送失败：该日记可能已被其他设备同步删除"
            }
        }
    }

    fun handleSendTap() {
        if (isSending) return
        val editTarget = editingComment
        if (editTarget != null) {
            val trimmedEdit = editDraft.trim()
            if (trimmedEdit.isEmpty()) return
            isSending = true
            commentError = null
            scope.launch {
                val ok = runCatching { onEditComment(editTarget.syncId, trimmedEdit) }.getOrDefault(false)
                isSending = false
                if (ok) {
                    editDraft = ""
                    editingComment = null
                    keyboardController?.hide()
                } else {
                    commentError = "保存失败：该评论可能已被其他设备同步删除"
                }
            }
            return
        }
        val trimmed = draft.trim()
        if (trimmed.isEmpty()) return
        val current = activeMember
        if (current == null) {
            pendingSendBody = trimmed
            pendingSendReplyTo = replyingTo?.syncId
            showIdentityGate = true
            return
        }
        submitWithMember(trimmed, replyingTo?.syncId, current.syncId)
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding(),
        ) {
            // 顶部栏：作者/日期 + 编辑 + 关闭
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 4.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    if (authorName.isNotBlank()) {
                        FamilyMemberAvatar(
                            member = authorMember,
                            fallbackLabel = authorName,
                            photoStore = photoStore,
                            size = 34.dp,
                            decorative = true,
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = if (authorName.isNotBlank()) authorName else Formatters.date(entryDate),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (authorName.isNotBlank()) {
                                "${Formatters.date(entryDate)} · ${Formatters.ageText(child.birthDay, entryDate)}"
                            } else {
                                Formatters.ageText(child.birthDay, entryDate)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                TextButton(onClick = onEditDiary) {
                    Text("编辑", fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "关闭详情")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
            ) {
                item(key = "diary_body") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!entry.milestone.isNullOrBlank()) {
                            DiaryMilestoneBadge(text = entry.milestone)
                        }
                        if (entry.title.isNotBlank()) {
                            Text(
                                text = entry.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (entry.content.isNotBlank()) {
                            Text(
                                text = entry.content,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                            )
                        }
                        if (galleryItems.isNotEmpty()) {
                            DiaryMediaGrid(
                                items = galleryItems,
                                photoStore = photoStore,
                                onMediaClick = onPhotoClick,
                            )
                        }
                    }
                }

                item(key = "comments_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Text(
                            text = "家人评论（${comments.size}）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (comments.isEmpty()) {
                    item(key = "comments_empty") {
                        Text(
                            text = "还没有家人评论，写一句温暖的留言吧～",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                } else {
                    items(comments, key = { it.syncId }) { comment ->
                        val cMember = comment.authorMemberSyncId?.let(membersBySyncId::get)
                        val cAuthor = FamilyRole.resolveDisplayName(cMember, comment.authorLabelSnapshot).ifBlank { "家人" }
                        val parentComment = comment.replyToSyncId?.let(commentsBySyncId::get)
                        val replyMember = parentComment?.authorMemberSyncId?.let(membersBySyncId::get)
                        val replyTargetName = parentComment?.let {
                            FamilyRole.resolveDisplayName(replyMember, it.authorLabelSnapshot).ifBlank { "家人" }
                        }
                        val isReply = comment.replyToSyncId != null
                        var commentMenuExpanded by remember(comment.syncId) { mutableStateOf(false) }

                        val detailDensity = LocalDensity.current
                        val detailAvatarSize = 26.dp
                        val detailAvatarPx = with(detailDensity) { detailAvatarSize.toPx() }
                        var detailAvatarTopDp by remember(comment.syncId) { mutableStateOf(0.dp) }
                        val replyColor = MaterialTheme.colorScheme.primary
                        val mutedReplyColor = MaterialTheme.colorScheme.onSurfaceVariant
                        val bodyColor = MaterialTheme.colorScheme.onSurface
                        val formattedDetailComment = remember(isReply, parentComment?.syncId, replyTargetName, comment.body, replyColor, mutedReplyColor, bodyColor) {
                            buildAnnotatedString {
                                if (isReply) {
                                    if (parentComment != null) {
                                        withStyle(SpanStyle(color = replyColor, fontWeight = FontWeight.Medium)) {
                                            append("回复 ")
                                        }
                                        appendInlineContent("detail_reply_avatar", "[${replyTargetName ?: "家人"}]")
                                        append(" ")
                                    } else {
                                        withStyle(SpanStyle(color = mutedReplyColor, fontWeight = FontWeight.Medium)) {
                                            append("回复 原评论已删除：")
                                        }
                                    }
                                }
                                withStyle(SpanStyle(color = bodyColor)) {
                                    append(comment.body)
                                }
                            }
                        }
                        val detailReplyInlineContent = remember(replyMember, replyTargetName, photoStore) {
                            if (parentComment != null) {
                                mapOf(
                                    "detail_reply_avatar" to InlineTextContent(
                                        placeholder = Placeholder(
                                            width = 18.sp,
                                            height = 18.sp,
                                            placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
                                        ),
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.fillMaxSize(),
                                        ) {
                                            FamilyMemberAvatar(
                                                member = replyMember,
                                                fallbackLabel = replyTargetName.orEmpty(),
                                                photoStore = photoStore,
                                                size = 18.dp,
                                                decorative = true,
                                            )
                                        }
                                    },
                                )
                            } else {
                                emptyMap()
                            }
                        }
                        val timeLabel = Formatters.dateTime(comment.createdAt)
                        val isCustomAuthor = cMember == null ||
                            FamilyRole.byCode(cMember.roleCode) == FamilyRole.CUSTOM ||
                            !cMember.avatarPath.isNullOrBlank()
                        val footerMeta = if (isCustomAuthor && cAuthor.isNotBlank()) {
                            "$cAuthor · $timeLabel"
                        } else {
                            timeLabel
                        }
                        val accessibleDetailText = if (isReply) {
                            "$cAuthor 回复 ${replyTargetName ?: "原评论已删除"}：${comment.body}，$timeLabel"
                        } else {
                            "$cAuthor：${comment.body}，$timeLabel"
                        }
                        Surface(
                            onClick = {
                                editingComment = null
                                replyingTo = comment
                                scope.launch {
                                    delay(80)
                                    runCatching {
                                        commentFocusRequester.requestFocus()
                                        keyboardController?.show()
                                    }
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics {
                                    contentDescription = accessibleDetailText
                                    onClick(label = "回复", action = null)
                                },
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Top,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    FamilyMemberAvatar(
                                        member = cMember,
                                        fallbackLabel = cAuthor,
                                        photoStore = photoStore,
                                        size = detailAvatarSize,
                                        decorative = true,
                                        modifier = Modifier.padding(top = detailAvatarTopDp),
                                    )
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(
                                            text = formattedDetailComment,
                                            inlineContent = detailReplyInlineContent,
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                lineHeight = 22.sp,
                                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                                                lineHeightStyle = LineHeightStyle(
                                                    alignment = LineHeightStyle.Alignment.Center,
                                                    trim = LineHeightStyle.Trim.None,
                                                ),
                                            ),
                                            onTextLayout = { layout ->
                                                if (layout.lineCount > 0) {
                                                    val lineCenterPx = (layout.getLineTop(0) + layout.getLineBottom(0)) / 2f
                                                    val topPx = (lineCenterPx - detailAvatarPx / 2f).coerceAtLeast(0f)
                                                    detailAvatarTopDp = with(detailDensity) { topPx.toDp() }
                                                }
                                            },
                                        )
                                        Text(
                                            text = footerMeta,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Box {
                                    IconButton(
                                        onClick = { commentMenuExpanded = true },
                                        modifier = Modifier.size(32.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.MoreVert,
                                            contentDescription = "评论操作",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = commentMenuExpanded,
                                        onDismissRequest = { commentMenuExpanded = false },
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("回复") },
                                            onClick = {
                                                commentMenuExpanded = false
                                                editingComment = null
                                                replyingTo = comment
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("编辑评论") },
                                            onClick = {
                                                commentMenuExpanded = false
                                                replyingTo = null
                                                editingComment = comment
                                                editDraft = comment.body
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("删除评论", color = MaterialTheme.colorScheme.error) },
                                            onClick = {
                                                commentMenuExpanded = false
                                                deletingComment = comment
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // 底部评论输入栏
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                val activeContextBanner = when {
                    editingComment != null -> "正在编辑评论"
                    replyingTo != null -> {
                        val r = replyingTo!!
                        val rName = FamilyRole.resolveDisplayName(
                            r.authorMemberSyncId?.let(membersBySyncId::get),
                            r.authorLabelSnapshot,
                        ).ifBlank { "家人" }
                        "回复 $rName"
                    }
                    else -> null
                }
                if (activeContextBanner != null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = activeContextBanner,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                if (editingComment != null) editDraft = ""
                                editingComment = null
                                replyingTo = null
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) {
                            Text("取消", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                        }
                    }
                }
                if (commentError != null) {
                    Text(
                        text = commentError!!,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(start = 40.dp),
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Bottom,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    // 固定左侧 32dp 槽位 + 48dp 底部操作带中线对齐，多行输入与切换编辑态绝不横跳或上浮
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .width(32.dp)
                            .height(48.dp),
                    ) {
                        if (editingComment != null) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        } else if (activeMember != null) {
                            FamilyMemberAvatar(
                                member = activeMember,
                                photoStore = photoStore,
                                size = 32.dp,
                                decorative = true,
                            )
                        } else {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Person,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                    val activeInputText = if (editingComment != null) editDraft else draft
                    OutlinedTextField(
                        value = activeInputText,
                        onValueChange = {
                            if (it.length <= 500) {
                                if (editingComment != null) editDraft = it else draft = it
                                commentError = null
                            }
                        },
                        enabled = !isSending,
                        placeholder = {
                            Text(
                                text = when {
                                    editingComment != null -> "修改评论内容…"
                                    replyingTo != null -> "输入回复内容…"
                                    activeMember != null -> "以「${activeMember.displayName}」发表评论…"
                                    else -> "写一句温暖的评论…"
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        maxLines = 3,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(commentFocusRequester),
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.height(48.dp),
                    ) {
                        Button(
                            onClick = ::handleSendTap,
                            enabled = !isSending && activeInputText.trim().isNotEmpty(),
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                            modifier = Modifier.height(40.dp),
                        ) {
                            Text(
                                text = if (editingComment != null) "保存" else "发送",
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }

    deletingComment?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingComment = null },
            title = { Text("删除这条评论？") },
            text = { Text("删除后会同步到家庭云端，无法恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val sid = target.syncId
                        deletingComment = null
                        if (editingComment?.syncId == sid) {
                            editingComment = null
                            draft = ""
                        }
                        if (replyingTo?.syncId == sid) {
                            replyingTo = null
                        }
                        scope.launch { onDeleteComment(sid) }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { deletingComment = null }) { Text("取消") }
            },
        )
    }

    if (showIdentityGate) {
        FamilyIdentityPickerSheet(
            title = "先选一下你是宝宝的谁",
            subtitle = "选好身份后，刚刚写好的评论会自动发出。",
            members = familyMembers,
            activeMemberSyncId = activeMember?.syncId,
            photoStore = photoStore,
            onSelectExisting = { member ->
                showIdentityGate = false
                val picked = onSelectExistingIdentity(member)
                val body = pendingSendBody
                if (!body.isNullOrBlank()) {
                    submitWithMember(body, pendingSendReplyTo, picked.syncId)
                }
            },
            onSelectPresetRole = { role ->
                showIdentityGate = false
                scope.launch {
                    val picked = onSelectPresetIdentity(role)
                    val body = pendingSendBody
                    if (!body.isNullOrBlank()) {
                        submitWithMember(body, pendingSendReplyTo, picked.syncId)
                    }
                }
            },
            onCreateCustomRole = { role, customName ->
                showIdentityGate = false
                scope.launch {
                    val picked = onCreateCustomIdentity(role, customName)
                    val body = pendingSendBody
                    if (!body.isNullOrBlank()) {
                        submitWithMember(body, pendingSendReplyTo, picked.syncId)
                    }
                }
            },
            onDismiss = {
                showIdentityGate = false
                pendingSendBody = null
                pendingSendReplyTo = null
            },
        )
    }
}

@Composable
private fun DiaryMilestoneBadge(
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MilestonePickerSheet(
    currentMilestone: String,
    onOpenAgeGuide: () -> Unit,
    onSelectMilestone: (String) -> Unit,
    onClearMilestone: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var customDraft by remember(currentMilestone) { mutableStateOf(currentMilestone) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "添加成长里程碑",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = AppTheme.colors.brandContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenAgeGuide),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Icon(
                        imageVector = JournalIcons.MilestoneStar,
                        contentDescription = null,
                        tint = AppTheme.colors.brandText,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "按当天月龄挑选里程碑",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = AppTheme.colors.brandText,
                        )
                        Text(
                            text = "对照发育阶段指南，勾选宝宝的新本领",
                            style = MaterialTheme.typography.labelSmall,
                            color = AppTheme.colors.brandText.copy(alpha = 0.8f),
                        )
                    }
                    Icon(
                        imageVector = JournalIcons.ChevronRight,
                        contentDescription = null,
                        tint = AppTheme.colors.brandText,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "常用里程碑",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Milestones.PRESETS.forEach { tag ->
                        val selected = currentMilestone == tag
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectMilestone(tag) },
                            label = { Text(tag, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "自定义里程碑",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedTextField(
                        value = customDraft,
                        onValueChange = { if (it.length <= 24) customDraft = it },
                        placeholder = { Text("例如：第一次叫妈妈") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = {
                            val trimmed = customDraft.trim()
                            if (trimmed.isNotBlank()) onSelectMilestone(trimmed)
                        },
                        enabled = customDraft.isNotBlank(),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("确定")
                    }
                }
            }

            if (currentMilestone.isNotBlank()) {
                TextButton(
                    onClick = onClearMilestone,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text("移除当前里程碑")
                }
            }
        }
    }
}
