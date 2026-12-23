package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.slf4j.LoggerFactory
import uk.co.sallery.triptyque.models.Room
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** A canvas's screen as [Sleep] sees it: the canvas itself in production, a fake in tests. */
interface SleepingCanvas {
    suspend fun asleep(deviceId: Long): Boolean

    suspend fun setAsleep(deviceId: Long, asleep: Boolean)
}

/**
 * Puts a room's canvases to sleep and wakes them.
 *
 * For [settling] after each request it checks that every canvas did as it was told, and tells it again if not: one may
 * have been out of reach, or busy with a picture the schedule sent just before. A canvas that still hasn't done it by
 * then is tried until it does. After that the room is left alone, so a canvas woken by hand stays awake.
 */
class Sleep(
    private val rooms: Rooms,
    private val canvas: SleepingCanvas,
    private val clock: Clock = Clock.systemUTC(),
    private val every: Duration = Duration.ofSeconds(10),
    private val settling: Duration = Duration.ofMinutes(2),
) {
    private val log = LoggerFactory.getLogger(Sleep::class.java)

    /** When each room that hasn't settled was last told to sleep or wake. */
    private val asked = ConcurrentHashMap<String, Instant>()

    /** The canvases that couldn't be reached last time, so that each is logged once and not every [every]. */
    private val unreachable = ConcurrentHashMap.newKeySet<Long>()
    private val wanted = Channel<Unit>(Channel.CONFLATED)

    /** Returns at once: the canvases follow. Asking for what a room is already doing makes sure of it again. */
    suspend fun set(roomId: String, asleep: Boolean): Room {
        val room = rooms.setAsleep(roomId, asleep)
        asked[roomId] = clock.instant()
        log.info("{}: {}", room.name, if (asleep) "going to sleep" else "waking")
        wanted.trySend(Unit)
        return room
    }

    fun start(scope: CoroutineScope): Job = scope.launch {
        while (isActive) {
            try {
                check()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn("Sleep check failed", e)
            }
            withTimeoutOrNull(every.toMillis()) { wanted.receive() }
        }
    }

    /** Checks the rooms that haven't settled; [start] calls this on each request, and [every] so often. */
    suspend fun check() {
        val known = rooms.list().associateBy { it.id }
        for ((roomId, since) in asked.toMap()) {
            val room = known[roomId]
            val done = room == null || coroutineScope {
                room.deviceIds.map { async { follows(it, room.asleep) } }.awaitAll().all { it }
            }
            // Only if nobody has asked again meanwhile.
            if (done && Duration.between(since, clock.instant()) >= settling) asked.remove(roomId, since)
        }
    }

    /** Whether the canvas was already as it should be. If not, it's told. */
    private suspend fun follows(deviceId: Long, asleep: Boolean): Boolean = try {
        val already = canvas.asleep(deviceId) == asleep
        if (!already) canvas.setAsleep(deviceId, asleep)
        unreachable -= deviceId
        already
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (unreachable.add(deviceId)) {
            log.warn("Couldn't {} canvas {}, so trying until it answers: {}", if (asleep) "put to sleep" else "wake", deviceId, e.message)
        }
        false
    }
}
