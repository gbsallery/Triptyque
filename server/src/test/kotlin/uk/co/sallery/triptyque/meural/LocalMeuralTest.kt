package uk.co.sallery.triptyque.meural

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import io.ktor.client.engine.mock.toByteArray
import kotlinx.coroutines.test.runTest
import io.ktor.client.network.sockets.ConnectTimeoutException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LocalMeuralTest {
    @Test
    fun `swipes are sent once, on a fresh connection, to the set_key endpoint`() = runTest {
        val seen = mutableListOf<String>()
        val engine = MockEngine { request ->
            seen += "${request.url} close=${request.headers["Connection"]}"
            respond("""{"status":"pass","response":"ok"}""")
        }

        LocalMeural(engine).swipe("10.0.0.5", Swipe.LEFT)

        assertEquals(listOf("http://10.0.0.5/remote/control_command/set_key/left/ close=close"), seen)
    }

    @Test
    fun `a canvas is put to sleep, woken and asked whether it's asleep`() = runTest {
        val seen = mutableListOf<String>()
        val engine = MockEngine { request ->
            seen += request.url.encodedPath
            respond("""{"status":"pass","response":true}""")
        }
        val local = LocalMeural(engine)

        local.setAsleep("10.0.0.5", true)
        local.setAsleep("10.0.0.5", false)
        assertEquals(true, local.asleep("10.0.0.5"))

        assertEquals(listOf("suspend", "resume").map { "/remote/control_command/$it/" } + "/remote/control_check/sleep/", seen)
    }

    @Test
    fun `a failed status is an error`() = runTest {
        val engine = MockEngine { respond("""{"status":"fail","response":"nope"}""") }
        assertFailsWith<LocalMeuralException> { LocalMeural(engine).swipe("10.0.0.5", Swipe.UP) }
    }

    @Test
    fun `an HTTP error is an error`() = runTest {
        val engine = MockEngine { respondError(HttpStatusCode.InternalServerError) }
        assertFailsWith<LocalMeuralException> { LocalMeural(engine).swipe("10.0.0.5", Swipe.UP) }
    }

    @Test
    fun `an unreachable canvas is an error`() = runTest {
        val engine = MockEngine { throw IOException("connection refused") }
        val error = assertFailsWith<LocalMeuralException> { LocalMeural(engine).swipe("10.0.0.5", Swipe.DOWN) }
        assertEquals("Couldn't reach the canvas at 10.0.0.5 on the local network (the connection dropped)", error.message)
        assertEquals(Failure.DROPPED, error.failure)
    }

    @Test
    fun `a swipe is retried when no connection could be made, since nothing reached the canvas`() = runTest {
        var calls = 0
        val engine = MockEngine {
            calls++
            if (calls < 3) throw ConnectTimeoutException("Connect timeout has expired")
            respond("""{"status":"pass","response":"ok"}""")
        }

        LocalMeural(engine).swipe("10.0.0.5", Swipe.RIGHT)

        assertEquals(3, calls)
    }

    @Test
    fun `a swipe is given up after three failed connection attempts`() = runTest {
        var calls = 0
        val engine = MockEngine {
            calls++
            throw ConnectTimeoutException("Connect timeout has expired")
        }

        val error = assertFailsWith<LocalMeuralException> { LocalMeural(engine).swipe("10.0.0.5", Swipe.RIGHT) }

        assertEquals(3, calls)
        assertEquals(Failure.CONNECT_TIMEOUT, error.failure)
    }

    @Test
    fun `a swipe that may have been sent is never repeated`() = runTest {
        for (thrown in listOf(SocketTimeoutException("read timed out"), IOException("connection reset"))) {
            var calls = 0
            val engine = MockEngine {
                calls++
                throw thrown
            }
            assertFailsWith<LocalMeuralException> { LocalMeural(engine).swipe("10.0.0.5", Swipe.UP) }
            assertEquals(1, calls, "after ${thrown::class.simpleName}")
        }
    }

    @Test
    fun `failures are told apart`() = runTest {
        val cases = mapOf(
            NoRouteToHostException("No route to host") to Failure.NO_ROUTE,
            ConnectException("Connection refused") to Failure.REFUSED,
            SocketTimeoutException("Read timed out") to Failure.READ_TIMEOUT,
        )
        for ((thrown, expected) in cases) {
            val engine = MockEngine { throw thrown }
            val error = assertFailsWith<LocalMeuralException> { LocalMeural(engine).galleryStatus("10.0.0.5") }
            assertEquals(expected, error.failure, "for ${thrown::class.simpleName}")
        }
    }

    @Test
    fun `system info reports the Wi-Fi link without the hotspot password`() = runTest {
        val engine = MockEngine {
            respond(
                """{"status":"pass","response":{"version":"2.3.3_2.0.13","wifi_status":{"state":"wifi","name":"Home",""" +
                    """"ip":"10.0.0.5","signal":"-71","freq":"2437","bit":"65.0","softap":{"password":"secret"}}}}""",
            )
        }

        val (system, _) = LocalMeural(engine).system("10.0.0.5")

        assertEquals(CanvasSystem("Home", -71, 2437, 65.0, "2.3.3_2.0.13"), system)
    }

    @Test
    fun `gallery status is read and retried once on a dropped connection`() = runTest {
        var calls = 0
        val engine = MockEngine {
            calls++
            if (calls == 1) throw IOException("connection reset")
            respond("""{"status":"pass","response":{"current_gallery":"79421","current_item":"10863","current_gallery_name":"Louvre"}}""")
        }

        val status = LocalMeural(engine).galleryStatus("10.0.0.5")

        assertEquals(GalleryStatus(10863, 79421, "Louvre"), status)
        assertEquals(2, calls)
    }

    @Test
    fun `wifi networks are read as saved, connected and in range`() = runTest {
        val engine = MockEngine {
            respond(
                """{"status":"pass","response":[""" +
                    """{"index":3,"name":"Home","register":true,"connect":true,"delete":true,"security":1,"status":true,"signal":"92"},""" +
                    """{"index":1,"name":"Neighbour","register":false,"connect":true,"delete":false,"security":1,"status":false,"signal":"40"},""" +
                    """{"index":2,"name":"","register":false,"status":false,"signal":"10"}]}""",
            )
        }

        val networks = LocalMeural(engine).wifiNetworks("10.0.0.5")

        assertEquals(
            listOf(WifiNetwork("Home", saved = true, connected = true, 92), WifiNetwork("Neighbour", saved = false, connected = false, 40)),
            networks,
        )
    }

    @Test
    fun `forgetting a network posts its name as the canvas's own page does, once`() = runTest {
        val seen = mutableListOf<String>()
        val engine = MockEngine { request ->
            val body = String(request.body.toByteArray())
            seen += "${request.method.value} ${request.url} ${Regex("name=\"?parameter\"?").containsMatchIn(body)} ${body.contains("Old Wifi")}"
            respond("""{"status":"pass","response":"ok"}""")
        }

        LocalMeural(engine).forgetNetwork("10.0.0.5", "Old Wifi")

        assertEquals(listOf("POST http://10.0.0.5/remote/control_command_post/delete_wifi_connection/ true true"), seen)
    }

    @Test
    fun `a refused forget is an error`() = runTest {
        val engine = MockEngine { respond("""{"status":"fail","response":"no"}""") }
        assertFailsWith<LocalMeuralException> { LocalMeural(engine).forgetNetwork("10.0.0.5", "Old") }
    }
}
