package uk.co.sallery.triptyque.dao

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import uk.co.sallery.triptyque.models.PlayCount
import uk.co.sallery.triptyque.models.Schedule
import java.nio.file.Path

/** One canvas's current item under a schedule. */
@Serializable
data class DisplayState(
    val deviceId: Long,
    val itemId: Long,
    /** Epoch seconds the item went up. */
    val since: Long,
    /** Epoch seconds the item was last sent to the canvas (it is re-sent before Meural's preview ends). */
    val sentAt: Long,
    /** Whether this showing has been counted in the item's plays. */
    val counted: Boolean = false,
)

/** Where a running schedule has got to, and the canvas settings to put back when it stops. */
@Serializable
data class ScheduleRun(
    val roomId: String,
    val collectionIndex: Int = 0,
    /** Items of the current collection shown since it started. */
    val shown: List<Long> = emptyList(),
    val displays: List<DisplayState> = emptyList(),
    val lastChangeAt: Long? = null,
    /** Each canvas's own settings from before the schedule took it over. */
    val originals: Map<Long, JsonObject> = emptyMap(),
    /** Canvases whose settings the schedule has changed (and must put back). */
    val held: List<Long> = emptyList(),
    /** Each canvas's orientation ("horizontal" or "vertical"), as Meural reported it. */
    val orientations: Map<Long, String> = emptyMap(),
    /** Whether the canvases show a triptych, so the next change replaces them all. */
    val triptych: Boolean = false,
)

@Serializable
data class ScheduleFile(val schedules: List<Schedule> = emptyList(), val runs: List<ScheduleRun> = emptyList())

@Serializable
data class PlaysFile(val plays: List<PlayCount> = emptyList())

/** Schedules and their progress (`schedules.json`), and how often each item has been shown (`plays.json`). */
class ScheduleStore(dataDir: Path) {
    private val schedules = JsonFile(dataDir, "schedules.json", ScheduleFile.serializer())
    private val plays = JsonFile(dataDir, "plays.json", PlaysFile.serializer())

    fun load(): ScheduleFile = schedules.read() ?: ScheduleFile()

    fun save(file: ScheduleFile) = schedules.write(file)

    fun loadPlays(): PlaysFile = plays.read() ?: PlaysFile()

    fun savePlays(file: PlaysFile) = plays.write(file)
}
