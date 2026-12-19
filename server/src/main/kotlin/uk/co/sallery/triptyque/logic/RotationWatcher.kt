package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import uk.co.sallery.triptyque.meural.LocalMeural
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * Notices when a canvas is physically turned. Canvases don't announce it, but their local status check reports
 * the accelerometer's reading ("landscape" or "portrait") in a tenth of a second, so it is read every few seconds.
 * A change is passed to [onTurn] (the scheduler, which puts up something of the right shape).
 */
class RotationWatcher(
    private val devices: Devices,
    private val local: LocalMeural,
    private val onTurn: suspend (deviceId: Long, orientation: String) -> Unit,
    private val clock: Clock = Clock.systemUTC(),
    private val interval: Duration = Duration.ofSeconds(5),
    private val deviceListAge: Duration = Duration.ofMinutes(5),
) {
    private val log = LoggerFactory.getLogger(RotationWatcher::class.java)
    private val known = ConcurrentHashMap<Long, String>()
    private var canvases: Map<Long, String> = emptyMap()
    private var listedAt: Instant? = null

    fun start(scope: CoroutineScope): Job = scope.launch {
        while (isActive) {
            try {
                check()
            } catch (e: Exception) {
                log.debug("Rotation check skipped: {}", e.message)
            }
            delay(interval.toMillis())
        }
    }

    /** Each canvas's orientation as last read. */
    fun orientations(): Map<Long, String> = known.toMap()

    /** Reads every canvas once; [start] calls this every [interval]. */
    suspend fun check() {
        val now = clock.instant()
        if (listedAt == null || Duration.between(listedAt, now) >= deviceListAge) {
            canvases = devices.meuralDevices().mapNotNull { d -> d.localIp?.takeIf { it.isNotBlank() }?.let { d.id to it } }.toMap()
            listedAt = now
        }
        val readings = coroutineScope {
            canvases.map { (id, ip) -> async { id to runCatching { local.system(ip).first.orientation }.getOrNull() } }.awaitAll()
        }
        for ((id, orientation) in readings) {
            if (orientation == null) continue
            devices.sensed(id, orientation)
            val before = known.put(id, orientation)
            if (before != null && before != orientation) {
                log.info("Canvas {} turned from {} to {}", id, before, orientation)
                try {
                    onTurn(id, orientation)
                } catch (e: Exception) {
                    log.warn("Couldn't respond to canvas {} turning", id, e)
                }
            }
        }
    }
}
