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
import com.family.babygrowth.data.MediaSourceIndexState
import com.family.babygrowth.data.MediaSourceMeta
import com.family.babygrowth.data.Milestones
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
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

internal const val DIARY_MEDIA_MAX_PICK_COUNT = 20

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
    onSave: suspend (DiaryEntry, List<String>, List<String>, Set<String>, List<DiaryVideo>, Set<String>, String?, Boolean, Boolean) -> Boolean,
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
    val draftSourceMetaByPath = remember(initial) { mutableStateMapOf<String, MediaSourceMeta>() }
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

    var showSlidePhotoSheet by remember(initial) { mutableStateOf(false) }

    data class PendingMediaImport(
        val uri: android.net.Uri,
        val knownIsVideo: Boolean? = null,
        val knownMeta: MediaSourceMeta? = null,
    )

    fun importPendingMedia(rawItems: List<PendingMediaImport>) {
        if (rawItems.isEmpty() || importingPhotos || isSaving) return
        // 同步占位，防止连续回调或快速重复触发并发导入任务
        importingPhotos = true
        importNotice = null
        saveError = null
        val maxPerBatch = DIARY_MEDIA_MAX_PICK_COUNT
        editorScope.launch {
            val importedPhotos = mutableListOf<String>()
            val importedVideos = mutableListOf<DiaryVideo>()
            val importedSources = LinkedHashMap<String, MediaSourceMeta>()
            val importedDraftPaths = java.util.Collections.synchronizedList(mutableListOf<String>())
            var failedPhotoCount = 0
            var failedVideoCount = 0
            var skippedDuplicateCount = 0
            var skippedExtraCount = 0
            var committedBatch = false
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
                val matcherSnapshot = if (volumeVersionsLoaded && latestIndexEntries === mediaIndexState.entries) {
                    latestUsedMediaMatcher
                } else {
                    val draftMetas = buildList {
                        for (p in photoPaths) (draftSourceMetaByPath[p] ?: latestIndexEntries[p])?.let(::add)
                        for (v in videoDrafts) (draftSourceMetaByPath[v.videoPath] ?: latestIndexEntries[v.videoPath])?.let(::add)
                    }
                    val savedMetas = buildList {
                        for (p in otherSavedMediaPaths) latestIndexEntries[p]?.let(::add)
                    }
                    UsedMediaMatcher.build(draftMetas, savedMetas, effectiveVolumeVersions)
                }
                val seenUris = HashSet<String>()
                val seenRowKeys = HashSet<String>()
                val seenContentKeys = HashSet<String>()
                var acceptedCount = 0

                for (idx in rawItems.indices) {
                    // 单次最多导入 maxPerBatch 项：填满名额后立刻中止，避免 ACTION_OPEN_DOCUMENT 多选上百项时继续探测阻塞编辑器
                    if (acceptedCount >= maxPerBatch) {
                        skippedExtraCount += rawItems.size - idx
                        break
                    }
                    val item = rawItems[idx]
                    val uriKey = item.uri.toString()
                    if (!seenUris.add(uriKey)) {
                        skippedDuplicateCount++
                        continue
                    }
                    val (isVideo, sourceMeta) = withContext(Dispatchers.IO) {
                        val v = item.knownIsVideo ?: photoStore.isVideoUri(item.uri)
                        val meta = if (item.knownMeta != null) {
                            if (item.knownMeta.contentSha256.isBlank()) {
                                val sha = ImportedMediaSourceStore.computeUriSha256(editorContext, item.uri)
                                item.knownMeta.copy(contentSha256 = sha)
                            } else {
                                item.knownMeta
                            }
                        } else {
                            ImportedMediaSourceStore.readMediaSourceMeta(
                                context = editorContext,
                                uri = item.uri,
                                isVideo = v,
                                volumeVersions = effectiveVolumeVersions,
                                computeContentHash = true,
                            )
                        }
                        v to meta
                    }
                    val rowKey = sourceMeta.reliableRowKey(effectiveVolumeVersions)
                    val contentKey = sourceMeta.verifiedContentKey()
                    val duplicatedInBatch = (rowKey != null && rowKey in seenRowKeys) ||
                        (contentKey != null && contentKey in seenContentKeys)
                    val alreadyUsed = matcherSnapshot.match(sourceMeta) != null || duplicatedInBatch
                    if (alreadyUsed) {
                        skippedDuplicateCount++
                        continue
                    }
                    if (isVideo) {
                        val draft = photoStore.importVideoFromUri(item.uri) { vPath, pPath ->
                            importedDraftPaths.add(vPath)
                            if (pPath.isNotBlank()) importedDraftPaths.add(pPath)
                        }
                        if (draft == null) {
                            failedVideoCount++
                        } else {
                            acceptedCount++
                            val finalMeta = if (sourceMeta.durationMs <= 0L && draft.durationMs > 0L) {
                                sourceMeta.copy(durationMs = draft.durationMs)
                            } else {
                                sourceMeta
                            }
                            if (rowKey != null) seenRowKeys.add(rowKey)
                            if (contentKey != null) seenContentKeys.add(contentKey)
                            if (finalMeta.hasReliableIdentity(effectiveVolumeVersions)) {
                                importedSources[draft.videoPath] = finalMeta
                            }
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
                        val path = photoStore.importFromUri(item.uri) { installedPath ->
                            importedDraftPaths.add(installedPath)
                        }
                        if (path == null) {
                            failedPhotoCount++
                        } else {
                            acceptedCount++
                            if (rowKey != null) seenRowKeys.add(rowKey)
                            if (contentKey != null) seenContentKeys.add(contentKey)
                            if (sourceMeta.hasReliableIdentity(effectiveVolumeVersions)) {
                                importedSources[path] = sourceMeta
                            }
                            importedPhotos.add(path)
                        }
                    }
                }
                if (isActive) {
                    draftAdded.addAll(importedDraftPaths)
                    draftSourceMetaByPath.putAll(importedSources)
                    if (importedPhotos.isNotEmpty()) photoPaths = photoPaths + importedPhotos
                    if (importedVideos.isNotEmpty()) videoDrafts = videoDrafts + importedVideos
                    committedBatch = true
                    val addedCount = importedPhotos.size + importedVideos.size
                    val extraNote = if (skippedExtraCount > 0) "（单次最多导入 $maxPerBatch 项，已忽略多余 $skippedExtraCount 项）" else ""
                    val dupNote = if (skippedDuplicateCount > 0) "已跳过 $skippedDuplicateCount 项已选过的照片或视频" else ""
                    importNotice = when {
                        failedVideoCount > 0 && addedCount > 0 ->
                            listOf("已添加 $addedCount 项；$failedVideoCount 段视频超过 80MB 或无法读取$extraNote", dupNote)
                                .filter { it.isNotBlank() }.joinToString("；")
                        failedVideoCount > 0 ->
                            listOf("视频超过 80MB 或无法读取，请裁剪后重试$extraNote", dupNote)
                                .filter { it.isNotBlank() }.joinToString("；")
                        failedPhotoCount > 0 && addedCount > 0 ->
                            listOf("已添加 $addedCount 项，$failedPhotoCount 张照片导入失败$extraNote", dupNote)
                                .filter { it.isNotBlank() }.joinToString("；")
                        failedPhotoCount > 0 ->
                            listOf("所选 $failedPhotoCount 张照片导入失败，请重试$extraNote", dupNote)
                                .filter { it.isNotBlank() }.joinToString("；")
                        skippedDuplicateCount > 0 && addedCount > 0 ->
                            "已添加 $addedCount 项，$dupNote$extraNote"
                        skippedDuplicateCount > 0 ->
                            "$dupNote$extraNote"
                        skippedExtraCount > 0 ->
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
        val addedPhotoPathsSnapshot = photoPaths.filter { it !in initialPhotoSet }
        val removedPhotoPathsSnapshot = explicitlyRemovedPhotoPaths
        val addedVideosSnapshot = videoDrafts.filter { it.syncId.isBlank() || it.syncId !in initialVideoSyncIds }
        val removedVideoSyncIdsSnapshot = explicitlyRemovedVideoSyncIds
        val committedSourcesSnapshot = buildMap<String, MediaSourceMeta> {
            for (p in pathsSnapshot) {
                draftSourceMetaByPath[p]?.let { put(p, it) }
            }
            for (v in videoDrafts) {
                draftSourceMetaByPath[v.videoPath]?.let { put(v.videoPath, it) }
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
                    )
                }.getOrDefault(false)
                if (saved && committedSourcesSnapshot.isNotEmpty()) {
                    // 同步等待本机去重索引发布与落盘后再关闭编辑器，避免立刻再点写日记时首帧漏标
                    runCatching {
                        mediaSourceStore?.recordCommitted(committedSourcesSnapshot, volumeVersions)
                    }
                }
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
                                            if (!isSaving && !importingPhotos) {
                                                Box(
                                                    contentAlignment = Alignment.TopEnd,
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .size(40.dp)
                                                        .clickable {
                                                            photoPaths = photoPaths - path
                                                            draftSourceMetaByPath.remove(path)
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
                                    itemsIndexed(
                                        items = videoDrafts,
                                        key = { idx, vid -> "v_${idx}_${vid.syncId.ifBlank { vid.videoPath }}" },
                                    ) { _, vid ->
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
                                            if (!isSaving && !importingPhotos) {
                                                Box(
                                                    contentAlignment = Alignment.TopEnd,
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .size(40.dp)
                                                        .clickable {
                                                            videoDrafts = videoDrafts.filterNot { it == vid }
                                                            draftSourceMetaByPath.remove(vid.videoPath)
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
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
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
