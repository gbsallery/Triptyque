package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import uk.co.sallery.triptyque.dao.RoomStore
import uk.co.sallery.triptyque.models.Room
import java.util.UUID

/** The request can't be applied (blank or duplicate name, unknown room). */
class RoomException(message: String, val notFound: Boolean = false) : Exception(message)

/** Creating rooms and assigning Meural canvases to them. Each canvas is in at most one room. */
class Rooms(private val store: RoomStore) {
    private val lock = Mutex()

    fun list(): List<Room> = store.load()

    suspend fun create(name: String): Room = update { rooms ->
        val clean = validName(name, rooms, except = null)
        val room = Room(id = UUID.randomUUID().toString(), name = clean)
        (rooms + room) to room
    }

    suspend fun rename(id: String, name: String): Room = update { rooms ->
        val existing = rooms.find(id)
        val renamed = existing.copy(name = validName(name, rooms, except = id))
        rooms.map { if (it.id == id) renamed else it } to renamed
    }

    suspend fun delete(id: String) = update { rooms ->
        rooms.find(id)
        rooms.filterNot { it.id == id } to Unit
    }

    /** Puts [deviceId] into [roomId] (taking it out of any other room), or into no room when [roomId] is null. */
    suspend fun assign(deviceId: Long, roomId: String?): List<Room> = update { rooms ->
        roomId?.let { rooms.find(it) }
        val updated = rooms.map { room ->
            val without = room.deviceIds - deviceId
            room.copy(deviceIds = if (room.id == roomId) without + deviceId else without)
        }
        updated to updated
    }

    /** Arranges [id]'s canvases in [deviceIds] order, which must name exactly the canvases already in it. */
    suspend fun reorder(id: String, deviceIds: List<Long>): Room = update { rooms ->
        val room = rooms.find(id)
        if (deviceIds.size != room.deviceIds.size || deviceIds.toSet() != room.deviceIds.toSet()) {
            throw RoomException("The new order must list exactly the canvases in ${room.name}")
        }
        val arranged = room.copy(deviceIds = deviceIds, ordered = true)
        rooms.map { if (it.id == id) arranged else it } to arranged
    }

    /** Only notes it: see [Sleep], which tells the canvases. */
    suspend fun setAsleep(id: String, asleep: Boolean): Room = update { rooms ->
        val changed = rooms.find(id).copy(asleep = asleep)
        rooms.map { if (it.id == id) changed else it } to changed
    }

    private suspend fun <T> update(change: (List<Room>) -> Pair<List<Room>, T>): T = lock.withLock {
        val (rooms, result) = change(store.load())
        store.save(rooms)
        result
    }

    private fun List<Room>.find(id: String) =
        firstOrNull { it.id == id } ?: throw RoomException("No such room", notFound = true)

    private fun validName(name: String, rooms: List<Room>, except: String?): String {
        val clean = name.trim()
        if (clean.isEmpty()) throw RoomException("Give the room a name")
        if (clean.length > MAX_NAME) throw RoomException("Room names can be at most $MAX_NAME characters")
        if (rooms.any { it.id != except && it.name.equals(clean, ignoreCase = true) }) {
            throw RoomException("There is already a room called \"$clean\"")
        }
        return clean
    }

    private companion object {
        const val MAX_NAME = 60
    }
}
