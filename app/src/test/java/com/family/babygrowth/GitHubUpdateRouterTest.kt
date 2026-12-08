package com.family.babygrowth

import com.family.babygrowth.data.update.AppReleaseManifest
import com.family.babygrowth.data.update.AppUpdatePolicy
import com.family.babygrowth.data.update.DownloadSpeedEvaluator
import com.family.babygrowth.data.update.ProxySpeedRanking
import com.family.babygrowth.data.update.ProxySpeedStat
import com.family.babygrowth.data.update.SustainedLowSpeedTracker
import com.family.babygrowth.data.update.GitHubHttpStatusException
import com.family.babygrowth.data.update.GitHubProbeOutcome
import com.family.babygrowth.data.update.GitHubRoute
import com.family.babygrowth.data.update.GitHubUpdatePolicy
import com.family.babygrowth.data.update.GitHubUpdateProber
import com.family.babygrowth.data.update.ManifestSignatureVerifier
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

class GitHubUpdateRouterTest {

    private val validSha = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

    private fun validManifestJson(versionCode: Int = 27, versionName: String = "4.4", tagName: String = "v4.4"): String =
        """
        {
          "versionCode": $versionCode,
          "versionName": "$versionName",
          "apkKey": "releases/baby-growth-v$versionName-c$versionCode.apk",
          "sha256": "$validSha",
          "sizeBytes": 17000000,
          "releaseNotes": "GitHub 自动更新",
          "publishedAt": 1796300000000,
          "tagName": "$tagName"
        }
        """.trimIndent()

    @Test
    fun urlBuilding_andProxyPrefixValidation_enforceSecurityBoundaries() {
        assertEquals(
            "https://github.com/bestdonger/baby-growth/releases/latest/download/latest.json",
            GitHubUpdatePolicy.manifestUrl("bestdonger/baby-growth"),
        )
        val manifestWithTag = AppReleaseManifest(
            versionCode = 27,
            versionName = "4.4",
            apkKey = "releases/baby-growth-v4.4-c27.apk",
            sha256 = validSha,
            tagName = "v4.4",
        )
        assertEquals(
            "https://github.com/bestdonger/baby-growth/releases/download/v4.4/baby-growth-v4.4-c27.apk",
            GitHubUpdatePolicy.apkUrl("bestdonger/baby-growth", manifestWithTag),
        )
        assertEquals(
            "https://github.com/bestdonger/baby-growth/releases/latest/download/baby-growth-v4.4-c27.apk",
            GitHubUpdatePolicy.apkUrl("bestdonger/baby-growth", manifestWithTag.copy(tagName = "../bad")),
        )

        // Safe HTTPS proxies
        assertEquals("https://ghfast.top/", GitHubUpdatePolicy.normalizeSafeProxyPrefix("https://ghfast.top"))
        assertEquals("https://mirror.example.com/gh/", GitHubUpdatePolicy.normalizeSafeProxyPrefix("https://mirror.example.com/gh///"))

        // Rejected unsafe proxies
        assertNull(GitHubUpdatePolicy.normalizeSafeProxyPrefix("http://ghfast.top/"))
        assertNull(GitHubUpdatePolicy.normalizeSafeProxyPrefix("https://localhost/"))
        assertNull(GitHubUpdatePolicy.normalizeSafeProxyPrefix("https://127.0.0.1/"))
        assertNull(GitHubUpdatePolicy.normalizeSafeProxyPrefix("https://192.168.1.10/"))
        assertNull(GitHubUpdatePolicy.normalizeSafeProxyPrefix("https://10.0.0.1/"))
        assertNull(GitHubUpdatePolicy.normalizeSafeProxyPrefix("https://172.16.0.2/"))
        assertNull(GitHubUpdatePolicy.normalizeSafeProxyPrefix("https://user:pass@ghfast.top/"))
        assertNull(GitHubUpdatePolicy.normalizeSafeProxyPrefix("https://ghfast.top/?q=1"))
        assertNull(GitHubUpdatePolicy.normalizeSafeProxyPrefix("https://ghfast.top/../evil/"))
    }

    @Test
    fun proxyFirst_reusesCachedProxyWithoutTouchingDirectOrPool() = runBlocking {
        val requested = CopyOnWriteArrayList<String>()
        val prober = GitHubUpdateProber(
            repo = "bestdonger/baby-growth",
            builtInProxies = listOf("https://p1.example.com/", "https://p2.example.com/"),
            fetchText = { url, _ ->
                requested.add(url)
                when {
                    url.startsWith("https://cached.example.com/") -> validManifestJson()
                    url.startsWith("https://github.com/") -> validManifestJson()
                    else -> null
                }
            },
        )

        val result = prober.probeManifest(cachedProxy = "https://cached.example.com/")
        assertNotNull(result)
        assertEquals(GitHubRoute.Proxy("https://cached.example.com/"), result!!.route)
        assertEquals(1, requested.size)
        assertTrue(requested.first().startsWith("https://cached.example.com/"))
        assertFalse(requested.any { it.startsWith("https://github.com/") })
    }

    @Test
    fun allProxiesFail_fallsBackToDirectLast() = runBlocking {
        val requested = CopyOnWriteArrayList<String>()
        val prober = GitHubUpdateProber(
            repo = "bestdonger/baby-growth",
            builtInProxies = listOf("https://p1.example.com/"),
            mirrorListUrls = emptyList(),
            fetchText = { url, _ ->
                requested.add(url)
                if (url.startsWith("https://github.com/")) validManifestJson() else throw IOException("proxy down")
            },
        )

        val result = prober.probeManifest(cachedProxy = "https://cached.example.com/")
        assertNotNull(result)
        assertEquals(GitHubRoute.Direct, result!!.route)
        assertTrue(requested.last().startsWith("https://github.com/"))
    }

    @Test
    fun concurrentProxyRace_picksFastestValidProxyAndIgnoresCorruptedResponse() = runBlocking {
        var selectedProxy: String? = null
        val prober = GitHubUpdateProber(
            repo = "bestdonger/baby-growth",
            builtInProxies = listOf(
                "https://corrupted.example.com/",
                "https://slow.example.com/",
                "https://fast.example.com/",
            ),
            fetchText = { url, _ ->
                when {
                    url.startsWith("https://github.com/") -> throw IOException("reset")
                    url.startsWith("https://corrupted.example.com/") -> "<html>502 Bad Gateway</html>"
                    url.startsWith("https://fast.example.com/") -> {
                        delay(20)
                        validManifestJson()
                    }
                    url.startsWith("https://slow.example.com/") -> {
                        delay(250)
                        validManifestJson()
                    }
                    else -> null
                }
            },
        )

        val result = prober.probeManifest(
            cachedProxy = null,
            onProxySelected = { selectedProxy = it },
        )
        assertNotNull(result)
        assertEquals(GitHubRoute.Proxy("https://fast.example.com/"), result!!.route)
        assertEquals("https://fast.example.com/", selectedProxy)
    }

    @Test
    fun builtInProxiesAllFail_fetchesRemoteMirrorListFromJsDelivrAndRecovers() = runBlocking {
        var selectedProxy: String? = null
        val prober = GitHubUpdateProber(
            repo = "bestdonger/baby-growth",
            builtInProxies = listOf("https://dead1.example.com/", "https://dead2.example.com/"),
            mirrorListUrls = listOf("https://cdn.jsdelivr.net/gh/bestdonger/baby-growth@master/docs/update-mirrors.json"),
            fetchText = { url, _ ->
                when {
                    url.startsWith("https://cdn.jsdelivr.net/") ->
                        """{"version":1,"proxies":["http://unsafe.example.com/","https://fresh.example.com/"]}"""
                    url.startsWith("https://fresh.example.com/") -> validManifestJson(versionCode = 28, versionName = "4.5", tagName = "v4.5")
                    else -> throw IOException("unreachable")
                }
            },
        )

        val result = prober.probeManifest(
            cachedProxy = null,
            onProxySelected = { selectedProxy = it },
        )
        assertNotNull(result)
        assertEquals(GitHubRoute.Proxy("https://fresh.example.com/"), result!!.route)
        assertEquals("https://fresh.example.com/", selectedProxy)
        assertEquals(28, result.manifest.versionCode)
        assertEquals(listOf("https://fresh.example.com/"), result.discoveredProxies)
    }

    @Test
    fun buildDownloadRouteOrder_putsAllProxiesAheadOfDirectAndDeduplicates() {
        val routes = GitHubUpdatePolicy.buildDownloadRouteOrder(
            preferred = GitHubRoute.Direct,
            cachedProxy = "https://fast.example.com",
            extraProxies = listOf("https://fresh.example.com/"),
            builtInProxies = listOf("https://fast.example.com/", "https://backup.example.com/"),
        )
        assertEquals(
            listOf(
                GitHubRoute.Proxy("https://fast.example.com/"),
                GitHubRoute.Proxy("https://fresh.example.com/"),
                GitHubRoute.Proxy("https://backup.example.com/"),
                GitHubRoute.Direct,
            ),
            routes,
        )
    }

    @Test
    fun downloadSpeedEvaluator_handlesWarmupFastSlowAndMidStreamStall() {
        val t0 = 10_000L
        // During warmup (< 2s), even 0 bytes must NOT trigger slow abort
        val warmupSamples = listOf(t0 to 0L, t0 + 1_000L to 10_000L, t0 + 1_500L to 20_000L)
        assertFalse(DownloadSpeedEvaluator.isTooSlow(warmupSamples, t0 + 1_500L))

        // Sustained fast stream (~500 KB/s) -> acceptable
        val fastSamples = listOf(
            t0 to 0L,
            t0 + 1_000L to 512_000L,
            t0 + 2_500L to 1_280_000L,
        )
        val fastSpeed = DownloadSpeedEvaluator.evaluateWindowSpeedBps(fastSamples, t0 + 2_500L)
        assertNotNull(fastSpeed)
        assertTrue(fastSpeed!! > GitHubUpdatePolicy.MIN_ACCEPTABLE_SPEED_BPS)
        assertFalse(DownloadSpeedEvaluator.isTooSlow(fastSamples, t0 + 2_500L))

        // Steady slow stream (~25 KB/s over 2.5s) -> below 100 KB/s
        val slowSamples = listOf(
            t0 to 0L,
            t0 + 1_000L to 25_000L,
            t0 + 2_500L to 62_500L,
        )
        assertTrue(DownloadSpeedEvaluator.isTooSlow(slowSamples, t0 + 2_500L))

        // Fast start (2 MB/s for 3s) then stalled (~10 KB/s over next 2s) -> sliding window catches stall!
        val stallSamples = listOf(
            t0 to 0L,
            t0 + 3_000L to 6_000_000L,
            t0 + 4_000L to 6_010_000L,
            t0 + 5_000L to 6_020_000L,
        )
        assertTrue(DownloadSpeedEvaluator.isTooSlow(stallSamples, t0 + 5_000L))

        // Boundary case: 500ms zero-byte start, then exact 100 KiB/s over last 1.5s -> must NOT abort!
        val exactThresholdSamples = listOf(
            t0 to 0L,
            t0 + 500L to 0L,
            t0 + 2_000L to ((15L * GitHubUpdatePolicy.MIN_ACCEPTABLE_SPEED_BPS) / 10L),
        )
        assertFalse(DownloadSpeedEvaluator.isTooSlow(exactThresholdSamples, t0 + 2_000L))

        // Speed formatting
        assertEquals("", AppUpdatePolicy.formatSpeed(0L))
        assertEquals("120 KB/s", AppUpdatePolicy.formatSpeed(120L * 1024L))
        assertEquals("2.5 MB/s", AppUpdatePolicy.formatSpeed((2.5 * 1024 * 1024).toLong()))
    }

    @Test
    fun sustainedLowSpeedTracker_requiresContinuousThreeSecondsBelow100KBps() {
        val tracker = SustainedLowSpeedTracker()
        val t0 = 50_000L
        val slowBps = 80L * 1024L
        val exactThresholdBps = 100L * 1024L

        // Warmup (< 2s) never triggers
        assertFalse(tracker.onSample(elapsedSinceStreamStartMs = 1_500L, windowSpeedBps = 0L, nowMs = t0 + 1_500L))

        // Low speed starts at t0 + 2.0s, regular 500ms ticks up to 2,999ms -> still false
        for (dt in listOf(2_000L, 2_500L, 3_000L, 3_500L, 4_000L, 4_500L, 4_999L)) {
            assertFalse(tracker.onSample(elapsedSinceStreamStartMs = dt, windowSpeedBps = slowBps, nowMs = t0 + dt))
        }

        // Recovers to exact 100 KB/s at t0 + 5.0s -> resets timer, does NOT switch!
        assertFalse(tracker.onSample(elapsedSinceStreamStartMs = 5_000L, windowSpeedBps = exactThresholdBps, nowMs = t0 + 5_000L))

        // Drops below 100 KB/s again at t0 + 5.5s -> requires a fresh 3.0s (until t0 + 8.5s)
        for (dt in listOf(5_500L, 6_000L, 6_500L, 7_000L, 7_500L, 8_000L, 8_499L)) {
            assertFalse(tracker.onSample(elapsedSinceStreamStartMs = dt, windowSpeedBps = slowBps, nowMs = t0 + dt))
        }
        assertTrue(tracker.onSample(elapsedSinceStreamStartMs = 8_500L, windowSpeedBps = slowBps, nowMs = t0 + 8_500L))

        // Sampling gap (> 1.5s missed observation) resets timer instead of assuming continuous low speed
        tracker.reset()
        assertFalse(tracker.onSample(elapsedSinceStreamStartMs = 2_000L, windowSpeedBps = slowBps, nowMs = t0 + 2_000L))
        assertFalse(tracker.onSample(elapsedSinceStreamStartMs = 5_500L, windowSpeedBps = slowBps, nowMs = t0 + 5_500L))

        // Combined end-to-end: DownloadSpeedEvaluator + SustainedLowSpeedTracker on fast-to-zero stall
        val combinedTracker = SustainedLowSpeedTracker()
        val samples = mutableListOf(t0 to 0L)
        var bytes = 0L
        var abortedAt: Long? = null
        for (step in 1..20) {
            val now = t0 + step * 500L
            // First 3s fast (500 KB/s = 256 KB per 500ms), then completely stalled (0 bytes/tick)
            if (step <= 6) bytes += 256L * 1024L
            samples.add(now to bytes)
            val elapsed = now - t0
            val winSpeed = if (elapsed >= GitHubUpdatePolicy.SPEED_WINDOW_MS) {
                DownloadSpeedEvaluator.evaluateWindowSpeedBps(samples, now)
            } else {
                null
            }
            if (combinedTracker.onSample(elapsed, winSpeed, now)) {
                abortedAt = elapsed
                break
            }
        }
        assertNotNull("Fast-to-zero stall must trigger switch after window + 3s", abortedAt)
        assertTrue("Must not abort before stall + 3s (got $abortedAt)", abortedAt!! >= 6_000L)
    }

    @Test
    fun proxySpeedRanking_sortsByMeasuredSpeedTiersAndRespectsPenalizedPreferred() {
        val builtIn = listOf(
            "https://p1.example.com/",
            "https://p2.example.com/",
            "https://p3.example.com/",
            "https://p4.example.com/",
            "https://p5.example.com/",
        )
        val now = 1_700_000_000_000L
        var stats: List<ProxySpeedStat> = emptyList()
        // p1 failed, p2 slow (40 KB/s), p3 medium-fast (400 KB/s), p4 fastest (2 MB/s), p5 untried
        stats = ProxySpeedRanking.recordFailure(stats, builtIn[0], now)
        stats = ProxySpeedRanking.recordLowSpeed(stats, builtIn[1], 40L * 1024L, now)
        stats = ProxySpeedRanking.recordSuccess(stats, builtIn[2], 400L * 1024L, now)
        stats = ProxySpeedRanking.recordSuccess(stats, builtIn[3], 2L * 1024L * 1024L, now)

        val ranked = ProxySpeedRanking.rankProxies(
            builtInProxies = builtIn,
            stats = stats,
            nowMs = now,
        )
        assertEquals(
            listOf(
                "https://p4.example.com/", // Tier 1: fastest (2 MB/s)
                "https://p3.example.com/", // Tier 1: second fastest (400 KB/s)
                "https://p5.example.com/", // Tier 2: untried
                "https://p2.example.com/", // Tier 3: known slow (<100 KB/s)
                "https://p1.example.com/", // Tier 4: failed
            ),
            ranked,
        )

        // Cached-only & preferred-only mirrors MUST remain in download order (never dropped)
        val cachedOnlyStats = ProxySpeedRanking.recordSuccess(stats, "https://cached-only.example.com/", 5L * 1024L * 1024L, now)
        val routesWithCachedOnly = GitHubUpdatePolicy.buildDownloadRouteOrder(
            preferred = GitHubRoute.Proxy("https://p2.example.com/"),
            cachedProxy = "https://cached-only.example.com/",
            builtInProxies = builtIn,
            speedStats = cachedOnlyStats,
            nowMs = now,
        )
        assertEquals(GitHubRoute.Proxy("https://cached-only.example.com/"), routesWithCachedOnly.first())
        assertTrue(routesWithCachedOnly.contains(GitHubRoute.Proxy("https://p2.example.com/")))
        assertEquals(GitHubRoute.Direct, routesWithCachedOnly.last())

        // Stale decay affects BOTH tier and order: 110 KiB/s stale -> 77 KiB/s -> demoted to Tier 3 behind untried
        val staleTierStats = listOf(
            ProxySpeedStat(prefix = builtIn[3], ewmaSpeedBps = 110L * 1024L, lastMeasuredAt = now - 40L * 24L * 3600_000L),
            ProxySpeedStat(prefix = builtIn[2], ewmaSpeedBps = 1_600_000L, lastMeasuredAt = now),
        )
        val staleRanked = ProxySpeedRanking.rankProxies(builtInProxies = builtIn, stats = staleTierStats, nowMs = now)
        assertEquals("https://p3.example.com/", staleRanked[0]) // Tier 1
        assertEquals("https://p1.example.com/", staleRanked[1]) // Tier 2 (untried)
        assertEquals("https://p4.example.com/", staleRanked.last()) // Tier 3 (decayed to 77 KiB/s)

        // Low-speed abort after high EWMA demotes to Tier 3 without corrupting EWMA score
        val demoted = ProxySpeedRanking.recordLowSpeed(stats, builtIn[3], 40L * 1024L, now + 500L)
        val demotedRanked = ProxySpeedRanking.rankProxies(builtInProxies = builtIn, stats = demoted, nowMs = now + 500L)
        assertEquals("https://p3.example.com/", demotedRanked[0]) // Tier 1
        assertEquals("https://p5.example.com/", demotedRanked[1]) // Tier 2
        assertEquals("https://p4.example.com/", demotedRanked[2]) // Tier 3 (aborted low speed)

        // Recovery: previously failed p1 succeeds at 3 MB/s -> clears consecutiveFailures and jumps to #1
        val recovered = ProxySpeedRanking.recordSuccess(stats, builtIn[0], 3L * 1024L * 1024L, now + 1000L)
        val recoveredRanked = ProxySpeedRanking.rankProxies(builtInProxies = builtIn, stats = recovered, nowMs = now + 1000L)
        assertEquals("https://p1.example.com/", recoveredRanked.first())

        // Hygiene: Int.MAX_VALUE failure saturation, future timestamp clamping, >24 pruning, encoded traversal rejection
        assertEquals(null, GitHubUpdatePolicy.normalizeSafeProxyPrefix("https://evil.example.com/%2e%2e/"))
        val hostileStats = (1..30).map { i ->
            ProxySpeedStat(
                prefix = "https://m$i.example.com/",
                ewmaSpeedBps = -100L,
                lastMeasuredAt = now + 999_999_999L,
                consecutiveFailures = Int.MAX_VALUE,
            )
        }
        val afterFail = ProxySpeedRanking.recordFailure(hostileStats, "https://m1.example.com/", now)
        assertEquals(GitHubUpdatePolicy.MAX_TRACKED_PROXY_STATS, afterFail.size)
        val m1 = afterFail.first { it.prefix == "https://m1.example.com/" }
        assertTrue(m1.consecutiveFailures in 1..5)
        assertTrue(m1.lastMeasuredAt <= now)
    }

    @Test
    fun manifestSignatureVerifier_acceptsValidSignatureAndRejectsTampering() {
        val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        val trustedPair = kpg.generateKeyPair()
        val otherPair = kpg.generateKeyPair()

        val unsigned = AppReleaseManifest(
            versionCode = 27,
            versionName = "4.4",
            apkKey = "releases/baby-growth-v4.4-c27.apk",
            sha256 = validSha,
            sizeBytes = 17_000_000L,
            releaseNotes = "测试签名",
            publishedAt = 1796300000000L,
            tagName = "v4.4",
        )
        val sig = Signature.getInstance("SHA256withRSA").apply {
            initSign(trustedPair.private)
            update(ManifestSignatureVerifier.canonicalPayload(unsigned).toByteArray(Charsets.UTF_8))
        }.sign()
        val signed = unsigned.copy(manifestSignature = Base64.getEncoder().encodeToString(sig))

        assertTrue(ManifestSignatureVerifier.verify(signed, listOf(trustedPair.public)))
        assertFalse(ManifestSignatureVerifier.verify(unsigned, listOf(trustedPair.public)))
        assertFalse(ManifestSignatureVerifier.verify(signed, listOf(otherPair.public)))
        assertFalse(ManifestSignatureVerifier.verify(signed.copy(versionCode = 28), listOf(trustedPair.public)))
        assertFalse(ManifestSignatureVerifier.verify(signed.copy(sha256 = "f".repeat(64)), listOf(trustedPair.public)))
        assertFalse(ManifestSignatureVerifier.verify(signed.copy(tagName = "v4.5"), listOf(trustedPair.public)))
        assertFalse(ManifestSignatureVerifier.verify(signed.copy(releaseNotes = "恶意篡改文案"), listOf(trustedPair.public)))
    }

    @Test
    fun probeManifest_rejectsDowngradedStaleMirrorAndWaitsForFreshCdn() = runBlocking {
        val prober = GitHubUpdateProber(
            repo = "bestdonger/baby-growth",
            builtInProxies = listOf("https://stale.example.com/"),
            mirrorListUrls = listOf(
                "https://cdn.jsdelivr.net/gh/bestdonger/baby-growth@master/docs/update-mirrors.json",
                "https://fastly.jsdelivr.net/gh/bestdonger/baby-growth@master/docs/update-mirrors.json",
            ),
            fetchText = { url, _ ->
                when {
                    url.startsWith("https://github.com/") -> throw IOException("timeout")
                    url.startsWith("https://stale.example.com/") -> validManifestJson(versionCode = 25, versionName = "4.2", tagName = "v4.2")
                    // Fast CDN returns only already-tried proxy -> must NOT cancel fastly CDN!
                    url.startsWith("https://cdn.jsdelivr.net/") ->
                        """{"version":1,"proxies":["https://stale.example.com/"]}"""
                    url.startsWith("https://fastly.jsdelivr.net/") -> {
                        delay(30)
                        """{"version":1,"proxies":["https://fresh2.example.com/"]}"""
                    }
                    url.startsWith("https://fresh2.example.com/") -> validManifestJson(versionCode = 27, versionName = "4.4", tagName = "v4.4")
                    else -> null
                }
            },
        )

        val result = prober.probeManifest(cachedProxy = null, minAllowedVersionCode = 26)
        assertNotNull(result)
        assertEquals(GitHubRoute.Proxy("https://fresh2.example.com/"), result!!.route)
        assertEquals(27, result.manifest.versionCode)
    }

    @Test
    fun probeManifestDetailed_distinguishesBelowFloorSignatureMismatchAndUnreachable() = runBlocking {
        // 1. Local pre-release (v68) probing remote v67 -> VerifiedBelowFloor (NOT Unreachable!)
        val belowFloorProber = GitHubUpdateProber(
            repo = "bestdonger/baby-growth",
            builtInProxies = listOf("https://p1.example.com/"),
            mirrorListUrls = emptyList(),
            verifyManifest = { true },
            fetchText = { url, _ ->
                when {
                    url.startsWith("https://p1.example.com/") -> validManifestJson(versionCode = 67, versionName = "5.31", tagName = "v5.31")
                    url.startsWith("https://github.com/") -> validManifestJson(versionCode = 67, versionName = "5.31", tagName = "v5.31")
                    else -> null
                }
            },
        )
        val belowOutcome = belowFloorProber.probeManifestDetailed(cachedProxy = null, minAllowedVersionCode = 68)
        assertTrue(belowOutcome is GitHubProbeOutcome.VerifiedBelowFloor)
        assertEquals(67, (belowOutcome as GitHubProbeOutcome.VerifiedBelowFloor).result.manifest.versionCode)

        // 2. Signature mismatch (e.g. debug keystore vs official release) -> SignatureMismatch (NOT Unreachable!)
        val sigMismatchProber = GitHubUpdateProber(
            repo = "bestdonger/baby-growth",
            builtInProxies = listOf("https://p1.example.com/"),
            mirrorListUrls = emptyList(),
            verifyManifest = { false },
            fetchText = { _, _ -> validManifestJson(versionCode = 69, versionName = "5.33", tagName = "v5.33") },
        )
        val sigOutcome = sigMismatchProber.probeManifestDetailed(cachedProxy = null, minAllowedVersionCode = 68)
        assertEquals(GitHubProbeOutcome.SignatureMismatch, sigOutcome)

        // 3. Truly unreachable network -> Unreachable with concise diagnostic breakdown
        val offlineProber = GitHubUpdateProber(
            repo = "bestdonger/baby-growth",
            builtInProxies = listOf("https://p1.example.com/", "https://p2.example.com/"),
            mirrorListUrls = emptyList(),
            fetchText = { url, _ ->
                when {
                    url.startsWith("https://p1.example.com/") -> throw java.net.SocketTimeoutException("read timed out")
                    url.startsWith("https://p2.example.com/") -> throw GitHubHttpStatusException(502)
                    else -> throw java.net.UnknownHostException("github.com")
                }
            },
        )
        val offlineOutcome = offlineProber.probeManifestDetailed(cachedProxy = null, minAllowedVersionCode = 68)
        assertTrue(offlineOutcome is GitHubProbeOutcome.Unreachable)
        val diag = (offlineOutcome as GitHubProbeOutcome.Unreachable).diagnosticSummary
        assertTrue("Expected route count in diagnosticSummary: $diag", diag.contains("已测 3 线路"))
        assertTrue("Expected timeout in diagnosticSummary: $diag", diag.contains("超时×1"))
        assertTrue("Expected DNS error in diagnosticSummary: $diag", diag.contains("DNS失败×1"))
        assertTrue("Expected HTTP 502 in diagnosticSummary: $diag", diag.contains("HTTP 502"))
    }
}
