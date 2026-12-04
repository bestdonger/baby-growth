package com.family.babygrowth.data.backup

import com.family.babygrowth.data.PhotoStore
import java.io.File
import java.io.FileOutputStream

data class OmittedPreservationReport(
    val preservedCount: Int,
    val unresolvedPaths: List<String>,
)

data class PendingRestoreMarker(
    val stagedDirName: String,
    val oldDirName: String,
    val expectedSignature: String,
    val markerVersion: Int = 2,
    val dbCommitted: Boolean = false,
)

/**
 * 崩溃安全的 FULL 恢复照片目录双阶段切换日志（纯 Kotlin + File API，可单测模拟任意指令点进程强杀）。
 *
 * 协议：
 * 1. 先把缺失但在本机仍存在的 `omittedPhotos` 复制进 staged/photos；
 * 2. 写入并 fsync 持久化标记文件 `restore_commit_pending.marker`（记录 staged 目录名、old 备份目录名与预期 DB 语义指纹）；
 * 3. 提交 Room 事务；
 * 4. 事务提交成功后，把 live `photos/` 挪至 old，再把 staged/photos 挪至 live `photos/`；
 * 5. 删除标记文件与 old 目录。
 *
 * 若在任意步骤间进程被杀，重启时 `recoverPendingIfNeeded` 通过比对当前 DB 指纹与 `expectedSignature`：
 * - 不一致 => Room 事务未提交，live `photos/` 完好，直接清理 staged 与 marker；
 * - 一致 => Room 事务已提交，幂等补完 live -> old 与 staged -> live 切换，再清理 old 与 marker。
 */
object RestorePhotoSwapJournal {
    const val MARKER_FILE_NAME = "restore_commit_pending.marker"
    const val MARKER_V2_HEADER = "MARKER_V2"
    const val MARKER_V3_COMMITTED_HEADER = "MARKER_V3_COMMITTED"
    const val STAGED_PREFIX = "restore_staging_"
    const val PREVIEW_PREFIX = "restore_preview_"
    const val OLD_PHOTOS_PREFIX = "photos_old_"

    fun markerFile(rootDir: File): File = File(rootDir, MARKER_FILE_NAME)

    /** 在 FULL 恢复替换目录前，从本机现有 photos/ 保留归档中显式 omitted 且本机仍有效的附件文件 */
    fun preserveOmittedLocalPhotos(
        referencedPaths: List<String>,
        stagedPhotosDir: File,
        livePhotoResolver: (String) -> File?,
    ): OmittedPreservationReport {
        val canonicalStaged = stagedPhotosDir.canonicalFile
        var preserved = 0
        val unresolved = mutableListOf<String>()
        val buf = ByteArray(8192)

        for (relPath in referencedPaths) {
            if (!PhotoStore.isValidRelativePath(relPath)) continue
            val fileName = relPath.removePrefix("photos/")
            val stagedFile = File(stagedPhotosDir, fileName).canonicalFile
            if (stagedFile.parentFile != canonicalStaged) continue
            if (stagedFile.exists() && stagedFile.isFile) continue

            val localFile = livePhotoResolver(relPath)
            if (localFile != null && localFile.exists() && localFile.isFile) {
                localFile.inputStream().use { ins ->
                    FileOutputStream(stagedFile).use { fos ->
                        while (true) {
                            val n = ins.read(buf)
                            if (n <= 0) break
                            fos.write(buf, 0, n)
                        }
                        fos.fd.sync()
                    }
                }
                preserved++
            } else {
                unresolved.add(relPath)
            }
        }
        return OmittedPreservationReport(
            preservedCount = preserved,
            unresolvedPaths = unresolved,
        )
    }

    fun normalizeSignature(raw: String): String =
        raw.replace("\r\n", "\n").trim()

    fun writeMarker(rootDir: File, marker: PendingRestoreMarker) {
        val tmp = File(rootDir, "$MARKER_FILE_NAME.tmp")
        val target = markerFile(rootDir)
        val normalizedSig = normalizeSignature(marker.expectedSignature)
        val content = when {
            marker.dbCommitted -> "$MARKER_V3_COMMITTED_HEADER\n${marker.stagedDirName}\n${marker.oldDirName}\n$normalizedSig\n"
            marker.markerVersion >= 2 -> "$MARKER_V2_HEADER\n${marker.stagedDirName}\n${marker.oldDirName}\n$normalizedSig\n"
            else -> "${marker.stagedDirName}\n${marker.oldDirName}\n$normalizedSig\n"
        }
        FileOutputStream(tmp).use { fos ->
            fos.write(content.toByteArray(Charsets.UTF_8))
            fos.fd.sync()
        }
        // POSIX/Android 上 renameTo 可原子覆盖已有 target，禁止先 delete(target) 造成崩溃窗口丢失标记
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    fun readMarker(rootDir: File): PendingRestoreMarker? {
        val file = markerFile(rootDir)
        if (!file.exists() || !file.isFile) return null
        val lines = runCatching { file.readLines(Charsets.UTF_8) }.getOrNull() ?: return null
        if (lines.size < 3) return null
        val header = lines[0].trim()
        val isV3Committed = header == MARKER_V3_COMMITTED_HEADER
        val isV2 = header == MARKER_V2_HEADER
        val hasHeader = isV3Committed || isV2
        if (hasHeader && lines.size < 4) return null
        val stagedName = (if (hasHeader) lines[1] else lines[0]).trim()
        val oldName = (if (hasHeader) lines[2] else lines[1]).trim()
        val sig = normalizeSignature(lines.drop(if (hasHeader) 3 else 2).joinToString("\n"))
        if (stagedName.isBlank() || oldName.isBlank() || sig.isBlank()) return null
        return PendingRestoreMarker(
            stagedDirName = stagedName,
            oldDirName = oldName,
            expectedSignature = sig,
            markerVersion = when {
                isV3Committed -> 3
                isV2 -> 2
                else -> 1
            },
            dbCommitted = isV3Committed,
        )
    }

    /** 幂等完成 staged/photos 与 staged/videos -> live 目录切换（可在正常提交后或崩溃恢复时调用） */
    fun commitPhotoDirectorySwap(
        rootDir: File,
        stagedRoot: File,
        oldPhotosBackup: File,
    ) {
        val livePhotosDir = File(rootDir, "photos")
        val stagedPhotosDir = File(stagedRoot, "photos")
        if (stagedPhotosDir.exists()) {
            if (livePhotosDir.exists()) {
                if (oldPhotosBackup.exists()) oldPhotosBackup.deleteRecursively()
                if (!livePhotosDir.renameTo(oldPhotosBackup)) {
                    throw IllegalStateException("无法暂存旧照片目录，重启后将继续恢复")
                }
            }
            if (!stagedPhotosDir.renameTo(livePhotosDir)) {
                if (oldPhotosBackup.exists() && !livePhotosDir.exists()) {
                    oldPhotosBackup.renameTo(livePhotosDir)
                }
                throw IllegalStateException("无法切换恢复后的照片目录，重启后将继续恢复")
            }
        }
        val stagedVideosDir = File(stagedRoot, "videos")
        if (stagedVideosDir.exists() && stagedVideosDir.isDirectory) {
            val liveVideosDir = File(rootDir, "videos").apply { mkdirs() }
            stagedVideosDir.listFiles()?.forEach { src ->
                if (src.isFile) {
                    val dest = File(liveVideosDir, src.name)
                    val sameContent = dest.exists() &&
                        dest.isFile &&
                        dest.length() == src.length() &&
                        com.family.babygrowth.data.sync.S3SigV4.sha256Hex(dest) == com.family.babygrowth.data.sync.S3SigV4.sha256Hex(src)
                    if (sameContent) {
                        src.delete()
                    } else if (!src.renameTo(dest)) {
                        val tmp = File(liveVideosDir, "${src.name}.part")
                        src.copyTo(tmp, overwrite = true)
                        if (!tmp.renameTo(dest)) {
                            tmp.copyTo(dest, overwrite = true)
                            tmp.delete()
                        }
                        src.delete()
                    }
                }
            }
        }
        val stagedAvatarsDir = File(stagedRoot, "avatars")
        if (stagedAvatarsDir.exists() && stagedAvatarsDir.isDirectory) {
            val liveAvatarsDir = File(rootDir, "avatars").apply { mkdirs() }
            stagedAvatarsDir.listFiles()?.forEach { src ->
                if (src.isFile) {
                    val dest = File(liveAvatarsDir, src.name)
                    val sameContent = dest.exists() &&
                        dest.isFile &&
                        dest.length() == src.length() &&
                        com.family.babygrowth.data.sync.S3SigV4.sha256Hex(dest) == com.family.babygrowth.data.sync.S3SigV4.sha256Hex(src)
                    if (sameContent) {
                        src.delete()
                    } else if (!src.renameTo(dest)) {
                        val tmp = File(liveAvatarsDir, "${src.name}.part")
                        src.copyTo(tmp, overwrite = true)
                        if (!tmp.renameTo(dest)) {
                            tmp.copyTo(dest, overwrite = true)
                            tmp.delete()
                        }
                        src.delete()
                    }
                }
            }
        }
        markerFile(rootDir).delete()
        if (oldPhotosBackup.exists()) oldPhotosBackup.deleteRecursively()
        if (stagedRoot.exists()) stagedRoot.deleteRecursively()
    }

    /**
     * 启动/同步/下次恢复前执行崩溃恢复：
     * - 存在 pending marker 时按当前 DB 指纹决定前滚补完或安全回滚；
     * - 无 pending marker 时清理残留的孤儿 staging/old 目录。
     */
    fun recoverPendingIfNeeded(
        rootDir: File,
        currentDbSignatureProvider: () -> String,
    ): Boolean = recoverPendingIfNeeded(
        rootDir = rootDir,
        legacyDbSignatureProvider = null,
        currentDbSignatureProvider = currentDbSignatureProvider,
    )

    fun recoverPendingIfNeeded(
        rootDir: File,
        legacyDbSignatureProvider: (() -> String?)?,
        currentDbSignatureProvider: () -> String,
        onRolledForward: (() -> Unit)? = null,
    ): Boolean {
        val marker = readMarker(rootDir)
        if (marker != null) {
            val stagedRoot = File(rootDir, marker.stagedDirName)
            val oldBackup = File(rootDir, marker.oldDirName)
            val currentSig = normalizeSignature(currentDbSignatureProvider())
            val expectedSig = normalizeSignature(marker.expectedSignature)
            val matches = marker.dbCommitted || currentSig == expectedSig || (
                marker.markerVersion == 1 &&
                    legacyDbSignatureProvider?.invoke()?.let(::normalizeSignature) == expectedSig
            )
            if (matches) {
                commitPhotoDirectorySwap(rootDir, stagedRoot, oldBackup)
                onRolledForward?.invoke()
            } else {
                // DB 事务未提交（已回滚）：若 live 目录被挪走（极端防御），先还原；否则仅清理 staging 与 marker
                val livePhotosDir = File(rootDir, "photos")
                if (!livePhotosDir.exists() && oldBackup.exists()) {
                    oldBackup.renameTo(livePhotosDir)
                }
                markerFile(rootDir).delete()
                if (stagedRoot.exists()) stagedRoot.deleteRecursively()
                if (oldBackup.exists()) oldBackup.deleteRecursively()
            }
            return true
        }
        cleanupOrphanedTempDirs(rootDir)
        return false
    }

    private fun cleanupOrphanedTempDirs(rootDir: File) {
        val children = rootDir.listFiles() ?: return
        for (f in children) {
            val name = f.name
            if (f.isDirectory && (name.startsWith(STAGED_PREFIX) || name.startsWith(OLD_PHOTOS_PREFIX))) {
                runCatching { f.deleteRecursively() }
            }
        }
    }

    /** 仅在应用冷启动（尚无预览弹窗）或预览超期时清理残留预览目录，避免等待确认期间被同步误删 */
    fun cleanupStalePreviewDirs(rootDir: File, maxAgeMillis: Long = 0L, nowMillis: Long = System.currentTimeMillis()) {
        val children = rootDir.listFiles() ?: return
        for (f in children) {
            if (f.isDirectory && f.name.startsWith(PREVIEW_PREFIX)) {
                if (maxAgeMillis <= 0L || (nowMillis - f.lastModified()) >= maxAgeMillis) {
                    runCatching { f.deleteRecursively() }
                }
            }
        }
    }
}
