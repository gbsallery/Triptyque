package uk.co.sallery.triptyque.meural

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.http.Headers
import io.ktor.http.Parameters
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** The parts of a Meural canvas (device) record that Triptyque uses. */
@Serializable
data class MeuralDevice(
    val id: Long,
    val alias: String? = null,
    val productKey: String? = null,
    val status: String? = null,
    val orientation: String? = null,
    val localIp: String? = null,
    val currentImage: String? = null,
    /** How images are fitted to the screen, e.g. "contain" or "auto crop". */
    val fillMode: String? = null,
    /** Colour around letterboxed images: "black", "grey" or "white" in Meural's app. */
    val backgroundColor: String? = null,
    val frameModel: MeuralFrameModel? = null,
    val frameStatus: MeuralFrameStatus? = null,
    /** Galleries and albums synced to the canvas. */
    val galleryIds: List<Long> = emptyList(),
    val albumIds: List<Long> = emptyList(),
)

/** The physical frame: wood [color] (e.g. walnut, birch) and screen size. */
@Serializable
data class MeuralFrameModel(val color: String? = null, val sizeInches: String? = null)

/** Live status the canvas last reported to the cloud. */
@Serializable
data class MeuralFrameStatus(
    val currentItem: Long? = null,
    val currentGallery: Long? = null,
    val sleep: Boolean? = null,
    /** When Meural's service last heard from the canvas, e.g. "2026-12-18T05:51:54-0500". */
    val lastSeen: String? = null,
)

/** An artwork (or photo, or video) in the Meural library. Text fields may contain Markdown. */
@Serializable
data class MeuralItem(
    val id: Long,
    val name: String? = null,
    val artistName: String? = null,
    val author: String? = null,
    val year: String? = null,
    val medium: String? = null,
    val dimensions: String? = null,
    val copyright: String? = null,
    val description: String? = null,
    /** "image" or "video" (a video is an animated GIF). */
    val type: String? = null,
    /** Signed URL of the displayable image; expires after a few hours. */
    val image: String? = null,
    val orientation: String? = null,
)

@Serializable
private data class Single<T>(val data: T)

/** One page of a paginated Meural list; [count] is the total across all pages. */
@Serializable
data class Page<T>(val data: List<T> = emptyList(), val count: Int? = null, val isLast: Boolean? = true)

/** A Meural gallery (playlist) or album. */
@Serializable
data class MeuralGallery(val id: Long, val name: String? = null, val itemCount: Int? = null)

/**
 * Client for the Meural cloud API. Calls are authorised with a Meural access token from [NetgearAuth],
 * sent as `Authorization: Token <token>`.
 */
class MeuralClient(
    private val config: MeuralConfig,
    engine: HttpClientEngine = CIO.create(),
) {
    private val http = HttpClient(engine) {
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true })
        }
        install(HttpTimeout)
        expectSuccess = false
    }

    private fun url(path: String) = config.baseUrl.trimEnd('/') + path

    /** Lists every canvas registered to the account, following pagination. */
    suspend fun devices(accessToken: String): List<MeuralDevice> {
        val devices = mutableListOf<MeuralDevice>()
        var page = 1
        while (true) {
            val response = authorisedGet("/user/devices", accessToken, mapOf("count" to PAGE_SIZE, "page" to page))
            if (!response.status.isSuccess()) {
                throw MeuralException("Meural list devices failed: ${response.status} ${response.detail()}")
            }
            val body = response.body<Page<MeuralDevice>>()
            devices += body.data
            if (body.isLast != false || body.data.isEmpty()) return devices
            page++
        }
    }

    suspend fun item(accessToken: String, id: Long): MeuralItem = itemJson(accessToken, id).toMeuralItem()

    /** Everything Meural says about an item, as it says it. */
    suspend fun itemJson(accessToken: String, id: Long): JsonObject {
        val response = authorisedGet("/items/$id", accessToken)
        if (response.status == HttpStatusCode.NotFound) throw MeuralException("Meural has no item $id")
        if (!response.status.isSuccess()) {
            throw MeuralException("Meural item $id failed: ${response.status} ${response.detail()}")
        }
        return response.body<Single<JsonObject>>().data
    }

    /**
     * One page of items from a list endpoint such as `/user/items` or `/galleries/{id}/items`, as Meural
     * sent them (see [toMeuralItem] for the fields this app uses).
     */
    suspend fun itemPage(accessToken: String, path: String, page: Int, pageSize: Int = PAGE_SIZE): Page<JsonObject> =
        listPage(accessToken, path, page, pageSize)

    suspend fun userGalleries(accessToken: String): List<MeuralGallery> {
        val galleries = mutableListOf<MeuralGallery>()
        var page = 1
        while (true) {
            val body = listPage<MeuralGallery>(accessToken, "/user/galleries", page, PAGE_SIZE)
            galleries += body.data
            if (body.isLast != false || body.data.isEmpty()) return galleries
            page++
        }
    }

    /** Puts an item up on a canvas (Meural shows it for the canvas's preview duration). */
    suspend fun showItem(accessToken: String, deviceId: Long, itemId: Long) {
        val response = authorised(HttpMethod.Post, "/devices/$deviceId/items/$itemId", accessToken) {
            timeout { requestTimeoutMillis = CANVAS_TIMEOUT_MILLIS }
        }
        // Meural's gateway often gives up waiting for the canvas (502/504), but the canvas still shows the item.
        if (response.status == HttpStatusCode.GatewayTimeout || response.status == HttpStatusCode.BadGateway) return
        if (!response.status.isSuccess()) {
            throw MeuralException("Meural couldn't show item $itemId on canvas $deviceId: ${response.status} ${response.detail()}")
        }
    }

    /** Uploads a JPEG to the account as a new item, named [name], and returns it. */
    suspend fun uploadImage(accessToken: String, jpeg: ByteArray, filename: String, name: String?): MeuralItem {
        val response = authorised(HttpMethod.Post, "/items", accessToken) {
            timeout { requestTimeoutMillis = UPLOAD_TIMEOUT_MILLIS }
            setBody(
                MultiPartFormDataContent(
                    formData {
                        append(
                            "image",
                            jpeg,
                            Headers.build {
                                append(HttpHeaders.ContentType, "image/jpeg")
                                append(HttpHeaders.ContentDisposition, "filename=\"$filename\"")
                            },
                        )
                    },
                ),
            )
        }
        if (!response.status.isSuccess()) {
            throw MeuralException("Meural refused the upload: ${response.status} ${response.detail()}")
        }
        val item = response.body<Single<JsonObject>>().data.toMeuralItem()
        if (name != null) {
            val renamed = authorised(HttpMethod.Put, "/items/${item.id}", accessToken) {
                setBody(FormDataContent(Parameters.build { append("name", name) }))
            }
            if (!renamed.status.isSuccess()) {
                throw MeuralException("Meural couldn't name item ${item.id}: ${renamed.status} ${renamed.detail()}")
            }
        }
        return item
    }

    /** Deletes one of the account's own items (Meural also takes it out of any galleries). */
    suspend fun deleteItem(accessToken: String, id: Long) {
        // Meural's answer claims a body it doesn't send, so only its status is read.
        val status = http.prepareRequest(url("/items/$id")) {
            method = HttpMethod.Delete
            header(HttpHeaders.Authorization, "Token $accessToken")
            header("x-meural-api-version", "4")
        }.execute { it.status }
        if (status == HttpStatusCode.Unauthorized || status == HttpStatusCode.Forbidden) {
            throw MeuralAuthException("Meural rejected the access token")
        }
        if (!status.isSuccess() && status != HttpStatusCode.NotFound) {
            throw MeuralException("Meural couldn't delete item $id: $status")
        }
    }

    /** Changes some of a canvas's settings, e.g. `{"previewDuration": 3600}`. */
    suspend fun updateDevice(accessToken: String, deviceId: Long, settings: JsonObject) {
        val response = authorised(HttpMethod.Put, "/devices/$deviceId", accessToken) {
            timeout { requestTimeoutMillis = CANVAS_TIMEOUT_MILLIS }
            contentType(ContentType.Application.Json)
            setBody(settings)
        }
        if (!response.status.isSuccess()) {
            throw MeuralException("Meural couldn't change canvas $deviceId's settings: ${response.status} ${response.detail()}")
        }
    }

    /** A single Meural record (e.g. `/galleries/{id}`), as Meural sent it. */
    suspend fun json(accessToken: String, path: String): JsonObject {
        val response = authorisedGet(path, accessToken)
        if (!response.status.isSuccess()) throw MeuralException("Meural $path failed: ${response.status}")
        return response.body<Single<JsonObject>>().data
    }

    /** One page of any Meural list endpoint, as Meural sent it. */
    suspend fun jsonPage(accessToken: String, path: String, page: Int, pageSize: Int = PAGE_SIZE): Page<JsonObject> =
        listPage(accessToken, path, page, pageSize)

    /** Every entry of a Meural list endpoint, page by page, up to [limit] entries. */
    suspend fun jsonList(
        accessToken: String,
        path: String,
        limit: Int = Int.MAX_VALUE,
        pageSize: Int = PAGE_SIZE,
    ): List<JsonObject> {
        val entries = mutableListOf<JsonObject>()
        var page = 1
        while (entries.size < limit) {
            val body = jsonPage(accessToken, path, page, pageSize)
            entries += body.data
            if (body.isLast != false || body.data.isEmpty()) break
            page++
        }
        return entries.take(limit)
    }

    /** A gallery's (or, with [album], an album's) name and size. */
    suspend fun gallery(accessToken: String, id: Long, album: Boolean = false): MeuralGallery {
        val path = if (album) "/albums/$id" else "/galleries/$id"
        val response = authorisedGet(path, accessToken)
        if (!response.status.isSuccess()) throw MeuralException("Meural $path failed: ${response.status}")
        return response.body<Single<MeuralGallery>>().data
    }

    private suspend inline fun <reified T> listPage(accessToken: String, path: String, page: Int, pageSize: Int): Page<T> {
        val response = authorisedGet(path, accessToken, mapOf("count" to pageSize, "page" to page))
        if (!response.status.isSuccess()) {
            throw MeuralException("Meural $path failed: ${response.status} ${response.detail()}")
        }
        return response.body<Page<T>>()
    }

    private suspend fun authorisedGet(path: String, accessToken: String, query: Map<String, Any> = emptyMap()): HttpResponse =
        authorised(HttpMethod.Get, path, accessToken) { query.forEach { (k, v) -> parameter(k, v) } }

    private suspend fun authorised(
        method: HttpMethod,
        path: String,
        accessToken: String,
        configure: HttpRequestBuilder.() -> Unit = {},
    ): HttpResponse {
        val response = http.request(url(path)) {
            this.method = method
            header(HttpHeaders.Authorization, "Token $accessToken")
            header(HttpHeaders.Accept, "application/json")
            header("x-meural-api-version", "4")
            header("x-meural-source-platform", "web")
            configure()
        }
        if (response.status == HttpStatusCode.Unauthorized || response.status == HttpStatusCode.Forbidden) {
            throw MeuralAuthException("Meural rejected the access token")
        }
        return response
    }

    private companion object {
        const val PAGE_SIZE = 100

        /** Meural answers commands to a canvas only once the canvas has acted on them, which can take a while. */
        const val CANVAS_TIMEOUT_MILLIS = 90_000L

        const val UPLOAD_TIMEOUT_MILLIS = 120_000L
    }
}

private val lenient = Json { ignoreUnknownKeys = true }

/** The fields of a Meural item this app uses. */
fun JsonObject.toMeuralItem(): MeuralItem = lenient.decodeFromJsonElement(MeuralItem.serializer(), this)

/** Meural's explanation of a failure, if it gave one: its proxies answer timeouts with whole HTML pages. */
private suspend fun HttpResponse.detail(): String =
    bodyAsText().trim().takeUnless { it.startsWith("<") }?.take(200).orEmpty()
