package com.family.babygrowth

import android.content.ContextWrapper
import com.family.babygrowth.data.PhotoStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PhotoStoreMediaRefreshTest {

    private fun createPhotoStore(rootDir: File): PhotoStore {
        val fakeCtx = object : ContextWrapper(null) {
            override fun getFilesDir(): File = rootDir
        }
        return PhotoStore(fakeCtx)
    }

    @Test
    fun existingFileOrNull_rejectsMissingEmptyAndTraversalAndAcceptsNonEmptyMedia() {
        val tempRoot = Files.createTempDirectory("photostore_test").toFile()
        try {
            val store = createPhotoStore(tempRoot)

            // Missing file returns null
            assertNull(store.existingFileOrNull("photos/sync_1.webp"))
            assertNull(store.existingFileOrNull("../escape.webp"))

            // Zero-byte placeholder file returns null
            val target = store.fileOf("photos/sync_1.webp")
            target.writeBytes(ByteArray(0))
            assertNull(store.existingFileOrNull("photos/sync_1.webp"))

            // Non-empty file returns valid File
            target.writeBytes(byteArrayOf(1, 2, 3, 4))
            val found = store.existingFileOrNull("photos/sync_1.webp")
            assertNotNull(found)
            assertEquals(target.canonicalPath, found!!.canonicalPath)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun notifyMediaDownloaded_advancesMediaEpochForPhotosAndBothEpochsForAvatars() {
        val tempRoot = Files.createTempDirectory("photostore_epoch_test").toFile()
        try {
            val store = createPhotoStore(tempRoot)
            assertEquals(0, store.mediaRefreshEpoch.value)
            assertEquals(0, store.avatarRefreshEpoch.value)

            store.notifyMediaDownloaded("photos/abc.webp")
            assertEquals(1, store.mediaRefreshEpoch.value)
            assertEquals(0, store.avatarRefreshEpoch.value)

            store.notifyMediaDownloaded("videos/clip.mp4")
            assertEquals(2, store.mediaRefreshEpoch.value)
            assertEquals(0, store.avatarRefreshEpoch.value)

            store.notifyMediaDownloaded("avatars/mom.webp")
            assertEquals(3, store.mediaRefreshEpoch.value)
            assertEquals(1, store.avatarRefreshEpoch.value)

            store.notifyMediaDownloaded(null)
            assertEquals(4, store.mediaRefreshEpoch.value)
            assertEquals(2, store.avatarRefreshEpoch.value)

            store.notifyAvatarDownloaded()
            assertEquals(5, store.mediaRefreshEpoch.value)
            assertEquals(3, store.captureRefreshEpoch.value)
            store.notifyMediaDownloaded("photos/new.webp", localImport = true)
            assertEquals(6, store.mediaRefreshEpoch.value)
            assertEquals(3, store.captureRefreshEpoch.value)
            assertEquals(3, store.avatarRefreshEpoch.value)
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
