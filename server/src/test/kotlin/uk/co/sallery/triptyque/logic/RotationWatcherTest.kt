package uk.co.sallery.triptyque.logic

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import uk.co.sallery.triptyque.dao.CredentialStore
import uk.co.sallery.triptyque.meural.FakeCloud
import uk.co.sallery.triptyque.meural.LocalMeural
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals

class RotationWatcherTest {
    private val cloud = FakeCloud()
    private val devices = Devices(cloud.meural(), cloud.netgear(), CredentialStore(createTempDirectory("triptyque-rotation")), cloud.clock)

    /** What each canvas's accelerometer says, by IP; a missing entry is a canvas that doesn't answer. */
    private val sensors = mutableMapOf("10.0.0.1" to "landscape", "10.0.0.2" to "portrait")
    private val canvases = MockEngine { request ->
        val sensor = sensors[request.url.host] ?: return@MockEngine respond("", HttpStatusCode.ServiceUnavailable)
        respond(
            """{"status":"pass","response":{"gsensor":"$sensor","orientation":"$sensor","version":"2.3.2"}}""",
            HttpStatusCode.OK,
            headersOf(HttpHeaders.ContentType, "application/json"),
        )
    }

    @Test
    fun `a turn is reported once, and the first reading is not a turn`() = runTest {
        devices.connect(cloud.email, cloud.password)
        val turns = mutableListOf<Pair<Long, String>>()
        val watcher = RotationWatcher(
            devices,
            LocalMeural(canvases, connectRetryDelaysMillis = emptyList()),
            onTurn = { id, orientation -> turns += id to orientation },
            clock = cloud.clock,
        )

        watcher.check()
        assertEquals(emptyList(), turns)
        assertEquals(mapOf(1L to "landscape", 2L to "portrait"), watcher.orientations())

        sensors["10.0.0.1"] = "portrait"
        watcher.check()
        watcher.check()

        assertEquals(listOf(1L to "portrait"), turns)
        assertEquals("portrait", devices.list().single { it.id == 1L }.orientation, "the device list shows the turn")
    }

    @Test
    fun `a canvas that stops answering isn't taken to have turned`() = runTest {
        devices.connect(cloud.email, cloud.password)
        val turns = mutableListOf<Pair<Long, String>>()
        val watcher = RotationWatcher(
            devices,
            LocalMeural(canvases, connectRetryDelaysMillis = emptyList()),
            onTurn = { id, orientation -> turns += id to orientation },
            clock = cloud.clock,
        )
        watcher.check()

        sensors.remove("10.0.0.2")
        watcher.check()
        sensors["10.0.0.2"] = "portrait"
        watcher.check()

        assertEquals(emptyList(), turns)
    }
}
