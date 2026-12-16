package com.example.equalizer

import com.example.equalizer.dsp.AudioSettings
import com.example.equalizer.dsp.AutoEq
import com.example.equalizer.dsp.Channel
import com.example.equalizer.dsp.Dynamics
import com.example.equalizer.dsp.EqualLoudness
import com.example.equalizer.dsp.HearingProfile
import com.example.equalizer.dsp.ResponseCurve
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectsTest {
    private val flat = AudioSettings()
    private val engineFrequencies = ResponseCurve.ENGINE_FREQUENCIES

    private fun gainAt(settings: AudioSettings, hz: Float, channel: Channel = Channel.LEFT) =
        ResponseCurve.gainsDb(settings, 1f, floatArrayOf(hz), channel)[0]

    private fun engineGainAt(gains: FloatArray, hz: Float) = gains[engineFrequencies.indexOfFirst { it == hz }]

    // Treble and preamp

    @Test
    fun `treble shelf reaches half gain at the corner and leaves the bass alone`() {
        val settings = flat.copy(trebleEnabled = true, trebleGainDb = 8f, trebleFrequencyHz = 4000f)
        assertEquals(4f, gainAt(settings, 4000f), 0.001f)
        assertTrue(gainAt(settings, 20000f) > 7.5f)
        assertTrue(gainAt(settings, 100f) < 0.01f)
    }

    @Test
    fun `auto preamp cancels the highest boost`() {
        val settings = flat.copy(eqGainsDb = List(10) { if (it == 5) 9f else 0f })
        val plan = ResponseCurve.enginePlan(settings, 1f)
        assertEquals(-9f, plan.preampDb, 0.001f)
        assertEquals(-9f, plan.leftGainDb, 0.001f)
        assertEquals(-9f, plan.rightGainDb, 0.001f)

        val off = ResponseCurve.enginePlan(settings.copy(autoPreamp = false), 1f)
        assertEquals(0f, off.leftGainDb, 0f)
    }

    @Test
    fun `auto preamp never raises the level`() {
        val settings = flat.copy(eqGainsDb = List(10) { -6f })
        assertEquals(0f, ResponseCurve.enginePlan(settings, 1f).preampDb, 0f)
    }

    // Separate channels

    @Test
    fun `linked eq applies the same curve to both channels`() {
        val settings = flat.copy(eqGainsDb = List(10) { if (it == 5) 6f else 0f }, eqGainsRightDb = List(10) { 3f })
        val plan = ResponseCurve.enginePlan(settings, 1f)
        assertTrue(plan.leftBandGainsDb.contentEquals(plan.rightBandGainsDb))
    }

    @Test
    fun `unlinked eq gives each channel its own curve`() {
        val settings = flat.copy(
            eqLinked = false,
            eqGainsDb = List(10) { if (it == 5) 6f else 0f },
            eqGainsRightDb = List(10) { if (it == 7) -4f else 0f },
        )
        assertEquals(6f, gainAt(settings, 1000f, Channel.LEFT), 0.001f)
        assertEquals(0f, gainAt(settings, 1000f, Channel.RIGHT), 0.001f)
        assertEquals(0f, gainAt(settings, 4000f, Channel.LEFT), 0.001f)
        assertEquals(-4f, gainAt(settings, 4000f, Channel.RIGHT), 0.001f)
    }

    // Dynamics

    @Test
    fun `dynamics are neutral by default`() {
        Dynamics.bands(flat).forEach { band ->
            assertEquals(1f, band.ratio, 0f)
            assertEquals(1f, band.expanderRatio, 0f)
            assertEquals(0f, band.preGainDb, 0f)
            assertEquals(0f, band.postGainDb, 0f)
        }
        assertFalse(Dynamics.isActive(flat))
    }

    @Test
    fun `compressor gets stronger with its amount and adds make-up gain`() {
        val light = Dynamics.bands(flat.copy(compressorEnabled = true, compressorAmount = 0.2f))[1]
        val strong = Dynamics.bands(flat.copy(compressorEnabled = true, compressorAmount = 1f))[1]
        assertTrue(strong.ratio > light.ratio)
        assertTrue(strong.thresholdDb < light.thresholdDb)
        assertTrue(strong.postGainDb > light.postGainDb && light.postGainDb > 0f)
    }

    @Test
    fun `leveler reacts slowly and keeps the tonal balance`() {
        val bands = Dynamics.bands(flat.copy(levelerEnabled = true, levelerAmount = 0.5f))
        assertTrue(Dynamics.isActive(flat.copy(levelerEnabled = true)))
        bands.forEach { band ->
            assertTrue(band.ratio > 1f)
            assertTrue(band.attackMs >= 1000f && band.releaseMs >= 1000f)
            assertTrue(band.postGainDb > 0f)
            assertEquals(bands[0].postGainDb, band.postGainDb, 0f)
        }
    }

    @Test
    fun `compressor replaces the leveler`() {
        val both = flat.copy(levelerEnabled = true, compressorEnabled = true)
        assertEquals(Dynamics.bands(flat.copy(compressorEnabled = true)), Dynamics.bands(both))
    }

    @Test
    fun `leveler leaves the bass to dynamic bass`() {
        val bass = Dynamics.bands(
            flat.copy(levelerEnabled = true, dynamicBassEnabled = true, dynamicBassDb = 9f),
        )[Dynamics.BASS_BAND]
        assertEquals(9f, bass.preGainDb, 0f)
        assertTrue(bass.attackMs < 1000f)
    }

    @Test
    fun `dynamic bass only touches the bass band`() {
        val bands = Dynamics.bands(flat.copy(dynamicBassEnabled = true, dynamicBassDb = 9f))
        assertEquals(9f, bands[Dynamics.BASS_BAND].preGainDb, 0f)
        assertTrue(bands[Dynamics.BASS_BAND].ratio > 1f)
        assertEquals(0f, bands[1].preGainDb, 0f)
        assertEquals(1f, bands[2].ratio, 0f)
    }

    @Test
    fun `gate uses the chosen threshold on every band`() {
        val bands = Dynamics.bands(flat.copy(gateEnabled = true, gateThresholdDb = -55f))
        bands.forEach {
            assertEquals(-55f, it.gateThresholdDb, 0f)
            assertTrue(it.expanderRatio > 1f)
        }
    }

    @Test
    fun `bypass switches every effect off`() {
        val busy = flat.copy(
            enabled = true,
            eqGainsDb = List(10) { 6f },
            bassEnabled = true,
            compressorEnabled = true,
            hallEnabled = true,
            virtualizerEnabled = true,
            attenuatorEnabled = true,
        )
        val plan = ResponseCurve.enginePlan(busy.bypassed(), 1f)
        assertTrue(plan.leftBandGainsDb.all { it == 0f })
        assertEquals(0f, plan.leftGainDb, 0f)
        assertFalse(plan.limiterEnabled)
        assertFalse(Dynamics.isActive(busy.bypassed()))
        assertTrue(busy.bypassed().enabled)
        assertFalse(busy.bypassed().hallEnabled)
    }

    // AutoEQ

    @Test
    fun `parametric file is parsed into filters`() {
        val text = """
            Preamp: -6.2 dB
            Filter 1: ON LSC Fc 105 Hz Gain 2.6 dB Q 0.70
            Filter 2: ON PK Fc 160 Hz Gain -3.0 dB Q 0.51
            Filter 3: OFF PK Fc 500 Hz Gain 9.0 dB Q 1.0
            Filter 4: ON HSC Fc 10000 Hz Gain 2.1 dB Q 0.70
        """.trimIndent()
        val filters = AutoEq.parseFilters(text)
        assertEquals(3, filters.size)
        assertEquals(AutoEq.FilterType.LOW_SHELF, filters[0].type)
        assertEquals(-3.0, filters[1].gainDb, 0.0)
        assertEquals(0.51, filters[1].q, 0.0)
        assertEquals(AutoEq.FilterType.HIGH_SHELF, filters[2].type)
    }

    @Test
    fun `peak filter reaches its gain at its centre frequency`() {
        val peak = AutoEq.Filter(AutoEq.FilterType.PEAK, 1000.0, 6.0, 1.0)
        assertEquals(6.0, AutoEq.responseDb(listOf(peak), 1000.0), 0.01)
        assertEquals(0.0, AutoEq.responseDb(listOf(peak), 50.0), 0.1)
    }

    @Test
    fun `shelves reach their gain far from the corner`() {
        val low = AutoEq.Filter(AutoEq.FilterType.LOW_SHELF, 200.0, 5.0, 0.707)
        val high = AutoEq.Filter(AutoEq.FilterType.HIGH_SHELF, 2000.0, -4.0, 0.707)
        assertEquals(5.0, AutoEq.responseDb(listOf(low), 20.0), 0.1)
        assertEquals(0.0, AutoEq.responseDb(listOf(low), 10000.0), 0.1)
        assertEquals(-4.0, AutoEq.responseDb(listOf(high), 18000.0), 0.2)
    }

    @Test
    fun `parametric correction becomes engine gains`() {
        val gains = AutoEq.parse("Filter 1: ON PK Fc 1000 Hz Gain 6.0 dB Q 0.5")
        assertNotNull(gains)
        gains!!
        assertEquals(engineFrequencies.size, gains.size)
        assertTrue(engineGainAt(gains, 1000f) > 5f)
        assertTrue(engineGainAt(gains, 20f) < 0.5f)
    }

    @Test
    fun `graphic eq is interpolated onto the engine bands`() {
        val gains = AutoEq.parse("GraphicEQ: 20 -2.0; 1000 4.0; 20000 -6.0")!!
        assertEquals(-2f, engineGainAt(gains, 20f), 0.3f)
        assertEquals(4f, engineGainAt(gains, 1000f), 0.3f)
    }

    @Test
    fun `text without filters is rejected`() {
        assertNull(AutoEq.parse("hello world"))
        assertNull(AutoEq.parse("Preamp: -3 dB"))
    }

    @Test
    fun `correction is part of the curve only when enabled`() {
        val correction = List(engineFrequencies.size) { 3f }
        val settings = flat.copy(correctionDb = correction, correctionName = "Test")
        assertEquals(0f, gainAt(settings, 1000f), 0f)
        assertEquals(3f, gainAt(settings.copy(correctionEnabled = true), 1000f), 0.001f)
    }

    // Hearing profile

    @Test
    fun `normal hearing needs no correction`() {
        val normal = HearingProfile.FREQUENCIES.map {
            (EqualLoudness.thresholdSpl(it.toDouble()) - 90.0).toFloat()
        }
        val (left, right) = HearingProfile.correction(normal, normal)
        assertTrue(left.all { it < 0.01 } && right.all { it < 0.01 })
    }

    @Test
    fun `a loss in one ear is half compensated on that ear only`() {
        val normal = HearingProfile.FREQUENCIES.map {
            (EqualLoudness.thresholdSpl(it.toDouble()) - 90.0).toFloat()
        }
        val i4k = HearingProfile.FREQUENCIES.indexOfFirst { it == 4000f }
        val impaired = normal.toMutableList().also { it[i4k] += 20f }
        val (left, right) = HearingProfile.correction(normal, impaired)
        assertEquals(10.0, right[i4k], 0.01)
        assertEquals(0.0, left[i4k], 0.01)

        val settings = flat.copy(hearingEnabled = true, hearingLeftDb = normal, hearingRightDb = impaired)
        assertEquals(10f, gainAt(settings, 4000f, Channel.RIGHT), 0.01f)
        assertEquals(0f, gainAt(settings, 4000f, Channel.LEFT), 0.01f)
    }

    @Test
    fun `hearing correction is capped`() {
        val normal = HearingProfile.FREQUENCIES.map {
            (EqualLoudness.thresholdSpl(it.toDouble()) - 90.0).toFloat()
        }
        val deaf = normal.map { it + 60f }.toMutableList().also { it[0] = normal[0] }
        val (_, right) = HearingProfile.correction(normal, deaf)
        assertTrue(right.all { it <= 15.0 })
    }
}
