package uk.co.sallery.triptyque.models

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/**
 * A named place (e.g. "Dining room") holding some of the user's Meural canvases, in [deviceIds] order.
 * [ordered] is true once the user has arranged them by hand; until then the app may order them by name.
 * [asleep] is whether its canvases have been told to sleep. A canvas can also be woken or put to sleep without Triptyque.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class Room(
    val id: String,
    val name: String,
    val deviceIds: List<Long> = emptyList(),
    val ordered: Boolean = false,
    @EncodeDefault val asleep: Boolean = false,
)

@Serializable
data class RoomRequest(val name: String)

/** A new arrangement of a room's canvases: the same devices, in the order they hang. */
@Serializable
data class RoomOrder(val deviceIds: List<Long>)

@Serializable
data class RoomSleep(val asleep: Boolean)

/** Moves a device into [roomId], or out of every room when it is null. */
@Serializable
data class RoomAssignment(val roomId: String? = null)
