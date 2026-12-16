package com.example.equalizer.dsp

/**
 * Turns the thresholds of the hearing test into a correction curve.
 *
 * The test is not calibrated: a threshold in dBFS contains the ear, the headphones and the device
 * volume. Subtracting the normal threshold of hearing (ISO 226) removes the natural shape of the
 * ear, and normalising to the best result removes the unknown absolute level. What remains is the
 * relative loss per frequency and ear, of which half is compensated, following the half-gain rule
 * of hearing aid fitting. A full compensation would sound harsh and push the limiter.
 */
object HearingProfile {
    val FREQUENCIES = floatArrayOf(125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f)

    const val MIN_LEVEL_DB = -100f
    const val MAX_LEVEL_DB = -10f
    private const val GAIN_FRACTION = 0.5
    private const val MAX_CORRECTION_DB = 15.0

    /** Correction in dB per [FREQUENCIES] for the left and right ear. */
    fun correction(leftDb: List<Float>, rightDb: List<Float>): Pair<DoubleArray, DoubleArray> {
        fun loss(thresholds: List<Float>) = DoubleArray(FREQUENCIES.size) { i ->
            thresholds[i] - EqualLoudness.thresholdSpl(FREQUENCIES[i].toDouble())
        }
        val left = loss(leftDb)
        val right = loss(rightDb)
        val best = minOf(left.min(), right.min())
        fun gain(loss: DoubleArray) = DoubleArray(loss.size) { i ->
            ((loss[i] - best) * GAIN_FRACTION).coerceIn(0.0, MAX_CORRECTION_DB)
        }
        return gain(left) to gain(right)
    }
}
