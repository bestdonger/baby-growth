package com.family.babygrowth

import com.family.babygrowth.data.update.AppReleaseManifest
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
    fun directSuccess_returnsDirectWithoutTouchingProxies() = runBlocking {
        val requested = CopyOnWriteArrayList<String>()
        val prober = GitHubUpdateProber(
            repo = "bestdonger/baby-growth",
            builtInProxies = listOf("https://p1.example.com/", "https://p2.example.com/"),
            fetchText = { url, _ ->
                requested.add(url)
                if (url.startsWith("https://github.com/")) validManifestJson() else null
            },
        )

        val result = prober.probeManifest(cachedProxy = "https://cached.example.com/")
        assertNotNull(result)
        assertEquals(GitHubRoute.Direct, result!!.route)
        assertEquals(27, result.manifest.versionCode)
        assertEquals(1, requested.size)
        assertTrue(requested.first().startsWith("https://github.com/"))
    }

    @Test
    fun directFails_reusesCachedWorkingProxyBeforeRacingPool() = runBlocking {
        val requested = CopyOnWriteArrayList<String>()
        val prober = GitHubUpdateProber(
            repo = "bestdonger/baby-growth",
            builtInProxies = listOf("https://p1.example.com/", "https://p2.example.com/"),
            fetchText = { url, _ ->
                requested.add(url)
                when {
                    url.startsWith("https://github.com/") -> throw IOException("timeout")
                    url.startsWith("https://cached.example.com/") -> validManifestJson()
                    else -> null
                }
            },
        )

        val result = prober.probeManifest(cachedProxy = "https://cached.example.com/")
        assertNotNull(result)
        assertEquals(GitHubRoute.Proxy("https://cached.example.com/"), result!!.route)
        assertEquals(2, requested.size)
        assertFalse(requested.any { it.contains("p1.example.com") })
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
    fun buildDownloadRouteOrder_deduplicatesAndPreservesPriority() {
        val routes = GitHubUpdatePolicy.buildDownloadRouteOrder(
            preferred = GitHubRoute.Proxy("https://fast.example.com/"),
            cachedProxy = "https://fast.example.com",
            extraProxies = listOf("https://fresh.example.com/"),
            builtInProxies = listOf("https://fast.example.com/", "https://backup.example.com/"),
        )
        assertEquals(
            listOf(
                GitHubRoute.Proxy("https://fast.example.com/"),
                GitHubRoute.Direct,
                GitHubRoute.Proxy("https://fresh.example.com/"),
                GitHubRoute.Proxy("https://backup.example.com/"),
            ),
            routes,
        )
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
}
