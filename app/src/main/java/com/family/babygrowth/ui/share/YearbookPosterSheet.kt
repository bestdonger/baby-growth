package com.family.babygrowth.ui.share

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import com.family.babygrowth.ui.components.rememberExistingMediaFile
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.family.babygrowth.AppContainer
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.vaccine.DoseStatus
import com.family.babygrowth.data.vaccine.VaccineScheduler
import com.family.babygrowth.ui.theme.AppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun YearbookPosterSheet(
    container: AppContainer,
    child: Child,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val diaryFlow = remember(child.id) { container.repo.diaryWithPhotos(child.id) }
    val videoFlow = remember(child.id) { container.repo.diaryVideos(child.id) }
    val teethFlow = remember(child.id) { container.repo.teeth(child.id) }
    val vacFlow = remember(child.id) { container.repo.vaccinations(child.id) }
    val optFlow = remember(child.id) { container.repo.vaccineOptions(child.id) }

    val diaryWithPhotos by diaryFlow.collectAsState(initial = null)
    val diaryVideos by videoFlow.collectAsState(initial = null)
    val teeth by teethFlow.collectAsState(initial = null)
    val vaccinations by vacFlow.collectAsState(initial = null)
    val enabledOptions by optFlow.collectAsState(initial = null)

    val isLoaded = diaryVideos != null && diaryWithPhotos != null && teeth != null && vaccinations != null && enabledOptions != null

    val today = remember { LocalDate.now() }
    val birthDate = remember(child.birthDay) { LocalDate.ofEpochDay(child.birthDay) }
    val daysOld = remember(birthDate, today) { ChronoUnit.DAYS.between(birthDate, today).coerceAtLeast(0L) }

    val autoSlots = remember(birthDate, today, diaryWithPhotos, diaryVideos) {
        val videosBySync = diaryVideos.orEmpty().groupBy { it.diarySyncId }
        val enriched = diaryWithPhotos.orEmpty().map { (entry, photos) ->
            if (photos.isNotEmpty() || entry.syncId.isBlank()) {
                entry to photos
            } else {
                val poster = videosBySync[entry.syncId]?.firstOrNull { it.posterPath.isNotBlank() }?.posterPath
                if (poster != null) {
                    entry to listOf(com.family.babygrowth.data.db.Photo(ownerType = com.family.babygrowth.data.db.Photo.DIARY, ownerId = entry.id, path = poster))
                } else {
                    entry to photos
                }
            }
        }
        YearbookMonthSlotPicker.buildSlots(birthDate, today, enriched)
    }

    var headline by remember(child.id) { mutableStateOf("${child.name}的成长年鉴") }
    var style by remember(child.id) { mutableStateOf(YearbookStyle.WARM_CREAM) }
    var customOverrides by remember(child.id) { mutableStateOf<Map<Int, String?>>(emptyMap()) }
    var tempImportedPaths by remember(child.id) { mutableStateOf<List<String>>(emptyList()) }
    var pickingMonthIndex by remember(child.id) { mutableStateOf<Int?>(null) }
    var previewBitmap by remember(child.id) { mutableStateOf<Bitmap?>(null) }
    var isExporting by remember(child.id) { mutableStateOf(false) }
    var statusMsg by remember(child.id) { mutableStateOf<String?>(null) }

    val effectiveSlots = remember(autoSlots, customOverrides) {
        autoSlots.map { slot ->
            if (customOverrides.containsKey(slot.monthIndex)) {
                slot.copy(photoPath = customOverrides[slot.monthIndex])
            } else {
                slot
            }
        }
    }

    val doneVaccineCount = remember(child, vaccinations, enabledOptions, today) {
        VaccineScheduler.planFor(child, container.vaccineCatalog, vaccinations.orEmpty(), enabledOptions.orEmpty(), today)
            .count { it.status == DoseStatus.DONE }
    }
    val milestoneCount = remember(diaryWithPhotos) {
        diaryWithPhotos.orEmpty().count { !it.first.milestone.isNullOrBlank() }
    }

    val cs = MaterialTheme.colorScheme
    val sem = AppTheme.colors
    val paletteColors = remember(style, cs, sem) {
        when (style) {
            YearbookStyle.WARM_CREAM -> YearbookPaletteColors.WARM_CREAM
            YearbookStyle.FOLLOW_THEME -> YearbookPaletteColors(
                bgStart = sem.heroGradientStart.toArgb(),
                bgEnd = sem.heroGradientEnd.toArgb(),
                paperBg = cs.surface.toArgb(),
                accent = cs.primary.toArgb(),
                accentSoft = cs.primaryContainer.toArgb(),
                inkPrimary = cs.onSurface.toArgb(),
                inkSecondary = cs.onSurfaceVariant.toArgb(),
                tileEmptyBg = cs.surfaceVariant.toArgb(),
            )
        }
    }

    val posterData = remember(
        child.name,
        child.birthDay,
        today,
        headline,
        effectiveSlots,
        daysOld,
        teeth,
        doneVaccineCount,
        milestoneCount,
    ) {
        YearbookPosterData(
            babyName = child.name,
            ageText = Formatters.ageText(child.birthDay, today),
            headline = headline.trim().ifBlank { "${child.name}的成长年鉴" },
            slots = effectiveSlots,
            daysOld = daysOld,
            eruptedToothCount = teeth.orEmpty().size,
            vaccineDoneCount = doneVaccineCount,
            milestoneCount = milestoneCount,
            footerDate = Formatters.date(today),
        )
    }

    val availablePhotos = effectiveSlots.mapNotNull { slot ->
        val path = slot.photoPath ?: return@mapNotNull null
        rememberExistingMediaFile(container.photoStore, path)?.let { path to it }
    }.toMap()

    // 预览图使用 540px 半分辨率 + 180ms 防抖 + 协程取消检查，且绝不手动 recycle 已交付 Compose 的 Bitmap
    var previewReady by remember(isLoaded, posterData, paletteColors, availablePhotos) { mutableStateOf(false) }
    val canExport = previewReady && !isExporting && pickingMonthIndex == null
    LaunchedEffect(isLoaded, posterData, paletteColors, availablePhotos) {
        if (!isLoaded) return@LaunchedEffect
        delay(180L)
        val rendered = withContext(Dispatchers.IO) {
            YearbookPosterGenerator.renderBitmap(
                data = posterData,
                photoResolver = availablePhotos::get,
                colors = paletteColors,
                targetWidth = YearbookPosterGenerator.PREVIEW_WIDTH,
                isCancelled = { !isActive },
            )
        }
        if (rendered != null) {
            previewBitmap = rendered
            previewReady = true
        }
    }

    DisposableEffect(child.id) {
        onDispose {
            if (tempImportedPaths.isNotEmpty()) {
                container.repo.scheduleCleanupUnreferencedPhotos(tempImportedPaths)
            }
        }
    }

    fun exportFullRes(action: (Bitmap) -> Result<String>) {
        if (!canExport) return
        val snapshotData = posterData
        val snapshotColors = paletteColors
        scope.launch {
            isExporting = true
            statusMsg = "正在生成高清年鉴长图…"
            val res = withContext(Dispatchers.IO) {
                val fullBmp = YearbookPosterGenerator.renderBitmap(
                    data = snapshotData,
                    photoResolver = availablePhotos::get,
                    colors = snapshotColors,
                    targetWidth = YearbookPosterGenerator.FULL_WIDTH,
                ) ?: return@withContext Result.failure<String>(IllegalStateException("生成海报失败"))
                try {
                    action(fullBmp)
                } finally {
                    fullBmp.recycle()
                }
            }
            isExporting = false
            statusMsg = res.getOrElse { "操作失败：${it.message}" }
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        val monthIdx = pickingMonthIndex
        if (uri == null || monthIdx == null) {
            pickingMonthIndex = null
        } else {
            scope.launch {
                try {
                    val imported = container.photoStore.importFromUri(uri)
                    if (imported != null) {
                        tempImportedPaths = tempImportedPaths + imported
                        customOverrides = customOverrides + (monthIdx to imported)
                        statusMsg = "已替换第 $monthIdx 月照片"
                    }
                } finally {
                    pickingMonthIndex = null
                }
            }
        }
    }

    val legacyWritePermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            exportFullRes { bmp ->
                ShareCardGenerator.saveToGallery(context, bmp, "yearbook_${child.name}_${Formatters.date(today)}")
            }
        } else {
            statusMsg = "未授予存储权限，可使用「分享给家人」直接发送"
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("成长年鉴高清长图", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                "已按宝宝当前月龄自动挑选各月日记代表照，点击下方月份标签可随时从相册替换。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val bmp = previewBitmap
            if (!isLoaded || bmp == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            } else {
                val ratio = (bmp.width.toFloat() / bmp.height.toFloat()).coerceIn(0.45f, 1.5f)
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "成长年鉴长图预览",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(ratio)
                        .clip(RoundedCornerShape(16.dp)),
                )
            }

            OutlinedTextField(
                value = headline,
                onValueChange = { if (it.length <= 28) headline = it },
                label = { Text("年鉴标题") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                YearbookStyle.entries.forEach { s ->
                    FilterChip(
                        selected = style == s,
                        onClick = { style = s },
                        label = { Text(s.label) },
                    )
                }
            }

            Text(
                "点击月份替换照片：",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                effectiveSlots.forEach { slot ->
                    FilterChip(
                        selected = slot.photoPath != null,
                        enabled = isLoaded && !isExporting && pickingMonthIndex == null,
                        onClick = {
                            pickingMonthIndex = slot.monthIndex
                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        label = { Text(slot.label) },
                    )
                }
            }

            statusMsg?.let { msg ->
                Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    enabled = canExport,
                    onClick = {
                        if (Build.VERSION.SDK_INT < 29 &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                        ) {
                            legacyWritePermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                            return@OutlinedButton
                        }
                        exportFullRes { fullBmp ->
                            ShareCardGenerator.saveToGallery(context, fullBmp, "yearbook_${child.name}_${Formatters.date(today)}")
                        }
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                ) { Text("保存到相册") }

                com.family.babygrowth.ui.components.KeepsakePrimaryButton(
                    enabled = canExport,
                    onClick = {
                        if (!canExport) return@KeepsakePrimaryButton
                        val snapshotData = posterData
                        val snapshotColors = paletteColors
                        scope.launch {
                            isExporting = true
                            statusMsg = "正在生成高清年鉴长图…"
                            val chooserRes = withContext(Dispatchers.IO) {
                                val fullBmp = YearbookPosterGenerator.renderBitmap(
                                    data = snapshotData,
                                    photoResolver = availablePhotos::get,
                                    colors = snapshotColors,
                                    targetWidth = YearbookPosterGenerator.FULL_WIDTH,
                                ) ?: return@withContext Result.failure<android.content.Intent>(IllegalStateException("生成海报失败"))
                                try {
                                    runCatching { ShareCardGenerator.prepareShareChooserIntent(context, fullBmp) }
                                } finally {
                                    fullBmp.recycle()
                                }
                            }
                            isExporting = false
                            statusMsg = chooserRes.fold(
                                onSuccess = { chooser ->
                                    runCatching {
                                        context.startActivity(chooser)
                                        "已调起系统分享"
                                    }.getOrElse { "未找到可用的分享应用" }
                                },
                                onFailure = { "操作失败：${it.message}" },
                            )
                        }
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                ) { Text("分享给家人") }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
