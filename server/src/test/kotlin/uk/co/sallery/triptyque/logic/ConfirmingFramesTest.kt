package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import uk.co.sallery.triptyque.meural.MeuralException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ConfirmingFramesTest {
    private val sent = mutableListOf<Long>()
    private var showing: Long? = 1
    private var takesAfterSends = 1
    /** How long Meural takes to answer a send; the canvas changes at once regardless. */
    private var meuralMillis = 0L
    private var answered = 0
    private val frames = object : Frames {
        override suspend fun show(deviceId: Long, itemId: Long) {
            sent += itemId
            if (sent.size >= takesAfterSends) showing = itemId
            kotlinx.coroutines.delay(meuralMillis)
            answered++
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

    @Test
    fun `a canvas that changes before Meural answers counts as changed then`() = runTest {
        meuralMillis = 60_000
        confirming().show(7, 42)
        assertEquals(listOf(42L), sent)
        assertEquals(0, answered, "didn't wait for Meural")
        assertTrue(currentTime < 1_000, "done within a check or two, not after a minute")
    }

    @Test
    fun `a re-send of what's already showing waits for Meural, which keeps it up`() = runTest {
        showing = 42
        meuralMillis = 60_000
        confirming().show(7, 42)
        assertEquals(1, answered)
    }
}
