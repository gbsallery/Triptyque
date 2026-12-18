package uk.co.sallery.triptyque.models

import kotlinx.serialization.Serializable

/**
 * A named place (e.g. "Dining room") holding some of the user's Meural canvases, in [deviceIds] order.
 * [ordered] is true once the user has arranged them by hand; until then the app may order them by name.
 */
@Serializable
data class Room(
    val id: String,
    val name: String,
    val deviceIds: List<Long> = emptyList(),
    val ordered: Boolean = false,
)

@Serializable
data class RoomRequest(val name: String)

/** A new arrangement of a room's canvases: the same devices, in the order they hang. */
@Serializable
data class RoomOrder(val deviceIds: List<Long>)

/** Moves a device into [roomId], or out of every room when it is null. */
@Serializable
data class RoomAssignment(val roomId: String? = null)
