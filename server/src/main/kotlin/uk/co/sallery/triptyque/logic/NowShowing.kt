package uk.co.sallery.triptyque.logic

import org.slf4j.LoggerFactory
import uk.co.sallery.triptyque.meural.LocalMeural
import uk.co.sallery.triptyque.meural.LocalMeuralException
import uk.co.sallery.triptyque.models.Artwork
import uk.co.sallery.triptyque.models.NowShowing
import uk.co.sallery.triptyque.models.toArtwork
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * Works out what each canvas is showing and fetches its background text.
 *
 * Meural's cloud only learns what a canvas shows when the canvas next syncs, which can be hours behind,
 * so the canvas itself is asked first over the local network; the cloud's last report is the fallback.
 * Artwork details rarely change and are cached, but not beyond the life of their signed image URLs.
 */
class NowShowingService(
    private val devices: Devices,
    private val local: LocalMeural,
    private val clock: Clock = Clock.systemUTC(),
) {
    private data class Cached(val artwork: Artwork, val fetchedAt: Instant)

    private val artworks = ConcurrentHashMap<Long, Cached>()
    private val log = LoggerFactory.getLogger(NowShowingService::class.java)

    suspend fun nowShowing(deviceId: Long): NowShowing {
        val device = devices.meuralDevices().firstOrNull { it.id == deviceId } ?: throw UnknownDeviceException(deviceId)
        val fromFrame = device.localIp?.takeIf { it.isNotBlank() }?.let { ip ->
            try {
                local.galleryStatus(ip)
            } catch (e: LocalMeuralException) {
                log.info("{} didn't answer locally, using Meural's last report: {}", device.alias, e.message)
                null
            }
        }
        val itemId = fromFrame?.currentItem ?: device.frameStatus?.currentItem
        return NowShowing(
            source = if (fromFrame?.currentItem != null) "frame" else "cloud",
            galleryName = fromFrame?.galleryName,
            artwork = itemId?.let { artwork(it) },
        )
    }

    private suspend fun artwork(id: Long): Artwork {
        artworks[id]?.takeIf { Duration.between(it.fetchedAt, clock.instant()) < CACHE_LIFETIME }?.let { return it.artwork }
        return devices.item(id).toArtwork().also { artworks[id] = Cached(it, clock.instant()) }
    }

    private companion object {
        /** Signed image URLs last about four hours; refetch well before then. */
        val CACHE_LIFETIME: Duration = Duration.ofHours(1)
    }
}
