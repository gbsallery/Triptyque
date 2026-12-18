package uk.co.sallery.triptyque.meural

import kotlinx.coroutines.test.runTest
import uk.co.sallery.triptyque.meural.FakeMeural.Companion.device
import uk.co.sallery.triptyque.meural.FakeMeural.Companion.page
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MeuralClientTest {
    @Test
    fun `authenticate returns the token`() = runTest {
        assertEquals("tok123", FakeMeural().client().authenticate("me@example.com", "secret"))
    }

    @Test
    fun `authenticate with a wrong password is an auth failure`() = runTest {
        assertFailsWith<MeuralAuthException> { FakeMeural().client().authenticate("me@example.com", "wrong") }
    }

    @Test
    fun `devices follows pagination`() = runTest {
        val fake = FakeMeural(
            devicePages = listOf(
                page(isLast = false, device(1, "A"), device(2, "B")),
                page(isLast = true, device(3, "C"), device(4, "D")),
            ),
        )

        val devices = fake.client().devices("tok123")

        assertEquals(listOf("A", "B", "C", "D"), devices.map { it.alias })
        assertEquals("https://img.test/3.jpeg", devices[2].currentImage)
        assertEquals(2, fake.requests.count { it.startsWith("GET /v0/user/devices") })
    }

    @Test
    fun `devices with a bad token is an auth failure`() = runTest {
        assertFailsWith<MeuralAuthException> { FakeMeural().client().devices("stale") }
    }
}
