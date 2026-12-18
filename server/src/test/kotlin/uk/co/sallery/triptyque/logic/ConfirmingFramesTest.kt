package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import uk.co.sallery.triptyque.meural.MeuralException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ConfirmingFramesTest {
    private val sent = mutableListOf<Long>()
    private var showing: Long? = 1
    private var takesAfterSends = 1
    private val frames = object : Frames {
        override suspend fun show(deviceId: Long, itemId: Long) {
            sent += itemId
            if (sent.size >= takesAfterSends) showing = itemId
        }
        override suspend fun settings(deviceId: Long) = JsonObject(emptyMap())
        override suspend fun update(deviceId: Long, settings: JsonObject) {}
    }

    private fun confirming(current: suspend (Long) -> Long? = { showing }) = ConfirmingFrames(frames, current, waitMillis = 20, checkEveryMillis = 5)

    @Test
    fun `a canvas that changes is sent the item once`() = runTest {
        confirming().show(7, 42)
        assertEquals(listOf(42L), sent)
    }

    @Test
    fun `a canvas that ignores the first send is sent it again`() = runTest {
        takesAfterSends = 2
        confirming().show(7, 42)
        assertEquals(listOf(42L, 42L), sent)
    }

    @Test
    fun `a canvas that never changes fails the send, after two tries`() = runTest {
        takesAfterSends = 99
        assertFailsWith<MeuralException> { confirming().show(7, 42) }
        assertEquals(listOf(42L, 42L), sent)
    }

    @Test
    fun `a canvas that can't be asked is taken at Meural's word`() = runTest {
        takesAfterSends = 99
        confirming { error("unreachable") }.show(7, 42)
        assertEquals(listOf(42L), sent)
    }
}
