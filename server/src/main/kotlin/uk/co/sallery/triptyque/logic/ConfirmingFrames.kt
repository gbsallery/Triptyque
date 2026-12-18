package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.delay
import org.slf4j.LoggerFactory
import uk.co.sallery.triptyque.meural.MeuralException

/**
 * [Frames] that make sure a canvas really changed. Meural often answers a send with a gateway timeout (502/504)
 * while the canvas goes ahead, but sometimes the canvas doesn't change at all. So after each send this asks the
 * canvas itself ([current], over the local network) what it shows, for up to [waitMillis]; if it still shows
 * something else, it sends once more, and if that doesn't take either, the send fails (and the schedule says so).
 * A canvas that can't be asked is taken at Meural's word.
 */
class ConfirmingFrames(
    private val frames: Frames,
    private val current: suspend (deviceId: Long) -> Long?,
    private val waitMillis: Long = 60_000,
    private val checkEveryMillis: Long = 5_000,
) : Frames by frames {
    private val log = LoggerFactory.getLogger(ConfirmingFrames::class.java)

    override suspend fun show(deviceId: Long, itemId: Long) {
        for (attempt in 1..ATTEMPTS) {
            val started = System.nanoTime()
            frames.show(deviceId, itemId)
            val sentMillis = (System.nanoTime() - started) / 1_000_000
            when (val seen = shows(deviceId, itemId)) {
                Seen.YES -> {
                    log.info("Canvas {} shows item {} ({} ms to send{})", deviceId, itemId, sentMillis, if (attempt > 1) ", sent twice" else "")
                    return
                }
                Seen.UNKNOWN -> {
                    log.info("Sent item {} to canvas {} in {} ms; the canvas couldn't be asked whether it shows it", itemId, deviceId, sentMillis)
                    return
                }
                Seen.NO -> log.warn(
                    "Canvas {} still isn't showing item {} {} s after it was sent (attempt {} of {})",
                    deviceId, itemId, (sentMillis + waitMillis) / 1000, attempt, ATTEMPTS,
                )
            }
        }
        throw MeuralException("canvas $deviceId didn't change to item $itemId, even after sending it twice")
    }

    private enum class Seen { YES, NO, UNKNOWN }

    private suspend fun shows(deviceId: Long, itemId: Long): Seen {
        var answered = false
        var waited = 0L
        while (true) {
            val showing = runCatching { current(deviceId) }.getOrNull()
            if (showing == itemId) return Seen.YES
            if (showing != null) answered = true
            if (waited >= waitMillis) return if (answered) Seen.NO else Seen.UNKNOWN
            delay(checkEveryMillis)
            waited += checkEveryMillis
        }
    }

    private companion object {
        const val ATTEMPTS = 2
    }
}
