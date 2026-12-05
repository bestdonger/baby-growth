package com.family.babygrowth.data.sync

import java.io.File
import java.io.FileInputStream
import java.net.URI
import java.security.MessageDigest
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class QiniuRegion(
    val id: String,
    val label: String,
    val endpoint: String,
)

data class S3ObjectEntry(
    val key: String,
    val etag: String,
    val lastModified: Instant? = null,
    val size: Long = -1L,
)

data class S3ListPage(
    val entries: List<S3ObjectEntry>,
    val nextContinuationToken: String? = null,
    val isTruncated: Boolean = false,
    val isValidListResult: Boolean = true,
)

object QiniuPresets {
    val REGIONS = listOf(
        QiniuRegion("cn-east-1", "华东-浙江", "https://s3.cn-east-1.qiniucs.com"),
        QiniuRegion("cn-east-2", "华东-浙江2", "https://s3.cn-east-2.qiniucs.com"),
        QiniuRegion("cn-north-1", "华北-河北", "https://s3.cn-north-1.qiniucs.com"),
        QiniuRegion("cn-south-1", "华南-广东", "https://s3.cn-south-1.qiniucs.com"),
        QiniuRegion("ap-southeast-1", "亚太-新加坡", "https://s3.ap-southeast-1.qiniucs.com"),
        QiniuRegion("us-north-1", "北美-洛杉矶", "https://s3.us-north-1.qiniucs.com"),
    )

    fun byId(regionId: String): QiniuRegion =
        REGIONS.firstOrNull { it.id == regionId } ?: REGIONS.first()
}

/**
 * 轻量纯 Kotlin AWS Signature Version 4 签名器（零额外依赖），
 * 原生兼容七牛云 Kodo S3 兼容接口、Cloudflare R2、MinIO、阿里云 OSS 等对象存储。
 */
object S3SigV4 {
    const val EMPTY_PAYLOAD_SHA256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
    private val amzDateFmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
    private val dateStampFmt = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC)

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(8192)
        FileInputStream(file).use { ins ->
            while (true) {
                val n = ins.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().toHex()
    }

    /** 构造 Path-Style S3 对象 URL：https://<endpoint>/<bucket>/<prefix>/<objectKey>（逐段安全编码） */
    fun buildObjectUrl(endpoint: String, bucket: String, prefix: String, objectKey: String = ""): String {
        val cleanEp = endpoint.trim().trimEnd('/')
        val cleanBucket = bucket.trim().trim('/')
        val cleanPrefix = prefix.trim().trim('/')
        val cleanKey = objectKey.trim().trimStart('/')
        val segments = buildList {
            if (cleanBucket.isNotEmpty()) add(awsUriEncode(cleanBucket))
            if (cleanPrefix.isNotEmpty() && cleanKey.isNotEmpty()) {
                cleanPrefix.split('/').filter { it.isNotEmpty() }.forEach { add(awsUriEncode(it)) }
            }
            if (cleanKey.isNotEmpty()) {
                cleanKey.split('/').filter { it.isNotEmpty() }.forEach { add(awsUriEncode(it)) }
            }
        }
        return "$cleanEp/${segments.joinToString("/")}"
    }

    /** 构造 S3 ListObjectsV2 请求 URL（支持可选分页 continuationToken） */
    fun buildListObjectsV2Url(
        endpoint: String,
        bucket: String,
        prefix: String,
        subPrefix: String,
        continuationToken: String? = null,
    ): String {
        val cleanEp = endpoint.trim().trimEnd('/')
        val cleanBucket = bucket.trim().trim('/')
        val fullPrefix = listOf(prefix.trim().trim('/'), subPrefix.trim().trim('/'))
            .filter { it.isNotEmpty() }
            .joinToString("/")
            .let { if (it.isNotEmpty()) "$it/" else "" }
        val base = "$cleanEp/${awsUriEncode(cleanBucket)}"
        val params = buildList {
            add("list-type=2")
            if (fullPrefix.isNotEmpty()) add("prefix=${awsUriEncode(fullPrefix)}")
            if (!continuationToken.isNullOrBlank()) {
                add("continuation-token=${awsUriEncode(continuationToken)}")
            }
        }
        return "$base?${params.joinToString("&")}"
    }

    private fun unescapeXml(raw: String): String = raw
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .trim()

    /** 解析 S3 XML 中的 ISO-8601 UTC 时间戳（支持带/不带小数秒及偏移量），畸形或空白返回 null */
    fun parseIsoInstantOrNull(raw: String?): Instant? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        return runCatching { Instant.parse(text) }
            .recoverCatching { OffsetDateTime.parse(text).toInstant() }
            .getOrNull()
    }

    /** 解析 HTTP Date 响应头（RFC 1123），畸形或缺失返回 null */
    fun parseHttpDateOrNull(header: String?): Instant? {
        val text = header?.trim().orEmpty()
        if (text.isEmpty()) return null
        return runCatching {
            ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
        }.getOrNull()
    }

    /** 解析 S3 ListObjectsV2 XML 响应中的 <Contents>（含 Key、ETag、LastModified）与分页 NextContinuationToken */
    fun parseListObjectsV2(xml: String): S3ListPage {
        val contentsRegex = Regex("<Contents>(.*?)</Contents>", RegexOption.DOT_MATCHES_ALL)
        val keyRegex = Regex("<Key>(.*?)</Key>", RegexOption.DOT_MATCHES_ALL)
        val etagRegex = Regex("<ETag>(.*?)</ETag>", RegexOption.DOT_MATCHES_ALL)
        val lastModifiedRegex = Regex("<LastModified>(.*?)</LastModified>", RegexOption.DOT_MATCHES_ALL)
        val sizeRegex = Regex("<Size>\\s*(\\d+)\\s*</Size>", RegexOption.DOT_MATCHES_ALL)
        val entries = mutableListOf<S3ObjectEntry>()
        val contentMatches = contentsRegex.findAll(xml).toList()
        if (contentMatches.isNotEmpty()) {
            for (m in contentMatches) {
                val block = m.groupValues[1]
                val key = keyRegex.find(block)?.groupValues?.get(1)?.let(::unescapeXml).orEmpty()
                if (key.isEmpty()) continue
                val etag = etagRegex.find(block)?.groupValues?.get(1)?.let(::unescapeXml).orEmpty()
                val lastModified = lastModifiedRegex.find(block)?.groupValues?.get(1)
                    ?.let(::unescapeXml)
                    ?.let(::parseIsoInstantOrNull)
                val size = sizeRegex.find(block)?.groupValues?.get(1)?.toLongOrNull() ?: -1L
                entries.add(S3ObjectEntry(key = key, etag = etag, lastModified = lastModified, size = size))
            }
        } else {
            // 兼容极简测试 XML（不含 <Contents> 包装）
            for (m in keyRegex.findAll(xml)) {
                val key = unescapeXml(m.groupValues[1])
                if (key.isNotEmpty()) entries.add(S3ObjectEntry(key = key, etag = ""))
            }
        }
        val hasListRoot = Regex("<ListBucketResult(?:\\s|>)", RegexOption.IGNORE_CASE).containsMatchIn(xml)
        val truncatedMatch = Regex("<IsTruncated>\\s*(true|false)\\s*</IsTruncated>", RegexOption.IGNORE_CASE).find(xml)
        val isValidListResult = hasListRoot && truncatedMatch != null
        val truncated = truncatedMatch?.groupValues?.get(1)?.equals("true", ignoreCase = true) == true
        val nextToken = if (truncated) {
            Regex("<NextContinuationToken>(.*?)</NextContinuationToken>", RegexOption.DOT_MATCHES_ALL)
                .find(xml)
                ?.groupValues
                ?.get(1)
                ?.let(::unescapeXml)
                ?.takeIf { it.isNotEmpty() }
        } else {
            null
        }
        return S3ListPage(
            entries = entries,
            nextContinuationToken = nextToken,
            isTruncated = truncated,
            isValidListResult = isValidListResult,
        )
    }

    /** 解析 S3 ListObjectsV2 XML 响应中的所有 <Key> 元素（无额外依赖） */
    fun parseListObjectKeys(xml: String): List<String> =
        parseListObjectsV2(xml).entries.map { it.key }

    /** 生成标准 AWS SigV4 请求头（Host, x-amz-content-sha256, x-amz-date, 可选附加头如 x-amz-meta-sha256, Authorization） */
    fun signHeaders(
        method: String,
        url: String,
        region: String,
        accessKey: String,
        secretKey: String,
        payloadSha256Hex: String = EMPTY_PAYLOAD_SHA256,
        nowUtc: ZonedDateTime = ZonedDateTime.now(ZoneOffset.UTC),
        extraSignedHeaders: Map<String, String> = emptyMap(),
    ): Map<String, String> {
        val uri = URI(url)
        val host = if (uri.port > 0 && uri.port != 80 && uri.port != 443) {
            "${uri.host}:${uri.port}"
        } else {
            uri.host
        }
        val amzDate = amzDateFmt.format(nowUtc)
        val dateStamp = dateStampFmt.format(nowUtc)

        // 使用已解码的 uri.path 再统一做单次 AWS SigV4 编码，避免已编码的 %20 被二次编码为 %2520
        val canonicalUri = encodeS3Path(uri.path.orEmpty().ifEmpty { "/" })
        val canonicalQuery = canonicalQueryString(uri.rawQuery)
        val sortedHeaders = sortedMapOf<String, String>()
        sortedHeaders["host"] = host
        sortedHeaders["x-amz-content-sha256"] = payloadSha256Hex
        sortedHeaders["x-amz-date"] = amzDate
        extraSignedHeaders.forEach { (k, v) ->
            val lk = k.trim().lowercase()
            if (lk.isNotEmpty() && lk != "host" && lk != "x-amz-content-sha256" && lk != "x-amz-date" && lk != "authorization") {
                sortedHeaders[lk] = v.trim()
            }
        }
        val canonicalHeaders = buildString {
            sortedHeaders.forEach { (k, v) ->
                append(k).append(':').append(v).append('\n')
            }
        }
        val signedHeaders = sortedHeaders.keys.joinToString(";")
        val canonicalRequest = listOf(
            method.uppercase(),
            canonicalUri,
            canonicalQuery,
            canonicalHeaders,
            signedHeaders,
            payloadSha256Hex,
        ).joinToString("\n")

        val credentialScope = "$dateStamp/$region/s3/aws4_request"
        val stringToSign = listOf(
            "AWS4-HMAC-SHA256",
            amzDate,
            credentialScope,
            sha256Hex(canonicalRequest.toByteArray(Charsets.UTF_8)),
        ).joinToString("\n")

        val signingKey = deriveSigningKey(secretKey, dateStamp, region, "s3")
        val signature = hmacSha256(signingKey, stringToSign).toHex()
        val authorization = "AWS4-HMAC-SHA256 Credential=$accessKey/$credentialScope, SignedHeaders=$signedHeaders, Signature=$signature"

        val out = linkedMapOf(
            "Host" to host,
            "x-amz-content-sha256" to payloadSha256Hex,
            "x-amz-date" to amzDate,
        )
        sortedHeaders.forEach { (k, v) ->
            if (k != "host" && k != "x-amz-content-sha256" && k != "x-amz-date") {
                out[k] = v
            }
        }
        out["Authorization"] = authorization
        return out
    }

    private fun deriveSigningKey(secretKey: String, dateStamp: String, region: String, service: String): ByteArray {
        val kDate = hmacSha256("AWS4$secretKey".toByteArray(Charsets.UTF_8), dateStamp)
        val kRegion = hmacSha256(kDate, region)
        val kService = hmacSha256(kRegion, service)
        return hmacSha256(kService, "aws4_request")
    }

    private fun hmacSha256(key: ByteArray, data: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data.toByteArray(Charsets.UTF_8))
    }

    private fun encodeS3Path(rawPath: String): String =
        rawPath.split("/").joinToString("/") { seg -> awsUriEncode(seg) }

    private fun canonicalQueryString(rawQuery: String?): String {
        if (rawQuery.isNullOrEmpty()) return ""
        return rawQuery.split("&")
            .filter { it.isNotEmpty() }
            .map { pair ->
                val idx = pair.indexOf('=')
                if (idx < 0) awsUriEncode(percentDecode(pair)) to ""
                else awsUriEncode(percentDecode(pair.substring(0, idx))) to awsUriEncode(percentDecode(pair.substring(idx + 1)))
            }
            .sortedWith(compareBy({ it.first }, { it.second }))
            .joinToString("&") { "${it.first}=${it.second}" }
    }

    private fun percentDecode(input: String): String {
        if (!input.contains('%')) return input
        val out = java.io.ByteArrayOutputStream(input.length)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '%' && i + 2 < input.length) {
                val hi = Character.digit(input[i + 1], 16)
                val lo = Character.digit(input[i + 2], 16)
                if (hi >= 0 && lo >= 0) {
                    out.write((hi shl 4) or lo)
                    i += 3
                    continue
                }
            }
            val bytes = ch.toString().toByteArray(Charsets.UTF_8)
            out.write(bytes)
            i++
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun awsUriEncode(input: String): String {
        val sb = StringBuilder(input.length)
        for (b in input.toByteArray(Charsets.UTF_8)) {
            val ch = b.toInt() and 0xFF
            val isUnreserved = (ch in 'A'.code..'Z'.code) ||
                (ch in 'a'.code..'z'.code) ||
                (ch in '0'.code..'9'.code) ||
                ch == '-'.code || ch == '_'.code || ch == '.'.code || ch == '~'.code
            if (isUnreserved) sb.append(ch.toChar())
            else sb.append("%%%02X".format(ch))
        }
        return sb.toString()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
