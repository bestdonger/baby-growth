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
    const val STAGED_PREFIX = "restore_staging_"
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

    fun writeMarker(rootDir: File, marker: PendingRestoreMarker) {
        val tmp = File(rootDir, "$MARKER_FILE_NAME.tmp")
        val target = markerFile(rootDir)
        val content = "${marker.stagedDirName}\n${marker.oldDirName}\n${marker.expectedSignature}\n"
        FileOutputStream(tmp).use { fos ->
            fos.write(content.toByteArray(Charsets.UTF_8))
            fos.fd.sync()
        }
        if (target.exists()) target.delete()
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
        val stagedName = lines[0].trim()
        val oldName = lines[1].trim()
        val sig = lines.drop(2).joinToString("\n").trim()
        if (stagedName.isBlank() || oldName.isBlank() || sig.isBlank()) return null
        return PendingRestoreMarker(stagedDirName = stagedName, oldDirName = oldName, expectedSignature = sig)
    }

    /** 幂等完成 staged/photos -> live photos/ 切换（可在正常提交后或崩溃恢复时调用） */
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
    ): Boolean {
        val marker = readMarker(rootDir)
        if (marker != null) {
            val stagedRoot = File(rootDir, marker.stagedDirName)
            val oldBackup = File(rootDir, marker.oldDirName)
            val currentSig = currentDbSignatureProvider()
            if (currentSig == marker.expectedSignature) {
                commitPhotoDirectorySwap(rootDir, stagedRoot, oldBackup)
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
}
