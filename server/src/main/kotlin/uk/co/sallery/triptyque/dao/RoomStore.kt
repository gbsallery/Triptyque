package uk.co.sallery.triptyque.dao

import kotlinx.serialization.Serializable
import uk.co.sallery.triptyque.models.Room
import java.nio.file.Path

@Serializable
private data class RoomsDocument(val rooms: List<Room> = emptyList())

/** Stores the user's rooms, in creation order, in `rooms.json`. */
class RoomStore(dataDir: Path) {
    private val file = JsonFile(dataDir, "rooms.json", RoomsDocument.serializer())

    fun load(): List<Room> = file.read()?.rooms.orEmpty()

    fun save(rooms: List<Room>) = file.write(RoomsDocument(rooms))
}
