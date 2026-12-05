package com.family.babygrowth.data.sync

import androidx.core.content.edit

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.family.babygrowth.BabyApp
import com.family.babygrowth.data.PhotoStore
import com.family.babygrowth.data.backup.BackupCodec
import com.family.babygrowth.data.backup.BackupManager
import com.family.babygrowth.data.backup.BackupPayload
import com.family.babygrowth.data.backup.StagedRestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.URI
import java.security.KeyStore
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class SyncProvider(val label: String) {
    QINIU_S3("七牛云 Kodo"),
    WEBDAV("WebDAV"),
    CUSTOM_S3("其他 S3"),
}

@Serializable
data class WebDavSyncMeta(
    val version: Int = 3,
    val format: String = FORMAT_ZIP,
    val updatedAt: Long,
    val deviceId: String,
    val summary: String = "",
    val zipFile: String = "baby-growth-sync.zip",
    val previousZipFile: String? = null,
    val stateFile: String? = null,
    val previousStateFile: String? = null,
) {
    val isSplit: Boolean get() = format == FORMAT_SPLIT && !stateFile.isNullOrBlank()
    val revisionKey: String get() = if (isSplit) stateFile.orEmpty() else zipFile

    companion object {
        const val FORMAT_ZIP = "zip"
        const val FORMAT_SPLIT = "split-v1"
    }
}

data class WebDavConfig(
    val provider: SyncProvider = SyncProvider.QINIU_S3,
    val serverUrl: String = "",
    val username: String = "",   // WebDAV: 账号; S3/七牛云: AccessKey (AK)
    val password: String = "",   // WebDAV: 应用密码; S3/七牛云: SecretKey (SK)
    val s3Region: String = QiniuPresets.REGIONS.first().id,
    val s3Bucket: String = "",
    val s3Prefix: String = "baby-growth",
    val allowLanHttp: Boolean = false,
    val autoSyncEnabled: Boolean = true,
    val syncIntervalMinutes: Int = DEFAULT_INTERVAL_MINUTES,
    val syncOnlyWifi: Boolean = false,
    val lastSyncAt: Long = 0L,
) {
    val effectiveEndpoint: String
        get() = when (provider) {
            SyncProvider.QINIU_S3 -> QiniuPresets.byId(s3Region).endpoint
            SyncProvider.CUSTOM_S3, SyncProvider.WEBDAV -> serverUrl.trim()
        }

    val isConfigured: Boolean
        get() = when (provider) {
            SyncProvider.WEBDAV -> serverUrl.isNotBlank() && username.isNotBlank() && password.isNotBlank()
            SyncProvider.QINIU_S3 -> s3Bucket.isNotBlank() && username.isNotBlank() && password.isNotBlank()
            SyncProvider.CUSTOM_S3 -> serverUrl.isNotBlank() && s3Region.isNotBlank() && s3Bucket.isNotBlank() && username.isNotBlank() && password.isNotBlank()
        }

    fun summaryTarget(): String = when (provider) {
        SyncProvider.QINIU_S3 -> "七牛云(${QiniuPresets.byId(s3Region).label}) / $s3Bucket"
        SyncProvider.CUSTOM_S3 -> "S3 / $s3Bucket"
        SyncProvider.WEBDAV -> serverUrl
    }

    fun targetIdentity(): String = when (provider) {
        SyncProvider.WEBDAV -> "${provider.name}|$effectiveEndpoint|${username.trim()}"
        SyncProvider.QINIU_S3, SyncProvider.CUSTOM_S3 -> "${provider.name}|$effectiveEndpoint|$s3Region|$s3Bucket|$s3Prefix"
    }

    companion object {
        const val DEFAULT_INTERVAL_MINUTES = 30
        val INTERVAL_PRESETS = listOf(5, 10, 15, 30, 60)
    }
}

sealed interface SyncResult {
    data class Success(val message: String, val syncedAt: Long) : SyncResult
    data class Skipped(val reason: String) : SyncResult
    data class Error(val message: String) : SyncResult
}

/** 纯逻辑策略与 URL 校验（方便单元测试） */
object WebDavSyncPolicy {
    fun shouldWarnConflict(
        localDeviceId: String,
        localLastSyncAt: Long,
        remoteMeta: WebDavSyncMeta?,
        forceOverwrite: Boolean,
    ): Boolean {
        if (forceOverwrite || remoteMeta == null) return false
        if (remoteMeta.deviceId == localDeviceId) return false
        return remoteMeta.updatedAt > localLastSyncAt
    }

    fun canSkipDownload(
        remoteZipFile: String,
        lastSyncedRemoteZip: String,
        localFingerprint: String,
        lastSyncedLocalFingerprint: String,
    ): Boolean = remoteZipFile.isNotBlank() &&
        remoteZipFile == lastSyncedRemoteZip &&
        localFingerprint.isNotBlank() &&
        localFingerprint == lastSyncedLocalFingerprint

    /**
     * S3 分离同步的 1 请求短路判定：
     * 仅需 1 次 ListObjectsV2(heads-v2/) 对比所有设备 head 的 ETag；
     * 若无任何远端变更、无本地数据变更、无待补图、无待传新图且无需旧版检查，直接跳过全部 GET/PUT。
     */
    fun canShortCircuitHeadList(
        remoteHeadEtags: Map<String, String>,
        knownHeadEtags: Map<String, String>,
        localFingerprint: String,
        lastSyncedLocalFingerprint: String,
        hasMissingLocalPhotos: Boolean,
        hasUnuploadedLocalPhotos: Boolean,
        needsLegacyCheck: Boolean,
    ): Boolean =
        !needsLegacyCheck &&
            !hasMissingLocalPhotos &&
            !hasUnuploadedLocalPhotos &&
            remoteHeadEtags.isNotEmpty() &&
            remoteHeadEtags.values.all { it.isNotBlank() } &&
            remoteHeadEtags == knownHeadEtags &&
            localFingerprint.isNotBlank() &&
            localFingerprint == lastSyncedLocalFingerprint

    fun normalizeEtag(raw: String?): String = raw.orEmpty().trim().trim('"')

    fun clampIntervalMinutes(minutes: Int): Int = minutes.coerceIn(1, 1440)

    fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.endsWith("/")) trimmed else "$trimmed/"
    }

    fun validateUrl(raw: String, allowLanHttp: Boolean): Result<String> = runCatching {
        val normalized = normalizeBaseUrl(raw)
        val uri = URI(normalized)
        val scheme = uri.scheme?.lowercase() ?: throw IllegalArgumentException("URL 缺少协议（如 https://）")
        val host = uri.host?.lowercase() ?: throw IllegalArgumentException("URL 缺少主机地址")
        when (scheme) {
            "https" -> normalized
            "http" -> {
                if (!allowLanHttp) {
                    throw IllegalArgumentException("默认仅允许 HTTPS，若为家庭局域网 NAS 请勾选「允许局域网 HTTP」")
                }
                if (!isPrivateOrLocalHost(host)) {
                    throw IllegalArgumentException("安全限制：HTTP 仅允许用于局域网内网地址（192.168.x.x / 10.x.x.x / .local）")
                }
                normalized
            }
            else -> throw IllegalArgumentException("仅支持 HTTPS 或局域网 HTTP 协议")
        }
    }

    /** 校验重定向目标：禁止 HTTPS -> HTTP 协议降级，且对目标地址同样执行传输安全策略 */
    fun validateRedirectTarget(fromUrl: String, location: String, allowLanHttp: Boolean): Result<String> = runCatching {
        val fromUri = URI(fromUrl)
        val resolved = fromUri.resolve(location.trim())
        val fromScheme = fromUri.scheme?.lowercase()
        val toScheme = resolved.scheme?.lowercase() ?: throw IllegalArgumentException("重定向地址缺少协议")
        if (fromScheme == "https" && toScheme != "https") {
            throw IllegalStateException("安全限制：拒绝从 HTTPS 降级重定向到 $toScheme")
        }
        val toHost = resolved.host?.lowercase() ?: throw IllegalArgumentException("重定向地址缺少主机名")
        if (toScheme == "http") {
            if (!allowLanHttp || !isPrivateOrLocalHost(toHost)) {
                throw IllegalStateException("安全限制：拒绝重定向到非局域网 HTTP 地址")
            }
        } else if (toScheme != "https") {
            throw IllegalStateException("安全限制：不支持的重定向协议 $toScheme")
        }
        resolved.toString()
    }

    fun isPrivateOrLocalHost(host: String): Boolean {
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".lan")) return true
        val parts = host.split(".")
        if (parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }) {
            val a = parts[0].toInt()
            val b = parts[1].toInt()
            if (a == 10 || a == 127) return true
            if (a == 192 && b == 168) return true
            if (a == 172 && b in 16..31) return true
        }
        return runCatching {
            val addr = InetAddress.getByName(host)
            addr.isSiteLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress
        }.getOrDefault(false)
    }

    fun isSafeRemoteZipPath(path: String): Boolean =
        Regex("^(revisions/)?[A-Za-z0-9._-]+\\.zip$").matches(path) && !path.contains("..")

    fun isSafeRemoteStatePath(path: String): Boolean =
        Regex("^states/[A-Za-z0-9._-]+\\.json\\.gz$").matches(path) && !path.contains("..")
}

/** 使用 Android Keystore AES-GCM 加密保存同步密码 / SecretKey；加密失败时拒绝降级明文保存 */
private object SecretBox {
    private const val ALIAS = "baby_growth_webdav_aes"
    private const val PROVIDER = "AndroidKeyStore"

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun encryptStrict(plain: String): String {
        if (plain.isEmpty()) return ""
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val enc = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            "enc:" + Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(enc, Base64.NO_WRAP)
        } catch (t: Throwable) {
            throw IllegalStateException("本机安全密钥库加密失败，为保护密钥未保存本次配置，请重启设备后重试", t)
        }
    }

    fun decrypt(stored: String): String {
        if (stored.isEmpty()) return ""
        return runCatching {
            when {
                stored.startsWith("enc:") -> {
                    val p = stored.split(":")
                    val iv = Base64.decode(p[1], Base64.NO_WRAP)
                    val enc = Base64.decode(p[2], Base64.NO_WRAP)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
                    cipher.doFinal(enc).toString(Charsets.UTF_8)
                }
                stored.startsWith("raw:") -> {
                    Base64.decode(stored.removePrefix("raw:"), Base64.NO_WRAP).toString(Charsets.UTF_8)
                }
                else -> stored
            }
        }.getOrDefault("")
    }
}

class WebDavConfigStore(context: Context) {
    private val sp = context.getSharedPreferences("baby_growth_webdav", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val cacheLock = Any()
    private val _configFlow = MutableStateFlow(readFromPrefs())
    val configFlow: StateFlow<WebDavConfig> = _configFlow.asStateFlow()
    private var targetGeneration: Long = sp.getLong(KEY_TARGET_GENERATION, 0L)
    internal var onConfigUpdated: ((WebDavConfig, SyncTargetToken) -> Unit)? = null

    val deviceId: String
        get() = sp.getString(KEY_DEVICE_ID, null) ?: UUID.randomUUID().toString().also {
            sp.edit { putString(KEY_DEVICE_ID, it) }
        }

    fun load(): WebDavConfig = _configFlow.value

    fun currentTargetToken(): SyncTargetToken = synchronized(cacheLock) {
        SyncTargetToken(_configFlow.value.targetIdentity(), targetGeneration)
    }

    fun isCurrentToken(token: SyncTargetToken): Boolean = synchronized(cacheLock) {
        _configFlow.value.targetIdentity() == token.targetId && targetGeneration == token.generation
    }

    fun lastVerifiedSyncAt(): Long = synchronized(cacheLock) { sp.getLong(KEY_VERIFIED_SYNC_AT, 0L) }

    fun lastVerifiedFingerprint(): String = synchronized(cacheLock) { sp.getString(KEY_VERIFIED_FINGERPRINT, "") ?: "" }

    fun recordVerifiedCheckpoint(
        expectedToken: SyncTargetToken,
        verifiedAt: Long,
        verifiedFingerprint: String,
    ): Boolean = synchronized(cacheLock) {
        if (!isCurrentToken(expectedToken)) return false
        sp.edit {
            putLong(KEY_VERIFIED_SYNC_AT, verifiedAt)
            putString(KEY_VERIFIED_FINGERPRINT, verifiedFingerprint)
        }
        true
    }

    fun lastSyncedRemoteZip(): String = synchronized(cacheLock) { sp.getString(KEY_LAST_SYNCED_ZIP, "") ?: "" }

    fun lastSyncedLocalFingerprint(): String = synchronized(cacheLock) { sp.getString(KEY_LAST_SYNCED_SIG, "") ?: "" }

    fun processedRemoteZips(): Set<String> = synchronized(cacheLock) {
        sp.getStringSet(KEY_PROCESSED_ZIPS, emptySet())?.toSet() ?: emptySet()
    }

    fun uploadedPhotos(): Set<String> = synchronized(cacheLock) {
        sp.getStringSet(KEY_UPLOADED_PHOTOS, emptySet())?.toSet() ?: emptySet()
    }

    /** 所有同步缓存写入均绑定 SyncTargetToken（含 targetIdentity 与切换代数），防止 A→B→A 在途同步污染新目标缓存 */
    fun markPhotosUploaded(expectedToken: SyncTargetToken, paths: Collection<String>) {
        if (paths.isEmpty()) return
        synchronized(cacheLock) {
            if (!isCurrentToken(expectedToken)) return
            val merged = (sp.getStringSet(KEY_UPLOADED_PHOTOS, emptySet()) ?: emptySet())
                .toMutableSet()
                .apply { addAll(paths.filter { it.isNotBlank() }) }
            sp.edit { putStringSet(KEY_UPLOADED_PHOTOS, merged) }
        }
    }

    fun unmarkPhotosUploaded(expectedToken: SyncTargetToken, paths: Collection<String>) {
        if (paths.isEmpty()) return
        synchronized(cacheLock) {
            if (!isCurrentToken(expectedToken)) return
            val remaining = (sp.getStringSet(KEY_UPLOADED_PHOTOS, emptySet()) ?: emptySet())
                .toMutableSet()
                .apply { removeAll(paths.toSet()) }
            sp.edit { putStringSet(KEY_UPLOADED_PHOTOS, remaining) }
        }
    }

    fun isPhotosSeededFromRemote(): Boolean = synchronized(cacheLock) { sp.getBoolean(KEY_PHOTOS_SEEDED, false) }

    fun setPhotosSeededFromRemote(expectedToken: SyncTargetToken, seeded: Boolean) {
        synchronized(cacheLock) {
            if (!isCurrentToken(expectedToken)) return
            sp.edit { putBoolean(KEY_PHOTOS_SEEDED, seeded) }
        }
    }

    /** 离线备份恢复后强制重新 PUT 引用照片，防止云端旧 key 已被回收或正在 GC */
    fun shouldForceReuploadPhotos(): Boolean = synchronized(cacheLock) {
        sp.getBoolean(KEY_FORCE_REUPLOAD_PHOTOS, false)
    }

    fun clearForceReuploadPhotos(expectedToken: SyncTargetToken) {
        synchronized(cacheLock) {
            if (!isCurrentToken(expectedToken)) return
            sp.edit { putBoolean(KEY_FORCE_REUPLOAD_PHOTOS, false) }
        }
    }

    fun knownHeadEtags(): Map<String, String> = synchronized(cacheLock) {
        val raw = sp.getString(KEY_KNOWN_HEAD_ETAGS, "") ?: ""
        if (raw.isBlank()) emptyMap()
        else runCatching { json.decodeFromString<Map<String, String>>(raw) }.getOrDefault(emptyMap())
    }

    fun saveKnownHeadEtags(expectedToken: SyncTargetToken, etags: Map<String, String>) {
        synchronized(cacheLock) {
            if (!isCurrentToken(expectedToken)) return
            sp.edit { putString(KEY_KNOWN_HEAD_ETAGS, json.encodeToString(etags)) }
        }
    }

    fun lastOwnStateFile(): String = synchronized(cacheLock) { sp.getString(KEY_LAST_OWN_STATE, "") ?: "" }

    fun lastOwnPreviousStateFile(): String = synchronized(cacheLock) { sp.getString(KEY_LAST_OWN_PREV_STATE, "") ?: "" }

    fun saveOwnStateChain(expectedToken: SyncTargetToken, currentStateFile: String, previousStateFile: String?) {
        synchronized(cacheLock) {
            if (!isCurrentToken(expectedToken)) return
            sp.edit {
                putString(KEY_LAST_OWN_STATE, currentStateFile)
                putString(KEY_LAST_OWN_PREV_STATE, previousStateFile.orEmpty())
            }
        }
    }

    fun lastSyncedV51HeadsDigest(): String = synchronized(cacheLock) {
        sp.getString(KEY_LAST_V51_HEADS_DIGEST, "") ?: ""
    }

    fun saveLastSyncedV51HeadsDigest(expectedToken: SyncTargetToken, digest: String) {
        synchronized(cacheLock) {
            if (!isCurrentToken(expectedToken)) return
            sp.edit { putString(KEY_LAST_V51_HEADS_DIGEST, digest) }
        }
    }

    fun lastLegacyCheckDay(): Long = synchronized(cacheLock) { sp.getLong(KEY_LAST_LEGACY_CHECK_DAY, 0L) }

    fun setLastLegacyCheckDay(expectedToken: SyncTargetToken, epochDay: Long) {
        synchronized(cacheLock) {
            if (!isCurrentToken(expectedToken)) return
            sp.edit { putLong(KEY_LAST_LEGACY_CHECK_DAY, epochDay) }
        }
    }

    fun lastPhotoGcDay(): Long = synchronized(cacheLock) { sp.getLong(KEY_LAST_PHOTO_GC_DAY, 0L) }

    fun setLastPhotoGcDay(expectedToken: SyncTargetToken, epochDay: Long) {
        synchronized(cacheLock) {
            if (!isCurrentToken(expectedToken)) return
            sp.edit { putLong(KEY_LAST_PHOTO_GC_DAY, epochDay) }
        }
    }

    private fun readFromPrefs(): WebDavConfig {
        val defaultProv = if (sp.contains(KEY_URL) && !sp.contains(KEY_PROVIDER)) SyncProvider.WEBDAV else SyncProvider.QINIU_S3
        val prov = runCatching {
            SyncProvider.valueOf(sp.getString(KEY_PROVIDER, defaultProv.name) ?: defaultProv.name)
        }.getOrDefault(defaultProv)
        return WebDavConfig(
            provider = prov,
            serverUrl = sp.getString(KEY_URL, "") ?: "",
            username = sp.getString(KEY_USER, "") ?: "",
            password = SecretBox.decrypt(sp.getString(KEY_PASS, "") ?: ""),
            s3Region = sp.getString(KEY_S3_REGION, QiniuPresets.REGIONS.first().id) ?: QiniuPresets.REGIONS.first().id,
            s3Bucket = sp.getString(KEY_S3_BUCKET, "") ?: "",
            s3Prefix = sp.getString(KEY_S3_PREFIX, "baby-growth") ?: "baby-growth",
            allowLanHttp = sp.getBoolean(KEY_ALLOW_HTTP, false),
            autoSyncEnabled = sp.getBoolean(KEY_AUTO_SYNC, true),
            syncIntervalMinutes = WebDavSyncPolicy.clampIntervalMinutes(
                sp.getInt(KEY_SYNC_INTERVAL, WebDavConfig.DEFAULT_INTERVAL_MINUTES)
            ),
            syncOnlyWifi = sp.getBoolean(KEY_ONLY_WIFI, false),
            lastSyncAt = sp.getLong(KEY_LAST_SYNC, 0L),
        )
    }

    /** 严格使用 Keystore 加密保存；加密失败时返回 failure 且不覆盖原有凭据 */
    fun save(config: WebDavConfig): Result<Unit> = runCatching {
        val sanitized = config.copy(
            serverUrl = config.serverUrl.trim(),
            username = config.username.trim(),
            s3Region = config.s3Region.trim(),
            s3Bucket = config.s3Bucket.trim(),
            s3Prefix = config.s3Prefix.trim().trim('/'),
            syncIntervalMinutes = WebDavSyncPolicy.clampIntervalMinutes(config.syncIntervalMinutes),
        )
        val encryptedPass = SecretBox.encryptStrict(sanitized.password)

        val (savedConfig, token) = synchronized(cacheLock) {
            val prev = _configFlow.value
            val targetChanged = sanitized.targetIdentity() != prev.targetIdentity()
            val effectiveLastSyncAt = if (targetChanged) 0L else maxOf(sanitized.lastSyncAt, prev.lastSyncAt)
            val finalConfig = sanitized.copy(lastSyncAt = effectiveLastSyncAt)
            if (targetChanged) {
                targetGeneration++
            }
            sp.edit {
                putString(KEY_PROVIDER, finalConfig.provider.name)
                putString(KEY_URL, finalConfig.serverUrl)
                putString(KEY_USER, finalConfig.username)
                putString(KEY_PASS, encryptedPass)
                putString(KEY_S3_REGION, finalConfig.s3Region)
                putString(KEY_S3_BUCKET, finalConfig.s3Bucket)
                putString(KEY_S3_PREFIX, finalConfig.s3Prefix)
                putBoolean(KEY_ALLOW_HTTP, finalConfig.allowLanHttp)
                putBoolean(KEY_AUTO_SYNC, finalConfig.autoSyncEnabled)
                putInt(KEY_SYNC_INTERVAL, finalConfig.syncIntervalMinutes)
                putBoolean(KEY_ONLY_WIFI, finalConfig.syncOnlyWifi)
                putLong(KEY_LAST_SYNC, finalConfig.lastSyncAt)
                putLong(KEY_TARGET_GENERATION, targetGeneration)
                if (targetChanged) {
                    clearSyncCacheEntries(this)
                }
            }
            _configFlow.value = finalConfig
            finalConfig to SyncTargetToken(finalConfig.targetIdentity(), targetGeneration)
        }
        onConfigUpdated?.invoke(savedConfig, token)
    }

    fun recordSyncedState(
        expectedToken: SyncTargetToken,
        remoteZipFile: String,
        localFingerprint: String,
        ts: Long,
        additionalProcessedZips: Collection<String> = emptyList(),
    ) {
        synchronized(cacheLock) {
            if (!isCurrentToken(expectedToken)) return
            val mergedZips = (processedRemoteZips() + additionalProcessedZips + remoteZipFile)
                .filter { it.isNotBlank() }
                .toList()
                .takeLast(80)
                .toSet()
            sp.edit {
                putString(KEY_LAST_SYNCED_ZIP, remoteZipFile)
                putString(KEY_LAST_SYNCED_SIG, localFingerprint)
                putStringSet(KEY_PROCESSED_ZIPS, mergedZips)
                putLong(KEY_LAST_SYNC, ts)
            }
            _configFlow.value = _configFlow.value.copy(lastSyncAt = ts)
        }
    }

    fun clearProcessedCache(forceReuploadPhotos: Boolean = false) {
        val (cfg, token) = synchronized(cacheLock) {
            targetGeneration++
            sp.edit(commit = true) {
                putLong(KEY_TARGET_GENERATION, targetGeneration)
                clearSyncCacheEntries(this, clearPaused = false)
                if (forceReuploadPhotos) {
                    putBoolean(KEY_FORCE_REUPLOAD_PHOTOS, true)
                }
            }
            _configFlow.value to SyncTargetToken(_configFlow.value.targetIdentity(), targetGeneration)
        }
        onConfigUpdated?.invoke(cfg, token)
    }

    /** 仅文字备份恢复后：清空游标/已确认检查点以便重新读远端，但保留正常照片上传缓存且不强制重传 */
    fun invalidateCursorsAfterTextOnlyRestore() {
        val (cfg, token) = synchronized(cacheLock) {
            targetGeneration++
            sp.edit(commit = true) {
                putLong(KEY_TARGET_GENERATION, targetGeneration)
                remove(KEY_LAST_SYNCED_ZIP)
                remove(KEY_LAST_SYNCED_SIG)
                remove(KEY_PROCESSED_ZIPS)
                remove(KEY_KNOWN_HEAD_ETAGS)
                remove(KEY_LAST_OWN_STATE)
                remove(KEY_LAST_OWN_PREV_STATE)
                remove(KEY_LAST_LEGACY_CHECK_DAY)
                remove(KEY_VERIFIED_SYNC_AT)
                remove(KEY_VERIFIED_FINGERPRINT)
                remove(KEY_VERIFIED_MUTATION_GEN)
                remove(KEY_FORCE_REUPLOAD_PHOTOS)
                remove(KEY_LAST_V51_HEADS_DIGEST)
            }
            _configFlow.value to SyncTargetToken(_configFlow.value.targetIdentity(), targetGeneration)
        }
        onConfigUpdated?.invoke(cfg, token)
    }

    fun lastVerifiedMutationGeneration(): Long = sp.getLong(KEY_VERIFIED_MUTATION_GEN, -1L)

    fun recordVerifiedMutationGeneration(expectedToken: SyncTargetToken, gen: Long) {
        if (gen < 0L) return
        synchronized(cacheLock) {
            if (!isCurrentToken(expectedToken)) return
            sp.edit { putLong(KEY_VERIFIED_MUTATION_GEN, gen) }
        }
    }

    private fun clearSyncCacheEntries(
        editor: android.content.SharedPreferences.Editor,
        clearPaused: Boolean = true,
    ) {
        editor
            .remove(KEY_LAST_SYNCED_ZIP)
            .remove(KEY_LAST_SYNCED_SIG)
            .remove(KEY_PROCESSED_ZIPS)
            .remove(KEY_UPLOADED_PHOTOS)
            .remove(KEY_PHOTOS_SEEDED)
            .remove(KEY_FORCE_REUPLOAD_PHOTOS)
            .remove(KEY_KNOWN_HEAD_ETAGS)
            .remove(KEY_LAST_OWN_STATE)
            .remove(KEY_LAST_OWN_PREV_STATE)
            .remove(KEY_LAST_LEGACY_CHECK_DAY)
            .remove(KEY_LAST_PHOTO_GC_DAY)
            .remove(KEY_VERIFIED_SYNC_AT)
            .remove(KEY_VERIFIED_FINGERPRINT)
            .remove(KEY_VERIFIED_MUTATION_GEN)
            .remove(KEY_LAST_V51_HEADS_DIGEST)
        if (clearPaused) {
            editor.remove(KEY_SYNC_PAUSED)
        }
    }

    fun isSyncPaused(): Boolean = synchronized(cacheLock) {
        sp.getBoolean(KEY_SYNC_PAUSED, false)
    }

    fun setSyncPaused(expectedToken: SyncTargetToken, paused: Boolean): Boolean = synchronized(cacheLock) {
        if (!isCurrentToken(expectedToken)) return@synchronized false
        sp.edit(commit = true) {
            if (paused) putBoolean(KEY_SYNC_PAUSED, true) else remove(KEY_SYNC_PAUSED)
        }
        true
    }

    fun updateLastSyncAt(expectedToken: SyncTargetToken, ts: Long) {
        synchronized(cacheLock) {
            if (!isCurrentToken(expectedToken)) return
            sp.edit { putLong(KEY_LAST_SYNC, ts) }
            _configFlow.value = _configFlow.value.copy(lastSyncAt = ts)
        }
    }

    fun clearVerifiedMutationGeneration(expectedToken: SyncTargetToken) {
        synchronized(cacheLock) {
            if (!isCurrentToken(expectedToken)) return
            sp.edit(commit = true) { putLong(KEY_VERIFIED_MUTATION_GEN, -1L) }
        }
    }

    companion object {
        const val JIANGUOYUN_PRESET = "https://dav.jianguoyun.com/dav/BabyGrowth/"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_PROVIDER = "provider"
        private const val KEY_URL = "url"
        private const val KEY_USER = "user"
        private const val KEY_PASS = "pass"
        private const val KEY_S3_REGION = "s3_region"
        private const val KEY_S3_BUCKET = "s3_bucket"
        private const val KEY_S3_PREFIX = "s3_prefix"
        private const val KEY_ALLOW_HTTP = "allow_http"
        private const val KEY_AUTO_SYNC = "auto_sync_enabled"
        private const val KEY_SYNC_INTERVAL = "sync_interval_minutes"
        private const val KEY_ONLY_WIFI = "sync_only_wifi"
        private const val KEY_LAST_SYNC = "last_sync"
        private const val KEY_LAST_SYNCED_ZIP = "last_synced_zip"
        private const val KEY_LAST_SYNCED_SIG = "last_synced_sig"
        private const val KEY_PROCESSED_ZIPS = "processed_remote_zips"
        private const val KEY_UPLOADED_PHOTOS = "uploaded_photos_v2"
        private const val KEY_PHOTOS_SEEDED = "photos_seeded_v2"
        private const val KEY_KNOWN_HEAD_ETAGS = "known_head_etags_v2"
        private const val KEY_LAST_OWN_STATE = "last_own_state_v2"
        private const val KEY_LAST_OWN_PREV_STATE = "last_own_prev_state_v2"
        private const val KEY_LAST_LEGACY_CHECK_DAY = "last_legacy_check_day_v2"
        private const val KEY_LAST_PHOTO_GC_DAY = "last_photo_gc_day_v2"
        private const val KEY_TARGET_GENERATION = "target_generation_v3"
        private const val KEY_VERIFIED_SYNC_AT = "verified_sync_at_v3"
        private const val KEY_VERIFIED_FINGERPRINT = "verified_fingerprint_v3"
        private const val KEY_VERIFIED_MUTATION_GEN = "verified_mutation_gen_v5"
        private const val KEY_FORCE_REUPLOAD_PHOTOS = "force_reupload_photos_v3"
        private const val KEY_LAST_V51_HEADS_DIGEST = "last_v51_heads_digest_v51"
        private const val KEY_SYNC_PAUSED = "sync_paused_v58"
    }
}

private data class RemoteMetaSnapshot(
    val meta: WebDavSyncMeta,
    val etag: String?,
    val headRelKey: String = "",
)

private sealed interface InternalSyncOutcome {
    val result: SyncResult

    data class Verified(
        override val result: SyncResult.Success,
        val verifiedFingerprint: String,
        val verifiedMutationGen: Long = -1L,
    ) : InternalSyncOutcome

    data class Partial(
        override val result: SyncResult.Success,
        val partialMessage: String,
    ) : InternalSyncOutcome

    data class Skipped(
        override val result: SyncResult.Skipped,
    ) : InternalSyncOutcome

    data class Failed(
        override val result: SyncResult.Error,
    ) : InternalSyncOutcome
}

private data class S3ListResult(
    val entries: List<S3ObjectEntry>,
    val complete: Boolean,
    val firstPageServerDate: Instant?,
)

private class TargetChangedCancellationException : CancellationException("云同步目标已切换")
private class UserPausedCancellationException : CancellationException("同步已暂停")

class WebDavSyncManager(
    private val context: Context,
    private val configStore: WebDavConfigStore,
    private val backupManager: BackupManager,
    private val prefs: com.family.babygrowth.data.AppPrefs? = null,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val syncMutex = Mutex()
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlightLock = Any()
    private var inFlight: Triple<Long, SyncTargetToken, Deferred<SyncResult>>? = null
    private val attemptSeq = java.util.concurrent.atomic.AtomicLong(0L)
    // 以下两个字段严格在 inFlightLock 内读写：保证暂停/切目标时原子失效在途尝试并取消全部未关闭请求体
    private var activeSyncAttemptId: Long = 0L
    private val activeSyncCalls = HashSet<Call>()
    private val inTestConnection = ThreadLocal<Boolean>()
    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _verifiedMutationGen = MutableStateFlow(configStore.lastVerifiedMutationGeneration())
    val verifiedMutationGeneration: StateFlow<Long> = _verifiedMutationGen.asStateFlow()

    private val statePhotoRefsCache = java.util.concurrent.ConcurrentHashMap<String, Set<String>>()

    private val _syncStatus = MutableStateFlow(initialSyncStatus())
    val syncStatus: StateFlow<SyncTargetStatus> = _syncStatus.asStateFlow()

    init {
        configStore.onConfigUpdated = { cfg, token ->
            val staleJob: Deferred<SyncResult>?
            synchronized(inFlightLock) {
                val prev = _syncStatus.value
                val remoteTargetChanged = token.targetId != prev.targetId
                val targetChanged = remoteTargetChanged || token.generation != prev.generation
                if (targetChanged) {
                    _verifiedMutationGen.value = configStore.lastVerifiedMutationGeneration()
                    statePhotoRefsCache.clear()
                    if (remoteTargetChanged) {
                        prefs?.setCurrentMemberSyncId(null)
                    }
                }
                val updated = SyncFreshnessPolicy.onConfigSaved(
                    current = prev,
                    newTargetId = token.targetId,
                    newIsConfigured = cfg.isConfigured,
                    nextGeneration = token.generation,
                ).copy(isPaused = cfg.isConfigured && configStore.isSyncPaused())
                _syncStatus.value = updated
                val callsToCancel: List<Call>
                staleJob = if (targetChanged) {
                    activeSyncAttemptId = 0L
                    _isSyncing.value = false
                    callsToCancel = activeSyncCalls.toList()
                    activeSyncCalls.clear()
                    val cur = inFlight
                    inFlight = null
                    cur?.third
                } else {
                    callsToCancel = emptyList()
                    null
                }
                callsToCancel
            }.forEach { it.cancel() }
            if (staleJob != null) {
                staleJob.cancel(TargetChangedCancellationException())
            }
        }
    }

    private suspend fun ensureTokenCurrent(token: SyncTargetToken) {
        currentCoroutineContext().ensureActive()
        if (!configStore.isCurrentToken(token)) {
            throw TargetChangedCancellationException()
        }
        if (configStore.isSyncPaused()) {
            throw UserPausedCancellationException()
        }
    }

    /** 主动暂停同步：持久化当前目标的暂停状态，立即中断在途 HTTP 请求与协程；已传完的文件保留断点 */
    fun pauseSync() {
        val token = configStore.currentTargetToken()
        val staleJob: Deferred<SyncResult>?
        val callsToCancel: List<Call>
        synchronized(inFlightLock) {
            configStore.setSyncPaused(token, true)
            activeSyncAttemptId = 0L
            callsToCancel = activeSyncCalls.toList()
            activeSyncCalls.clear()
            _syncStatus.value = SyncFreshnessPolicy.onPaused(_syncStatus.value, token)
            _isSyncing.value = false
            val cur = inFlight
            inFlight = null
            staleJob = cur?.third
        }
        callsToCancel.forEach { it.cancel() }
        staleJob?.cancel(UserPausedCancellationException())
    }

    /** 解除暂停并立即按文件断点继续同步 */
    suspend fun resumeSync(): SyncResult {
        val token = configStore.currentTargetToken()
        synchronized(inFlightLock) {
            configStore.setSyncPaused(token, false)
            _syncStatus.value = SyncFreshnessPolicy.onResumed(_syncStatus.value, token)
        }
        return syncNow(isBackgroundAuto = false)
    }

    private fun initialSyncStatus(): SyncTargetStatus {
        val cfg = configStore.load()
        val token = configStore.currentTargetToken()
        return SyncTargetStatus(
            targetId = token.targetId,
            generation = token.generation,
            isConfigured = cfg.isConfigured,
            isSyncing = false,
            isPaused = cfg.isConfigured && configStore.isSyncPaused(),
            lastAttemptOutcome = SyncAttemptOutcome.NONE,
            lastAttemptMessage = "",
            lastVerifiedSyncAt = configStore.lastVerifiedSyncAt(),
            lastVerifiedFingerprint = configStore.lastVerifiedFingerprint(),
        )
    }

    /** 严格只读地计算本地同步指纹，供首页「有本地更改待同步」判断使用 */
    suspend fun computeReadOnlyLocalFingerprint(): String = withContext(Dispatchers.IO) {
        computeLocalFingerprint(backupManager.buildReadOnlyPayload())
    }

    /** 串行化本地恢复与云同步：等待或中止在途同步后再执行本地数据库恢复，杜绝交叉写库 */
    suspend fun <T> runSerializedWithSync(block: suspend () -> T): T {
        val (staleJob, callsToCancel) = synchronized(inFlightLock) {
            activeSyncAttemptId = 0L
            _isSyncing.value = false
            val calls = activeSyncCalls.toList()
            activeSyncCalls.clear()
            val cur = inFlight
            inFlight = null
            cur?.third to calls
        }
        callsToCancel.forEach { it.cancel() }
        if (staleJob != null) {
            staleJob.cancel(TargetChangedCancellationException())
        }
        return syncMutex.withLock {
            block()
        }
    }

    fun invalidateCursorsAfterCrashRecovery() {
        invalidateCursorsForRestore(BackupPayload.MEDIA_MODE_FULL)
    }

    /**
     * 应用级本地恢复入口：全程持有 syncMutex 并在 NonCancellable 中完成按模式游标失效，
     * 避免恢复提交后与排队中的自动同步竞态或因界面退出遗漏游标重置。
     */
    suspend fun confirmPreparedLocalRestore(previewToken: String): Result<com.family.babygrowth.data.backup.RestoreReport> =
        runSerializedWithSync {
            withContext(kotlinx.coroutines.NonCancellable) {
                backupManager.commitPreparedRestore(
                    previewToken = previewToken,
                    onDbCommitted = { mediaMode -> invalidateCursorsForRestore(mediaMode) },
                )
            }
        }

    suspend fun restoreLocalBackupFromUri(uri: android.net.Uri): Result<com.family.babygrowth.data.backup.RestoreReport> =
        runSerializedWithSync {
            withContext(kotlinx.coroutines.NonCancellable) {
                backupManager.importFromUri(
                    uri = uri,
                    onDbCommitted = { mediaMode -> invalidateCursorsForRestore(mediaMode) },
                )
            }
        }

    suspend fun restoreLocalBackupFromStream(input: java.io.InputStream): Result<com.family.babygrowth.data.backup.RestoreReport> =
        runSerializedWithSync {
            val res = backupManager.importFromStream(input)
            withContext(kotlinx.coroutines.NonCancellable) {
                res.onSuccess { report ->
                    invalidateCursorsForRestore(report.mediaMode)
                }
            }
            res
        }

    private fun invalidateCursorsForRestore(mediaMode: String) {
        backupManager.clearMediaShaCache()
        if (mediaMode == BackupPayload.MEDIA_MODE_TEXT_ONLY) {
            configStore.invalidateCursorsAfterTextOnlyRestore()
        } else {
            configStore.clearProcessedCache(forceReuploadPhotos = true)
        }
    }

    // 禁用自动跟随重定向，改由 executeSafe 逐跳校验 HTTPS / 局域网安全策略
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private fun executeSafe(initialRequest: Request, allowLanHttp: Boolean): Response {
        val trackForSync = inTestConnection.get() != true
        var current = initialRequest
        var redirects = 0
        while (true) {
            val call = client.newCall(current)
            if (trackForSync) {
                synchronized(inFlightLock) {
                    if (activeSyncAttemptId == 0L) {
                        if (configStore.isSyncPaused()) throw UserPausedCancellationException()
                        throw TargetChangedCancellationException()
                    }
                    activeSyncCalls.add(call)
                }
            }
            val resp = try {
                call.execute()
            } catch (t: Throwable) {
                if (trackForSync) {
                    synchronized(inFlightLock) { activeSyncCalls.remove(call) }
                }
                throw t
            }
            val isRedirect = resp.code in listOf(301, 302, 303, 307, 308)
            val location = resp.header("Location")
            if (!isRedirect || location.isNullOrBlank() || (current.method != "GET" && current.method != "HEAD")) {
                if (!trackForSync) return resp
                val rawBody = resp.body
                val trackedBody = object : okhttp3.ResponseBody() {
                    private val closed = java.util.concurrent.atomic.AtomicBoolean(false)
                    override fun contentType() = rawBody.contentType()
                    override fun contentLength() = rawBody.contentLength()
                    override fun source() = rawBody.source()
                    override fun close() {
                        try {
                            rawBody.close()
                        } finally {
                            if (closed.compareAndSet(false, true)) {
                                synchronized(inFlightLock) { activeSyncCalls.remove(call) }
                            }
                        }
                    }
                }
                return resp.newBuilder().body(trackedBody).build()
            }
            resp.close()
            if (trackForSync) {
                synchronized(inFlightLock) { activeSyncCalls.remove(call) }
            }
            if (++redirects > 3) throw IllegalStateException("重定向次数过多")
            val nextUrl = WebDavSyncPolicy.validateRedirectTarget(current.url.toString(), location, allowLanHttp).getOrThrow()
            val sameHost = runCatching {
                val u1 = URI(current.url.toString())
                val u2 = URI(nextUrl)
                u1.host.equals(u2.host, ignoreCase = true) && u1.port == u2.port
            }.getOrDefault(false)
            val nextBuilder = current.newBuilder().url(nextUrl)
            if (!sameHost) {
                nextBuilder.removeHeader("Authorization")
            }
            current = nextBuilder.build()
        }
    }

    // ==================== 网络条件检查 ====================
    private fun isWifiConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun computeLocalFingerprint(payload: BackupPayload): String {
        val existingPhotos = backupManager.existingReferencedPhotos(payload).sorted().joinToString(",")
        val raw = FamilySyncMerger.semanticSignature(payload) + "\nPHOTOS:" + existingPhotos
        return S3SigV4.sha256Hex(raw.toByteArray(Charsets.UTF_8))
    }

    // ==================== WebDAV 传输 ====================
    private fun webDavAuth(cfg: WebDavConfig): String = Credentials.basic(cfg.username, cfg.password, Charsets.UTF_8)

    private fun ensureWebDavDir(url: String, cfg: WebDavConfig) {
        val req = Request.Builder()
            .url(url)
            .header("Authorization", webDavAuth(cfg))
            .method("MKCOL", ByteArray(0).toRequestBody(null))
            .build()
        executeSafe(req, cfg.allowLanHttp).use { resp ->
            if (resp.code !in listOf(200, 201, 204, 301, 302, 405)) {
                val hint = if (resp.code in listOf(401, 403)) "（鉴权失败，坚果云请使用第三方应用密码）" else ""
                throw IllegalStateException("连接或建目录失败：HTTP ${resp.code}$hint")
            }
        }
    }

    private fun fetchWebDavMeta(baseUrl: String, cfg: WebDavConfig, metaFile: String = META_V2_FILE): RemoteMetaSnapshot? {
        val req = Request.Builder()
            .url(baseUrl + metaFile)
            .header("Authorization", webDavAuth(cfg))
            .get()
            .build()
        executeSafe(req, cfg.allowLanHttp).use { resp ->
            return when (resp.code) {
                200 -> RemoteMetaSnapshot(json.decodeFromString(resp.body.string()), resp.header("ETag"), metaFile)
                404 -> null
                401, 403 -> throw IllegalStateException("鉴权失败（HTTP ${resp.code}），请检查账号与应用密码")
                else -> throw IllegalStateException("读取远端状态失败（HTTP ${resp.code}）")
            }
        }
    }

    private fun downloadRemoteStateGzip(endpoint: String, cfg: WebDavConfig, stateRel: String): BackupPayload? {
        if (!WebDavSyncPolicy.isSafeRemoteStatePath(stateRel)) {
            throw IllegalArgumentException("远端元信息包含非法状态文件路径：$stateRel")
        }
        val req = when (cfg.provider) {
            SyncProvider.WEBDAV -> Request.Builder()
                .url(endpoint + stateRel)
                .header("Authorization", webDavAuth(cfg))
                .get()
                .build()
            SyncProvider.QINIU_S3, SyncProvider.CUSTOM_S3 ->
                s3SignedRequest("GET", s3ObjectUrl(endpoint, cfg, stateRel), cfg).get().build()
        }
        executeSafe(req, cfg.allowLanHttp).use { resp ->
            return when (resp.code) {
                200 -> resp.body.byteStream().use { ins -> BackupCodec.decodePayloadGzip(ins) }
                404 -> null
                401, 403 -> throw IllegalStateException("鉴权失败（HTTP ${resp.code}）")
                else -> throw IllegalStateException("下载远端同步数据失败（HTTP ${resp.code}）")
            }
        }
    }

    /** 优先读取当前 stateFile；若返回 404 则回退尝试 previousStateFile，绝不静默丢弃远端可恢复状态 */
    private fun downloadSplitStateWithFallback(
        endpoint: String,
        cfg: WebDavConfig,
        meta: WebDavSyncMeta,
    ): Pair<String, BackupPayload>? {
        val primary = meta.stateFile?.takeIf { it.isNotBlank() }
        if (primary != null) {
            downloadRemoteStateGzip(endpoint, cfg, primary)?.let { return primary to it }
        }
        val fallback = meta.previousStateFile?.takeIf { it.isNotBlank() && it != primary && WebDavSyncPolicy.isSafeRemoteStatePath(it) }
        if (fallback != null) {
            downloadRemoteStateGzip(endpoint, cfg, fallback)?.let { return fallback to it }
        }
        return null
    }

    /** 优先读取旧版 zipFile；若返回 404 则回退尝试 previousZipFile，确保恢复完整后再允许清理旧包 */
    private fun downloadLegacyZipWithFallback(
        endpoint: String,
        cfg: WebDavConfig,
        meta: WebDavSyncMeta,
        stagingRoot: File,
    ): Pair<String, StagedRestore>? {
        val primary = meta.zipFile.takeIf { it.isNotBlank() && WebDavSyncPolicy.isSafeRemoteZipPath(it) }
        if (primary != null) {
            downloadRemoteZipToStaging(endpoint, cfg, primary, stagingRoot)?.let { return primary to it }
        }
        val fallback = meta.previousZipFile?.takeIf { it.isNotBlank() && it != primary && WebDavSyncPolicy.isSafeRemoteZipPath(it) }
        if (fallback != null) {
            stagingRoot.listFiles()?.forEach { it.deleteRecursively() }
            downloadRemoteZipToStaging(endpoint, cfg, fallback, stagingRoot)?.let { return fallback to it }
        }
        return null
    }

    private fun downloadMissingPhotos(
        endpoint: String,
        cfg: WebDavConfig,
        token: SyncTargetToken,
        missingPaths: List<String>,
    ): Pair<Int, Int> {
        var downloaded = 0
        var failed = 0
        for (relPath in missingPaths.distinct()) {
            if (!PhotoStore.isValidMediaPath(relPath)) continue
            val localFile = backupManager.photoFileOrNull(relPath) ?: continue
            if (localFile.exists() && localFile.isFile && localFile.length() > 0L) {
                configStore.markPhotosUploaded(token, listOf(relPath))
                continue
            }
            val req = when (cfg.provider) {
                SyncProvider.WEBDAV -> Request.Builder()
                    .url(endpoint + relPath)
                    .header("Authorization", webDavAuth(cfg))
                    .get()
                    .build()
                SyncProvider.QINIU_S3, SyncProvider.CUSTOM_S3 ->
                    s3SignedRequest("GET", s3ObjectUrl(endpoint, cfg, relPath), cfg).get().build()
            }
            val tmpFile = File(localFile.parentFile, "${localFile.name}.part")
            val ok = runCatching {
                executeSafe(req, cfg.allowLanHttp).use { resp ->
                    when (resp.code) {
                        200 -> {
                            localFile.parentFile?.mkdirs()
                            val isVideo = PhotoStore.isValidVideoPath(relPath)
                            val maxLimit = if (isVideo) PhotoStore.MAX_VIDEO_BYTES else BackupCodec.DEFAULT_MAX_PHOTO_BYTES
                            var bytes = 0L
                            val buf = ByteArray(16 * 1024)
                            resp.body.byteStream().use { ins ->
                                FileOutputStream(tmpFile).use { fos ->
                                    while (true) {
                                        val n = ins.read(buf)
                                        if (n <= 0) break
                                        bytes += n
                                        if (bytes > maxLimit) {
                                            throw IllegalStateException("远端媒体文件超出大小上限")
                                        }
                                        fos.write(buf, 0, n)
                                    }
                                    fos.flush()
                                }
                            }
                            if (bytes <= 0L) {
                                tmpFile.delete()
                                false
                            } else if (!tmpFile.renameTo(localFile)) {
                                tmpFile.copyTo(localFile, overwrite = true)
                                tmpFile.delete()
                                if (PhotoStore.isValidAvatarPath(relPath)) backupManager.notifyAvatarDownloaded()
                                true
                            } else {
                                if (PhotoStore.isValidAvatarPath(relPath)) backupManager.notifyAvatarDownloaded()
                                true
                            }
                        }
                        else -> false
                    }
                }
            }.onFailure {
                tmpFile.delete()
            }.getOrDefault(false)

            if (ok) {
                downloaded++
                configStore.markPhotosUploaded(token, listOf(relPath))
            } else {
                failed++
            }
        }
        return downloaded to failed
    }

    private fun mediaTypeForPhoto(relPath: String) = when {
        relPath.endsWith(".mp4", ignoreCase = true) -> "video/mp4".toMediaType()
        relPath.endsWith(".mov", ignoreCase = true) -> "video/quicktime".toMediaType()
        relPath.endsWith(".webm", ignoreCase = true) -> "video/webm".toMediaType()
        relPath.endsWith(".mkv", ignoreCase = true) -> "video/x-matroska".toMediaType()
        relPath.endsWith(".3gp", ignoreCase = true) -> "video/3gpp".toMediaType()
        relPath.endsWith(".png", ignoreCase = true) -> "image/png".toMediaType()
        relPath.endsWith(".webp", ignoreCase = true) -> "image/webp".toMediaType()
        else -> "image/jpeg".toMediaType()
    }

    private fun ensurePhotosUploadedWebDav(
        endpoint: String,
        cfg: WebDavConfig,
        token: SyncTargetToken,
        payload: BackupPayload,
    ): Int {
        val localExisting = backupManager.existingReferencedPhotos(payload) +
            backupManager.existingReferencedVideos(payload) +
            backupManager.existingReferencedAvatars(payload)
        val alreadyUploaded = configStore.uploadedPhotos()
        val toUpload = localExisting - alreadyUploaded
        if (toUpload.isEmpty()) return 0

        if (toUpload.any { PhotoStore.isValidRelativePath(it) }) ensureWebDavDir(endpoint + "photos/", cfg)
        if (toUpload.any { PhotoStore.isValidVideoPath(it) }) ensureWebDavDir(endpoint + "videos/", cfg)
        if (toUpload.any { PhotoStore.isValidAvatarPath(it) }) ensureWebDavDir(endpoint + "avatars/", cfg)
        var uploadedCount = 0
        for (relPath in toUpload) {
            if (!PhotoStore.isValidMediaPath(relPath)) continue
            val file = backupManager.photoFileOrNull(relPath) ?: continue
            if (!file.exists() || !file.isFile || file.length() <= 0L) continue
            val maxLimit = if (PhotoStore.isValidVideoPath(relPath)) PhotoStore.MAX_VIDEO_BYTES else BackupCodec.DEFAULT_MAX_PHOTO_BYTES
            if (file.length() > maxLimit) {
                throw IllegalArgumentException("媒体文件过大，无法同步：$relPath")
            }
            val req = Request.Builder()
                .url(endpoint + relPath)
                .header("Authorization", webDavAuth(cfg))
                .put(file.asRequestBody(mediaTypeForPhoto(relPath)))
                .build()
            executeSafe(req, cfg.allowLanHttp).use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("上传媒体文件失败（HTTP ${resp.code}）")
            }
            configStore.markPhotosUploaded(token, listOf(relPath))
            uploadedCount++
        }
        return uploadedCount
    }

    // ==================== S3 / 七牛云 Kodo 传输 ====================
    private fun s3SignedRequest(
        method: String,
        url: String,
        cfg: WebDavConfig,
        payloadSha256Hex: String = S3SigV4.EMPTY_PAYLOAD_SHA256,
        extraSignedHeaders: Map<String, String> = emptyMap(),
    ): Request.Builder {
        val headers = S3SigV4.signHeaders(
            method = method,
            url = url,
            region = cfg.s3Region.trim(),
            accessKey = cfg.username.trim(),
            secretKey = cfg.password,
            payloadSha256Hex = payloadSha256Hex,
            extraSignedHeaders = extraSignedHeaders,
        )
        val b = Request.Builder().url(url)
        headers.forEach { (k, v) -> b.header(k, v) }
        return b
    }

    private fun s3ObjectUrl(endpoint: String, cfg: WebDavConfig, relKey: String): String =
        S3SigV4.buildObjectUrl(endpoint, cfg.s3Bucket, cfg.s3Prefix, relKey)

    private fun deleteS3ObjectQuietly(endpoint: String, cfg: WebDavConfig, relKey: String) {
        deleteS3ObjectConfirmed(endpoint, cfg, relKey)
    }

    /** 仅当远端确认删除成功或对象已不存在（404）时返回 true */
    private fun deleteS3ObjectConfirmed(endpoint: String, cfg: WebDavConfig, relKey: String): Boolean =
        runCatching {
            val delUrl = s3ObjectUrl(endpoint, cfg, relKey)
            executeSafe(s3SignedRequest("DELETE", delUrl, cfg).delete().build(), cfg.allowLanHttp).use { resp ->
                resp.code in listOf(200, 202, 204, 404)
            }
        }.getOrDefault(false)

    private fun checkS3Bucket(endpoint: String, cfg: WebDavConfig) {
        val bucketUrl = S3SigV4.buildObjectUrl(endpoint, cfg.s3Bucket, "", "")
        val req = s3SignedRequest("HEAD", bucketUrl, cfg).head().build()
        executeSafe(req, cfg.allowLanHttp).use { resp ->
            if (resp.code !in listOf(200, 204)) {
                val hint = when (resp.code) {
                    401, 403 -> "（鉴权失败，请核对 AccessKey / SecretKey 及空间权限）"
                    404 -> "（空间名不存在或区域选择不正确）"
                    else -> ""
                }
                throw IllegalStateException("连接存储空间失败：HTTP ${resp.code}$hint")
            }
        }
    }

    private fun listAllS3ObjectsWithMeta(
        endpoint: String,
        cfg: WebDavConfig,
        subPrefix: String,
        maxPages: Int = 50,
    ): S3ListResult {
        val fullPrefix = cfg.s3Prefix.trim().trim('/')
        val results = mutableListOf<S3ObjectEntry>()
        val seenTokens = mutableSetOf<String>()
        var token: String? = null
        var firstPageServerDate: Instant? = null
        for (pageIndex in 0 until maxPages) {
            val listUrl = S3SigV4.buildListObjectsV2Url(endpoint, cfg.s3Bucket, cfg.s3Prefix, subPrefix, token)
            val req = s3SignedRequest("GET", listUrl, cfg).get().build()
            val (page, pageServerDate) = executeSafe(req, cfg.allowLanHttp).use { resp ->
                val serverDate = S3SigV4.parseHttpDateOrNull(resp.header("Date"))
                val parsed = when (resp.code) {
                    200 -> S3SigV4.parseListObjectsV2(resp.body.string())
                    404 -> {
                        if (pageIndex == 0) {
                            S3ListPage(emptyList(), null, isTruncated = false, isValidListResult = true)
                        } else {
                            return S3ListResult(results, complete = false, firstPageServerDate = firstPageServerDate)
                        }
                    }
                    401, 403 -> throw IllegalStateException("S3 鉴权失败（HTTP ${resp.code}），请核对 AK/SK")
                    else -> throw IllegalStateException("列举远端目录失败（HTTP ${resp.code}）")
                }
                parsed to serverDate
            }
            if (!page.isValidListResult) {
                return S3ListResult(results, complete = false, firstPageServerDate = firstPageServerDate)
            }
            if (pageIndex == 0) {
                firstPageServerDate = pageServerDate
            }
            for (entry in page.entries) {
                val rel = if (fullPrefix.isNotEmpty() && entry.key.startsWith("$fullPrefix/")) {
                    entry.key.removePrefix("$fullPrefix/")
                } else {
                    entry.key
                }
                results.add(entry.copy(key = rel, etag = WebDavSyncPolicy.normalizeEtag(entry.etag)))
            }
            if (!page.isTruncated) {
                return S3ListResult(results, complete = true, firstPageServerDate = firstPageServerDate)
            }
            val next = page.nextContinuationToken
            if (next.isNullOrBlank() || !seenTokens.add(next)) {
                return S3ListResult(results, complete = false, firstPageServerDate = firstPageServerDate)
            }
            token = next
        }
        return S3ListResult(results, complete = false, firstPageServerDate = firstPageServerDate)
    }

    private fun listAllS3Objects(
        endpoint: String,
        cfg: WebDavConfig,
        subPrefix: String,
    ): List<S3ObjectEntry> = listAllS3ObjectsWithMeta(endpoint, cfg, subPrefix).entries

    private fun fetchS3Meta(endpoint: String, cfg: WebDavConfig, relKey: String = META_FILE): RemoteMetaSnapshot? {
        val url = s3ObjectUrl(endpoint, cfg, relKey)
        val req = s3SignedRequest("GET", url, cfg).get().build()
        executeSafe(req, cfg.allowLanHttp).use { resp ->
            return when (resp.code) {
                200 -> RemoteMetaSnapshot(
                    meta = json.decodeFromString(resp.body.string()),
                    etag = WebDavSyncPolicy.normalizeEtag(resp.header("ETag")),
                    headRelKey = relKey,
                )
                404 -> null
                401, 403 -> throw IllegalStateException("S3 鉴权失败（HTTP ${resp.code}），请核对 AK/SK")
                else -> throw IllegalStateException("读取远端元信息失败（HTTP ${resp.code}）")
            }
        }
    }

    /** 仅上传云端尚不存在的新增照片（离线恢复后强制全量重传以刷新远端对象与时间戳，缓存绑定 SyncTargetToken） */
    private fun ensurePhotosUploadedS3(
        endpoint: String,
        cfg: WebDavConfig,
        token: SyncTargetToken,
        payload: BackupPayload,
    ): Int {
        val localExisting = backupManager.existingReferencedPhotos(payload) +
            backupManager.existingReferencedVideos(payload) +
            backupManager.existingReferencedAvatars(payload)
        if (localExisting.isEmpty()) {
            if (configStore.shouldForceReuploadPhotos()) configStore.clearForceReuploadPhotos(token)
            return 0
        }

        val forceReupload = configStore.shouldForceReuploadPhotos()
        val remoteByKey: Map<String, S3ObjectEntry> = if (forceReupload || !configStore.isPhotosSeededFromRemote()) {
            val remotePhotos = listAllS3Objects(endpoint, cfg, "photos")
                .filter { PhotoStore.isValidRelativePath(it.key) }
            val remoteVideos = listAllS3Objects(endpoint, cfg, "videos")
                .filter { PhotoStore.isValidVideoPath(it.key) }
            val remoteAvatars = listAllS3Objects(endpoint, cfg, "avatars")
                .filter { PhotoStore.isValidAvatarPath(it.key) }
            val allRemote = remotePhotos + remoteVideos + remoteAvatars
            if (!forceReupload) {
                configStore.markPhotosUploaded(token, allRemote.map { it.key })
                configStore.setPhotosSeededFromRemote(token, true)
            }
            allRemote.associateBy { it.key }
        } else {
            emptyMap()
        }

        // 无论普通模式还是本地恢复强制校验模式，均跳过本轮已验证/已上传的文件，支持暂停后按文件断点续传
        val alreadyVerified = configStore.uploadedPhotos()
        val toProcess = localExisting - alreadyVerified
        if (toProcess.isEmpty()) {
            if (forceReupload) configStore.clearForceReuploadPhotos(token)
            return 0
        }

        var uploadedCount = 0
        for (relPath in toProcess) {
            if (!configStore.isCurrentToken(token)) throw TargetChangedCancellationException()
            if (configStore.isSyncPaused()) throw UserPausedCancellationException()
            val file = backupManager.photoFileOrNull(relPath) ?: continue
            if (!file.exists() || !file.isFile || file.length() <= 0L) continue
            val maxLimit = if (PhotoStore.isValidVideoPath(relPath)) PhotoStore.MAX_VIDEO_BYTES else BackupCodec.DEFAULT_MAX_PHOTO_BYTES
            if (file.length() > maxLimit) {
                throw IllegalArgumentException("媒体文件过大，无法同步：$relPath")
            }
            val url = s3ObjectUrl(endpoint, cfg, relPath)
            val sha = backupManager.sha256OfMediaCached(relPath, file)

            // 本地恢复后若远端已存在同名对象，发 HEAD 同时校验 Content-Length 与 x-amz-meta-sha256，严格一致才免重传
            if (forceReupload) {
                val remoteEntry = remoteByKey[relPath]
                val sizeMatches = remoteEntry != null && (remoteEntry.size < 0L || remoteEntry.size == file.length())
                if (sizeMatches) {
                    val remoteMatchesSha = runCatching {
                        executeSafe(s3SignedRequest("HEAD", url, cfg).head().build(), cfg.allowLanHttp).use { headResp ->
                            val headLen = headResp.header("Content-Length")?.toLongOrNull()
                            headResp.code == 200 &&
                                headLen == file.length() &&
                                headResp.header("x-amz-meta-sha256")?.equals(sha, ignoreCase = true) == true
                        }
                    }.getOrElse { t ->
                        if (t is CancellationException) throw t
                        false
                    }
                    if (remoteMatchesSha) {
                        configStore.markPhotosUploaded(token, listOf(relPath))
                        continue
                    }
                }
            }

            if (configStore.isSyncPaused()) throw UserPausedCancellationException()
            executeSafe(
                s3SignedRequest(
                    method = "PUT",
                    url = url,
                    cfg = cfg,
                    payloadSha256Hex = sha,
                    extraSignedHeaders = mapOf("x-amz-meta-sha256" to sha),
                ).put(file.asRequestBody(mediaTypeForPhoto(relPath))).build(),
                cfg.allowLanHttp,
            ).use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("上传媒体文件失败（HTTP ${resp.code}）")
            }
            configStore.markPhotosUploaded(token, listOf(relPath))
            uploadedCount++
        }
        if (forceReupload) {
            configStore.clearForceReuploadPhotos(token)
        }
        return uploadedCount
    }

    /**
     * 按天保守回收云端已无任何保留快照引用的孤儿照片（带 24 小时服务端时间安全期与双检守卫）：
     * 1. 先快照 heads-v2/ ETag，再列出 photos/ 候选并从首屏 HTTP Date 锚定 serverNow；
     * 2. 再列出并读取 states/ 下全部保留状态包；若服务端时间缺失、任一列表分页不完整或任一状态不可读则直接放弃（0 删除）；
     * 3. 真正删除前再次复核 heads-v2/ ETag 与 states/ 列表未发生变化，防止与并发发布/恢复撞车；
     * 4. 仅删除满足 lastModified <= serverNow - 24h 且无任何引用的合法照片，并仅对确认删除/404 的项清理本地已传缓存。
     */
    private fun reclaimOrphanedCloudPhotosS3(
        endpoint: String,
        cfg: WebDavConfig,
        token: SyncTargetToken,
        currentMergedPayload: BackupPayload,
    ): Boolean {
        if (!configStore.isCurrentToken(token)) return false

        val headsBefore = listAllS3ObjectsWithMeta(endpoint, cfg, HEADS_V2_PREFIX)
        if (!headsBefore.complete) return false
        val headsEtagBefore = headsBefore.entries
            .filter { HEAD_V2_KEY_REGEX.matches(it.key) }
            .associate { it.key to it.etag }

        val photoList = listAllS3ObjectsWithMeta(endpoint, cfg, "photos")
        val videoList = listAllS3ObjectsWithMeta(endpoint, cfg, "videos")
        val avatarList = listAllS3ObjectsWithMeta(endpoint, cfg, "avatars")
        val serverNow = photoList.firstPageServerDate ?: videoList.firstPageServerDate ?: avatarList.firstPageServerDate
        if (!photoList.complete || !videoList.complete || !avatarList.complete || serverNow == null) return false

        val stateList = listAllS3ObjectsWithMeta(endpoint, cfg, "states")
        if (!stateList.complete) return false

        val stateObjects = stateList.entries.filter { WebDavSyncPolicy.isSafeRemoteStatePath(it.key) }
        if (stateObjects.isEmpty()) return false
        val stateKeysBefore = stateObjects.map { it.key }.toSet()

        val protectedPhotos = (BackupCodec.referencedPhotoPaths(currentMergedPayload) +
            BackupCodec.referencedVideoPaths(currentMergedPayload) +
            BackupCodec.referencedAvatarPaths(currentMergedPayload)).toMutableSet()
        for (stateObj in stateObjects) {
            if (!configStore.isCurrentToken(token)) return false
            val cachedRefs = statePhotoRefsCache[stateObj.key]
            if (cachedRefs != null) {
                protectedPhotos.addAll(cachedRefs)
            } else {
                val payload = runCatching { downloadRemoteStateGzip(endpoint, cfg, stateObj.key) }.getOrNull()
                    ?: return false // 任一保留状态包不可读则放弃本次 GC，安全第一
                val refs = (BackupCodec.referencedPhotoPaths(payload) +
                    BackupCodec.referencedVideoPaths(payload) +
                    BackupCodec.referencedAvatarPaths(payload)).toSet()
                statePhotoRefsCache[stateObj.key] = refs
                protectedPhotos.addAll(refs)
            }
        }

        val decision = S3PhotoGcPolicy.selectDeletableOrphans(
            photoEntries = photoList.entries + videoList.entries + avatarList.entries,
            serverNow = serverNow,
            protectedPhotoPaths = protectedPhotos,
            photosInventoryComplete = photoList.complete && videoList.complete && avatarList.complete,
            statesInventoryComplete = stateList.complete,
        )
        if (decision.skippedReason != null) return false
        if (decision.deletableKeys.isEmpty()) return true

        // 删除前二次复核：若扫描期间有其他设备提交了新 head 或新 state，或目标已切换，立即放弃本次删除
        if (!configStore.isCurrentToken(token)) return false
        val headsAfter = listAllS3ObjectsWithMeta(endpoint, cfg, HEADS_V2_PREFIX)
        if (!headsAfter.complete) return false
        val headsEtagAfter = headsAfter.entries
            .filter { HEAD_V2_KEY_REGEX.matches(it.key) }
            .associate { it.key to it.etag }
        if (headsEtagAfter != headsEtagBefore) return false

        val statesAfter = listAllS3ObjectsWithMeta(endpoint, cfg, "states")
        if (!statesAfter.complete) return false
        val stateKeysAfter = statesAfter.entries
            .filter { WebDavSyncPolicy.isSafeRemoteStatePath(it.key) }
            .map { it.key }
            .toSet()
        if (stateKeysAfter != stateKeysBefore) return false

        val confirmedDeleted = mutableListOf<String>()
        for (relPath in decision.deletableKeys) {
            if (!configStore.isCurrentToken(token)) break
            if (deleteS3ObjectConfirmed(endpoint, cfg, relPath)) {
                confirmedDeleted.add(relPath)
            }
        }
        if (confirmedDeleted.isNotEmpty()) {
            configStore.unmarkPhotosUploaded(token, confirmedDeleted)
        }
        return confirmedDeleted.size == decision.deletableKeys.size
    }

    /**
     * S3 分离增量发布：
     * 1. 先上传尚未在云端的新照片（独立 photos/<name>）；
     * 2. 再上传极小的 gzip 纯数据状态包（states/rev-xxx.json.gz，约 5–30 KB）；
     * 3. 原子更新本设备独占头 heads-v2/<deviceId>.json；
     * 4. 清理本设备上上代旧状态包（保留紧邻上一代防竞态）。
     */
    private fun publishS3SplitHead(
        endpoint: String,
        cfg: WebDavConfig,
        token: SyncTargetToken,
        payload: BackupPayload,
        previousOwnStateFile: String?,
        obsoleteOwnStateFile: String?,
    ): SplitPublishResult {
        val uploadedPhotoCount = ensurePhotosUploadedS3(endpoint, cfg, token, payload)

        val localExisting = backupManager.existingReferencedPhotos(payload) +
            backupManager.existingReferencedVideos(payload) +
            backupManager.existingReferencedAvatars(payload)
        val allRefs = BackupCodec.referencedPhotoPaths(payload) +
            BackupCodec.referencedVideoPaths(payload) +
            BackupCodec.referencedAvatarPaths(payload)
        val missingLocal = allRefs.filter { it !in localExisting }
        val cleanPayload = payload.copy(omittedPhotos = missingLocal)

        val stateBytes = BackupCodec.encodePayloadGzip(cleanPayload)
        val stateRelPath = "states/rev-${UUID.randomUUID()}.json.gz"
        val stateUrl = s3ObjectUrl(endpoint, cfg, stateRelPath)
        val stateSha = S3SigV4.sha256Hex(stateBytes)
        executeSafe(
            s3SignedRequest("PUT", stateUrl, cfg, stateSha)
                .put(stateBytes.toRequestBody("application/gzip".toMediaType()))
                .build(),
            cfg.allowLanHttp,
        ).use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("上传同步状态失败（HTTP ${resp.code}）")
        }

        val now = System.currentTimeMillis()
        val photoCount = allRefs.size
        val summary = "${payload.children.size}位宝宝 · ${payload.careLogs.size}照护 · ${payload.vaccinations.size}疫苗 · ${payload.diary.size}日记 · ${photoCount}图"
        val newMeta = WebDavSyncMeta(
            version = 3,
            format = WebDavSyncMeta.FORMAT_SPLIT,
            updatedAt = now,
            deviceId = configStore.deviceId,
            summary = summary,
            zipFile = "",
            previousZipFile = null,
            stateFile = stateRelPath,
            previousStateFile = previousOwnStateFile?.takeIf { it.isNotBlank() },
        )
        val metaBytes = json.encodeToString(newMeta).toByteArray(Charsets.UTF_8)
        val ownHeadKey = "$HEADS_V2_PREFIX/${configStore.deviceId}.json"
        val headUrl = s3ObjectUrl(endpoint, cfg, ownHeadKey)
        val metaSha = S3SigV4.sha256Hex(metaBytes)
        val newHeadEtag = executeSafe(
            s3SignedRequest("PUT", headUrl, cfg, metaSha)
                .put(metaBytes.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build(),
            cfg.allowLanHttp,
        ).use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("提交设备同步头失败（HTTP ${resp.code}）")
            WebDavSyncPolicy.normalizeEtag(resp.header("ETag"))
        }

        configStore.saveOwnStateChain(token, stateRelPath, previousOwnStateFile)

        if (!obsoleteOwnStateFile.isNullOrBlank() &&
            obsoleteOwnStateFile != stateRelPath &&
            obsoleteOwnStateFile != previousOwnStateFile &&
            WebDavSyncPolicy.isSafeRemoteStatePath(obsoleteOwnStateFile)
        ) {
            deleteS3ObjectQuietly(endpoint, cfg, obsoleteOwnStateFile)
        }

        return SplitPublishResult(
            stateFile = stateRelPath,
            headRelKey = ownHeadKey,
            headEtag = newHeadEtag,
            summary = summary,
            uploadedPhotos = uploadedPhotoCount,
            stateBytes = stateBytes.size,
        )
    }

    private fun downloadRemoteZipToStaging(endpoint: String, cfg: WebDavConfig, zipRel: String, stagingRoot: File) =
        run {
            if (!WebDavSyncPolicy.isSafeRemoteZipPath(zipRel)) {
                throw IllegalArgumentException("远端元信息包含非法文件路径：$zipRel")
            }
            val req = when (cfg.provider) {
                SyncProvider.WEBDAV -> Request.Builder()
                    .url(endpoint + zipRel)
                    .header("Authorization", webDavAuth(cfg))
                    .get()
                    .build()
                SyncProvider.QINIU_S3, SyncProvider.CUSTOM_S3 ->
                    s3SignedRequest("GET", s3ObjectUrl(endpoint, cfg, zipRel), cfg).get().build()
            }
            executeSafe(req, cfg.allowLanHttp).use { resp ->
                when (resp.code) {
                    200 -> resp.body.byteStream().use { ins -> BackupCodec.extractZipToStaging(ins, stagingRoot) }
                    404 -> null
                    401, 403 -> throw IllegalStateException("鉴权失败（HTTP ${resp.code}）")
                    else -> throw IllegalStateException("下载远端数据失败（HTTP ${resp.code}）")
                }
            }
        }

    private data class SplitPublishResult(
        val stateFile: String,
        val headRelKey: String,
        val headEtag: String,
        val summary: String,
        val uploadedPhotos: Int,
        val stateBytes: Int,
    )

    private data class UploadCommitResult(
        val committed: Boolean,
        val summary: String,
        val revisionKey: String,
        val sidecarFailed: Boolean = false,
    )

    private sealed interface SidecarFetchResult {
        data class Present(val payload: BackupPayload, val etag: String? = null) : SidecarFetchResult
        data object NotFound : SidecarFetchResult
        data object Failed : SidecarFetchResult
    }

    private sealed interface V51HeadsListing {
        data class Ready(val entries: Map<String, String>) : V51HeadsListing {
            val headFiles: List<String> get() = entries.keys.sorted()
            val digest: String get() = computeDigest(entries)

            companion object {
                fun computeDigest(map: Map<String, String>): String =
                    map.keys.sorted().joinToString("\n") { map[it].orEmpty() }
            }
        }
        data object Failed : V51HeadsListing
    }

    private fun isStrongEtag(etag: String?): Boolean {
        val t = etag?.trim() ?: return false
        return t.isNotEmpty() && !t.startsWith("W/", ignoreCase = true)
    }

    /**
     * 通过 WebDAV PROPFIND (Depth: 1) 列出 v51-heads/ 下各设备的独立家庭状态边车及摘要：
     * - 404 视为尚未建立 v5.1 目录（空列表 + 空摘要）；
     * - 207/200 解析每台设备的 <deviceId>.json.gz 及其 ETag/LastModified/ContentLength 形成稳定摘要；
     * - 任何网络或非预期状态返回 Failed，调用方绝不短路或盲目覆盖。
     */
    private fun propfindWebDavV51Heads(endpoint: String, cfg: WebDavConfig): V51HeadsListing =
        runCatching {
            val body = """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:getetag/><d:getlastmodified/><d:getcontentlength/></d:prop></d:propfind>"""
                .toRequestBody("application/xml; charset=utf-8".toMediaType())
            val req = Request.Builder()
                .url(endpoint + WEBDAV_V51_HEADS_PREFIX + "/")
                .header("Authorization", webDavAuth(cfg))
                .header("Depth", "1")
                .method("PROPFIND", body)
                .build()
            executeSafe(req, cfg.allowLanHttp).use { resp ->
                when {
                    resp.code == 404 -> V51HeadsListing.Ready(emptyMap())
                    resp.code !in 200..299 -> V51HeadsListing.Failed
                    else -> {
                        val xml = resp.body.string()
                        val items = linkedMapOf<String, String>()
                        val responseRegex = Regex("<(?:[A-Za-z0-9_-]+:)?response\\b[^>]*>(.*?)</(?:[A-Za-z0-9_-]+:)?response>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                        val hrefRegex = Regex("<(?:[A-Za-z0-9_-]+:)?href\\b[^>]*>([^<]+)</(?:[A-Za-z0-9_-]+:)?href>", RegexOption.IGNORE_CASE)
                        val etagRegex = Regex("<(?:[A-Za-z0-9_-]+:)?getetag\\b[^>]*>([^<]*)</(?:[A-Za-z0-9_-]+:)?getetag>", RegexOption.IGNORE_CASE)
                        val modRegex = Regex("<(?:[A-Za-z0-9_-]+:)?getlastmodified\\b[^>]*>([^<]*)</(?:[A-Za-z0-9_-]+:)?getlastmodified>", RegexOption.IGNORE_CASE)
                        val lenRegex = Regex("<(?:[A-Za-z0-9_-]+:)?getcontentlength\\b[^>]*>([^<]*)</(?:[A-Za-z0-9_-]+:)?getcontentlength>", RegexOption.IGNORE_CASE)
                        for (m in responseRegex.findAll(xml)) {
                            val block = m.groupValues[1]
                            val href = hrefRegex.find(block)?.groupValues?.get(1)?.trim() ?: continue
                            val rawName = href.trimEnd('/').substringAfterLast('/')
                            val fileName = runCatching { java.net.URLDecoder.decode(rawName, "UTF-8") }.getOrDefault(rawName)
                            if (!V51_HEAD_FILENAME_REGEX.matches(fileName)) continue
                            val relPath = "$WEBDAV_V51_HEADS_PREFIX/$fileName"
                            val etag = etagRegex.find(block)?.groupValues?.get(1)?.trim().orEmpty()
                            val mod = modRegex.find(block)?.groupValues?.get(1)?.trim().orEmpty()
                            val len = lenRegex.find(block)?.groupValues?.get(1)?.trim().orEmpty()
                            items[relPath] = "$relPath|$etag|$mod|$len"
                        }
                        V51HeadsListing.Ready(items)
                    }
                }
            }
        }.getOrElse { V51HeadsListing.Failed }

    /**
     * 单调合并 + 强 ETag 条件写入（If-Match / If-None-Match）WebDAV 兼容边车：
     * 仅在服务端返回强 ETag（非 W/）时附带 If-Match，防止严格 RFC 7232 服务端因弱 ETag 永久返回 412。
     */
    private fun putWebDavSidecarMonotonic(
        endpoint: String,
        cfg: WebDavConfig,
        fileName: String,
        localPayload: BackupPayload,
    ): Boolean {
        repeat(3) {
            val remote = fetchWebDavSidecar(endpoint, cfg, fileName)
            if (remote is SidecarFetchResult.Failed) return false
            val toWritePayload = when (remote) {
                is SidecarFetchResult.Present -> {
                    val merged = FamilySyncMerger.merge(localPayload, remote.payload).merged
                    if (FamilySyncMerger.semanticSignature(merged) == FamilySyncMerger.semanticSignature(remote.payload)) {
                        return true
                    }
                    merged
                }
                SidecarFetchResult.NotFound -> localPayload
                SidecarFetchResult.Failed -> return false
            }
            val bytes = BackupCodec.encodePayloadGzip(toWritePayload)
            val reqBuilder = Request.Builder()
                .url(endpoint + fileName)
                .header("Authorization", webDavAuth(cfg))
                .put(bytes.toRequestBody("application/gzip".toMediaType()))
            when (remote) {
                is SidecarFetchResult.Present -> if (isStrongEtag(remote.etag)) reqBuilder.header("If-Match", remote.etag!!)
                SidecarFetchResult.NotFound -> reqBuilder.header("If-None-Match", "*")
                SidecarFetchResult.Failed -> return false
            }
            val code = runCatching {
                executeSafe(reqBuilder.build(), cfg.allowLanHttp).use { it.code }
            }.getOrElse { return false }
            if (code in 200..299) return true
            if (code != 412) return false
        }
        return false
    }

    /**
     * WebDAV 分离增量上传：
     * 使用独立 sync-meta-v2.json（不覆写旧版 sync-meta.json，保证家庭内错峰升级期间 v3.3 旧客户端不报错）。
     */
    private fun uploadWebDavSplitSnapshot(
        endpoint: String,
        cfg: WebDavConfig,
        token: SyncTargetToken,
        payload: BackupPayload,
        previousV2Snap: RemoteMetaSnapshot?,
    ): UploadCommitResult {
        ensurePhotosUploadedWebDav(endpoint, cfg, token, payload)
        ensureWebDavDir(endpoint + "states/", cfg)

        val localExisting = backupManager.existingReferencedPhotos(payload) +
            backupManager.existingReferencedVideos(payload) +
            backupManager.existingReferencedAvatars(payload)
        val allRefs = BackupCodec.referencedPhotoPaths(payload) +
            BackupCodec.referencedVideoPaths(payload) +
            BackupCodec.referencedAvatarPaths(payload)
        val cleanPayload = payload.copy(omittedPhotos = allRefs.filter { it !in localExisting })
        val stateBytes = BackupCodec.encodePayloadGzip(cleanPayload)
        val stateRelPath = "states/rev-${UUID.randomUUID()}.json.gz"

        val stateReq = Request.Builder()
            .url(endpoint + stateRelPath)
            .header("Authorization", webDavAuth(cfg))
            .put(stateBytes.toRequestBody("application/gzip".toMediaType()))
            .build()
        executeSafe(stateReq, cfg.allowLanHttp).use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("上传同步状态失败（HTTP ${resp.code}）")
        }

        // 先落盘本设备独占的 v51-heads/<deviceId>.json.gz（先于 sync-meta-v2.json 提交，无并发覆盖且零滞后窗口）
        if (cleanPayload.hasV51FamilyData()) {
            ensureWebDavDir(endpoint + WEBDAV_V51_HEADS_PREFIX + "/", cfg)
            val ownHeadRelPath = "$WEBDAV_V51_HEADS_PREFIX/${configStore.deviceId}.json.gz"
            val ownHeadReq = Request.Builder()
                .url(endpoint + ownHeadRelPath)
                .header("Authorization", webDavAuth(cfg))
                .put(stateBytes.toRequestBody("application/gzip".toMediaType()))
                .build()
            executeSafe(ownHeadReq, cfg.allowLanHttp).use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("上传家庭成员扩展状态失败（HTTP ${resp.code}）")
            }
        }

        val now = System.currentTimeMillis()
        val summary = "${payload.children.size}位宝宝 · ${payload.careLogs.size}照护 · ${payload.vaccinations.size}疫苗 · ${payload.diary.size}日记 · ${allRefs.size}图"
        val newMeta = WebDavSyncMeta(
            version = 3,
            format = WebDavSyncMeta.FORMAT_SPLIT,
            updatedAt = now,
            deviceId = configStore.deviceId,
            summary = summary,
            zipFile = "",
            previousZipFile = null,
            stateFile = stateRelPath,
            previousStateFile = previousV2Snap?.meta?.stateFile?.takeIf { it.isNotBlank() },
        )
        val metaBytes = json.encodeToString(newMeta).toByteArray(Charsets.UTF_8)
        val metaBuilder = Request.Builder()
            .url(endpoint + META_V2_FILE)
            .header("Authorization", webDavAuth(cfg))
            .put(metaBytes.toRequestBody("application/json; charset=utf-8".toMediaType()))
        when {
            previousV2Snap == null -> metaBuilder.header("If-None-Match", "*")
            !previousV2Snap.etag.isNullOrBlank() -> metaBuilder.header("If-Match", previousV2Snap.etag)
        }
        val committed = executeSafe(metaBuilder.build(), cfg.allowLanHttp).use { resp ->
            if (resp.code == 412) false
            else if (resp.isSuccessful) true
            else throw IllegalStateException("提交同步元信息失败（HTTP ${resp.code}）")
        }
        if (!committed) {
            runCatching {
                executeSafe(
                    Request.Builder().url(endpoint + stateRelPath).header("Authorization", webDavAuth(cfg)).delete().build(),
                    cfg.allowLanHttp,
                ).close()
            }
            return UploadCommitResult(false, "", "")
        }

        var sidecarFailed = false
        if (cleanPayload.hasV39OnlyData()) {
            if (!putWebDavSidecarMonotonic(endpoint, cfg, WEBDAV_V39_SIDECAR, cleanPayload)) {
                sidecarFailed = true
            }
        }
        if (cleanPayload.hasV50VideoData()) {
            if (!putWebDavSidecarMonotonic(endpoint, cfg, WEBDAV_V50_VIDEO_SIDECAR, cleanPayload)) {
                sidecarFailed = true
            }
        }

        val obsoleteState = previousV2Snap?.meta?.previousStateFile
        if (!obsoleteState.isNullOrBlank() &&
            obsoleteState != stateRelPath &&
            obsoleteState != previousV2Snap.meta.stateFile &&
            WebDavSyncPolicy.isSafeRemoteStatePath(obsoleteState)
        ) {
            runCatching {
                executeSafe(
                    Request.Builder().url(endpoint + obsoleteState).header("Authorization", webDavAuth(cfg)).delete().build(),
                    cfg.allowLanHttp,
                ).close()
            }
        }

        return UploadCommitResult(true, summary, stateRelPath, sidecarFailed = sidecarFailed)
    }

    // ==================== 公开 API ====================
    suspend fun testConnection(cfg: WebDavConfig): Result<String> = withContext(Dispatchers.IO) {
        inTestConnection.set(true)
        try {
            runCatching {
                val endpoint = WebDavSyncPolicy.validateUrl(cfg.effectiveEndpoint, cfg.allowLanHttp).getOrThrow()
                val snap = when (cfg.provider) {
                    SyncProvider.WEBDAV -> {
                        ensureWebDavDir(endpoint, cfg)
                        fetchWebDavMeta(endpoint, cfg, META_V2_FILE) ?: fetchWebDavMeta(endpoint, cfg, META_FILE)
                    }
                    SyncProvider.QINIU_S3, SyncProvider.CUSTOM_S3 -> {
                        if (cfg.s3Bucket.isBlank()) throw IllegalArgumentException("请填写空间名（Bucket）")
                        checkS3Bucket(endpoint, cfg)
                        val v2Entries = listAllS3Objects(endpoint, cfg, HEADS_V2_PREFIX)
                            .filter { HEAD_V2_KEY_REGEX.matches(it.key) }
                        val v2Latest = v2Entries.mapNotNull { fetchS3Meta(endpoint, cfg, it.key) }.maxByOrNull { it.meta.updatedAt }
                        v2Latest ?: run {
                            val v1Entries = listAllS3Objects(endpoint, cfg, LEGACY_HEADS_PREFIX)
                                .filter { LEGACY_HEAD_KEY_REGEX.matches(it.key) }
                            val v1Latest = v1Entries.mapNotNull { fetchS3Meta(endpoint, cfg, it.key) }.maxByOrNull { it.meta.updatedAt }
                            v1Latest ?: fetchS3Meta(endpoint, cfg, META_FILE)
                        }
                    }
                }
                if (snap == null) "连接成功！${cfg.provider.label}已就绪（尚无云端记录）"
                else "连接成功！云端已有家人记录：${snap.meta.summary}"
            }
        } finally {
            inTestConnection.remove()
        }
    }

    suspend fun syncNow(isBackgroundAuto: Boolean = false): SyncResult {
        val cfg = configStore.load()
        if (!cfg.isConfigured) return SyncResult.Skipped("尚未配置云端同步")
        if (isBackgroundAuto && !cfg.autoSyncEnabled) return SyncResult.Skipped("自动同步已关闭")
        if (isBackgroundAuto && configStore.isSyncPaused()) return SyncResult.Skipped("同步已暂停")
        if (isBackgroundAuto && cfg.syncOnlyWifi && !isWifiConnected()) {
            return SyncResult.Skipped("仅在 Wi-Fi 下自动同步")
        }

        val token = configStore.currentTargetToken()
        if (!isBackgroundAuto && configStore.isSyncPaused()) {
            synchronized(inFlightLock) {
                configStore.setSyncPaused(token, false)
                _syncStatus.value = SyncFreshnessPolicy.onResumed(_syncStatus.value, token)
            }
        }
        val deferred = synchronized(inFlightLock) {
            val existing = inFlight
            if (existing != null && existing.second == token && existing.third.isActive) {
                existing.third
            } else {
                val myAttemptId = attemptSeq.incrementAndGet()
                val created = syncScope.async {
                    runSyncAttempt(myAttemptId, token, isBackgroundAuto)
                }
                inFlight = Triple(myAttemptId, token, created)
                created
            }
        }
        return try {
            deferred.await()
        } catch (_: TargetChangedCancellationException) {
            SyncResult.Skipped("云同步目标已切换")
        } catch (_: UserPausedCancellationException) {
            SyncResult.Skipped("同步已暂停，下次将按文件断点继续")
        }
    }

    private suspend fun runSyncAttempt(attemptId: Long, token: SyncTargetToken, isBackgroundAuto: Boolean): SyncResult {
        return try {
            syncMutex.withLock {
                val activeCfg = configStore.load()
                if (!activeCfg.isConfigured || !configStore.isCurrentToken(token)) {
                    return@withLock SyncResult.Skipped("尚未配置云端同步")
                }
                if (isBackgroundAuto && !activeCfg.autoSyncEnabled) {
                    return@withLock SyncResult.Skipped("自动同步已关闭")
                }
                backupManager.recoverPendingRestoreIfNeeded(
                    onRolledForward = { invalidateCursorsAfterCrashRecovery() },
                )
                if (isBackgroundAuto && activeCfg.syncOnlyWifi && !isWifiConnected()) {
                    return@withLock SyncResult.Skipped("仅在 Wi-Fi 下自动同步")
                }
                val endpoint = WebDavSyncPolicy.validateUrl(activeCfg.effectiveEndpoint, activeCfg.allowLanHttp)
                    .getOrElse {
                        val msg = it.message ?: "地址非法"
                        synchronized(inFlightLock) {
                            if (inFlight?.first == attemptId && !configStore.isSyncPaused()) {
                                _syncStatus.value = SyncFreshnessPolicy.onFailed(_syncStatus.value, token, msg)
                            }
                        }
                        return@withLock SyncResult.Error(msg)
                    }

                // 原子校验并激活本次尝试：若期间已被暂停或已有更新的尝试取代，立即退出，杜绝旧尝试覆盖 SYNCING/PAUSED
                val activated = synchronized(inFlightLock) {
                    if (inFlight?.first != attemptId || !configStore.isCurrentToken(token) || configStore.isSyncPaused()) {
                        false
                    } else {
                        activeSyncAttemptId = attemptId
                        _isSyncing.value = true
                        _syncStatus.value = SyncFreshnessPolicy.onSyncStarted(_syncStatus.value, token)
                        true
                    }
                }
                if (!activated) {
                    return@withLock if (configStore.isSyncPaused()) {
                        SyncResult.Skipped("同步已暂停")
                    } else {
                        SyncResult.Skipped("同步已被新请求取代")
                    }
                }
                try {
                    val outcome = if (activeCfg.provider == SyncProvider.QINIU_S3 || activeCfg.provider == SyncProvider.CUSTOM_S3) {
                        syncS3Split(endpoint, activeCfg, token, isBackgroundAuto)
                    } else {
                        syncWebDavSplit(endpoint, activeCfg, token)
                    }
                    when (outcome) {
                        is InternalSyncOutcome.Verified -> {
                            synchronized(inFlightLock) {
                                if (activeSyncAttemptId == attemptId && configStore.isCurrentToken(token) && !configStore.isSyncPaused()) {
                                    prefs?.setSyncProtocolLevel(CURRENT_SYNC_PROTOCOL_LEVEL)
                                    if (configStore.recordVerifiedCheckpoint(token, outcome.result.syncedAt, outcome.verifiedFingerprint)) {
                                        if (outcome.verifiedMutationGen >= 0L) {
                                            configStore.recordVerifiedMutationGeneration(token, outcome.verifiedMutationGen)
                                            _verifiedMutationGen.value = outcome.verifiedMutationGen
                                        }
                                        _syncStatus.value = SyncFreshnessPolicy.onVerifiedSuccess(
                                            current = _syncStatus.value,
                                            token = token,
                                            verifiedAt = outcome.result.syncedAt,
                                            verifiedFingerprint = outcome.verifiedFingerprint,
                                            message = outcome.result.message,
                                        )
                                    }
                                }
                            }
                        }
                        is InternalSyncOutcome.Partial -> {
                            updateSyncStatusForAttempt(attemptId) { cur ->
                                configStore.clearVerifiedMutationGeneration(token)
                                if (configStore.isCurrentToken(token)) {
                                    _verifiedMutationGen.value = -1L
                                }
                                SyncFreshnessPolicy.onPartialRead(cur, token, outcome.partialMessage)
                            }
                        }
                        is InternalSyncOutcome.Skipped -> {
                            updateSyncStatusForAttempt(attemptId) { cur -> SyncFreshnessPolicy.onSkippedOrCancelled(cur, token) }
                        }
                        is InternalSyncOutcome.Failed -> {
                            updateSyncStatusForAttempt(attemptId) { cur -> SyncFreshnessPolicy.onFailed(cur, token, outcome.result.message) }
                        }
                    }
                    outcome.result
                } catch (_: TargetChangedCancellationException) {
                    updateSyncStatusForAttempt(attemptId) { cur -> SyncFreshnessPolicy.onSkippedOrCancelled(cur, token) }
                    SyncResult.Skipped("云同步目标已切换")
                } catch (_: UserPausedCancellationException) {
                    updateSyncStatusForAttempt(attemptId) { cur -> SyncFreshnessPolicy.onPaused(cur, token) }
                    SyncResult.Skipped("同步已暂停，下次将按文件断点继续")
                } catch (e: CancellationException) {
                    if (configStore.isSyncPaused()) {
                        updateSyncStatusForAttempt(attemptId) { cur -> SyncFreshnessPolicy.onPaused(cur, token) }
                        SyncResult.Skipped("同步已暂停，下次将按文件断点继续")
                    } else {
                        updateSyncStatusForAttempt(attemptId) { cur -> SyncFreshnessPolicy.onSkippedOrCancelled(cur, token) }
                        throw e
                    }
                } catch (t: Throwable) {
                    if (!configStore.isCurrentToken(token)) {
                        updateSyncStatusForAttempt(attemptId) { cur -> SyncFreshnessPolicy.onSkippedOrCancelled(cur, token) }
                        SyncResult.Skipped("云同步目标已切换")
                    } else if (configStore.isSyncPaused()) {
                        updateSyncStatusForAttempt(attemptId) { cur -> SyncFreshnessPolicy.onPaused(cur, token) }
                        SyncResult.Skipped("同步已暂停，下次将按文件断点继续")
                    } else {
                        val msg = t.message ?: "同步失败"
                        updateSyncStatusForAttempt(attemptId) { cur -> SyncFreshnessPolicy.onFailed(cur, token, msg) }
                        SyncResult.Error(msg)
                    }
                } finally {
                    synchronized(inFlightLock) {
                        if (activeSyncAttemptId == attemptId) {
                            activeSyncAttemptId = 0L
                            _isSyncing.value = false
                        }
                    }
                }
            }
        } finally {
            synchronized(inFlightLock) {
                if (inFlight?.first == attemptId) {
                    inFlight = null
                }
            }
        }
    }

    private fun updateSyncStatusForAttempt(attemptId: Long, transform: (SyncTargetStatus) -> SyncTargetStatus) {
        synchronized(inFlightLock) {
            if (activeSyncAttemptId != attemptId) return
            _syncStatus.value = transform(_syncStatus.value)
        }
    }

    private suspend fun syncWebDavSplit(
        endpoint: String,
        cfg: WebDavConfig,
        token: SyncTargetToken,
    ): InternalSyncOutcome {
        // 稳态空闲轮询不预先发 MKCOL（节省 50% 空闲 HTTP 请求），仅在首次建目录或写提交前按需创建
        repeat(3) { attempt ->
            val stagingRoot = File(context.cacheDir, "family_sync_stage_${UUID.randomUUID()}")
            try {
                stagingRoot.mkdirs()
                val genBeforeSync = prefs?.localMutationGeneration?.value ?: -1L
                val protocolUpgraded = (prefs?.syncProtocolLevel() ?: CURRENT_SYNC_PROTOCOL_LEVEL) < CURRENT_SYNC_PROTOCOL_LEVEL
                val remoteV2Snap = fetchWebDavMeta(endpoint, cfg, META_V2_FILE)
                val v51HeadsListing = propfindWebDavV51Heads(endpoint, cfg)
                val v51HeadsUnchanged = v51HeadsListing is V51HeadsListing.Ready &&
                    v51HeadsListing.digest == configStore.lastSyncedV51HeadsDigest()
                if (!protocolUpgraded &&
                    v51HeadsUnchanged &&
                    remoteV2Snap != null &&
                    remoteV2Snap.meta.isSplit &&
                    !configStore.shouldForceReuploadPhotos() &&
                    genBeforeSync >= 0L &&
                    genBeforeSync == configStore.lastVerifiedMutationGeneration() &&
                    remoteV2Snap.meta.revisionKey.isNotBlank() &&
                    remoteV2Snap.meta.revisionKey == configStore.lastSyncedRemoteZip()
                ) {
                    val now = System.currentTimeMillis()
                    val cachedFp = configStore.lastSyncedLocalFingerprint()
                    configStore.updateLastSyncAt(token, now)
                    return InternalSyncOutcome.Verified(
                        result = SyncResult.Success("已是最新，与家人数据一致", now),
                        verifiedFingerprint = cachedFp,
                        verifiedMutationGen = genBeforeSync,
                    )
                }

                val localPayload = backupManager.buildPayload()
                val localFp = computeLocalFingerprint(localPayload)
                val missingLocal = backupManager.missingReferencedPhotos(localPayload) +
                    backupManager.missingReferencedVideos(localPayload) +
                    backupManager.missingReferencedAvatars(localPayload)
                val allExistingMedia = backupManager.existingReferencedPhotos(localPayload) +
                    backupManager.existingReferencedVideos(localPayload) +
                    backupManager.existingReferencedAvatars(localPayload)
                val unuploadedLocal = allExistingMedia - configStore.uploadedPhotos()

                if (!protocolUpgraded &&
                    v51HeadsUnchanged &&
                    remoteV2Snap != null &&
                    remoteV2Snap.meta.isSplit &&
                    missingLocal.isEmpty() &&
                    unuploadedLocal.isEmpty() &&
                    WebDavSyncPolicy.canSkipDownload(
                        remoteZipFile = remoteV2Snap.meta.revisionKey,
                        lastSyncedRemoteZip = configStore.lastSyncedRemoteZip(),
                        localFingerprint = localFp,
                        lastSyncedLocalFingerprint = configStore.lastSyncedLocalFingerprint(),
                    )
                ) {
                    val now = System.currentTimeMillis()
                    configStore.updateLastSyncAt(token, now)
                    return InternalSyncOutcome.Verified(
                        result = SyncResult.Success("已是最新，与家人数据一致", now),
                        verifiedFingerprint = localFp,
                        verifiedMutationGen = genBeforeSync,
                    )
                }

                if (remoteV2Snap == null) {
                    ensureWebDavDir(endpoint, cfg)
                    // 首次从旧版 sync-meta.json 迁移：保留旧版文件不动以兼容未升级的旧端，写入独立 sync-meta-v2.json
                    val legacySnap = fetchWebDavMeta(endpoint, cfg, META_FILE)
                    val migratedRevisions = mutableListOf<String>()
                    var usedLegacyFallback = false
                    if (legacySnap != null && !legacySnap.meta.isSplit) {
                        val recovered = downloadLegacyZipWithFallback(endpoint, cfg, legacySnap.meta, stagingRoot)
                        if (recovered != null) {
                            ensureTokenCurrent(token)
                            usedLegacyFallback = recovered.first != legacySnap.meta.zipFile
                            backupManager.reconcileAndApplyRemoteMerge(recovered.second.payload, recovered.second.stagedPhotosDir)
                            migratedRevisions.add(recovered.first)
                        } else if (legacySnap.meta.zipFile.isNotBlank()) {
                            return InternalSyncOutcome.Failed(
                                SyncResult.Error("旧版云端备份暂不可读，已保护原数据未覆盖，请稍后重试"),
                            )
                        }
                    }
                    ensureTokenCurrent(token)
                    val genBeforeFreshLocal = prefs?.localMutationGeneration?.value ?: -1L
                    val freshLocal = backupManager.buildPayload()
                    val freshFp = computeLocalFingerprint(freshLocal)
                    val commit = uploadWebDavSplitSnapshot(endpoint, cfg, token, freshLocal, null)
                    if (!commit.committed && attempt < 2) return@repeat
                    if (!commit.committed) {
                        return InternalSyncOutcome.Failed(SyncResult.Error("另一位家人正在同时同步，请稍后重试"))
                    }
                    val now = System.currentTimeMillis()
                    val isPartialCommit = usedLegacyFallback || commit.sidecarFailed
                    if (!isPartialCommit) {
                        // 仅确认本次自己成功写入的 head（绝不盲目确认上传窗口期间其他设备并发写入的新 head）
                        val ownHeadKey = "$WEBDAV_V51_HEADS_PREFIX/${configStore.deviceId}.json.gz"
                        val ackEntries = linkedMapOf<String, String>()
                        if (freshLocal.hasV51FamilyData()) {
                            val afterHeads = propfindWebDavV51Heads(endpoint, cfg)
                            if (afterHeads is V51HeadsListing.Ready) {
                                afterHeads.entries[ownHeadKey]?.let { ackEntries[ownHeadKey] = it }
                            }
                        }
                        configStore.saveLastSyncedV51HeadsDigest(token, V51HeadsListing.Ready.computeDigest(ackEntries))
                        configStore.recordSyncedState(token, commit.revisionKey, freshFp, now, migratedRevisions)
                    }
                    val prefix = if (legacySnap != null) "已升级轻量增量同步" else "首次云同步完成"
                    val success = SyncResult.Success("$prefix：${commit.summary}", now)
                    return if (isPartialCommit) {
                        InternalSyncOutcome.Partial(
                            success,
                            if (commit.sidecarFailed) "扩展边车写入未完成，下次同步将自动补写" else "部分旧版备份不可读，已回退恢复",
                        )
                    } else {
                        InternalSyncOutcome.Verified(success, freshFp, verifiedMutationGen = genBeforeFreshLocal)
                    }
                } else {
                    val recoveredState = downloadSplitStateWithFallback(endpoint, cfg, remoteV2Snap.meta)
                        ?: return InternalSyncOutcome.Failed(
                            SyncResult.Error("远端状态文件暂时不可用，已保护云端备份不覆盖，请稍后重试"),
                        )
                    if (v51HeadsListing !is V51HeadsListing.Ready) {
                        return InternalSyncOutcome.Failed(
                            SyncResult.Error("远端家庭成员扩展目录暂时不可读，已保护云端数据未覆盖，请稍后重试"),
                        )
                    }
                    val (resolvedStateKey, rawRemotePayload) = recoveredState
                    val sidecarRes = fetchWebDavSidecar(endpoint, cfg, WEBDAV_V39_SIDECAR)
                    val videoSidecarRes = fetchWebDavSidecar(endpoint, cfg, WEBDAV_V50_VIDEO_SIDECAR)
                    val legacyV51SidecarRes = fetchWebDavSidecar(endpoint, cfg, WEBDAV_V51_FAMILY_SIDECAR)
                    if (sidecarRes is SidecarFetchResult.Failed ||
                        videoSidecarRes is SidecarFetchResult.Failed ||
                        legacyV51SidecarRes is SidecarFetchResult.Failed
                    ) {
                        return InternalSyncOutcome.Failed(
                            SyncResult.Error("远端扩展状态文件暂时不可读，已保护云端数据未覆盖，请稍后重试"),
                        )
                    }
                    var remotePayload = if (sidecarRes is SidecarFetchResult.Present) {
                        FamilySyncMerger.merge(rawRemotePayload, sidecarRes.payload).merged
                    } else {
                        rawRemotePayload
                    }
                    if (videoSidecarRes is SidecarFetchResult.Present) {
                        remotePayload = FamilySyncMerger.merge(remotePayload, videoSidecarRes.payload).merged
                    }
                    if (legacyV51SidecarRes is SidecarFetchResult.Present) {
                        remotePayload = FamilySyncMerger.merge(remotePayload, legacyV51SidecarRes.payload).merged
                    }
                    val ownV51HeadKey = "$WEBDAV_V51_HEADS_PREFIX/${configStore.deviceId}.json.gz"
                    var ownRemoteV51Payload: BackupPayload? = null
                    for (headRelPath in v51HeadsListing.headFiles) {
                        val headRes = fetchWebDavSidecar(endpoint, cfg, headRelPath)
                        when (headRes) {
                            is SidecarFetchResult.Failed -> return InternalSyncOutcome.Failed(
                                SyncResult.Error("远端家庭成员扩展状态暂时不可读，已保护云端数据未覆盖，请稍后重试"),
                            )
                            is SidecarFetchResult.Present -> {
                                if (headRelPath == ownV51HeadKey) ownRemoteV51Payload = headRes.payload
                                remotePayload = FamilySyncMerger.merge(remotePayload, headRes.payload).merged
                            }
                            SidecarFetchResult.NotFound -> Unit
                        }
                    }

                    ensureTokenCurrent(token)
                    val mergeRes = backupManager.reconcileAndApplyRemoteMerge(remotePayload, null)
                    val postMergeSemanticSig = FamilySyncMerger.semanticSignature(mergeRes.merged)
                    val stillMissing = backupManager.missingReferencedPhotos(mergeRes.merged) +
                        backupManager.missingReferencedVideos(mergeRes.merged) +
                        backupManager.missingReferencedAvatars(mergeRes.merged)
                    ensureTokenCurrent(token)
                    val (downloadedPhotos, failedPhotoDownloads) = downloadMissingPhotos(endpoint, cfg, token, stillMissing)

                    ensureTokenCurrent(token)
                    val genBeforeFinalSnapshot = prefs?.localMutationGeneration?.value ?: -1L
                    val finalLocal = backupManager.buildPayload()
                    val finalFp = computeLocalFingerprint(finalLocal)
                    val localEditedDuringDownload = FamilySyncMerger.semanticSignature(finalLocal) != postMergeSemanticSig
                    val allFinalMedia = backupManager.existingReferencedPhotos(finalLocal) +
                        backupManager.existingReferencedVideos(finalLocal) +
                        backupManager.existingReferencedAvatars(finalLocal)
                    val hasUnuploaded = (allFinalMedia - configStore.uploadedPhotos()).isNotEmpty()
                    val usedFallbackState = resolvedStateKey != remoteV2Snap.meta.stateFile
                    val v39SidecarStale = finalLocal.hasV39OnlyData() && (
                        sidecarRes !is SidecarFetchResult.Present ||
                            FamilySyncMerger.merge(sidecarRes.payload, finalLocal).localNeedsUpdate
                        )
                    val v50SidecarStale = finalLocal.hasV50VideoData() && (
                        videoSidecarRes !is SidecarFetchResult.Present ||
                            FamilySyncMerger.merge(videoSidecarRes.payload, finalLocal).localNeedsUpdate
                        )
                    val v51SidecarStale = finalLocal.hasV51FamilyData() && (
                        ownRemoteV51Payload == null ||
                            FamilySyncMerger.merge(ownRemoteV51Payload, finalLocal).localNeedsUpdate
                        )
                    val needsSidecarBackfill = v39SidecarStale || v50SidecarStale || v51SidecarStale
                    val isPartialRead = usedFallbackState || failedPhotoDownloads > 0

                    if (mergeRes.remoteNeedsUpdate || localEditedDuringDownload || hasUnuploaded || usedFallbackState || needsSidecarBackfill) {
                        ensureTokenCurrent(token)
                        ensureWebDavDir(endpoint, cfg)
                        val commit = uploadWebDavSplitSnapshot(endpoint, cfg, token, finalLocal, remoteV2Snap)
                        if (!commit.committed && attempt < 2) return@repeat
                        if (!commit.committed) {
                            return InternalSyncOutcome.Failed(SyncResult.Error("另一位家人正在同时同步，请稍后重试"))
                        }
                        val now = System.currentTimeMillis()
                        val isPartialOverall = isPartialRead || commit.sidecarFailed
                        if (!isPartialOverall) {
                            // 仅确认本次已实际读取合并的远端 head + 自己刚写入的 head，防漏读并发新 head
                            val ackEntries = v51HeadsListing.entries.toMutableMap()
                            if (finalLocal.hasV51FamilyData()) {
                                val afterHeads = propfindWebDavV51Heads(endpoint, cfg)
                                if (afterHeads is V51HeadsListing.Ready) {
                                    afterHeads.entries[ownV51HeadKey]?.let { ackEntries[ownV51HeadKey] = it }
                                }
                            }
                            configStore.saveLastSyncedV51HeadsDigest(token, V51HeadsListing.Ready.computeDigest(ackEntries))
                            configStore.recordSyncedState(token, commit.revisionKey, finalFp, now, listOf(resolvedStateKey))
                        }
                        val verb = if (mergeRes.localNeedsUpdate || downloadedPhotos > 0) "已双向合并" else "已增量同步"
                        val success = SyncResult.Success("$verb：${commit.summary}", now)
                        return if (isPartialOverall) {
                            InternalSyncOutcome.Partial(
                                success,
                                when {
                                    failedPhotoDownloads > 0 -> "有 ${failedPhotoDownloads} 个媒体文件暂未下载成功"
                                    commit.sidecarFailed -> "扩展边车写入未完成，下次同步将自动补写"
                                    else -> "远端最新快照缺失，已回退旧快照合并"
                                },
                            )
                        } else {
                            InternalSyncOutcome.Verified(success, finalFp, verifiedMutationGen = genBeforeFinalSnapshot)
                        }
                    } else {
                        val now = System.currentTimeMillis()
                        if (!isPartialRead) {
                            configStore.saveLastSyncedV51HeadsDigest(token, v51HeadsListing.digest)
                            configStore.recordSyncedState(token, remoteV2Snap.meta.revisionKey, finalFp, now, listOf(resolvedStateKey))
                        }
                        val msg = when {
                            failedPhotoDownloads > 0 -> "记录已合并，但有 ${failedPhotoDownloads} 个媒体文件暂未下载成功"
                            mergeRes.localNeedsUpdate || downloadedPhotos > 0 ->
                                "已同步家人新记录（共 ${finalLocal.careLogs.size} 条照护、${finalLocal.diary.size} 篇日记）"
                            else -> "已是最新，与家人数据一致"
                        }
                        val success = SyncResult.Success(msg, now)
                        return if (isPartialRead) {
                            InternalSyncOutcome.Partial(success, msg)
                        } else {
                            InternalSyncOutcome.Verified(success, finalFp, verifiedMutationGen = genBeforeFinalSnapshot)
                        }
                    }
                }
            } finally {
                stagingRoot.deleteRecursively()
            }
        }
        return InternalSyncOutcome.Failed(SyncResult.Error("同步未完成，请稍后重试"))
    }

    /**
     * S3 / 七牛云分离增量双向合并：
     * - 空闲无变动：仅 1 次 ListObjectsV2(heads-v2/) ETag 短路返回；
     * - 仅在成功读取并合并某设备 stateFile 后才确认其 ETag（失败时下次自动重试）；
     * - 保留按天低频发现旧版 heads/（兼容迟到升级的旧端）并验证恢复成功后再清理旧大包；
     * - 按天保守回收云端无任何快照引用的已删照片（带 24h 安全期），防止存储长期堆积。
     */
    private suspend fun syncS3Split(
        endpoint: String,
        cfg: WebDavConfig,
        token: SyncTargetToken,
        isBackgroundAuto: Boolean,
    ): InternalSyncOutcome {
        val myDeviceId = configStore.deviceId
        val ownHeadV2Key = "$HEADS_V2_PREFIX/$myDeviceId.json"
        val todayEpochDay = LocalDate.now().toEpochDay()
        val genBeforeSync = prefs?.localMutationGeneration?.value ?: -1L
        val protocolUpgraded = (prefs?.syncProtocolLevel() ?: CURRENT_SYNC_PROTOCOL_LEVEL) < CURRENT_SYNC_PROTOCOL_LEVEL

        val v2HeadList = listAllS3ObjectsWithMeta(endpoint, cfg, HEADS_V2_PREFIX)
        val v2HeadEntries = v2HeadList.entries.filter { HEAD_V2_KEY_REGEX.matches(it.key) }
        val remoteHeadEtags = v2HeadEntries.associate { it.key to it.etag }
        val knownHeadEtags = configStore.knownHeadEtags()
        val processedRevisions = configStore.processedRemoteZips()

        // 手动同步或跨自然日时执行一次旧版目录检查（每天仅 1 次 LIST）；照片 GC 仅在有媒体删除或满 7 天时触发，省去无删图日额外 LIST/GET
        val needsLegacyCheck = !isBackgroundAuto || todayEpochDay > configStore.lastLegacyCheckDay()
        val lastGcDay = configStore.lastPhotoGcDay()
        val needsDailyPhotoGc = (prefs?.hasPendingMediaDeleteForGc() == true && todayEpochDay > lastGcDay) ||
            (lastGcDay > 0L && (todayEpochDay - lastGcDay) >= 7L) ||
            (lastGcDay == 0L && !isBackgroundAuto)

        // 零读库极速短路：远端 ETag 未变 + 本地变更代次未变 + 无 GC/旧版检查/强制重传/协议升级 -> 0 次业务表查询与 0 次磁盘 stat()
        if (!protocolUpgraded &&
            v2HeadList.complete &&
            !needsDailyPhotoGc &&
            !needsLegacyCheck &&
            !configStore.shouldForceReuploadPhotos() &&
            genBeforeSync >= 0L &&
            genBeforeSync == configStore.lastVerifiedMutationGeneration() &&
            remoteHeadEtags.isNotEmpty() &&
            remoteHeadEtags.values.all { it.isNotBlank() } &&
            remoteHeadEtags == knownHeadEtags
        ) {
            val now = System.currentTimeMillis()
            val cachedFp = configStore.lastSyncedLocalFingerprint()
            configStore.updateLastSyncAt(token, now)
            return InternalSyncOutcome.Verified(
                result = SyncResult.Success("已是最新，与家人数据一致", now),
                verifiedFingerprint = cachedFp,
                verifiedMutationGen = genBeforeSync,
            )
        }

        val initialLocal = backupManager.buildPayload()
        val initialFp = computeLocalFingerprint(initialLocal)
        val initialMissingLocal = backupManager.missingReferencedPhotos(initialLocal) +
            backupManager.missingReferencedVideos(initialLocal) +
            backupManager.missingReferencedAvatars(initialLocal)
        val allInitialMedia = backupManager.existingReferencedPhotos(initialLocal) +
            backupManager.existingReferencedVideos(initialLocal) +
            backupManager.existingReferencedAvatars(initialLocal)
        val initialUnuploaded = if (!configStore.shouldForceReuploadPhotos() && configStore.isPhotosSeededFromRemote()) {
            allInitialMedia - configStore.uploadedPhotos()
        } else {
            allInitialMedia
        }

        // 1 次请求极速短路
        if (!protocolUpgraded && v2HeadList.complete && !needsDailyPhotoGc && WebDavSyncPolicy.canShortCircuitHeadList(
                remoteHeadEtags = remoteHeadEtags,
                knownHeadEtags = knownHeadEtags,
                localFingerprint = initialFp,
                lastSyncedLocalFingerprint = configStore.lastSyncedLocalFingerprint(),
                hasMissingLocalPhotos = initialMissingLocal.isNotEmpty(),
                hasUnuploadedLocalPhotos = initialUnuploaded.isNotEmpty(),
                needsLegacyCheck = needsLegacyCheck,
            )
        ) {
            val now = System.currentTimeMillis()
            configStore.updateLastSyncAt(token, now)
            return InternalSyncOutcome.Verified(
                result = SyncResult.Success("已是最新，与家人数据一致", now),
                verifiedFingerprint = initialFp,
                verifiedMutationGen = genBeforeSync,
            )
        }

        // 仅 GET ETag 有变动（或首次见到）的 v2 head，但先不确认 ETag，待其状态成功应用后再确认
        val acknowledgedEtags = knownHeadEtags.filterKeys { it in remoteHeadEtags }.toMutableMap()
        val fetchedV2Heads = mutableListOf<Pair<S3ObjectEntry, RemoteMetaSnapshot>>()
        var unreadableV2Heads = if (v2HeadList.complete) 0 else 1
        var usedFallbackState = false
        for (entry in v2HeadEntries) {
            val cachedEtag = knownHeadEtags[entry.key]
            val headChanged = protocolUpgraded || entry.etag.isBlank() || entry.etag != cachedEtag
            if (headChanged) {
                val snap = fetchS3Meta(endpoint, cfg, entry.key)
                if (snap == null) {
                    unreadableV2Heads++
                    acknowledgedEtags.remove(entry.key)
                    continue
                }
                fetchedV2Heads.add(entry to snap)
            }
        }

        // 兼容迁移：按天低频或手动检查旧版 heads/ 与 sync-meta.json
        val legacyHeads = mutableListOf<RemoteMetaSnapshot>()
        var legacyMetaSnap: RemoteMetaSnapshot? = null
        var unreadableLegacyHeads = 0
        if (needsLegacyCheck) {
            val legacyList = listAllS3ObjectsWithMeta(endpoint, cfg, LEGACY_HEADS_PREFIX)
            if (!legacyList.complete) unreadableLegacyHeads++
            val legacyEntries = legacyList.entries.filter { LEGACY_HEAD_KEY_REGEX.matches(it.key) }
            for (entry in legacyEntries) {
                val snap = fetchS3Meta(endpoint, cfg, entry.key)
                if (snap == null) {
                    unreadableLegacyHeads++
                    continue
                }
                legacyHeads.add(snap)
            }
            val rootMeta = fetchS3Meta(endpoint, cfg, META_FILE)
            if (rootMeta != null) {
                legacyMetaSnap = rootMeta
                if (legacyHeads.none { it.headRelKey == META_FILE }) {
                    legacyHeads.add(rootMeta)
                }
            }
        }

        var anyLocalUpdated = false
        var anyLegacyImported = false
        var anyRemoteMissingOurData = v2HeadEntries.isEmpty()
        var lastMergedSemanticSig: String? = null
        val newlyProcessed = mutableListOf<String>()

        // 1. 合并所有变动且未处理的新版 v2 轻量状态包（失败时不确认该 head 的 ETag，下次自动重试）
        for ((entry, snap) in fetchedV2Heads.sortedBy { it.second.meta.updatedAt }) {
            if (!snap.meta.isSplit) {
                unreadableV2Heads++
                acknowledgedEtags.remove(entry.key)
                continue
            }
            if (!protocolUpgraded && snap.meta.revisionKey in processedRevisions) {
                if (entry.etag.isNotBlank()) acknowledgedEtags[entry.key] = entry.etag
                continue
            }
            val recovered = downloadSplitStateWithFallback(endpoint, cfg, snap.meta)
            if (recovered == null) {
                unreadableV2Heads++
                acknowledgedEtags.remove(entry.key)
                anyRemoteMissingOurData = true
                continue
            }
            val (resolvedStateKey, remotePayload) = recovered
            ensureTokenCurrent(token)
            val mergeRes = backupManager.reconcileAndApplyRemoteMerge(remotePayload, null)
            if (mergeRes.localNeedsUpdate) anyLocalUpdated = true
            if (mergeRes.remoteNeedsUpdate) anyRemoteMissingOurData = true
            val healPaths = remotePayload.omittedPhotos.filter { rel ->
                backupManager.photoFileOrNull(rel)?.exists() == true
            }
            if (healPaths.isNotEmpty()) {
                configStore.unmarkPhotosUploaded(token, healPaths)
                anyRemoteMissingOurData = true
            }
            lastMergedSemanticSig = FamilySyncMerger.semanticSignature(mergeRes.merged)
            newlyProcessed.add(resolvedStateKey)
            if (resolvedStateKey == snap.meta.stateFile) {
                newlyProcessed.add(snap.meta.revisionKey)
                if (entry.etag.isNotBlank()) acknowledgedEtags[entry.key] = entry.etag
            } else {
                // 主状态 404 回退到 previousStateFile 时暂不锁死 ETag，并标记本次为部分读取
                usedFallbackState = true
                acknowledgedEtags.remove(entry.key)
                anyRemoteMissingOurData = true
            }
        }

        // 2. 合并尚未处理过的旧版全量 ZIP（支持回退 previousZipFile，仅记录成功恢复的头）
        val recoveredLegacyHeadKeys = mutableSetOf<String>()
        for (snap in legacyHeads.sortedBy { it.meta.updatedAt }) {
            if (snap.meta.isSplit) continue
            if (snap.meta.zipFile.isBlank() || snap.meta.zipFile in processedRevisions) {
                recoveredLegacyHeadKeys.add(snap.headRelKey)
                continue
            }
            val stagingRoot = File(context.cacheDir, "family_sync_stage_${UUID.randomUUID()}")
            try {
                stagingRoot.mkdirs()
                val recovered = downloadLegacyZipWithFallback(endpoint, cfg, snap.meta, stagingRoot)
                if (recovered == null) {
                    unreadableLegacyHeads++
                    anyRemoteMissingOurData = true
                    continue
                }
                val (resolvedZipKey, staged) = recovered
                val usedPrimaryZip = resolvedZipKey == snap.meta.zipFile
                if (!usedPrimaryZip) {
                    usedFallbackState = true
                }
                ensureTokenCurrent(token)
                val mergeRes = backupManager.reconcileAndApplyRemoteMerge(staged.payload, staged.stagedPhotosDir)
                if (mergeRes.localNeedsUpdate) {
                    anyLocalUpdated = true
                    anyLegacyImported = true
                }
                if (mergeRes.remoteNeedsUpdate) anyRemoteMissingOurData = true
                lastMergedSemanticSig = FamilySyncMerger.semanticSignature(mergeRes.merged)
                newlyProcessed.add(resolvedZipKey)
                if (usedPrimaryZip) {
                    newlyProcessed.add(snap.meta.zipFile)
                    recoveredLegacyHeadKeys.add(snap.headRelKey)
                } else {
                    anyRemoteMissingOurData = true
                }
            } finally {
                stagingRoot.deleteRecursively()
            }
        }

        // 3. 按需增量下载本机仍缺失的照片、短视频与成员头像（仅拉缺失项，每个文件一生只下 1 次）
        ensureTokenCurrent(token)
        val postMergeLocal = backupManager.buildPayload()
        val missingAfterMerge = backupManager.missingReferencedPhotos(postMergeLocal) +
            backupManager.missingReferencedVideos(postMergeLocal) +
            backupManager.missingReferencedAvatars(postMergeLocal)
        val (downloadedPhotos, failedPhotoDownloads) = if (missingAfterMerge.isNotEmpty()) {
            downloadMissingPhotos(endpoint, cfg, token, missingAfterMerge)
        } else {
            0 to 0
        }
        if (downloadedPhotos > 0) anyLocalUpdated = true

        ensureTokenCurrent(token)
        val genBeforeFinalSnapshot = prefs?.localMutationGeneration?.value ?: -1L
        val finalLocal = backupManager.buildPayload()
        val finalFp = computeLocalFingerprint(finalLocal)
        val localEditedDuringSync = (lastMergedSemanticSig != null &&
            FamilySyncMerger.semanticSignature(finalLocal) != lastMergedSemanticSig) ||
            (genBeforeFinalSnapshot >= 0L && genBeforeSync >= 0L && genBeforeFinalSnapshot != genBeforeSync)
        val localChangedSinceLastSync = finalFp != configStore.lastSyncedLocalFingerprint() ||
            initialFp != configStore.lastSyncedLocalFingerprint()
        val hasOwnV2Head = ownHeadV2Key in remoteHeadEtags
        val allFinalMedia = backupManager.existingReferencedPhotos(finalLocal) +
            backupManager.existingReferencedVideos(finalLocal) +
            backupManager.existingReferencedAvatars(finalLocal)
        val hasUnuploadedAfterMerge = if (!configStore.shouldForceReuploadPhotos() && configStore.isPhotosSeededFromRemote()) {
            (allFinalMedia - configStore.uploadedPhotos()).isNotEmpty()
        } else {
            allFinalMedia.isNotEmpty()
        }

        val needsPublishOwnHead = !hasOwnV2Head ||
            anyRemoteMissingOurData ||
            anyLegacyImported ||
            localChangedSinceLastSync ||
            localEditedDuringSync ||
            hasUnuploadedAfterMerge

        var publishedResult: SplitPublishResult? = null
        if (needsPublishOwnHead) {
            ensureTokenCurrent(token)
            val ownFetchedSnap = fetchedV2Heads.firstOrNull { it.second.headRelKey == ownHeadV2Key }?.second
            val prevOwnState = ownFetchedSnap?.meta?.stateFile?.takeIf { it.isNotBlank() }
                ?: configStore.lastOwnStateFile().takeIf { it.isNotBlank() }
            val obsoleteOwnState = ownFetchedSnap?.meta?.previousStateFile?.takeIf { it.isNotBlank() }
                ?: configStore.lastOwnPreviousStateFile().takeIf { it.isNotBlank() }

            val pub = publishS3SplitHead(
                endpoint = endpoint,
                cfg = cfg,
                token = token,
                payload = finalLocal,
                previousOwnStateFile = prevOwnState,
                obsoleteOwnStateFile = obsoleteOwnState,
            )
            publishedResult = pub
            if (pub.headEtag.isNotBlank()) {
                acknowledgedEtags[pub.headRelKey] = pub.headEtag
            } else {
                acknowledgedEtags.remove(pub.headRelKey)
            }
        }

        // 4. 仅在确认恢复成功且新版 split head 已安全落云端后，清理本设备遗留旧全量 ZIP
        val splitHeadCommitted = publishedResult != null || hasOwnV2Head
        var otherLegacyHeadsExist = false
        if (needsLegacyCheck) {
            val ownLegacyKey = "$LEGACY_HEADS_PREFIX/$myDeviceId.json"
            val otherLegacyHeads = legacyHeads.filter { it.headRelKey != ownLegacyKey && it.headRelKey != META_FILE }
            otherLegacyHeadsExist = otherLegacyHeads.isNotEmpty()
            val otherLegacyActiveZips = otherLegacyHeads.flatMap { listOfNotNull(it.meta.zipFile, it.meta.previousZipFile) }
                .filter { it.isNotBlank() }
                .toSet()

            val ownLegacySnap = legacyHeads.firstOrNull { it.headRelKey == ownLegacyKey }
            if (ownLegacySnap != null && splitHeadCommitted && ownLegacyKey in recoveredLegacyHeadKeys) {
                deleteS3ObjectQuietly(endpoint, cfg, ownLegacyKey)
                listOfNotNull(ownLegacySnap.meta.zipFile, ownLegacySnap.meta.previousZipFile)
                    .distinct()
                    .filter { it.isNotBlank() && it !in otherLegacyActiveZips && WebDavSyncPolicy.isSafeRemoteZipPath(it) }
                    .forEach { deleteS3ObjectQuietly(endpoint, cfg, it) }
            }

            // 仅当无其他旧设备 head、根清单已确认恢复、且新版 head 已安全落云端时清理旧 sync-meta.json
            if (!otherLegacyHeadsExist && splitHeadCommitted && unreadableLegacyHeads == 0) {
                legacyMetaSnap?.let { root ->
                    if (META_FILE in recoveredLegacyHeadKeys) {
                        deleteS3ObjectQuietly(endpoint, cfg, META_FILE)
                        listOfNotNull(root.meta.zipFile, root.meta.previousZipFile)
                            .distinct()
                            .filter { it.isNotBlank() && WebDavSyncPolicy.isSafeRemoteZipPath(it) }
                            .forEach { deleteS3ObjectQuietly(endpoint, cfg, it) }
                    }
                }
                configStore.setLastLegacyCheckDay(token, todayEpochDay)
            }
        }

        // 5. 按天保守回收云端已无任何保留快照引用的已删照片（带 24h 安全期），防止存储长期计费
        if (needsDailyPhotoGc &&
            splitHeadCommitted &&
            unreadableV2Heads == 0 &&
            unreadableLegacyHeads == 0 &&
            !otherLegacyHeadsExist &&
            failedPhotoDownloads == 0
        ) {
            runCatching {
                val gcCompleted = reclaimOrphanedCloudPhotosS3(endpoint, cfg, token, finalLocal)
                if (gcCompleted) {
                    configStore.setLastPhotoGcDay(token, todayEpochDay)
                    prefs?.clearMediaDeletedForGc()
                }
            }
        }

        val now = System.currentTimeMillis()
        val isPartialRead = unreadableV2Heads > 0 || unreadableLegacyHeads > 0 || usedFallbackState || failedPhotoDownloads > 0
        val latestRev = publishedResult?.stateFile
            ?: fetchedV2Heads.map { it.second }.maxByOrNull { it.meta.updatedAt }?.meta?.revisionKey
            ?: configStore.lastSyncedRemoteZip()
        if (!isPartialRead) {
            configStore.saveKnownHeadEtags(token, acknowledgedEtags)
            configStore.recordSyncedState(
                expectedToken = token,
                remoteZipFile = latestRev,
                localFingerprint = finalFp,
                ts = now,
                additionalProcessedZips = newlyProcessed,
            )
        }
        val msg = when {
            unreadableV2Heads > 0 || unreadableLegacyHeads > 0 || usedFallbackState ->
                "部分家人同步数据暂不可读，已保留最新可用记录"
            failedPhotoDownloads > 0 ->
                "记录已合并，但有 ${failedPhotoDownloads} 张照片暂未下载成功"
            publishedResult != null -> {
                val kb = ((publishedResult.stateBytes + 1023) / 1024).coerceAtLeast(1)
                val photoNote = if (publishedResult.uploadedPhotos > 0) "、新传${publishedResult.uploadedPhotos}图" else ""
                val dlNote = if (downloadedPhotos > 0) "、新下${downloadedPhotos}图" else ""
                val verb = when {
                    v2HeadEntries.isEmpty() && legacyHeads.isEmpty() -> "首次云同步完成"
                    anyLocalUpdated -> "已双向合并"
                    else -> "已增量同步"
                }
                "$verb（${kb}KB$photoNote$dlNote）：${publishedResult.summary}"
            }
            anyLocalUpdated -> {
                val dlNote = if (downloadedPhotos > 0) "，新增${downloadedPhotos}张照片" else ""
                val retryNote = if (failedPhotoDownloads > 0) "（${failedPhotoDownloads}张照片待重试）" else ""
                "已同步家人新记录$dlNote$retryNote"
            }
            failedPhotoDownloads > 0 -> "数据已是最新（${failedPhotoDownloads}张照片待弱网恢复后补齐）"
            else -> "已是最新，与家人数据一致"
        }
        val success = SyncResult.Success(msg, now)
        return if (isPartialRead) {
            InternalSyncOutcome.Partial(success, msg)
        } else {
            InternalSyncOutcome.Verified(success, finalFp, verifiedMutationGen = genBeforeFinalSnapshot)
        }
    }

    /** 配置后台 WorkManager 定时同步（Android 系统最小周期为 15 分钟） */
    fun rescheduleAutoSync(cfg: WebDavConfig = configStore.load()) {
        val wm = WorkManager.getInstance(context)
        if (!cfg.isConfigured || !cfg.autoSyncEnabled) {
            wm.cancelUniqueWork(AUTO_WORK_NAME)
            return
        }
        val bgIntervalMin = cfg.syncIntervalMinutes.coerceAtLeast(15).toLong()
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (cfg.syncOnlyWifi) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()
        val req = PeriodicWorkRequestBuilder<WebDavAutoBackupWorker>(bgIntervalMin, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        wm.enqueueUniquePeriodicWork(AUTO_WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    private fun fetchWebDavSidecar(endpoint: String, cfg: WebDavConfig, fileName: String): SidecarFetchResult =
        runCatching {
            val req = Request.Builder()
                .url(endpoint + fileName)
                .header("Authorization", webDavAuth(cfg))
                .get()
                .build()
            executeSafe(req, cfg.allowLanHttp).use { resp ->
                when {
                    resp.code == 404 -> SidecarFetchResult.NotFound
                    !resp.isSuccessful -> SidecarFetchResult.Failed
                    else -> SidecarFetchResult.Present(
                        payload = BackupCodec.decodePayloadGzip(resp.body.byteStream()),
                        etag = resp.header("ETag"),
                    )
                }
            }
        }.getOrElse { SidecarFetchResult.Failed }

    companion object {
        private const val META_FILE = "sync-meta.json"
        private const val META_V2_FILE = "sync-meta-v2.json"
        private const val WEBDAV_V39_SIDECAR = "v39-ext-state.json.gz"
        private const val WEBDAV_V50_VIDEO_SIDECAR = "v50-video-state.json.gz"
        private const val WEBDAV_V51_FAMILY_SIDECAR = "v51-family-state.json.gz"
        private const val WEBDAV_V51_HEADS_PREFIX = "v51-heads"
        private val V51_HEAD_FILENAME_REGEX = Regex("^[A-Za-z0-9._-]+\\.json\\.gz$")
        private const val CURRENT_SYNC_PROTOCOL_LEVEL = 51
        private const val LEGACY_HEADS_PREFIX = "heads"
        private const val HEADS_V2_PREFIX = "heads-v2"
        private const val AUTO_WORK_NAME = "family_cloud_auto_sync"
        private val LEGACY_HEAD_KEY_REGEX = Regex("^heads/[A-Za-z0-9._-]+\\.json$")
        private val HEAD_V2_KEY_REGEX = Regex("^heads-v2/[A-Za-z0-9._-]+\\.json$")
    }
}

class WebDavAutoBackupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? BabyApp ?: return Result.success()
        return when (app.container.webDavSync.syncNow(isBackgroundAuto = true)) {
            is SyncResult.Success, is SyncResult.Skipped -> Result.success()
            is SyncResult.Error -> if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}
