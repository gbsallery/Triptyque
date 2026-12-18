package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.delay
import org.slf4j.LoggerFactory
import uk.co.sallery.triptyque.meural.GalleryStatus
import uk.co.sallery.triptyque.meural.SdCard

/** An SD-card video a schedule can play: it's on [deviceId]'s card, at [key]. */
data class SdVideoToPlay(val deviceId: Long, val key: Int, val title: String?)

/** What [SdCardPlayer] needs from a canvas's local API. */
interface SdCanvas {
    suspend fun card(deviceId: Long): SdCard?
    suspend fun status(deviceId: Long): GalleryStatus

    /** Starts the canvas on its card: it resumes the video it played last. */
    suspend fun start(deviceId: Long, galleryId: String)

    /** Moves the card on to its next video (a right swipe). */
    suspend fun next(deviceId: Long)
}

/**
 * Plays a chosen video from a canvas's SD card. The canvas can't be told which video to play
 * (`change_item` just blanks the screen), but it resumes its card where it left off and a right swipe moves to the
 * next video, while `current_item` names the one playing: so start the card, then swipe until it's the one wanted.
 */
class SdCardPlayer(
    private val canvas: SdCanvas,
    private val settleMillis: Long = 4_000,
) {
    private val log = LoggerFactory.getLogger(SdCardPlayer::class.java)

    suspend fun play(deviceId: Long, key: Int) {
        val card = canvas.card(deviceId) ?: throw ScheduleException("Canvas $deviceId has no SD card")
        if (card.videos.none { it.key == key }) throw ScheduleException("Canvas $deviceId's SD card no longer holds video $key")
        if (onCard(canvas.status(deviceId), card) == key) return // already playing: leave it be
        canvas.start(deviceId, card.galleryId)
        delay(settleMillis)
        repeat(card.videos.size) {
            if (onCard(canvas.status(deviceId), card) == key) {
                log.info("Canvas {} plays video {} from its SD card", deviceId, key)
                return
            }
            canvas.next(deviceId)
            delay(settleMillis)
        }
        if (onCard(canvas.status(deviceId), card) != key) throw ScheduleException("Canvas $deviceId didn't reach video $key on its SD card")
    }

    /** Whether the canvas is still on its card at video [key]. */
    suspend fun playing(deviceId: Long, key: Int): Boolean {
        val card = canvas.card(deviceId) ?: return false
        return onCard(canvas.status(deviceId), card) == key
    }

    private fun onCard(status: GalleryStatus, card: SdCard): Int? =
        status.currentItem?.toInt()?.takeIf { status.currentGallery?.toString() == card.galleryId }
}

/** Plays SD-card videos through [player]; everything else goes on to [frames]. */
class SdCardFrames(
    private val frames: Frames,
    private val video: (Long) -> SdVideoToPlay?,
    private val player: SdCardPlayer,
) : Frames by frames {
    override suspend fun show(deviceId: Long, itemId: Long) {
        val wanted = video(itemId) ?: return frames.show(deviceId, itemId)
        if (wanted.deviceId != deviceId) throw ScheduleException("${wanted.title ?: "That video"} is on another canvas's SD card")
        player.play(deviceId, wanted.key)
    }

    override suspend fun playing(deviceId: Long, itemId: Long): Boolean? {
        val wanted = video(itemId) ?: return frames.playing(deviceId, itemId)
        return wanted.deviceId == deviceId && player.playing(deviceId, wanted.key)
    }
}
