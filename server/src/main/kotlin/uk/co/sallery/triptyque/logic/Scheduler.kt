package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.slf4j.LoggerFactory
import uk.co.sallery.triptyque.dao.DisplayState
import uk.co.sallery.triptyque.dao.PlaysFile
import uk.co.sallery.triptyque.dao.ScheduleFile
import uk.co.sallery.triptyque.dao.ScheduleRun
import uk.co.sallery.triptyque.dao.ScheduleStore
import uk.co.sallery.triptyque.models.DisplayStatus
import uk.co.sallery.triptyque.models.LibraryItem
import uk.co.sallery.triptyque.models.PickOrder
import uk.co.sallery.triptyque.models.PlayCount
import uk.co.sallery.triptyque.models.RefreshMode
import uk.co.sallery.triptyque.models.Room
import uk.co.sallery.triptyque.models.Schedule
import uk.co.sallery.triptyque.models.ScheduleUpdate
import uk.co.sallery.triptyque.models.ScheduleView
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

class ScheduleException(message: String) : Exception(message)

/** The canvases as a schedule sees them: the Meural cloud in production, a fake in tests. */
interface Frames {
    /** Puts an item up on a canvas. */
    suspend fun show(deviceId: Long, itemId: Long)

    /** A canvas's settings, as Meural reports them. */
    suspend fun settings(deviceId: Long): JsonObject

    /** Changes some of a canvas's settings, leaving the rest alone. */
    suspend fun update(deviceId: Long, settings: JsonObject)

    /**
     * For an item that ends by itself (an SD-card video), whether it's still playing on the canvas; null for
     * everything else, which stays up until the schedule changes it.
     */
    suspend fun playing(deviceId: Long, itemId: Long): Boolean? = null
}

/** [Frames] through Meural's cloud API. */
class MeuralFrames(private val devices: Devices) : Frames {
    override suspend fun show(deviceId: Long, itemId: Long) = devices.withMeural { showItem(it, deviceId, itemId) }

    override suspend fun settings(deviceId: Long) = devices.withMeural { json(it, "/devices/$deviceId") }

    override suspend fun update(deviceId: Long, settings: JsonObject) = devices.withMeural { updateDevice(it, deviceId, settings) }
}

/**
 * Plays each room's schedule on its canvases.
 *
 * Every [TICK_SECONDS] it checks each switched-on schedule: canvases newly in the room (or all of them, when
 * Triptyque starts or the schedule is switched on) get an item from the current collection, and once the
 * schedule's interval has passed, its [RefreshMode] says which canvases get a new one. A collection is
 * finished once every item in it has been shown, and the schedule moves on to the next, wrapping around.
 *
 * Meural shows an item sent from the cloud as a "preview" and then goes back to the canvas's own playlist,
 * and canvases rotate playlists and follow Meural's scheduler by themselves. So while a schedule runs, it turns
 * those off and lengthens the preview (see [HOLD]), re-sending each item before its preview ends; the canvas's
 * own settings are kept and put back when the schedule is switched off.
 *
 * It sends nothing to a room that's asleep, so nothing is used up while nobody's looking.
 */
class Scheduler(
    private val rooms: Rooms,
    private val frames: Frames,
    private val library: () -> List<LibraryItem>,
    private val store: ScheduleStore,
    private val clock: Clock = Clock.systemUTC(),
    private val random: Random = Random.Default,
    /** A room's canvases in the order they hang (a triptych's items go up in this order). */
    private val hangOrder: suspend (Room) -> List<Long> = { it.deviceIds },
) {
    private val log = LoggerFactory.getLogger(Scheduler::class.java)
    private val lock = Mutex()
    // Replaced whole (never changed in place), so the views can read it without waiting for a change to finish.
    @Volatile private var file: ScheduleFile = store.load()
    private var plays: Map<Long, PlayCount> = store.loadPlays().plays.associateBy { it.itemId }

    /** Rooms whose canvases have all been given something since Triptyque started or the schedule was switched on. */
    private val filled = ConcurrentHashMap.newKeySet<String>()
    private val errors = ConcurrentHashMap<String, String>()

    /** Where [advance] does its work, once [start] has been called. */
    @Volatile private var scope: CoroutineScope? = null

    fun start(scope: CoroutineScope): Job = scope.also { this.scope = it }.launch {
        while (isActive) {
            try {
                tick()
            } catch (e: Exception) {
                log.warn("Schedule tick failed", e)
            }
            delay(TICK_SECONDS * 1000)
        }
    }

    /** Every room's schedule, including the empty, switched-off schedules of rooms that don't have one yet. */
    // Views don't wait for the lock: a change can hold it for a minute or more while canvases answer, and the
    // page should meanwhile show each canvas's new item as soon as it's confirmed.
    fun list(): List<ScheduleView> = rooms.list().map { viewOf(it.id) }

    fun view(roomId: String): ScheduleView {
        room(roomId)
        return viewOf(roomId)
    }

    suspend fun update(roomId: String, update: ScheduleUpdate): ScheduleView = lock.withLock {
        room(roomId)
        if (update.intervalMinutes !in 1..MAX_INTERVAL_MINUTES) {
            throw ScheduleException("The interval must be between 1 and $MAX_INTERVAL_MINUTES minutes")
        }
        val collections = update.collections.map { it.trim() }.filter { it.isNotEmpty() }
        if (update.enabled && collections.isEmpty()) throw ScheduleException("Add a collection before switching the schedule on")

        val before = scheduleOf(roomId)
        val after = Schedule(
            roomId, collections, update.order, update.mode, update.intervalMinutes, update.enabled,
            plays = update.plays.filterKeys { it in collections },
        )
        var run = runOf(roomId)
        if (before.enabled && !after.enabled) {
            run?.let { restore(it, it.originals.keys) }
            run = null
            filled -= roomId
            errors -= roomId
        } else if (run != null && before.collections != after.collections) {
            // Carry on with the same collection if it's still there; otherwise start from the top.
            val current = before.collections.getOrNull(run.collectionIndex)
            val index = after.collections.indexOf(current)
            run = if (index >= 0) run.copy(collectionIndex = index) else run.copy(collectionIndex = 0, shown = emptyList())
        }
        if (!before.enabled && after.enabled) filled -= roomId
        save(file.schedules.filter { it.roomId != roomId } + after, run, roomId)
        viewOf(roomId)
    }

    /**
     * Rewrites schedules' collection entries that [isCollection] doesn't recognise (older schedules named Library
     * collections) with what [replacement] gives for them. Runs once at startup, before [start].
     */
    suspend fun migrate(isCollection: (String) -> Boolean, replacement: suspend (String) -> String) = lock.withLock {
        var changed = false
        val schedules = file.schedules.map { schedule ->
            if (schedule.collections.all(isCollection)) {
                schedule
            } else {
                changed = true
                schedule.copy(collections = schedule.collections.map { if (isCollection(it)) it else replacement(it) })
            }
        }
        if (changed) {
            file = file.copy(schedules = schedules)
            store.save(file)
        }
    }

    /** Names of the rooms whose schedules play a collection. */
    fun roomsUsing(collectionId: String): List<String> {
        val names = rooms.list().associate { it.id to it.name }
        return file.schedules.filter { collectionId in it.collections }.map { names[it.roomId] ?: "a room that has gone" }
    }

    /** How often each item has been shown for at least [COUNT_AFTER_SECONDS]. */
    fun plays(): List<PlayCount> = plays.values.sortedByDescending { it.lastShownAt }

    /** Runs every switched-on schedule once; [start] calls this every [TICK_SECONDS]. */
    suspend fun tick() = lock.withLock {
        val now = clock.instant().epochSecond
        val known = rooms.list().associateBy { it.id }
        for (schedule in file.schedules.filter { it.enabled }) {
            val room = known[schedule.roomId]?.takeIf { !it.asleep } ?: continue
            val problems = mutableListOf<String>()
            try {
                step(schedule, room, now, problems)
            } catch (e: Exception) {
                log.warn("Schedule for {} failed", room.name, e)
                problems += e.message ?: e::class.simpleName ?: "Unknown error"
            }
            if (problems.isEmpty()) errors -= room.id else errors[room.id] = problems.joinToString("; ")
        }
    }

    /**
     * One pass of a room's schedule. Progress is saved as it goes, so a canvas that fails (and is tried again
     * next time) never loses what happened on the others, nor the settings to put back.
     */
    private suspend fun step(schedule: Schedule, room: Room, now: Long, problems: MutableList<String>) {
        var run = runOf(room.id) ?: ScheduleRun(room.id)
        fun keep(updated: ScheduleRun) {
            run = updated
            save(file.schedules, run, room.id)
        }
        suspend fun attempt(deviceId: Long, what: String, action: suspend () -> Unit) = attempt(room, problems, deviceId, what, action)

        val gone = run.originals.keys - room.deviceIds.toSet()
        if (gone.isNotEmpty()) {
            restore(run, gone)
            keep(
                run.copy(
                    originals = run.originals - gone,
                    orientations = run.orientations - gone,
                    held = run.held - gone,
                    displays = run.displays.filter { it.deviceId !in gone },
                ),
            )
        }

        // Take each canvas over: note its own settings (saved before anything changes), then apply HOLD.
        for (deviceId in room.deviceIds.filter { it !in run.held }) {
            if (deviceId !in run.originals) {
                var settings: JsonObject? = null
                if (!attempt(deviceId, "read the settings") { settings = frames.settings(deviceId) }) continue
                val own = JsonObject(settings!!.filterKeys { it in HOLD })
                // Already set as a schedule sets them, so the canvas's own settings were lost: assume Meural's usual ones.
                val original = if (sameSettings(own, HOLD)) USUAL else own
                keep(
                    run.copy(
                        originals = run.originals + (deviceId to original),
                        orientations = run.orientations + (deviceId to (settings!!.text("orientation") ?: "horizontal")),
                    ),
                )
            }
            if (attempt(deviceId, "change the settings") { frames.update(deviceId, HOLD) }) keep(run.copy(held = run.held + deviceId))
        }

        val ready = room.deviceIds.filter { it in run.held }
        val showing = run.displays.associateBy { it.deviceId }
        val mode = schedule.playOf(schedule.collections.getOrNull(run.collectionIndex.mod(schedule.collections.size.coerceAtLeast(1)))).mode
        val targets: List<Long> = when {
            ready.isEmpty() -> emptyList()
            filled.add(room.id) -> ready
            ready.any { it !in showing } -> ready.filter { it !in showing }
            now - (run.lastChangeAt ?: 0) < schedule.intervalMinutes * 60L -> emptyList()
            run.triptych -> ready // a triptych is replaced whole
            else -> when (mode) {
                RefreshMode.ALL -> ready
                RefreshMode.ONE_AT_RANDOM -> listOf(ready.random(random))
                RefreshMode.OLDEST -> listOf(ready.minBy { showing[it]?.since ?: 0 })
            }
        }

        // An SD-card video plays to its end: its canvas sits out changes until then, and changes as soon as it's over.
        val videos = library().filter { it.onlyOn != null }.map { it.id }.toSet()
        val playing = mutableSetOf<Long>()
        val ended = mutableSetOf<Long>()
        for (display in run.displays.filter { it.itemId in videos && it.deviceId in ready }) {
            var still: Boolean? = null
            attempt(display.deviceId, "check on video ${display.itemId}") { still = frames.playing(display.deviceId, display.itemId) }
            when (still) {
                true -> playing += display.deviceId
                false -> ended += display.deviceId
                null -> {}
            }
        }
        val due = targets - playing
        run = showOn(schedule, room, run, (due + ended).distinct(), now, problems, resetTimer = due.isNotEmpty())

        val resent = coroutineScope {
            run.displays.filter { now - it.sentAt >= RESEND_AFTER_SECONDS && it.itemId !in videos }
                .map { display -> async { display.deviceId.takeIf { attempt(it, "re-send item ${display.itemId}") { frames.show(it, display.itemId) } } } }
                .awaitAll()
                .filterNotNull()
                .toSet()
        }
        keep(
            run.copy(
                displays = run.displays.map { display ->
                    var updated = display
                    if (display.deviceId in resent) updated = updated.copy(sentAt = now)
                    if (!display.counted && now - display.since >= COUNT_AFTER_SECONDS) {
                        count(display.itemId, now)
                        updated = updated.copy(counted = true)
                    }
                    updated
                },
            ),
        )
    }

    /** Picks an item for each of [targets] and sends them all at once (Meural takes a while over each). */
    private suspend fun showOn(
        schedule: Schedule,
        room: Room,
        start: ScheduleRun,
        targets: List<Long>,
        now: Long,
        problems: MutableList<String>,
        resetTimer: Boolean = true,
        mustFit: Boolean = false,
    ): ScheduleRun {
        var run = start
        val picks = mutableListOf<Pair<Long, LibraryItem>>()
        var planned = run
        var triptych = false
        var queue = targets
        while (queue.isNotEmpty()) {
            val deviceId = queue.first()
            queue = queue.drop(1)
            val elsewhere = planned.displays.filter { it.deviceId != deviceId }.map { it.itemId } + picks.map { it.second.id }
            val shapes = room.deviceIds.filter { it in run.held }.map { run.orientations[it] }.ifEmpty { listOf(run.orientations[deviceId]) }
            val current = planned.displays.firstOrNull { it.deviceId == deviceId }?.itemId
            val (item, next) = pick(
                schedule, planned, deviceId, run.orientations[deviceId], elsewhere.toSet(), mustFit,
                solo = triptych || mustFit, shapes = shapes, current = current,
            ) ?: continue
            val byId = library().associateBy { it.id }
            val canvases = hangOrder(room).filter { it in run.held }
            // A triptych goes up only if each of its items suits the canvas it would be on; otherwise this item goes
            // up on its own.
            val members = item.triptychs[schedule.collections[next.collectionIndex]]
                ?.takeIf { m -> canvases.zip(m).all { (canvas, id) -> byId[id]?.let { fits(it, run.orientations[canvas]) } == true } }
            if (members != null && !triptych) {
                // Part of a triptych: its items go up together, one per canvas in hang order; any canvas left over
                // gets an item of its own.
                triptych = true
                picks.clear()
                canvases.zip(members).forEach { (canvas, id) -> byId[id]?.let { picks += canvas to it } }
                planned = next.copy(shown = (next.shown + members).distinct())
                queue = canvases.drop(members.size)
                continue
            }
            picks += deviceId to item
            planned = next.copy(shown = next.shown + item.id)
        }
        // Each canvas is recorded as soon as it confirms, so the page keeps up with canvases that answer at
        // different speeds (the caller holds the lock; this guards the parallel sends against each other).
        val progress = Mutex()
        var recorded = run
        val sent = coroutineScope {
            picks.map { (deviceId, item) ->
                async {
                    (deviceId to item).takeIf { attempt(room, problems, deviceId, "show item ${item.id}") { frames.show(deviceId, item.id) } }
                        ?.also {
                            progress.withLock {
                                recorded = recorded.copy(
                                    displays = recorded.displays.filter { it.deviceId != deviceId } + DisplayState(deviceId, item.id, now, now),
                                )
                                save(file.schedules, recorded, room.id)
                            }
                        }
                }
            }.awaitAll()
                .filterNotNull()
        }
        // An item that couldn't be shown counts as shown all the same, so the next try picks another: one a canvas
        // can't take (a download that never finishes) would otherwise be sent to it again at every change.
        if (sent.isEmpty()) {
            run = run.copy(shown = planned.shown, collectionIndex = planned.collectionIndex)
            save(file.schedules, run, room.id)
        } else {
            val sentIds = sent.map { it.first }.toSet()
            run = planned.copy(
                displays = planned.displays.filter { it.deviceId !in sentIds } +
                    sent.map { (deviceId, item) -> DisplayState(deviceId, item.id, now, now) },
                lastChangeAt = if (resetTimer || triptych) now else run.lastChangeAt,
                triptych = if (mustFit) run.triptych else triptych,
            )
            save(file.schedules, run, room.id)
        }
        return run
    }

    private suspend fun attempt(
        room: Room,
        problems: MutableList<String>,
        deviceId: Long,
        what: String,
        action: suspend () -> Unit,
    ): Boolean = try {
        action()
        true
    } catch (e: Exception) {
        log.warn("Schedule for {}: couldn't {} on canvas {}", room.name, what, deviceId, e)
        problems += "Canvas $deviceId: ${e.message ?: e::class.simpleName}"
        false
    }

    /**
     * Changes what the room's canvases show now, as if the interval had just passed, and restarts the timer.
     * Meural takes up to a minute over it, so once [start]ed this returns at once and the change follows.
     *
     * Given a [collection] of the schedule's, it jumps there instead: that collection starts from the beginning,
     * and every canvas changes to it, whatever the collection's refresh mode.
     */
    suspend fun advance(roomId: String, collection: String? = null): ScheduleView {
        // Checked without the lock, so the request answers at once even while a change is under way; the
        // advance itself waits its turn in the background.
        if (room(roomId).asleep) throw ScheduleException(ASLEEP)
        if (!scheduleOf(roomId).enabled) throw ScheduleException("Switch the schedule on first")
        if (runOf(roomId)?.held.isNullOrEmpty()) throw ScheduleException("The schedule hasn't started yet: try again in a few seconds")
        if (collection != null && collection !in scheduleOf(roomId).collections) {
            throw ScheduleException("That collection isn't in this schedule")
        }
        val background = scope ?: return advanceNow(roomId, collection)
        background.launch {
            try {
                advanceNow(roomId, collection)
            } catch (e: Exception) {
                log.warn("Advancing the schedule for room {} failed", roomId, e)
                errors[roomId] = e.message ?: e::class.simpleName ?: "Unknown error"
            }
        }
        return viewOf(roomId)
    }

    private suspend fun advanceNow(roomId: String, collection: String? = null): ScheduleView = lock.withLock {
        val room = room(roomId)
        if (room.asleep) throw ScheduleException(ASLEEP)
        val schedule = scheduleOf(roomId)
        if (!schedule.enabled) throw ScheduleException("Switch the schedule on first")
        val held = runOf(roomId) ?: throw ScheduleException("The schedule hasn't started yet: try again in a few seconds")
        val index = collection?.let { schedule.collections.indexOf(it) }
        if (index == -1) throw ScheduleException("That collection isn't in this schedule")
        val run = if (index == null) held else held.copy(collectionIndex = index, shown = emptyList())
        val ready = room.deviceIds.filter { it in run.held }
        if (ready.isEmpty()) throw ScheduleException("The schedule hasn't taken over any canvases yet")
        val showing = run.displays.associateBy { it.deviceId }
        val targets = if (index != null) ready else when (schedule.mode) {
            RefreshMode.ALL -> ready
            RefreshMode.ONE_AT_RANDOM -> listOf(ready.random(random))
            RefreshMode.OLDEST -> listOf(ready.minBy { showing[it]?.since ?: 0 })
        }
        val problems = mutableListOf<String>()
        showOn(schedule, room, run, targets, clock.instant().epochSecond, problems)
        if (problems.isEmpty()) errors -= roomId else errors[roomId] = problems.joinToString("; ")
        viewOf(roomId)
    }

    /**
     * A canvas has been turned (see [RotationWatcher]): if a running schedule holds it, note its new orientation
     * and put up something of the right shape at once. Returns whether anything was sent.
     */
    suspend fun rotated(deviceId: Long, orientation: String): Boolean = lock.withLock {
        val now = clock.instant().epochSecond
        val room = rooms.list().firstOrNull { deviceId in it.deviceIds } ?: return false
        val schedule = scheduleOf(room.id).takeIf { it.enabled } ?: return false
        val run = runOf(room.id)?.takeIf { deviceId in it.held } ?: return false
        val turned = run.copy(orientations = run.orientations + (deviceId to orientation))
        save(file.schedules, turned, room.id)
        if (room.asleep) return false
        val problems = mutableListOf<String>()
        // A turn changes one canvas only, so the room's timer carries on as it was.
        val after = showOn(schedule, room, turned, listOf(deviceId), now, problems, resetTimer = false, mustFit = true)
        if (problems.isNotEmpty()) errors[room.id] = problems.joinToString("; ")
        after.displays.any { it.deviceId == deviceId && it.since == now }
    }

    private fun sameSettings(a: JsonObject, b: JsonObject) =
        a.keys == b.keys && a.all { (key, value) -> (value as? JsonPrimitive)?.contentOrNull == (b[key] as? JsonPrimitive)?.contentOrNull }

    /**
     * The next item for a canvas, and the run moved on to its collection: unseen items of the current collection
     * first (those matching the canvas's orientation if there are any), then the next collection once every
     * item in this one has been shown. Null if no collection has anything to show.
     */
    /**
     * The next item for [deviceId], of its shape ([orientation]): a canvas ignores an item of the other shape (while
     * reporting it as showing), so a portrait photo sent to a landscape canvas never appears. A collection is
     * finished once everything in it that suits one of the room's canvases ([shapes]) has been shown; until then a
     * canvas that has had all of its shape gets one again (not one up elsewhere), rather than nothing.
     */
    private fun pick(
        schedule: Schedule,
        start: ScheduleRun,
        deviceId: Long,
        orientation: String?,
        onOthers: Set<Long>,
        mustFit: Boolean = false,
        /** Not an item in a triptych (filling canvases a triptych leaves over, or a single turned canvas). */
        solo: Boolean = false,
        shapes: Collection<String?> = listOf(orientation),
        current: Long? = null,
    ): Pair<LibraryItem, ScheduleRun>? {
        if (schedule.collections.isEmpty()) return null
        val items = library()
        var run = start.copy(collectionIndex = start.collectionIndex.mod(schedule.collections.size))
        repeat(schedule.collections.size + 1) {
            val name = schedule.collections[run.collectionIndex]
            val order = schedule.playOf(name).order
            val eligible = items.filter { item ->
                name in item.collections && (order != PickOrder.TRIPTYCHS || name in item.triptychs) && !(solo && name in item.triptychs)
            }
            val forRoom = eligible.filter { item -> shapes.any { fits(item, it) } }
            if (forRoom.any { it.id !in run.shown }) {
                val pool = eligible.filter { (it.onlyOn == null || it.onlyOn == deviceId) && fits(it, orientation) }
                val unseen = pool.filter { it.id !in run.shown }
                val available = unseen.filter { it.id !in onOthers }
                if (available.isNotEmpty()) {
                    return (if (order == PickOrder.RANDOM) available.random(random) else available.first()) to run
                }
                if (unseen.isNotEmpty() && !mustFit) return null // what's left of its shape is already up elsewhere
                // Nothing new of its shape: show one again, so the canvas still changes.
                val again = pool.filter { it.id !in onOthers && it.id != current }.ifEmpty { pool.filter { it.id !in onOthers } }
                return again.randomOrNull(random)?.let { it to run }
            }
            run = run.copy(collectionIndex = (run.collectionIndex + 1) % schedule.collections.size, shown = emptyList())
        }
        return null
    }

    private fun fits(item: LibraryItem, deviceOrientation: String?) = when (deviceOrientation) {
        "vertical", "portrait" -> item.orientation != "landscape"
        else -> item.orientation != "portrait"
    }

    private fun count(itemId: Long, now: Long) {
        val before = plays[itemId]
        plays = plays + (itemId to PlayCount(itemId, (before?.count ?: 0) + 1, now))
        store.savePlays(PlaysFile(plays.values.toList()))
    }

    /** Puts back the canvases' own settings. Best effort: a canvas that can't be reached keeps the schedule's. */
    private suspend fun restore(run: ScheduleRun, deviceIds: Set<Long>) {
        for (deviceId in deviceIds) {
            val original = run.originals[deviceId] ?: continue
            try {
                frames.update(deviceId, original)
            } catch (e: Exception) {
                log.warn("Couldn't restore the settings of canvas {}", deviceId, e)
            }
        }
    }

    private fun viewOf(roomId: String): ScheduleView {
        val schedule = scheduleOf(roomId)
        val run = runOf(roomId)?.takeIf { schedule.enabled } ?: return ScheduleView(schedule, error = errors[roomId])
        val byId = library().associateBy { it.id }
        val collection = schedule.collections.getOrNull(run.collectionIndex)
        return ScheduleView(
            schedule = schedule,
            collection = collection,
            shown = run.shown.size,
            // What the room can show: items of a shape none of its canvases takes are never played.
            collectionSize = byId.values.count { item ->
                collection in item.collections && run.held.map { run.orientations[it] }.ifEmpty { listOf(null) }.any { fits(item, it) }
            },
            nextChangeAt = run.lastChangeAt?.plus(schedule.intervalMinutes * 60L)
                .takeIf { rooms.list().firstOrNull { it.id == roomId }?.asleep != true },
            displays = run.displays.map { DisplayStatus(it.deviceId, it.itemId, byId[it.itemId]?.title, byId[it.itemId]?.artist, it.since, run.orientations[it.deviceId]) },
            error = errors[roomId],
        )
    }

    private fun room(roomId: String): Room =
        rooms.list().firstOrNull { it.id == roomId } ?: throw RoomException("No room $roomId", notFound = true)

    private fun scheduleOf(roomId: String) = file.schedules.firstOrNull { it.roomId == roomId } ?: Schedule(roomId)

    private fun runOf(roomId: String) = file.runs.firstOrNull { it.roomId == roomId }

    private fun save(schedules: List<Schedule>, run: ScheduleRun?, roomId: String) {
        file = ScheduleFile(schedules, file.runs.filter { it.roomId != roomId } + listOfNotNull(run))
        store.save(file)
    }

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

    companion object {
        const val TICK_SECONDS = 10L
        const val COUNT_AFTER_SECONDS = 30L
        const val MAX_INTERVAL_MINUTES = 24 * 60
        private const val ASLEEP = "The canvases are asleep: wake them first"

        /** How long Meural keeps an item sent from the cloud up, while a schedule runs. */
        const val HOLD_SECONDS = 3600L

        /** Items are re-sent this long after they were last sent, so the preview never runs out. */
        const val RESEND_AFTER_SECONDS = HOLD_SECONDS - 300

        /** Meural's usual settings, put back on a canvas whose own settings were lost. */
        val USUAL: JsonObject = JsonObject(
            mapOf<String, JsonElement>(
                "previewDuration" to JsonPrimitive(60),
                "galleryRotation" to JsonPrimitive(true),
                "schedulerEnabled" to JsonPrimitive(true),
            ),
        )

        /** The canvas settings a schedule takes over, and what it sets them to. */
        val HOLD: JsonObject = JsonObject(
            mapOf<String, JsonElement>(
                "previewDuration" to JsonPrimitive(HOLD_SECONDS),
                "galleryRotation" to JsonPrimitive(false),
                "schedulerEnabled" to JsonPrimitive(false),
            ),
        )
    }
}
