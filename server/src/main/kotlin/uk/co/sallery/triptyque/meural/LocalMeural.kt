package uk.co.sallery.triptyque.meural

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.nio.channels.UnresolvedAddressException
import kotlin.time.TimeSource

/** A direction the Canvas understands as a swipe (the same as its gesture sensor or remote). */
enum class Swipe { LEFT, RIGHT, UP, DOWN }

/** What a canvas says it is showing right now. */
data class GalleryStatus(val currentItem: Long?, val currentGallery: Long?, val galleryName: String?)

/** The canvas's own report of its Wi-Fi link. Never includes its setup hotspot's password. */
data class CanvasSystem(
    val network: String?,
    /** Received signal strength in dBm, e.g. -41 (strong) to -80 (weak). */
    val signalDbm: Int?,
    /** Channel frequency in MHz: about 2400 for 2.4 GHz, 5000+ for 5 GHz. */
    val frequencyMhz: Int?,
    /** Negotiated link rate in Mb/s. */
    val linkRateMbps: Double?,
    val firmware: String?,
    /** Which way up the canvas is, by its accelerometer: "landscape" or "portrait". */
    val orientation: String? = null,
)

/** A video on a canvas's SD card; [key] is its place on the card. */
@Serializable
data class SdVideo(val key: Int, val title: String)

data class SdCard(val galleryId: String, val name: String?, val videos: List<SdVideo>)

/**
 * A Wi-Fi network as the canvas sees it. [saved] networks are the ones it remembers (and will rejoin);
 * the rest are merely in range. [signalPercent] is the canvas's own 0–100 reading.
 */
data class WifiNetwork(val name: String, val saved: Boolean, val connected: Boolean, val signalPercent: Int?)

/** Why a canvas couldn't be reached, from the most to the least fundamental. */
enum class Failure {
    /** Nothing at that address answered at all (no route; typically the canvas is off the network). */
    NO_ROUTE,
    /** A connection couldn't be set up in time (canvas asleep, link down, or radio power-saving). */
    CONNECT_TIMEOUT,
    /** Something at that address refused the connection (the canvas's web server isn't running, or another device now has the address). */
    REFUSED,
    /** Connected, but the reply didn't arrive in time (canvas busy or link very poor). */
    READ_TIMEOUT,
    /** The connection failed some other way, perhaps after the request was sent (e.g. reset). */
    DROPPED,
    /** Answered, but not with what a canvas says. */
    BAD_RESPONSE,
}

/** The canvas could not be reached on the local network, or refused the command. */
class LocalMeuralException(message: String, val failure: Failure? = null) : Exception(message)

/**
 * Client for a Canvas's own HTTP API on the local network (`http://<localIp>/remote/…`), as used by
 * https://github.com/GuySie/ha-meural.
 *
 * Commands must never be sent twice, so they are only retried when the connection itself couldn't be
 * made (nothing reached the canvas); a request that was sent and then timed out is not repeated.
 * Reads are also retried once on a dropped connection, which the Canvas's web server sometimes does.
 */
class LocalMeural(
    engine: HttpClientEngine = CIO.create(),
    connectTimeoutMillis: Long = 3_000,
    requestTimeoutMillis: Long = 10_000,
    private val connectRetryDelaysMillis: List<Long> = listOf(500, 1_500),
) {
    private val http = HttpClient(engine) {
        expectSuccess = false
        install(HttpTimeout) {
            this.connectTimeoutMillis = connectTimeoutMillis
            this.requestTimeoutMillis = requestTimeoutMillis
        }
    }

    suspend fun swipe(ip: String, direction: Swipe) {
        command(ip, "control_command/set_key/${direction.name.lowercase()}/")
    }

    /**
     * The videos on the canvas's SD card (its gallery of type "external"), or null if it has no card.
     * The canvas lists them by name only: it won't hand the files over.
     */
    suspend fun sdCard(ip: String): SdCard? {
        val galleries = read(ip, "get_galleries_json/") as? JsonArray ?: return null
        val card = galleries.filterIsInstance<JsonObject>().firstOrNull { it.string("type") == "external" } ?: return null
        val galleryId = card.string("id") ?: return null
        val items = read(ip, "get_frame_items_by_gallery_json/$galleryId/") as? JsonArray ?: JsonArray(emptyList())
        val videos = items.filterIsInstance<JsonObject>().mapNotNull { item ->
            val key = item.string("key")?.toIntOrNull() ?: return@mapNotNull null
            SdVideo(key, item.string("title") ?: "Video $key")
        }
        return SdCard(galleryId, card.string("name"), videos)
    }

    /** Starts the canvas playing its SD card (it carries on from the video it played last). */
    suspend fun playSdCard(ip: String, galleryId: String) {
        command(ip, "control_command/change_gallery/$galleryId")
    }

    /** Turns the canvas's screen off or on. It still answers while it's asleep. */
    suspend fun setAsleep(ip: String, asleep: Boolean) {
        command(ip, "control_command/${if (asleep) "suspend" else "resume"}/")
    }

    /** Whether the canvas's screen is off. One that's waking says it's asleep for a few seconds more. */
    suspend fun asleep(ip: String): Boolean =
        (read(ip, "control_check/sleep/") as? JsonPrimitive)?.booleanOrNull
            ?: throw LocalMeuralException("The canvas at $ip didn't say whether it's asleep", Failure.BAD_RESPONSE)

    /** Asks the canvas what it is showing. */
    suspend fun galleryStatus(ip: String): GalleryStatus {
        val status = read(ip, "get_gallery_status_json/") as? JsonObject ?: JsonObject(emptyMap())
        return GalleryStatus(
            currentItem = status.string("current_item")?.toLongOrNull(),
            currentGallery = status.string("current_gallery")?.toLongOrNull(),
            galleryName = status.string("current_gallery_name"),
        )
    }

    /** The canvas's Wi-Fi link and firmware, plus how long it took to answer. */
    suspend fun system(ip: String): Pair<CanvasSystem, Long> {
        val started = TimeSource.Monotonic.markNow()
        val system = read(ip, "control_check/system/") as? JsonObject ?: JsonObject(emptyMap())
        val elapsed = started.elapsedNow().inWholeMilliseconds
        val wifi = system["wifi_status"] as? JsonObject ?: JsonObject(emptyMap())
        return CanvasSystem(
            network = wifi.string("name"),
            signalDbm = wifi.string("signal")?.toIntOrNull(),
            frequencyMhz = wifi.string("freq")?.toIntOrNull(),
            linkRateMbps = wifi.string("bit")?.toDoubleOrNull(),
            firmware = system.string("version"),
            orientation = system.string("gsensor") ?: system.string("orientation"),
        ) to elapsed
    }

    /** The networks the canvas remembers or can see, as its own setup page lists them. */
    suspend fun wifiNetworks(ip: String): List<WifiNetwork> {
        val list = read(ip, "get_wifi_connections_json/") as? JsonArray ?: return emptyList()
        return list.mapNotNull { entry ->
            val network = entry as? JsonObject ?: return@mapNotNull null
            val name = network.string("name")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            WifiNetwork(
                name = name,
                saved = network.flag("register"),
                connected = network.flag("status"),
                signalPercent = network.string("signal")?.toIntOrNull(),
            )
        }
    }

    /**
     * Makes the canvas forget a saved network, as its own setup page's "remove" does (a form post naming the
     * network). If it was the network the canvas is using, the canvas drops off it, so callers must check.
     */
    suspend fun forgetNetwork(ip: String, name: String) {
        val response = try {
            http.submitFormWithBinaryData(
                url = "http://$ip/remote/control_command_post/delete_wifi_connection/",
                formData = formData { append("parameter", name) },
            ) { header(HttpHeaders.Connection, "close") }
        } catch (e: Exception) {
            val failure = classify(e)
            throw LocalMeuralException("Couldn't reach the canvas at $ip on the local network (${describe(failure)})", failure)
        }
        val text = response.bodyAsText()
        val status = runCatching { (Json.parseToJsonElement(text) as JsonObject).string("status") }.getOrNull()
        if (!response.status.isSuccess() || (status != null && status != "pass")) {
            throw LocalMeuralException(
                "The canvas at $ip wouldn't forget \"$name\" (${response.status.value} ${text.take(100)})",
                Failure.BAD_RESPONSE,
            )
        }
    }

    private suspend fun read(ip: String, path: String): Any? {
        var last: LocalMeuralException? = null
        repeat(2) { attempt ->
            try {
                return send(ip, path, freshConnection = attempt > 0)
            } catch (e: LocalMeuralException) {
                if (e.failure == Failure.BAD_RESPONSE) throw e
                last = e
            }
        }
        throw last!!
    }

    private suspend fun command(ip: String, path: String) {
        for (delayMillis in connectRetryDelaysMillis + null) {
            try {
                send(ip, path, freshConnection = true)
                return
            } catch (e: LocalMeuralException) {
                val nothingSent = e.failure == Failure.CONNECT_TIMEOUT || e.failure == Failure.NO_ROUTE
                if (!nothingSent || delayMillis == null) throw e
                delay(delayMillis)
            }
        }
    }

    /** Sends one request and returns the `response` part of a `{"status":"pass"}` reply. */
    private suspend fun send(ip: String, path: String, freshConnection: Boolean): Any? {
        val response = try {
            http.get("http://$ip/remote/$path") {
                if (freshConnection) header(HttpHeaders.Connection, "close")
            }
        } catch (e: Exception) {
            val failure = classify(e)
            throw LocalMeuralException("Couldn't reach the canvas at $ip on the local network (${describe(failure)})", failure)
        }
        val text = response.bodyAsText()
        val body = runCatching { Json.parseToJsonElement(text) as JsonObject }.getOrNull()
        if (!response.status.isSuccess() || body?.string("status") != "pass") {
            throw LocalMeuralException(
                "The canvas at $ip refused the request (${response.status.value} ${text.take(100)})",
                Failure.BAD_RESPONSE,
            )
        }
        return body["response"]
    }

    private fun classify(e: Throwable): Failure {
        var cause: Throwable? = e
        while (cause != null) {
            when (cause) {
                is NoRouteToHostException, is UnresolvedAddressException -> return Failure.NO_ROUTE
                is ConnectTimeoutException -> return Failure.CONNECT_TIMEOUT
                is ConnectException ->
                    return if (cause.message.orEmpty().contains("refused", ignoreCase = true)) Failure.REFUSED
                    else if (cause.message.orEmpty().contains("route", ignoreCase = true)) Failure.NO_ROUTE
                    else Failure.CONNECT_TIMEOUT
                is HttpRequestTimeoutException, is SocketTimeoutException -> return Failure.READ_TIMEOUT
            }
            cause = cause.cause
        }
        return Failure.DROPPED
    }

    private fun describe(failure: Failure) = when (failure) {
        Failure.NO_ROUTE -> "nothing answers at that address"
        Failure.CONNECT_TIMEOUT -> "it didn't accept a connection in time"
        Failure.REFUSED -> "the connection was refused"
        Failure.READ_TIMEOUT -> "it didn't reply in time"
        Failure.DROPPED -> "the connection dropped"
        Failure.BAD_RESPONSE -> "unexpected reply"
    }

    private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.flag(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false
}
