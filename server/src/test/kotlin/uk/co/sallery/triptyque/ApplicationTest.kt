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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import uk.co.sallery.triptyque.dao.CredentialStore
import uk.co.sallery.triptyque.dao.DiscoverStore
import uk.co.sallery.triptyque.dao.LibraryStore
import uk.co.sallery.triptyque.dao.CurationStore
import uk.co.sallery.triptyque.dao.PhotoprismStore
import uk.co.sallery.triptyque.dao.RoomStore
import uk.co.sallery.triptyque.dao.ScheduleStore
import uk.co.sallery.triptyque.dao.ThumbnailStore
import uk.co.sallery.triptyque.logic.Control
import uk.co.sallery.triptyque.logic.Devices
import uk.co.sallery.triptyque.logic.Discover
import uk.co.sallery.triptyque.logic.Library
import uk.co.sallery.triptyque.logic.Curation
import uk.co.sallery.triptyque.logic.CurationSources
import uk.co.sallery.triptyque.logic.MeuralFrames
import uk.co.sallery.triptyque.logic.PhotoprismUploads
import uk.co.sallery.triptyque.logic.Photoprism
import uk.co.sallery.triptyque.photoprism.FakePhotoprism
import uk.co.sallery.triptyque.photoprism.PhotoprismClient
import uk.co.sallery.triptyque.logic.Scheduler
import uk.co.sallery.triptyque.logic.ReachabilityMonitor
import uk.co.sallery.triptyque.logic.ThumbnailMaker
import uk.co.sallery.triptyque.logic.NowShowingService
import uk.co.sallery.triptyque.logic.Rooms
import uk.co.sallery.triptyque.logic.Sleep
import uk.co.sallery.triptyque.logic.SleepingCanvas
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
import kotlin.test.assertTrue

class ApplicationTest {
    private val dataDir = createTempDirectory("triptyque-app-test")
    private val store = CredentialStore(dataDir)
    private val cloud = FakeCloud()

    /** Local-network requests the canvases received, as "ip path". */
    private val canvasRequests = mutableListOf<String>()
    private val canvases = MockEngine { request ->
        canvasRequests += "${request.url.host} ${request.url.encodedPath}"
        when {
            // Canvas 2 is asleep on the local network; canvas 1 says it is showing item 555.
            request.url.host == "10.0.0.2" -> throw java.io.IOException("timed out")
            request.url.encodedPath.endsWith("get_gallery_status_json/") -> respond(
                """{"status":"pass","response":{"current_gallery":"7","current_item":"555","current_gallery_name":"Impressionists"}}""",
            )
            request.url.encodedPath.endsWith("get_wifi_connections_json/") -> respond(
                """{"status":"pass","response":[""" +
                    """{"name":"Neighbour","register":false,"status":false,"signal":"60"},""" +
                    """{"name":"Old","register":true,"status":false,"signal":"20"},""" +
                    """{"name":"Home","register":true,"status":true,"signal":"90"}]}""",
            )
            request.url.encodedPath.endsWith("get_galleries_json/") -> respond(
                """{"status":"pass","response":[{"id":5,"name":"Recents","type":"images"},""" +
                    """{"id":"1","name":"meural1","type":"external"}]}""",
            )
            request.url.encodedPath.endsWith("get_frame_items_by_gallery_json/1/") -> respond(
                """{"status":"pass","response":[""" +
                    """{"author":"External","title":"Lake district rain.mp4","src":"","type":"video","id":2,"key":1,"external_id":"1"},""" +
                    """{"author":"External","title":"Silbury Hill.mp4","src":"","type":"video","id":2,"key":2,"external_id":"2"}]}""",
            )
            request.url.encodedPath.endsWith("delete_wifi_connection/") -> respond("""{"status":"pass","response":"ok"}""")
            request.url.encodedPath.endsWith("control_check/system/") -> respond(
                """{"status":"pass","response":{"version":"2.3.3","wifi_status":{"name":"Home","signal":"-48","freq":"5220","bit":"433.3"}}}""",
            )
            else -> respond("""{"status":"pass","response":"ok"}""")
        }
    }

    private var reachability: ReachabilityMonitor? = null

    private fun ApplicationTestBuilder.app(webDir: java.nio.file.Path? = null) = application {
        val devices = Devices(cloud.meural(), cloud.netgear(), store, cloud.clock)
        val rooms = Rooms(RoomStore(dataDir))
        triptyque(
            allowedHosts = emptyList(),
            devices = devices,
            rooms = rooms,
            control = Control(devices, LocalMeural(canvases)),
            nowShowing = NowShowingService(devices, LocalMeural(canvases), cloud.clock),
            library = Library(devices, LibraryStore(dataDir), ThumbnailStore(dataDir), ThumbnailMaker(canvases), this, cloud.clock),
            discover = Discover(
                devices,
                DiscoverStore(dataDir),
                ThumbnailStore(dataDir, "covers"),
                ThumbnailStore(dataDir),
                ThumbnailMaker(canvases),
                this,
                cloud.clock,
            ),
            curation = Curation(
                CurationStore(dataDir),
                CurationSources({ emptyList() }, { emptyList() }, { error("unused") }, { emptyList() }),
            ),
            photoprism = Photoprism(PhotoprismStore(dataDir), PhotoprismClient(FakePhotoprism().engine)),
            scheduler = Scheduler(rooms, MeuralFrames(devices), { emptyList() }, ScheduleStore(dataDir), cloud.clock),
            reachability = ReachabilityMonitor(devices, LocalMeural(canvases, connectRetryDelaysMillis = emptyList()), cloud.clock)
                .also { reachability = it },
            uploads = PhotoprismUploads(
                dataDir,
                Photoprism(PhotoprismStore(dataDir), PhotoprismClient(FakePhotoprism().engine)),
                devices,
                cloud.clock,
            ),
            sleep = Sleep(
                rooms,
                object : SleepingCanvas {
                    override suspend fun asleep(deviceId: Long) = false
                    override suspend fun setAsleep(deviceId: Long, asleep: Boolean) {}
                },
            ),
            webDir = webDir,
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
        assertContains(client.get("/api/devices").bodyAsText(), "\"backgroundColor\":\"grey\"")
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
    fun `a room's canvases can be arranged`() = testApplication {
        app()
        val id = postJson("/api/rooms", """{"name":"Dining"}""").field("id")!!
        sendJson("PUT", "/api/devices/1/room", """{"roomId":"$id"}""")
        sendJson("PUT", "/api/devices/2/room", """{"roomId":"$id"}""")

        val arranged = sendJson("PUT", "/api/rooms/$id/order", """{"deviceIds":[2,1]}""")

        assertEquals(HttpStatusCode.OK, arranged.status)
        assertContains(client.get("/api/rooms").bodyAsText(), """"deviceIds":[2,1],"ordered":true""")
        assertEquals(HttpStatusCode.BadRequest, sendJson("PUT", "/api/rooms/$id/order", """{"deviceIds":[2]}""").status)
        assertEquals(HttpStatusCode.NotFound, sendJson("PUT", "/api/rooms/nope/order", """{"deviceIds":[]}""").status)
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
    fun `a room can be put to sleep and woken`() = testApplication {
        app()
        val created = Json.parseToJsonElement(postJson("/api/rooms", """{"name":"Hall"}""").bodyAsText()).jsonObject
        val id = created["id"]!!.jsonPrimitive.content
        suspend fun asleep() =
            Json.parseToJsonElement(client.get("/api/rooms").bodyAsText()).jsonArray.single().jsonObject["asleep"]!!.jsonPrimitive.content

        assertEquals("false", asleep())
        assertEquals(HttpStatusCode.OK, sendJson("PUT", "/api/rooms/$id/sleep", """{"asleep":true}""").status)
        assertEquals("true", asleep())
        assertEquals(HttpStatusCode.OK, sendJson("PUT", "/api/rooms/$id/sleep", """{"asleep":false}""").status)
        assertEquals("false", asleep())
        assertEquals(HttpStatusCode.NotFound, sendJson("PUT", "/api/rooms/nope/sleep", """{"asleep":true}""").status)
    }

    @Test
    fun `swipes go to the canvas's local address`() = testApplication {
        app()
        signIn("secret")

        assertEquals(HttpStatusCode.NoContent, client.post("/api/devices/1/swipe/right").status)
        assertEquals(HttpStatusCode.NoContent, client.post("/api/devices/1/swipe/UP").status)

        assertEquals(
            listOf("10.0.0.1 /remote/control_command/set_key/right/", "10.0.0.1 /remote/control_command/set_key/up/"),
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

    @Test
    fun `an unreachable canvas makes a swipe fail clearly`() = testApplication {
        app()
        signIn("secret")

        val response = client.post("/api/devices/2/swipe/left")

        assertEquals(HttpStatusCode.GatewayTimeout, response.status)
        assertContains(response.bodyAsText(), "Right: Couldn't reach the canvas at 10.0.0.2")
    }

    @Test
    fun `now showing asks the canvas first and returns the artwork's text`() = testApplication {
        app()
        signIn("secret")

        val response = client.get("/api/devices/1/now-showing")

        assertEquals(HttpStatusCode.OK, response.status)
        val body = Json.parseToJsonElement(response.bodyAsText()).jsonObject
        assertEquals("frame", body["source"]!!.jsonPrimitive.content)
        assertEquals("Impressionists", body["galleryName"]!!.jsonPrimitive.content)
        val artwork = body["artwork"]!!.jsonObject
        assertEquals("Item 555", artwork["title"]!!.jsonPrimitive.content)
        assertEquals("Edgar Degas", artwork["artist"]!!.jsonPrimitive.content)
        assertEquals("About [Degas](https://my.meural.com/artists/98).", artwork["description"]!!.jsonPrimitive.content)
        assertNull(artwork["dimensions"]!!.jsonPrimitive.contentOrNull, "\"None\" is treated as missing")
    }

    @Test
    fun `now showing falls back to Meural's last report when the canvas doesn't answer`() = testApplication {
        app()
        signIn("secret")

        val body = Json.parseToJsonElement(client.get("/api/devices/2/now-showing").bodyAsText()).jsonObject

        assertEquals("cloud", body["source"]!!.jsonPrimitive.content)
        assertEquals("Item 200", body["artwork"]!!.jsonObject["title"]!!.jsonPrimitive.content)
    }

    @Test
    fun `artwork details are cached`() = testApplication {
        app()
        signIn("secret")

        client.get("/api/devices/1/now-showing")
        client.get("/api/devices/1/now-showing")

        assertEquals(listOf(555L), cloud.itemLookups)
    }

    @Test
    fun `the library is served with refresh progress, then complete`() = testApplication {
        app()
        signIn("secret")

        val first = Json.parseToJsonElement(client.get("/api/library").bodyAsText()).jsonObject
        assertContains(listOf("refreshing", "ready"), first["status"]!!.jsonPrimitive.content)

        var body = first
        repeat(50) {
            if (body["status"]!!.jsonPrimitive.content == "ready") return@repeat
            Thread.sleep(50)
            body = Json.parseToJsonElement(client.get("/api/library").bodyAsText()).jsonObject
        }
        assertEquals("ready", body["status"]!!.jsonPrimitive.content)
        assertContains(body["items"].toString(), "\"title\":\"The Dance Lesson\"")
        assertEquals(HttpStatusCode.Accepted, client.post("/api/library/refresh").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/library/thumbs/abc").status)
    }

    @Test
    fun `diagnostics report each canvas's reachability and Wi-Fi`() = testApplication {
        app()
        signIn("secret")
        startApplication()

        reachability!!.checkAll()
        val body = Json.parseToJsonElement(client.get("/api/diagnostics").bodyAsText()).jsonObject
        val canvases = body["canvases"]!!.jsonArray.map { it.jsonObject }

        val reachable = canvases.first { it["localIp"]!!.jsonPrimitive.content == "10.0.0.1" }
        assertEquals("true", reachable["recent"]!!.jsonArray.single().jsonObject["ok"]!!.jsonPrimitive.content)
        assertEquals("excellent", reachable["wifi"]!!.jsonObject["quality"]!!.jsonPrimitive.content)
        assertEquals("5 GHz", reachable["wifi"]!!.jsonObject["band"]!!.jsonPrimitive.content)

        val asleep = canvases.first { it["localIp"]!!.jsonPrimitive.content == "10.0.0.2" }
        assertEquals("DROPPED", asleep["recent"]!!.jsonArray.single().jsonObject["failure"]!!.jsonPrimitive.content)
    }

    @Test
    fun `a canvas's networks are listed, and only a saved one not in use can be forgotten`() = testApplication {
        app()
        signIn("secret")

        val listed = Json.parseToJsonElement(client.get("/api/devices/1/networks").bodyAsText()).jsonArray.map { it.jsonObject }
        assertEquals(listOf("Home", "Old", "Neighbour"), listed.map { it["name"]!!.jsonPrimitive.content })
        assertEquals(listOf("false", "true", "false"), listed.map { it["canForget"]!!.jsonPrimitive.content })

        val inUse = postJson("/api/devices/1/networks/forget", """{"name":"Home"}""")
        assertEquals(HttpStatusCode.Conflict, inUse.status)
        assertContains(inUse.bodyAsText(), "take the canvas offline")
        assertEquals(HttpStatusCode.Conflict, postJson("/api/devices/1/networks/forget", """{"name":"Neighbour"}""").status)
        assertEquals(0, canvasRequests.count { it.endsWith("delete_wifi_connection/") }, "nothing sent when refused")

        assertEquals(HttpStatusCode.OK, postJson("/api/devices/1/networks/forget", """{"name":"Old"}""").status)
        assertEquals(listOf("10.0.0.1 /remote/control_command_post/delete_wifi_connection/"), canvasRequests.filter { it.endsWith("delete_wifi_connection/") })
    }

    @Test
    fun `discover serves the catalogue and a playlist`() = testApplication {
        app()
        signIn("secret")

        var body = Json.parseToJsonElement(client.get("/api/discover").bodyAsText()).jsonObject
        repeat(50) {
            if (body["status"]!!.jsonPrimitive.content == "ready") return@repeat
            Thread.sleep(50)
            body = Json.parseToJsonElement(client.get("/api/discover").bodyAsText()).jsonObject
        }
        assertEquals("ready", body["status"]!!.jsonPrimitive.content)
        assertContains(body["catalogue"].toString(), "Louvre Picks")

        val playlist = client.get("/api/discover/playlists/301")
        assertEquals(HttpStatusCode.OK, playlist.status)
        assertContains(playlist.bodyAsText(), "Nighthawks")
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/discover/playlists/abc").status)
    }

    @Test
    fun `a room's schedule can be read and saved, and bad ones are refused`() = testApplication {
        app()
        signIn("secret")
        val room = Json.parseToJsonElement(postJson("/api/rooms", """{"name":"Hall"}""").bodyAsText()).jsonObject["id"]!!.jsonPrimitive.content

        val empty = client.get("/api/schedules").bodyAsText()
        assertContains(empty, "\"roomId\":\"$room\"")
        assertContains(empty, "\"enabled\":false")

        val saved = sendJson(
            "PUT",
            "/api/schedules/$room",
            """{"collections":["Sea"],"order":"in-order","mode":"oldest","intervalMinutes":10,"enabled":false}""",
        )
        assertEquals(HttpStatusCode.OK, saved.status)
        assertContains(client.get("/api/schedules/$room").bodyAsText(), "\"mode\":\"oldest\"")

        val bad = sendJson("PUT", "/api/schedules/$room", """{"collections":[],"order":"random","mode":"all","intervalMinutes":5,"enabled":true}""")
        assertEquals(HttpStatusCode.BadRequest, bad.status)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/schedules/nope").status)
        assertEquals("[]", client.get("/api/schedules/plays").bodyAsText())
    }

    @Test
    fun `photoprism can be connected and browsed, and never gives the password back`() = testApplication {
        app()

        assertEquals(HttpStatusCode.Conflict, client.get("/api/photoprism/collections").status)
        assertEquals(HttpStatusCode.Unauthorized, sendJson("PUT", "/api/photoprism", """{"url":"photos.test","appPassword":"nope"}""").status)

        val connected = sendJson("PUT", "/api/photoprism", """{"url":"http://photos.test","appPassword":"app-pass"}""")
        assertEquals(HttpStatusCode.OK, connected.status)
        assertEquals("""{"connected":true,"url":"http://photos.test"}""", connected.bodyAsText())
        assertFalse(client.get("/api/photoprism").bodyAsText().contains("app-pass"))

        assertContains(client.get("/api/photoprism/collections").bodyAsText(), "Yorkshire")
        assertContains(client.get("/api/photoprism/albums/aaaaaaaa01").bodyAsText(), "Photo 3")
        assertEquals(HttpStatusCode.OK, client.get("/api/photoprism/previews/feed0001").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/photoprism/previews/feed0099").status)
    }

    @Test
    fun `sd card videos are listed per canvas, and a canvas can be set playing its card`() = testApplication {
        app()
        signIn("secret")

        val cards = client.get("/api/sd-cards").bodyAsText()
        assertContains(cards, "Silbury Hill.mp4")
        assertContains(cards, "\"playing\":false")

        assertEquals(HttpStatusCode.NoContent, client.post("/api/devices/1/sd-card/play").status)
        assertTrue(canvasRequests.any { it.endsWith("/remote/control_command/change_gallery/1") })
        assertEquals(HttpStatusCode.NotFound, client.post("/api/devices/999/sd-card/play").status)
    }

    @Test
    fun `collections can be made, given sources and items left out`() = testApplication {
        app()

        val created = postJson("/api/curation", """{"name":"Favourites"}""")
        assertEquals(HttpStatusCode.Created, created.status)
        val id = Json.parseToJsonElement(created.bodyAsText()).jsonObject["id"]!!.jsonPrimitive.content

        assertEquals(HttpStatusCode.BadRequest, postJson("/api/curation", """{"name":"favourites"}""").status)
        assertContains(
            postJson("/api/curation/$id/sources", """{"kind":"photoprism-album","ref":"abcdefgh01","title":"Barbados"}""").bodyAsText(),
            "Barbados",
        )
        assertContains(postJson("/api/curation/$id/exclusions", """{"key":"meural:5","excluded":true}""").bodyAsText(), "meural:5")
        assertContains(client.get("/api/curation").bodyAsText(), "Favourites")
        assertEquals(HttpStatusCode.OK, client.get("/api/curation/$id").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/curation/nope").status)
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/curation/$id").status)

        val album = """{"kind":"photoprism-album","ref":"abcdefgh02","title":"Morocco"}"""
        val ticked = postJson("/api/curation/curated", album)
        assertEquals(HttpStatusCode.OK, ticked.status)
        assertContains(ticked.bodyAsText(), "\"name\":\"Morocco\"")
        assertContains(client.get("/api/curation").bodyAsText(), "Morocco")
        assertEquals(HttpStatusCode.NoContent, postJson("/api/curation/curated/remove", album).status)
        assertTrue("Morocco" !in client.get("/api/curation").bodyAsText())
    }

    @Test
    fun `the web pages are served, with index html for the pages' own routes, but unknown API paths are 404s`() = testApplication {
        val web = kotlin.io.path.createTempDirectory("triptyque-web")
        web.resolve("index.html").toFile().writeText("<html>Triptyque</html>")
        web.resolve("_app").toFile().mkdirs()
        web.resolve("_app/app.js").toFile().writeText("console.log(1)")
        app(webDir = web)

        assertContains(client.get("/").bodyAsText(), "Triptyque")
        assertContains(client.get("/curation/some-id").bodyAsText(), "Triptyque")
        assertEquals("console.log(1)", client.get("/_app/app.js").bodyAsText())
        assertEquals(HttpStatusCode.NotFound, client.get("/api/nonsense").status)
        assertContains(client.get("/api/status").bodyAsText(), "ok")
    }
}
