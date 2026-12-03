package com.family.babygrowth

import com.family.babygrowth.data.update.AppReleaseManifest
import com.family.babygrowth.data.update.AppUpdatePolicy
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdatePolicyTest {

    private val validSha = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

    @Test
    fun hasUpdate_andIgnoreLogic_behaveCorrectly() {
        val m = AppReleaseManifest(
            versionCode = 8,
            versionName = "2.6",
            apkKey = "releases/baby-growth-v2.6-c8.apk",
            sha256 = validSha,
            sizeBytes = 17_000_000L,
            releaseNotes = "测试更新",
        )
        assertTrue(AppUpdatePolicy.hasUpdate(currentVersionCode = 7, manifest = m))
        assertFalse(AppUpdatePolicy.hasUpdate(currentVersionCode = 8, manifest = m))
        assertFalse(AppUpdatePolicy.hasUpdate(currentVersionCode = 9, manifest = m))

        assertTrue(AppUpdatePolicy.shouldPromptOnAutoCheck(m, currentVersionCode = 7, ignoredVersionCode = 0))
        assertFalse(AppUpdatePolicy.shouldPromptOnAutoCheck(m, currentVersionCode = 7, ignoredVersionCode = 8))
        assertTrue(AppUpdatePolicy.shouldPromptOnAutoCheck(m, currentVersionCode = 7, ignoredVersionCode = 7))
    }

    @Test
    fun apkKey_andSha256_validationRejectsTraversalAndMalformedValues() {
        assertTrue(AppUpdatePolicy.isSafeApkKey("releases/baby-growth-v2.5-c7.apk"))
        assertFalse(AppUpdatePolicy.isSafeApkKey("../evil.apk"))
        assertFalse(AppUpdatePolicy.isSafeApkKey("releases/../evil.apk"))
        assertFalse(AppUpdatePolicy.isSafeApkKey("releases/app.zip"))
        assertFalse(AppUpdatePolicy.isSafeApkKey("baby-growth.apk"))

        assertTrue(AppUpdatePolicy.isValidSha256(validSha))
        assertFalse(AppUpdatePolicy.isValidSha256("short"))
        assertFalse(AppUpdatePolicy.isValidSha256("z".repeat(64)))
    }

    @Test
    fun autoCheckThrottle_andPublicUrl_andJsonDeserialization() {
        val now = 1_000_000_000L
        assertTrue(AppUpdatePolicy.shouldAutoCheck(now, lastCheckMs = 0L))
        assertFalse(AppUpdatePolicy.shouldAutoCheck(now, lastCheckMs = now - 30 * 60_000L))
        assertFalse(AppUpdatePolicy.shouldAutoCheck(now, lastCheckMs = now - 6 * 3600_000L))
        assertFalse(AppUpdatePolicy.shouldAutoCheck(now, lastCheckMs = now - 23 * 3600_000L))
        assertTrue(AppUpdatePolicy.shouldAutoCheck(now, lastCheckMs = now - 24 * 3600_000L))
        assertEquals(24L * 3600_000L, AppUpdatePolicy.DEFAULT_AUTO_CHECK_INTERVAL_MS)

        assertEquals(
            "https://cdn.example.com/baby-growth/releases/latest.json",
            AppUpdatePolicy.buildPublicObjectUrl("https://cdn.example.com/", "/baby-growth/", "releases/latest.json"),
        )
        assertEquals(
            "https://cdn.example.com/releases/latest.json",
            AppUpdatePolicy.buildPublicObjectUrl("https://cdn.example.com", "", "releases/latest.json"),
        )

        val json = Json { ignoreUnknownKeys = true }
        val decoded = json.decodeFromString<AppReleaseManifest>(
            """
            {
              "versionCode": 9,
              "versionName": "2.7",
              "apkKey": "releases/baby-growth-v2.7-c9.apk",
              "sha256": "$validSha",
              "sizeBytes": 16777216,
              "releaseNotes": "新特性",
              "futureField": true
            }
            """.trimIndent()
        )
        assertEquals(9, decoded.versionCode)
        assertEquals("2.7", decoded.versionName)
        assertEquals("16.0 MB", AppUpdatePolicy.formatSizeMb(decoded.sizeBytes))
    }

    @Test
    fun dailyUpdateCheckAndPromptPolicyThrottlePerCalendarDay() {
        val v16 = AppReleaseManifest(
            versionCode = 16,
            versionName = "3.4",
            apkKey = "releases/baby-growth-v3.4-c16.apk",
            sha256 = validSha,
        )
        val v17 = v16.copy(versionCode = 17, versionName = "3.5", apkKey = "releases/baby-growth-v3.5-c17.apk")

        assertTrue(AppUpdatePolicy.shouldAutoCheckForDay(todayEpochDay = 20500L, lastCheckEpochDay = 0L))
        assertFalse(AppUpdatePolicy.shouldAutoCheckForDay(todayEpochDay = 20500L, lastCheckEpochDay = 20500L))
        assertTrue(AppUpdatePolicy.shouldAutoCheckForDay(todayEpochDay = 20501L, lastCheckEpochDay = 20500L))

        // 当天首次发现 v16 -> 提示
        assertTrue(AppUpdatePolicy.shouldPromptOnDailyCheck(v16, 15, 0, 20500L, 0L, 0))
        // 同一天再次检测同一版本 v16 -> 不重复打扰
        assertFalse(AppUpdatePolicy.shouldPromptOnDailyCheck(v16, 15, 0, 20500L, 20500L, 16))
        // 同一天又发布了更高的 v17 -> 立即提示
        assertTrue(AppUpdatePolicy.shouldPromptOnDailyCheck(v17, 15, 0, 20500L, 20500L, 16))
        // 跨到第二天 -> 再次提示 v16
        assertTrue(AppUpdatePolicy.shouldPromptOnDailyCheck(v16, 15, 0, 20501L, 20500L, 16))
        // 明确忽略此版 -> 跨天也不再弹
        assertFalse(AppUpdatePolicy.shouldPromptOnDailyCheck(v16, 15, 16, 20501L, 20500L, 16))
    }
}
