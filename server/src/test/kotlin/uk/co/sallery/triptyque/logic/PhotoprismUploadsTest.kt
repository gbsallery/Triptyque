package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertEquals

class PhotoprismUploadsTest {
    @Test
    fun `each photo is fetched at the smallest size that still fills a canvas`() {
        // 4:3 landscape: needs 1920 wide (1440 high) to fill 16:9, more than fit_1920's 1200 high allows.
        assertEquals("fit_2560", PhotoprismUploads.sizeFor(4032, 3024))
        // 16:9 landscape fits fit_1920 exactly.
        assertEquals("fit_1920", PhotoprismUploads.sizeFor(3840, 2160))
        // 3:4 portrait: needs 1920 high, beyond fit_2560's 1600.
        assertEquals("fit_4096", PhotoprismUploads.sizeFor(2448, 3264))
        // A small photo can't be enlarged by any size: the smallest that gives it whole.
        assertEquals("fit_1280", PhotoprismUploads.sizeFor(1024, 768))
        assertEquals("fit_4096", PhotoprismUploads.sizeFor(0, 0))
    }

    @Test
    fun `a photo is uploaded when first shown, and Meural items are shown as they are`() = runTest {
        val shown = mutableListOf<Pair<Long, Long>>()
        val frames = object : Frames {
            override suspend fun show(deviceId: Long, itemId: Long) { shown += deviceId to itemId }
            override suspend fun settings(deviceId: Long) = JsonObject(emptyMap())
            override suspend fun update(deviceId: Long, settings: JsonObject) {}
        }
        val photo = PhotoToUpload("p1", "feed0001")
        val uploaded = mutableListOf<PhotoToUpload>()
        val uploading = UploadingFrames(frames, { if (it == -5L) photo else null }) { uploaded += it; 900L }

        uploading.show(1, 42)
        uploading.show(2, -5)

        assertEquals(listOf(1L to 42L, 2L to 900L), shown)
        assertEquals(listOf(photo), uploaded)
        assertFailsWith<ScheduleException> { uploading.show(3, -6) }
    }
}
