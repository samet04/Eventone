package com.example.equalizer.dsp

import kotlin.math.log10
import kotlin.math.pow

/**
 * Equal-loudness contours according to ISO 226:2003.
 *
 * Music is mixed at a high level. When it is played back quieter, the ear loses sensitivity for
 * lows and extreme highs, and the difference between the contour at the listening level and the
 * contour at the reference level is exactly the correction needed to keep the tonal balance.
 */
object EqualLoudness {
    /** Assumed level at full device volume, close to typical mastering level. */
    const val REFERENCE_PHON = 80.0
    private const val MIN_PHON = 20.0
    /** Level drop from full volume to the lowest volume step. */
    private const val VOLUME_RANGE_DB = 45.0
    private const val MAX_BOOST_DB = 18.0
    private const val MAX_CUT_DB = 6.0

    internal val FREQUENCIES = doubleArrayOf(
        20.0, 25.0, 31.5, 40.0, 50.0, 63.0, 80.0, 100.0, 125.0, 160.0, 200.0, 250.0, 315.0, 400.0,
        500.0, 630.0, 800.0, 1000.0, 1250.0, 1600.0, 2000.0, 2500.0, 3150.0, 4000.0, 5000.0,
        6300.0, 8000.0, 10000.0, 12500.0,
    )
    private val ALPHA = doubleArrayOf(
        0.532, 0.506, 0.480, 0.455, 0.432, 0.409, 0.387, 0.367, 0.349, 0.330, 0.315, 0.301, 0.288,
        0.276, 0.267, 0.259, 0.253, 0.250, 0.246, 0.244, 0.243, 0.243, 0.243, 0.242, 0.242, 0.245,
        0.254, 0.271, 0.301,
    )
    private val LU = doubleArrayOf(
        -31.6, -27.2, -23.0, -19.1, -15.9, -13.0, -10.3, -8.1, -6.2, -4.5, -3.1, -2.0, -1.1, -0.4,
        0.0, 0.3, 0.5, 0.0, -2.7, -4.1, -1.0, 1.7, 2.5, 1.2, -2.1, -7.1, -11.2, -10.7, -3.1,
    )
    private val TF = doubleArrayOf(
        78.5, 68.7, 59.5, 51.1, 44.0, 37.5, 31.5, 26.5, 22.1, 17.9, 14.4, 11.4, 8.6, 6.2, 4.4,
        3.0, 2.2, 2.4, 3.5, 1.7, -1.3, -4.2, -6.0, -5.4, -1.5, 6.0, 12.6, 13.9, 12.3,
    )

    /** Sound pressure level (dB SPL) at table index [i] that is perceived as [phon]. */
    internal fun contourSpl(i: Int, phon: Double): Double {
        val a = 4.47e-3 * (10.0.pow(0.025 * phon) - 1.15) +
            (0.4 * 10.0.pow((TF[i] + LU[i]) / 10.0 - 9.0)).pow(ALPHA[i])
        return (10.0 / ALPHA[i]) * log10(a) - LU[i] + 94.0
    }

    /** Threshold of hearing of a young, healthy ear in dB SPL. */
    fun thresholdSpl(hz: Double): Double = interpolateLogFrequency(FREQUENCIES, TF, hz)

    /** Estimated listening level for a device volume of 0..1 and an extra attenuation. */
    fun listeningPhon(volumeFraction: Float, attenuationDb: Float): Double {
        val drop = (1.0 - volumeFraction.coerceIn(0f, 1f)) * VOLUME_RANGE_DB + attenuationDb
        return (REFERENCE_PHON - drop).coerceAtLeast(MIN_PHON)
    }

    /** Correction in dB per entry of [FREQUENCIES], normalised to 0 dB at 1 kHz. */
    fun compensationTable(listeningPhon: Double): DoubleArray {
        val raw = DoubleArray(FREQUENCIES.size) { i ->
            contourSpl(i, listeningPhon) - contourSpl(i, REFERENCE_PHON)
        }
        val at1k = raw[FREQUENCIES.indexOfFirst { it == 1000.0 }]
        return DoubleArray(raw.size) { i -> (raw[i] - at1k).coerceIn(-MAX_CUT_DB, MAX_BOOST_DB) }
    }
}
