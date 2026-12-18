package uk.co.sallery.triptyque.meural

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.forms.FormDataContent
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf

/** A stand-in for the Meural API that knows one account with [devicePages] of canvases. */
class FakeMeural(
    val email: String = "me@example.com",
    val password: String = "secret",
    val token: String = "tok123",
    val devicePages: List<String> = listOf(page(isLast = true, device(1, "Left"), device(2, "Right"))),
) {
    val requests = mutableListOf<String>()

    val engine = MockEngine { request ->
        val path = request.url.encodedPath
        requests += "${request.method.value} $path?${request.url.encodedQuery}"
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        when (path) {
            "/v0/authenticate" -> {
                val form = (request.body as FormDataContent).formData
                if (form["username"] == email && form["password"] == password) {
                    respond("""{"token":"$token"}""", HttpStatusCode.OK, json)
                } else {
                    respond("""{"message":"bad credentials"}""", HttpStatusCode.BadRequest, json)
                }
            }
            "/v0/user/devices" -> {
                if (request.headers[HttpHeaders.Authorization] != "Token $token") {
                    respond("""{"detail":"Invalid token."}""", HttpStatusCode.Unauthorized, json)
                } else {
                    val page = request.url.parameters["page"]!!.toInt()
                    respond(devicePages[page - 1], HttpStatusCode.OK, json)
                }
            }
            else -> respond("not found", HttpStatusCode.NotFound)
        }
    }

    fun client() = MeuralClient(MeuralConfig("https://meural.test/v0"), engine)

    companion object {
        fun device(id: Long, alias: String) =
            """{"id":$id,"alias":"$alias","status":"online","orientation":"vertical","localIp":"10.0.0.$id",""" +
                """"currentImage":"https://img.test/$id.jpeg","productKey":"MEU$id","galleryIds":[1,2]}"""

        fun page(isLast: Boolean, vararg devices: String) =
            """{"count":${devices.size},"message":"","data":[${devices.joinToString(",")}],"isLast":$isLast,"isPaginated":true}"""
    }
}
