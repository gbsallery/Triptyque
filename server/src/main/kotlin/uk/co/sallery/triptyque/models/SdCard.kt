package uk.co.sallery.triptyque.models

import kotlinx.serialization.Serializable
import uk.co.sallery.triptyque.meural.SdVideo

/** A canvas's SD card: its videos, and whether the canvas is playing from it now. */
@Serializable
data class CanvasSdCard(
    val deviceId: Long,
    val deviceName: String,
    val videos: List<SdVideo>,
    val playing: Boolean,
)

@Serializable
data class SdCards(
    val cards: List<CanvasSdCard>,
    /** Canvases that couldn't be asked, by name, with why. */
    val unreachable: Map<String, String> = emptyMap(),
)
