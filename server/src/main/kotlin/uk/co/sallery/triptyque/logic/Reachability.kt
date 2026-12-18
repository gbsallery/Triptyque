package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import uk.co.sallery.triptyque.meural.LocalMeural
import uk.co.sallery.triptyque.meural.LocalMeuralException
import uk.co.sallery.triptyque.meural.MeuralDevice
import uk.co.sallery.triptyque.models.CanvasHealth
import uk.co.sallery.triptyque.models.Diagnostics
import uk.co.sallery.triptyque.models.Probe
import uk.co.sallery.triptyque.models.ProbeStats
import uk.co.sallery.triptyque.models.WifiLink
import java.time.Clock
import java.time.Duration
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.ArrayDeque

/**
 * Checks every canvas on the local network once a [interval], and Meural's view of it every [cloudInterval],
 * keeping a day's history so that drop-outs can be attributed (see [diagnose]).
 */
class ReachabilityMonitor(
    private val devices: Devices,
    private val local: LocalMeural,
    private val clock: Clock = Clock.systemUTC(),
    private val interval: Duration = Duration.ofMinutes(1),
    private val cloudInterval: Duration = Duration.ofMinutes(5),
) {
    private class State(var name: String, var ip: String?) {
        val probes = ArrayDeque<Probe>()
        var firmware: String? = null
        var wifi: WifiLink? = null
        var cloudLastSeen: Long? = null
    }

    private val log = LoggerFactory.getLogger(ReachabilityMonitor::class.java)
    private val states = linkedMapOf<Long, State>()
    private val startedAt = clock.instant().epochSecond
    private var cloudCheckedAt: Long? = null

    fun start(scope: CoroutineScope): Job = scope.launch {
        while (isActive) {
            runCatching { checkAll() }.onFailure { log.info("Reachability check skipped: {}", it.message) }
            delay(interval.toMillis())
        }
    }

    /** One round of checks: the cloud when due, then every canvas in parallel. */
    suspend fun checkAll() {
        val now = clock.instant().epochSecond
        if (cloudCheckedAt.let { it == null || now - it >= cloudInterval.seconds }) {
            updateFromCloud(devices.meuralDevices())
            cloudCheckedAt = now
        }
        val targets = synchronized(states) { states.entries.map { it.key to it.value.ip } }
        coroutineScope {
            targets.map { (id, ip) -> async { id to probe(ip) } }.awaitAll()
        }.forEach { (id, result) -> record(id, result) }
    }

    fun view(): Diagnostics {
        val now = clock.instant().epochSecond
        val canvases = synchronized(states) {
            states.map { (id, s) ->
                val probes = s.probes.toList().asReversed()
                val hour = probes.filter { now - it.at <= 3600 }
                val halfHour = probes.filter { now - it.at <= 1800 }
                CanvasHealth(
                    id = id,
                    name = s.name,
                    localIp = s.ip,
                    firmware = s.firmware,
                    recent = hour,
                    lastHour = stats(hour),
                    lastDay = stats(probes),
                    lastSuccessAt = probes.firstOrNull { it.ok }?.at,
                    wifi = s.wifi,
                    cloudLastSeenAt = s.cloudLastSeen,
                    verdict = diagnose(halfHour, s.wifi, s.cloudLastSeen?.let { now - it }, s.ip),
                )
            }
        }
        return Diagnostics(startedAt, interval.seconds, canvases)
    }

    private fun updateFromCloud(meural: List<MeuralDevice>) = synchronized(states) {
        for (device in meural) {
            val state = states.getOrPut(device.id) { State(device.alias ?: "Canvas ${device.id}", device.localIp) }
            state.name = device.alias ?: state.name
            if (device.localIp != null && device.localIp != state.ip) {
                if (state.ip != null) log.info("{} moved from {} to {}", state.name, state.ip, device.localIp)
                state.ip = device.localIp
            }
            state.cloudLastSeen = device.frameStatus?.lastSeen?.let(::parseMeuralTime) ?: state.cloudLastSeen
        }
    }

    private sealed interface Result {
        data class Ok(val latencyMs: Long, val wifi: WifiLink, val firmware: String?) : Result
        data class Failed(val failure: String) : Result
    }

    private suspend fun probe(ip: String?): Result {
        if (ip.isNullOrBlank()) return Result.Failed("NO_ADDRESS")
        return try {
            val (system, latency) = local.system(ip)
            Result.Ok(
                latency,
                WifiLink(
                    network = system.network,
                    signalDbm = system.signalDbm,
                    quality = signalQuality(system.signalDbm),
                    band = band(system.frequencyMhz),
                    linkRateMbps = system.linkRateMbps,
                    reportedAt = clock.instant().epochSecond,
                ),
                system.firmware,
            )
        } catch (e: LocalMeuralException) {
            Result.Failed(e.failure?.name ?: "UNKNOWN")
        }
    }

    private fun record(id: Long, result: Result) = synchronized(states) {
        val state = states[id] ?: return
        val now = clock.instant().epochSecond
        state.probes.addLast(
            when (result) {
                is Result.Ok -> Probe(now, ok = true, latencyMs = result.latencyMs)
                is Result.Failed -> Probe(now, ok = false, failure = result.failure)
            },
        )
        if (result is Result.Ok) {
            state.wifi = result.wifi
            state.firmware = result.firmware ?: state.firmware
        }
        while (state.probes.isNotEmpty() && now - state.probes.first().at > RETENTION.seconds) state.probes.removeFirst()
    }

    private fun stats(probes: List<Probe>): ProbeStats {
        val latencies = probes.mapNotNull { it.latencyMs }.sorted()
        fun percentile(p: Double) = latencies.takeIf { it.isNotEmpty() }?.let { it[((it.size - 1) * p).toInt()] }
        return ProbeStats(probes.size, probes.count { it.ok }, percentile(0.5), percentile(0.95))
    }

    companion object {
        val RETENTION: Duration = Duration.ofHours(24)
        private val MEURAL_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ")

        fun parseMeuralTime(text: String): Long? =
            runCatching { OffsetDateTime.parse(text, MEURAL_TIME).toEpochSecond() }.getOrNull()
    }
}
