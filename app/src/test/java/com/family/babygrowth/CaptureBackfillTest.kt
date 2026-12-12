package com.family.babygrowth

import com.family.babygrowth.data.MediaSourceMeta
import com.family.babygrowth.data.readCapture
import com.family.babygrowth.work.backfillPages
import com.family.babygrowth.work.originalVideo
import com.family.babygrowth.work.collectCaptureDownloads
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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

    @Test fun slowDownloadsAndLateArrivalsCoalesce() = runBlocking {
        val epoch = MutableStateFlow(0)
        val reachedSync = Channel<Unit>()
        val releaseSync = Channel<Unit>()
        val reachedWorker = Channel<Unit>()
        val releaseWorker = Channel<Unit>()
        val scheduled = Channel<Int>(Channel.UNLIMITED)
        val collector = launch {
            collectCaptureDownloads(
                epoch,
                awaitSync = { reachedSync.send(Unit); releaseSync.receive() },
                awaitWorker = { reachedWorker.send(Unit); releaseWorker.receive() },
                enqueue = { scheduled.trySend(epoch.value) },
            )
        }
        withTimeout(5000) {
            // 每次下载都已过防抖窗口，仍被同一轮同步拦住。
            for (i in 1..100) {
                epoch.value = i
                reachedSync.receive()
            }
            assertTrue(scheduled.tryReceive().isFailure)
            releaseSync.send(Unit)
            reachedWorker.receive()
            releaseWorker.send(Unit)
            assertEquals(100, scheduled.receive())
            // 扫描中又有多次独立下载，扫描结束后仅补一次。
            for (i in 101..120) {
                epoch.value = i
                reachedSync.receive()
                releaseSync.send(Unit)
                reachedWorker.receive()
            }
            assertTrue(scheduled.tryReceive().isFailure)
            releaseWorker.send(Unit)
            assertEquals(120, scheduled.receive())
        }
        collector.cancelAndJoin()
    }

    @Test fun transcodeDateIsNotOriginal() {
        val meta = MediaSourceMeta(mediaKind = MediaSourceMeta.KIND_VIDEO, contentSha256 = "a".repeat(64))
        assertTrue(originalVideo(meta, meta.contentSha256))
        assertFalse(originalVideo(meta, "b".repeat(64)))
        assertFalse(originalVideo(null, ""))
    }
}
