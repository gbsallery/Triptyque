package uk.co.sallery.triptyque

import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.patch
import io.ktor.client.request.put
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import uk.co.sallery.triptyque.dao.CredentialStore
import uk.co.sallery.triptyque.dao.RoomStore
import uk.co.sallery.triptyque.logic.Control
import uk.co.sallery.triptyque.logic.Devices
import uk.co.sallery.triptyque.logic.Rooms
import uk.co.sallery.triptyque.meural.FakeCloud
import uk.co.sallery.triptyque.meural.FakeCloud.Flow
import uk.co.sallery.triptyque.meural.LocalMeural
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ApplicationTest {
    private val dataDir = createTempDirectory("triptyque-app-test")
    private val store = CredentialStore(dataDir)
    private val cloud = FakeCloud()

    /** Local-network requests the canvases received, as "ip path". */
    private val canvasRequests = mutableListOf<String>()
    private val canvases = MockEngine { request ->
        canvasRequests += "${request.url.host} ${request.url.encodedPath}"
        respond("""{"status":"pass","response":"ok"}""")
    }

    private fun ApplicationTestBuilder.app() = application {
        val devices = Devices(cloud.meural(), cloud.netgear(), store, cloud.clock)
        triptyque(
            allowedHosts = emptyList(),
            devices = devices,
            rooms = Rooms(RoomStore(dataDir)),
            control = Control(devices, LocalMeural(canvases)),
        )
    }

    private suspend fun ApplicationTestBuilder.postJson(path: String, body: String) =
        client.post(path) {
            contentType(ContentType.Application.Json)
            setBody(body)
        }

    private suspend fun ApplicationTestBuilder.signIn(password: String) =
        postJson("/api/meural/account", """{"username":"me@example.com","password":"$password"}""")

    private suspend fun HttpResponse.field(name: String) =
        Json.parseToJsonElement(bodyAsText()).jsonObject[name]?.jsonPrimitive?.content

    @Test
    fun `status endpoint reports ok`() = testApplication {
        app()
        val response = client.get("/api/status")
        assertEquals(HttpStatusCode.OK, response.status)
        assertContains(response.bodyAsText(), "\"status\":\"ok\"")
    }

    @Test
    fun `devices before connecting is a conflict`() = testApplication {
        app()
        assertEquals(HttpStatusCode.Conflict, client.get("/api/devices").status)
        assertContains(client.get("/api/meural/account").bodyAsText(), "\"connected\":false")
    }

    @Test
    fun `signing in stores tokens, not the password, and lists devices`() = testApplication {
        app()

        val response = signIn("secret")

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("connected", response.field("status"))
        assertContains(response.bodyAsText(), "\"name\":\"Left\"")
        val stored = assertNotNull(store.load())
        assertEquals("access-1", stored.accessToken)
        assertFalse(stored.toString().contains("secret"))
        assertContains(client.get("/api/devices").bodyAsText(), "\"currentImage\":\"https://img.test/2.jpeg\"")
    }

    @Test
    fun `a verification code completes the sign-in`() = testApplication {
        cloud.flow = Flow.EMAIL_CODE
        app()

        val first = signIn("secret")
        assertEquals("challenge", first.field("status"))
        assertContains(first.field("prompt")!!, "m***@e***.com")
        assertNull(store.load())

        val id = first.field("challengeId")
        val wrong = postJson("/api/meural/account/challenge", """{"challengeId":"$id","code":"000000"}""")
        assertEquals(HttpStatusCode.Unauthorized, wrong.status)

        val retry = signIn("secret").field("challengeId")
        val done = postJson("/api/meural/account/challenge", """{"challengeId":"$retry","code":"123456"}""")
        assertEquals("connected", done.field("status"))
        assertNotNull(store.load())
    }

    @Test
    fun `a wrong password is unauthorised and stores nothing`() = testApplication {
        app()
        assertEquals(HttpStatusCode.Unauthorized, signIn("wrong").status)
        assertNull(store.load())
    }

    @Test
    fun `an expired access token is refreshed transparently`() = testApplication {
        app()
        signIn("secret")
        cloud.validAccessTokens.clear() // Meural now rejects access-1

        assertEquals(HttpStatusCode.OK, client.get("/api/devices").status)
        assertEquals("access-2", store.load()!!.accessToken)
    }

    @Test
    fun `a dead refresh token asks the user to sign in again`() = testApplication {
        app()
        signIn("secret")
        cloud.validAccessTokens.clear()
        cloud.issued = 99 // refresh-1 is no longer valid

        val response = client.get("/api/devices")
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertContains(response.bodyAsText(), "sign in again")
    }

    @Test
    fun `a NETGEAR block is reported as unavailable`() = testApplication {
        cloud.flow = Flow.WAF
        app()
        val response = signIn("secret")
        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        assertContains(response.bodyAsText(), "blocked")
    }

    @Test
    fun `disconnecting forgets the credentials`() = testApplication {
        app()
        signIn("secret")
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/meural/account").status)
        assertNull(store.load())
    }

    private suspend fun ApplicationTestBuilder.sendJson(method: String, path: String, body: String) = when (method) {
        "PUT" -> client.put(path) { contentType(ContentType.Application.Json); setBody(body) }
        "PATCH" -> client.patch(path) { contentType(ContentType.Application.Json); setBody(body) }
        else -> error(method)
    }

    @Test
    fun `rooms can be created, renamed, filled and deleted`() = testApplication {
        app()

        val created = postJson("/api/rooms", """{"name":"Dining room"}""")
        assertEquals(HttpStatusCode.Created, created.status)
        val id = created.field("id")!!

        assertEquals(HttpStatusCode.OK, sendJson("PATCH", "/api/rooms/$id", """{"name":"Dining"}""").status)
        assertEquals(HttpStatusCode.OK, sendJson("PUT", "/api/devices/2/room", """{"roomId":"$id"}""").status)
        assertContains(client.get("/api/rooms").bodyAsText(), """"name":"Dining","deviceIds":[2]""")

        assertEquals(HttpStatusCode.NoContent, client.delete("/api/rooms/$id").status)
        assertEquals("[]", client.get("/api/rooms").bodyAsText())
    }

    @Test
    fun `room mistakes are reported`() = testApplication {
        app()
        postJson("/api/rooms", """{"name":"Landing"}""")

        val duplicate = postJson("/api/rooms", """{"name":"landing"}""")
        assertEquals(HttpStatusCode.BadRequest, duplicate.status)
        assertContains(duplicate.bodyAsText(), "already a room")
        assertEquals(HttpStatusCode.NotFound, sendJson("PUT", "/api/devices/2/room", """{"roomId":"nope"}""").status)
        assertEquals(HttpStatusCode.BadRequest, sendJson("PUT", "/api/devices/abc/room", """{"roomId":null}""").status)
        assertEquals(HttpStatusCode.NotFound, client.delete("/api/rooms/nope").status)
    }

    @Test
    fun `swipes go to the canvas's local address`() = testApplication {
        app()
        signIn("secret")

        assertEquals(HttpStatusCode.NoContent, client.post("/api/devices/2/swipe/right").status)
        assertEquals(HttpStatusCode.NoContent, client.post("/api/devices/1/swipe/UP").status)

        assertEquals(
            listOf("10.0.0.2 /remote/control_command/set_key/right/", "10.0.0.1 /remote/control_command/set_key/up/"),
            canvasRequests,
        )
    }

    @Test
    fun `bad swipes are rejected without contacting a canvas`() = testApplication {
        app()
        signIn("secret")

        assertEquals(HttpStatusCode.BadRequest, client.post("/api/devices/2/swipe/sideways").status)
        assertEquals(HttpStatusCode.NotFound, client.post("/api/devices/99/swipe/left").status)
        assertEquals(emptyList(), canvasRequests)
    }
}
