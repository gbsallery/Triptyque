package uk.co.sallery.triptyque.meural

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** A direction the Canvas understands as a swipe (the same as its gesture sensor or remote). */
enum class Swipe { LEFT, RIGHT, UP, DOWN }

/** What a canvas says it is showing right now. */
data class GalleryStatus(val currentItem: Long?, val currentGallery: Long?, val galleryName: String?)

/** The canvas could not be reached on the local network, or refused the command. */
class LocalMeuralException(message: String) : Exception(message)

/**
 * Client for a Canvas's own HTTP API on the local network (`http://<localIp>/remote/…`), as used by
 * https://github.com/GuySie/ha-meural. Commands get a single attempt on a fresh connection: the
 * Canvas's web server sometimes resets kept-alive connections, and a command must not be sent twice.
 */
class LocalMeural(engine: HttpClientEngine = CIO.create(), timeoutMillis: Long = 10_000) {
    private val http = HttpClient(engine) {
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = timeoutMillis
            requestTimeoutMillis = timeoutMillis
        }
    }

    suspend fun swipe(ip: String, direction: Swipe) {
        command(ip, "control_command/set_key/${direction.name.lowercase()}/")
    }

    /**
     * Asks the canvas what it is showing. A read, so it is retried once if the canvas drops the connection.
     */
    suspend fun galleryStatus(ip: String): GalleryStatus {
        var last: Exception? = null
        repeat(2) { attempt ->
            try {
                val response = http.get("http://$ip/remote/get_gallery_status_json/") {
                    if (attempt > 0) header(HttpHeaders.Connection, "close")
                }
                val body = Json.parseToJsonElement(response.bodyAsText()) as JsonObject
                if (!response.status.isSuccess() || body.string("status") != "pass") {
                    throw LocalMeuralException("The canvas at $ip didn't report its status")
                }
                val status = body["response"] as? JsonObject ?: JsonObject(emptyMap())
                return GalleryStatus(
                    currentItem = status.string("current_item")?.toLongOrNull(),
                    currentGallery = status.string("current_gallery")?.toLongOrNull(),
                    galleryName = status.string("current_gallery_name"),
                )
            } catch (e: LocalMeuralException) {
                throw e
            } catch (e: Exception) {
                last = e
            }
        }
        throw LocalMeuralException("Couldn't reach the canvas at $ip on the local network (${last?.message})")
    }

    private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

    private suspend fun command(ip: String, path: String) {
        val response = try {
            http.get("http://$ip/remote/$path") { header(HttpHeaders.Connection, "close") }
        } catch (e: Exception) {
            throw LocalMeuralException("Couldn't reach the canvas at $ip on the local network")
        }
        val text = response.bodyAsText()
        val status = runCatching { (Json.parseToJsonElement(text) as JsonObject)["status"] as? JsonPrimitive }
            .getOrNull()?.contentOrNull
        if (!response.status.isSuccess() || status != "pass") {
            throw LocalMeuralException("The canvas at $ip refused the command (${response.status.value} ${text.take(100)})")
        }
    }
}
