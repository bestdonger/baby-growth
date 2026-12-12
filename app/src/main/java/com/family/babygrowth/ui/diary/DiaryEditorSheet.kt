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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import com.family.babygrowth.data.ImportedMediaSourceStore
import com.family.babygrowth.data.MediaHashBackfillTarget
import com.family.babygrowth.data.MediaSourceIndexState
import com.family.babygrowth.data.MediaSourceMeta
import com.family.babygrowth.data.Milestones
import com.family.babygrowth.data.CaptureTime
import com.family.babygrowth.data.readCapture
import com.family.babygrowth.data.PhotoStore
import com.family.babygrowth.data.UsedMediaMatcher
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlin.math.roundToInt

internal const val DIARY_MEDIA_MAX_PICK_COUNT = 20
private const val PHOTO_IMPORT_CONCURRENCY = 3

private data class ActiveImportItem(
    val taskId: String,
    val uri: Uri,
    val isVideo: Boolean,
    val knownIsVideo: Boolean? = null,
    val selectionOrder: Long = 0L,
    val durationMs: Long = 0L,
    val knownMeta: MediaSourceMeta? = null,
    val progress: Float = 0f,
)

private sealed interface PhotoFilmstripEntry {
    val sortOrder: Long
    val key: String

    data class Committed(
        val path: String,
        override val sortOrder: Long,
        override val key: String,
    ) : PhotoFilmstripEntry

    data class Pending(
        val item: ActiveImportItem,
        override val sortOrder: Long,
        override val key: String,
    ) : PhotoFilmstripEntry
}

private sealed interface VideoFilmstripEntry {
    val sortOrder: Long
    val key: String

    data class Committed(
        val video: DiaryVideo,
        override val sortOrder: Long,
        override val key: String,
    ) : VideoFilmstripEntry

    data class Pending(
        val item: ActiveImportItem,
        override val sortOrder: Long,
        override val key: String,
    ) : VideoFilmstripEntry
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun DiaryEditorSheet(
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
    mediaSourceStore: ImportedMediaSourceStore? = null,
    otherSavedMediaPaths: Set<String> = emptySet(),
    savedMediaLoaded: Boolean = true,
    onCleanupDraftPhotos: (List<String>) -> Unit,
    onDismiss: () -> Unit,
    onSave: suspend (DiaryEntry, List<String>, List<String>, Set<String>, List<DiaryVideo>, Set<String>, String?, Boolean, Boolean, Map<String, CaptureTime>) -> Boolean,
    onSaveSucceeded: () -> Unit,
) {
    val initialDate = remember(initial) {
        initial?.first?.effectiveCreatedAt()?.let {
            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate()
        } ?: LocalDate.now()
    }
    val initialTitle = remember(initial) { initial?.first?.title ?: "" }
    val initialContent = remember(initial) { initial?.first?.content ?: "" }
    val initialMilestone = remember(initial, prefillMilestone) {
        initial?.first?.milestone ?: prefillMilestone
    }
    val initialPhotos = remember(initial) { initial?.second?.map { it.path } ?: emptyList() }
    val initialPhotoSet = remember(initial) { initialPhotos.toSet() }
    val initialVideoList = remember(initial) { initialVideos }
    val initialVideoSyncIds = remember(initial) { initialVideos.map { it.syncId }.filter { it.isNotBlank() }.toSet() }
    val membersBySyncId = remember(familyMembers) { familyMembers.associateBy { it.syncId } }

    val editorDraftKey = "${childId}_${initial?.first?.id ?: 0L}_${prefillMilestone}"
    var date by remember(initial) { mutableStateOf(initialDate) }
    var title by androidx.compose.runtime.saveable.rememberSaveable(editorDraftKey) { mutableStateOf(initialTitle) }
    var content by androidx.compose.runtime.saveable.rememberSaveable(editorDraftKey) { mutableStateOf(initialContent) }
    var milestone by androidx.compose.runtime.saveable.rememberSaveable(editorDraftKey) { mutableStateOf(initialMilestone) }
    var showDatePicker by remember(initial) { mutableStateOf(false) }
    var showMilestoneSheet by remember(initial) { mutableStateOf(false) }
    var showMilestonePicker by remember(initial) { mutableStateOf(false) }
    var photoPaths by remember(initial) { mutableStateOf(initialPhotos) }
    var explicitlyRemovedPhotoPaths by remember(initial) { mutableStateOf<Set<String>>(emptySet()) }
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
    val captureByPath = remember(initial) { mutableMapOf<String, CaptureTime>() }
    val draftSourceMetaByPath = remember(initial) { mutableStateMapOf<String, MediaSourceMeta>() }
    val pendingHashBackfillByPath = remember(initial) { mutableMapOf<String, MediaHashBackfillTarget>() }
    val photoSelectionOrder = remember(initial) { mutableMapOf<String, Long>() }
    val videoSelectionOrder = remember(initial) { mutableMapOf<DiaryVideo, Long>() }
    val selectionOrderCounter = remember(initial) { java.util.concurrent.atomic.AtomicLong(1L) }
    var activeImports by remember(initial) { mutableStateOf<List<ActiveImportItem>>(emptyList()) }
    var preparingPickBatchCount by remember(initial) { mutableIntStateOf(0) }
    val activeImportJobs = remember(initial) { mutableMapOf<String, Job>() }
    val prepImportJobs = remember(initial) { mutableSetOf<Job>() }
    val inFlightContentKeys = remember(initial) {
        java.util.Collections.synchronizedSet(HashSet<String>())
    }
    val photoImportSemaphore = remember(initial) { Semaphore(permits = PHOTO_IMPORT_CONCURRENCY) }
    val videoImportSemaphore = remember(initial) { Semaphore(permits = 1) }

    val editorContext = LocalContext.current
    val volumeVersionsPair by produceState(initialValue = false to emptyMap<String, String>(), key1 = editorContext) {
        val loaded = withContext(Dispatchers.IO) {
            ImportedMediaSourceStore.currentVolumeVersions(editorContext)
        }
        value = true to loaded
    }
    val volumeVersionsLoaded = volumeVersionsPair.first
    val volumeVersions = volumeVersionsPair.second
    val fallbackIndexFlow = remember { MutableStateFlow(MediaSourceIndexState(loaded = true)) }
    val mediaIndexState by (mediaSourceStore?.state ?: fallbackIndexFlow).collectAsState()
    LaunchedEffect(mediaSourceStore) {
        mediaSourceStore?.prewarmAsync()
    }
    val isMatcherReady = savedMediaLoaded && volumeVersionsLoaded && (mediaSourceStore == null || mediaIndexState.loaded)
    val usedMediaMatcher = remember(
        photoPaths,
        videoDrafts,
        activeImports,
        otherSavedMediaPaths,
        mediaIndexState.revision,
        draftSourceMetaByPath.size,
        volumeVersions,
    ) {
        val indexEntries = mediaIndexState.entries
        val draftMetas = buildList {
            for (p in photoPaths) {
                (draftSourceMetaByPath[p] ?: indexEntries[p])?.let(::add)
            }
            for (v in videoDrafts) {
                (draftSourceMetaByPath[v.videoPath] ?: indexEntries[v.videoPath])?.let(::add)
            }
            for (pending in activeImports) {
                pending.knownMeta?.let(::add)
            }
        }
        val savedMetas = buildList {
            for (p in otherSavedMediaPaths) {
                indexEntries[p]?.let(::add)
            }
        }
        UsedMediaMatcher.build(
            draftMetas = draftMetas,
            savedMetas = savedMetas,
            volumeVersions = volumeVersions,
        )
    }
    val latestUsedMediaMatcher by rememberUpdatedState(usedMediaMatcher)

    fun isAlreadyInCommittedOrSaved(meta: MediaSourceMeta, vols: Map<String, String>): Boolean {
        val rowKey = meta.reliableRowKey(vols)
        val contentKey = meta.verifiedContentKey()
        if (rowKey == null && contentKey == null) return false
        val indexEntries = mediaIndexState.entries
        fun matchesAny(candidate: MediaSourceMeta?): Boolean {
            if (candidate == null) return false
            if (rowKey != null && candidate.reliableRowKey(vols) == rowKey) return true
            if (contentKey != null && candidate.verifiedContentKey() == contentKey) return true
            return false
        }
        for (p in photoPaths) if (matchesAny(draftSourceMetaByPath[p] ?: indexEntries[p])) return true
        for (v in videoDrafts) if (matchesAny(draftSourceMetaByPath[v.videoPath] ?: indexEntries[v.videoPath])) return true
        for (p in otherSavedMediaPaths) if (matchesAny(indexEntries[p])) return true
        return false
    }

    var savedSuccessfully by remember(initial) { mutableStateOf(false) }
    var isSaving by remember(initial) { mutableStateOf(false) }
    var pendingAutoSave by remember(initial) { mutableStateOf(false) }
    var importNotice by remember(initial) { mutableStateOf<String?>(null) }
    var saveError by remember(initial) { mutableStateOf<String?>(null) }
    var showDiscardConfirm by remember(initial) { mutableStateOf(false) }
    val editorScope = rememberCoroutineScope()
    fun hasLiveImports(): Boolean =
        activeImports.isNotEmpty() ||
            preparingPickBatchCount > 0 ||
            activeImportJobs.isNotEmpty() ||
            prepImportJobs.isNotEmpty()
    val isImportingMedia = activeImports.isNotEmpty() || preparingPickBatchCount > 0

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
    ) || videoDrafts != initialVideoList || authorExplicitlyChanged || isImportingMedia

    fun scheduleDraftCleanup() {
        val snapshot = draftAdded.toList()
        draftAdded.clear()
        pendingHashBackfillByPath.clear()
        if (snapshot.isNotEmpty()) {
            onCleanupDraftPhotos(snapshot)
        }
    }

    fun cancelImportItem(taskId: String) {
        // 仅发出取消信号并从 UI 移除占位；各任务独享的 itemInstalled 由任务自身 finally 统一回收，杜绝竞态遗留孤儿文件
        activeImports = activeImports.filterNot { it.taskId == taskId }
        activeImportJobs.remove(taskId)?.cancel()
    }

    fun cancelAllActiveImports() {
        pendingAutoSave = false
        val prepSnapshot = prepImportJobs.toList()
        prepImportJobs.clear()
        prepSnapshot.forEach { it.cancel() }
        val jobSnapshot = activeImportJobs.values.toList()
        activeImportJobs.clear()
        jobSnapshot.forEach { it.cancel() }
        activeImports = emptyList()
        inFlightContentKeys.clear()
    }

    fun requestClose() {
        if (isSaving) return
        if (hasUnsavedChanges) {
            showDiscardConfirm = true
        } else {
            cancelAllActiveImports()
            scheduleDraftCleanup()
            onDismiss()
        }
    }

    // 兜底：若编辑器在非保存中离开组合且未保存成功，先中止所有未完导入并由仓库按数据库引用安全清理未引用临时文件；
    // 若正在保存中离开组合，则交由保存协程的 NonCancellable 分支在提交结果明确后再决定是否清理，绝不误删已提交照片。
    DisposableEffect(initial) {
        onDispose {
            cancelAllActiveImports()
            if (!savedSuccessfully && !isSaving) {
                scheduleDraftCleanup()
            }
        }
    }

    var showSlidePhotoSheet by remember(initial) { mutableStateOf(false) }

    data class PendingMediaImport(
        val uri: android.net.Uri,
        val knownIsVideo: Boolean? = null,
        val knownMeta: MediaSourceMeta? = null,
    )

    fun importPendingMedia(rawItems: List<PendingMediaImport>) {
        if (rawItems.isEmpty() || isSaving) return
        // 用户主动追加新媒体时先取消之前的等待自动保存态，避免追加后意外立刻关闭
        if (pendingAutoSave) pendingAutoSave = false
        importNotice = null
        saveError = null
        val maxPerBatch = DIARY_MEDIA_MAX_PICK_COUNT

        var batchAddedCount = 0
        var batchFailedPhotoCount = 0
        var batchFailedVideoCount = 0
        var batchSkippedDuplicateCount = 0
        var batchSkippedExtraCount = 0
        var batchPausedAutoSave = false
        fun refreshBatchNotice() {
            importNotice = DiaryMediaImportHelper.formatImportNotice(
                addedCount = batchAddedCount,
                failedPhotoCount = batchFailedPhotoCount,
                failedVideoCount = batchFailedVideoCount,
                skippedDuplicateCount = batchSkippedDuplicateCount,
                skippedExtraCount = batchSkippedExtraCount,
                maxPerBatch = maxPerBatch,
                autoSavePausedByFailure = batchPausedAutoSave,
            )
        }

        // 先同步对 URI 去重并 0ms 立即发布占位，冷启动时绝不等待索引/卷版本预热才出图
        val existingUris = activeImports.mapTo(HashSet()) { it.uri.toString() }
        val initialQueued = ArrayList<ActiveImportItem>(minOf(rawItems.size, maxPerBatch))
        for (idx in rawItems.indices) {
            if (initialQueued.size >= maxPerBatch) {
                batchSkippedExtraCount += rawItems.size - idx
                break
            }
            val item = rawItems[idx]
            val uriKey = item.uri.toString()
            if (!existingUris.add(uriKey)) {
                batchSkippedDuplicateCount++
                continue
            }
            initialQueued.add(
                ActiveImportItem(
                    taskId = UUID.randomUUID().toString(),
                    uri = item.uri,
                    isVideo = item.knownIsVideo ?: false,
                    knownIsVideo = item.knownIsVideo,
                    selectionOrder = selectionOrderCounter.getAndIncrement(),
                    durationMs = item.knownMeta?.durationMs ?: 0L,
                    knownMeta = item.knownMeta,
                    progress = 0f,
                )
            )
        }
        if (initialQueued.isEmpty()) {
            refreshBatchNotice()
            return
        }
        activeImports = activeImports + initialQueued
        if (batchSkippedDuplicateCount > 0 || batchSkippedExtraCount > 0) {
            refreshBatchNotice()
        }

        preparingPickBatchCount++
        val prepJob = editorScope.launch {
            val selfJob = coroutineContext[Job]
            try {
                // 系统相册可能在索引或卷版本预热前返回：先在 IO 侧就绪，再基于最新快照构造 matcher
                val effectiveVolumeVersions = if (volumeVersionsLoaded) {
                    volumeVersions
                } else {
                    withContext(Dispatchers.IO) {
                        ImportedMediaSourceStore.currentVolumeVersions(editorContext)
                    }
                }
                val latestIndexEntries = runCatching { mediaSourceStore?.ensureLoaded()?.entries }
                    .getOrNull()
                    ?: mediaIndexState.entries
                val queuedTaskIds = initialQueued.mapTo(HashSet()) { it.taskId }
                val matcherSnapshot = run {
                    val draftMetas = buildList {
                        for (p in photoPaths) (draftSourceMetaByPath[p] ?: latestIndexEntries[p])?.let(::add)
                        for (v in videoDrafts) (draftSourceMetaByPath[v.videoPath] ?: latestIndexEntries[v.videoPath])?.let(::add)
                        for (pending in activeImports) {
                            if (pending.taskId !in queuedTaskIds) pending.knownMeta?.let(::add)
                        }
                    }
                    val savedMetas = buildList {
                        for (p in otherSavedMediaPaths) latestIndexEntries[p]?.let(::add)
                    }
                    UsedMediaMatcher.build(draftMetas, savedMetas, effectiveVolumeVersions)
                }

                val seenRowKeys = activeImports
                    .asSequence()
                    .filter { it.taskId !in queuedTaskIds }
                    .mapNotNull { it.knownMeta?.reliableRowKey(effectiveVolumeVersions) }
                    .toHashSet()
                val survivingItems = ArrayList<ActiveImportItem>(initialQueued.size)
                val duplicateTaskIds = HashSet<String>()
                for (queued in initialQueued) {
                    // 预热期间若已被用户手动点 ✕ 取消则直接跳过
                    if (activeImports.none { it.taskId == queued.taskId }) continue
                    val knownRowKey = queued.knownMeta?.reliableRowKey(effectiveVolumeVersions)
                    if (queued.knownMeta != null) {
                        val dupByRow = (knownRowKey != null && knownRowKey in seenRowKeys) ||
                            matcherSnapshot.match(queued.knownMeta) != null
                        if (dupByRow) {
                            duplicateTaskIds.add(queued.taskId)
                            batchSkippedDuplicateCount++
                            continue
                        }
                    }
                    if (knownRowKey != null) seenRowKeys.add(knownRowKey)
                    survivingItems.add(queued)
                }
                if (duplicateTaskIds.isNotEmpty()) {
                    activeImports = activeImports.filterNot { it.taskId in duplicateTaskIds }
                    refreshBatchNotice()
                }
                if (survivingItems.isEmpty()) return@launch

                // 双通道独立并发：照片 3 并发（硬件 HEIC 内部 2 槽信号量）+ 视频独立队列，视频绝不阻塞照片上屏
                for (queued in survivingItems) {
                    val taskId = queued.taskId
                    val selectionOrder = queued.selectionOrder
                    val itemInstalled = java.util.Collections.synchronizedList(mutableListOf<String>())
                    var reservedContentKey: String? = null

                    val itemJob = editorScope.launch {
                        var committedItem = false
                        try {
                            val resolvedIsVideo = queued.knownIsVideo ?: withContext(Dispatchers.IO) {
                                photoStore.isVideoUri(queued.uri)
                            }
                            if (!isActive || isSaving || activeImports.none { it.taskId == taskId }) return@launch
                            if (resolvedIsVideo != queued.isVideo) {
                                activeImports = activeImports.map { cur ->
                                    if (cur.taskId == taskId) cur.copy(isVideo = resolvedIsVideo) else cur
                                }
                            }

                            // 仅当无可靠 rowKey、已有仅靠内容哈希入库的跨入口记录、或存在并发无 rowKey 任务时才在 worker 内算 SHA-256
                            val knownMeta = queued.knownMeta
                            val hasReliableRow = knownMeta?.reliableRowKey(effectiveVolumeVersions) != null
                            val hasConcurrentNonRowTask = activeImports.any { other ->
                                other.taskId != taskId && other.knownMeta?.reliableRowKey(effectiveVolumeVersions) == null
                            }
                            val needsContentHashCheck = !hasReliableRow ||
                                matcherSnapshot.hasHashOnlyEntries ||
                                latestUsedMediaMatcher.hasHashOnlyEntries ||
                                hasConcurrentNonRowTask ||
                                inFlightContentKeys.isNotEmpty()
                            var sourceMeta = if (knownMeta != null && !needsContentHashCheck) {
                                knownMeta
                            } else {
                                withContext(Dispatchers.IO) {
                                    if (knownMeta != null) {
                                        val sha = if (knownMeta.contentSha256.isBlank()) {
                                            ImportedMediaSourceStore.computeUriSha256(editorContext, queued.uri)
                                        } else {
                                            knownMeta.contentSha256
                                        }
                                        knownMeta.copy(contentSha256 = sha)
                                    } else {
                                        ImportedMediaSourceStore.readMediaSourceMeta(
                                            context = editorContext,
                                            uri = queued.uri,
                                            isVideo = resolvedIsVideo,
                                            volumeVersions = effectiveVolumeVersions,
                                            computeContentHash = true,
                                        )
                                    }
                                }
                            }

                            if (needsContentHashCheck) {
                                // 若本次走无 rowKey 的系统选择器，顺带为本篇此前跳过预哈希的已提交草稿/在途项补齐哈希，封堵「应用内先导、系统相册后选」的跨入口重复
                                if (!hasReliableRow) {
                                    val unhashedCommitted = pendingHashBackfillByPath.toMap()
                                    val unhashedInFlight = activeImports.filter { other ->
                                        other.taskId != taskId && other.knownMeta?.verifiedContentKey() == null
                                    }
                                    if (unhashedCommitted.isNotEmpty() || unhashedInFlight.isNotEmpty()) {
                                        val resolvedCommitted = withContext(Dispatchers.IO) {
                                            buildMap<String, String> {
                                                for ((p, target) in unhashedCommitted) {
                                                    val sha = ImportedMediaSourceStore.computeUriSha256(editorContext, target.uri)
                                                    if (sha.isNotBlank()) put(p, sha)
                                                }
                                            }
                                        }
                                        for ((p, sha) in resolvedCommitted) {
                                            draftSourceMetaByPath[p]?.let { curMeta ->
                                                if (curMeta.verifiedContentKey() == null) {
                                                    draftSourceMetaByPath[p] = curMeta.copy(contentSha256 = sha)
                                                }
                                            }
                                            pendingHashBackfillByPath.remove(p)
                                        }
                                        val resolvedInFlightKeys = withContext(Dispatchers.IO) {
                                            buildList {
                                                for (other in unhashedInFlight) {
                                                    val sha = ImportedMediaSourceStore.computeUriSha256(editorContext, other.uri)
                                                    if (sha.isNotBlank()) {
                                                        val kind = if (other.isVideo) MediaSourceMeta.KIND_VIDEO else MediaSourceMeta.KIND_IMAGE
                                                        add("$kind|${sha.lowercase()}")
                                                    }
                                                }
                                            }
                                        }
                                        val myContentKey = sourceMeta.verifiedContentKey()
                                        if (myContentKey != null && myContentKey in resolvedInFlightKeys) {
                                            if (activeImports.any { it.taskId == taskId }) {
                                                activeImports = activeImports.filterNot { it.taskId == taskId }
                                                batchSkippedDuplicateCount++
                                                refreshBatchNotice()
                                            }
                                            return@launch
                                        }
                                    }
                                }
                                val contentKey = sourceMeta.verifiedContentKey()
                                val duplicateContent = matcherSnapshot.match(sourceMeta) != null ||
                                    isAlreadyInCommittedOrSaved(sourceMeta, effectiveVolumeVersions) ||
                                    (contentKey != null && !inFlightContentKeys.add(contentKey))
                                if (duplicateContent) {
                                    if (activeImports.any { it.taskId == taskId }) {
                                        activeImports = activeImports.filterNot { it.taskId == taskId }
                                        batchSkippedDuplicateCount++
                                        refreshBatchNotice()
                                    }
                                    return@launch
                                }
                                reservedContentKey = contentKey
                            }

                            // 导入前记录源文件字节数与有效修改时间戳，供保存后后台补算 SHA-256 时双向核验防原地编辑污染
                            val backfillSnapshotTarget = if (sourceMeta.verifiedContentKey() == null) {
                                withContext(Dispatchers.IO) {
                                    val (sz, modSec) = ImportedMediaSourceStore.queryUriSizeAndModified(editorContext, queued.uri)
                                    if (sz > 0L && modSec > 0L) MediaHashBackfillTarget(queued.uri, sz, modSec) else null
                                }
                            } else {
                                null
                            }

                            if (resolvedIsVideo) {
                                var passthroughSourceSha = ""
                                val (capture, draft) = videoImportSemaphore.withPermit {
                                    val capture = photoStore.readCaptureTime(queued.uri, true, sourceMeta.dateTakenMs)
                                    capture to photoStore.importVideoFromUri(
                                        uri = queued.uri,
                                        onProgress = { p ->
                                            editorScope.launch {
                                                activeImports = activeImports.map { cur ->
                                                    if (cur.taskId == taskId) {
                                                        cur.copy(progress = p.coerceIn(0f, 1f))
                                                    } else {
                                                        cur
                                                    }
                                                }
                                            }
                                        },
                                        onSourceSha256Computed = { sha ->
                                            passthroughSourceSha = sha
                                        },
                                    ) { vPath, pPath ->
                                        itemInstalled.add(vPath)
                                        if (pPath.isNotBlank()) itemInstalled.add(pPath)
                                    }
                                }
                                if (!isActive || isSaving || activeImports.none { it.taskId == taskId }) return@launch
                                if (draft == null) {
                                    activeImports = activeImports.filterNot { it.taskId == taskId }
                                    batchFailedVideoCount++
                                    if (pendingAutoSave) {
                                        pendingAutoSave = false
                                        batchPausedAutoSave = true
                                    }
                                    refreshBatchNotice()
                                } else {
                                    if (sourceMeta.durationMs <= 0L && draft.durationMs > 0L) {
                                        sourceMeta = sourceMeta.copy(durationMs = draft.durationMs)
                                    }
                                    if (sourceMeta.contentSha256.isBlank() && passthroughSourceSha.isNotBlank()) {
                                        sourceMeta = sourceMeta.copy(contentSha256 = passthroughSourceSha)
                                    }
                                    // 落库前按最新已提交草稿与历史日记复核一次（不含自身占位），防止跨选择器并发提交重复附件
                                    if (isAlreadyInCommittedOrSaved(sourceMeta, effectiveVolumeVersions)) {
                                        activeImports = activeImports.filterNot { it.taskId == taskId }
                                        batchSkippedDuplicateCount++
                                        refreshBatchNotice()
                                        return@launch
                                    }
                                    synchronized(itemInstalled) {
                                        draftAdded.addAll(itemInstalled)
                                    }
                                    committedItem = true
                                    if (sourceMeta.hasReliableIdentity(effectiveVolumeVersions)) {
                                        draftSourceMetaByPath[draft.videoPath] = sourceMeta
                                        if (sourceMeta.verifiedContentKey() == null && backfillSnapshotTarget != null) {
                                            pendingHashBackfillByPath[draft.videoPath] = backfillSnapshotTarget
                                        }
                                    }
                                    val newVideo = DiaryVideo(
                                        childId = childId,
                                        diarySyncId = initial?.first?.syncId ?: "",
                                        videoPath = draft.videoPath,
                                        posterPath = draft.posterPath,
                                        durationMs = draft.durationMs,
                                        sizeBytes = draft.sizeBytes,
                                        sha256 = draft.sha256,
                                        mimeType = draft.mimeType,
                                        syncId = draft.syncId,
                                        capturedAt = capture?.millis,
                                        captureSource = capture?.source ?: 0,
                                    )
                                    videoDrafts = DiaryMediaImportHelper.insertPreservingSelectionOrder(
                                        existing = videoDrafts,
                                        orderByItem = videoSelectionOrder,
                                        newItem = newVideo,
                                        newOrder = selectionOrder,
                                    )
                                    videoSelectionOrder[newVideo] = selectionOrder
                                    activeImports = activeImports.filterNot { it.taskId == taskId }
                                    batchAddedCount++
                                    if (batchFailedPhotoCount > 0 || batchFailedVideoCount > 0 ||
                                        batchSkippedDuplicateCount > 0 || batchSkippedExtraCount > 0
                                    ) {
                                        refreshBatchNotice()
                                    }
                                }
                            } else {
                                var originalMillis: Long? = null
                                val path = photoImportSemaphore.withPermit {
                                    photoStore.importFromUri(queued.uri, onOriginalMillis = { originalMillis = it }) { installedPath ->
                                        itemInstalled.add(installedPath)
                                    }
                                }
                                if (!isActive || isSaving || activeImports.none { it.taskId == taskId }) return@launch
                                if (path == null) {
                                    activeImports = activeImports.filterNot { it.taskId == taskId }
                                    batchFailedPhotoCount++
                                    if (pendingAutoSave) {
                                        pendingAutoSave = false
                                        batchPausedAutoSave = true
                                    }
                                    refreshBatchNotice()
                                } else {
                                    // 落库前按最新已提交草稿与历史日记复核一次（不含自身占位），防止跨选择器并发提交重复附件
                                    if (isAlreadyInCommittedOrSaved(sourceMeta, effectiveVolumeVersions)) {
                                        activeImports = activeImports.filterNot { it.taskId == taskId }
                                        batchSkippedDuplicateCount++
                                        refreshBatchNotice()
                                        return@launch
                                    }
                                    synchronized(itemInstalled) {
                                        draftAdded.addAll(itemInstalled)
                                    }
                                    committedItem = true
                                    if (sourceMeta.hasReliableIdentity(effectiveVolumeVersions)) {
                                        draftSourceMetaByPath[path] = sourceMeta
                                        if (sourceMeta.verifiedContentKey() == null && backfillSnapshotTarget != null) {
                                            pendingHashBackfillByPath[path] = backfillSnapshotTarget
                                        }
                                    }
                                    readCapture({ originalMillis }, sourceMeta.dateTakenMs)?.let { captureByPath[path] = it }
                                    photoPaths = DiaryMediaImportHelper.insertPreservingSelectionOrder(
                                        existing = photoPaths,
                                        orderByItem = photoSelectionOrder,
                                        newItem = path,
                                        newOrder = selectionOrder,
                                    )
                                    photoSelectionOrder[path] = selectionOrder
                                    activeImports = activeImports.filterNot { it.taskId == taskId }
                                    batchAddedCount++
                                    if (batchFailedPhotoCount > 0 || batchFailedVideoCount > 0 ||
                                        batchSkippedDuplicateCount > 0 || batchSkippedExtraCount > 0
                                    ) {
                                        refreshBatchNotice()
                                    }
                                }
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } finally {
                            activeImportJobs.remove(taskId)
                            reservedContentKey?.let(inFlightContentKeys::remove)
                            if (!committedItem) {
                                val toClean = synchronized(itemInstalled) {
                                    itemInstalled.filterNot { it in draftAdded }
                                }
                                if (toClean.isNotEmpty()) {
                                    withContext(NonCancellable) {
                                        onCleanupDraftPhotos(toClean)
                                    }
                                }
                            }
                        }
                    }
                    if (itemJob.isActive) {
                        activeImportJobs[taskId] = itemJob
                    }
                }
            } finally {
                selfJob?.let(prepImportJobs::remove)
                preparingPickBatchCount = (preparingPickBatchCount - 1).coerceAtLeast(0)
            }
        }
        if (prepJob.isActive) {
            prepImportJobs.add(prepJob)
        }
    }

    fun importSelectedUris(uris: List<android.net.Uri>) {
        importPendingMedia(uris.map { PendingMediaImport(uri = it) })
    }

    fun importSelectedItems(items: List<DevicePhotoItem>) {
        importPendingMedia(
            items.map {
                PendingMediaImport(
                    uri = it.uri,
                    knownIsVideo = it.isVideo,
                    knownMeta = it.sourceMeta,
                )
            }
        )
    }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = DIARY_MEDIA_MAX_PICK_COUNT),
    ) { uris ->
        importSelectedUris(uris)
    }

    val photoPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        if (PhotoLibraryPermissionHelper.hasAnyReadAccess(editorContext, includeVideo = true)) {
            showSlidePhotoSheet = true
        } else {
            picker.launch(
                PickVisualMediaRequest(
                    mediaType = ActivityResultContracts.PickVisualMedia.ImageAndVideo,
                    isOrderedSelection = true,
                )
            )
        }
    }

    val hasAnyCommittedContent = title.isNotBlank() ||
        content.isNotBlank() ||
        milestone.isNotBlank() ||
        photoPaths.isNotEmpty() ||
        videoDrafts.isNotEmpty()
    val canSave = !isSaving && !isEnsuringAuthor && (hasAnyCommittedContent || isImportingMedia)
    val (weekdayLabel, editorAgeLabel) = remember(date, childBirthDay) {
        DiaryGalleryHelper.formatEditorDateHeader(date, childBirthDay)
    }
    val selectedAuthorMember = selectedAuthorSyncId?.let(membersBySyncId::get)
    val selectedAuthorLabel = FamilyRole.resolveDisplayName(
        member = selectedAuthorMember,
        snapshotLabel = if (!authorExplicitlyChanged) initial?.first?.authorLabelSnapshot.orEmpty() else "",
    )
    val totalMediaCount = photoPaths.size + videoDrafts.size + activeImports.size

    fun triggerMediaPicker() {
        if (isSaving) return
        if (PhotoLibraryPermissionHelper.hasAnyReadAccess(editorContext, includeVideo = true)) {
            showSlidePhotoSheet = true
        } else {
            photoPermLauncher.launch(PhotoLibraryPermissionHelper.requiredPermissions(includeVideo = true))
        }
    }

    fun executeSave() {
        // 同步读取实时状态位（不依赖上一帧重组快照），防止刚启动导入或快速连点时漏存附件或重复保存
        if (isSaving || hasLiveImports() || isEnsuringAuthor || !hasAnyCommittedContent) return
        isSaving = true
        pendingAutoSave = false
        saveError = null
        val draftSnapshot = draftAdded.toList()
        val dateExplicitlyChanged = initial != null && date != initialDate
        val resolvedCreatedAt = Formatters.resolveDiaryTimeMillis(
            originalTimeMillis = initial?.first?.effectiveCreatedAt(),
            selectedDate = date,
        )
        val entry = DiaryEntry(
            id = initial?.first?.id ?: 0,
            childId = childId,
            time = resolvedCreatedAt,
            createdAt = resolvedCreatedAt,
            title = title.trim(),
            content = content.trim(),
            milestone = milestone.trim().ifEmpty { null },
            syncId = initial?.first?.syncId ?: "",
        )
        val pathsSnapshot = photoPaths
        val videosSnapshot = videoDrafts
        val addedPhotoPathsSnapshot = pathsSnapshot.filter { it !in initialPhotoSet }
        val removedPhotoPathsSnapshot = explicitlyRemovedPhotoPaths
        val addedVideosSnapshot = videosSnapshot.filter { it.syncId.isBlank() || it.syncId !in initialVideoSyncIds }
        val removedVideoSyncIdsSnapshot = explicitlyRemovedVideoSyncIds
        val savedDraftPathsSnapshot = buildSet {
            addAll(pathsSnapshot)
            for (v in videosSnapshot) {
                add(v.videoPath)
                if (v.posterPath.isNotBlank()) add(v.posterPath)
            }
        }
        val committedSourcesSnapshot = buildMap<String, MediaSourceMeta> {
            for (p in pathsSnapshot) {
                draftSourceMetaByPath[p]?.let { put(p, it) }
            }
            for (v in videosSnapshot) {
                draftSourceMetaByPath[v.videoPath]?.let { put(v.videoPath, it) }
            }
        }
        val backfillSnapshot = buildMap<String, MediaHashBackfillTarget> {
            for (p in pathsSnapshot) {
                pendingHashBackfillByPath[p]?.let { put(p, it) }
            }
            for (v in videosSnapshot) {
                pendingHashBackfillByPath[v.videoPath]?.let { put(v.videoPath, it) }
            }
        }
        editorScope.launch {
            val saveJob = coroutineContext[Job]
            val ok = withContext(NonCancellable) {
                val saved = runCatching {
                    onSave(
                        entry,
                        pathsSnapshot,
                        addedPhotoPathsSnapshot,
                        removedPhotoPathsSnapshot,
                        addedVideosSnapshot,
                        removedVideoSyncIdsSnapshot,
                        selectedAuthorSyncId,
                        authorExplicitlyChanged,
                        dateExplicitlyChanged,
                        captureByPath.toMap(),
                    )
                }.getOrDefault(false)
                if (saved && committedSourcesSnapshot.isNotEmpty()) {
                    // 同步等待本机去重索引发布与落盘后再关闭编辑器，避免立刻再点写日记时首帧漏标
                    runCatching {
                        mediaSourceStore?.recordCommitted(committedSourcesSnapshot, volumeVersions)
                    }
                    // 应用内相册项在导入期跳过了源文件 SHA-256 预读，保存后低优先级后台静默补算以支持跨选择器去重
                    if (backfillSnapshot.isNotEmpty()) {
                        mediaSourceStore?.backfillContentHashesAsync(
                            context = editorContext,
                            targetsByPath = backfillSnapshot,
                        )
                    }
                }
                if (!saved && saveJob?.isActive != true) {
                    onCleanupDraftPhotos(draftSnapshot)
                }
                saved
            }
            if (ok) {
                savedSuccessfully = true
                // 仅从草稿表移除本次快照实际保存的路径，未纳入本次保存的残留临时文件仍交由清理链路回收
                draftAdded.removeAll(savedDraftPathsSnapshot)
                savedDraftPathsSnapshot.forEach(pendingHashBackfillByPath::remove)
                if (draftAdded.isNotEmpty()) {
                    scheduleDraftCleanup()
                }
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

    fun triggerSave() {
        if (isSaving || isEnsuringAuthor) return
        if (pendingAutoSave) {
            // 再次点击按钮可取消等待自动保存，回到正常编辑态
            pendingAutoSave = false
            return
        }
        if (hasLiveImports()) {
            pendingAutoSave = true
            saveError = null
            return
        }
        executeSave()
    }

    LaunchedEffect(pendingAutoSave, isImportingMedia, isSaving, isEnsuringAuthor, hasAnyCommittedContent) {
        if (DiaryMediaImportHelper.shouldTriggerAutoSave(
                pendingAutoSave = pendingAutoSave,
                activeImportCount = if (isImportingMedia) maxOf(activeImports.size, 1) else 0,
                isSaving = isSaving,
                isEnsuringAuthor = isEnsuringAuthor,
                hasAnyCommittedContent = hasAnyCommittedContent,
            )
        ) {
            executeSave()
        } else if (pendingAutoSave && !isImportingMedia && !hasAnyCommittedContent) {
            pendingAutoSave = false
        }
    }

    Dialog(
        onDismissRequest = ::requestClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val dialogView = androidx.compose.ui.platform.LocalView.current
        val useLightBars = !AppTheme.colors.isDark
        DisposableEffect(dialogView, useLightBars) {
            val window = (dialogView.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
            if (window != null) {
                androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
                androidx.core.view.WindowCompat.getInsetsController(window, dialogView).apply {
                    isAppearanceLightStatusBars = useLightBars
                    isAppearanceLightNavigationBars = useLightBars
                }
            }
            onDispose {}
        }
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .displayCutoutPadding()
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
                        enabled = !isSaving,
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
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp),
                        modifier = Modifier.height(36.dp),
                    ) {
                        if (pendingAutoSave) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = "等待就绪",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        } else {
                            Text(
                                text = if (isSaving) "保存中…" else "保存",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }

                if (pendingAutoSave && isImportingMedia) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = if (activeImports.isNotEmpty()) {
                                    "剩余 ${activeImports.size} 项媒体导入完成后将自动保存"
                                } else {
                                    "媒体准备完成后将自动保存"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = { pendingAutoSave = false },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(28.dp),
                            ) {
                                Text(
                                    text = "取消自动保存",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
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
                                    val initialCreatedAt = initial?.first?.effectiveCreatedAt()
                                    val editorPreviewTimeStr = remember(initialCreatedAt, date) {
                                        initialCreatedAt?.let { origMs ->
                                            val previewMs = Formatters.resolveDiaryTimeMillis(origMs, date)
                                            Formatters.timeWithSeconds(previewMs)
                                        }
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = if (editorPreviewTimeStr != null) {
                                                "${date.year}年 · $editorPreviewTimeStr · $editorAgeLabel"
                                            } else {
                                                "${date.year}年 · $editorAgeLabel"
                                            },
                                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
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

                        // 4. 照片与视频统一胶卷条（照片在前、视频在后；已完成与待导入项按同一选择序混排，避免先完的小图跳序）
                        val pendingPhotos = activeImports.filter { !it.isVideo }
                        val pendingVideos = activeImports.filter { it.isVideo }
                        val orderedPhotoEntries = buildList<PhotoFilmstripEntry>(photoPaths.size + pendingPhotos.size) {
                            photoPaths.forEachIndexed { idx, path ->
                                val order = photoSelectionOrder[path] ?: (Long.MIN_VALUE + idx)
                                add(PhotoFilmstripEntry.Committed(path = path, sortOrder = order, key = "p_${idx}_$path"))
                            }
                            pendingPhotos.forEach { pending ->
                                add(PhotoFilmstripEntry.Pending(item = pending, sortOrder = pending.selectionOrder, key = "pending_p_${pending.taskId}"))
                            }
                        }.sortedBy { it.sortOrder }
                        val orderedVideoEntries = buildList<VideoFilmstripEntry>(videoDrafts.size + pendingVideos.size) {
                            videoDrafts.forEachIndexed { idx, vid ->
                                val order = videoSelectionOrder[vid] ?: (Long.MIN_VALUE + idx)
                                add(
                                    VideoFilmstripEntry.Committed(
                                        video = vid,
                                        sortOrder = order,
                                        key = "v_${idx}_${vid.syncId.ifBlank { vid.videoPath }}",
                                    )
                                )
                            }
                            pendingVideos.forEach { pending ->
                                add(VideoFilmstripEntry.Pending(item = pending, sortOrder = pending.selectionOrder, key = "pending_v_${pending.taskId}"))
                            }
                        }.sortedBy { it.sortOrder }
                        if (isImportingMedia || photoPaths.isNotEmpty() || videoDrafts.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                val activeVideoProgress = pendingVideos.firstOrNull { it.progress > 0f }?.progress ?: 0f
                                Text(
                                    text = when {
                                        activeImports.isNotEmpty() -> DiaryMediaImportHelper.formatImportingStatus(
                                            pendingPhotoCount = pendingPhotos.size,
                                            pendingVideoCount = pendingVideos.size,
                                            activeVideoProgress = activeVideoProgress,
                                        )
                                        preparingPickBatchCount > 0 -> "正在准备所选照片与视频…"
                                        videoDrafts.isNotEmpty() && photoPaths.isNotEmpty() ->
                                            "${photoPaths.size} 张照片 · ${videoDrafts.size} 段视频"
                                        videoDrafts.isNotEmpty() -> "${videoDrafts.size} 段短视频"
                                        else -> "${photoPaths.size} 张照片"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (activeImports.isNotEmpty()) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    items(
                                        items = orderedPhotoEntries,
                                        key = { it.key },
                                    ) { entryItem ->
                                        when (entryItem) {
                                            is PhotoFilmstripEntry.Committed -> {
                                                val path = entryItem.path
                                                val file = rememberExistingMediaFile(photoStore, path)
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
                                                    if (!isSaving) {
                                                        Box(
                                                            contentAlignment = Alignment.TopEnd,
                                                            modifier = Modifier
                                                                .align(Alignment.TopEnd)
                                                                .size(40.dp)
                                                                .clickable {
                                                                    photoPaths = photoPaths - path
                                                                    photoSelectionOrder.remove(path)
                                                                    draftSourceMetaByPath.remove(path)
                                                                    captureByPath.remove(path)
                                                                    pendingHashBackfillByPath.remove(path)
                                                                    if (draftAdded.remove(path)) {
                                                                        onCleanupDraftPhotos(listOf(path))
                                                                    } else {
                                                                        explicitlyRemovedPhotoPaths = explicitlyRemovedPhotoPaths + path
                                                                    }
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
                                            is PhotoFilmstripEntry.Pending -> {
                                                val pending = entryItem.item
                                                Box(
                                                    modifier = Modifier
                                                        .size(width = 108.dp, height = 84.dp)
                                                        .clip(RoundedCornerShape(14.dp))
                                                        .background(MaterialTheme.colorScheme.surfaceContainerLow),
                                                ) {
                                                    AsyncImage(
                                                        model = remember(pending.uri) {
                                                            ImageRequest.Builder(editorContext)
                                                                .data(pending.uri)
                                                                .size(240)
                                                                .build()
                                                        },
                                                        contentDescription = "正在导入照片",
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize(),
                                                    )
                                                    Box(
                                                        contentAlignment = Alignment.Center,
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .background(Color.Black.copy(alpha = 0.34f)),
                                                    ) {
                                                        CircularProgressIndicator(
                                                            strokeWidth = 2.dp,
                                                            color = Color.White,
                                                            modifier = Modifier.size(22.dp),
                                                        )
                                                    }
                                                    if (!isSaving) {
                                                        Box(
                                                            contentAlignment = Alignment.TopEnd,
                                                            modifier = Modifier
                                                                .align(Alignment.TopEnd)
                                                                .size(40.dp)
                                                                .clickable { cancelImportItem(pending.taskId) }
                                                                .padding(5.dp),
                                                        ) {
                                                            Box(
                                                                contentAlignment = Alignment.Center,
                                                                modifier = Modifier
                                                                    .size(22.dp)
                                                                    .clip(CircleShape)
                                                                    .background(Color.Black.copy(alpha = 0.68f)),
                                                            ) {
                                                                Icon(
                                                                    imageVector = Icons.Default.Close,
                                                                    contentDescription = "取消导入照片",
                                                                    tint = Color.White,
                                                                    modifier = Modifier.size(13.dp),
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    items(
                                        items = orderedVideoEntries,
                                        key = { it.key },
                                    ) { entryItem ->
                                        when (entryItem) {
                                            is VideoFilmstripEntry.Committed -> {
                                                val vid = entryItem.video
                                                val posterFile = rememberExistingMediaFile(photoStore, vid.posterPath)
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
                                                    if (!isSaving) {
                                                        Box(
                                                            contentAlignment = Alignment.TopEnd,
                                                            modifier = Modifier
                                                                .align(Alignment.TopEnd)
                                                                .size(40.dp)
                                                                .clickable {
                                                                    videoDrafts = videoDrafts.filterNot { it == vid }
                                                                    videoSelectionOrder.remove(vid)
                                                                    draftSourceMetaByPath.remove(vid.videoPath)
                                                                    pendingHashBackfillByPath.remove(vid.videoPath)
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
                                            is VideoFilmstripEntry.Pending -> {
                                                val pending = entryItem.item
                                                val pct = (pending.progress * 100f).roundToInt().coerceIn(0, 99)
                                                Box(
                                                    modifier = Modifier
                                                        .size(width = 108.dp, height = 84.dp)
                                                        .clip(RoundedCornerShape(14.dp))
                                                        .background(Color(0xFF1F242D)),
                                                ) {
                                                    VideoUriThumbnail(
                                                        uri = pending.uri,
                                                        cacheVersionKey = pending.taskId,
                                                        modifier = Modifier.fillMaxSize(),
                                                    )
                                                    Box(
                                                        contentAlignment = Alignment.Center,
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .background(Color.Black.copy(alpha = 0.48f)),
                                                    ) {
                                                        Column(
                                                            horizontalAlignment = Alignment.CenterHorizontally,
                                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                                        ) {
                                                            if (pct > 0) {
                                                                CircularProgressIndicator(
                                                                    progress = { pending.progress.coerceIn(0f, 1f) },
                                                                    strokeWidth = 2.4.dp,
                                                                    color = Color.White,
                                                                    trackColor = Color.White.copy(alpha = 0.28f),
                                                                    modifier = Modifier.size(24.dp),
                                                                )
                                                                Text(
                                                                    text = "$pct%",
                                                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                                                    fontWeight = FontWeight.SemiBold,
                                                                    color = Color.White,
                                                                    maxLines = 1,
                                                                )
                                                            } else {
                                                                CircularProgressIndicator(
                                                                    strokeWidth = 2.2.dp,
                                                                    color = Color.White,
                                                                    modifier = Modifier.size(22.dp),
                                                                )
                                                                Text(
                                                                    text = "处理中",
                                                                    style = MaterialTheme.typography.labelSmall,
                                                                    color = Color.White.copy(alpha = 0.92f),
                                                                    maxLines = 1,
                                                                )
                                                            }
                                                        }
                                                    }
                                                    if (pending.durationMs > 0L) {
                                                        val sec = (pending.durationMs / 1000L).coerceAtLeast(1L)
                                                        Box(
                                                            modifier = Modifier
                                                                .align(Alignment.BottomStart)
                                                                .padding(start = 5.dp, bottom = 6.dp)
                                                                .clip(RoundedCornerShape(999.dp))
                                                                .background(Color.Black.copy(alpha = 0.65f))
                                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                                        ) {
                                                            Text(
                                                                text = "%d:%02d".format(sec / 60L, sec % 60L),
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = Color.White.copy(alpha = 0.9f),
                                                                maxLines = 1,
                                                            )
                                                        }
                                                    }
                                                    if (pct > 0) {
                                                        LinearProgressIndicator(
                                                            progress = { pending.progress.coerceIn(0f, 1f) },
                                                            color = MaterialTheme.colorScheme.primary,
                                                            trackColor = Color.White.copy(alpha = 0.25f),
                                                            modifier = Modifier
                                                                .align(Alignment.BottomCenter)
                                                                .fillMaxWidth()
                                                                .height(3.dp),
                                                        )
                                                    }
                                                    if (!isSaving) {
                                                        Box(
                                                            contentAlignment = Alignment.TopEnd,
                                                            modifier = Modifier
                                                                .align(Alignment.TopEnd)
                                                                .size(40.dp)
                                                                .clickable { cancelImportItem(pending.taskId) }
                                                                .padding(5.dp),
                                                        ) {
                                                            Box(
                                                                contentAlignment = Alignment.Center,
                                                                modifier = Modifier
                                                                    .size(22.dp)
                                                                    .clip(CircleShape)
                                                                    .background(Color.Black.copy(alpha = 0.68f)),
                                                            ) {
                                                                Icon(
                                                                    imageVector = Icons.Default.Close,
                                                                    contentDescription = "取消导入视频",
                                                                    tint = Color.White,
                                                                    modifier = Modifier.size(13.dp),
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (!isSaving) {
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
                        enabled = !isSaving,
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
            minDate = LocalDate.of(1970, 1, 2),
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
            text = {
                Text(
                    if (isImportingMedia) {
                        "当前还有照片或视频正在导入，关闭后将中止导入并放弃未保存的内容。"
                    } else {
                        "当前编辑的文字或新添加的照片/视频尚未保存，关闭后不会保留。"
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardConfirm = false
                        cancelAllActiveImports()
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
            maxSelection = DIARY_MEDIA_MAX_PICK_COUNT,
            allowVideos = true,
            usedMediaMatcher = usedMediaMatcher,
            isMatcherReady = isMatcherReady,
            onConfirm = { uris ->
                showSlidePhotoSheet = false
                importSelectedUris(uris)
            },
            onConfirmItems = { items ->
                showSlidePhotoSheet = false
                importSelectedItems(items)
            },
            onOpenSystemPicker = {
                showSlidePhotoSheet = false
                picker.launch(
                    PickVisualMediaRequest(
                        mediaType = ActivityResultContracts.PickVisualMedia.ImageAndVideo,
                        isOrderedSelection = true,
                    )
                )
            },
            onDismiss = { showSlidePhotoSheet = false },
        )
    }
}


@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun MilestonePickerSheet(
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
