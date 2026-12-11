package com.family.babygrowth.ui.diary

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.scale
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.family.babygrowth.data.ImportedMediaSourceStore
import com.family.babygrowth.data.MediaSourceMeta
import com.family.babygrowth.data.MediaUsageStatus
import com.family.babygrowth.data.UsedMediaMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs

private val DisabledThumbColorFilter: ColorFilter = ColorFilter.colorMatrix(
    ColorMatrix().apply { setToSaturation(0.12f) },
)
private val DisabledThumbScrim: Color = Color.Black.copy(alpha = 0.42f)
private val DisabledBadgeBg: Color = Color.Black.copy(alpha = 0.72f)

data class DevicePhotoItem(
    val id: Long,
    val uri: Uri,
    val dateAddedSec: Long,
    val isVideo: Boolean = false,
    val durationMs: Long = 0L,
    val cacheVersionKey: String = "",
    val sourceMeta: MediaSourceMeta = MediaSourceMeta(),
)

private data class ActiveDragState(
    val anchorIndex: Int,
    val baseSelection: List<Long>,
    val selectMode: Boolean,
    val lastPointerPos: Offset,
)

/**
 * 滑动多选纯索引区间计算逻辑（便于单元测试验证正向/反向回滑/上限截断/禁用项跳过与取消选择）。
 */
object SlideSelectHelper {
    fun toggleSingle(
        current: List<Long>,
        id: Long,
        maxSelection: Int,
        disabledIds: Set<Long> = emptySet(),
    ): List<Long> {
        if (id in disabledIds) return current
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
        disabledIds: Set<Long> = emptySet(),
    ): List<Long> {
        if (allIds.isEmpty() || maxSelection <= 0) return emptyList()
        val safeAnchor = anchorIndex.coerceIn(0, allIds.lastIndex)
        if (allIds[safeAnchor] in disabledIds) return baseSelection.filterNot { it in disabledIds }
        val safeCurrent = currentIndex.coerceIn(0, allIds.lastIndex)
        val sweptIndices: Iterable<Int> = if (safeAnchor <= safeCurrent) {
            safeAnchor..safeCurrent
        } else {
            safeAnchor downTo safeCurrent
        }
        return if (selectMode) {
            val result = baseSelection.filterNotTo(ArrayList(baseSelection.size)) { it in disabledIds }
            val existing = result.toHashSet()
            for (idx in sweptIndices) {
                if (result.size >= maxSelection) break
                val id = allIds[idx]
                if (id in disabledIds) continue
                if (existing.add(id)) {
                    result.add(id)
                }
            }
            result
        } else {
            val toRemove = HashSet<Long>()
            for (idx in sweptIndices) {
                val id = allIds[idx]
                if (id !in disabledIds) {
                    toRemove.add(id)
                }
            }
            baseSelection.filterNot { it in toRemove || it in disabledIds }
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
            val hasFullImages = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
            val hasFullVideos = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
            val hasUserSelected = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
            // Android 14+ 授予 READ_MEDIA_IMAGES 时系统会同步将 READ_MEDIA_VISUAL_USER_SELECTED 置为 GRANTED，
            // 仅当三者中只有 USER_SELECTED 为真时才是真正的“部分照片”授权；已授全量图片但缺视频时不应短路视频权限请求。
            val hasFull = hasFullImages && (!includeVideo || hasFullVideos)
            val isPurePartialSelection = hasUserSelected && !hasFullImages && !hasFullVideos
            hasFull || isPurePartialSelection
        }
        Build.VERSION.SDK_INT >= 33 -> {
            val hasFullImages = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
            val hasFullVideos = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
            hasFullImages && (!includeVideo || hasFullVideos)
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
    val volumeVersions = ImportedMediaSourceStore.currentVolumeVersions(context)
    val imageCollection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val imageDateTakenCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        MediaStore.MediaColumns.DATE_TAKEN
    } else {
        @Suppress("DEPRECATION")
        MediaStore.Images.Media.DATE_TAKEN
    }
    val richImageProjection = buildList {
        add(MediaStore.Images.Media._ID)
        add(MediaStore.Images.Media.DATE_ADDED)
        add(MediaStore.Images.Media.DISPLAY_NAME)
        add(MediaStore.Images.Media.SIZE)
        add(imageDateTakenCol)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            add(MediaStore.MediaColumns.VOLUME_NAME)
        }
    }.toTypedArray()
    val minimalImageProjection = arrayOf(
        MediaStore.Images.Media._ID,
        MediaStore.Images.Media.DATE_ADDED,
    )
    val imageSort = "${MediaStore.Images.Media.DATE_ADDED} DESC, ${MediaStore.Images.Media._ID} DESC"

    fun queryImages(projection: Array<String>): Boolean = runCatching {
        context.contentResolver.query(
            imageCollection,
            projection,
            null,
            null,
            imageSort,
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
            val nameCol = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
            val sizeCol = cursor.getColumnIndex(MediaStore.Images.Media.SIZE)
            val takenCol = cursor.getColumnIndex(imageDateTakenCol)
            val volCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                cursor.getColumnIndex(MediaStore.MediaColumns.VOLUME_NAME)
            } else {
                -1
            }
            while (cursor.moveToNext() && result.size < limit) {
                val id = cursor.getLong(idCol)
                val dateAdded = cursor.getLong(dateCol)
                val uri = ContentUris.withAppendedId(imageCollection, id)
                val volume = if (volCol >= 0 && !cursor.isNull(volCol)) {
                    cursor.getString(volCol).orEmpty().ifBlank { "external" }
                } else {
                    "external"
                }
                val rowVersion = volumeVersions[volume].orEmpty()
                val displayName = if (nameCol >= 0 && !cursor.isNull(nameCol)) cursor.getString(nameCol).orEmpty() else ""
                val sizeBytes = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else -1L
                val dateTaken = if (takenCol >= 0 && !cursor.isNull(takenCol)) cursor.getLong(takenCol).coerceAtLeast(0L) else 0L
                result.add(
                    DevicePhotoItem(
                        id = id,
                        uri = uri,
                        dateAddedSec = dateAdded,
                        isVideo = false,
                        sourceMeta = MediaSourceMeta(
                            volumeName = volume,
                            mediaKind = MediaSourceMeta.KIND_IMAGE,
                            mediaRowId = id,
                            mediaStoreVersion = rowVersion,
                            displayName = displayName,
                            sizeBytes = sizeBytes,
                            dateTakenMs = dateTaken,
                        ),
                    )
                )
            }
        }
        true
    }.getOrDefault(false)

    // 若个别 OEM 拒绝附加列，单独回退最小投影，绝不导致相册空白
    if (!queryImages(richImageProjection)) {
        result.clear()
        queryImages(minimalImageProjection)
    }

    if (includeVideos) {
        val videoCollection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val videoDateTakenCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.MediaColumns.DATE_TAKEN
        } else {
            @Suppress("DEPRECATION")
            MediaStore.Video.Media.DATE_TAKEN
        }
        val richVideoProjection = buildList {
            add(MediaStore.Video.Media._ID)
            add(MediaStore.Video.Media.DATE_ADDED)
            add(MediaStore.Video.Media.DURATION)
            add(MediaStore.Video.Media.DISPLAY_NAME)
            add(MediaStore.Video.Media.SIZE)
            add(MediaStore.Video.Media.DATE_MODIFIED)
            add(videoDateTakenCol)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(MediaStore.MediaColumns.VOLUME_NAME)
            }
        }.toTypedArray()
        val minimalVideoProjection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.DURATION,
        )
        val videoSort = "${MediaStore.Video.Media.DATE_ADDED} DESC, ${MediaStore.Video.Media._ID} DESC"
        val videos = ArrayList<DevicePhotoItem>(64)

        fun queryVideos(projection: Array<String>): Boolean = runCatching {
            var videoCount = 0
            context.contentResolver.query(
                videoCollection,
                projection,
                null,
                null,
                videoSort,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val nameCol = cursor.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE)
                val modCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_MODIFIED)
                val takenCol = cursor.getColumnIndex(videoDateTakenCol)
                val volCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    cursor.getColumnIndex(MediaStore.MediaColumns.VOLUME_NAME)
                } else {
                    -1
                }
                while (cursor.moveToNext() && videoCount < 200) {
                    val rawId = cursor.getLong(idCol)
                    val dateAdded = cursor.getLong(dateCol)
                    val durMs = cursor.getLong(durCol).coerceAtLeast(0L)
                    val uri = ContentUris.withAppendedId(videoCollection, rawId)
                    val volume = if (volCol >= 0 && !cursor.isNull(volCol)) {
                        cursor.getString(volCol).orEmpty().ifBlank { "external" }
                    } else {
                        "external"
                    }
                    val rowVersion = volumeVersions[volume].orEmpty()
                    val displayName = if (nameCol >= 0 && !cursor.isNull(nameCol)) cursor.getString(nameCol).orEmpty() else ""
                    val sizeBytes = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else -1L
                    val dateModSec = if (modCol >= 0 && !cursor.isNull(modCol)) cursor.getLong(modCol).coerceAtLeast(0L) else 0L
                    val dateTaken = if (takenCol >= 0 && !cursor.isNull(takenCol)) cursor.getLong(takenCol).coerceAtLeast(0L) else 0L
                    // 使用负值空间隔离视频 ID，避免与图片 MediaStore _ID 冲突
                    videos.add(
                        DevicePhotoItem(
                            id = -(rawId + 1L),
                            uri = uri,
                            dateAddedSec = dateAdded,
                            isVideo = true,
                            durationMs = durMs,
                            cacheVersionKey = "${sizeBytes}_${dateModSec}",
                            sourceMeta = MediaSourceMeta(
                                volumeName = volume,
                                mediaKind = MediaSourceMeta.KIND_VIDEO,
                                mediaRowId = rawId,
                                mediaStoreVersion = rowVersion,
                                displayName = displayName,
                                sizeBytes = sizeBytes,
                                dateTakenMs = dateTaken,
                                durationMs = durMs,
                            ),
                        )
                    )
                    videoCount++
                }
            }
            true
        }.getOrDefault(false)

        if (!queryVideos(richVideoProjection)) {
            videos.clear()
            queryVideos(minimalVideoProjection)
        }
        result.addAll(videos)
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
 * 支持直接拖动连选（无需长按）与已选置灰去重的应用内相册选择面板：
 * - 单点照片：切换选中/取消（已发过/本篇已选的媒体置灰禁选并给出轻提示）
 * - 横向直接拖动：立即进入连续多选或连续取消模式（自动跳过禁用项，滑至顶部/底部热区自动滚屏）
 * - 纵向滑动：保持相册原生流畅滚动
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlideSelectPhotoSheet(
    maxSelection: Int,
    allowVideos: Boolean = false,
    usedMediaMatcher: UsedMediaMatcher = UsedMediaMatcher.EMPTY,
    isMatcherReady: Boolean = true,
    onConfirm: (List<Uri>) -> Unit,
    onConfirmItems: ((List<DevicePhotoItem>) -> Unit)? = null,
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
    var disabledTapHint by remember { mutableStateOf<String?>(null) }
    var isPartialAccess by remember(allowVideos) { mutableStateOf(PhotoLibraryPermissionHelper.isPartialAccessOnly(context, allowVideos)) }

    // 预计算有序 ID、已用状态表与禁用集合，网格滚动与拖选每格均为 O(1) 零额外分配
    val orderedIds = remember(photos) { photos.orEmpty().map { it.id } }
    val usageByItemId = remember(photos, usedMediaMatcher) {
        val list = photos.orEmpty()
        if (list.isEmpty() || usedMediaMatcher.isEmpty()) {
            emptyMap()
        } else {
            val map = HashMap<Long, MediaUsageStatus>(minOf(list.size, 64))
            for (item in list) {
                usedMediaMatcher.match(item.sourceMeta)?.let { status ->
                    map[item.id] = status
                }
            }
            map
        }
    }
    val disabledIds = remember(usageByItemId) { usageByItemId.keys }

    val latestOrderedIds by rememberUpdatedState(orderedIds)
    val latestDisabledIds by rememberUpdatedState(disabledIds)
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

    // 返回前台或变更 Android 14+ 部分相册授权时自动刷新列表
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
    }

    // 列表顺序或禁用集合变更时立即中止旧手势、停掉自动滚屏并剔除失效选中项
    LaunchedEffect(orderedIds, disabledIds) {
        activeDrag = null
        autoScrollVelocityPx = 0f
        if (selectedIds.isNotEmpty()) {
            val validIds = orderedIds.toHashSet()
            val cleaned = selectedIds.filter { it in validIds && it !in disabledIds }
            if (cleaned.size != selectedIds.size) {
                selectedIds = cleaned
            }
        }
    }

    LaunchedEffect(disabledTapHint) {
        if (disabledTapHint != null) {
            delay(2_200L)
            disabledTapHint = null
        }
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
                    selectedIds = SlideSelectHelper.applyDragRange(
                        baseSelection = drag.baseSelection,
                        allIds = latestOrderedIds,
                        anchorIndex = drag.anchorIndex,
                        currentIndex = hit,
                        selectMode = drag.selectMode,
                        maxSelection = latestMaxSelection,
                        disabledIds = latestDisabledIds,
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
                    overflow = TextOverflow.Ellipsis,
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
                text = disabledTapHint ?: if (allowVideos) {
                    "横向划过可连续多选照片与视频，灰显项表示已选过"
                } else {
                    "横向划过照片可连续多选，上下滑动浏览相册"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (disabledTapHint != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            )

            Spacer(Modifier.height(8.dp))

            val loadedPhotos = photos
            if (loadedPhotos == null || !isMatcherReady) {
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
                        .pointerInput(orderedIds, disabledIds) {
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
                                                    selectedIds = SlideSelectHelper.applyDragRange(
                                                        baseSelection = baseSelection,
                                                        allIds = latestOrderedIds,
                                                        anchorIndex = anchorIndex,
                                                        currentIndex = finalHit,
                                                        selectMode = selectMode,
                                                        maxSelection = latestMaxSelection,
                                                        disabledIds = latestDisabledIds,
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
                                                val idsNow = latestOrderedIds
                                                val disabledNow = latestDisabledIds
                                                if (anchorIndex !in idsNow.indices) break
                                                val anchorId = idsNow[anchorIndex]
                                                // 起手落在禁用格上时不接管连选，避免吞掉滚动或误选
                                                if (anchorId in disabledNow) break
                                                dragMode = true
                                                baseSelection = latestSelectedIds
                                                selectMode = anchorId !in baseSelection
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
                                                    allIds = idsNow,
                                                    anchorIndex = anchorIndex,
                                                    currentIndex = hitNow,
                                                    selectMode = selectMode,
                                                    maxSelection = latestMaxSelection,
                                                    disabledIds = disabledNow,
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
                                                selectedIds = SlideSelectHelper.applyDragRange(
                                                    baseSelection = baseSelection,
                                                    allIds = latestOrderedIds,
                                                    anchorIndex = anchorIndex,
                                                    currentIndex = hit,
                                                    selectMode = selectMode,
                                                    maxSelection = latestMaxSelection,
                                                    disabledIds = latestDisabledIds,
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
                        val usage = usageByItemId[item.id]
                        val isDisabled = usage != null
                        val orderIdx = if (isDisabled) -1 else selectedIds.indexOf(item.id)
                        val isSelected = orderIdx >= 0
                        val primaryColor = MaterialTheme.colorScheme.primary
                        val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
                        val mediaTypeLabel = if (item.isVideo) "视频" else "照片"

                        val tileInteractionModifier = if (usage != null) {
                            Modifier
                                .semantics {
                                    role = Role.Checkbox
                                    toggleableState = ToggleableState.Off
                                    disabled()
                                    contentDescription = "$mediaTypeLabel，${usage.badgeText}，不可重复选择"
                                }
                                .pointerInput(usage, mediaTypeLabel) {
                                    detectTapGestures {
                                        disabledTapHint = when (usage) {
                                            MediaUsageStatus.IN_CURRENT_DRAFT -> "该${mediaTypeLabel}已在当前草稿中"
                                            MediaUsageStatus.IN_SAVED_DIARY -> "该${mediaTypeLabel}已发过日记，无需重复选择"
                                        }
                                    }
                                }
                        } else {
                            Modifier
                                .semantics {
                                    contentDescription = if (isSelected) {
                                        "已选第 ${orderIdx + 1} 项$mediaTypeLabel"
                                    } else {
                                        "未选$mediaTypeLabel"
                                    }
                                }
                                .toggleable(
                                    value = isSelected,
                                    enabled = true,
                                    role = Role.Checkbox,
                                    onValueChange = {
                                        selectedIds = SlideSelectHelper.toggleSingle(
                                            current = selectedIds,
                                            id = item.id,
                                            maxSelection = maxSelection,
                                            disabledIds = disabledIds,
                                        )
                                    },
                                )
                        }

                        Box(
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .then(tileInteractionModifier),
                        ) {
                            if (item.isVideo) {
                                VideoUriThumbnail(
                                    uri = item.uri,
                                    cacheVersionKey = item.cacheVersionKey,
                                    colorFilter = if (isDisabled) DisabledThumbColorFilter else null,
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
                                    colorFilter = if (isDisabled) DisabledThumbColorFilter else null,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            if (isDisabled) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(DisabledThumbScrim),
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
                                        .background(Color.Black.copy(alpha = if (isDisabled) 0.50f else 0.65f))
                                        .padding(horizontal = 5.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = durText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = if (isDisabled) 0.78f else 1f),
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
                            if (usage != null) {
                                // 右上角已用状态胶囊（与右下角视频时长彻底分角不重叠）
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(DisabledBadgeBg)
                                        .padding(horizontal = 5.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = usage.badgeText,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White.copy(alpha = 0.92f),
                                        maxLines = 1,
                                    )
                                }
                            } else {
                                // 右上角序号圆标（1~9 正圆，10+ 自动微展为胶囊避免两位数拥挤折行）
                                val orderNumber = orderIdx + 1
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(5.dp)
                                        .defaultMinSize(minWidth = 22.dp, minHeight = 22.dp)
                                        .clip(CircleShape)
                                        .background(if (isSelected) primaryColor else Color.Black.copy(alpha = 0.35f))
                                        .border(1.5.dp, Color.White, CircleShape)
                                        .padding(horizontal = if (isSelected && orderNumber >= 10) 5.dp else 0.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (isSelected) {
                                        Text(
                                            text = "$orderNumber",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = onPrimaryColor,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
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
                val effectiveSelectedCount = selectedIds.count { it !in disabledIds }
                Button(
                    enabled = effectiveSelectedCount > 0,
                    onClick = {
                        val map = photos.orEmpty().associateBy { it.id }
                        val items = selectedIds
                            .asSequence()
                            .filter { it !in disabledIds }
                            .mapNotNull { map[it] }
                            .toList()
                        if (items.isNotEmpty()) {
                            if (onConfirmItems != null) {
                                onConfirmItems(items)
                            } else {
                                onConfirm(items.map { it.uri })
                            }
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = when {
                            effectiveSelectedCount == 0 && allowVideos -> "请选择照片或视频"
                            effectiveSelectedCount == 0 -> "请选择照片"
                            allowVideos -> "添加已选（${effectiveSelectedCount} 项）"
                            else -> "添加已选（${effectiveSelectedCount} 张）"
                        },
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

private const val VIDEO_THUMB_TARGET_PX = 240
private const val VIDEO_THUMB_CACHE_MAX_BYTES = 8 * 1024 * 1024 // 8 MiB 硬上限，按实际 Bitmap.allocationByteCount 精确计量

private data class CachedVideoThumb(
    val imageBitmap: ImageBitmap,
    val allocationBytes: Int,
)

private val VideoThumbnailMemoryCache: LruCache<String, CachedVideoThumb> =
    object : LruCache<String, CachedVideoThumb>(VIDEO_THUMB_CACHE_MAX_BYTES) {
        override fun sizeOf(key: String, value: CachedVideoThumb): Int =
            value.allocationBytes.coerceAtLeast(1)
    }

@Composable
internal fun VideoUriThumbnail(
    uri: Uri,
    modifier: Modifier = Modifier,
    cacheVersionKey: String = "",
    colorFilter: ColorFilter? = null,
) {
    val context = LocalContext.current
    val cacheKey = if (cacheVersionKey.isNotBlank()) "${uri}|$cacheVersionKey" else uri.toString()
    val cachedThumb = remember(cacheKey) { VideoThumbnailMemoryCache.get(cacheKey)?.imageBitmap }
    val thumb by produceState<ImageBitmap?>(initialValue = cachedThumb, cacheKey) {
        if (cachedThumb != null) {
            value = cachedThumb
            return@produceState
        }
        value = null
        val loaded = withContext(Dispatchers.IO) {
            val rawBmp = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    context.contentResolver.loadThumbnail(uri, Size(VIDEO_THUMB_TARGET_PX, VIDEO_THUMB_TARGET_PX), null)
                } else {
                    // Android 9 仅对校验通过的 external 卷标准 MediaStore 视频 URI 走旧缩略图查询，避免 internal/Document URI 尾号撞库取错封面
                    val parsed = ImportedMediaSourceStore.parseStandardMediaStoreRow(uri, isVideo = true)
                    if (parsed != null && parsed.first.equals("external", ignoreCase = true)) {
                        @Suppress("DEPRECATION")
                        MediaStore.Video.Thumbnails.getThumbnail(
                            context.contentResolver,
                            parsed.second,
                            MediaStore.Video.Thumbnails.MINI_KIND,
                            null,
                        )
                    } else {
                        null
                    }
                }
            }.getOrNull() ?: runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    retriever.getScaledFrameAtTime(
                        0L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        VIDEO_THUMB_TARGET_PX,
                        VIDEO_THUMB_TARGET_PX,
                    )
                } finally {
                    runCatching { retriever.release() }
                }
            }.getOrNull()
            rawBmp?.let { bmp ->
                val maxEdge = maxOf(bmp.width, bmp.height)
                val finalBmp = if (maxEdge > VIDEO_THUMB_TARGET_PX * 2) {
                    val ratio = VIDEO_THUMB_TARGET_PX.toFloat() / maxEdge.toFloat()
                    val tw = (bmp.width * ratio).toInt().coerceAtLeast(1)
                    val th = (bmp.height * ratio).toInt().coerceAtLeast(1)
                    val scaled = bmp.scale(tw, th, true)
                    if (scaled !== bmp) bmp.recycle()
                    scaled
                } else {
                    bmp
                }
                val bytes = finalBmp.allocationByteCount.coerceAtLeast(1)
                CachedVideoThumb(
                    imageBitmap = finalBmp.asImageBitmap(),
                    allocationBytes = bytes,
                )
            }
        }
        if (loaded != null) {
            VideoThumbnailMemoryCache.put(cacheKey, loaded)
        }
        value = loaded?.imageBitmap
    }
    if (thumb != null) {
        Image(
            bitmap = thumb!!,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            colorFilter = colorFilter,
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
                color = Color.White.copy(alpha = if (colorFilter != null) 0.35f else 0.7f),
            )
        }
    }
}
