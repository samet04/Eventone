package com.example.equalizer

import com.example.equalizer.dsp.Spectrum
import com.example.equalizer.dsp.SpectrumBallistics
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpectrumTest {
    private val edges = Spectrum.bandEdges(22f, 10f, 40)
    private val spectrum = Spectrum(1024, 48000f, edges)

    private fun sine(hz: Double, amplitude: Double = 1.0) = ByteArray(1024) { i ->
        (128 + 127 * amplitude * sin(2 * PI * hz * i / 48000)).roundToInt().coerceIn(0, 255).toByte()
    }

    private fun bandOf(hz: Double) = (0 until 40).first { hz < edges[it + 1] }

    @Test
    fun toneShowsInItsBandAtItsLevel() {
        for (hz in listOf(250.0, 1000.0, 3000.0, 10000.0)) {
            val levels = spectrum.levelsDb(sine(hz))
            val loudest = levels.indices.maxBy { levels[it] }
            assertTrue("$hz Hz in band $loudest", abs(loudest - bandOf(hz)) <= 1)
            assertEquals("$hz Hz", 0f, levels[loudest], 3f)
        }
        val quiet = spectrum.levelsDb(sine(1000.0, 0.1))
        assertEquals(-20f, quiet.max(), 3f)
    }

    @Test
    fun lowBandsDoNotRepeatOneValue() {
        val low = spectrum.levelsDb(sine(130.0)).take(bandOf(130.0))
        assertEquals(low.size, low.distinct().size)
    }

    @Test
    fun silenceLetsTheBarsFall() {
        val bars = SpectrumBallistics(40)
        val flat = FloatArray(40)
        val music = FloatArray(40) { -20f }
        val silence = FloatArray(40) { Spectrum.FLOOR_DB }
        repeat(60) { bars.advance(music, flat, 1 / 60f) }
        assertTrue(bars.heights.all { it > 0.5f })
        repeat(120) { bars.advance(silence, flat, 1 / 60f) }
        assertTrue(bars.heights.all { it == 0f })
        assertFalse("settled", bars.advance(silence, flat, 1 / 60f))
    }

    @Test
    fun movementDoesNotDependOnTheRefreshRate() {
        fun heightAfter(frames: Int): Float {
            val bars = SpectrumBallistics(40)
            repeat(frames) { bars.advance(FloatArray(40) { -20f }, FloatArray(40), 0.05f / frames) }
            return bars.heights[0]
        }
        assertEquals(heightAfter(3), heightAfter(6), 0.03f)
    }
}
