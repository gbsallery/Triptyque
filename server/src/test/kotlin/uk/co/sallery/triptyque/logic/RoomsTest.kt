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
}
