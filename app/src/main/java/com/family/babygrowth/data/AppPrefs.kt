package com.family.babygrowth.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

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
    NORD("nord", "北欧冰川", "Nord", "清冷霜蓝与极夜极光"),
    AMBER_HONEY("amber_honey", "落日琥珀", "Amber", "暖金宣纸与壁炉胡桃木"),
    PORCELAIN("porcelain", "白瓷素韵", "Porcelain", "素瓷留白与墨玉雅韵"),
    ROSE_PINE("rose_pine", "复古手账", "Rosé Pine", "羊皮纸玫瑰与午夜紫蓝"),
    MATCHA("matcha", "森系抹茶", "Matcha", "清新奶绿画布与深林松针"),
    CATPPUCCIN("catppuccin", "糖果粉彩", "Catppuccin", "柔和薰衣草紫与糖果多巴胺");

    companion object {
        fun fromStoredId(raw: String?): ThemePalette {
            val cleaned = raw?.trim().orEmpty()
            if (cleaned.isEmpty()) return NORD
            entries.firstOrNull {
                it.id.equals(cleaned, ignoreCase = true) || it.name.equals(cleaned, ignoreCase = true)
            }?.let { return it }
            // 兼容旧版配色 ID 与已移除的 peach/coral，无损迁移至对应主题或默认北欧冰川
            return when (cleaned.lowercase()) {
                "peach", "coral", "sea_mist" -> NORD
                "oat_latte" -> ROSE_PINE
                "dusk_plum" -> CATPPUCCIN
                "sage" -> MATCHA
                else -> NORD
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

    private val _localMutationGeneration = MutableStateFlow(sp.getLong(KEY_LOCAL_MUTATION_GEN, 0L))
    val localMutationGeneration: StateFlow<Long> = _localMutationGeneration.asStateFlow()

    private val _currentMemberSyncId = MutableStateFlow(sp.getString(KEY_CURRENT_MEMBER_SYNC_ID, null)?.ifBlank { null })
    val currentMemberSyncId: StateFlow<String?> = _currentMemberSyncId.asStateFlow()

    private val _whiteNoiseSoundId = MutableStateFlow(
        sp.getString(KEY_WHITE_NOISE_SOUND, null) ?: com.family.babygrowth.data.audio.WhiteNoiseSound.PINK.id,
    )
    val whiteNoiseSoundId: StateFlow<String> = _whiteNoiseSoundId.asStateFlow()

    private val _whiteNoiseVolume = MutableStateFlow(
        sp.getFloat(KEY_WHITE_NOISE_VOLUME, com.family.babygrowth.data.audio.WhiteNoiseSynthesizer.DEFAULT_VOLUME).coerceIn(0.05f, 1f),
    )
    val whiteNoiseVolume: StateFlow<Float> = _whiteNoiseVolume.asStateFlow()

    private val _whiteNoiseTimerMinutes = MutableStateFlow(
        com.family.babygrowth.data.audio.WhiteNoiseTimerPolicy.sanitizeFixedMinutes(
            sp.getInt(KEY_WHITE_NOISE_TIMER_MINUTES, com.family.babygrowth.data.audio.WhiteNoiseTimerPolicy.DEFAULT_TIMER_MINUTES),
        ),
    )
    val whiteNoiseTimerMinutes: StateFlow<Int> = _whiteNoiseTimerMinutes.asStateFlow()

    private val _whiteNoiseAutoPlayOnSleep = MutableStateFlow(sp.getBoolean(KEY_WHITE_NOISE_AUTO_PLAY_ON_SLEEP, false))
    val whiteNoiseAutoPlayOnSleep: StateFlow<Boolean> = _whiteNoiseAutoPlayOnSleep.asStateFlow()

    private val _familyNotifyEnabled = MutableStateFlow(sp.getBoolean(KEY_FAMILY_NOTIFY_ENABLED, true))
    val familyNotifyEnabled: StateFlow<Boolean> = _familyNotifyEnabled.asStateFlow()

    private val _familyNotifyIncludeCare = MutableStateFlow(sp.getBoolean(KEY_FAMILY_NOTIFY_INCLUDE_CARE, false))
    val familyNotifyIncludeCare: StateFlow<Boolean> = _familyNotifyIncludeCare.asStateFlow()

    private val _unreadFamilyTabs = MutableStateFlow(loadUnreadFamilyTabs())
    val unreadFamilyTabs: StateFlow<Set<String>> = _unreadFamilyTabs.asStateFlow()

    private fun loadUnreadFamilyTabs(): Set<String> =
        sp.getStringSet(KEY_UNREAD_FAMILY_TABS, null)?.toSet().orEmpty()

    fun markFamilyTabsUnread(tabs: Set<String>) = synchronized(this) {
        if (tabs.isEmpty()) return@synchronized
        val next = _unreadFamilyTabs.value + tabs
        if (next == _unreadFamilyTabs.value) return@synchronized
        sp.edit { putStringSet(KEY_UNREAD_FAMILY_TABS, next) }
        _unreadFamilyTabs.value = next
    }

    fun clearFamilyTabUnread(tab: String) = synchronized(this) {
        if (tab !in _unreadFamilyTabs.value) return@synchronized
        val next = _unreadFamilyTabs.value - tab
        sp.edit {
            if (next.isEmpty()) remove(KEY_UNREAD_FAMILY_TABS)
            else putStringSet(KEY_UNREAD_FAMILY_TABS, next)
        }
        _unreadFamilyTabs.value = next
    }

    fun clearAllFamilyTabsUnread() = synchronized(this) {
        sp.edit { remove(KEY_UNREAD_FAMILY_TABS) }
        _unreadFamilyTabs.value = emptySet()
    }

    fun setFamilyNotifyEnabled(enabled: Boolean) {
        _familyNotifyEnabled.value = enabled
        sp.edit { putBoolean(KEY_FAMILY_NOTIFY_ENABLED, enabled) }
    }

    fun setFamilyNotifyIncludeCare(enabled: Boolean) {
        _familyNotifyIncludeCare.value = enabled
        sp.edit { putBoolean(KEY_FAMILY_NOTIFY_INCLUDE_CARE, enabled) }
    }

    fun notifiedFamilyEventKeys(): Set<String> = synchronized(this) {
        val raw = sp.getString(KEY_NOTIFIED_FAMILY_EVENT_KEYS, null) ?: return@synchronized emptySet()
        runCatching { checkupJson.decodeFromString<List<String>>(raw).toSet() }.getOrDefault(emptySet())
    }

    fun recordNotifiedFamilyEventKeys(keys: Collection<String>) = synchronized(this) {
        if (keys.isEmpty()) return@synchronized
        val existing = sp.getString(KEY_NOTIFIED_FAMILY_EVENT_KEYS, null)?.let { raw ->
            runCatching { checkupJson.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
        }.orEmpty()
        val combined = LinkedHashSet<String>(existing.size + keys.size)
        combined.addAll(existing)
        combined.addAll(keys)
        val trimmed = if (combined.size > MAX_NOTIFIED_FAMILY_KEYS) {
            combined.toList().takeLast(MAX_NOTIFIED_FAMILY_KEYS)
        } else {
            combined.toList()
        }
        sp.edit { putString(KEY_NOTIFIED_FAMILY_EVENT_KEYS, checkupJson.encodeToString(trimmed)) }
    }

    fun clearNotifiedFamilyEventKeys() = synchronized(this) {
        sp.edit { remove(KEY_NOTIFIED_FAMILY_EVENT_KEYS) }
    }

    fun setWhiteNoiseSoundId(soundId: String) {
        val clean = com.family.babygrowth.data.audio.WhiteNoiseSound.fromId(soundId).id
        _whiteNoiseSoundId.value = clean
        sp.edit { putString(KEY_WHITE_NOISE_SOUND, clean) }
    }

    fun setWhiteNoiseVolume(volume: Float) {
        val clamped = volume.coerceIn(0.05f, 1f)
        _whiteNoiseVolume.value = clamped
        sp.edit { putFloat(KEY_WHITE_NOISE_VOLUME, clamped) }
    }

    fun setWhiteNoiseTimerMinutes(minutes: Int) {
        val safe = com.family.babygrowth.data.audio.WhiteNoiseTimerPolicy.sanitizeFixedMinutes(minutes)
        _whiteNoiseTimerMinutes.value = safe
        sp.edit { putInt(KEY_WHITE_NOISE_TIMER_MINUTES, safe) }
    }

    fun setWhiteNoiseAutoPlayOnSleep(enabled: Boolean) {
        _whiteNoiseAutoPlayOnSleep.value = enabled
        sp.edit { putBoolean(KEY_WHITE_NOISE_AUTO_PLAY_ON_SLEEP, enabled) }
    }

    fun setCurrentMemberSyncId(syncId: String?) {
        val clean = syncId?.trim()?.ifEmpty { null }
        sp.edit {
            if (clean == null) remove(KEY_CURRENT_MEMBER_SYNC_ID)
            else putString(KEY_CURRENT_MEMBER_SYNC_ID, clean)
        }
        _currentMemberSyncId.value = clean
    }

    internal var captureBackfillPending: Boolean
        get() = sp.getBoolean(KEY_CAPTURE_BACKFILL_PENDING, true)
        set(value) {
            if (value != captureBackfillPending) sp.edit(commit = true) { putBoolean(KEY_CAPTURE_BACKFILL_PENDING, value) }
        }

    fun bumpLocalMutationGeneration(): Long = synchronized(this) {
        val v = sp.getLong(KEY_LOCAL_MUTATION_GEN, 0L) + 1L
        sp.edit(commit = true) { putLong(KEY_LOCAL_MUTATION_GEN, v) }
        _localMutationGeneration.value = v
        v
    }

    fun hasPendingMediaDeleteForGc(): Boolean = sp.getBoolean(KEY_PENDING_MEDIA_GC, false)

    fun markMediaDeletedForGc() {
        sp.edit { putBoolean(KEY_PENDING_MEDIA_GC, true) }
    }

    fun clearMediaDeletedForGc() {
        sp.edit { putBoolean(KEY_PENDING_MEDIA_GC, false) }
    }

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

    private fun sentReminderKeysOrdered(): List<String> {
        val raw = sp.getString(KEY_SENT_REMINDERS_ORDERED, null)
        if (!raw.isNullOrBlank()) {
            val parsed = runCatching { checkupJson.decodeFromString<List<String>>(raw) }.getOrNull()
            if (parsed != null) return parsed.filter { it.isNotBlank() }
        }
        return sp.getStringSet(KEY_SENT_REMINDERS, emptySet())?.filter { it.isNotBlank() } ?: emptyList()
    }

    fun sentReminderKeys(): Set<String> = sentReminderKeysOrdered().toSet()

    fun markRemindersSent(keys: Collection<String>) {
        if (keys.isEmpty()) return
        val ordered = LinkedHashSet<String>()
        for (k in sentReminderKeysOrdered()) {
            if (k.isNotBlank()) ordered.add(k)
        }
        for (k in keys) {
            if (k.isNotBlank()) {
                ordered.remove(k)
                ordered.add(k)
            }
        }
        val trimmedList = ordered.toList().takeLast(300)
        sp.edit {
            putString(KEY_SENT_REMINDERS_ORDERED, checkupJson.encodeToString(trimmedList))
            putStringSet(KEY_SENT_REMINDERS, trimmedList.toSet())
        }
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

    fun updateProxySpeedStats(): List<com.family.babygrowth.data.update.ProxySpeedStat> {
        return runCatching {
            val raw = sp.getString(KEY_UPDATE_PROXY_SPEED_STATS, null) ?: return emptyList()
            val decoded = checkupJson.decodeFromString<List<com.family.babygrowth.data.update.ProxySpeedStat>>(raw)
            com.family.babygrowth.data.update.ProxySpeedRanking.sanitizeStats(decoded)
        }.getOrDefault(emptyList())
    }

    fun setUpdateProxySpeedStats(stats: List<com.family.babygrowth.data.update.ProxySpeedStat>) {
        sp.edit {
            if (stats.isEmpty()) remove(KEY_UPDATE_PROXY_SPEED_STATS)
            else putString(KEY_UPDATE_PROXY_SPEED_STATS, checkupJson.encodeToString(stats))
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
        private const val KEY_SENT_REMINDERS_ORDERED = "sent_reminder_keys_ordered_v1"
        private const val KEY_LAST_UPDATE_CHECK = "last_update_check_at"
        private const val KEY_LAST_UPDATE_CHECK_DAY = "last_update_check_day"
        private const val KEY_LAST_UPDATE_PROMPT_DAY = "last_update_prompt_day"
        private const val KEY_LAST_UPDATE_PROMPT_CODE = "last_update_prompt_version_code"
        private const val KEY_CACHED_UPDATE_MANIFEST = "cached_update_manifest_json"
        private const val KEY_IGNORED_UPDATE_CODE = "ignored_update_version_code"
        private const val KEY_LAST_WORKING_UPDATE_PROXY = "last_working_update_proxy"
        private const val KEY_UPDATE_PROXY_SPEED_STATS = "update_proxy_speed_stats_v1"
        private const val KEY_HIGHEST_VERIFIED_UPDATE_CODE = "highest_verified_update_version_code"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_THEME_PALETTE = "theme_palette"
        private const val KEY_CHECKUP_QUESTIONS_PREFIX = "checkup_questions_v1_"
        private const val KEY_CHECKUP_QUESTIONS_MIGRATED_DB = "checkup_questions_migrated_to_db_v1"
        private const val KEY_CAPTURE_BACKFILL_PENDING = "capture_backfill_pending_v1"
        private const val KEY_LOCAL_MUTATION_GEN = "local_mutation_generation_v1"
        private const val KEY_PENDING_MEDIA_GC = "pending_media_gc_v1"
        private const val KEY_CURRENT_MEMBER_SYNC_ID = "current_member_sync_id_v1"
        private const val KEY_SYNC_PROTOCOL_LEVEL = "sync_protocol_level_v1"
        private const val KEY_WHITE_NOISE_SOUND = "white_noise_sound_v1"
        private const val KEY_WHITE_NOISE_VOLUME = "white_noise_volume_v1"
        private const val KEY_WHITE_NOISE_TIMER_MINUTES = "white_noise_timer_min_v1"
        private const val KEY_WHITE_NOISE_AUTO_PLAY_ON_SLEEP = "white_noise_auto_play_on_sleep_v1"
        private const val KEY_FAMILY_NOTIFY_ENABLED = "family_notify_enabled_v1"
        private const val KEY_FAMILY_NOTIFY_INCLUDE_CARE = "family_notify_include_care_v1"
        private const val KEY_NOTIFIED_FAMILY_EVENT_KEYS = "notified_family_event_keys_v1"
        private const val KEY_UNREAD_FAMILY_TABS = "unread_family_tabs_v1"
        private const val MAX_NOTIFIED_FAMILY_KEYS = 300
        const val TAB_BADGE_DIARY = "diary"
        const val TAB_BADGE_GROWTH = "growth"
        const val TAB_BADGE_HEALTH = "health"
    }

    fun syncProtocolLevel(): Int = sp.getInt(KEY_SYNC_PROTOCOL_LEVEL, 0)

    fun setSyncProtocolLevel(level: Int) {
        sp.edit { putInt(KEY_SYNC_PROTOCOL_LEVEL, level) }
    }
}
