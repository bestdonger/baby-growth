package com.family.babygrowth.data

import androidx.core.content.edit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import android.os.Build
import com.family.babygrowth.data.backup.BackupCodec
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max

enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色");

    fun resolveDark(systemInDarkTheme: Boolean): Boolean = when (this) {
        SYSTEM -> systemInDarkTheme
        LIGHT -> false
        DARK -> true
    }

    companion object {
        fun fromStoredName(raw: String?): ThemeMode =
            entries.firstOrNull { it.name == raw } ?: SYSTEM

        /** 首页日/夜快捷按钮按当前实际外观翻转为显式 LIGHT 或 DARK */
        fun toggledFromEffective(currentlyDark: Boolean): ThemeMode =
            if (currentlyDark) LIGHT else DARK
    }
}

enum class ThemePalette(
    val id: String,
    val label: String,
    val subtitle: String,
    val description: String,
) {
    PEACH("peach", "暖阳蜜桃", "Peach", "明快温暖的蜜桃奶油画布"),
    ROSE_PINE("rose_pine", "复古手账", "Rosé Pine", "羊皮纸玫瑰与午夜紫蓝"),
    NORD("nord", "北欧冰川", "Nord", "清冷霜蓝与极夜极光"),
    CATPPUCCIN("catppuccin", "糖果粉彩", "Catppuccin", "柔和薰衣草紫与糖果多巴胺"),
    MATCHA("matcha", "森系抹茶", "Matcha", "清新奶绿画布与深林松针");

    companion object {
        fun fromStoredId(raw: String?): ThemePalette {
            val cleaned = raw?.trim().orEmpty()
            if (cleaned.isEmpty()) return PEACH
            entries.firstOrNull {
                it.id.equals(cleaned, ignoreCase = true) || it.name.equals(cleaned, ignoreCase = true)
            }?.let { return it }
            // 兼容 v3.7 旧版配色 ID，无损升级到对应高辨识度主题
            return when (cleaned.lowercase()) {
                "coral" -> PEACH
                "oat_latte" -> ROSE_PINE
                "sea_mist" -> NORD
                "dusk_plum" -> CATPPUCCIN
                "sage" -> MATCHA
                else -> PEACH
            }
        }
    }
}

class AppPrefs(context: Context) {
    private val sp = context.getSharedPreferences("baby_growth_prefs", Context.MODE_PRIVATE)

    private val _activeChildId = MutableStateFlow(sp.getLong(KEY_ACTIVE_CHILD, -1L).takeIf { it > 0 })
    val activeChildId: StateFlow<Long?> = _activeChildId.asStateFlow()

    private val _reminderEnabled = MutableStateFlow(sp.getBoolean(KEY_REMINDER_ENABLED, true))
    val reminderEnabled: StateFlow<Boolean> = _reminderEnabled.asStateFlow()

    private val _reminderDaysBefore = MutableStateFlow(sp.getInt(KEY_REMINDER_DAYS, 3))
    val reminderDaysBefore: StateFlow<Int> = _reminderDaysBefore.asStateFlow()

    private val _themeMode = MutableStateFlow(ThemeMode.fromStoredName(sp.getString(KEY_THEME_MODE, null)))
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _themePalette = MutableStateFlow(ThemePalette.fromStoredId(sp.getString(KEY_THEME_PALETTE, null)))
    val themePalette: StateFlow<ThemePalette> = _themePalette.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        sp.edit { putString(KEY_THEME_MODE, mode.name) }
    }

    fun setThemePalette(palette: ThemePalette) {
        _themePalette.value = palette
        sp.edit { putString(KEY_THEME_PALETTE, palette.id) }
    }

    fun setActiveChildId(id: Long?) {
        _activeChildId.value = id
        sp.edit { putLong(KEY_ACTIVE_CHILD, id ?: -1L) }
    }

    fun setReminderEnabled(enabled: Boolean) {
        _reminderEnabled.value = enabled
        sp.edit { putBoolean(KEY_REMINDER_ENABLED, enabled) }
    }

    fun setReminderDaysBefore(days: Int) {
        val clamped = days.coerceIn(0, 14)
        _reminderDaysBefore.value = clamped
        sp.edit { putInt(KEY_REMINDER_DAYS, clamped) }
    }

    fun sentReminderKeys(): Set<String> =
        sp.getStringSet(KEY_SENT_REMINDERS, emptySet())?.toSet() ?: emptySet()

    fun markRemindersSent(keys: Collection<String>) {
        if (keys.isEmpty()) return
        val merged = sentReminderKeys().toMutableSet().apply { addAll(keys) }
        val trimmed = if (merged.size > 300) merged.sorted().takeLast(300).toSet() else merged
        sp.edit { putStringSet(KEY_SENT_REMINDERS, trimmed) }
    }

    fun lastUpdateCheckAt(): Long = sp.getLong(KEY_LAST_UPDATE_CHECK, 0L)

    fun setLastUpdateCheckAt(ts: Long) {
        sp.edit { putLong(KEY_LAST_UPDATE_CHECK, ts) }
    }

    fun lastUpdateCheckDay(): Long = sp.getLong(KEY_LAST_UPDATE_CHECK_DAY, 0L)

    fun setLastUpdateCheckDay(epochDay: Long) {
        sp.edit { putLong(KEY_LAST_UPDATE_CHECK_DAY, epochDay) }
    }

    fun lastUpdatePromptDay(): Long = sp.getLong(KEY_LAST_UPDATE_PROMPT_DAY, 0L)

    fun lastUpdatePromptVersionCode(): Int = sp.getInt(KEY_LAST_UPDATE_PROMPT_CODE, 0)

    fun setLastUpdatePrompt(epochDay: Long, versionCode: Int) {
        sp.edit {
            putLong(KEY_LAST_UPDATE_PROMPT_DAY, epochDay)
            putInt(KEY_LAST_UPDATE_PROMPT_CODE, versionCode)
        }
    }

    fun cachedUpdateManifestJson(): String = sp.getString(KEY_CACHED_UPDATE_MANIFEST, "") ?: ""

    fun setCachedUpdateManifestJson(rawJson: String?) {
        sp.edit {
            if (rawJson.isNullOrBlank()) remove(KEY_CACHED_UPDATE_MANIFEST)
            else putString(KEY_CACHED_UPDATE_MANIFEST, rawJson)
        }
    }

    fun ignoredUpdateVersionCode(): Int = sp.getInt(KEY_IGNORED_UPDATE_CODE, 0)

    fun setIgnoredUpdateVersionCode(versionCode: Int) {
        sp.edit { putInt(KEY_IGNORED_UPDATE_CODE, versionCode) }
    }

    fun lastWorkingUpdateProxy(): String = sp.getString(KEY_LAST_WORKING_UPDATE_PROXY, "") ?: ""

    fun setLastWorkingUpdateProxy(prefix: String?) {
        sp.edit {
            if (prefix.isNullOrBlank()) remove(KEY_LAST_WORKING_UPDATE_PROXY)
            else putString(KEY_LAST_WORKING_UPDATE_PROXY, prefix)
        }
    }

    fun highestVerifiedUpdateVersionCode(): Int = sp.getInt(KEY_HIGHEST_VERIFIED_UPDATE_CODE, 0)

    fun setHighestVerifiedUpdateVersionCode(versionCode: Int) {
        if (versionCode > highestVerifiedUpdateVersionCode()) {
            sp.edit { putInt(KEY_HIGHEST_VERIFIED_UPDATE_CODE, versionCode) }
        }
    }

    fun checkupQuestions(childKey: String): List<CheckupQuestion> {
        val raw = sp.getString("$KEY_CHECKUP_QUESTIONS_PREFIX$childKey", null) ?: return emptyList()
        return runCatching {
            checkupJson.decodeFromString<List<CheckupQuestion>>(raw)
        }.getOrDefault(emptyList())
    }

    /** 迁移专用：区分「键不存在（空）」与「JSON 损坏（null）」，防止迁移误标完成 */
    fun readLegacyCheckupQuestionsStrict(childKey: String): List<CheckupQuestion>? {
        val raw = sp.getString("$KEY_CHECKUP_QUESTIONS_PREFIX$childKey", null) ?: return emptyList()
        return runCatching {
            checkupJson.decodeFromString<List<CheckupQuestion>>(raw)
        }.getOrNull()
    }

    fun isCheckupQuestionsMigratedToDb(): Boolean =
        sp.getBoolean(KEY_CHECKUP_QUESTIONS_MIGRATED_DB, false)

    fun markCheckupQuestionsMigratedToDb() {
        sp.edit { putBoolean(KEY_CHECKUP_QUESTIONS_MIGRATED_DB, true) }
    }

    fun saveCheckupQuestions(childKey: String, questions: List<CheckupQuestion>) {
        val cleaned = questions
            .map { it.copy(text = it.text.trim()) }
            .filter { it.text.isNotEmpty() }
            .take(MAX_CHECKUP_QUESTIONS)
        sp.edit { putString("$KEY_CHECKUP_QUESTIONS_PREFIX$childKey", checkupJson.encodeToString(cleaned)) }
    }

    companion object {
        const val MAX_CHECKUP_QUESTIONS = 50
        private val checkupJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        private const val KEY_ACTIVE_CHILD = "active_child_id"
        private const val KEY_REMINDER_ENABLED = "reminder_enabled"
        private const val KEY_REMINDER_DAYS = "reminder_days_before"
        private const val KEY_SENT_REMINDERS = "sent_reminder_keys"
        private const val KEY_LAST_UPDATE_CHECK = "last_update_check_at"
        private const val KEY_LAST_UPDATE_CHECK_DAY = "last_update_check_day"
        private const val KEY_LAST_UPDATE_PROMPT_DAY = "last_update_prompt_day"
        private const val KEY_LAST_UPDATE_PROMPT_CODE = "last_update_prompt_version_code"
        private const val KEY_CACHED_UPDATE_MANIFEST = "cached_update_manifest_json"
        private const val KEY_IGNORED_UPDATE_CODE = "ignored_update_version_code"
        private const val KEY_LAST_WORKING_UPDATE_PROXY = "last_working_update_proxy"
        private const val KEY_HIGHEST_VERIFIED_UPDATE_CODE = "highest_verified_update_version_code"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_THEME_PALETTE = "theme_palette"
        private const val KEY_CHECKUP_QUESTIONS_PREFIX = "checkup_questions_v1_"
        private const val KEY_CHECKUP_QUESTIONS_MIGRATED_DB = "checkup_questions_migrated_to_db_v1"
    }
}

class PhotoStore(private val context: Context) {
    val rootDir: File get() = context.filesDir
    val photosDir: File get() = File(context.filesDir, "photos").apply { mkdirs() }

    fun fileOf(relativePath: String): File {
        require(isValidRelativePath(relativePath)) { "非法的照片路径: $relativePath" }
        val base = photosDir.canonicalFile
        val target = File(context.filesDir, relativePath).canonicalFile
        require(target.parentFile == base) { "照片路径超出允许目录: $relativePath" }
        return target
    }

    fun fileOfOrNull(relativePath: String): File? = runCatching { fileOf(relativePath) }.getOrNull()

    /**
     * 在 IO 线程导入系统相册图片到应用私有目录：
     * - 已足够小的正向 JPEG（<=512KB 且长边 <=2048px）直接保留原图；
     * - 带透明通道的 PNG/WebP 保留透明通道（API 30+ 压为 WEBP_LOSSY，旧版压为 PNG）；
     * - 其余相机原图统一矫正 EXIF 方向并高质量等比缩放至长边 2048px / JPEG 85%（约 250–450 KB）；
     * - 严格校验 Bitmap.compress() 返回值，杜绝写入残缺文件。
     */
    suspend fun importFromUri(uri: Uri): String? = withContext(Dispatchers.IO) {
        val baseUuid = UUID.randomUUID().toString()
        val tmp = File(photosDir, "$baseUuid.part")
        var dest: File? = null
        runCatching {
            val maxBytes = BackupCodec.DEFAULT_MAX_PHOTO_BYTES
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }

            val orientation = runCatching {
                context.contentResolver.openInputStream(uri)?.use {
                    ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                } ?: ExifInterface.ORIENTATION_NORMAL
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

            val mime = bounds.outMimeType?.lowercase().orEmpty()
            val isAlreadySmallUprightJpeg = bounds.outWidth > 0 &&
                bounds.outHeight > 0 &&
                mime == "image/jpeg" &&
                max(bounds.outWidth, bounds.outHeight) <= MAX_IMPORT_EDGE_PX &&
                (orientation == ExifInterface.ORIENTATION_NORMAL || orientation == ExifInterface.ORIENTATION_UNDEFINED)

            var chosenExt = "jpg"
            var written = false
            if (isAlreadySmallUprightJpeg) {
                written = copyBounded(uri, tmp, SMALL_JPEG_PASSTHROUGH_BYTES)
                if (!written) tmp.delete()
            }

            if (!written && bounds.outWidth > 0 && bounds.outHeight > 0) {
                val ext = compressToStandardImage(uri, bounds, mime, orientation, tmp, maxBytes)
                if (ext != null) {
                    chosenExt = ext
                    written = true
                } else {
                    tmp.delete()
                }
            }

            if (!written) {
                chosenExt = when (mime) {
                    "image/png" -> "png"
                    "image/webp" -> "webp"
                    else -> "jpg"
                }
                written = copyBounded(uri, tmp, maxBytes)
                if (!written) {
                    tmp.delete()
                    return@runCatching null
                }
            }

            if (tmp.length() <= 0L || tmp.length() > maxBytes) {
                tmp.delete()
                return@runCatching null
            }

            val finalName = "$baseUuid.$chosenExt"
            val target = File(photosDir, finalName)
            dest = target
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            if (!isActive) {
                target.delete()
                return@runCatching null
            }
            "photos/$finalName"
        }.onFailure {
            tmp.delete()
            dest?.delete()
            if (it is CancellationException) throw it
        }.getOrNull()
    }

    private fun copyBounded(uri: Uri, outFile: File, limitBytes: Long): Boolean {
        val buf = ByteArray(16 * 1024)
        var total = 0L
        return context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(outFile).use { output ->
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > limitBytes) return false
                    output.write(buf, 0, n)
                }
                output.flush()
            }
            total > 0L
        } ?: false
    }

    private fun compressToStandardImage(
        uri: Uri,
        bounds: BitmapFactory.Options,
        mime: String,
        orientation: Int,
        outFile: File,
        maxBytes: Long,
    ): String? {
        var sample = 1
        while (max(bounds.outWidth / sample, bounds.outHeight / sample) > MAX_IMPORT_EDGE_PX * 2) {
            sample *= 2
        }
        val decoded = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null

        var finalBmp: Bitmap = decoded
        try {
            val maxEdge = max(decoded.width, decoded.height)
            val scale = if (maxEdge > MAX_IMPORT_EDGE_PX) MAX_IMPORT_EDGE_PX.toFloat() / maxEdge.toFloat() else 1f
            val matrix = Matrix()
            if (scale < 1f) matrix.postScale(scale, scale)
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
            }
            if (!matrix.isIdentity) {
                finalBmp = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            }

            // 透明 PNG/WebP 保留透明通道，不强制压成 JPEG 丢失 Alpha
            val preserveAlpha = mime != "image/jpeg" && finalBmp.hasAlpha()
            val (format, quality, ext) = if (preserveAlpha) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Triple(Bitmap.CompressFormat.WEBP_LOSSY, IMPORT_JPEG_QUALITY, "webp")
                } else {
                    Triple(Bitmap.CompressFormat.PNG, 100, "png")
                }
            } else {
                Triple(Bitmap.CompressFormat.JPEG, IMPORT_JPEG_QUALITY, "jpg")
            }

            val compressedOk = FileOutputStream(outFile).use { out ->
                val ok = finalBmp.compress(format, quality, out)
                if (ok) out.flush()
                ok
            }
            if (!compressedOk || !outFile.exists() || outFile.length() !in 1..maxBytes) {
                outFile.delete()
                return null
            }
            return ext
        } finally {
            if (finalBmp !== decoded) finalBmp.recycle()
            decoded.recycle()
        }
    }

    fun delete(relativePath: String) {
        runCatching { fileOfOrNull(relativePath)?.delete() }
    }

    companion object {
        const val MAX_IMPORT_EDGE_PX = 2048
        const val IMPORT_JPEG_QUALITY = 85
        const val SMALL_JPEG_PASSTHROUGH_BYTES = 512L * 1024L

        private val SAFE_PHOTO_PATH = Regex("^photos/[A-Za-z0-9._-]+$")

        fun isValidRelativePath(relativePath: String): Boolean =
            SAFE_PHOTO_PATH.matches(relativePath) &&
                !relativePath.contains("..") &&
                relativePath != "photos/." &&
                relativePath != "photos/.."
    }
}
