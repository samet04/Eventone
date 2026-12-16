package com.example.equalizer.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Reads headphone corrections in the two text formats of AutoEQ and Equalizer APO:
 *
 * ```
 * Preamp: -6.2 dB
 * Filter 1: ON LSC Fc 105 Hz Gain 2.6 dB Q 0.70
 * Filter 2: ON PK Fc 160 Hz Gain -3.0 dB Q 0.51
 * ```
 * or
 * ```
 * GraphicEQ: 20 -5.6; 21 -5.6; 22 -5.5; ...
 * ```
 * The preamp is ignored, the automatic preamp of the app takes care of the headroom.
 */
object AutoEq {
    private const val SAMPLE_RATE = 48000.0
    private const val SAMPLES_PER_BAND = 9
    private const val MAX_GAIN_DB = 20f
    private const val DEFAULT_Q = 0.707

    enum class FilterType { PEAK, LOW_SHELF, HIGH_SHELF }

    data class Filter(val type: FilterType, val frequencyHz: Double, val gainDb: Double, val q: Double)

    private val FILTER_LINE = Regex(
        """filter\s*\d*\s*:\s*on\s+([a-z]+)(?:\s+\d+\s*db)?\s+fc\s+([\d.]+)\s*hz""" +
            """(?:\s+gain\s+([-+\d.]+)\s*db)?(?:\s+q\s+([\d.]+))?""",
        RegexOption.IGNORE_CASE,
    )
    private val GRAPHIC_LINE = Regex("""graphiceq\s*:(.*)""", RegexOption.IGNORE_CASE)

    /** Gain per [ResponseCurve.ENGINE_FREQUENCIES], or null if [text] holds no usable filter. */
    fun parse(text: String): FloatArray? {
        GRAPHIC_LINE.find(text)?.let { return parseGraphic(it.groupValues[1]) }
        val filters = parseFilters(text)
        return if (filters.isEmpty()) null else engineGains { hz -> responseDb(filters, hz) }
    }

    fun parseFilters(text: String): List<Filter> = text.lineSequence().mapNotNull { line ->
        val match = FILTER_LINE.find(line) ?: return@mapNotNull null
        val (typeName, fc, gain, q) = match.destructured
        val type = when (typeName.uppercase()) {
            "PK", "PEQ", "MODAL" -> FilterType.PEAK
            "LS", "LSC", "LSQ" -> FilterType.LOW_SHELF
            "HS", "HSC", "HSQ" -> FilterType.HIGH_SHELF
            else -> return@mapNotNull null
        }
        val frequency = fc.toDoubleOrNull()?.takeIf { it > 0 && it < SAMPLE_RATE / 2 }
            ?: return@mapNotNull null
        Filter(
            type = type,
            frequencyHz = frequency,
            gainDb = gain.toDoubleOrNull() ?: 0.0,
            q = q.toDoubleOrNull()?.takeIf { it > 0 } ?: DEFAULT_Q,
        )
    }.toList()

    private fun parseGraphic(pairs: String): FloatArray? {
        val points = pairs.split(';').mapNotNull { pair ->
            val parts = pair.trim().split(Regex("""\s+"""))
            if (parts.size != 2) return@mapNotNull null
            val hz = parts[0].toDoubleOrNull() ?: return@mapNotNull null
            val db = parts[1].toDoubleOrNull() ?: return@mapNotNull null
            if (hz > 0) hz to db else null
        }.sortedBy { it.first }.distinctBy { it.first }
        if (points.size < 2) return null
        val xs = points.map { it.first }.toDoubleArray()
        val ys = points.map { it.second }.toDoubleArray()
        return engineGains { hz -> interpolateLogFrequency(xs, ys, hz) }
    }

    /**
     * The engine works in third-octave bands, so narrow filters are averaged over each band
     * instead of sampled at its centre, which could miss them or exaggerate them.
     */
    private fun engineGains(responseDb: (Double) -> Double): FloatArray {
        val centres = ResponseCurve.ENGINE_FREQUENCIES
        val cutoffs = ResponseCurve.ENGINE_CUTOFFS
        return FloatArray(centres.size) { band ->
            val low = if (band == 0) centres[0] / 2f.pow(1f / 6f) else cutoffs[band - 1]
            val high = cutoffs[band]
            val average = (0 until SAMPLES_PER_BAND).sumOf { i ->
                val hz = low * (high / low).toDouble().pow(i / (SAMPLES_PER_BAND - 1.0))
                responseDb(hz)
            } / SAMPLES_PER_BAND
            average.toFloat().coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB)
        }
    }

    fun responseDb(filters: List<Filter>, hz: Double): Double = filters.sumOf { filterDb(it, hz) }

    /** Magnitude of an RBJ cookbook biquad. */
    private fun filterDb(filter: Filter, hz: Double): Double {
        val a = 10.0.pow(filter.gainDb / 40.0)
        val w0 = 2 * PI * filter.frequencyHz / SAMPLE_RATE
        val alpha = sin(w0) / (2 * filter.q)
        val c = cos(w0)
        val s = 2 * sqrt(a) * alpha
        val (b, d) = when (filter.type) {
            FilterType.PEAK -> doubleArrayOf(1 + alpha * a, -2 * c, 1 - alpha * a) to
                doubleArrayOf(1 + alpha / a, -2 * c, 1 - alpha / a)

            FilterType.LOW_SHELF -> doubleArrayOf(
                a * ((a + 1) - (a - 1) * c + s),
                2 * a * ((a - 1) - (a + 1) * c),
                a * ((a + 1) - (a - 1) * c - s),
            ) to doubleArrayOf(
                (a + 1) + (a - 1) * c + s,
                -2 * ((a - 1) + (a + 1) * c),
                (a + 1) + (a - 1) * c - s,
            )

            FilterType.HIGH_SHELF -> doubleArrayOf(
                a * ((a + 1) + (a - 1) * c + s),
                -2 * a * ((a - 1) + (a + 1) * c),
                a * ((a + 1) + (a - 1) * c - s),
            ) to doubleArrayOf(
                (a + 1) - (a - 1) * c + s,
                2 * ((a - 1) - (a + 1) * c),
                (a + 1) - (a - 1) * c - s,
            )
        }
        val w = 2 * PI * hz / SAMPLE_RATE
        fun power(k: DoubleArray): Double {
            val re = k[0] + k[1] * cos(w) + k[2] * cos(2 * w)
            val im = -(k[1] * sin(w) + k[2] * sin(2 * w))
            return re * re + im * im
        }
        return 10 * log10(power(b) / power(d))
    }
}
