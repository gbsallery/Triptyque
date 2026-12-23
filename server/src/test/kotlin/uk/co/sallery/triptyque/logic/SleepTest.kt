package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.test.runTest
import uk.co.sallery.triptyque.dao.RoomStore
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SleepTest {
    private var now = Instant.parse("2026-01-01T12:00:00Z")
    private val clock = object : Clock() {
        override fun instant() = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
    }

    private class FakeCanvases : SleepingCanvas {
        val asleep = mutableSetOf<Long>()
        val told = mutableListOf<Pair<Long, Boolean>>()
        val unreachable = mutableSetOf<Long>()

        override suspend fun asleep(deviceId: Long): Boolean {
            if (deviceId in unreachable) throw IllegalStateException("no answer")
            return deviceId in asleep
        }

        override suspend fun setAsleep(deviceId: Long, asleep: Boolean) {
            told += deviceId to asleep
            if (asleep) this.asleep += deviceId else this.asleep -= deviceId
        }
    }

    private val canvases = FakeCanvases()
    private val rooms = Rooms(RoomStore(createTempDirectory("triptyque-sleep")))
    private val sleep = Sleep(rooms, canvases, clock)

    private suspend fun room(vararg devices: Long): String {
        val room = rooms.create("Dining Room")
        devices.forEach { rooms.assign(it, room.id) }
        return room.id
    }

    @Test
    fun `a room's canvases go to sleep and wake together, and other rooms are left alone`() = runTest {
        val id = room(1, 2)
        rooms.assign(3, rooms.create("Landing").id)

        assertTrue(sleep.set(id, true).asleep)
        sleep.check()
        assertEquals(setOf(1L, 2L), canvases.asleep)

        assertFalse(sleep.set(id, false).asleep)
        sleep.check()
        assertEquals(emptySet(), canvases.asleep)
        assertEquals(setOf(1L, 2L), canvases.told.map { it.first }.toSet())
    }

    @Test
    fun `nothing is told anything until a room is asked`() = runTest {
        room(1)
        canvases.asleep += 1
        sleep.check()
        assertEquals(emptyList(), canvases.told)
    }

    @Test
    fun `a canvas that wakes soon after is put back to sleep, but one woken later is left awake`() = runTest {
        val id = room(1)
        sleep.set(id, true)
        sleep.check()

        canvases.asleep.clear()
        now = now.plusSeconds(60)
        sleep.check()
        assertEquals(setOf(1L), canvases.asleep)

        now = now.plusSeconds(60)
        sleep.check()
        canvases.asleep.clear()
        now = now.plusSeconds(10)
        sleep.check()
        assertEquals(emptySet(), canvases.asleep)
    }

    @Test
    fun `a canvas out of reach is tried until it answers, and doesn't hold up the others`() = runTest {
        val id = room(1, 2)
        canvases.unreachable += 1
        sleep.set(id, true)
        sleep.check()
        assertEquals(setOf(2L), canvases.asleep)

        now = now.plusSeconds(3600)
        sleep.check()
        canvases.unreachable.clear()
        sleep.check()
        assertEquals(setOf(1L, 2L), canvases.asleep)
    }

    @Test
    fun `an unknown room is an error`() = runTest {
        assertFailsWith<RoomException> { sleep.set("nope", true) }
    }
}
