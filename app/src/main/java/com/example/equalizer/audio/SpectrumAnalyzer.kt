package com.example.equalizer.audio

import android.media.audiofx.Visualizer
import android.util.Log
import com.example.equalizer.dsp.ResponseCurve
import kotlin.math.log10
import kotlin.math.pow

/**
 * Third-octave spectrum of the global output mix. Needs RECORD_AUDIO.
 *
 * Android sorts the Visualizer in front of DynamicsProcessing, so this shows the music as it comes
 * from the apps, before the equalizer.
 */
class SpectrumAnalyzer private constructor(private val visualizer: Visualizer) {
    fun release() {
        try {
            visualizer.enabled = false
        } catch (e: IllegalStateException) {
            Log.d(TAG, "Visualizer already gone", e)
        }
        visualizer.release()
    }

    companion object {
        private const val TAG = "SpectrumAnalyzer"
        private const val FLOOR_DB = -120f

        /** Delivers levels in dB per [ResponseCurve.ENGINE_FREQUENCIES], or returns null. */
        fun create(onSpectrum: (FloatArray) -> Unit): SpectrumAnalyzer? = try {
            val visualizer = Visualizer(0)
            visualizer.captureSize = Visualizer.getCaptureSizeRange()[1]
            visualizer.setDataCaptureListener(
                object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(v: Visualizer, data: ByteArray, rate: Int) {}

                    override fun onFftDataCapture(v: Visualizer, fft: ByteArray, rate: Int) {
                        onSpectrum(bands(fft, rate / 1000f))
                    }
                },
                Visualizer.getMaxCaptureRate() / 2,
                false,
                true,
            )
            visualizer.enabled = true
            SpectrumAnalyzer(visualizer)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Visualizer unavailable", e)
            null
        }

        /** Sums the FFT bins of each third-octave band. */
        internal fun bands(fft: ByteArray, sampleRateHz: Float): FloatArray {
            val n = fft.size
            val bins = n / 2
            val binHz = sampleRateHz / n
            val power = FloatArray(bins + 1) { k ->
                val (re, im) = when (k) {
                    0 -> fft[0].toFloat() to 0f
                    bins -> fft[1].toFloat() to 0f
                    else -> fft[2 * k].toFloat() to fft[2 * k + 1].toFloat()
                }
                (re * re + im * im) / (128f * 128f)
            }
            val centres = ResponseCurve.ENGINE_FREQUENCIES
            val cutoffs = ResponseCurve.ENGINE_CUTOFFS
            return FloatArray(centres.size) { band ->
                val low = if (band == 0) centres[0] / 2f.pow(1f / 6f) else cutoffs[band - 1]
                val first = kotlin.math.ceil(low / binHz).toInt().coerceIn(0, bins)
                val last = (cutoffs[band] / binHz).toInt().coerceIn(0, bins)
                // Low bands may be narrower than one bin; they share the nearest one.
                val sum = if (last >= first) {
                    (first..last).sumOf { power[it].toDouble() }
                } else {
                    power[(centres[band] / binHz).toInt().coerceIn(0, bins)].toDouble()
                }
                if (sum <= 0.0) FLOOR_DB else (10 * log10(sum)).toFloat().coerceAtLeast(FLOOR_DB)
            }
        }
    }
}
