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
