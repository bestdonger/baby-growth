package com.family.babygrowth.ui.diary

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs

data class DevicePhotoItem(
    val id: Long,
    val uri: Uri,
    val dateAddedSec: Long,
    val isVideo: Boolean = false,
    val durationMs: Long = 0L,
)

private data class ActiveDragState(
    val anchorIndex: Int,
    val baseSelection: List<Long>,
    val selectMode: Boolean,
    val lastPointerPos: Offset,
)

/**
 * 滑动多选纯索引区间计算逻辑（便于单元测试验证正向/反向回滑/上限截断与取消选择）。
 */
object SlideSelectHelper {
    fun toggleSingle(
        current: List<Long>,
        id: Long,
        maxSelection: Int,
    ): List<Long> {
        if (id in current) return current.filterNot { it == id }
        if (current.size >= maxSelection) return current
        return current + id
    }

    fun applyDragRange(
        baseSelection: List<Long>,
        allIds: List<Long>,
        anchorIndex: Int,
        currentIndex: Int,
        selectMode: Boolean,
        maxSelection: Int,
    ): List<Long> {
        if (allIds.isEmpty() || maxSelection <= 0) return emptyList()
        val safeAnchor = anchorIndex.coerceIn(0, allIds.lastIndex)
        val safeCurrent = currentIndex.coerceIn(0, allIds.lastIndex)
        val sweptIndices: Iterable<Int> = if (safeAnchor <= safeCurrent) {
            safeAnchor..safeCurrent
        } else {
            safeAnchor downTo safeCurrent
        }
        return if (selectMode) {
            val result = baseSelection.toMutableList()
            val existing = result.toHashSet()
            for (idx in sweptIndices) {
                if (result.size >= maxSelection) break
                val id = allIds[idx]
                if (existing.add(id)) {
                    result.add(id)
                }
            }
            result
        } else {
            val toRemove = HashSet<Long>()
            for (idx in sweptIndices) {
                toRemove.add(allIds[idx])
            }
            baseSelection.filterNot { it in toRemove }
        }
    }
}

object PhotoLibraryPermissionHelper {
    fun requiredPermissions(includeVideo: Boolean = false): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> if (includeVideo) {
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            )
        } else {
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            )
        }
        Build.VERSION.SDK_INT >= 33 -> if (includeVideo) {
            arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        } else {
            arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
        }
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    fun hasAnyReadAccess(context: Context, includeVideo: Boolean = false): Boolean = when {
        Build.VERSION.SDK_INT >= 34 -> {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
                (includeVideo && ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED) ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
        }
        Build.VERSION.SDK_INT >= 33 -> {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
                (includeVideo && ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED)
        }
        else -> {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun isPartialAccessOnly(context: Context, includeVideo: Boolean = false): Boolean {
        if (Build.VERSION.SDK_INT < 34) return false
        val hasUserSelected = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasUserSelected) return false
        val hasFullImages = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_MEDIA_IMAGES,
        ) == PackageManager.PERMISSION_GRANTED
        val hasFullVideos = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_MEDIA_VIDEO,
        ) == PackageManager.PERMISSION_GRANTED
        return !hasFullImages || (includeVideo && !hasFullVideos)
    }
}

private suspend fun loadDevicePhotos(
    context: Context,
    includeVideos: Boolean = false,
    limit: Int = 600,
): List<DevicePhotoItem> = withContext(Dispatchers.IO) {
    val result = ArrayList<DevicePhotoItem>(128)
    val imageCollection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val imageProjection = arrayOf(
        MediaStore.Images.Media._ID,
        MediaStore.Images.Media.DATE_ADDED,
    )
    runCatching {
        context.contentResolver.query(
            imageCollection,
            imageProjection,
            null,
            null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC, ${MediaStore.Images.Media._ID} DESC",
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
            while (cursor.moveToNext() && result.size < limit) {
                val id = cursor.getLong(idCol)
                val dateAdded = cursor.getLong(dateCol)
                val uri = ContentUris.withAppendedId(imageCollection, id)
                result.add(DevicePhotoItem(id = id, uri = uri, dateAddedSec = dateAdded, isVideo = false))
            }
        }
    }
    if (includeVideos) {
        val videoCollection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val videoProjection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.DURATION,
        )
        var videoCount = 0
        runCatching {
            context.contentResolver.query(
                videoCollection,
                videoProjection,
                null,
                null,
                "${MediaStore.Video.Media.DATE_ADDED} DESC, ${MediaStore.Video.Media._ID} DESC",
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                while (cursor.moveToNext() && videoCount < 200) {
                    val rawId = cursor.getLong(idCol)
                    val dateAdded = cursor.getLong(dateCol)
                    val durMs = cursor.getLong(durCol).coerceAtLeast(0L)
                    val uri = ContentUris.withAppendedId(videoCollection, rawId)
                    // 使用负值空间隔离视频 ID，避免与图片 MediaStore _ID 冲突
                    result.add(
                        DevicePhotoItem(
                            id = -(rawId + 1L),
                            uri = uri,
                            dateAddedSec = dateAdded,
                            isVideo = true,
                            durationMs = durMs,
                        )
                    )
                    videoCount++
                }
            }
        }
        result.sortByDescending { it.dateAddedSec }
    }
    if (result.size > limit) result.take(limit) else result
}

private fun findGridItemIndexAt(
    gridState: LazyGridState,
    position: Offset,
    horizontalPaddingPx: Int,
): Int? {
    val info = gridState.layoutInfo
    val contentX = position.x.toInt() - horizontalPaddingPx
    val contentY = position.y.toInt() - info.beforeContentPadding
    for (item in info.visibleItemsInfo) {
        val left = item.offset.x
        val top = item.offset.y
        val right = left + item.size.width
        val bottom = top + item.size.height
        if (contentX in left until right && contentY in top until bottom) {
            return item.index
        }
    }
    return null
}

/**
 * 支持直接拖动连选（无需长按）的应用内相册选择面板：
 * - 单点照片：切换选中/取消
 * - 横向直接拖动：立即进入连续多选或连续取消模式（滑至顶部/底部热区自动滚屏并实时扩展选中区间）
 * - 纵向滑动：保持相册原生流畅滚动
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlideSelectPhotoSheet(
    maxSelection: Int,
    allowVideos: Boolean = false,
    onConfirm: (List<Uri>) -> Unit,
    onOpenSystemPicker: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val gridState = rememberLazyGridState()

    var photos by remember { mutableStateOf<List<DevicePhotoItem>?>(null) }
    var selectedIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var autoScrollVelocityPx by remember { mutableFloatStateOf(0f) }
    var activeDrag by remember { mutableStateOf<ActiveDragState?>(null) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var isPartialAccess by remember(allowVideos) { mutableStateOf(PhotoLibraryPermissionHelper.isPartialAccessOnly(context, allowVideos)) }

    val latestPhotos by rememberUpdatedState(photos.orEmpty())
    val latestSelectedIds by rememberUpdatedState(selectedIds)
    val latestMaxSelection by rememberUpdatedState(maxSelection)
    val latestActiveDrag by rememberUpdatedState(activeDrag)

    val gridPaddingPx = with(density) { 4.dp.roundToPx() }
    val hotZonePx = with(density) { 64.dp.toPx() }
    val maxAutoScrollPx = with(density) { 18.dp.toPx() }

    val manageAccessLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        isPartialAccess = PhotoLibraryPermissionHelper.isPartialAccessOnly(context, allowVideos)
        reloadNonce++
    }

    // 返回前台或变更 Android 14+ 部分相册授权时自动刷新列表并移除已不可见的选中项
    DisposableEffect(lifecycleOwner, allowVideos) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isPartialAccess = PhotoLibraryPermissionHelper.isPartialAccessOnly(context, allowVideos)
                reloadNonce++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(reloadNonce, allowVideos) {
        val loaded = if (PhotoLibraryPermissionHelper.hasAnyReadAccess(context, includeVideo = allowVideos)) {
            loadDevicePhotos(context, includeVideos = allowVideos)
        } else {
            emptyList()
        }
        photos = loaded
        val validIds = loaded.mapTo(HashSet()) { it.id }
        selectedIds = selectedIds.filter { it in validIds }
    }

    // 拖动至列表顶部/底部热区时自动平滑滚屏，并在每帧滚动后同步扩展选中区间
    LaunchedEffect(autoScrollVelocityPx) {
        if (autoScrollVelocityPx == 0f) return@LaunchedEffect
        while (autoScrollVelocityPx != 0f) {
            val consumed = gridState.scrollBy(autoScrollVelocityPx)
            if (abs(consumed) < 0.5f) {
                autoScrollVelocityPx = 0f
                break
            }
            val drag = latestActiveDrag
            if (drag != null) {
                val hit = findGridItemIndexAt(gridState, drag.lastPointerPos, gridPaddingPx)
                if (hit != null) {
                    val allIds = latestPhotos.map { it.id }
                    selectedIds = SlideSelectHelper.applyDragRange(
                        baseSelection = drag.baseSelection,
                        allIds = allIds,
                        anchorIndex = drag.anchorIndex,
                        currentIndex = hit,
                        selectMode = drag.selectMode,
                        maxSelection = latestMaxSelection,
                    )
                }
            }
            delay(16L)
        }
    }

    fun computeEdgeVelocity(posY: Float, viewportH: Float): Float = when {
        posY < hotZonePx -> {
            val factor = ((hotZonePx - posY) / hotZonePx).coerceIn(0.2f, 1f)
            -maxAutoScrollPx * factor
        }
        posY > viewportH - hotZonePx -> {
            val factor = ((posY - (viewportH - hotZonePx)) / hotZonePx).coerceIn(0.2f, 1f)
            maxAutoScrollPx * factor
        }
        else -> 0f
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .padding(top = 14.dp),
        ) {
            // 顶部标题与系统相册 / 管理授权入口
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (allowVideos) "选择照片与视频 (${selectedIds.size}/$maxSelection)" else "选择照片 (${selectedIds.size}/$maxSelection)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isPartialAccess) {
                        TextButton(
                            onClick = { manageAccessLauncher.launch(PhotoLibraryPermissionHelper.requiredPermissions(includeVideo = allowVideos)) },
                        ) {
                            Text("管理授权", fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                    TextButton(onClick = onOpenSystemPicker) {
                        Text("系统相册", fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
            Text(
                text = if (allowVideos) "横向划过可连续多选照片与视频，上下滑动浏览" else "横向划过照片可连续多选，上下滑动浏览相册",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            )

            Spacer(Modifier.height(8.dp))

            val loadedPhotos = photos
            if (loadedPhotos == null) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            } else if (loadedPhotos.isEmpty()) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = if (allowVideos) "未读取到可选照片或视频" else "未读取到可选照片",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(onClick = onOpenSystemPicker) {
                            Text("打开系统相册选择")
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    state = gridState,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            val touchSlop = viewConfiguration.touchSlop
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val anchorIndex = findGridItemIndexAt(gridState, down.position, gridPaddingPx)
                                    ?: return@awaitEachGesture
                                var dragMode = false
                                var baseSelection = emptyList<Long>()
                                var selectMode = true
                                var lastHitIndex = anchorIndex
                                var lastPos = down.position
                                var activePointerId = down.id

                                try {
                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        val change = event.changes.firstOrNull { it.id == activePointerId }
                                            ?: event.changes.firstOrNull()
                                            ?: break
                                        activePointerId = change.id
                                        lastPos = change.position
                                        if (!change.pressed) {
                                            // 松手前再补一次当前位置命中，确保自动滚屏后的最后一格也被纳入
                                            if (dragMode) {
                                                val finalHit = findGridItemIndexAt(gridState, lastPos, gridPaddingPx)
                                                if (finalHit != null && finalHit != lastHitIndex) {
                                                    val allIds = latestPhotos.map { it.id }
                                                    selectedIds = SlideSelectHelper.applyDragRange(
                                                        baseSelection = baseSelection,
                                                        allIds = allIds,
                                                        anchorIndex = anchorIndex,
                                                        currentIndex = finalHit,
                                                        selectMode = selectMode,
                                                        maxSelection = latestMaxSelection,
                                                    )
                                                }
                                            }
                                            break
                                        }

                                        val dx = change.position.x - down.position.x
                                        val dy = change.position.y - down.position.y

                                        if (!dragMode) {
                                            if (abs(dx) < touchSlop && abs(dy) < touchSlop) continue
                                            // 必须横向位移跨过 touchSlop 且明显占优（>1.25×纵向）才接管连选，绝不误吞纵向滚屏
                                            if (abs(dx) >= touchSlop && abs(dx) > abs(dy) * 1.25f) {
                                                val itemsNow = latestPhotos
                                                if (anchorIndex !in itemsNow.indices) break
                                                dragMode = true
                                                baseSelection = latestSelectedIds
                                                selectMode = itemsNow[anchorIndex].id !in baseSelection
                                                val allIds = itemsNow.map { it.id }
                                                val hitNow = findGridItemIndexAt(gridState, change.position, gridPaddingPx) ?: anchorIndex
                                                lastHitIndex = hitNow
                                                activeDrag = ActiveDragState(
                                                    anchorIndex = anchorIndex,
                                                    baseSelection = baseSelection,
                                                    selectMode = selectMode,
                                                    lastPointerPos = change.position,
                                                )
                                                autoScrollVelocityPx = computeEdgeVelocity(change.position.y, size.height.toFloat())
                                                selectedIds = SlideSelectHelper.applyDragRange(
                                                    baseSelection = baseSelection,
                                                    allIds = allIds,
                                                    anchorIndex = anchorIndex,
                                                    currentIndex = hitNow,
                                                    selectMode = selectMode,
                                                    maxSelection = latestMaxSelection,
                                                )
                                                change.consume()
                                            } else {
                                                // 纵向滚动意图：不消费事件，把完整滚动权留给 LazyVerticalGrid
                                                break
                                            }
                                        } else {
                                            change.consume()
                                            activeDrag = activeDrag?.copy(lastPointerPos = change.position)
                                            autoScrollVelocityPx = computeEdgeVelocity(change.position.y, size.height.toFloat())
                                            val hit = findGridItemIndexAt(gridState, change.position, gridPaddingPx)
                                            if (hit != null && hit != lastHitIndex) {
                                                lastHitIndex = hit
                                                val allIds = latestPhotos.map { it.id }
                                                selectedIds = SlideSelectHelper.applyDragRange(
                                                    baseSelection = baseSelection,
                                                    allIds = allIds,
                                                    anchorIndex = anchorIndex,
                                                    currentIndex = hit,
                                                    selectMode = selectMode,
                                                    maxSelection = latestMaxSelection,
                                                )
                                            }
                                        }
                                    }
                                } finally {
                                    autoScrollVelocityPx = 0f
                                    activeDrag = null
                                }
                            }
                        },
                ) {
                    itemsIndexed(loadedPhotos, key = { _, item -> item.id }) { _, item ->
                        val orderIdx = selectedIds.indexOf(item.id)
                        val isSelected = orderIdx >= 0
                        val primaryColor = MaterialTheme.colorScheme.primary
                        val onPrimaryColor = MaterialTheme.colorScheme.onPrimary

                        Box(
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .semantics {
                                    contentDescription = if (isSelected) "已选第 ${orderIdx + 1} 张照片" else "未选照片"
                                }
                                .clickable(role = Role.Checkbox) {
                                    selectedIds = SlideSelectHelper.toggleSingle(selectedIds, item.id, maxSelection)
                                },
                        ) {
                            if (item.isVideo) {
                                VideoUriThumbnail(
                                    uri = item.uri,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                AsyncImage(
                                    model = remember(item.uri) {
                                        ImageRequest.Builder(context)
                                            .data(item.uri)
                                            .size(240)
                                            .build()
                                    },
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            if (item.isVideo) {
                                val sec = (item.durationMs / 1000L).coerceAtLeast(1L)
                                val durText = "▶ %d:%02d".format(sec / 60L, sec % 60L)
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(4.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.Black.copy(alpha = 0.65f))
                                        .padding(horizontal = 5.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = durText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        maxLines = 1,
                                    )
                                }
                            }
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(primaryColor.copy(alpha = 0.22f))
                                        .border(2.5.dp, primaryColor, RoundedCornerShape(6.dp)),
                                )
                            }
                            // 右上角序号圆标
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(5.dp)
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(if (isSelected) primaryColor else Color.Black.copy(alpha = 0.35f))
                                    .border(1.5.dp, Color.White, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isSelected) {
                                    Text(
                                        text = "${orderIdx + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = onPrimaryColor,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 底部确认栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("取消")
                }
                Spacer(Modifier.weight(1f))
                Button(
                    enabled = selectedIds.isNotEmpty(),
                    onClick = {
                        val map = photos.orEmpty().associateBy { it.id }
                        val uris = selectedIds.mapNotNull { map[it]?.uri }
                        if (uris.isNotEmpty()) {
                            onConfirm(uris)
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = when {
                            selectedIds.isEmpty() && allowVideos -> "请选择照片或视频"
                            selectedIds.isEmpty() -> "请选择照片"
                            allowVideos -> "添加已选（${selectedIds.size} 项）"
                            else -> "添加已选（${selectedIds.size} 张）"
                        },
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun VideoUriThumbnail(
    uri: Uri,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val thumb by produceState<ImageBitmap?>(initialValue = null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    context.contentResolver.loadThumbnail(uri, Size(240, 240), null)
                } else {
                    @Suppress("DEPRECATION")
                    MediaStore.Video.Thumbnails.getThumbnail(
                        context.contentResolver,
                        ContentUris.parseId(uri),
                        MediaStore.Video.Thumbnails.MINI_KIND,
                        null,
                    )
                }
                bmp?.asImageBitmap()
            }.getOrNull() ?: runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.asImageBitmap()
                } finally {
                    runCatching { retriever.release() }
                }
            }.getOrNull()
        }
    }
    if (thumb != null) {
        Image(
            bitmap = thumb!!,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Box(
            modifier = modifier.background(Color(0xFF1F242D)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "▶",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White.copy(alpha = 0.7f),
            )
        }
    }
}
