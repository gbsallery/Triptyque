package uk.co.sallery.triptyque.meural

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.io.IOException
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
        assertEquals("Couldn't reach the canvas at 10.0.0.5 on the local network", error.message)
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
}
