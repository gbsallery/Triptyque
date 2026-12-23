package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import uk.co.sallery.triptyque.dao.RoomStore
import uk.co.sallery.triptyque.dao.ScheduleStore
import uk.co.sallery.triptyque.models.LibraryItem
import uk.co.sallery.triptyque.models.PickOrder
import uk.co.sallery.triptyque.models.RefreshMode
import uk.co.sallery.triptyque.models.ScheduleUpdate
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SchedulerTest {
    private class TestClock(var seconds: Long = 1_000_000) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
        override fun instant(): Instant = Instant.ofEpochSecond(seconds)
    }

    private class FakeFrames(private val orientations: Map<Long, String>) : Frames {
        val shown = mutableListOf<Pair<Long, Long>>()

        /** Canvases whose commands fail, as a slow or unreachable canvas's do. */
        val failing = mutableSetOf<Long>()

        /** Items no canvas will show, as one whose download never finishes. */
        val failingItems = mutableSetOf<Long>()
        val settings = orientations.keys.associateWith {
            mutableMapOf<String, kotlinx.serialization.json.JsonElement>(
                "previewDuration" to JsonPrimitive(60),
                "galleryRotation" to JsonPrimitive(true),
                "schedulerEnabled" to JsonPrimitive(true),
                "imageDuration" to JsonPrimitive(1800),
            )
        }

        /** Canvases that take their time: a send to one waits until [slow] is completed. */
        val slowCanvases = mutableSetOf<Long>()
        var slow = kotlinx.coroutines.CompletableDeferred<Unit>()

        override suspend fun show(deviceId: Long, itemId: Long) {
            if (deviceId in failing) throw IllegalStateException("Request timeout has expired")
            if (itemId in failingItems) throw IllegalStateException("Canvas $deviceId still isn't showing item $itemId")
            if (deviceId in slowCanvases) slow.await()
            shown += deviceId to itemId
        }

        override suspend fun settings(deviceId: Long) =
            JsonObject(settings.getValue(deviceId) + ("orientation" to JsonPrimitive(orientations.getValue(deviceId))))

        override suspend fun update(deviceId: Long, settings: JsonObject) {
            this.settings.getValue(deviceId).putAll(settings)
        }

        /** Items that end by themselves (SD-card videos), and whether each is still playing. */
        val videos = mutableMapOf<Long, Boolean>()

        override suspend fun playing(deviceId: Long, itemId: Long): Boolean? = videos[itemId]

        fun showing(deviceId: Long) = shown.last { it.first == deviceId }.second
    }

    private val dir = createTempDirectory("triptyque-schedules")
    private val clock = TestClock()
    private val frames = FakeFrames(mapOf(1L to "horizontal", 2L to "vertical", 3L to "horizontal"))
    private val rooms = Rooms(RoomStore(dir))

    private fun item(id: Long, orientation: String, vararg collections: String) =
        LibraryItem(id, "Item $id", "Artist", null, "image", orientation, collections.toList())

    private var items = listOf(
        item(10, "landscape", "Sea"),
        item(11, "portrait", "Sea"),
        item(12, "landscape", "Sea"),
        item(13, "landscape", "Sea"),
        item(20, "landscape", "Hills"),
        item(21, "portrait", "Hills"),
    )

    private fun scheduler(random: Random = Random(1)) = Scheduler(rooms, frames, { items }, ScheduleStore(dir), clock, random)

    private suspend fun room(vararg devices: Long): String {
        val room = rooms.create("Hall")
        devices.forEach { rooms.assign(it, room.id) }
        return room.id
    }

    private fun update(
        collections: List<String> = listOf("Sea", "Hills"),
        order: PickOrder = PickOrder.IN_ORDER,
        mode: RefreshMode = RefreshMode.ALL,
        enabled: Boolean = true,
    ) = ScheduleUpdate(collections, order, mode, 5, enabled)

    @Test
    fun `switching a schedule on takes over the canvases and fills them, matching orientation`() = runTest {
        val roomId = room(1, 2)
        val scheduler = scheduler()
        scheduler.update(roomId, update())

        scheduler.tick()

        assertEquals(listOf(1L to 10L, 2L to 11L), frames.shown, "the landscape canvas gets a landscape item, the portrait one a portrait")
        assertEquals(JsonPrimitive(3600L), frames.settings[1]!!["previewDuration"])
        assertEquals(JsonPrimitive(false), frames.settings[2]!!["galleryRotation"])
        assertEquals(JsonPrimitive(false), frames.settings[2]!!["schedulerEnabled"])
        val view = scheduler.view(roomId)
        assertEquals("Sea", view.collection)
        assertEquals(2, view.shown)
        assertEquals(4, view.collectionSize)
        assertEquals(clock.seconds + 300, view.nextChangeAt)
    }

    @Test
    fun `nothing changes until the interval passes, then every canvas is refreshed`() = runTest {
        val roomId = room(1, 2)
        val scheduler = scheduler()
        scheduler.update(roomId, update())
        scheduler.tick()

        clock.seconds += 299
        scheduler.tick()
        assertEquals(2, frames.shown.size)

        clock.seconds += 1
        scheduler.tick()
        assertEquals(
            listOf(1L to 12L, 2L to 11L),
            frames.shown.drop(2),
            "no new portrait items in Sea: the portrait canvas gets its one again, never a landscape one it would ignore",
        )
    }

    @Test
    fun `once every item in a collection has been shown, the next collection starts, then it wraps around`() = runTest {
        val roomId = room(1)
        val scheduler = scheduler()
        scheduler.update(roomId, update())
        repeat(7) {
            scheduler.tick()
            clock.seconds += 300
        }

        assertEquals(listOf(10L, 12L, 13L, 20L, 10L, 12L, 13L), frames.shown.map { it.second }, "portrait items never go to a landscape canvas")
        assertEquals("Sea", scheduler.view(roomId).collection)
    }

    @Test
    fun `one canvas at random, or the one changed longest ago`() = runTest {
        val roomId = room(1, 2, 3)
        val scheduler = scheduler()
        scheduler.update(roomId, update(mode = RefreshMode.OLDEST))
        scheduler.tick()
        clock.seconds += 300
        scheduler.tick()
        assertEquals(4, frames.shown.size)
        val changed = frames.shown.last().first
        clock.seconds += 300
        scheduler.tick()
        assertTrue(frames.shown.last().first != changed, "the next change goes to a canvas that hasn't changed since the start")

        scheduler.update(roomId, update(mode = RefreshMode.ONE_AT_RANDOM))
        clock.seconds += 300
        scheduler.tick()
        assertEquals(6, frames.shown.size)
    }

    @Test
    fun `random order picks from the current collection without repeats`() = runTest {
        val roomId = room(1)
        val scheduler = scheduler(Random(42))
        scheduler.update(roomId, update(collections = listOf("Sea"), order = PickOrder.RANDOM))
        repeat(3) {
            scheduler.tick()
            clock.seconds += 300
        }

        assertEquals(listOf(10L, 12L, 13L), frames.shown.map { it.second }.sorted(), "all of Sea that suits a landscape canvas")
    }

    @Test
    fun `an item is counted once it has been up for half a minute`() = runTest {
        val roomId = room(1)
        val scheduler = scheduler()
        scheduler.update(roomId, update())
        scheduler.tick()
        clock.seconds += 20
        scheduler.tick()
        assertEquals(emptyList(), scheduler.plays())

        clock.seconds += 10
        scheduler.tick()
        clock.seconds += 10
        scheduler.tick()

        assertEquals(1, scheduler.plays().single { it.itemId == 10L }.count)
        assertEquals(1, Scheduler(rooms, frames, { items }, ScheduleStore(dir), clock).plays().single().count, "kept on disk")
    }

    @Test
    fun `an item is re-sent before Meural's preview runs out`() = runTest {
        val roomId = room(1)
        val scheduler = scheduler()
        scheduler.update(roomId, update().copy(intervalMinutes = 24 * 60))
        scheduler.tick()

        clock.seconds += Scheduler.RESEND_AFTER_SECONDS
        scheduler.tick()

        assertEquals(listOf(1L to 10L, 1L to 10L), frames.shown)
    }

    @Test
    fun `switching a schedule off puts the canvases' own settings back`() = runTest {
        val roomId = room(1, 2)
        val scheduler = scheduler()
        scheduler.update(roomId, update())
        scheduler.tick()

        scheduler.update(roomId, update(enabled = false))
        clock.seconds += 600
        scheduler.tick()

        assertEquals(JsonPrimitive(60), frames.settings[1]!!["previewDuration"])
        assertEquals(JsonPrimitive(true), frames.settings[2]!!["galleryRotation"])
        assertEquals(JsonPrimitive(true), frames.settings[2]!!["schedulerEnabled"])
        assertEquals(2, frames.shown.size, "nothing more is shown")
        assertEquals(null, scheduler.view(roomId).collection)
    }

    @Test
    fun `a canvas moved out of the room gets its settings back`() = runTest {
        val roomId = room(1, 2)
        val scheduler = scheduler()
        scheduler.update(roomId, update())
        scheduler.tick()

        rooms.assign(2, null)
        scheduler.tick()

        assertEquals(JsonPrimitive(true), frames.settings[2]!!["galleryRotation"])
        assertEquals(listOf(1L), scheduler.view(roomId).displays.map { it.deviceId })
    }

    @Test
    fun `a restart refills every canvas and carries on with the same collection`() = runTest {
        val roomId = room(1)
        val first = scheduler()
        first.update(roomId, update())
        repeat(2) {
            first.tick()
            clock.seconds += 300
        }
        assertEquals("Sea", first.view(roomId).collection)
        assertEquals(12L, frames.showing(1))

        scheduler().tick()

        assertEquals(13L, frames.showing(1), "the restart fills the canvas at once, with the rest of Sea")
    }

    @Test
    fun `invalid schedules are refused`() = runTest {
        val roomId = room(1)
        val scheduler = scheduler()

        assertFailsWith<ScheduleException> { scheduler.update(roomId, update(collections = emptyList())) }
        assertFailsWith<ScheduleException> { scheduler.update(roomId, update().copy(intervalMinutes = 0)) }
        assertFailsWith<RoomException> { scheduler.update("nope", update()) }
    }

    @Test
    fun `a canvas that fails doesn't hold up the others, and is tried again next time`() = runTest {
        val roomId = room(1, 2, 3)
        frames.failing += 2
        val scheduler = scheduler()
        scheduler.update(roomId, update())

        scheduler.tick()

        assertEquals(setOf(1L, 3L), frames.shown.map { it.first }.toSet())
        val view = scheduler.view(roomId)
        assertEquals(listOf(1L, 3L), view.displays.map { it.deviceId }.sorted())
        assertTrue(view.error!!.contains("Canvas 2"))

        frames.failing.clear()
        clock.seconds += 10
        scheduler.tick()

        assertEquals(listOf(2L), frames.shown.drop(2).map { it.first }, "only the missing canvas is sent anything")
        assertEquals(null, scheduler.view(roomId).error)
    }

    @Test
    fun `an item a canvas won't show isn't sent again at the next change`() = runTest {
        val roomId = room(1)
        frames.failingItems += 12
        val scheduler = scheduler()
        scheduler.update(roomId, update())

        scheduler.tick()
        clock.seconds += 300
        scheduler.tick() // 12 fails
        assertEquals(listOf(10L), frames.shown.map { it.second })

        clock.seconds += 10
        scheduler.tick()
        assertEquals(listOf(10L, 13L), frames.shown.map { it.second }, "the next tick tries again at once, with another item")
        clock.seconds += 300
        scheduler.tick()
        assertEquals(20L, frames.showing(1))
    }

    @Test
    fun `a canvas's own settings are kept even when the first pass fails`() = runTest {
        val roomId = room(1)
        frames.failing += 1
        val scheduler = scheduler()
        scheduler.update(roomId, update())
        repeat(3) {
            scheduler.tick()
            clock.seconds += 10
        }

        scheduler.update(roomId, update(enabled = false))

        assertEquals(JsonPrimitive(60), frames.settings[1]!!["previewDuration"])
        assertEquals(JsonPrimitive(true), frames.settings[1]!!["galleryRotation"])
    }

    @Test
    fun `a canvas already set as a schedule sets it gets Meural's usual settings back`() = runTest {
        val roomId = room(1)
        frames.settings[1]!!.putAll(Scheduler.HOLD)
        val scheduler = scheduler()
        scheduler.update(roomId, update())
        scheduler.tick()

        scheduler.update(roomId, update(enabled = false))

        assertEquals("60", frames.settings[1]!!["previewDuration"].toString())
        assertEquals(JsonPrimitive(true), frames.settings[1]!!["schedulerEnabled"])
    }

    @Test
    fun `a turned canvas gets something of its new shape at once, without resetting the room's timer`() = runTest {
        val roomId = room(1, 3)
        val scheduler = scheduler()
        scheduler.update(roomId, update())
        scheduler.tick()
        assertEquals(listOf(1L to 10L, 3L to 12L), frames.shown)
        val next = scheduler.view(roomId).nextChangeAt

        clock.seconds += 60
        assertTrue(scheduler.rotated(1, "portrait"))

        assertEquals(1L to 11L, frames.shown.last(), "the one portrait item in Sea")
        assertEquals("portrait", scheduler.view(roomId).displays.single { it.deviceId == 1L }.orientation, "the page's preview turns too")
        assertEquals(next, scheduler.view(roomId).nextChangeAt)
        clock.seconds += 240
        scheduler.tick()
        assertEquals(11L, frames.showing(1), "it keeps Sea's one portrait item while the other canvas finishes Sea")
        assertEquals(13L, frames.showing(3))
        clock.seconds += 300
        scheduler.tick()
        assertEquals(21L, frames.showing(1), "then the canvas gets Hills' portrait item, not the landscape one")
    }

    @Test
    fun `turning a canvas outside a running schedule does nothing`() = runTest {
        val roomId = room(1)
        val scheduler = scheduler()
        scheduler.update(roomId, update(enabled = false))

        assertEquals(false, scheduler.rotated(1, "portrait"))
        assertEquals(false, scheduler.rotated(99, "portrait"))
        assertEquals(emptyList(), frames.shown)
    }

    @Test
    fun `a turned canvas gets the right shape even if it means a repeat`() = runTest {
        val roomId = room(1)
        val scheduler = scheduler()
        scheduler.update(roomId, update(collections = listOf("Sea")))
        scheduler.tick()

        scheduler.rotated(1, "portrait")
        scheduler.rotated(1, "landscape")
        scheduler.rotated(1, "portrait")

        assertEquals(listOf(10L, 11L, 12L, 11L), frames.shown.map { it.second })
    }

    @Test
    fun `advance changes the canvases at once, as the mode says, and restarts the timer`() = runTest {
        val roomId = room(1, 3)
        val scheduler = scheduler()
        assertFailsWith<ScheduleException> { scheduler.advance(roomId) }
        scheduler.update(roomId, update())
        scheduler.tick()

        clock.seconds += 60
        val view = scheduler.advance(roomId)

        assertEquals(listOf(1L to 10L, 3L to 12L, 1L to 13L, 3L to 20L), frames.shown, "Sea's portrait item suits neither canvas")
        assertEquals(clock.seconds + 300, view.nextChangeAt)

        scheduler.update(roomId, update(mode = RefreshMode.OLDEST))
        scheduler.advance(roomId)
        assertEquals(5, frames.shown.size, "only one canvas changes")
    }

    @Test
    fun `advance can jump to another collection, which starts from its beginning on every canvas`() = runTest {
        items = items + item(22, "landscape", "Hills")
        val roomId = room(1, 3)
        val scheduler = scheduler()
        scheduler.update(roomId, update(mode = RefreshMode.OLDEST))
        scheduler.tick()
        assertEquals("Sea", scheduler.view(roomId).collection)

        clock.seconds += 60
        val view = scheduler.advance(roomId, "Hills")

        assertEquals(listOf(20L, 22L), listOf(1L, 3L).map { frames.showing(it) }, "both canvases, though the mode changes one")
        assertEquals("Hills", view.collection)
        assertEquals(2, view.shown)
        assertEquals(clock.seconds + 300, view.nextChangeAt)
        assertFailsWith<ScheduleException> { scheduler.advance(roomId, "Nowhere") }
    }

    @Test
    fun `older schedules naming Library collections are carried over to collections`() = runTest {
        val roomId = room(1)
        scheduler().update(roomId, update(collections = listOf("Sea", "known-id")))

        scheduler().migrate(isCollection = { it == "known-id" }) { name -> "id-for-$name" }

        assertEquals(listOf("id-for-Sea", "known-id"), scheduler().view(roomId).schedule.collections)
    }

    @Test
    fun `while a slow canvas holds up a change, the view already shows the canvases that answered`() = runTest {
        val roomId = room(1, 3)
        val scheduler = scheduler()
        scheduler.update(roomId, update())
        scheduler.tick()
        val before = scheduler.view(roomId).displays.associate { it.deviceId to it.itemId }

        frames.slowCanvases += 3L
        frames.slow = kotlinx.coroutines.CompletableDeferred()
        clock.seconds += 301
        val change = backgroundScope.launch { scheduler.tick() }
        testScheduler.runCurrent()

        val during = scheduler.view(roomId).displays.associate { it.deviceId to it.itemId }
        assertTrue(during.getValue(1) != before.getValue(1), "canvas 1 answered, so its new item shows")
        assertEquals(before.getValue(3), during.getValue(3), "canvas 3 hasn't answered yet")

        frames.slow.complete(Unit)
        change.join()
        assertTrue(scheduler.view(roomId).displays.single { it.deviceId == 3L }.itemId != before.getValue(3))
    }

    @Test
    fun `an SD-card video plays only on its own canvas, to its end, and isn't re-sent`() = runTest {
        val roomId = room(1, 3)
        items = listOf(
            LibraryItem(-5, "Rain", null, null, "video", null, listOf("Sea"), onlyOn = 3),
            item(10, "landscape", "Sea"),
            item(12, "landscape", "Sea"),
            item(13, "landscape", "Sea"),
            item(20, "landscape", "Sea"),
        )
        frames.videos[-5L] = true
        val scheduler = scheduler()
        scheduler.update(roomId, update(collections = listOf("Sea")))

        scheduler.tick()
        assertEquals(10L, frames.showing(1), "canvas 1 can't play canvas 3's video")
        assertEquals(-5L, frames.showing(3))

        clock.seconds += 301
        scheduler.tick()
        assertTrue(frames.showing(1) != 10L, "canvas 1 changes on time")
        assertEquals(-5L, frames.showing(3), "canvas 3 keeps its video while it plays")
        clock.seconds += Scheduler.RESEND_AFTER_SECONDS + 1
        scheduler.tick()
        assertEquals(1, frames.shown.count { it == 3L to -5L }, "sent once, never re-sent while it plays")

        clock.seconds += 60
        frames.videos[-5L] = false
        val before = frames.showing(1)
        scheduler.tick()
        assertTrue(frames.showing(3) != -5L, "once the video is over canvas 3 changes, without waiting for the interval")
        assertEquals(before, frames.showing(1), "canvas 1 isn't due yet")
    }

    @Test
    fun `an item in a triptych brings the rest up with it, in hang order, and they're replaced together`() = runTest {
        val roomId = room(1, 2, 3)
        val trio = mapOf("Sea" to listOf(12L, 11L, 13L)) // landscape, portrait, landscape: as the canvases hang
        items = listOf(
            item(10, "landscape", "Sea"),
            item(11, "portrait", "Sea").copy(triptychs = trio),
            item(12, "landscape", "Sea").copy(triptychs = trio),
            item(13, "landscape", "Sea").copy(triptychs = trio),
            item(14, "landscape", "Sea"),
            item(15, "landscape", "Sea"),
            item(16, "portrait", "Sea"),
        )
        val scheduler = Scheduler(rooms, frames, { items }, ScheduleStore(dir), clock, Random(1), hangOrder = { listOf(3L, 2L, 1L) })
        scheduler.update(roomId, update(collections = listOf("Sea"), mode = RefreshMode.ONE_AT_RANDOM))
        scheduler.tick()
        // The portrait canvas's pick is 11, which is in the triptych: so the whole room shows it, in hang order.
        assertEquals(listOf(12L, 11L, 13L), listOf(3L, 2L, 1L).map { frames.showing(it) })

        clock.seconds += 301
        scheduler.tick()
        val after = (1L..3L).map { frames.showing(it) }
        assertTrue(after.none { it in setOf(11L, 12L, 13L) }, "all three replaced at the next change, though it's one at a time")

        clock.seconds += 301
        scheduler.tick()
        assertEquals(2, (1L..3L).map { frames.showing(it) }.zip(after).count { (now, before) -> now == before }, "then one at a time again")
    }

    @Test
    fun `a collection set to triptychs only plays nothing else, while the next one plays as it's set to`() = runTest {
        val roomId = room(1, 3)
        val pair = mapOf("Sea" to listOf(12L, 13L))
        items = items.map { if (it.id in pair.getValue("Sea")) it.copy(triptychs = pair) else it }
            .map { if (it.id == 21L) it.copy(orientation = "landscape") else it } // so Hills has two for the two canvases
        val scheduler = scheduler()
        val plays = mapOf(
            "Sea" to uk.co.sallery.triptyque.models.CollectionPlay(PickOrder.TRIPTYCHS, RefreshMode.ALL),
            "Hills" to uk.co.sallery.triptyque.models.CollectionPlay(PickOrder.IN_ORDER, RefreshMode.ALL),
        )
        scheduler.update(roomId, update().copy(plays = plays + ("Gone" to plays.getValue("Sea"))))
        assertEquals(plays, scheduler.view(roomId).schedule.plays, "kept for the schedule's collections only")

        scheduler.tick()
        assertEquals(listOf(12L, 13L), listOf(1L, 3L).map { frames.showing(it) })

        clock.seconds += 301
        scheduler.tick()
        assertEquals("Hills", scheduler.view(roomId).collection, "Sea's only triptych has been shown")
        assertEquals(listOf(20L, 21L).toSet(), listOf(1L, 3L).map { frames.showing(it) }.toSet())
    }

    @Test
    fun `a landscape canvas is never sent a portrait item, and the room's count leaves those out`() = runTest {
        val roomId = room(1, 3)
        val scheduler = scheduler()
        scheduler.update(roomId, update(collections = listOf("Sea"), order = PickOrder.RANDOM))
        repeat(6) {
            scheduler.tick()
            clock.seconds += 300
        }

        assertTrue(frames.shown.none { it.second == 11L }, "Sea's portrait item would be ignored by these canvases")
        assertEquals(3, scheduler.view(roomId).collectionSize, "Sea has three items these canvases can show")
    }

    @Test
    fun `a room that's asleep is sent nothing, and carries on when it wakes`() = runTest {
        val roomId = room(1)
        val scheduler = scheduler()
        scheduler.update(roomId, update())
        scheduler.tick()

        rooms.setAsleep(roomId, true)
        clock.seconds += 7200
        scheduler.tick()
        assertFailsWith<ScheduleException> { scheduler.advance(roomId) }
        assertEquals(false, scheduler.rotated(1, "horizontal"))
        assertEquals(listOf(1L to 10L), frames.shown)
        assertEquals(null, scheduler.view(roomId).nextChangeAt)

        rooms.setAsleep(roomId, false)
        scheduler.tick()
        assertEquals(listOf(1L to 10L, 1L to 12L), frames.shown)
    }
}
