package com.family.babygrowth.data.backup

import java.io.File

/**
 * 动态存储空间预算策略（取代原 512 MiB 硬顶，纯 Kotlin 可单测）。
 *
 * - 解压恢复：以 staging 所在卷实际可用空间为准，预留 max(128 MiB, 可用空间的 5%) 安全余量及 32 MiB 数据库提交空间；
 * - 流式导出：若已知目标卷剩余空间则预检；SAF 远端/未知容量目标直接流式输出，由提供方报告写满。
 */
object StorageBudgetPolicy {
    const val MIN_FREE_HEADROOM_BYTES: Long = 128L * 1024 * 1024
    const val HEADROOM_RATIO: Double = 0.05
    const val DB_COMMIT_RESERVE_BYTES: Long = 32L * 1024 * 1024
    const val RECHECK_INTERVAL_BYTES: Long = 16L * 1024 * 1024
    const val MAX_ZIP_ENTRIES: Int = 50_000

    fun headroomBytes(availableBytes: Long): Long {
        if (availableBytes <= 0L) return MIN_FREE_HEADROOM_BYTES
        return maxOf(MIN_FREE_HEADROOM_BYTES, (availableBytes * HEADROOM_RATIO).toLong())
    }

    fun computeExtractBudgetBytes(
        availableBytes: Long,
        dbReserveBytes: Long = DB_COMMIT_RESERVE_BYTES,
    ): Long {
        if (availableBytes <= 0L) return 0L
        val reserve = headroomBytes(availableBytes) + dbReserveBytes.coerceAtLeast(0L)
        return (availableBytes - reserve).coerceAtLeast(0L)
    }

    fun computeExportBudgetBytes(availableBytes: Long?): Long? {
        if (availableBytes == null) return null
        if (availableBytes <= 0L) return 0L
        return (availableBytes - headroomBytes(availableBytes)).coerceAtLeast(0L)
    }

    fun hasMinimumHeadroom(
        currentAvailableBytes: Long,
        dbReserveBytes: Long = DB_COMMIT_RESERVE_BYTES,
    ): Boolean = currentAvailableBytes >= MIN_FREE_HEADROOM_BYTES + dbReserveBytes.coerceAtLeast(0L)

    fun usableSpaceBytes(path: File): Long {
        var cur: File? = path
        while (cur != null && !cur.exists()) {
            cur = cur.parentFile
        }
        val target = cur ?: path
        return runCatching {
            java.nio.file.Files.getFileStore(target.toPath()).usableSpace
        }.getOrElse {
            runCatching { android.os.StatFs(target.path).availableBytes }.getOrDefault(0L)
        }.coerceAtLeast(0L)
    }
}
