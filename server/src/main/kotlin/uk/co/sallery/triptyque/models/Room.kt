package uk.co.sallery.triptyque.models

import kotlinx.serialization.Serializable

/** A named place (e.g. "Dining room") holding some of the user's Meural canvases. */
@Serializable
data class Room(val id: String, val name: String, val deviceIds: List<Long> = emptyList())

@Serializable
data class RoomRequest(val name: String)

/** Moves a device into [roomId], or out of every room when it is null. */
@Serializable
data class RoomAssignment(val roomId: String? = null)
