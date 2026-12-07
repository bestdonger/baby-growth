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
import androidx.compose.foundation.lazy.rememberLazyListState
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


@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun DiaryDetailAndCommentSheet(
    child: Child,
    entry: DiaryEntry,
    galleryItems: List<DiaryGalleryPhoto>,
    comments: List<DiaryComment>,
    familyMembers: List<FamilyMember>,
    membersBySyncId: Map<String, FamilyMember>,
    activeMember: FamilyMember?,
    focusCommentTrigger: Long = 0L,
    photoStore: PhotoStore,
    anchorRegistry: MediaAnchorRegistry? = null,
    detailInstanceId: Long = 0L,
    listState: LazyListState = rememberLazyListState(),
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

    val entryCreatedAt = entry.effectiveCreatedAt()
    val entryDate = Instant.ofEpochMilli(entryCreatedAt).atZone(ZoneId.systemDefault()).toLocalDate()
    val entryAgeLabel = remember(child.birthDay, entryDate) {
        DiaryGalleryHelper.formatEditorDateHeader(entryDate, child.birthDay).second
    }
    val authorMember = entry.authorMemberSyncId?.let(membersBySyncId::get)
    val authorName = FamilyRole.resolveDisplayName(authorMember, entry.authorLabelSnapshot)
    val commentsBySyncId = remember(comments) { comments.associateBy { it.syncId } }

    var draft by androidx.compose.runtime.saveable.rememberSaveable(entry.id) { mutableStateOf("") }
    var editDraft by androidx.compose.runtime.saveable.rememberSaveable(entry.id) { mutableStateOf("") }
    var replyingTo by remember(entry.id) { mutableStateOf<DiaryComment?>(null) }
    var editingComment by remember(entry.id) { mutableStateOf<DiaryComment?>(null) }
    var deletingComment by remember(entry.id) { mutableStateOf<DiaryComment?>(null) }
    var isSending by remember(entry.id) { mutableStateOf(false) }
    var commentError by remember(entry.id) { mutableStateOf<String?>(null) }

    // 未选身份点发送时：暂存草稿与回复目标，选完身份后自动提交
    var showIdentityGate by remember(entry.id) { mutableStateOf(false) }
    var pendingSendBody by remember(entry.id) { mutableStateOf<String?>(null) }
    var pendingSendReplyTo by remember(entry.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(focusCommentTrigger, entry.id) {
        if (focusCommentTrigger > 0L) {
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
            val ok = try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    runCatching { onAddComment(body, replyTo, memberSyncId) }.getOrDefault(false)
                }
            } finally {
                isSending = false
            }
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
                val ok = try {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                        runCatching { onEditComment(editTarget.syncId, trimmedEdit) }.getOrDefault(false)
                    }
                } finally {
                    isSending = false
                }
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
                .imePadding(),
        ) {
            // 顶部栏：作者+月龄胶囊 / 完整创建时间 + 编辑 + 关闭
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 8.dp, top = 4.dp, bottom = 6.dp),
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
                            size = 36.dp,
                            decorative = true,
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        if (authorName.isNotBlank()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = authorName,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Surface(
                                    shape = RoundedCornerShape(AppRadius.Pill),
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f),
                                ) {
                                    Text(
                                        text = entryAgeLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFeatureSettings = "tnum",
                                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                            Text(
                                text = Formatters.dateTimeWithSeconds(entryCreatedAt),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFeatureSettings = "tnum",
                                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            Text(
                                text = Formatters.dateTimeWithSeconds(entryCreatedAt),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFeatureSettings = "tnum",
                                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                                ),
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Surface(
                                shape = RoundedCornerShape(AppRadius.Pill),
                                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f),
                            ) {
                                Text(
                                    text = entryAgeLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFeatureSettings = "tnum",
                                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = onEditDiary,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text("编辑", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "关闭详情")
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            LazyColumn(
                state = listState,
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
                                anchorRegistry = anchorRegistry,
                                anchorSource = ViewerSource.DETAIL_SHEET,
                                sourceInstanceId = detailInstanceId,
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
                        val timeLabel = Formatters.dateTimeWithSeconds(comment.createdAt)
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
                        if (isSending) return@TextButton
                        val sid = target.syncId
                        deletingComment = null
                        if (editingComment?.syncId == sid) {
                            editingComment = null
                            editDraft = ""
                        }
                        if (replyingTo?.syncId == sid) {
                            replyingTo = null
                        }
                        isSending = true
                        scope.launch {
                            try {
                                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                                    runCatching { onDeleteComment(sid) }
                                }
                            } finally {
                                isSending = false
                            }
                        }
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

