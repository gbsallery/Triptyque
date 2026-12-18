package uk.co.sallery.triptyque.logic

import uk.co.sallery.triptyque.models.Probe
import uk.co.sallery.triptyque.models.WifiLink
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class DiagnosisTest {
    private fun probes(vararg ok: Boolean, failure: String = "CONNECT_TIMEOUT") =
        ok.mapIndexed { i, o -> Probe(1000L - i * 60, o, if (o) 40 else null, if (o) null else failure) }

    private fun wifi(dbm: Int, mhz: Int = 5220) = WifiLink("Home", dbm, signalQuality(dbm), band(mhz), 433.3, 1000)

    private val hour = 3600L

    @Test
    fun `no data yet`() {
        assertEquals("unknown", diagnose(emptyList(), null, null, "10.0.0.5").cause)
    }

    @Test
    fun `reliable with a good signal`() {
        assertEquals("ok", diagnose(probes(true, true, true), wifi(-50), 600, "10.0.0.5").cause)
    }

    @Test
    fun `reliable, but with a poor signal`() {
        val verdict = diagnose(probes(true, true, true), wifi(-80), 600, "10.0.0.5")
        assertEquals("wifi", verdict.cause)
        assertContains(verdict.summary, "-80 dBm")
    }

    @Test
    fun `reliable locally but long unheard by Meural`() {
        val verdict = diagnose(probes(true, true, true), wifi(-50), 30 * hour, "10.0.0.5")
        assertEquals("cloud", verdict.cause)
        assertContains(verdict.summary, "Local control is unaffected")
    }

    @Test
    fun `intermittent with a weak signal blames the Wi-Fi`() {
        val verdict = diagnose(probes(true, false, true, false), wifi(-72, 2437), 600, "10.0.0.5")
        assertEquals("wifi", verdict.cause)
        assertContains(verdict.summary, "50% of checks")
        assertContains(verdict.summary, "2.4 GHz")
    }

    @Test
    fun `intermittent with a strong signal blames the canvas`() {
        val verdict = diagnose(probes(true, false, true, false), wifi(-45), 600, "10.0.0.5")
        assertEquals("device", verdict.cause)
        assertContains(verdict.summary, "despite an excellent Wi-Fi signal")
    }

    @Test
    fun `unreachable here but recently heard by Meural is a network problem`() {
        val verdict = diagnose(probes(false, false, false), null, 26 * 60, "10.0.0.5")
        assertEquals("network", verdict.cause)
        assertContains(verdict.summary, "26 minutes ago")
        assertContains(verdict.summary, "10.0.0.5")
    }

    @Test
    fun `refused everywhere means someone else has the address`() {
        val verdict = diagnose(probes(false, false, false, failure = "REFUSED"), null, 26 * 60, "10.0.0.5")
        assertEquals("network", verdict.cause)
        assertContains(verdict.summary, "new address")
    }

    @Test
    fun `unreachable everywhere means the canvas is off the network`() {
        val verdict = diagnose(probes(false, false, false), wifi(-50), 5 * hour, "10.0.0.5")
        assertEquals("device", verdict.cause)
        assertContains(verdict.summary, "5 hours")
    }

    @Test
    fun `signal bands and qualities`() {
        assertEquals(listOf("excellent", "good", "fair", "poor"), listOf(-41, -66, -72, -80).map { signalQuality(it) })
        assertEquals(listOf("2.4 GHz", "5 GHz"), listOf(2437, 5220).map { band(it) })
    }
}
