package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.slf4j.LoggerFactory
import uk.co.sallery.triptyque.meural.MeuralException

/**
 * [Frames] that make sure a canvas really changed. Meural often answers a send with a gateway timeout (502/504)
 * while the canvas goes ahead, but sometimes the canvas doesn't change at all. So after each send this asks the
 * canvas itself ([current], over the local network) what it shows, for up to [waitMillis]; if it still shows
 * something else, it sends once more, and if that doesn't take either, the send fails (and the schedule says so).
 * A canvas that can't be asked is taken at Meural's word.
 *
 * Meural can take a minute to answer while the canvas changed within seconds, so the canvas is also watched while
 * the send is under way: once it shows the new item, the send counts as done (and the schedule records it then).
 * A re-send of the item already showing always waits for Meural, since that's what keeps it up.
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
            val before = runCatching { current(deviceId) }.getOrNull()
            val changedEarly = sendWatching(deviceId, itemId, watch = before != null && before != itemId)
            val sentMillis = (System.nanoTime() - started) / 1_000_000
            if (changedEarly) {
                log.info("Canvas {} shows item {} ({} ms, before Meural answered)", deviceId, itemId, sentMillis)
                return
            }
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

    /**
     * Sends [itemId], meanwhile asking the canvas (when [watch]) whether it has changed; true if it showed the item
     * before Meural answered, in which case the send is dropped. A failed send still counts if the canvas changed.
     */
    private suspend fun sendWatching(deviceId: Long, itemId: Long, watch: Boolean): Boolean = coroutineScope {
        val send = async { runCatching { frames.show(deviceId, itemId) } }
        if (watch) {
            while (true) {
                val done = withTimeoutOrNull(checkEveryMillis) { send.await() }
                if (done != null) break
                if (runCatching { current(deviceId) }.getOrNull() == itemId) {
                    send.cancel()
                    return@coroutineScope true
                }
            }
        }
        val failure = send.await().exceptionOrNull() ?: return@coroutineScope false
        if (runCatching { current(deviceId) }.getOrNull() == itemId) return@coroutineScope false
        throw failure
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
