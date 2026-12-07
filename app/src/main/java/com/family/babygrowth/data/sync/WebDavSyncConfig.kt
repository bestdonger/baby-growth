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

    const val RESUME_SYNC_MIN_ELAPSED_MS = 5L * 60_000L

    /** 是否存在尚未经云端校验确认的本地新改动（用于防漏传与切回前台/退后台补传）。 */
    fun hasPendingLocalUpload(
        isConfigured: Boolean,
        autoSyncEnabled: Boolean,
        isPaused: Boolean,
        localMutationGen: Long,
        verifiedMutationGen: Long,
    ): Boolean = isConfigured &&
        autoSyncEnabled &&
        !isPaused &&
        localMutationGen > 0L &&
        (verifiedMutationGen < 0L || localMutationGen != verifiedMutationGen)

    /** 回到前台时：满足距上次同步 >= 5 分钟，或存在未上传本地脏数据时立即自动同步。 */
    fun shouldAutoSyncOnResume(
        isConfigured: Boolean,
        autoSyncEnabled: Boolean,
        isPaused: Boolean,
        elapsedSinceLastSyncMs: Long,
        hasPendingLocalUpload: Boolean,
    ): Boolean = isConfigured &&
        autoSyncEnabled &&
        !isPaused &&
        (hasPendingLocalUpload || elapsedSinceLastSyncMs >= RESUME_SYNC_MIN_ELAPSED_MS)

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
        get() = synchronized(cacheLock) {
            sp.getString(KEY_DEVICE_ID, null) ?: UUID.randomUUID().toString().also {
                sp.edit(commit = true) { putString(KEY_DEVICE_ID, it) }
            }
        }

    fun load(): WebDavConfig = _configFlow.value

    fun currentTargetToken(): SyncTargetToken = synchronized(cacheLock) {
        SyncTargetToken(_configFlow.value.targetIdentity(), targetGeneration)
    }

    fun isCurrentToken(token: SyncTargetToken): Boolean = synchronized(cacheLock) {
        _configFlow.value.targetIdentity() == token.targetId && targetGeneration == token.generation
    }

    /** 与 save() 共享 cacheLock，原子读取一致的配置与令牌并在锁内执行，彻底消除配置与令牌错配窗口。 */
    fun withCurrentConfigAndToken(block: (WebDavConfig, SyncTargetToken) -> Unit) {
        synchronized(cacheLock) {
            val cfg = _configFlow.value
            val token = SyncTargetToken(cfg.targetIdentity(), targetGeneration)
            block(cfg, token)
        }
    }

    /** 与 save() 共享 cacheLock，确保目标校验与回调执行原子互斥，杜绝切目标瞬间旧尝试发出通知。 */
    fun runIfCurrentToken(token: SyncTargetToken, block: () -> Unit): Boolean = synchronized(cacheLock) {
        if (_configFlow.value.targetIdentity() != token.targetId || targetGeneration != token.generation) {
            return@synchronized false
        }
        block()
        true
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

    private fun processedRemoteZipsOrderedLocked(): List<String> {
        val orderedJson = sp.getString(KEY_PROCESSED_ZIPS_ORDERED, null)
        if (!orderedJson.isNullOrBlank()) {
            val parsed = runCatching { json.decodeFromString<List<String>>(orderedJson) }.getOrNull()
            if (parsed != null) return parsed.filter { it.isNotBlank() }
        }
        return sp.getStringSet(KEY_PROCESSED_ZIPS, emptySet())
            ?.filter { it.isNotBlank() }
            ?.sorted()
            ?: emptyList()
    }

    fun processedRemoteZips(): Set<String> = synchronized(cacheLock) {
        processedRemoteZipsOrderedLocked().toSet()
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
            val ordered = LinkedHashSet<String>()
            for (item in processedRemoteZipsOrderedLocked()) {
                if (item.isNotBlank()) ordered.add(item)
            }
            for (item in additionalProcessedZips) {
                if (item.isNotBlank()) {
                    ordered.remove(item)
                    ordered.add(item)
                }
            }
            if (remoteZipFile.isNotBlank()) {
                ordered.remove(remoteZipFile)
                ordered.add(remoteZipFile)
            }
            val trimmedList = ordered.toList().takeLast(80)
            sp.edit {
                putString(KEY_LAST_SYNCED_ZIP, remoteZipFile)
                putString(KEY_LAST_SYNCED_SIG, localFingerprint)
                putString(KEY_PROCESSED_ZIPS_ORDERED, json.encodeToString(trimmedList))
                putStringSet(KEY_PROCESSED_ZIPS, trimmedList.toSet())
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
                remove(KEY_PROCESSED_ZIPS_ORDERED)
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
            .remove(KEY_PROCESSED_ZIPS_ORDERED)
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
        private const val KEY_PROCESSED_ZIPS_ORDERED = "processed_remote_zips_ordered_v1"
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

