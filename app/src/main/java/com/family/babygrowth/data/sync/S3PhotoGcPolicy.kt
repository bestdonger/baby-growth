package com.family.babygrowth.data.sync

import com.family.babygrowth.data.PhotoStore
import java.time.Duration
import java.time.Instant

data class S3PhotoGcDecision(
    val deletableKeys: List<String>,
    val skippedReason: String? = null,
)

/**
 * S3 孤儿照片回收 24 小时安全期策略（纯 Kotlin，可单测）。
 *
 * 安全不变量：
 * 1. 必须先列出照片并从首屏响应 HTTP Date 头锚定服务端时间 serverNow，再扫描保留 state；
 * 2. 若服务端时间缺失、照片列表分页不完整、或状态列表分页不完整，一律放弃删除（0 删除）；
 * 3. 仅删除路径合法、不在任何保留 state 及当前合并快照中、且 lastModified <= serverNow - 24h 的对象；
 * 4. 缺失时间戳、格式无法解析、或时间戳晚于 serverNow（未来时间）的对象一律保守保留。
 */
object S3PhotoGcPolicy {
    val DEFAULT_MIN_AGE: Duration = Duration.ofHours(24)

    fun selectDeletableOrphans(
        photoEntries: List<S3ObjectEntry>,
        serverNow: Instant?,
        protectedPhotoPaths: Set<String>,
        photosInventoryComplete: Boolean,
        statesInventoryComplete: Boolean,
        minAge: Duration = DEFAULT_MIN_AGE,
    ): S3PhotoGcDecision {
        if (serverNow == null) {
            return S3PhotoGcDecision(emptyList(), skippedReason = "missing_server_time")
        }
        if (!photosInventoryComplete) {
            return S3PhotoGcDecision(emptyList(), skippedReason = "incomplete_photos_inventory")
        }
        if (!statesInventoryComplete) {
            return S3PhotoGcDecision(emptyList(), skippedReason = "incomplete_states_inventory")
        }
        val cutoff = serverNow.minus(minAge)
        val deletable = linkedSetOf<String>()
        for (entry in photoEntries) {
            val key = entry.key
            if (!PhotoStore.isValidRelativePath(key)) continue
            if (key in protectedPhotoPaths) continue
            val lastModified = entry.lastModified ?: continue
            if (lastModified.isAfter(serverNow)) continue
            if (lastModified.isAfter(cutoff)) continue
            deletable.add(key)
        }
        return S3PhotoGcDecision(deletableKeys = deletable.toList())
    }
}
