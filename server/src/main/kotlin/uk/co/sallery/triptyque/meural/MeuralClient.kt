package uk.co.sallery.triptyque.meural

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.http.parameters
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Thrown when Meural rejects the credentials or token (HTTP 400/401/403 on authenticated calls). */
class MeuralAuthException(message: String) : Exception(message)

/** Thrown for any other unexpected Meural response. */
class MeuralException(message: String) : Exception(message)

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
)

@Serializable
private data class TokenResponse(val token: String)

@Serializable
private data class Page<T>(val data: List<T> = emptyList(), val isLast: Boolean? = true)

/**
 * Client for the Meural REST API (https://documenter.getpostman.com/view/1657302/RVnWjKUL).
 * Authenticated calls send `Authorization: Token <token>`.
 */
class MeuralClient(
    private val config: MeuralConfig,
    engine: HttpClientEngine = CIO.create(),
) {
    private val http = HttpClient(engine) {
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true })
        }
        expectSuccess = false
    }

    private fun url(path: String) = config.baseUrl.trimEnd('/') + path

    /** Exchanges an account email and password for an API token. */
    suspend fun authenticate(username: String, password: String): String {
        val response = http.submitForm(
            url = url("/authenticate"),
            formParameters = parameters {
                append("username", username)
                append("password", password)
            },
        )
        if (response.status in AUTH_FAILURES) {
            throw MeuralAuthException("Meural did not accept that email and password")
        }
        response.requireSuccess("authenticate")
        return response.body<TokenResponse>().token
    }

    /** Lists every canvas registered to the account, following pagination. */
    suspend fun devices(token: String): List<MeuralDevice> {
        val devices = mutableListOf<MeuralDevice>()
        var page = 1
        while (true) {
            val response = http.get(url("/user/devices")) {
                header(HttpHeaders.Authorization, "Token $token")
                parameter("count", PAGE_SIZE)
                parameter("page", page)
            }
            if (response.status in AUTH_FAILURES) {
                throw MeuralAuthException("Meural rejected the stored token; please sign in again")
            }
            response.requireSuccess("list devices")
            val body = response.body<Page<MeuralDevice>>()
            devices += body.data
            if (body.isLast != false || body.data.isEmpty()) return devices
            page++
        }
    }

    private suspend fun HttpResponse.requireSuccess(what: String) {
        if (!status.isSuccess()) {
            throw MeuralException("Meural $what failed: $status ${bodyAsText().take(200)}")
        }
    }

    private companion object {
        const val PAGE_SIZE = 50
        val AUTH_FAILURES = setOf(HttpStatusCode.BadRequest, HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden)
    }
}
