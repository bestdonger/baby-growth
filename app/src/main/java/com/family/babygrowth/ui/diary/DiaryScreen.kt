package com.family.babygrowth.ui.diary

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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.family.babygrowth.AppContainer
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.Milestones
import com.family.babygrowth.data.PhotoStore
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.ui.components.ChildSwitcherChip
import com.family.babygrowth.ui.components.DatePickerField
import com.family.babygrowth.ui.components.EmptyPlaceholder
import com.family.babygrowth.ui.components.PhotoStrip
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
    val displayedDiaryEntries = remember(entries, searchQuery, zone) {
        DiarySearchHelper.filter(entries, searchQuery, zone)
    }
    val displayedMilestoneEntries = remember(milestoneEntries, searchQuery, zone) {
        DiarySearchHelper.filter(milestoneEntries, searchQuery, zone)
    }
    val wallLayout = remember(entries, child.birthDay) {
        DiaryGalleryHelper.buildWallLayout(entries, child.birthDay)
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
    BackHandler(enabled = searchOpen && viewerSession == null && !showEditor && deletingEntry == null) {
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

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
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
                        TextButton(onClick = { showKeepsakeMenu = true }) {
                            Text("制作海报", fontWeight = FontWeight.SemiBold)
                        }
                        androidx.compose.material3.DropdownMenu(
                            expanded = showKeepsakeMenu,
                            onDismissRequest = { showKeepsakeMenu = false },
                        ) {
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text("成长年鉴高清长图（0–12月）") },
                                onClick = {
                                    showKeepsakeMenu = false
                                    onOpenYearbook()
                                },
                            )
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text("生成宝宝成长纪念卡") },
                                onClick = {
                                    showKeepsakeMenu = false
                                    onOpenShareCard()
                                },
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editing = null
                    prefillMilestone = ""
                    showEditor = true
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Icon(Icons.Default.Add, contentDescription = "写日记")
            }
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            PrimaryTabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.background,
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { scope.launch { pagerState.animateScrollToPage(0) } },
                    text = { Text("日记 (${entries.size})") },
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { scope.launch { pagerState.animateScrollToPage(1) } },
                    text = { Text("里程碑 (${milestoneEntries.size})") },
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = {
                        if (searchOpen) {
                            searchQuery = ""
                            searchOpen = false
                            pendingSearchFocus = false
                            keyboardController?.hide()
                            focusManager.clearFocus()
                        }
                        scope.launch { pagerState.animateScrollToPage(2) }
                    },
                    text = { Text("照片墙 (${wallLayout.photos.size})") },
                )
            }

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
                    placeholder = { Text("搜标题、正文、里程碑或日期", maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
                        bottom = 88.dp,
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
                                                AsyncImage(
                                                    model = container.photoStore.fileOfOrNull(item.path),
                                                    contentDescription = item.caption,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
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
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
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
                                    editing = mem.entry to mem.photos
                                    prefillMilestone = ""
                                    showEditor = true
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
                                    else -> "点右下角 + 号，记录宝宝的照片、第一次翻身或自定义里程碑吧。"
                                },
                            )
                        }
                    } else {
                        items(filtered, key = { it.first.id }) { (entry, photos) ->
                            val isCardHighlighted = highlightedEntryId == entry.id
                            val cardBorder by animateColorAsState(
                                targetValue = if (isCardHighlighted) MaterialTheme.colorScheme.primary else Color.Transparent,
                                label = "card_highlight",
                            )
                            DiaryCard(
                                child = child,
                                entry = entry,
                                photos = photos,
                                photoStore = container.photoStore,
                                highlightBorderColor = cardBorder,
                                onClick = {
                                    editing = entry to photos
                                    showEditor = true
                                },
                                onPhotoClick = { photoIndex ->
                                    val gallery = DiaryGalleryHelper.buildEntryGallery(entry, photos, child.birthDay)
                                    if (gallery.isNotEmpty()) {
                                        viewerSession = PhotoViewerSession(
                                            photos = gallery,
                                            initialIndex = photoIndex.coerceIn(0, gallery.lastIndex),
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

    // 删除日记二次确认弹窗
    deletingEntry?.let { (entry, photos) ->
        val dateStr = Formatters.date(Instant.ofEpochMilli(entry.time).atZone(ZoneId.systemDefault()).toLocalDate())
        val summaryParts = buildList {
            add(dateStr)
            if (entry.title.isNotBlank()) add("「${entry.title}」")
            else if (!entry.milestone.isNullOrBlank()) add("★ ${entry.milestone}")
            if (photos.isNotEmpty()) add("含 ${photos.size} 张照片")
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
                val pair = entries.firstOrNull { it.first.id == achieved.id }
                if (pair != null) {
                    editing = pair
                    prefillMilestone = ""
                    showEditor = true
                }
            },
        )
    }

    if (showEditor) {
        DiaryEditorSheet(
            childId = child.id,
            childBirthDay = child.birthDay,
            initial = editing,
            prefillMilestone = if (editing == null) prefillMilestone else "",
            allChildEntries = entries.map { it.first },
            photoStore = container.photoStore,
            onCleanupDraftPhotos = container.repo::scheduleCleanupUnreferencedPhotos,
            onDismiss = {
                showEditor = false
                editing = null
                prefillMilestone = ""
            },
            onSave = { entry, paths ->
                container.repo.saveDiary(entry, paths)
            },
            onSaveSucceeded = {
                showEditor = false
                editing = null
                prefillMilestone = ""
            },
        )
    }

    viewerSession?.let { session ->
        DiaryPhotoViewerDialog(
            session = session,
            photoStore = container.photoStore,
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
    onDismiss: (Int) -> Unit,
    onJumpToEntry: ((Long, String) -> Unit)? = null,
) {
    val initialPage = session.initialIndex.coerceIn(0, (session.photos.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(initialPage = initialPage) { session.photos.size }
    var activePageZoomed by remember { mutableStateOf(false) }
    var showOverlay by remember { mutableStateOf(true) }

    LaunchedEffect(pagerState.currentPage) {
        activePageZoomed = false
    }

    fun resolveDismissIndex(): Int {
        val page = if (pagerState.isScrollInProgress) pagerState.currentPage else pagerState.settledPage
        return page.coerceIn(0, (session.photos.size - 1).coerceAtLeast(0))
    }

    Dialog(
        onDismissRequest = { onDismiss(resolveDismissIndex()) },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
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

            // 顶部信息栏：页码 + 关闭按钮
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
                        .background(Color.Black.copy(alpha = 0.55f))
                        .statusBarsPadding()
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

            // 底部说明栏：日期/月龄/里程碑 + 照片墙模式直达原日记
            val currentItem = session.photos.getOrNull(pagerState.currentPage)
            AnimatedVisibility(
                visible = showOverlay && currentItem != null && (currentItem.caption.isNotBlank() || onJumpToEntry != null),
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.68f))
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                ) {
                    Text(
                        text = currentItem?.caption.orEmpty(),
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (onJumpToEntry != null && currentItem != null) {
                        Surface(
                            onClick = { onJumpToEntry(currentItem.entryId, currentItem.entrySyncId) },
                            shape = RoundedCornerShape(999.dp),
                            color = Color.White.copy(alpha = 0.18f),
                        ) {
                            Text(
                                text = "看原日记 ›",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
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

@Composable
private fun DiaryCard(
    child: Child,
    entry: DiaryEntry,
    photos: List<Photo>,
    photoStore: PhotoStore,
    highlightBorderColor: Color,
    onClick: () -> Unit,
    onPhotoClick: (Int) -> Unit,
    onDelete: () -> Unit,
) {
    val entryDate = Instant.ofEpochMilli(entry.time).atZone(ZoneId.systemDefault()).toLocalDate()
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = if (highlightBorderColor != Color.Transparent) {
            BorderStroke(2.dp, highlightBorderColor)
        } else {
            BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            Formatters.date(entryDate),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            Formatters.ageText(child.birthDay, entryDate),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (!entry.milestone.isNullOrBlank()) {
                    StatusBadge(text = "★ ${entry.milestone}", fg = AppTheme.colors.brandText, bg = AppTheme.colors.brandContainer)
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "删除", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (entry.title.isNotBlank()) {
                Text(entry.title, style = MaterialTheme.typography.titleMedium)
            }
            if (entry.content.isNotBlank()) {
                Text(entry.content, style = MaterialTheme.typography.bodyMedium)
            }
            if (photos.isNotEmpty()) {
                DiaryPhotoGrid(
                    paths = photos.map { it.path },
                    photoStore = photoStore,
                    onPhotoClick = onPhotoClick,
                )
            }
        }
    }
}

@Composable
private fun DiaryPhotoGrid(
    paths: List<String>,
    photoStore: PhotoStore,
    onPhotoClick: (Int) -> Unit,
) {
    if (paths.isEmpty()) return
    when (paths.size) {
        1 -> {
            val p = paths.first()
            AsyncImage(
                model = photoStore.fileOfOrNull(p),
                contentDescription = "日记照片",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .widthIn(max = 260.dp)
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onPhotoClick(0) },
            )
        }

        2 -> {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                paths.forEachIndexed { idx, p ->
                    AsyncImage(
                        model = photoStore.fileOfOrNull(p),
                        contentDescription = "日记照片",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onPhotoClick(idx) },
                    )
                }
            }
        }

        4 -> {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.widthIn(max = 280.dp).fillMaxWidth(),
            ) {
                paths.chunked(2).forEachIndexed { rowIdx, row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        row.forEachIndexed { colIdx, p ->
                            val idx = rowIdx * 2 + colIdx
                            AsyncImage(
                                model = photoStore.fileOfOrNull(p),
                                contentDescription = "日记照片",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onPhotoClick(idx) },
                            )
                        }
                    }
                }
            }
        }

        else -> {
            val shown = paths.take(9)
            val extraCount = paths.size - shown.size
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                shown.chunked(3).forEachIndexed { rowIdx, row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        row.forEachIndexed { colIdx, p ->
                            val idx = rowIdx * 3 + colIdx
                            val isLastOverflow = extraCount > 0 && rowIdx == 2 && colIdx == 2
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onPhotoClick(idx) },
                            ) {
                                AsyncImage(
                                    model = photoStore.fileOfOrNull(p),
                                    contentDescription = "日记照片",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                if (isLastOverflow) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color.Black.copy(alpha = 0.55f)),
                                    ) {
                                        Text(
                                            text = "+$extraCount",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White,
                                        )
                                    }
                                }
                            }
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
    prefillMilestone: String = "",
    allChildEntries: List<DiaryEntry> = emptyList(),
    photoStore: PhotoStore,
    onCleanupDraftPhotos: (List<String>) -> Unit,
    onDismiss: () -> Unit,
    onSave: suspend (DiaryEntry, List<String>) -> Boolean,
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

    var date by remember(initial) { mutableStateOf(initialDate) }
    var title by remember(initial) { mutableStateOf(initialTitle) }
    var content by remember(initial) { mutableStateOf(initialContent) }
    var milestone by remember(initial, prefillMilestone) { mutableStateOf(initialMilestone) }
    var showMilestonePicker by remember(initial) { mutableStateOf(false) }
    var photoPaths by remember(initial) { mutableStateOf(initialPhotos) }

    val draftAdded = remember(initial) { mutableSetOf<String>() }
    var savedSuccessfully by remember(initial) { mutableStateOf(false) }
    var importingPhotos by remember(initial) { mutableStateOf(false) }
    var isSaving by remember(initial) { mutableStateOf(false) }
    var allowSheetHide by remember(initial) { mutableStateOf(false) }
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
    )

    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target ->
            if (target == SheetValue.Hidden) {
                when {
                    isSaving || importingPhotos -> false
                    hasUnsavedChanges && !allowSheetHide -> {
                        showDiscardConfirm = true
                        false
                    }
                    else -> true
                }
            } else {
                true
            }
        },
    )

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
            allowSheetHide = true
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
            val imported = mutableListOf<String>()
            var failedCount = 0
            var committedBatch = false
            try {
                for (uri in cappedUris) {
                    val path = photoStore.importFromUri(uri)
                    if (path == null) {
                        failedCount++
                    } else {
                        imported.add(path)
                    }
                }
                if (isActive) {
                    draftAdded.addAll(imported)
                    photoPaths = photoPaths + imported
                    committedBatch = true
                    val extraNote = if (skippedExtra > 0) "（单次最多导入 $maxPerBatch 张，已忽略多余 $skippedExtra 张）" else ""
                    importNotice = when {
                        failedCount > 0 && imported.isNotEmpty() ->
                            "已添加 ${imported.size} 张，${failedCount} 张导入失败（文件可能损坏或过大）$extraNote"
                        failedCount > 0 ->
                            "所选 ${failedCount} 张照片导入失败，请重试$extraNote"
                        skippedExtra > 0 ->
                            "已添加 ${imported.size} 张$extraNote"
                        else -> null
                    }
                }
            } finally {
                if (!committedBatch && imported.isNotEmpty()) {
                    val leftover = imported.toList()
                    imported.clear()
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
        if (PhotoLibraryPermissionHelper.hasAnyReadAccess(editorContext)) {
            showSlidePhotoSheet = true
        } else {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }

    ModalBottomSheet(onDismissRequest = ::requestClose, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (initial == null) "记录成长瞬间" else "编辑日记", style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = ::requestClose, enabled = !isSaving && !importingPhotos) {
                    Icon(Icons.Default.Close, contentDescription = "关闭编辑器")
                }
            }

            DatePickerField(
                label = "日期",
                date = date,
                onDateChange = { date = it },
                enabled = !isSaving,
            )

            OutlinedTextField(
                value = title,
                onValueChange = { title = it; saveError = null },
                label = { Text("标题（可选）") },
                singleLine = true,
                enabled = !isSaving,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = content,
                onValueChange = { content = it; saveError = null },
                label = { Text("写点什么…") },
                minLines = 3,
                maxLines = 6,
                enabled = !isSaving,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "里程碑标签",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { if (!isSaving) showMilestonePicker = true },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text("按月龄选", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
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
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Milestones.PRESETS.forEach { tag ->
                    FilterChip(
                        selected = milestone == tag,
                        onClick = { if (!isSaving) milestone = if (milestone == tag) "" else tag },
                        label = { Text(tag, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }
            OutlinedTextField(
                value = milestone,
                onValueChange = { milestone = it; saveError = null },
                label = { Text("自定义里程碑（可选）", maxLines = 1) },
                placeholder = {
                    Text(
                        text = "如：第一次翻身、第一次啃脚丫",
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                },
                singleLine = true,
                enabled = !isSaving,
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                if (importingPhotos) "照片（正在导入，请稍候…）" else "照片（${photoPaths.size}张）",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PhotoStrip(
                paths = photoPaths,
                photoStore = photoStore,
                onRemove = if (isSaving || importingPhotos) null else { p ->
                    photoPaths = photoPaths - p
                    if (draftAdded.remove(p)) onCleanupDraftPhotos(listOf(p))
                },
                onAddClick = if (isSaving || importingPhotos) null else {
                    {
                        if (PhotoLibraryPermissionHelper.hasAnyReadAccess(editorContext)) {
                            showSlidePhotoSheet = true
                        } else {
                            photoPermLauncher.launch(PhotoLibraryPermissionHelper.requiredPermissions())
                        }
                    }
                },
            )

            importNotice?.let { notice ->
                Text(
                    text = notice,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            saveError?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Button(
                onClick = {
                    if (isSaving || importingPhotos) return@Button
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
                    editorScope.launch {
                        val saveJob = coroutineContext[Job]
                        val ok = withContext(NonCancellable) {
                            val saved = runCatching { onSave(entry, pathsSnapshot) }.getOrDefault(false)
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
                                allowSheetHide = true
                                onSaveSucceeded()
                            }
                        } else {
                            isSaving = false
                            if (isActive) {
                                saveError = "保存失败：该日记可能已被其他设备删除或覆盖，草稿已为你保留。"
                            }
                        }
                    }
                },
                enabled = !isSaving && !importingPhotos &&
                    (title.isNotBlank() || content.isNotBlank() || milestone.isNotBlank() || photoPaths.isNotEmpty()),
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(if (isSaving) "保存中…" else "保存日记")
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = {
                showDiscardConfirm = false
                editorScope.launch { if (!sheetState.isVisible) sheetState.show() }
            },
            title = { Text("放弃未保存的修改？") },
            text = { Text("当前编辑的内容或新添加的照片尚未保存，关闭后将不会保留。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardConfirm = false
                        allowSheetHide = true
                        scheduleDraftCleanup()
                        onDismiss()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("放弃并关闭") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDiscardConfirm = false
                        editorScope.launch { if (!sheetState.isVisible) sheetState.show() }
                    },
                ) { Text("继续编辑") }
            },
        )
    }

    if (showSlidePhotoSheet) {
        SlideSelectPhotoSheet(
            maxSelection = 9,
            onConfirm = { uris ->
                showSlidePhotoSheet = false
                importSelectedUris(uris)
            },
            onOpenSystemPicker = {
                showSlidePhotoSheet = false
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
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
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    androidx.compose.ui.graphics.Brush.linearGradient(
                        listOf(sem.heroGradientStart.copy(alpha = 0.55f), sem.heroGradientEnd.copy(alpha = 0.35f))
                    )
                )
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
