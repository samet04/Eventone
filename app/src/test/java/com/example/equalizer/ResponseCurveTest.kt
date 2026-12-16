package com.example.equalizer

import com.example.equalizer.dsp.AudioSettings
import com.example.equalizer.dsp.EqualLoudness
import com.example.equalizer.dsp.ResponseCurve
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponseCurveTest {
    private val flat = AudioSettings()
    private val i100Hz = EqualLoudness.FREQUENCIES.indexOfFirst { it == 100.0 }
    private val i1kHz = EqualLoudness.FREQUENCIES.indexOfFirst { it == 1000.0 }

    private fun gainAt(settings: AudioSettings, hz: Float, volume: Float = 1f) =
        ResponseCurve.gainsDb(settings, volume, floatArrayOf(hz))[0]

    @Test
    fun `iso 226 contour matches published reference values`() {
        assertEquals(40.0, EqualLoudness.contourSpl(i1kHz, 40.0), 0.1)
        assertEquals(64.37, EqualLoudness.contourSpl(i100Hz, 40.0), 0.05)
        assertEquals(99.85, EqualLoudness.contourSpl(0, 40.0), 0.05)
    }

    @Test
    fun `flat settings produce a flat curve and unity gain`() {
        val plan = ResponseCurve.enginePlan(flat, 0.5f)
        assertTrue(plan.bandGainsDb.all { it == 0f })
        assertEquals(0f, plan.leftGainDb, 0f)
        assertEquals(0f, plan.rightGainDb, 0f)
    }

    @Test
    fun `engine bands respect the limits of the android effect`() {
        val cutoffs = ResponseCurve.ENGINE_CUTOFFS
        assertTrue(cutoffs.size <= 32)
        assertTrue(cutoffs.toList().zipWithNext().all { (a, b) -> a < b })
        assertTrue(cutoffs.last() <= 20000f)
    }

    @Test
    fun `fader gain is exact at its centre and interpolated between faders`() {
        val gains = List(10) { if (it == 5) 6f else 0f }
        val settings = flat.copy(eqGainsDb = gains)
        assertEquals(6f, gainAt(settings, 1000f), 0.001f)
        assertEquals(3f, gainAt(settings, 1414.2f), 0.01f)
        assertEquals(0f, gainAt(settings, 2000f), 0.001f)
    }

    @Test
    fun `disabled sections have no influence`() {
        val settings = flat.copy(
            eqEnabled = false,
            eqGainsDb = List(10) { 12f },
            bassEnabled = false,
            bassGainDb = 15f,
            loudnessEnabled = false,
            attenuatorEnabled = false,
            attenuationDb = 30f,
            balanceEnabled = false,
            balance = 1f,
        )
        val plan = ResponseCurve.enginePlan(settings, 0.2f)
        assertTrue(plan.bandGainsDb.all { it == 0f })
        assertEquals(0f, plan.leftGainDb, 0f)
        assertEquals(0f, plan.rightGainDb, 0f)
    }

    @Test
    fun `loudness adds nothing at full volume and boosts lows when quiet`() {
        val settings = flat.copy(loudnessEnabled = true)
        assertEquals(0f, gainAt(settings, 50f, volume = 1f), 0.001f)
        val quiet = gainAt(settings, 50f, volume = 0.3f)
        val medium = gainAt(settings, 50f, volume = 0.7f)
        assertTrue("quiet=$quiet medium=$medium", quiet > medium && medium > 1f)
        assertEquals(0f, gainAt(settings, 1000f, volume = 0.3f), 0.001f)
    }

    @Test
    fun `loudness amount scales the correction`() {
        val full = gainAt(flat.copy(loudnessEnabled = true), 50f, 0.3f)
        val half = gainAt(flat.copy(loudnessEnabled = true, loudnessAmount = 0.5f), 50f, 0.3f)
        assertEquals(full / 2f, half, 0.001f)
    }

    @Test
    fun `attenuator lowers the level and raises the loudness correction`() {
        val settings = flat.copy(attenuatorEnabled = true, attenuationDb = 20f)
        val plan = ResponseCurve.enginePlan(settings, 1f)
        assertEquals(-20f, plan.leftGainDb, 0f)
        assertEquals(-20f, plan.rightGainDb, 0f)

        val withLoudness = settings.copy(loudnessEnabled = true)
        assertTrue(gainAt(withLoudness, 50f, 1f) > 1f)
    }

    @Test
    fun `balance only lowers the opposite channel`() {
        val right = ResponseCurve.enginePlan(flat.copy(balanceEnabled = true, balance = 0.5f), 1f)
        assertEquals(-6.02f, right.leftGainDb, 0.01f)
        assertEquals(0f, right.rightGainDb, 0f)

        val hardLeft = ResponseCurve.enginePlan(flat.copy(balanceEnabled = true, balance = -1f), 1f)
        assertEquals(0f, hardLeft.leftGainDb, 0f)
        assertEquals(-80f, hardLeft.rightGainDb, 0f)
    }

    @Test
    fun `bass shelf reaches half gain at the corner and fades out`() {
        val settings = flat.copy(bassEnabled = true, bassGainDb = 12f, bassFrequencyHz = 100f)
        assertEquals(6f, gainAt(settings, 100f), 0.001f)
        assertTrue(gainAt(settings, 20f) > 11f)
        assertTrue(gainAt(settings, 2000f) < 0.05f)
    }

    @Test
    fun `sections add up and the total stays bounded`() {
        val settings = flat.copy(
            eqGainsDb = List(10) { 12f },
            bassEnabled = true,
            bassGainDb = 15f,
            loudnessEnabled = true,
        )
        assertEquals(12f + 7.5f, gainAt(settings, 90f, 1f), 0.5f)
        assertTrue(gainAt(settings, 20f, 0f) <= 30f)
    }
}
