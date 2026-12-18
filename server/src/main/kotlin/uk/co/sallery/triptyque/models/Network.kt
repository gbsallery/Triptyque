package uk.co.sallery.triptyque.models

import kotlinx.serialization.Serializable

/** A Wi-Fi network a canvas remembers ([saved]) or can see, and whether the app will let it be forgotten. */
@Serializable
data class CanvasNetwork(
    val name: String,
    val saved: Boolean,
    val connected: Boolean,
    /** The canvas's own 0–100 signal reading. */
    val signalPercent: Int?,
    val canForget: Boolean,
)

@Serializable
data class ForgetNetwork(val name: String)
