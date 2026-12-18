package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.test.runTest
import uk.co.sallery.triptyque.meural.GalleryStatus
import uk.co.sallery.triptyque.meural.SdCard
import uk.co.sallery.triptyque.meural.SdVideo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SdCardPlayerTest {
    /** A canvas whose card holds keys 1–3 and last played 2, and that is showing a Meural item (gallery 5). */
    private class FakeCanvas : SdCanvas {
        val card = SdCard("1", "meural1", listOf(SdVideo(1, "Rain.mp4"), SdVideo(2, "Hill.mp4"), SdVideo(3, "Pond.mp4")))
        var gallery = 5L
        var item = 28406497L
        var lastPlayed = 2L
        val commands = mutableListOf<String>()

        override suspend fun card(deviceId: Long) = card
        override suspend fun status(deviceId: Long) = GalleryStatus(item, gallery, null)
        override suspend fun start(deviceId: Long, galleryId: String) {
            commands += "start"
            gallery = galleryId.toLong()
            item = lastPlayed
        }
        override suspend fun next(deviceId: Long) {
            commands += "next"
            item = item % 3 + 1
            lastPlayed = item
        }
    }

    private val canvas = FakeCanvas()
    private val player = SdCardPlayer(canvas, settleMillis = 10)

    @Test
    fun `starts the card, then swipes on until the wanted video plays`() = runTest {
        player.play(57042, 1)

        assertEquals(listOf("start", "next", "next"), canvas.commands, "resumes at 2, then 3, then 1")
        assertEquals(1L, canvas.item)
        assertTrue(player.playing(57042, 1))
        assertTrue(!player.playing(57042, 3))
    }

    @Test
    fun `a video already playing is left alone, so a re-send doesn't restart it`() = runTest {
        player.play(57042, 2)
        canvas.commands.clear()

        player.play(57042, 2)

        assertEquals(emptyList(), canvas.commands)
    }

    @Test
    fun `off the card, nothing counts as playing, and a video the card lost is refused`() = runTest {
        canvas.item = 2 // a Meural item that happens to share the key's number
        assertTrue(!player.playing(57042, 2), "gallery 5 isn't the card")
        assertFailsWith<ScheduleException> { player.play(57042, 9) }
        assertEquals(emptyList(), canvas.commands)
    }
}
