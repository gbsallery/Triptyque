package uk.co.sallery.triptyque.photoprism

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf

/** A Photoprism server at http://photos.test that accepts the app password "app-pass". */
class FakePhotoprism {
    val requests = mutableListOf<String>()

    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private fun album(uid: String, type: String, title: String, count: Int) =
        """{"UID":"$uid","Type":"$type","Title":"$title","Description":"","PhotoCount":$count,"Thumb":"abc123${uid.takeLast(2)}"}"""

    val engine = MockEngine { request ->
        val path = request.url.encodedPath
        val query = request.url.parameters
        requests += "$path?${request.url.encodedQuery}"
        if (request.url.host != "photos.test") error("Unexpected host ${request.url.host}")
        if (request.headers[HttpHeaders.Authorization] != "Bearer app-pass") {
            return@MockEngine respond("""{"code":401,"error":"Please log in to your account"}""", HttpStatusCode.Unauthorized, json)
        }
        when {
            path == "/api/v1/config" -> respond("""{"previewToken":"pt0k"}""", HttpStatusCode.OK, json)
            path == "/api/v1/albums" -> {
                val body = when (query["type"]) {
                    "album" -> "[${album("aaaaaaaa01", "album", "Holidays", 3)},${album("aaaaaaaa02", "album", "Empty", 0)}]"
                    "moment" -> "[${album("mmmmmmmm01", "moment", "Snow", 2)}]"
                    "state" -> "[${album("ssssssss01", "state", "Yorkshire", 5)}]"
                    "month" -> "[${album("cccccccc01", "month", "December 2023", 4)}]"
                    "folder" -> "[]"
                    else -> "[]"
                }
                respond(body, HttpStatusCode.OK, json)
            }
            path == "/api/v1/albums/aaaaaaaa01" -> respond(album("aaaaaaaa01", "album", "Holidays", 3), HttpStatusCode.OK, json)
            path == "/api/v1/photos" -> {
                val offset = query["offset"]!!.toInt()
                val count = query["count"]!!.toInt()
                val photos = (1..3).map {
                    """{"UID":"p$it","Type":"${if (it == 3) "video" else "image"}","Title":"Photo $it","TakenAt":"2023-12-0${it}T10:00:00Z","Hash":"feed000$it","Width":4000,"Height":3000}"""
                }.drop(offset).take(count)
                respond("[${photos.joinToString(",")}]", HttpStatusCode.OK, json)
            }
            path.startsWith("/api/v1/t/") -> {
                if (path == "/api/v1/t/feed0001/pt0k/tile_500") respond(byteArrayOf(1, 2, 3), HttpStatusCode.OK)
                else respond("", HttpStatusCode.NotFound)
            }
            else -> respond("", HttpStatusCode.NotFound)
        }
    }
}
