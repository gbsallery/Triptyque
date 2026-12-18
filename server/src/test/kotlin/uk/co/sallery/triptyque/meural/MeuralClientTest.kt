package uk.co.sallery.triptyque.meural

import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import kotlinx.coroutines.test.runTest
import uk.co.sallery.triptyque.meural.FakeCloud.Companion.device
import uk.co.sallery.triptyque.meural.FakeCloud.Companion.page
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MeuralClientTest {
    @Test
    fun `devices follows pagination`() = runTest {
        val cloud = FakeCloud(
            devicePages = listOf(
                page(isLast = false, device(1, "A"), device(2, "B")),
                page(isLast = true, device(3, "C"), device(4, "D")),
            ),
        )
        cloud.validAccessTokens += "tok"

        val devices = cloud.meural().devices("tok")

        assertEquals(listOf("A", "B", "C", "D"), devices.map { it.alias })
        assertEquals("https://img.test/3.jpeg", devices[2].currentImage)
        assertEquals("walnut", devices[2].frameModel?.color)
        assertEquals("grey", devices[2].backgroundColor)
        assertEquals(300L, devices[2].frameStatus?.currentItem)
        assertEquals(2, cloud.log.count { it == "meural.test /v1/user/devices" })
    }

    @Test
    fun `devices with a bad token is an auth failure`() = runTest {
        assertFailsWith<MeuralAuthException> { FakeCloud().meural().devices("stale") }
    }
}

class MeuralCanvasCommandsTest {
    private val requests = mutableListOf<String>()
    private val client = MeuralClient(
        MeuralConfig("https://meural.test/v1", "https://cognito.test", "https://accounts.test"),
        io.ktor.client.engine.mock.MockEngine { request ->
            requests += "${request.method.value} ${request.url.encodedPath} ${request.headers["Authorization"]} " +
                String(request.body.toByteArray())
            respond(
                if (request.url.encodedPath.endsWith("/99")) "{}" else """{"data":{}}""",
                when {
                    request.url.encodedPath.endsWith("/99") -> io.ktor.http.HttpStatusCode.BadRequest
                    request.url.encodedPath.endsWith("/504") -> io.ktor.http.HttpStatusCode.GatewayTimeout
                    else -> io.ktor.http.HttpStatusCode.OK
                },
                io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
            )
        },
    )

    @Test
    fun `showing an item posts it to the canvas`() = runTest {
        client.showItem("tok", 7, 42)

        assertEquals(listOf("POST /v1/devices/7/items/42 Token tok "), requests)
    }

    @Test
    fun `changing settings sends only those settings`() = runTest {
        client.updateDevice(
            "tok",
            7,
            kotlinx.serialization.json.buildJsonObject { put("previewDuration", kotlinx.serialization.json.JsonPrimitive(3600)) },
        )

        assertEquals(listOf("PUT /v1/devices/7 Token tok {\"previewDuration\":3600}"), requests)
    }

    @Test
    fun `a refused change is an error`() = runTest {
        assertFailsWith<MeuralException> { client.updateDevice("tok", 99, kotlinx.serialization.json.JsonObject(emptyMap())) }
    }

    @Test
    fun `showing an item counts as done when Meural's gateway gives up waiting for the canvas`() = runTest {
        client.showItem("tok", 7, 504)

        assertFailsWith<MeuralException> { client.showItem("tok", 7, 99) }
    }
}
