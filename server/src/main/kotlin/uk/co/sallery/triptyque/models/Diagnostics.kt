package uk.co.sallery.triptyque.models

import kotlinx.serialization.Serializable

/** One attempt to reach a canvas over the local network. */
@Serializable
data class Probe(
    /** Epoch seconds. */
    val at: Long,
    val ok: Boolean,
    val latencyMs: Long? = null,
    /** Why it failed, e.g. "NO_ROUTE" or "CONNECT_TIMEOUT"; see `meural.Failure`. */
    val failure: String? = null,
)

@Serializable
data class ProbeStats(val probes: Int, val successes: Int, val medianMs: Long?, val p95Ms: Long?)

/** The canvas's Wi-Fi link, as it last reported it. */
@Serializable
data class WifiLink(
    val network: String?,
    val signalDbm: Int?,
    /** "excellent", "good", "fair" or "poor". */
    val quality: String?,
    /** "2.4 GHz" or "5 GHz". */
    val band: String?,
    val linkRateMbps: Double?,
    /** Epoch seconds of the report. */
    val reportedAt: Long,
)

/** The most likely explanation for how reachable a canvas is. */
@Serializable
data class Verdict(
    /** "ok", "wifi", "device", "network", "cloud" or "unknown". */
    val cause: String,
    val summary: String,
)

@Serializable
data class CanvasHealth(
    val id: Long,
    val name: String,
    val localIp: String?,
    val firmware: String?,
    /** Most recent first, at most the last hour's worth. */
    val recent: List<Probe>,
    val lastHour: ProbeStats,
    val lastDay: ProbeStats,
    val lastSuccessAt: Long?,
    val wifi: WifiLink?,
    /** Epoch seconds when Meural's online service last heard from the canvas. */
    val cloudLastSeenAt: Long?,
    val verdict: Verdict,
)

@Serializable
data class Diagnostics(
    /** Epoch seconds when monitoring started (this server run). */
    val monitoringSince: Long,
    val intervalSeconds: Long,
    val canvases: List<CanvasHealth>,
)
