package uk.co.sallery.triptyque.meural

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpResponseData
import io.ktor.content.TextContent
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/**
 * Stand-in for NETGEAR Cognito, NETGEAR Accounts and the Meural API, with one account.
 * [flow] picks how Cognito behaves on sign-in.
 */
class FakeCloud(
    var flow: Flow = Flow.PASSWORD_CHALLENGE,
    val devicePages: List<String> = listOf(page(isLast = true, device(1, "Left"), device(2, "Right"))),
) {
    enum class Flow { PASSWORD_CHALLENGE, EMAIL_CODE, MIGRATION, WAF }

    val email = "me@example.com"
    val password = "secret"
    val code = "123456"

    /** Access tokens Meural currently accepts. */
    val validAccessTokens = mutableSetOf<String>()
    var issued = 0
    val log = mutableListOf<String>()

    val config = MeuralConfig(
        baseUrl = "https://meural.test/v1",
        cognitoUrl = "https://cognito.test/",
        accountsUrl = "https://accounts.test",
    )
    val clock: Clock = Clock.fixed(Instant.ofEpochSecond(1_000_000), ZoneOffset.UTC)

    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    val engine = MockEngine { request ->
        val target = request.headers["X-Amz-Target"]?.substringAfter('.')
        val path = request.url.encodedPath
        log += "${request.url.host} ${target ?: path}"
        when (request.url.host) {
            "cognito.test" -> cognito(target!!, Json.parseToJsonElement((request.body as TextContent).text).jsonObject)
            "accounts.test" -> accounts(path, request.headers[HttpHeaders.Authorization], request.url.parameters["code"])
            "meural.test" -> meural(path, request.headers[HttpHeaders.Authorization], request.url.parameters["page"])
            else -> respond("", HttpStatusCode.NotFound)
        }
    }

    private fun MockRequestHandleScope.ok(body: String) = respond(body, HttpStatusCode.OK, json)
    private fun MockRequestHandleScope.fail(status: HttpStatusCode, body: String) = respond(body, status, json)

    private fun MockRequestHandleScope.cognito(
        target: String,
        body: kotlinx.serialization.json.JsonObject,
    ): HttpResponseData {
        fun str(vararg path: String) = path.fold<String, kotlinx.serialization.json.JsonElement?>(body) { e, k -> e?.jsonObject?.get(k) }
            ?.jsonPrimitive?.content
        val authenticated = """{"AuthenticationResult":{"AccessToken":"cognito-token"}}"""
        if (flow == Flow.WAF) return respond("<html>Request blocked</html>", HttpStatusCode.Forbidden)
        if (str("ChallengeResponses", "USERNAME") != null || str("AuthParameters", "USERNAME") != null) {
            val user = str("ChallengeResponses", "USERNAME") ?: str("AuthParameters", "USERNAME")
            if (user != email) return fail(HttpStatusCode.BadRequest, """{"__type":"NotAuthorizedException"}""")
        }
        return when (target) {
            "InitiateAuth" -> when (str("AuthFlow")) {
                "CUSTOM_AUTH" ->
                    if (flow == Flow.MIGRATION) {
                        fail(HttpStatusCode.BadRequest, """{"__type":"UserLambdaValidationException","message":"USER_NOT_FOUND"}""")
                    } else {
                        ok("""{"ChallengeName":"CUSTOM_CHALLENGE","Session":"s1","ChallengeParameters":{}}""")
                    }
                "USER_PASSWORD_AUTH" ->
                    if (str("AuthParameters", "PASSWORD") == password) ok(authenticated)
                    else fail(HttpStatusCode.BadRequest, """{"__type":"NotAuthorizedException"}""")
                else -> fail(HttpStatusCode.BadRequest, "{}")
            }
            "RespondToAuthChallenge" -> when (str("Session")) {
                "s1" ->
                    if (str("ChallengeResponses", "ANSWER") != password) {
                        fail(HttpStatusCode.BadRequest, """{"__type":"NotAuthorizedException"}""")
                    } else if (flow == Flow.EMAIL_CODE) {
                        ok("""{"ChallengeName":"EMAIL_OTP","Session":"s2","ChallengeParameters":{"CODE_DELIVERY_DESTINATION":"m***@e***.com"}}""")
                    } else {
                        ok(authenticated)
                    }
                "s2" ->
                    if (str("ChallengeResponses", "EMAIL_OTP_CODE") == code) ok(authenticated)
                    else fail(HttpStatusCode.BadRequest, """{"__type":"CodeMismatchException"}""")
                else -> fail(HttpStatusCode.BadRequest, "{}")
            }
            else -> fail(HttpStatusCode.BadRequest, "{}")
        }
    }

    private fun MockRequestHandleScope.accounts(path: String, authorization: String?, code: String?) = when (path) {
        "/api/oauth/authorize" ->
            if (authorization == "Bearer cognito-token") ok("""{"data":{"code":"auth-code"}}""")
            else fail(HttpStatusCode.Unauthorized, "{}")
        "/api/oauth/token" -> if (code == "auth-code") ok(issueTokens()) else fail(HttpStatusCode.BadRequest, "{}")
        "/api/getAccessToken" ->
            if (authorization == "Bearer refresh-$issued") ok(issueTokens())
            else fail(HttpStatusCode.Unauthorized, """{"message":"invalid refresh token"}""")
        else -> fail(HttpStatusCode.NotFound, "{}")
    }

    private fun issueTokens(): String {
        issued++
        validAccessTokens.clear()
        validAccessTokens += "access-$issued"
        return """{"data":{"access_token":"access-$issued","refresh_token":"refresh-$issued","expires_in":3600}}"""
    }

    private fun MockRequestHandleScope.meural(path: String, authorization: String?, page: String?) = when {
        authorization?.removePrefix("Token ") !in validAccessTokens ->
            fail(HttpStatusCode.Unauthorized, """{"detail":"Invalid token."}""")
        path in failingPaths -> fail(HttpStatusCode.GatewayTimeout, """{"detail":"Timed out"}""")
        path == "/v1/user/devices" -> ok(devicePages[page!!.toInt() - 1])
        path == "/v1/user/items" -> {
            libraryPageRequests++
            if (page == "1") ok(page(isLast = false, count = 3, libraryItem(1, "Sunset"), libraryItem(2, "Harbour")))
            else ok(page(isLast = true, count = 3, libraryItem(3, "Lighthouse")))
        }
        path == "/v1/user/galleries" ->
            ok("""{"count":1,"data":[{"id":10,"name":"Holidays","itemCount":2}],"isLast":true}""")
        path == "/v1/galleries/10/items" -> ok(page(isLast = true, count = 2, libraryItem(2, "Harbour"), libraryItem(4, "Pier")))
        path == "/v1/feed" -> ok(
            page(
                isLast = true,
                """{"postType":"gallery","post":${playlist(301, "Hopper: Sea and Shore")}}""",
                """{"postType":"article","post":{"id":9,"name":"Not a playlist"}}""",
            ),
        )
        path == "/v1/groups" -> ok(page(isLast = true, """{"id":"7","name":"Museums"}""", """{"id":"10","name":"Color"}"""))
        path == "/v1/groups/7/categories" -> ok(page(isLast = true, """{"id":"274","name":"Louvre, Paris, France"}"""))
        path == "/v1/groups/10/categories" -> ok(page(isLast = true, """{"id":"500","name":"Cool Blues"}""", """{"id":"274","name":"Louvre, Paris, France"}"""))
        path == "/v1/categories/274/galleries" -> {
            if (page == "1") ok(page(isLast = false, playlist(301, "Hopper: Sea and Shore"), playlist(302, "Louvre Picks")))
            else ok(page(isLast = true, playlist(303, "Dutch Masters")))
        }
        path == "/v1/categories/500/galleries" -> ok(page(isLast = true, playlist(302, "Louvre Picks"), playlist(304, "Blue Period")))
        path == "/v1/channels" -> ok(page(isLast = true, """{"id":"45","name":"Art Moves","description":"Public art"}"""))
        path == "/v1/channels/45/galleries" -> ok(page(isLast = true, playlist(305, "Billboards")))
        path == "/v1/galleries/301" -> ok("""{"data":${playlist(301, "Hopper: Sea and Shore")}}""")
        path == "/v1/galleries/301/items" -> {
            playlistItemRequests++
            ok(page(isLast = true, libraryItem(31, "Nighthawks", "Edward Hopper"), libraryItem(32, "Ground Swell", "Edward Hopper")))
        }
        path == "/v1/galleries/1" -> ok("""{"data":{"id":1,"name":"Meural Sampler","itemCount":1}}""")
        path == "/v1/galleries/1/items" -> ok(page(isLast = true, count = 1, libraryItem(5, "The Dance Lesson", "Edgar Degas")))
        path == "/v1/galleries/2" -> ok("""{"data":{"id":2,"name":"Empty","itemCount":0}}""")
        path == "/v1/galleries/2/items" -> ok(page(isLast = true, count = 0))
        path.startsWith("/v1/items/") -> {
            val id = path.removePrefix("/v1/items/").toLong()
            itemLookups += id
            ok(
                """{"count":null,"message":"","data":{"id":$id,"name":"Item $id","artistName":null,"author":"Edgar Degas",""" +
                    """"year":"c. 1879","medium":"Oil on canvas","dimensions":"None","copyright":null,""" +
                    """"description":"About [Degas](https://my.meural.com/artists/98).","type":"image",""" +
                    """"image":"https://img.test/items/$id.jpeg"},"isLast":null,"isPaginated":false}""",
            )
        }
        else -> fail(HttpStatusCode.NotFound, "{}")
    }

    /** Meural paths that always fail, to test how failures are handled. */
    val failingPaths = mutableSetOf<String>()

    /** How many times a playlist's items were fetched. */
    var playlistItemRequests = 0

    /** How many pages of the user's uploads were requested. */
    var libraryPageRequests = 0

    /** Item ids looked up on Meural, in order. */
    val itemLookups = mutableListOf<Long>()

    fun netgear() = NetgearAuth(config, engine, clock)
    fun meural() = MeuralClient(config, engine)

    companion object {
        fun device(id: Long, alias: String) =
            """{"id":$id,"alias":"$alias","status":"online","orientation":"vertical","localIp":"10.0.0.$id",""" +
                """"currentImage":"https://img.test/$id.jpeg","productKey":"MEU$id","galleryIds":[1,2],""" +
                """"backgroundColor":"grey","frameModel":{"color":"walnut","sizeInches":"21"},"frameStatus":{"currentItem":${id * 100},"sleep":false}}"""

        fun page(isLast: Boolean, vararg entries: String) = page(isLast, entries.size, *entries)

        fun page(isLast: Boolean, count: Int, vararg entries: String) =
            """{"count":$count,"message":"","data":[${entries.joinToString(",")}],"isLast":$isLast,"isPaginated":true}"""

        fun playlist(id: Long, name: String) =
            """{"id":$id,"name":"$name","description":"About $name","itemCount":"2","orientation":"mixed",""" +
                """"categoryNames":["Painting"],"isPremium":false,"cover":"https://img.test/covers/$id.jpeg"}"""

        fun libraryItem(id: Long, name: String, artist: String? = null) =
            """{"id":$id,"name":"$name","artistName":${artist?.let { "\"$it\"" } ?: "null"},"author":"None",""" +
                """"year":"2022","type":"image","orientation":"landscape","image":"https://img.test/items/$id.jpeg",""" +
                """"categoryNames":${if (artist != null) "[\"Painting\",\"Impressionism\"]" else "[]"},"medium":null,""" +
                """"isPublic":${artist != null},"description":"   ","originalWidth":4000}"""
    }
}
