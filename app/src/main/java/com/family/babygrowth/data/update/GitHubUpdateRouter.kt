package com.family.babygrowth.data.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI
import java.security.PublicKey
import java.security.Signature
import java.util.Base64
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

/**
 * 发布清单数字签名校验器（纯 JVM 可单测）：
 * CI 用同一把家族签名私钥对规范化清单载荷签名，客户端用自身已安装 APK 证书公钥验签，
 * 防止第三方 GitHub Proxy 伪造版本弹窗或篡改清单字段。
 */
object ManifestSignatureVerifier {
    fun canonicalPayload(manifest: AppReleaseManifest): String =
        listOf(
            "v2",
            manifest.versionCode.toString(),
            manifest.versionName.trim(),
            manifest.apkKey.trim(),
            manifest.sha256.trim().lowercase(),
            manifest.sizeBytes.toString(),
            manifest.tagName.trim(),
            manifest.publishedAt.toString(),
            manifest.releaseNotes.trim(),
        ).joinToString("\n")

    fun signatureAlgorithmFor(keyAlgorithm: String): String = when (keyAlgorithm.trim().uppercase()) {
        "EC" -> "SHA256withECDSA"
        "DSA" -> "SHA256withDSA"
        else -> "SHA256withRSA"
    }

    fun verify(manifest: AppReleaseManifest, trustedPublicKeys: Collection<PublicKey>): Boolean {
        val rawSig = manifest.manifestSignature.trim()
        if (rawSig.isEmpty() || trustedPublicKeys.isEmpty()) return false
        val sigBytes = runCatching { Base64.getDecoder().decode(rawSig) }.getOrNull() ?: return false
        val payloadBytes = canonicalPayload(manifest).toByteArray(Charsets.UTF_8)
        return trustedPublicKeys.any { key ->
            runCatching {
                val verifier = Signature.getInstance(signatureAlgorithmFor(key.algorithm))
                verifier.initVerify(key)
                verifier.update(payloadBytes)
                verifier.verify(sigBytes)
            }.getOrDefault(false)
        }
    }
}

object GitHubUpdatePolicy {
    const val DEFAULT_REPO = "bestdonger/baby-growth"
    const val DIRECT_TIMEOUT_MS = 5_000L
    const val CACHED_PROXY_TIMEOUT_MS = 3_000L
    const val PROXY_RACE_TIMEOUT_MS = 4_000L
    const val MIRROR_LIST_TIMEOUT_MS = 3_500L
    const val FAST_CONNECT_TIMEOUT_MS = 5_000L
    const val HEADER_DEADLINE_MS = 6_000L
    const val SPEED_WARMUP_MS = 4_000L
    const val SPEED_WINDOW_MS = 4_000L
    const val MIN_ACCEPTABLE_SPEED_BPS = 150L * 1024L
    const val MAX_MANIFEST_BYTES = 64 * 1024
    const val MAX_REMOTE_PROXIES = 16
    const val MAX_APK_BYTES = 120L * 1024L * 1024L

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
        if (preferred is GitHubRoute.Proxy) {
            normalizeSafeProxyPrefix(preferred.prefix)?.let { seen.add(GitHubRoute.Proxy(it)) }
        }
        cachedProxy?.let(::normalizeSafeProxyPrefix)?.let { seen.add(GitHubRoute.Proxy(it)) }
        (extraProxies + builtInProxies)
            .mapNotNull(::normalizeSafeProxyPrefix)
            .forEach { seen.add(GitHubRoute.Proxy(it)) }
        seen.add(GitHubRoute.Direct)
        return seen.toList()
    }
}

/**
 * 实时下载速度与低速判定评估器（纯 JVM 可单测）：
 * 基于滑动时间窗口计算近 N 秒吞吐速率，避开启动预热期，准确识别限速或卡顿线路。
 */
object DownloadSpeedEvaluator {
    private fun interpolatedBytesAt(samples: List<Pair<Long, Long>>, targetMs: Long): Long {
        val idx = samples.indexOfLast { it.first <= targetMs }
        if (idx < 0) return samples.first().second
        val prev = samples[idx]
        if (idx == samples.lastIndex || prev.first == targetMs) return prev.second
        val next = samples[idx + 1]
        val span = (next.first - prev.first).coerceAtLeast(1L)
        val fraction = (targetMs - prev.first).toDouble() / span.toDouble()
        return prev.second + ((next.second - prev.second) * fraction).toLong()
    }

    fun evaluateWindowSpeedBps(
        samples: List<Pair<Long, Long>>,
        nowMs: Long,
        windowMs: Long = GitHubUpdatePolicy.SPEED_WINDOW_MS,
    ): Long? {
        if (samples.isEmpty()) return null
        val first = samples.first()
        val latestBytes = samples.last().second
        val totalElapsed = nowMs - first.first
        if (totalElapsed < 1_000L) return null

        return if (totalElapsed >= windowMs) {
            val anchorBytes = interpolatedBytesAt(samples, nowMs - windowMs)
            val deltaBytes = (latestBytes - anchorBytes).coerceAtLeast(0L)
            (deltaBytes * 1_000L) / windowMs.coerceAtLeast(1L)
        } else {
            val deltaBytes = (latestBytes - first.second).coerceAtLeast(0L)
            (deltaBytes * 1_000L) / totalElapsed.coerceAtLeast(1L)
        }
    }

    fun isTooSlow(
        samples: List<Pair<Long, Long>>,
        nowMs: Long,
        warmupMs: Long = GitHubUpdatePolicy.SPEED_WARMUP_MS,
        windowMs: Long = GitHubUpdatePolicy.SPEED_WINDOW_MS,
        minSpeedBps: Long = GitHubUpdatePolicy.MIN_ACCEPTABLE_SPEED_BPS,
    ): Boolean {
        if (samples.isEmpty()) return false
        val first = samples.first()
        if (nowMs - first.first < warmupMs || nowMs - first.first < windowMs) return false
        val speedBps = evaluateWindowSpeedBps(samples, nowMs, windowMs) ?: return false
        return speedBps < minSpeedBps
    }
}

/**
 * GitHub Releases 动态探查器（纯 JVM 可单测，默认 Proxy 优先，GitHub 直连兜底）：
 * 1. 上次成功 Proxy 快速复用；
 * 2. 内置 Proxy 池并发竞速（首个返回合法且验签通过 Manifest 的胜出并取消其余请求）；
 * 3. 从 jsDelivr 拉取远端镜像表刷新后再竞速一次；
 * 4. 全部 Proxy 均不可达时再回退 GitHub 直连。
 */
class GitHubUpdateProber(
    private val repo: String,
    private val builtInProxies: List<String> = GitHubUpdatePolicy.BUILT_IN_PROXIES,
    private val mirrorListUrls: List<String> = GitHubUpdatePolicy.mirrorListCdnUrls(repo),
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val verifyManifest: (AppReleaseManifest) -> Boolean = { true },
    private val fetchText: suspend (url: String, timeoutMs: Long) -> String?,
) {
    suspend fun probeManifest(
        cachedProxy: String?,
        minAllowedVersionCode: Int = 1,
        onProxySelected: (String) -> Unit = {},
    ): GitHubProbeResult? {
        if (!GitHubUpdatePolicy.isValidRepoSlug(repo)) return null
        val targetManifestUrl = GitHubUpdatePolicy.manifestUrl(repo)
        val triedProxies = LinkedHashSet<String>()

        // 1. 上次命中的 Proxy 快速复用
        val normalizedCached = cachedProxy?.let(GitHubUpdatePolicy::normalizeSafeProxyPrefix)
        if (normalizedCached != null) {
            triedProxies.add(normalizedCached)
            val cachedRoute = GitHubRoute.Proxy(normalizedCached)
            tryFetchManifest(
                route = cachedRoute,
                targetManifestUrl = targetManifestUrl,
                timeoutMs = GitHubUpdatePolicy.CACHED_PROXY_TIMEOUT_MS,
                minAllowedVersionCode = minAllowedVersionCode,
            )?.let { manifest ->
                return GitHubProbeResult(manifest = manifest, route = cachedRoute)
            }
        }

        // 2. 内置 Proxy 池并发竞速
        val builtInCandidates = builtInProxies
            .mapNotNull(GitHubUpdatePolicy::normalizeSafeProxyPrefix)
            .filter { triedProxies.add(it) }
        raceProxies(
            proxyPrefixes = builtInCandidates,
            targetManifestUrl = targetManifestUrl,
            timeoutMs = GitHubUpdatePolicy.PROXY_RACE_TIMEOUT_MS,
            minAllowedVersionCode = minAllowedVersionCode,
        )?.let { hit ->
            val proxy = hit.route as GitHubRoute.Proxy
            onProxySelected(proxy.prefix)
            return hit
        }

        // 3. 从 jsDelivr CDN 动态拉取最新镜像表（排除已试过的）并二次竞速
        val remoteProxies = fetchRemoteMirrorProxies(excludeProxies = triedProxies)
        if (remoteProxies.isNotEmpty()) {
            raceProxies(
                proxyPrefixes = remoteProxies,
                targetManifestUrl = targetManifestUrl,
                timeoutMs = GitHubUpdatePolicy.PROXY_RACE_TIMEOUT_MS,
                minAllowedVersionCode = minAllowedVersionCode,
            )?.let { hit ->
                val proxy = hit.route as GitHubRoute.Proxy
                onProxySelected(proxy.prefix)
                return hit.copy(discoveredProxies = remoteProxies)
            }
        }

        // 4. 最终兜底：全部 Proxy 均不可达时回退 GitHub 直连
        tryFetchManifest(
            route = GitHubRoute.Direct,
            targetManifestUrl = targetManifestUrl,
            timeoutMs = GitHubUpdatePolicy.DIRECT_TIMEOUT_MS,
            minAllowedVersionCode = minAllowedVersionCode,
        )?.let { manifest ->
            return GitHubProbeResult(manifest = manifest, route = GitHubRoute.Direct)
        }

        return null
    }

    /**
     * 并发查询 jsDelivr CDN 镜像表，仅当去重过滤后仍有新镜像时才胜出，
     * 避免某个返回旧缓存列表的 CDN 误取消另一路含新镜像的 CDN 请求。
     */
    suspend fun fetchRemoteMirrorProxies(excludeProxies: Set<String> = emptySet()): List<String> {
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
                            val fresh = parsed?.proxies
                                ?.mapNotNull(GitHubUpdatePolicy::normalizeSafeProxyPrefix)
                                ?.distinct()
                                ?.filter { it !in excludeProxies }
                                ?.take(GitHubUpdatePolicy.MAX_REMOTE_PROXIES)
                                .orEmpty()
                            if (fresh.isNotEmpty()) {
                                winner.complete(fresh)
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

    private suspend fun tryFetchManifest(
        route: GitHubRoute,
        targetManifestUrl: String,
        timeoutMs: Long,
        minAllowedVersionCode: Int,
    ): AppReleaseManifest? {
        val raw = try {
            fetchText(route.buildUrl(targetManifestUrl), timeoutMs)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        } ?: return null
        return parseValidManifest(raw, minAllowedVersionCode)
    }

    private fun parseValidManifest(raw: String, minAllowedVersionCode: Int): AppReleaseManifest? {
        if (raw.length > GitHubUpdatePolicy.MAX_MANIFEST_BYTES) return null
        val decoded = runCatching { json.decodeFromString<AppReleaseManifest>(raw) }.getOrNull() ?: return null
        if (decoded.versionCode <= 0 || decoded.versionCode < minAllowedVersionCode) return null
        if (decoded.versionName.isBlank()) return null
        if (!AppUpdatePolicy.isSafeApkKey(decoded.apkKey) || !AppUpdatePolicy.isValidSha256(decoded.sha256)) {
            return null
        }
        if (decoded.tagName.isNotBlank() && !GitHubUpdatePolicy.isSafeTagName(decoded.tagName)) {
            return null
        }
        if (!verifyManifest(decoded)) return null
        return decoded
    }

    private suspend fun raceProxies(
        proxyPrefixes: List<String>,
        targetManifestUrl: String,
        timeoutMs: Long,
        minAllowedVersionCode: Int,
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
                        val manifest = tryFetchManifest(route, targetManifestUrl, timeoutMs, minAllowedVersionCode)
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
}
