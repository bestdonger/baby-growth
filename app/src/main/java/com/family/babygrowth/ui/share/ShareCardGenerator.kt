package com.family.babygrowth.ui.share

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import androidx.core.graphics.toColorInt
import androidx.core.graphics.withSave
import androidx.exifinterface.media.ExifInterface
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import com.family.babygrowth.ui.components.rememberExistingMediaFile
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.family.babygrowth.AppContainer
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.growth.GrowthMetric
import com.family.babygrowth.data.vaccine.DoseStatus
import com.family.babygrowth.data.vaccine.VaccineScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.max

data class ShareCardData(
    val babyName: String,
    val ageText: String,
    val daysOld: Long,
    val weightText: String,
    val heightText: String,
    val vaccineText: String,
    val headline: String,
    val footerDate: String,
)

object ShareCardGenerator {
    private const val WIDTH = 1080
    private const val HEIGHT = 1440

    fun renderBitmap(
        data: ShareCardData,
        avatarFile: File?,
        featuredPhotoFile: File?,
    ): Bitmap {
        val bmp = createBitmap(WIDTH, HEIGHT)
        val canvas = Canvas(bmp)

        // 1. 柔和奶油→蜜桃渐变背景
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(),
                intArrayOf("#FFF9F4".toColorInt(), "#FFEAE3".toColorInt(), "#FFF4EE".toColorInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), bgPaint)

        // 装饰柔光圆斑
        val decoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = "#44FFFFFF".toColorInt() }
        canvas.drawCircle(140f, 160f, 200f, decoPaint)
        canvas.drawCircle(960f, 1280f, 240f, decoPaint)

        // 2. 主白色圆角纪念画纸
        val cardRect = RectF(64f, 76f, WIDTH - 64f, HEIGHT - 96f)
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            setShadowLayer(28f, 0f, 12f, "#22B86A5E".toColorInt())
        }
        canvas.drawRoundRect(cardRect, 48f, 48f, cardPaint)

        // 3. 顶部宝宝头像 + 名字 + 月龄
        val avatarCenterX = 186f
        val avatarCenterY = 198f
        val avatarRadius = 68f
        val avatarBmp = avatarFile?.takeIf { it.exists() }?.let { decodeSampled(it, 320) }
        if (avatarBmp != null) {
            drawCircleBitmap(canvas, avatarBmp, avatarCenterX, avatarCenterY, avatarRadius)
            avatarBmp.recycle()
        } else {
            val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = "#A63722".toColorInt() }
            canvas.drawCircle(avatarCenterX, avatarCenterY, avatarRadius, circlePaint)
            val initPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 54f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val fm = initPaint.fontMetrics
            canvas.drawText(data.babyName.take(1), avatarCenterX, avatarCenterY - (fm.ascent + fm.descent) / 2f, initPaint)
        }

        val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = "#3E2D28".toColorInt()
            textSize = 54f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(data.babyName, 286f, 188f, namePaint)

        val agePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = "#8A726A".toColorInt()
            textSize = 34f
        }
        canvas.drawText("${data.ageText} · 来到世界第 ${data.daysOld + 1} 天", 286f, 240f, agePaint)

        // 4. 中央主视觉照片区（拍立得圆角框；无照片时画温馨徽章）
        val photoRect = RectF(112f, 308f, WIDTH - 112f, 896f)
        val photoBmp = featuredPhotoFile?.takeIf { it.exists() }?.let { decodeSampled(it, 1080) }
        if (photoBmp != null) {
            drawRoundedCropBitmap(canvas, photoBmp, photoRect, 34f)
            photoBmp.recycle()
        } else {
            val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = "#FFF2EC".toColorInt() }
            canvas.drawRoundRect(photoRect, 34f, 34f, placeholderPaint)
            val bigDayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = "#A63722".toColorInt()
                textSize = 112f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("Day ${data.daysOld + 1}", photoRect.centerX(), photoRect.centerY() + 14f, bigDayPaint)
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = "#76554D".toColorInt()
                textSize = 36f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("慢慢长大，岁岁平安", photoRect.centerX(), photoRect.centerY() + 82f, subPaint)
        }

        // 5. 标题 / 祝福语
        val headlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = "#3E2D28".toColorInt()
            textSize = 44f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(data.headline.take(20), WIDTH / 2f, 978f, headlinePaint)

        // 6. 底部三项成长指标胶囊
        val pillY = 1030f
        val pillH = 186f
        val gap = 22f
        val totalW = (WIDTH - 224f)
        val pillW = (totalW - gap * 2) / 3f
        val items = listOf(
            Triple("体重", data.weightText, "#FFF1EE"),
            Triple("身长", data.heightText, "#EEF7F2"),
            Triple("疫苗进度", data.vaccineText, "#F0F2FC"),
        )
        items.forEachIndexed { idx, (label, value, bgHex) ->
            val left = 112f + idx * (pillW + gap)
            val rect = RectF(left, pillY, left + pillW, pillY + pillH)
            val pBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgHex.toColorInt() }
            canvas.drawRoundRect(rect, 28f, 28f, pBg)

            val pLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = "#7D6B65".toColorInt()
                textSize = 30f
                textAlign = Paint.Align.CENTER
            }
            val pVal = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = "#3E2D28".toColorInt()
                textSize = 36f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(label, rect.centerX(), rect.top + 68f, pLabel)
            canvas.drawText(value, rect.centerX(), rect.top + 132f, pVal)
        }

        // 7. 落款
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = "#76554D".toColorInt()
            textSize = 28f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("宝宝成长记 · ${data.footerDate}", WIDTH / 2f, HEIGHT - 134f, footerPaint)

        return bmp
    }

    private fun decodeSampled(file: File, maxDim: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        val sample = com.family.babygrowth.data.PhotoStore.computeSafeSampleSize(
            width = opts.outWidth,
            height = opts.outHeight,
            maxEdge = maxDim,
            maxDecodePixels = 6_000_000L,
        )
        val raw = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return null
        return applyExifOrientation(file, raw)
    }

    private fun applyExifOrientation(file: File, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return runCatching {
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap) bitmap.recycle()
            rotated
        }.getOrDefault(bitmap)
    }

    private fun drawCircleBitmap(canvas: Canvas, src: Bitmap, cx: Float, cy: Float, r: Float) {
        canvas.withSave {
            val path = Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }
            clipPath(path)
            drawCenterCrop(this, src, RectF(cx - r, cy - r, cx + r, cy + r))
        }
    }

    private fun drawRoundedCropBitmap(canvas: Canvas, src: Bitmap, dst: RectF, radius: Float) {
        canvas.withSave {
            val path = Path().apply { addRoundRect(dst, radius, radius, Path.Direction.CW) }
            clipPath(path)
            drawCenterCrop(this, src, dst)
        }
    }

    private fun drawCenterCrop(canvas: Canvas, src: Bitmap, dst: RectF) {
        val scale = max(dst.width() / src.width.toFloat(), dst.height() / src.height.toFloat())
        val dx = dst.left + (dst.width() - src.width * scale) / 2f
        val dy = dst.top + (dst.height() - src.height * scale) / 2f
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(dx, dy)
        }
        canvas.drawBitmap(src, matrix, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    }

    fun prepareShareChooserIntent(context: Context, bitmap: Bitmap): Intent {
        val dir = File(context.cacheDir, "share_cards").apply { mkdirs() }
        // 每次分享使用独立文件与 URI，防止连续分享时覆盖上一个接收应用尚未读取的图片；保留最近 5 张旧缓存
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(5)?.forEach { it.delete() }
        val file = File(dir, "baby_growth_card_${UUID.randomUUID()}.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 95, it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(intent, "分享宝宝成长纪念卡")
    }

    fun shareBitmap(context: Context, bitmap: Bitmap) {
        val chooser = prepareShareChooserIntent(context, bitmap)
        context.startActivity(chooser)
    }

    fun saveToGallery(context: Context, bitmap: Bitmap, fileName: String): Result<String> = runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$fileName.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/宝宝成长记")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("无法创建相册图片")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)) {
                    throw IllegalStateException("图片编码失败")
                }
            } ?: throw IllegalStateException("无法写入相册")
            if (Build.VERSION.SDK_INT >= 29) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
        "已保存到系统相册（Pictures/宝宝成长记）"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareCardSheet(
    container: AppContainer,
    child: Child,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val growthState by remember(child.id) { container.repo.growth(child.id) }.collectAsState(initial = null)
    val vacRecordsState by remember(child.id) { container.repo.vaccinations(child.id) }.collectAsState(initial = null)
    val vacOptionsState by remember(child.id) { container.repo.vaccineOptions(child.id) }.collectAsState(initial = null)
    val diariesState by remember(child.id) { container.repo.diaryWithPhotos(child.id) }.collectAsState(initial = null)
    val diaryVideosState by remember(child.id) { container.repo.diaryVideos(child.id) }.collectAsState(initial = null)
    val growth = growthState ?: return
    val vacRecords = vacRecordsState ?: return
    val vacOptions = vacOptionsState ?: return
    val diaries = diariesState ?: return
    val diaryVideos = diaryVideosState ?: return

    val today = remember { LocalDate.now() }
    val daysOld = ChronoUnit.DAYS.between(LocalDate.ofEpochDay(child.birthDay), today).coerceAtLeast(0)
    val plans = remember(child, vacRecords, vacOptions, today) {
        VaccineScheduler.planFor(child, container.vaccineCatalog, vacRecords, vacOptions, today)
    }
    val doneVac = plans.count { it.status == DoseStatus.DONE }
    val totalVac = plans.count { it.status != DoseStatus.SKIPPED && it.status != DoseStatus.EXPIRED }.coerceAtLeast(1)

    val latestW = growth.firstOrNull { it.weightKg != null }
    val latestH = growth.firstOrNull { it.heightCm != null }
    val wTable = remember { container.whoLms.table(GrowthMetric.WEIGHT) }
    val hTable = remember { container.whoLms.table(GrowthMetric.HEIGHT) }

    val defaultMilestone = diaries.firstOrNull { !it.first.milestone.isNullOrBlank() }?.first?.milestone
    var headline by remember(child.id) {
        mutableStateOf(defaultMilestone?.let { "★ $it" } ?: "${child.name}的${Formatters.ageText(child.birthDay)}纪念")
    }
    val defaultPhoto = remember(diaries, diaryVideos, child.avatarPath) {
        val videosBySync = diaryVideos.groupBy { it.diarySyncId }
        diaries.firstNotNullOfOrNull { (entry, photos) ->
            photos.firstOrNull()?.path
                ?: videosBySync[entry.syncId]?.firstOrNull { it.posterPath.isNotBlank() }?.posterPath
        } ?: child.avatarPath
    }
    var customPhotoPath by remember(child.id) { mutableStateOf<String?>(null) }
    var tempPickedPath by remember { mutableStateOf<String?>(null) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    val featuredPath = customPhotoPath ?: defaultPhoto
    val cardData = remember(child, headline, latestW, latestH, doneVac, totalVac, daysOld) {
        val wStr = latestW?.weightKg?.let { w ->
            val p = wTable.assess(child.gender, (latestW.day - child.birthDay).toInt(), w)?.shortLabel()
            "${"%.1f".format(w)}kg" + (p?.let { " $it" } ?: "")
        } ?: "--"
        val hStr = latestH?.heightCm?.let { h ->
            val p = hTable.assess(child.gender, (latestH.day - child.birthDay).toInt(), h)?.shortLabel()
            "${"%.1f".format(h)}cm" + (p?.let { " $it" } ?: "")
        } ?: "--"
        ShareCardData(
            babyName = child.name,
            ageText = Formatters.ageText(child.birthDay, today),
            daysOld = daysOld,
            weightText = wStr,
            heightText = hStr,
            vaccineText = "$doneVac/$totalVac 剂",
            headline = headline.ifBlank { "${child.name}成长纪念" },
            footerDate = Formatters.date(today),
        )
    }

    val avatar = rememberExistingMediaFile(container.photoStore, child.avatarPath)
    val featured = rememberExistingMediaFile(container.photoStore, featuredPath)
    val request = remember(cardData, avatar, featured) { Any() }
    var rendered by remember { mutableStateOf<Pair<Any, Bitmap>?>(null) }
    var importing by remember { mutableStateOf(false) }
    val previewBitmap = rendered?.takeIf { it.first === request && !importing }?.second
    LaunchedEffect(request) {
        if (rendered != null) {
            kotlinx.coroutines.delay(220L)
        }
        val bmp = withContext(Dispatchers.IO) {
            ShareCardGenerator.renderBitmap(
                data = cardData,
                avatarFile = avatar,
                featuredPhotoFile = featured,
            )
        }
        rendered = request to bmp
    }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null && !importing) {
            importing = true
            scope.launch {
                val p = try {
                    container.photoStore.importFromUri(uri)
                } finally {
                    importing = false
                }
                if (p != null) {
                    tempPickedPath?.let { container.repo.scheduleCleanupUnreferencedPhotos(listOf(it)) }
                    tempPickedPath = p
                    customPhotoPath = p
                }
            }
        }
    }

    androidx.compose.runtime.DisposableEffect(child.id) {
        onDispose {
            tempPickedPath?.let { container.repo.scheduleCleanupUnreferencedPhotos(listOf(it)) }
            tempPickedPath = null
        }
    }

    fun cleanupAndDismiss() {
        tempPickedPath?.let { container.repo.scheduleCleanupUnreferencedPhotos(listOf(it)) }
        tempPickedPath = null
        onDismiss()
    }

    val legacyWritePermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            val bmp = previewBitmap ?: return@rememberLauncherForActivityResult
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    ShareCardGenerator.saveToGallery(context, bmp, "baby_${child.name}_${Formatters.date(today)}")
                }
                statusMsg = res.getOrElse { "保存失败：${it.message}" }
            }
        } else {
            statusMsg = "未授予存储权限，可使用「分享给微信/家人」发送图片"
        }
    }

    ModalBottomSheet(onDismissRequest = ::cleanupAndDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("宝宝成长纪念卡", style = MaterialTheme.typography.titleLarge)

            rendered?.second?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "成长纪念卡预览",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(3f / 4f)
                        .clip(RoundedCornerShape(16.dp)),
                )
            }

            OutlinedTextField(
                value = headline,
                onValueChange = { headline = it },
                label = { Text("卡片祝福语 / 里程碑标题") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedButton(
                enabled = !importing,
                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("换一张卡片主照片")
            }

            statusMsg?.let { msg ->
                Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    enabled = previewBitmap != null,
                    onClick = {
                        val bmp = previewBitmap ?: return@OutlinedButton
                        if (Build.VERSION.SDK_INT < 29 &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                        ) {
                            legacyWritePermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                            return@OutlinedButton
                        }
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                ShareCardGenerator.saveToGallery(context, bmp, "baby_${child.name}_${Formatters.date(today)}")
                            }
                            statusMsg = res.getOrElse { "保存失败：${it.message}" }
                        }
                    },
                    modifier = Modifier.weight(1f).sizeIn(minHeight = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        text = "保存到相册",
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }

                com.family.babygrowth.ui.components.KeepsakePrimaryButton(
                    enabled = previewBitmap != null,
                    onClick = {
                        val bmp = previewBitmap ?: return@KeepsakePrimaryButton
                        scope.launch {
                            val chooserRes = withContext(Dispatchers.IO) {
                                runCatching { ShareCardGenerator.prepareShareChooserIntent(context, bmp) }
                            }
                            chooserRes.fold(
                                onSuccess = { chooser ->
                                    runCatching { context.startActivity(chooser) }
                                        .onFailure { statusMsg = "未找到可用的分享应用" }
                                },
                                onFailure = { statusMsg = "生成分享图片失败：${it.message ?: "未知错误"}" },
                            )
                        }
                    },
                    modifier = Modifier.weight(1f).sizeIn(minHeight = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(
                        text = "分享给家人",
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
