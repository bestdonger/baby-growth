package com.family.babygrowth

import com.family.babygrowth.data.sync.S3ObjectEntry
import com.family.babygrowth.data.sync.S3PhotoGcPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class S3PhotoGcPolicyTest {

    private val serverNow = Instant.parse("2026-12-02T12:00:00Z")

    @Test
    fun respectsExact24HourBoundaryFutureMissingReferencedAndUnsafeKeys() {
        val entries = listOf(
            // 23h59m 前上传的新照片（可能尚在等另一台手机发 state）-> 保守保留
            S3ObjectEntry("photos/fresh_23h59m.jpg", "e1", serverNow.minusSeconds(24 * 3600L - 60L)),
            // 恰好 24h00m -> 可删
            S3ObjectEntry("photos/exact_24h.jpg", "e2", serverNow.minusSeconds(24 * 3600L)),
            // 24h01s -> 可删
            S3ObjectEntry("photos/old_24h01s.jpg", "e3", serverNow.minusSeconds(24 * 3600L + 1L)),
            // 未来时间戳 -> 保守保留
            S3ObjectEntry("photos/future.jpg", "e4", serverNow.plusSeconds(300L)),
            // 缺失时间戳 -> 保守保留
            S3ObjectEntry("photos/missing_ts.jpg", "e5", null),
            // 已被快照引用 -> 保留
            S3ObjectEntry("photos/referenced.jpg", "e6", serverNow.minusSeconds(48 * 3600L)),
            // 非法路径 -> 忽略不删
            S3ObjectEntry("../evil.jpg", "e7", serverNow.minusSeconds(48 * 3600L)),
        )

        val decision = S3PhotoGcPolicy.selectDeletableOrphans(
            photoEntries = entries,
            serverNow = serverNow,
            protectedPhotoPaths = setOf("photos/referenced.jpg"),
            photosInventoryComplete = true,
            statesInventoryComplete = true,
        )
        assertNull(decision.skippedReason)
        assertEquals(listOf("photos/exact_24h.jpg", "photos/old_24h01s.jpg"), decision.deletableKeys)
    }

    @Test
    fun abortsWithZeroDeletesWhenServerTimeOrInventoriesAreIncomplete() {
        val oldEntry = listOf(
            S3ObjectEntry("photos/orphan_old.jpg", "e1", serverNow.minusSeconds(72 * 3600L)),
        )

        val noServerTime = S3PhotoGcPolicy.selectDeletableOrphans(
            photoEntries = oldEntry,
            serverNow = null,
            protectedPhotoPaths = emptySet(),
            photosInventoryComplete = true,
            statesInventoryComplete = true,
        )
        assertTrue(noServerTime.deletableKeys.isEmpty())
        assertEquals("missing_server_time", noServerTime.skippedReason)

        val incompletePhotos = S3PhotoGcPolicy.selectDeletableOrphans(
            photoEntries = oldEntry,
            serverNow = serverNow,
            protectedPhotoPaths = emptySet(),
            photosInventoryComplete = false,
            statesInventoryComplete = true,
        )
        assertTrue(incompletePhotos.deletableKeys.isEmpty())
        assertEquals("incomplete_photos_inventory", incompletePhotos.skippedReason)

        val incompleteStates = S3PhotoGcPolicy.selectDeletableOrphans(
            photoEntries = oldEntry,
            serverNow = serverNow,
            protectedPhotoPaths = emptySet(),
            photosInventoryComplete = true,
            statesInventoryComplete = false,
        )
        assertTrue(incompleteStates.deletableKeys.isEmpty())
        assertEquals("incomplete_states_inventory", incompleteStates.skippedReason)
    }
}
