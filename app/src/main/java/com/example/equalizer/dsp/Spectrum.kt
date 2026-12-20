package com.example.equalizer.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

/**
 * Turns short 8-bit captures of the output into levels per frequency band.
 *
 * A capture holds only about 20 ms, so its real resolution is some 50 Hz. Zero padding and a
 * running sum that is read between the bins keep narrow low bands from repeating one value.
 *
 * [captureSize] must be a power of two, as the sizes of the Android Visualizer are.
 */
class Spectrum(
    private val captureSize: Int,
    private val sampleRateHz: Float,
    /** Band limits in Hz, one more than there are bands. */
    private val edgesHz: FloatArray,
) {
    private val fftSize = captureSize * PADDING
    private val window = FloatArray(captureSize) { i ->
        (0.5 - 0.5 * cos(2 * PI * i / captureSize)).toFloat()
    }
    private val windowEnergy = window.sumOf { (it * it).toDouble() }
    private val real = FloatArray(fftSize)
    private val imaginary = FloatArray(fftSize)
    private val cosines = FloatArray(fftSize / 2) { cos(2 * PI * it / fftSize).toFloat() }
    private val sines = FloatArray(fftSize / 2) { -sin(2 * PI * it / fftSize).toFloat() }

    /** Power of all bins below an index. */
    private val cumulative = DoubleArray(fftSize / 2 + 1)

    /** Levels in dB, where a full-scale sine has 0 dB. [capture] holds unsigned 8-bit samples. */
    fun levelsDb(capture: ByteArray): FloatArray {
        var mean = 0f
        for (sample in capture) mean += (sample.toInt() and 0xFF)
        mean /= captureSize
        real.fill(0f)
        imaginary.fill(0f)
        for (i in 0 until captureSize) {
            real[i] = ((capture[i].toInt() and 0xFF) - mean) / 128f * window[i]
        }
        transform()

        // Scaled so that the bins of a sine with amplitude 1 add up to 1.
        val scale = 4.0 / (fftSize * windowEnergy)
        for (k in 0 until fftSize / 2) {
            cumulative[k + 1] =
                cumulative[k] + (real[k] * real[k] + imaginary[k] * imaginary[k]) * scale
        }

        val binHz = sampleRateHz / fftSize
        // Narrower bands than the resolution would hold only a part of a single tone.
        val minWidthHz = RESOLUTION_BINS * sampleRateHz / captureSize
        return FloatArray(edgesHz.size - 1) { band ->
            var low = edgesHz[band]
            var high = edgesHz[band + 1]
            if (high - low < minWidthHz) {
                val centre = (low + high) / 2f
                low = centre - minWidthHz / 2f
                high = centre + minWidthHz / 2f
            }
            // Bin k covers k - 0.5 to k + 0.5.
            val power = powerBelow(high / binHz + 0.5f) - powerBelow(low / binHz + 0.5f)
            if (power <= 0.0) FLOOR_DB else (10 * log10(power)).toFloat().coerceAtLeast(FLOOR_DB)
        }
    }

    private fun powerBelow(position: Float): Double {
        val clamped = position.coerceIn(0f, (cumulative.size - 1).toFloat())
        val index = clamped.toInt().coerceAtMost(cumulative.size - 2)
        return cumulative[index] + (cumulative[index + 1] - cumulative[index]) * (clamped - index)
    }

    /** Radix-2 FFT of [real] and [imaginary], in place. */
    private fun transform() {
        var j = 0
        for (i in 1 until fftSize) {
            var bit = fftSize shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                real[i] = real[j].also { real[j] = real[i] }
                imaginary[i] = imaginary[j].also { imaginary[j] = imaginary[i] }
            }
        }
        var length = 2
        while (length <= fftSize) {
            val half = length / 2
            val step = fftSize / length
            for (start in 0 until fftSize step length) {
                for (k in 0 until half) {
                    val c = cosines[k * step]
                    val s = sines[k * step]
                    val a = start + k
                    val b = a + half
                    val re = real[b] * c - imaginary[b] * s
                    val im = real[b] * s + imaginary[b] * c
                    real[b] = real[a] - re
                    imaginary[b] = imaginary[a] - im
                    real[a] += re
                    imaginary[a] += im
                }
            }
            length *= 2
        }
    }

    companion object {
        const val FLOOR_DB = -120f
        private const val PADDING = 4
        private const val RESOLUTION_BINS = 1.5f

        /** Limits of [count] bands of equal width in octaves. */
        fun bandEdges(minHz: Float, octaves: Float, count: Int) =
            FloatArray(count + 1) { minHz * 2f.pow(octaves * it / count) }
    }
}

/**
 * Moves the bars towards the latest levels. Time based, so that it looks the same at any refresh
 * rate and stays smooth although measurements and frames do not arrive in step.
 */
class SpectrumBallistics(bands: Int) {
    /** Bar heights from 0 to 1. */
    val heights = FloatArray(bands)
    private var ceilingDb = START_CEILING_DB

    /** Advances by [seconds]; returns false if nothing moved. */
    fun advance(levelsDb: FloatArray, gainsDb: FloatArray, seconds: Float): Boolean {
        var loudest = Spectrum.FLOOR_DB
        for (i in heights.indices) loudest = maxOf(loudest, levelsDb[i] + gainsDb[i])
        // The scale follows the music slowly. During silence it stays, so that the bars fall.
        if (loudest > SILENCE_DB) {
            val target = loudest.coerceIn(MIN_CEILING_DB, MAX_CEILING_DB)
            val time = if (target > ceilingDb) CEILING_RISE_S else CEILING_FALL_S
            ceilingDb += (target - ceilingDb) * approach(seconds, time)
        }
        var moved = false
        for (i in heights.indices) {
            val target = ((levelsDb[i] + gainsDb[i] - ceilingDb) / RANGE_DB + HEADROOM).coerceIn(0f, 1f)
            val old = heights[i]
            val time = if (target > old) RISE_S else FALL_S
            var new = old + (target - old) * approach(seconds, time)
            if (abs(target - new) < SETTLED) new = target
            if (new != old) moved = true
            heights[i] = new
        }
        return moved
    }

    private fun approach(seconds: Float, time: Float) = 1f - exp(-seconds / time)

    private companion object {
        const val RANGE_DB = 46f
        const val HEADROOM = 0.94f
        const val SILENCE_DB = -70f
        const val START_CEILING_DB = -14f
        const val MIN_CEILING_DB = -26f
        const val MAX_CEILING_DB = 24f
        const val CEILING_RISE_S = 0.25f
        const val CEILING_FALL_S = 2.5f
        const val RISE_S = 0.035f
        const val FALL_S = 0.16f
        const val SETTLED = 0.0015f
    }
}
