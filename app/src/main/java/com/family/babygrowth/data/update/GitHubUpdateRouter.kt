package com.family.babygrowth.data.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger

sealed interface GitHubRoute {
    val label: String

    fun buildUrl(githubUrl: String): String

    data object Direct : GitHubRoute {
        override val label: String = "GitHub 直连"
        override fun buildUrl(githubUrl: String): String = githubUrl
    }

    data class Proxy(val prefix: String) : GitHubRoute {
        private val hostLabel: String = runCatching { URI(prefix).host.orEmpty() }
            .getOrDefault("")
            .ifBlank { prefix.removePrefix("https://").trimEnd('/') }

        override val label: String = "镜像加速 ($hostLabel)"

        override fun buildUrl(githubUrl: String): String =
            "${prefix.trimEnd('/')}/$githubUrl"
    }
}

data class GitHubProbeResult(
    val manifest: AppReleaseManifest,
    val route: GitHubRoute,
    val discoveredProxies: List<String> = emptyList(),
)

@Serializable
data class UpdateMirrorList(
    val version: Int = 1,
    val proxies: List<String> = emptyList(),
)

object GitHubUpdatePolicy {
    const val DEFAULT_REPO = "bestdonger/baby-growth"
    const val DIRECT_TIMEOUT_MS = 2_500L
    const val CACHED_PROXY_TIMEOUT_MS = 3_500L
    const val PROXY_RACE_TIMEOUT_MS = 4_500L
    const val MIRROR_LIST_TIMEOUT_MS = 3_500L

    val BUILT_IN_PROXIES: List<String> = listOf(
        "https://ghfast.top/",
        "https://gh-proxy.com/",
        "https://ghproxy.net/",
        "https://hk.gh-proxy.com/",
        "https://cdn.gh-proxy.com/",
    )

    private val REPO_SLUG_REGEX = Regex("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")
    private val TAG_NAME_REGEX = Regex("^v[A-Za-z0-9._-]+$")
    private val IPV4_REGEX = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")

    fun isValidRepoSlug(repo: String): Boolean {
        val clean = repo.trim()
        return REPO_SLUG_REGEX.matches(clean) && !clean.contains("..")
    }

    fun isSafeTagName(tagName: String): Boolean {
        val clean = tagName.trim()
        return TAG_NAME_REGEX.matches(clean) && !clean.contains("..")
    }

    fun manifestUrl(repo: String): String {
        val cleanRepo = repo.trim()
        require(isValidRepoSlug(cleanRepo)) { "Invalid GitHub repository slug: $repo" }
        return "https://github.com/$cleanRepo/releases/latest/download/latest.json"
    }

    fun apkUrl(repo: String, manifest: AppReleaseManifest): String {
        val cleanRepo = repo.trim()
        require(isValidRepoSlug(cleanRepo)) { "Invalid GitHub repository slug: $repo" }
        require(AppUpdatePolicy.isSafeApkKey(manifest.apkKey)) { "Unsafe apkKey: ${manifest.apkKey}" }
        val fileName = manifest.apkKey.substringAfterLast('/')
        val cleanTag = manifest.tagName.trim()
        return if (isSafeTagName(cleanTag)) {
            "https://github.com/$cleanRepo/releases/download/$cleanTag/$fileName"
        } else {
            "https://github.com/$cleanRepo/releases/latest/download/$fileName"
        }
    }

    fun mirrorListCdnUrls(repo: String): List<String> {
        val cleanRepo = repo.trim()
        if (!isValidRepoSlug(cleanRepo)) return emptyList()
        return listOf(
            "https://cdn.jsdelivr.net/gh/$cleanRepo@master/docs/update-mirrors.json",
            "https://fastly.jsdelivr.net/gh/$cleanRepo@master/docs/update-mirrors.json",
        )
    }

    /**
     * 校验第三方 GitHub 加速 Proxy 前缀：
     * - 仅允许 HTTPS，禁止凭据、查询参数、片段与路径穿越；
     * - 禁止 localhost / .local / 常见内网或回环 IP，防止 SSRF；
     * - 规范化为末尾带 `/` 的标准前缀。
     */
    fun normalizeSafeProxyPrefix(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > 128) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (!uri.userInfo.isNullOrEmpty()) return null
        if (!uri.rawQuery.isNullOrEmpty() || !uri.rawFragment.isNullOrEmpty()) return null
        val host = uri.host?.trim()?.lowercase().orEmpty()
        if (host.isEmpty() || !host.contains('.')) return null
        if (isDisallowedHost(host)) return null
        val rawPath = uri.rawPath.orEmpty()
        if (rawPath.contains("..") || rawPath.contains('\\')) return null
        val cleanPath = rawPath.trimEnd('/')
        val portPart = if (uri.port in 1..65535 && uri.port != 443) ":${uri.port}" else ""
        return "https://$host$portPart$cleanPath/"
    }

    private fun isDisallowedHost(host: String): Boolean {
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".internal")) return true
        if (host.contains(':')) return true // 拒绝 IPv6 字面量
        val m = IPV4_REGEX.matchEntire(host) ?: return false
        val a = m.groupValues[1].toIntOrNull() ?: return true
        val b = m.groupValues[2].toIntOrNull() ?: return true
        return a == 0 || a == 10 || a == 127 ||
            (a == 169 && b == 254) ||
            (a == 172 && b in 16..31) ||
            (a == 192 && b == 168) ||
            (a == 100 && b in 64..127)
    }

    fun buildDownloadRouteOrder(
        preferred: GitHubRoute?,
        cachedProxy: String?,
        extraProxies: List<String> = emptyList(),
        builtInProxies: List<String> = BUILT_IN_PROXIES,
    ): List<GitHubRoute> {
        val seen = LinkedHashSet<GitHubRoute>()
        if (preferred != null) seen.add(preferred)
        seen.add(GitHubRoute.Direct)
        cachedProxy?.let(::normalizeSafeProxyPrefix)?.let { seen.add(GitHubRoute.Proxy(it)) }
        (extraProxies + builtInProxies)
            .mapNotNull(::normalizeSafeProxyPrefix)
            .forEach { seen.add(GitHubRoute.Proxy(it)) }
        return seen.toList()
    }
}

/**
 * GitHub Releases 动态探查器（纯 JVM 可单测）：
 * 1. 直连优先（海外或科学上网秒连）；
 * 2. 上次成功 Proxy 快速复用；
 * 3. 内置 Proxy 池并发竞速（首个返回合法 Manifest 的胜出并取消其余请求）；
 * 4. 全部失效时从 jsDelivr 拉取远端镜像表刷新后再竞速一次。
 */
class GitHubUpdateProber(
    private val repo: String,
    private val builtInProxies: List<String> = GitHubUpdatePolicy.BUILT_IN_PROXIES,
    private val mirrorListUrls: List<String> = GitHubUpdatePolicy.mirrorListCdnUrls(repo),
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val fetchText: suspend (url: String, timeoutMs: Long) -> String?,
) {
    suspend fun probeManifest(
        cachedProxy: String?,
        onProxySelected: (String) -> Unit = {},
    ): GitHubProbeResult? {
        if (!GitHubUpdatePolicy.isValidRepoSlug(repo)) return null
        val targetManifestUrl = GitHubUpdatePolicy.manifestUrl(repo)

        // 1. GitHub 直连优先
        tryFetchManifest(GitHubRoute.Direct, targetManifestUrl, GitHubUpdatePolicy.DIRECT_TIMEOUT_MS)?.let { manifest ->
            return GitHubProbeResult(manifest = manifest, route = GitHubRoute.Direct)
        }

        val triedProxies = LinkedHashSet<String>()

        // 2. 上次命中的 Proxy 快速复用
        val normalizedCached = cachedProxy?.let(GitHubUpdatePolicy::normalizeSafeProxyPrefix)
        if (normalizedCached != null) {
            triedProxies.add(normalizedCached)
            val cachedRoute = GitHubRoute.Proxy(normalizedCached)
            tryFetchManifest(cachedRoute, targetManifestUrl, GitHubUpdatePolicy.CACHED_PROXY_TIMEOUT_MS)?.let { manifest ->
                return GitHubProbeResult(manifest = manifest, route = cachedRoute)
            }
        }

        // 3. 内置 Proxy 池并发竞速
        val builtInCandidates = builtInProxies
            .mapNotNull(GitHubUpdatePolicy::normalizeSafeProxyPrefix)
            .filter { triedProxies.add(it) }
        raceProxies(builtInCandidates, targetManifestUrl, GitHubUpdatePolicy.PROXY_RACE_TIMEOUT_MS)?.let { hit ->
            val proxy = hit.route as GitHubRoute.Proxy
            onProxySelected(proxy.prefix)
            return hit
        }

        // 4. 兜底：从 jsDelivr CDN 动态拉取最新镜像表并二次竞速
        val remoteProxies = fetchRemoteMirrorProxies()
            .filter { triedProxies.add(it) }
        if (remoteProxies.isEmpty()) return null

        return raceProxies(remoteProxies, targetManifestUrl, GitHubUpdatePolicy.PROXY_RACE_TIMEOUT_MS)?.let { hit ->
            val proxy = hit.route as GitHubRoute.Proxy
            onProxySelected(proxy.prefix)
            hit.copy(discoveredProxies = remoteProxies)
        }
    }

    private suspend fun tryFetchManifest(
        route: GitHubRoute,
        targetManifestUrl: String,
        timeoutMs: Long,
    ): AppReleaseManifest? {
        val raw = try {
            fetchText(route.buildUrl(targetManifestUrl), timeoutMs)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        } ?: return null
        return parseValidManifest(raw)
    }

    private fun parseValidManifest(raw: String): AppReleaseManifest? {
        val decoded = runCatching { json.decodeFromString<AppReleaseManifest>(raw) }.getOrNull() ?: return null
        if (decoded.versionCode <= 0 || decoded.versionName.isBlank()) return null
        if (!AppUpdatePolicy.isSafeApkKey(decoded.apkKey) || !AppUpdatePolicy.isValidSha256(decoded.sha256)) {
            return null
        }
        return decoded
    }

    private suspend fun raceProxies(
        proxyPrefixes: List<String>,
        targetManifestUrl: String,
        timeoutMs: Long,
    ): GitHubProbeResult? {
        if (proxyPrefixes.isEmpty()) return null
        return coroutineScope {
            val winner = CompletableDeferred<GitHubProbeResult?>()
            val remaining = AtomicInteger(proxyPrefixes.size)
            val jobs = mutableListOf<Job>()

            for (prefix in proxyPrefixes) {
                val route = GitHubRoute.Proxy(prefix)
                val job = launch {
                    try {
                        val manifest = tryFetchManifest(route, targetManifestUrl, timeoutMs)
                        if (manifest != null) {
                            winner.complete(GitHubProbeResult(manifest = manifest, route = route))
                        }
                    } finally {
                        if (remaining.decrementAndGet() == 0) {
                            winner.complete(null)
                        }
                    }
                }
                jobs.add(job)
            }

            val result = winner.await()
            jobs.forEach { it.cancel() }
            result
        }
    }

    private suspend fun fetchRemoteMirrorProxies(): List<String> {
        if (mirrorListUrls.isEmpty()) return emptyList()
        return coroutineScope {
            val winner = CompletableDeferred<List<String>>()
            val remaining = AtomicInteger(mirrorListUrls.size)
            val jobs = mutableListOf<Job>()

            for (url in mirrorListUrls) {
                val job = launch {
                    try {
                        val raw = try {
                            fetchText(url, GitHubUpdatePolicy.MIRROR_LIST_TIMEOUT_MS)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            null
                        }
                        if (raw != null) {
                            val parsed = runCatching { json.decodeFromString<UpdateMirrorList>(raw) }.getOrNull()
                            val safe = parsed?.proxies
                                ?.mapNotNull(GitHubUpdatePolicy::normalizeSafeProxyPrefix)
                                ?.distinct()
                                .orEmpty()
                            if (safe.isNotEmpty()) {
                                winner.complete(safe)
                            }
                        }
                    } finally {
                        if (remaining.decrementAndGet() == 0) {
                            winner.complete(emptyList())
                        }
                    }
                }
                jobs.add(job)
            }

            val result = winner.await()
            jobs.forEach { it.cancel() }
            result
        }
    }
}
