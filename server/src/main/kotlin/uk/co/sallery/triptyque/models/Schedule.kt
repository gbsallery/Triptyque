package uk.co.sallery.triptyque.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** How a schedule picks the next item from its current collection. */
@Serializable
enum class PickOrder {
    @SerialName("in-order") IN_ORDER,
    @SerialName("random") RANDOM,

    /** Only items in the collection's triptychs, a triptych at a time, in the collection's order. */
    @SerialName("triptychs") TRIPTYCHS,
}

/** What happens to a room's canvases each time the schedule's interval passes. */
@Serializable
enum class RefreshMode {
    /** Every canvas in the room gets something new. */
    @SerialName("all") ALL,

    /** One canvas, picked at random, gets something new. */
    @SerialName("one-at-random") ONE_AT_RANDOM,

    /** The canvas that has gone longest without a change gets something new. */
    @SerialName("oldest") OLDEST,
}

/** How a schedule plays one of its collections. */
@Serializable
data class CollectionPlay(val order: PickOrder, val mode: RefreshMode)

/** What a room's canvases show: its collections, played one after another. */
@Serializable
data class Schedule(
    val roomId: String,
    /** Library collection names, played in this order. */
    val collections: List<String> = emptyList(),
    /** How collections without an entry in [plays] are played. */
    val order: PickOrder = PickOrder.RANDOM,
    val mode: RefreshMode = RefreshMode.ALL,
    val intervalMinutes: Int = 5,
    val enabled: Boolean = false,
    /** How each collection (by id) is played, where it differs from [order] and [mode]. */
    val plays: Map<String, CollectionPlay> = emptyMap(),
) {
    fun playOf(collection: String?): CollectionPlay = plays[collection] ?: CollectionPlay(order, mode)
}

@Serializable
data class ScheduleUpdate(
    val collections: List<String>,
    val order: PickOrder,
    val mode: RefreshMode,
    val intervalMinutes: Int,
    val enabled: Boolean,
    val plays: Map<String, CollectionPlay> = emptyMap(),
)

/** What one canvas in a scheduled room is showing. */
@Serializable
data class DisplayStatus(
    val deviceId: Long,
    val itemId: Long,
    val title: String?,
    val artist: String?,
    /** Epoch seconds the item went up. */
    val since: Long,
    /** The canvas's orientation as the schedule knows it, kept current when the canvas is turned. */
    val orientation: String? = null,
)

@Serializable
data class ScheduleView(
    val schedule: Schedule,
    /** The collection items are coming from now, if the schedule is running. */
    val collection: String? = null,
    /** How many of the current collection's items have been shown since it started. */
    val shown: Int = 0,
    val collectionSize: Int = 0,
    /** Epoch seconds of the next change, if the schedule is running. */
    val nextChangeAt: Long? = null,
    val displays: List<DisplayStatus> = emptyList(),
    /** The last thing that went wrong running the schedule, if it hasn't since recovered. */
    val error: String? = null,
)

/** How often an item has been on a canvas for at least half a minute. */
@Serializable
data class PlayCount(val itemId: Long, val count: Int, val lastShownAt: Long)
