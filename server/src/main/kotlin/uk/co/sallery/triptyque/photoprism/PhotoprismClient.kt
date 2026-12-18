package uk.co.sallery.triptyque.photoprism

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

class PhotoprismException(message: String, val unauthorised: Boolean = false) : Exception(message)

/**
 * The parts of a Photoprism server's API that Triptyque reads, signed in with an app password
 * (sent as a bearer token). [baseUrl] is the server's address, e.g. `http://bender:2342`.
 */
class PhotoprismClient(engine: HttpClientEngine = CIO.create()) {
    private val http = HttpClient(engine) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        install(HttpTimeout) { requestTimeoutMillis = 30_000 }
        expectSuccess = false
    }

    /** The server's client configuration, including the `previewToken` thumbnails need. */
    suspend fun config(baseUrl: String, token: String): JsonObject = get(baseUrl, token, "/api/v1/config").body()

    /** Collections of one type ("album", "moment", "month", "folder" or "state"), in Photoprism's [order]. */
    suspend fun albums(baseUrl: String, token: String, type: String, order: String, limit: Int = 5000): List<JsonObject> {
        val all = mutableListOf<JsonObject>()
        while (all.size < limit) {
            val page: List<JsonObject> = get(
                baseUrl,
                token,
                "/api/v1/albums",
                mapOf("count" to PAGE, "offset" to all.size, "type" to type, "order" to order),
            ).body()
            all += page
            if (page.size < PAGE) break
        }
        return all.take(limit)
    }

    suspend fun album(baseUrl: String, token: String, uid: String): JsonObject = get(baseUrl, token, "/api/v1/albums/$uid").body()

    /** Up to [count] photos (and videos) of a collection, from [offset]. */
    suspend fun photos(baseUrl: String, token: String, albumUid: String, offset: Int, count: Int): List<JsonObject> =
        get(
            baseUrl,
            token,
            "/api/v1/photos",
            mapOf("count" to count, "offset" to offset, "s" to albumUid, "merged" to true, "order" to "oldest"),
        ).body()

    /**
     * A thumbnail [size] (Photoprism's name for it, e.g. fit_720: up to 720 pixels on its longer side, in its own
     * shape), or null if Photoprism has none.
     */
    suspend fun thumbnail(baseUrl: String, token: String, hash: String, previewToken: String, size: String = "fit_720"): ByteArray? {
        val response = http.get(baseUrl.trimEnd('/') + "/api/v1/t/$hash/$previewToken/$size") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        return if (response.status.isSuccess()) response.readRawBytes() else null
    }

    private suspend fun get(baseUrl: String, token: String, path: String, query: Map<String, Any> = emptyMap()): HttpResponse {
        val response = http.get(baseUrl.trimEnd('/') + path) {
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.Accept, "application/json")
            query.forEach { (k, v) -> parameter(k, v) }
        }
        if (response.status == HttpStatusCode.Unauthorized || response.status == HttpStatusCode.Forbidden) {
            throw PhotoprismException("Photoprism didn't accept the app password", unauthorised = true)
        }
        if (!response.status.isSuccess()) throw PhotoprismException("Photoprism $path failed: ${response.status}")
        return response
    }

    private companion object {
        const val PAGE = 500
    }
}
