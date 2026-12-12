package com.family.babygrowth

import com.family.babygrowth.data.MediaSourceMeta
import com.family.babygrowth.data.readCapture
import com.family.babygrowth.work.backfillPages
import com.family.babygrowth.work.originalVideo
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CaptureBackfillTest {
    private val missing = (1L..130L).toSortedSet()

    private suspend fun scan(files: Set<Long>, beforeWrite: (Long) -> Unit = {}): Int {
        var writes = 0
        backfillPages(
            load = { cursor -> missing.filter { it > cursor }.take(64) },
            id = { it },
            visit = { page -> page.forEach { id ->
                if (id in files) {
                    val capture = readCapture({ if (id == 2L) error("bad file") else 123L }, 0L)
                    beforeWrite(id)
                    if (capture != null && missing.remove(id)) writes++
                }
            } },
        )
        return writes
    }

    @Test fun missingThenDownloaded() = runBlocking {
        assertEquals(0, scan(emptySet()))
        assertEquals(1, scan(setOf(2L, 130L)))
        assertTrue(2L in missing)
    }

    @Test fun removedDuringRead() = runBlocking {
        assertEquals(0, scan(setOf(1L)) { missing.remove(it) })
    }

    @Test fun repeat() = runBlocking {
        assertEquals(1, scan(setOf(1L)))
        assertEquals(0, scan(setOf(1L)))
        missing.add(1L)
        assertEquals(1, scan(setOf(1L)))
    }

    @Test fun transcodeDateIsNotOriginal() {
        val meta = MediaSourceMeta(mediaKind = MediaSourceMeta.KIND_VIDEO, contentSha256 = "a".repeat(64))
        assertTrue(originalVideo(meta, meta.contentSha256))
        assertFalse(originalVideo(meta, "b".repeat(64)))
        assertFalse(originalVideo(null, ""))
    }
}
