package com.family.babygrowth.data.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.security.PublicKey
import java.security.Signature
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLException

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

class GitHubHttpStatusException(val code: Int) : IOException("HTTP $code")

sealed interface GitHubProbeOutcome {
    data class Found(val result: GitHubProbeResult) : GitHubProbeOutcome
    data class VerifiedBelowFloor(val result: GitHubProbeResult) : GitHubProbeOutcome
    data object SignatureMismatch : GitHubProbeOutcome
    data class Unreachable(val diagnosticSummary: String = "") : GitHubProbeOutcome
}

@Serializable
data class UpdateMirrorList(
    val version: Int = 1,
    val proxies: List<String> = emptyList(),
)

/**
 * 单个 GitHub 加速代理的本地实测速率统计（持久化至 AppPrefs，自动按速度重排内置代理顺序）。
 */
@Serializable
data class ProxySpeedStat(
    val prefix: String,
    val ewmaSpeedBps: Long = 0L,
    val lastMeasuredAt: Long = 0L,
    val consecutiveFailures: Int = 0,
    val lastAbortedLowSpeed: Boolean = false,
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
    const val PROXY_RACE_TIMEOUT_MS = 5_000L
    const val MIRROR_LIST_TIMEOUT_MS = 3_500L
    const val FAST_CONNECT_TIMEOUT_MS = 5_000L
    const val HEADER_DEADLINE_MS = 6_000L
    const val SPEED_WARMUP_MS = 2_000L
    const val SPEED_WINDOW_MS = 1_500L
    const val SUSTAINED_LOW_SPEED_MS = 3_000L
    const val MIN_ACCEPTABLE_SPEED_BPS = 100L * 1024L
    const val MAX_MANIFEST_BYTES = 64 * 1024
    const val MAX_REMOTE_PROXIES = 16
    const val MAX_TRACKED_PROXY_STATS = 24
    const val PROXY_STAT_STALE_MS = 30L * 24L * 3600_000L
    const val MAX_APK_BYTES = 120L * 1024L * 1024L

    val BUILT_IN_PROXIES: List<String> = listOf(
        "https://hk.gh-proxy.com/",
        "https://gh-proxy.org/",
        "https://gh-proxy.com/",
        "https://ghfast.top/",
        "https://gh.catmak.name/",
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
            "https://fastly.jsdelivr.net/gh/$cleanRepo@master/docs/update-mirrors.json",
            "https://cdn.jsdelivr.net/gh/$cleanRepo@master/docs/update-mirrors.json",
            "https://testingcf.jsdelivr.net/gh/$cleanRepo@master/docs/update-mirrors.json",
            "https://gcore.jsdelivr.net/gh/$cleanRepo@master/docs/update-mirrors.json",
            "https://raw.githubusercontent.com/$cleanRepo/master/docs/update-mirrors.json",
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
        val lowerRawPath = rawPath.lowercase()
        if (rawPath.contains("..") ||
            rawPath.contains('\\') ||
            lowerRawPath.contains("%2e") ||
            lowerRawPath.contains("%2f") ||
            lowerRawPath.contains("%5c")
        ) {
            return null
        }
        val cleanPath = rawPath.trimEnd('/')
        val port = uri.port
        if (port != -1 && port !in 1..65535) return null
        val portPart = if (port in 1..65535 && port != 443) ":$port" else ""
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
        speedStats: Collection<ProxySpeedStat> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
    ): List<GitHubRoute> {
        val preferredPrefix = (preferred as? GitHubRoute.Proxy)
            ?.prefix
            ?.let(::normalizeSafeProxyPrefix)
        val cachedPrefix = cachedProxy?.let(::normalizeSafeProxyPrefix)
        // 所有合法候选代理（含 preferred 与 cachedProxy）均进入完整候选集，绝不因历史统计存在而被丢弃；
        // preferred/cached 仅作为同梯队内的优先偏好，不能绕过实测高速代理。
        val allExtras = buildList {
            preferredPrefix?.let(::add)
            cachedPrefix?.let(::add)
            addAll(extraProxies)
        }
        val rankedProxies = ProxySpeedRanking.rankProxies(
            builtInProxies = builtInProxies,
            extraProxies = allExtras,
            stats = speedStats,
            nowMs = nowMs,
            preferredTieBreaker = preferredPrefix ?: cachedPrefix,
        )
        val seen = LinkedHashSet<GitHubRoute>()
        rankedProxies.forEach { seen.add(GitHubRoute.Proxy(it)) }
        seen.add(GitHubRoute.Direct)
        return seen.toList()
    }
}

/**
 * 代理速度自适应排序器（纯 JVM 可单测）：
 * 按「实测达标高速降序 → 未测节点 → 已知低速(<100 KB/s 或曾低速掐断)降序 → 连续失败节点」自动重排代理列表。
 */
object ProxySpeedRanking {
    private const val EWMA_NEW_WEIGHT = 0.7
    private const val EWMA_OLD_WEIGHT = 0.3
    private const val STALE_DECAY_FACTOR = 0.7
    private const val MAX_CONSECUTIVE_FAILURES = 5

    fun sanitizeStats(
        stats: Collection<ProxySpeedStat>,
        nowMs: Long = System.currentTimeMillis(),
    ): List<ProxySpeedStat> = pruneStats(indexByNormalizedPrefix(stats, nowMs).values)

    internal fun indexByNormalizedPrefix(
        stats: Collection<ProxySpeedStat>,
        nowMs: Long = System.currentTimeMillis(),
    ): Map<String, ProxySpeedStat> {
        val map = LinkedHashMap<String, ProxySpeedStat>()
        val safeNow = nowMs.coerceAtLeast(0L)
        for (stat in stats) {
            val normalized = GitHubUpdatePolicy.normalizeSafeProxyPrefix(stat.prefix) ?: continue
            val sanitized = ProxySpeedStat(
                prefix = normalized,
                ewmaSpeedBps = stat.ewmaSpeedBps.coerceAtLeast(0L),
                lastMeasuredAt = stat.lastMeasuredAt.coerceIn(0L, safeNow),
                consecutiveFailures = stat.consecutiveFailures.coerceIn(0, MAX_CONSECUTIVE_FAILURES),
                lastAbortedLowSpeed = stat.lastAbortedLowSpeed,
            )
            val existing = map[normalized]
            if (existing == null || sanitized.lastMeasuredAt >= existing.lastMeasuredAt) {
                map[normalized] = sanitized
            }
        }
        return map
    }

    fun recordSuccess(
        existing: Collection<ProxySpeedStat>,
        rawPrefix: String,
        measuredSpeedBps: Long,
        nowMs: Long = System.currentTimeMillis(),
    ): List<ProxySpeedStat> {
        val prefix = GitHubUpdatePolicy.normalizeSafeProxyPrefix(rawPrefix) ?: return sanitizeStats(existing, nowMs)
        val safeSpeed = measuredSpeedBps.coerceAtLeast(1L)
        val map = indexByNormalizedPrefix(existing, nowMs).toMutableMap()
        val prev = map[prefix]
        val nextEwma = if (prev != null && prev.ewmaSpeedBps > 0L) {
            (safeSpeed * EWMA_NEW_WEIGHT + prev.ewmaSpeedBps * EWMA_OLD_WEIGHT).toLong().coerceAtLeast(1L)
        } else {
            safeSpeed
        }
        map[prefix] = ProxySpeedStat(
            prefix = prefix,
            ewmaSpeedBps = nextEwma,
            lastMeasuredAt = nowMs.coerceAtLeast(0L),
            consecutiveFailures = 0,
            lastAbortedLowSpeed = false,
        )
        return pruneStats(map.values)
    }

    fun recordLowSpeed(
        existing: Collection<ProxySpeedStat>,
        rawPrefix: String,
        measuredSpeedBps: Long,
        nowMs: Long = System.currentTimeMillis(),
    ): List<ProxySpeedStat> {
        val prefix = GitHubUpdatePolicy.normalizeSafeProxyPrefix(rawPrefix) ?: return sanitizeStats(existing, nowMs)
        val safeSpeed = measuredSpeedBps.coerceAtLeast(1L)
        val map = indexByNormalizedPrefix(existing, nowMs).toMutableMap()
        val prev = map[prefix]
        val nextEwma = if (prev != null && prev.ewmaSpeedBps > 0L) {
            (safeSpeed * EWMA_NEW_WEIGHT + prev.ewmaSpeedBps * EWMA_OLD_WEIGHT).toLong().coerceAtLeast(1L)
        } else {
            safeSpeed
        }
        map[prefix] = ProxySpeedStat(
            prefix = prefix,
            ewmaSpeedBps = nextEwma,
            lastMeasuredAt = nowMs.coerceAtLeast(0L),
            consecutiveFailures = 0,
            lastAbortedLowSpeed = true,
        )
        return pruneStats(map.values)
    }

    fun recordFailure(
        existing: Collection<ProxySpeedStat>,
        rawPrefix: String,
        nowMs: Long = System.currentTimeMillis(),
    ): List<ProxySpeedStat> {
        val prefix = GitHubUpdatePolicy.normalizeSafeProxyPrefix(rawPrefix) ?: return sanitizeStats(existing, nowMs)
        val map = indexByNormalizedPrefix(existing, nowMs).toMutableMap()
        val prev = map[prefix]
        val prevFailures = (prev?.consecutiveFailures ?: 0).coerceIn(0, MAX_CONSECUTIVE_FAILURES)
        val nextFailures = (prevFailures + 1).coerceAtMost(MAX_CONSECUTIVE_FAILURES)
        map[prefix] = ProxySpeedStat(
            prefix = prefix,
            ewmaSpeedBps = prev?.ewmaSpeedBps ?: 0L,
            lastMeasuredAt = nowMs.coerceAtLeast(0L),
            consecutiveFailures = nextFailures,
            lastAbortedLowSpeed = prev?.lastAbortedLowSpeed ?: false,
        )
        return pruneStats(map.values)
    }

    fun rankProxies(
        builtInProxies: List<String> = GitHubUpdatePolicy.BUILT_IN_PROXIES,
        extraProxies: List<String> = emptyList(),
        stats: Collection<ProxySpeedStat> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
        preferredTieBreaker: String? = null,
    ): List<String> {
        val candidates = LinkedHashSet<String>()
        (extraProxies + builtInProxies)
            .mapNotNull(GitHubUpdatePolicy::normalizeSafeProxyPrefix)
            .forEach { candidates.add(it) }
        if (candidates.isEmpty()) return emptyList()

        val statMap = indexByNormalizedPrefix(stats, nowMs)
        val defaultIndex = candidates.withIndex().associate { it.value to it.index }
        val normalizedTieBreaker = preferredTieBreaker?.let(GitHubUpdatePolicy::normalizeSafeProxyPrefix)

        fun effectiveSpeed(stat: ProxySpeedStat): Long {
            val base = stat.ewmaSpeedBps.coerceAtLeast(0L)
            val ageMs = (nowMs - stat.lastMeasuredAt).coerceAtLeast(0L)
            return if (ageMs > GitHubUpdatePolicy.PROXY_STAT_STALE_MS) {
                (base * STALE_DECAY_FACTOR).toLong()
            } else {
                base
            }
        }

        val fast = mutableListOf<String>()
        val untried = mutableListOf<String>()
        val slow = mutableListOf<String>()
        val failing = mutableListOf<String>()

        for (prefix in candidates) {
            val stat = statMap[prefix]
            if (stat == null) {
                untried.add(prefix)
                continue
            }
            val effSpeed = effectiveSpeed(stat)
            when {
                stat.consecutiveFailures > 0 -> failing.add(prefix)
                !stat.lastAbortedLowSpeed && effSpeed >= GitHubUpdatePolicy.MIN_ACCEPTABLE_SPEED_BPS -> fast.add(prefix)
                stat.lastAbortedLowSpeed || effSpeed > 0L -> slow.add(prefix)
                else -> untried.add(prefix)
            }
        }

        fast.sortWith(
            compareByDescending<String> { effectiveSpeed(statMap.getValue(it)) }
                .thenBy { if (it == normalizedTieBreaker) 0 else 1 }
                .thenBy { defaultIndex[it] ?: Int.MAX_VALUE },
        )
        untried.sortWith(
            compareBy<String> { if (it == normalizedTieBreaker) 0 else 1 }
                .thenBy { defaultIndex[it] ?: Int.MAX_VALUE },
        )
        slow.sortWith(
            compareByDescending<String> { effectiveSpeed(statMap.getValue(it)) }
                .thenBy { if (it == normalizedTieBreaker) 0 else 1 }
                .thenBy { defaultIndex[it] ?: Int.MAX_VALUE },
        )
        failing.sortWith(
            compareBy<String> { statMap.getValue(it).consecutiveFailures }
                .thenBy { statMap.getValue(it).lastMeasuredAt }
                .thenBy { defaultIndex[it] ?: Int.MAX_VALUE },
        )

        return fast + untried + slow + failing
    }

    private fun pruneStats(values: Collection<ProxySpeedStat>): List<ProxySpeedStat> =
        values.sortedByDescending { it.lastMeasuredAt }
            .take(GitHubUpdatePolicy.MAX_TRACKED_PROXY_STATS)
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
 * 持续低速判定器（纯 JVM 可单测）：
 * 仅在预热结束后、滑动窗口速率「连续」低于最低阈值达到指定时长（默认 3 秒 < 100 KB/s）才触发切线；
 * 一旦期间速率恢复至达标线以上，立即清零低速计时，防止短时网络抖动误中断下载。
 */
class SustainedLowSpeedTracker(
    private val warmupMs: Long = GitHubUpdatePolicy.SPEED_WARMUP_MS,
    private val sustainedMs: Long = GitHubUpdatePolicy.SUSTAINED_LOW_SPEED_MS,
    private val minSpeedBps: Long = GitHubUpdatePolicy.MIN_ACCEPTABLE_SPEED_BPS,
    private val maxSampleGapMs: Long = 1_500L,
) {
    private var lowSpeedSinceMs: Long? = null
    private var lastSampleAtMs: Long? = null

    fun reset() {
        lowSpeedSinceMs = null
        lastSampleAtMs = null
    }

    fun onSample(
        elapsedSinceStreamStartMs: Long,
        windowSpeedBps: Long?,
        nowMs: Long,
    ): Boolean {
        val prevSample = lastSampleAtMs
        lastSampleAtMs = nowMs
        if (prevSample != null && (nowMs < prevSample || nowMs - prevSample > maxSampleGapMs)) {
            lowSpeedSinceMs = null
        }
        if (elapsedSinceStreamStartMs < warmupMs || windowSpeedBps == null) {
            lowSpeedSinceMs = null
            return false
        }
        if (windowSpeedBps >= minSpeedBps) {
            lowSpeedSinceMs = null
            return false
        }
        val since = lowSpeedSinceMs
        if (since == null) {
            lowSpeedSinceMs = nowMs
            return false
        }
        return (nowMs - since) >= sustainedMs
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
    private sealed interface ManifestParseStatus {
        data class Accepted(val manifest: AppReleaseManifest) : ManifestParseStatus
        data class VerifiedBelowFloor(val manifest: AppReleaseManifest) : ManifestParseStatus
        data object SignatureMismatch : ManifestParseStatus
        data object Invalid : ManifestParseStatus
    }

    private class ProbeDiagnostics {
        private val lock = Any()
        private var bestBelowFloor: GitHubProbeResult? = null
        private var sawSignatureMismatch: Boolean = false
        private var routesTried: Int = 0
        private var timeouts: Int = 0
        private var dnsErrors: Int = 0
        private var tlsErrors: Int = 0
        private val httpCodes = LinkedHashMap<Int, Int>()
        private var invalidPayloads: Int = 0
        private var otherIoErrors: Int = 0

        fun recordAttempt() {
            synchronized(lock) { routesTried++ }
        }

        fun recordFetchFailure(t: Throwable) {
            synchronized(lock) {
                when (t) {
                    is GitHubHttpStatusException -> httpCodes[t.code] = (httpCodes[t.code] ?: 0) + 1
                    is SocketTimeoutException, is InterruptedIOException -> timeouts++
                    is UnknownHostException -> dnsErrors++
                    is SSLException -> tlsErrors++
                    else -> otherIoErrors++
                }
            }
        }

        fun recordNullResponse() {
            synchronized(lock) { invalidPayloads++ }
        }

        fun recordInvalidPayload() {
            synchronized(lock) { invalidPayloads++ }
        }

        fun recordBelowFloor(result: GitHubProbeResult) {
            synchronized(lock) {
                val prev = bestBelowFloor
                if (prev == null || result.manifest.versionCode > prev.manifest.versionCode) {
                    bestBelowFloor = result
                }
            }
        }

        fun recordSignatureMismatch() {
            synchronized(lock) {
                sawSignatureMismatch = true
            }
        }

        private fun formatSummaryLocked(): String {
            if (routesTried <= 0) return ""
            val parts = mutableListOf<String>()
            if (timeouts > 0) parts.add("超时×$timeouts")
            if (dnsErrors > 0) parts.add("DNS失败×$dnsErrors")
            if (tlsErrors > 0) parts.add("TLS异常×$tlsErrors")
            if (httpCodes.isNotEmpty()) {
                val topHttp = httpCodes.entries
                    .sortedByDescending { it.value }
                    .take(2)
                    .joinToString("/") { (code, cnt) -> if (cnt > 1) "${code}×$cnt" else "$code" }
                parts.add("HTTP $topHttp")
            }
            if (invalidPayloads > 0) parts.add("非清单响应×$invalidPayloads")
            if (otherIoErrors > 0) parts.add("连接失败×$otherIoErrors")
            return if (parts.isEmpty()) {
                "已测 ${routesTried} 线路"
            } else {
                "已测 ${routesTried} 线路：${parts.joinToString("、")}"
            }
        }

        fun fallbackOutcome(discoveredProxies: List<String>): GitHubProbeOutcome {
            synchronized(lock) {
                val below = bestBelowFloor
                if (below != null) {
                    return GitHubProbeOutcome.VerifiedBelowFloor(
                        if (discoveredProxies.isNotEmpty() && below.discoveredProxies.isEmpty()) {
                            below.copy(discoveredProxies = discoveredProxies)
                        } else {
                            below
                        },
                    )
                }
                return if (sawSignatureMismatch) {
                    GitHubProbeOutcome.SignatureMismatch
                } else {
                    GitHubProbeOutcome.Unreachable(formatSummaryLocked())
                }
            }
        }
    }

    suspend fun probeManifest(
        cachedProxy: String?,
        minAllowedVersionCode: Int = 1,
        onProxySelected: (String) -> Unit = {},
    ): GitHubProbeResult? = (probeManifestDetailed(
        cachedProxy = cachedProxy,
        minAllowedVersionCode = minAllowedVersionCode,
        onProxySelected = onProxySelected,
    ) as? GitHubProbeOutcome.Found)?.result

    suspend fun probeManifestDetailed(
        cachedProxy: String?,
        minAllowedVersionCode: Int = 1,
        onProxySelected: (String) -> Unit = {},
    ): GitHubProbeOutcome {
        if (!GitHubUpdatePolicy.isValidRepoSlug(repo)) return GitHubProbeOutcome.Unreachable()
        val targetManifestUrl = GitHubUpdatePolicy.manifestUrl(repo)
        val triedProxies = LinkedHashSet<String>()
        val diagnostics = ProbeDiagnostics()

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
                diagnostics = diagnostics,
            )?.let { manifest ->
                return GitHubProbeOutcome.Found(GitHubProbeResult(manifest = manifest, route = cachedRoute))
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
            diagnostics = diagnostics,
        )?.let { hit ->
            val proxy = hit.route as GitHubRoute.Proxy
            onProxySelected(proxy.prefix)
            return GitHubProbeOutcome.Found(hit)
        }

        // 3. 从 jsDelivr CDN 动态拉取最新镜像表（排除已试过的）并二次竞速
        val remoteProxies = fetchRemoteMirrorProxies(excludeProxies = triedProxies)
        if (remoteProxies.isNotEmpty()) {
            raceProxies(
                proxyPrefixes = remoteProxies,
                targetManifestUrl = targetManifestUrl,
                timeoutMs = GitHubUpdatePolicy.PROXY_RACE_TIMEOUT_MS,
                minAllowedVersionCode = minAllowedVersionCode,
                diagnostics = diagnostics,
            )?.let { hit ->
                val proxy = hit.route as GitHubRoute.Proxy
                onProxySelected(proxy.prefix)
                return GitHubProbeOutcome.Found(hit.copy(discoveredProxies = remoteProxies))
            }
        }

        // 4. 最终兜底：全部 Proxy 均不可达或未命中更高版本时回退 GitHub 直连
        tryFetchManifest(
            route = GitHubRoute.Direct,
            targetManifestUrl = targetManifestUrl,
            timeoutMs = GitHubUpdatePolicy.DIRECT_TIMEOUT_MS,
            minAllowedVersionCode = minAllowedVersionCode,
            diagnostics = diagnostics,
        )?.let { manifest ->
            return GitHubProbeOutcome.Found(GitHubProbeResult(manifest = manifest, route = GitHubRoute.Direct))
        }

        return diagnostics.fallbackOutcome(remoteProxies)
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
        diagnostics: ProbeDiagnostics,
    ): AppReleaseManifest? {
        diagnostics.recordAttempt()
        val raw = try {
            fetchText(route.buildUrl(targetManifestUrl), timeoutMs)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            diagnostics.recordFetchFailure(t)
            return null
        }
        if (raw == null) {
            diagnostics.recordNullResponse()
            return null
        }
        return when (val status = parseManifestOutcome(raw, minAllowedVersionCode)) {
            is ManifestParseStatus.Accepted -> status.manifest
            is ManifestParseStatus.VerifiedBelowFloor -> {
                diagnostics.recordBelowFloor(GitHubProbeResult(manifest = status.manifest, route = route))
                null
            }
            ManifestParseStatus.SignatureMismatch -> {
                diagnostics.recordSignatureMismatch()
                null
            }
            ManifestParseStatus.Invalid -> {
                diagnostics.recordInvalidPayload()
                null
            }
        }
    }

    private fun parseManifestOutcome(raw: String, minAllowedVersionCode: Int): ManifestParseStatus {
        if (raw.length > GitHubUpdatePolicy.MAX_MANIFEST_BYTES) return ManifestParseStatus.Invalid
        val decoded = runCatching { json.decodeFromString<AppReleaseManifest>(raw) }.getOrNull()
            ?: return ManifestParseStatus.Invalid
        if (decoded.versionCode <= 0 || decoded.versionName.isBlank()) return ManifestParseStatus.Invalid
        if (!AppUpdatePolicy.isSafeApkKey(decoded.apkKey) || !AppUpdatePolicy.isValidSha256(decoded.sha256)) {
            return ManifestParseStatus.Invalid
        }
        if (decoded.tagName.isNotBlank() && !GitHubUpdatePolicy.isSafeTagName(decoded.tagName)) {
            return ManifestParseStatus.Invalid
        }
        if (!verifyManifest(decoded)) return ManifestParseStatus.SignatureMismatch
        return if (decoded.versionCode < minAllowedVersionCode) {
            ManifestParseStatus.VerifiedBelowFloor(decoded)
        } else {
            ManifestParseStatus.Accepted(decoded)
        }
    }

    private suspend fun raceProxies(
        proxyPrefixes: List<String>,
        targetManifestUrl: String,
        timeoutMs: Long,
        minAllowedVersionCode: Int,
        diagnostics: ProbeDiagnostics,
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
                        val manifest = tryFetchManifest(
                            route = route,
                            targetManifestUrl = targetManifestUrl,
                            timeoutMs = timeoutMs,
                            minAllowedVersionCode = minAllowedVersionCode,
                            diagnostics = diagnostics,
                        )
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
