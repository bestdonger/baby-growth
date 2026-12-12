package com.family.babygrowth

import com.family.babygrowth.data.*
import com.family.babygrowth.data.db.Photo
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId

class CaptureTimeTest {
    private val zone = ZoneId.of("Asia/Shanghai")

    @Test fun originalWins() {
        val chosen = readCapture({ 1234L }, 4567L)!!
        assertEquals(2, chosen.source)
        assertEquals(1234L, chosen.millis)
        assertEquals(1000L, parseCapture("1970:01:01 01:00:01", "+01:00", zone))
        assertEquals(1250L, parseCapture("19700101T000001.250Z", null, zone))
    }

    @Test fun invalidFallsThrough() {
        assertNull(parseCapture("2024:02:30 12:00:00", null, zone))
        assertNull(parseCapture("0000:00:00 00:00:00", null, zone))
        assertEquals(CaptureTime(4567L, 1), readCapture({ throw SecurityException() }, 4567L))
        assertNull(readCapture({ throw SecurityException() }, 0L))
        assertNull(readCapture({ -1L }, -1L))
    }

    @Test(expected = CancellationException::class)
    fun cancellationPropagates() {
        readCapture({ throw CancellationException() }, 4567L)
    }

    @Test fun localZone() {
        assertEquals(0L, parseCapture("1970:01:01 08:00:00", null, zone))
    }

    @Test fun editKeepsTime() {
        val old = Photo(9, Photo.DIARY, 3, "a", capturedAt = 1234, captureSource = 2)
        val edited = diaryPhotos(3, listOf("b", "a"), listOf(old), mapOf("b" to CaptureTime(5678, 1)))
        assertEquals(old.copy(id = 0, sort = 1), edited.last())
        assertEquals(5678L, edited.first().capturedAt)
        assertEquals(1, edited.first().captureSource)
    }
}
