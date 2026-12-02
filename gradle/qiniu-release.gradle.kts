import java.io.File
import java.io.FileInputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Properties
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

val qiniuEndpoints = mapOf(
    "cn-east-1" to "https://s3.cn-east-1.qiniucs.com",
    "cn-east-2" to "https://s3.cn-east-2.qiniucs.com",
    "cn-north-1" to "https://s3.cn-north-1.qiniucs.com",
    "cn-south-1" to "https://s3.cn-south-1.qiniucs.com",
    "ap-southeast-1" to "https://s3.ap-southeast-1.qiniucs.com",
    "us-north-1" to "https://s3.us-north-1.qiniucs.com",
)

fun loadLocalProperties(rootDir: File): Properties {
    val props = Properties()
    val f = File(rootDir, "local.properties")
    if (f.exists()) {
        f.inputStream().use { props.load(it) }
    }
    return props
}

fun resolveSetting(
    props: Properties,
    propKeys: List<String>,
    envKey: String,
    gradlePropKey: String = propKeys.first(),
    defaultValue: String = "",
): String {
    val fromGradle = project.findProperty(gradlePropKey)?.toString()?.trim().orEmpty()
    if (fromGradle.isNotEmpty()) return fromGradle
    val fromEnv = System.getenv(envKey)?.trim().orEmpty()
    if (fromEnv.isNotEmpty()) return fromEnv
    for (k in propKeys) {
        val fromLocal = props.getProperty(k)?.trim().orEmpty()
        if (fromLocal.isNotEmpty()) return fromLocal
    }
    return defaultValue
}

fun bytesToHex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

fun sha256HexBytes(bytes: ByteArray): String =
    bytesToHex(MessageDigest.getInstance("SHA-256").digest(bytes))

fun sha256HexFile(file: File): String {
    val md = MessageDigest.getInstance("SHA-256")
    val buf = ByteArray(16 * 1024)
    FileInputStream(file).use { ins ->
        while (true) {
            val n = ins.read(buf)
            if (n <= 0) break
            md.update(buf, 0, n)
        }
    }
    return bytesToHex(md.digest())
}

fun hmacSha256(key: ByteArray, data: String): ByteArray {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(key, "HmacSHA256"))
    return mac.doFinal(data.toByteArray(Charsets.UTF_8))
}

fun awsUriEncode(input: String): String {
    val sb = StringBuilder(input.length)
    for (b in input.toByteArray(Charsets.UTF_8)) {
        val ch = b.toInt() and 0xFF
        val unreserved = (ch in 'A'.code..'Z'.code) ||
            (ch in 'a'.code..'z'.code) ||
            (ch in '0'.code..'9'.code) ||
            ch == '-'.code || ch == '_'.code || ch == '.'.code || ch == '~'.code
        if (unreserved) sb.append(ch.toChar()) else sb.append("%%%02X".format(ch))
    }
    return sb.toString()
}

fun buildS3ObjectUrl(endpoint: String, bucket: String, prefix: String, objectKey: String): String {
    val cleanEp = endpoint.trim().trimEnd('/')
    val cleanBucket = bucket.trim().trim('/')
    val cleanPrefix = prefix.trim().trim('/')
    val cleanKey = objectKey.trim().trimStart('/')
    val segs = buildList {
        add(cleanBucket)
        if (cleanPrefix.isNotEmpty()) add(cleanPrefix)
        if (cleanKey.isNotEmpty()) add(cleanKey)
    }
    return "$cleanEp/${segs.joinToString("/")}"
}

fun percentDecode(input: String): String {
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
        out.write(ch.toString().toByteArray(Charsets.UTF_8))
        i++
    }
    return out.toString(Charsets.UTF_8.name())
}

fun canonicalQueryString(rawQuery: String?): String {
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

fun s3SignedSend(
    client: HttpClient,
    method: String,
    url: String,
    region: String,
    accessKey: String,
    secretKey: String,
    contentType: String? = null,
    payloadSha256Hex: String = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
    bodyPublisher: HttpRequest.BodyPublisher? = null,
): HttpResponse<String> {
    val uri = URI(url)
    val host = if (uri.port > 0 && uri.port != 80 && uri.port != 443) "${uri.host}:${uri.port}" else uri.host
    val nowUtc = ZonedDateTime.now(ZoneOffset.UTC)
    val amzDate = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC).format(nowUtc)
    val dateStamp = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC).format(nowUtc)

    val canonicalUri = (uri.path.orEmpty().ifEmpty { "/" }).split("/").joinToString("/") { awsUriEncode(it) }
    val canonicalQuery = canonicalQueryString(uri.rawQuery)
    val canonicalHeaders = "host:$host\nx-amz-content-sha256:$payloadSha256Hex\nx-amz-date:$amzDate\n"
    val signedHeaders = "host;x-amz-content-sha256;x-amz-date"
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
        sha256HexBytes(canonicalRequest.toByteArray(Charsets.UTF_8)),
    ).joinToString("\n")

    val kDate = hmacSha256("AWS4$secretKey".toByteArray(Charsets.UTF_8), dateStamp)
    val kRegion = hmacSha256(kDate, region)
    val kService = hmacSha256(kRegion, "s3")
    val signingKey = hmacSha256(kService, "aws4_request")
    val signature = bytesToHex(hmacSha256(signingKey, stringToSign))
    val authorization = "AWS4-HMAC-SHA256 Credential=$accessKey/$credentialScope, SignedHeaders=$signedHeaders, Signature=$signature"

    val builder = HttpRequest.newBuilder(uri)
        .timeout(Duration.ofMinutes(3))
        .header("x-amz-content-sha256", payloadSha256Hex)
        .header("x-amz-date", amzDate)
        .header("Authorization", authorization)
    if (!contentType.isNullOrBlank()) {
        builder.header("Content-Type", contentType)
    }
    when (method.uppercase()) {
        "PUT" -> builder.PUT(bodyPublisher ?: HttpRequest.BodyPublishers.noBody())
        "DELETE" -> builder.DELETE()
        else -> builder.GET()
    }
    return client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
}

fun s3Put(
    client: HttpClient,
    url: String,
    region: String,
    accessKey: String,
    secretKey: String,
    contentType: String,
    payloadSha256Hex: String,
    bodyPublisher: HttpRequest.BodyPublisher,
) {
    val resp = s3SignedSend(
        client = client,
        method = "PUT",
        url = url,
        region = region,
        accessKey = accessKey,
        secretKey = secretKey,
        contentType = contentType,
        payloadSha256Hex = payloadSha256Hex,
        bodyPublisher = bodyPublisher,
    )
    if (resp.statusCode() !in 200..299) {
        throw GradleException("七牛云上传失败 (HTTP ${resp.statusCode()}) -> $url\n${resp.body()}")
    }
}

fun pruneOldReleaseApks(
    client: HttpClient,
    endpoint: String,
    bucket: String,
    prefix: String,
    region: String,
    accessKey: String,
    secretKey: String,
    currentApkKey: String,
    keepCount: Int = 2,
): Int {
    val cleanEp = endpoint.trim().trimEnd('/')
    val cleanBucket = bucket.trim().trim('/')
    val cleanPrefix = prefix.trim().trim('/')
    val fullReleasesPrefix = listOf(cleanPrefix, "releases").filter { it.isNotEmpty() }.joinToString("/") + "/"
    val listUrl = "$cleanEp/${awsUriEncode(cleanBucket)}?list-type=2&prefix=${awsUriEncode(fullReleasesPrefix)}"
    val listResp = s3SignedSend(client, "GET", listUrl, region, accessKey, secretKey)
    if (listResp.statusCode() != 200) return 0

    val keyRegex = Regex("<Key>(.*?)</Key>", RegexOption.DOT_MATCHES_ALL)
    val apkVersionRegex = Regex("^releases/baby-growth-v[A-Za-z0-9._-]+-c(\\d+)\\.apk$")
    val apks = keyRegex.findAll(listResp.body()).mapNotNull { m ->
        val fullKey = m.groupValues[1].trim()
        val relKey = if (cleanPrefix.isNotEmpty() && fullKey.startsWith("$cleanPrefix/")) {
            fullKey.removePrefix("$cleanPrefix/")
        } else {
            fullKey
        }
        val code = apkVersionRegex.matchEntire(relKey)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
        relKey to code
    }.sortedByDescending { it.second }.toList()

    val toDelete = apks.drop(keepCount).map { it.first }.filter { it != currentApkKey }
    var deleted = 0
    for (relKey in toDelete) {
        val delUrl = buildS3ObjectUrl(endpoint, bucket, prefix, relKey)
        val delResp = s3SignedSend(client, "DELETE", delUrl, region, accessKey, secretKey)
        if (delResp.statusCode() in 200..299 || delResp.statusCode() == 404) {
            deleted++
        }
    }
    return deleted
}

fun jsonEscape(raw: String): String = buildString(raw.length + 8) {
    for (ch in raw) {
        when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
        }
    }
}

fun verifyApkSignerBeforeUpload(
    apkFile: File,
    expectedSignerSha256: String,
    expectedAppId: String,
    verCode: Int,
    verName: String,
) {
    val normalizedExpected = expectedSignerSha256.trim().replace(":", "").lowercase()
    if (!Regex("^[0-9a-f]{64}$").matches(normalizedExpected)) {
        throw GradleException("[QiniuRelease] 预期签名证书指纹无效 (expectedSignerSha256)，拒绝上传。")
    }
    val localProps = loadLocalProperties(rootProject.projectDir)
    val sdkDir = localProps.getProperty("sdk.dir")
        ?: System.getenv("ANDROID_HOME")
        ?: System.getenv("ANDROID_SDK_ROOT")
        ?: "${System.getProperty("user.home")}/Library/Android/sdk"
    val buildToolsDir = File(sdkDir, "build-tools")
    val latestBuildTools = buildToolsDir.listFiles()
        ?.filter { it.isDirectory }
        ?.sortedBy { it.name }
        ?.lastOrNull()
        ?: throw GradleException("[QiniuRelease] 未找到 Android SDK build-tools（路径：$buildToolsDir），无法执行发版签名与清单强校验，拒绝上传。")

    // 1. 强制通过 apksigner 验证 APK 签名并精确比对签名证书集合（与客户端 AppUpdatePolicy 严格同口径）
    val apksignerBin = File(latestBuildTools, "apksigner")
    if (!apksignerBin.exists() || !apksignerBin.canExecute()) {
        throw GradleException("[QiniuRelease] 未找到可执行的 apksigner（${apksignerBin.absolutePath}），拒绝上传。")
    }
    val apkSignerProc = ProcessBuilder(apksignerBin.absolutePath, "verify", "--print-certs", apkFile.absolutePath)
        .redirectErrorStream(true)
        .start()
    val apkSignerOut = apkSignerProc.inputStream.bufferedReader().readText()
    if (apkSignerProc.waitFor() != 0) {
        throw GradleException("[QiniuRelease] apksigner 校验失败，拒绝上传：\n$apkSignerOut")
    }
    val signerDigests = Regex("(?m)^(?:Signer #\\d+|V\\d+ Signer:?)\\s+certificate SHA-256 digest\\s*:\\s*([0-9a-fA-F:]{64,95})")
        .findAll(apkSignerOut)
        .map { it.groupValues[1].replace(":", "").lowercase() }
        .toSet()
    val expectedSignerSet = setOf(normalizedExpected)
    if (signerDigests != expectedSignerSet) {
        throw GradleException(
            "[QiniuRelease] 签名证书集合与预期不完全一致（apksigner），拒绝上传到家庭 OTA 通道！\n" +
                "预期集合: $expectedSignerSet\n实际集合: $signerDigests\n目标: $expectedAppId v$verName (code=$verCode)"
        )
    }

    // 2. 强制通过 aapt2 dump badging 核对包名与版本号（缺失或解析失败一律 fail-closed 拒绝上传）
    val aapt2Bin = File(latestBuildTools, "aapt2")
    if (!aapt2Bin.exists() || !aapt2Bin.canExecute()) {
        throw GradleException("[QiniuRelease] 未找到可执行的 aapt2（${aapt2Bin.absolutePath}），拒绝上传。")
    }
    val aaptProc = ProcessBuilder(aapt2Bin.absolutePath, "dump", "badging", apkFile.absolutePath)
        .redirectErrorStream(true)
        .start()
    val badging = aaptProc.inputStream.bufferedReader().readText()
    if (aaptProc.waitFor() != 0) {
        throw GradleException("[QiniuRelease] aapt2 解析 APK 清单失败，拒绝上传：\n$badging")
    }
    val actualPkg = Regex("package: name='([^']+)'").find(badging)?.groupValues?.get(1)
    val actualCode = Regex("versionCode='(\\d+)'").find(badging)?.groupValues?.get(1)?.toIntOrNull()
    if (actualPkg != expectedAppId || actualCode != verCode) {
        throw GradleException(
            "[QiniuRelease] APK 清单身份不匹配，拒绝上传！预期=$expectedAppId(code=$verCode)，实际=$actualPkg(code=$actualCode)"
        )
    }
    logger.lifecycle("[QiniuRelease] 发版前校验通过 (apksigner + aapt2)：$expectedAppId v$verName (code=$verCode) | Signers=$signerDigests")
}

fun registerQiniuPublishTask(taskName: String, variantDir: String, apkFileName: String, assembleTaskName: String) {
    tasks.register(taskName) {
        group = "publishing"
        description = "Upload compiled $apkFileName and releases/latest.json to Qiniu Kodo (S3 SigV4)"
        mustRunAfter(assembleTaskName)

        doLast {
            val skip = project.findProperty("skipQiniuUpload")?.toString()?.equals("true", ignoreCase = true) == true
            if (skip) {
                logger.lifecycle("[QiniuRelease] 已跳过上传 (-PskipQiniuUpload=true)")
                return@doLast
            }

            val localProps = loadLocalProperties(rootProject.projectDir)
            val region = resolveSetting(localProps, listOf("qiniu.region", "region"), "QINIU_REGION", defaultValue = "cn-east-1")
            val endpoint = resolveSetting(
                localProps,
                listOf("qiniu.endpoint", "endpoint"),
                "QINIU_ENDPOINT",
                defaultValue = qiniuEndpoints[region] ?: "https://s3.$region.qiniucs.com",
            )
            val bucket = resolveSetting(localProps, listOf("qiniu.bucket", "bucket"), "QINIU_BUCKET")
            val prefix = resolveSetting(localProps, listOf("qiniu.prefix", "prefix"), "QINIU_PREFIX", defaultValue = "baby-growth")
            val accessKey = resolveSetting(localProps, listOf("qiniu.accessKey", "accessKey"), "QINIU_AK")
            val secretKey = resolveSetting(localProps, listOf("qiniu.secretKey", "secretKey"), "QINIU_SK")
            val releaseNotes = resolveSetting(
                localProps,
                listOf("qiniu.releaseNotes", "releaseNotes"),
                "QINIU_RELEASE_NOTES",
                gradlePropKey = "releaseNotes",
                defaultValue = "优化多家人云同步稳定性、疫苗规则与体验细节",
            )

            if (bucket.isEmpty() || accessKey.isEmpty() || secretKey.isEmpty()) {
                logger.lifecycle("[QiniuRelease] 未在 local.properties 配置七牛云 bucket/accessKey/secretKey，跳过自动上传。")
                return@doLast
            }

            val apkFile = layout.buildDirectory.file("outputs/apk/$variantDir/$apkFileName").get().asFile
            if (!apkFile.exists()) {
                throw GradleException("[QiniuRelease] 未找到编译产物：${apkFile.absolutePath}，请先执行 $assembleTaskName")
            }

            val verCode = (project.extra["appVersionCode"] as Int)
            val verName = (project.extra["appVersionName"] as String)
            val expectedAppId = (project.extra["expectedApplicationId"] as? String) ?: "com.family.babygrowth"
            val expectedSignerSha256 = (project.extra["expectedSignerSha256"] as? String).orEmpty()
            verifyApkSignerBeforeUpload(apkFile, expectedSignerSha256, expectedAppId, verCode, verName)

            val apkSha256 = sha256HexFile(apkFile)
            val apkSize = apkFile.length()
            val apkKey = "releases/baby-growth-v$verName-c$verCode.apk"
            val manifestKey = "releases/latest.json"

            val client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(20))
                .build()

            val apkUrl = buildS3ObjectUrl(endpoint, bucket, prefix, apkKey)
            logger.lifecycle("[QiniuRelease] 正在上传 APK (${"%.2f".format(apkSize / 1024.0 / 1024.0)} MB) -> $apkUrl")
            s3Put(
                client = client,
                url = apkUrl,
                region = region,
                accessKey = accessKey,
                secretKey = secretKey,
                contentType = "application/vnd.android.package-archive",
                payloadSha256Hex = apkSha256,
                bodyPublisher = HttpRequest.BodyPublishers.ofFile(apkFile.toPath()),
            )

            val publishedAt = System.currentTimeMillis()
            val manifestJson = """
                {
                  "versionCode": $verCode,
                  "versionName": "${jsonEscape(verName)}",
                  "apkKey": "${jsonEscape(apkKey)}",
                  "sha256": "$apkSha256",
                  "sizeBytes": $apkSize,
                  "releaseNotes": "${jsonEscape(releaseNotes)}",
                  "publishedAt": $publishedAt
                }
            """.trimIndent()
            val manifestBytes = manifestJson.toByteArray(Charsets.UTF_8)
            val manifestUrl = buildS3ObjectUrl(endpoint, bucket, prefix, manifestKey)

            logger.lifecycle("[QiniuRelease] 正在更新版本清单 -> $manifestUrl")
            s3Put(
                client = client,
                url = manifestUrl,
                region = region,
                accessKey = accessKey,
                secretKey = secretKey,
                contentType = "application/json; charset=utf-8",
                payloadSha256Hex = sha256HexBytes(manifestBytes),
                bodyPublisher = HttpRequest.BodyPublishers.ofByteArray(manifestBytes),
            )

            logger.lifecycle("[QiniuRelease] 发版成功！v$verName (code=$verCode) | SHA-256=$apkSha256")
            runCatching {
                val pruned = pruneOldReleaseApks(
                    client = client,
                    endpoint = endpoint,
                    bucket = bucket,
                    prefix = prefix,
                    region = region,
                    accessKey = accessKey,
                    secretKey = secretKey,
                    currentApkKey = apkKey,
                    keepCount = 2,
                )
                if (pruned > 0) {
                    logger.lifecycle("[QiniuRelease] 已自动清理 $pruned 个历史旧版 APK（仅保留最新 2 版）")
                }
            }.onFailure { err ->
                logger.warn("[QiniuRelease] 清理旧版 APK 跳过：${err.message}")
            }
        }
    }
}

registerQiniuPublishTask(
    taskName = "publishDebugApkToQiniu",
    variantDir = "debug",
    apkFileName = "app-debug.apk",
    assembleTaskName = "assembleDebug",
)
registerQiniuPublishTask(
    taskName = "publishReleaseApkToQiniu",
    variantDir = "release",
    apkFileName = "app-release.apk",
    assembleTaskName = "assembleRelease",
)

val publishRequested = project.findProperty("publishQiniu")?.toString()?.equals("true", ignoreCase = true) == true
val skipUpload = project.findProperty("skipQiniuUpload")?.toString()?.equals("true", ignoreCase = true) == true

// 默认本地调试 assembleDebug 不再静默覆盖线上 OTA 清单；
// 正式发版请显式传入 -PpublishQiniu=true 或直接调用 publishDebugApkToQiniu / publishReleaseApkToQiniu。
if (publishRequested && !skipUpload) {
    tasks.matching { it.name == "assembleDebug" }.configureEach {
        finalizedBy("publishDebugApkToQiniu")
    }
    tasks.matching { it.name == "assembleRelease" }.configureEach {
        finalizedBy("publishReleaseApkToQiniu")
    }
}
