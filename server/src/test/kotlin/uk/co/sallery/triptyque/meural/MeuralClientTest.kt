package uk.co.sallery.triptyque.meural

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
