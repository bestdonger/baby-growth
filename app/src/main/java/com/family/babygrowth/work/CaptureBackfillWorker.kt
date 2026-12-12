package com.family.babygrowth.work

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.family.babygrowth.BabyApp
import com.family.babygrowth.data.CaptureTime
import com.family.babygrowth.data.MediaSourceMeta
import com.family.babygrowth.data.readCapture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

internal suspend fun collectCaptureDownloads(
    epoch: StateFlow<Int>,
    awaitSync: suspend () -> Unit,
    awaitWorker: suspend () -> Unit,
    enqueue: () -> Unit,
) {
    epoch.collectLatest {
        if (it == 0) return@collectLatest
        awaitSync()
        awaitWorker()
        enqueue()
    }
}

internal suspend fun <T> backfillPages(
    load: suspend (Long) -> List<T>,
    id: (T) -> Long,
    visit: suspend (List<T>) -> Unit,
) {
    var cursor = 0L
    while (true) {
        val page = load(cursor)
        if (page.isEmpty()) return
        visit(page)
        cursor = id(page.last())
    }
}

// 转码容器的 creation_time 可能是导入时间，只有原件直通时才可信。
internal fun originalVideo(meta: MediaSourceMeta?, sha256: String): Boolean =
    meta?.mediaKind == MediaSourceMeta.KIND_VIDEO && sha256.length == 64 && meta.contentSha256 == sha256

class CaptureBackfillWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = (applicationContext as BabyApp).container
        val dao = app.db.dao()
        val store = app.photoStore
        val startedAt = store.captureRefreshEpoch.value
        suspend fun <T> fill(
            page: List<T>,
            pathOf: (T) -> String,
            videoHash: (T) -> String? = { null },
            update: suspend (T, CaptureTime) -> Int,
        ) {
            app.webDavSync.betweenSyncs {
                if (app.backupManager.hasPendingRestoreMarkersSync()) return@betweenSyncs
                val sources = app.mediaSourceStore.ensureLoaded().entries
                val changes = page.mapNotNull { row ->
                    val path = pathOf(row)
                    val file = store.existingFileOrNull(path) ?: return@mapNotNull null
                    val hash = videoHash(row)
                    val kind = if (hash == null) MediaSourceMeta.KIND_IMAGE else MediaSourceMeta.KIND_VIDEO
                    val meta = sources[path]?.takeIf { it.mediaKind == kind }
                    val taken = meta?.dateTakenMs ?: 0L
                    val capture = if (hash != null && !originalVideo(meta, hash)) {
                        readCapture({ null }, taken)
                    } else {
                        store.readCaptureTime(Uri.fromFile(file), hash != null, taken)
                    }
                    capture?.let { row to it }
                }
                if (changes.isEmpty()) return@betweenSyncs
                val writes = app.db.withTransaction {
                    changes.sumOf { (row, time) -> update(row, time) }
                }
                if (writes > 0) app.repo.notifyMutated()
            }
        }
        backfillPages(dao::undatedPhotos, { it.id }) { page ->
            fill(page, { it.path }) { photo, time ->
                dao.datePhoto(photo.id, photo.ownerId, photo.path, time.millis, time.source)
            }
        }
        backfillPages(dao::undatedVideos, { it.id }) { page ->
            fill(page, { it.videoPath }, { it.sha256 }) { video, time ->
                dao.dateVideo(video.id, video.syncId, video.diarySyncId, video.videoPath, time.millis, time.source)
            }
        }
        app.webDavSync.betweenSyncs {
            if (startedAt == store.captureRefreshEpoch.value && !app.backupManager.hasPendingRestoreMarkersSync()) {
                app.prefs.captureBackfillPending = false
            }
        }
        Result.success()
    }

    companion object {
        private const val NAME = "capture-backfill"

        internal suspend fun observe(application: BabyApp) {
            val app = application.container
            val work = WorkManager.getInstance(application)
            fun scheduleIfPending() {
                if (app.prefs.captureBackfillPending) {
                    work.enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<CaptureBackfillWorker>().build())
                }
            }
            scheduleIfPending()
            // 同步期间只保留最后一次通知，若已有扫描则等其完成再检查是否需要补扫。
            collectCaptureDownloads(
                app.photoStore.captureRefreshEpoch,
                awaitSync = {
                    delay(2_000L)
                    app.webDavSync.betweenSyncs<Unit> {}
                },
                awaitWorker = {
                    work.getWorkInfosForUniqueWorkFlow(NAME).first { tasks -> tasks.all { it.state.isFinished } }
                },
                enqueue = ::scheduleIfPending,
            )
        }
    }
}
