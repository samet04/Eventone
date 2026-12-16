package com.example.equalizer.dsp

import kotlin.math.ln

/** Linear on a log-frequency axis, holding the end values outside the table. */
internal fun interpolateLogFrequency(xs: DoubleArray, ys: DoubleArray, x: Double): Double {
    if (x <= xs.first()) return ys.first()
    if (x >= xs.last()) return ys.last()
    val upper = xs.indexOfFirst { it >= x }
    val lower = upper - 1
    val t = ln(x / xs[lower]) / ln(xs[upper] / xs[lower])
    return ys[lower] + (ys[upper] - ys[lower]) * t
}

internal fun FloatArray.toDoubles() = DoubleArray(size) { this[it].toDouble() }

internal fun List<Float>.toDoubles() = DoubleArray(size) { this[it].toDouble() }
