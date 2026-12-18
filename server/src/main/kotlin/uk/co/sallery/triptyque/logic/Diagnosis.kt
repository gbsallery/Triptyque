package uk.co.sallery.triptyque.logic

import uk.co.sallery.triptyque.models.Probe
import uk.co.sallery.triptyque.models.Verdict
import uk.co.sallery.triptyque.models.WifiLink

/** Rules of thumb for Wi-Fi signal strength (dBm). */
fun signalQuality(dbm: Int?): String? = when {
    dbm == null -> null
    dbm >= -55 -> "excellent"
    dbm >= -67 -> "good"
    dbm >= -75 -> "fair"
    else -> "poor"
}

fun band(frequencyMhz: Int?): String? = when {
    frequencyMhz == null -> null
    frequencyMhz < 3000 -> "2.4 GHz"
    else -> "5 GHz"
}

/**
 * Explains a canvas's reachability from what we observed locally ([recent] probes, most recent first, over
 * about the last half hour), what it last said about its Wi-Fi, and when Meural's service last heard from it.
 *
 * Local control goes straight from this computer to the canvas, so the cloud can't cause local failures;
 * comparing the two tells "canvas off the network" apart from "canvas fine, but not reachable from here".
 */
fun diagnose(recent: List<Probe>, wifi: WifiLink?, cloudLastSeenAgeSeconds: Long?, ip: String?): Verdict {
    if (recent.isEmpty()) return Verdict("unknown", "Collecting data; check back in a few minutes.")

    val rate = recent.count { it.ok }.toDouble() / recent.size
    val cloudRecent = cloudLastSeenAgeSeconds != null && cloudLastSeenAgeSeconds < 3600
    val cloudStale = cloudLastSeenAgeSeconds == null || cloudLastSeenAgeSeconds > 6 * 3600
    val quality = signalQuality(wifi?.signalDbm)
    val signal = wifi?.signalDbm?.let { "$it dBm" }
    val failures = recent.filter { !it.ok }.mapNotNull { it.failure }.toSet()

    if (rate >= 0.95) {
        if (quality == "poor") {
            return Verdict("wifi", "Answering, but its Wi-Fi signal is poor ($signal), so expect occasional drop-outs.")
        }
        if (cloudStale) {
            val since = cloudLastSeenAgeSeconds?.let { "for ${ago(it)}" } ?: "recently"
            return Verdict(
                "cloud",
                "Reliable on the local network, but Meural's online service hasn't heard from it $since, " +
                    "so its online status and previews can lag. Local control is unaffected.",
            )
        }
        return Verdict("ok", "Reliable on the local network.")
    }

    if (recent.size >= 3 && rate == 0.0) {
        return when {
            failures == setOf("REFUSED") -> Verdict(
                "network",
                "Something at $ip refuses connections: the canvas has probably moved to a new address " +
                    "and another device now has this one.",
            )
            cloudRecent -> Verdict(
                "network",
                "Meural's service heard from it ${ago(cloudLastSeenAgeSeconds!!)} ago, but nothing answers here at $ip. " +
                    "Its address may have changed since it last told Meural, or the Wi-Fi is keeping it apart " +
                    "from this computer (e.g. a guest network or client isolation).",
            )
            else -> Verdict(
                "device",
                "Off the network: neither this computer nor Meural's service " +
                    (cloudLastSeenAgeSeconds?.let { "has heard from it for ${ago(it)}" } ?: "can reach it") +
                    ". Check it is switched on and connected to Wi-Fi; restarting it usually reconnects it.",
            )
        }
    }

    val dropping = "Drops out intermittently (${Math.round(rate * 100)}% of checks answered)"
    return when (quality) {
        "poor", "fair" -> Verdict(
            "wifi",
            "$dropping and its Wi-Fi signal is $quality ($signal${wifi?.band(", ")}). " +
                "A stronger signal (closer access point, or 5 GHz) should help.",
        )
        null -> Verdict("unknown", "$dropping. It hasn't reported its Wi-Fi signal yet.")
        else -> Verdict(
            "device",
            "$dropping despite ${if (quality == "excellent") "an" else "a"} $quality Wi-Fi signal ($signal). That points at the canvas itself, most likely " +
                "its Wi-Fi power saving; restarting it can help. Swipes now retry when a connection can't be made.",
        )
    }
}

private fun WifiLink.band(prefix: String) = band?.let { "$prefix$it" } ?: ""

private fun ago(seconds: Long): String = when {
    seconds < 90 -> "a minute"
    seconds < 3600 -> "${seconds / 60} minutes"
    seconds < 2 * 3600 -> "an hour"
    seconds < 2 * 86400 -> "${seconds / 3600} hours"
    else -> "${seconds / 86400} days"
}
