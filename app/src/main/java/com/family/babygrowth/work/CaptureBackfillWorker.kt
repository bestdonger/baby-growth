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
import kotlinx.coroutines.withContext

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
        Result.success()
    }

    companion object {
        fun schedule(context: Context, initial: Boolean) {
            // 冷启动保留已有任务，扫描期间到达的下载则排在其后。
            WorkManager.getInstance(context).enqueueUniqueWork(
                "capture-backfill",
                if (initial) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<CaptureBackfillWorker>().build(),
            )
        }
    }
}
