package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.test.runTest
import uk.co.sallery.triptyque.dao.RoomStore
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class RoomsTest {
    private val dir = createTempDirectory("triptyque-rooms")
    private val rooms = Rooms(RoomStore(dir))

    @Test
    fun `rooms are created in order and survive a restart`() = runTest {
        rooms.create("  Dining room ")
        rooms.create("Landing")

        assertEquals(listOf("Dining room", "Landing"), Rooms(RoomStore(dir)).list().map { it.name })
    }

    @Test
    fun `names must be present and unique ignoring case`() = runTest {
        rooms.create("Landing")
        assertFailsWith<RoomException> { rooms.create("   ") }
        assertFailsWith<RoomException> { rooms.create("landing") }
        assertFailsWith<RoomException> { rooms.create("x".repeat(61)) }
    }

    @Test
    fun `rename keeps devices and allows changing only the case`() = runTest {
        val room = rooms.create("dining")
        rooms.assign(1, room.id)

        val renamed = rooms.rename(room.id, "Dining")

        assertEquals("Dining", renamed.name)
        assertEquals(listOf(1L), renamed.deviceIds)
    }

    @Test
    fun `a device is in at most one room`() = runTest {
        val dining = rooms.create("Dining")
        val landing = rooms.create("Landing")

        rooms.assign(7, dining.id)
        rooms.assign(7, landing.id)

        val byName = rooms.list().associate { it.name to it.deviceIds }
        assertEquals(emptyList(), byName["Dining"])
        assertEquals(listOf(7L), byName["Landing"])
    }

    @Test
    fun `unassigning takes a device out of every room`() = runTest {
        val dining = rooms.create("Dining")
        rooms.assign(7, dining.id)

        rooms.assign(7, null)

        assertTrue(rooms.list().all { it.deviceIds.isEmpty() })
    }

    @Test
    fun `unknown rooms are reported as not found`() = runTest {
        assertTrue(assertFailsWith<RoomException> { rooms.assign(7, "nope") }.notFound)
        assertTrue(assertFailsWith<RoomException> { rooms.rename("nope", "X") }.notFound)
        assertTrue(assertFailsWith<RoomException> { rooms.delete("nope") }.notFound)
    }

    @Test
    fun `deleting a room leaves its devices unassigned`() = runTest {
        val dining = rooms.create("Dining")
        rooms.assign(7, dining.id)

        rooms.delete(dining.id)

        assertEquals(emptyList(), rooms.list())
    }

    @Test
    fun `a room's canvases can be rearranged, and the order survives a restart`() = runTest {
        val dining = rooms.create("Dining room")
        for (device in listOf(57042L, 68687L, 68688L)) rooms.assign(device, dining.id)
        assertEquals(false, rooms.list().single().ordered)

        rooms.reorder(dining.id, listOf(68688L, 57042L, 68687L))

        val saved = Rooms(RoomStore(dir)).list().single()
        assertEquals(listOf(68688L, 57042L, 68687L), saved.deviceIds)
        assertTrue(saved.ordered)
    }

    @Test
    fun `a newly assigned canvas joins the end of an arranged room`() = runTest {
        val dining = rooms.create("Dining room")
        rooms.assign(1, dining.id)
        rooms.assign(2, dining.id)
        rooms.reorder(dining.id, listOf(2, 1))

        rooms.assign(3, dining.id)

        assertEquals(listOf(2L, 1L, 3L), rooms.list().single().deviceIds)
    }

    @Test
    fun `a new order must name exactly the room's canvases`() = runTest {
        val dining = rooms.create("Dining room")
        rooms.assign(1, dining.id)
        rooms.assign(2, dining.id)

        assertFailsWith<RoomException> { rooms.reorder(dining.id, listOf(1)) }
        assertFailsWith<RoomException> { rooms.reorder(dining.id, listOf(1, 2, 3)) }
        assertFailsWith<RoomException> { rooms.reorder(dining.id, listOf(1, 1)) }
        assertFailsWith<RoomException> { rooms.reorder("nope", listOf(1, 2)) }
        assertEquals(listOf(1L, 2L), rooms.list().single().deviceIds)
    }
}
