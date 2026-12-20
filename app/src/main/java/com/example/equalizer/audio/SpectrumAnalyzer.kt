package com.example.equalizer.audio

import android.media.audiofx.Visualizer
import android.os.Process
import android.util.Log
import com.example.equalizer.dsp.Spectrum
import kotlin.concurrent.thread

/**
 * Live levels of the global output mix. Needs RECORD_AUDIO.
 *
 * The capture listener of [Visualizer] delivers at most 20 coarse 8-bit spectra per second. This
 * asks for the waveform about 60 times per second instead and does the analysis itself.
 *
 * Android sorts the Visualizer in front of DynamicsProcessing, so this measures the music as it
 * comes from the apps, before the equalizer.
 */
class SpectrumAnalyzer private constructor(
    private var visualizer: Visualizer,
    private val edgesHz: FloatArray,
    private val musicActive: () -> Boolean,
) {
    private val silence = FloatArray(edgesHz.size - 1) { Spectrum.FLOOR_DB }

    /** The latest level of each band in dB; never modified after it is published. */
    @Volatile var levelsDb: FloatArray = silence
        private set

    @Volatile private var running = true
    private val measurement = Visualizer.MeasurementPeakRms()

    // Last, because the thread uses the fields above.
    private val worker = thread(name = "spectrum") { run() }

    /** Returns at once; the effect is released on the measuring thread. */
    fun release() {
        running = false
        worker.interrupt()
    }

    private fun run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
        try {
            var restarts = 0
            while (running) {
                val heard = measure(mayRestart = restarts < MAX_RESTARTS)
                // Music plays but nothing arrives: the output has changed, e.g. to Bluetooth.
                restarts = if (heard) 1 else restarts + 1
                // Closed first, as two handles share one effect that rejects changes while enabled.
                close(visualizer)
                visualizer = open() ?: return
            }
        } catch (_: InterruptedException) {
            // Released.
        } finally {
            levelsDb = silence
            close(visualizer)
        }
    }

    /** Measures until a restart may help; returns whether there was any sound before. */
    private fun measure(mayRestart: Boolean): Boolean {
        val spectrum = Spectrum(visualizer.captureSize, visualizer.samplingRate / 1000f, edgesHz)
        val capture = ByteArray(visualizer.captureSize)
        val previous = ByteArray(capture.size)
        var changedAt = System.nanoTime()
        // Since when music should have been heard, and when that was last looked up.
        var missingSince = changedAt
        var checkedAt = changedAt
        var heard = false
        while (running) {
            val now = System.nanoTime()
            val ok = read(capture)
            if (ok && !capture.contentEquals(previous)) {
                changedAt = now
                capture.copyInto(previous)
                levelsDb = if (isSilent(capture)) silence else spectrum.levelsDb(capture)
            } else if (now - changedAt > STALE_NS) {
                // When playback stops, Android repeats the last capture for a while.
                levelsDb = silence
            }
            if (levelsDb !== silence) {
                missingSince = now
                heard = true
            } else if (now - checkedAt > CHECK_NS) {
                checkedAt = now
                if (ok && !musicActive()) missingSince = now
                if ((mayRestart || heard) && now - missingSince > RESTART_AFTER_NS) return heard
            }
            val restMs = (INTERVAL_NS - (System.nanoTime() - now)) / 1_000_000
            Thread.sleep(restMs.coerceAtLeast(1))
        }
        return heard
    }

    private fun read(into: ByteArray) = try {
        visualizer.getWaveForm(into) == Visualizer.SUCCESS
    } catch (e: IllegalStateException) {
        Log.d(TAG, "No capture", e)
        false
    }

    /** Captures are amplified to full scale, which would turn the faintest noise into music. */
    private fun isSilent(capture: ByteArray): Boolean {
        if (capture.all { (it.toInt() and 0xFF) in 127..129 }) return true
        return try {
            visualizer.getMeasurementPeakRms(measurement) == Visualizer.SUCCESS &&
                measurement.mPeak < SILENT_PEAK_MB
        } catch (_: IllegalStateException) {
            false
        }
    }

    companion object {
        private const val TAG = "SpectrumAnalyzer"
        private const val INTERVAL_NS = 16_000_000L
        private const val STALE_NS = 150_000_000L
        private const val CHECK_NS = 500_000_000L
        private const val RESTART_AFTER_NS = 2_000_000_000L
        private const val MAX_RESTARTS = 3
        private const val SILENT_PEAK_MB = -7500 // -75 dB

        /** Measures the bands between [edgesHz]. Returns null if the device does not allow it. */
        fun create(edgesHz: FloatArray, musicActive: () -> Boolean): SpectrumAnalyzer? =
            open()?.let { SpectrumAnalyzer(it, edgesHz, musicActive) }

        private fun open(): Visualizer? {
            var visualizer: Visualizer? = null
            return try {
                visualizer = Visualizer(0)
                visualizer.captureSize = Visualizer.getCaptureSizeRange()[1]
                visualizer.measurementMode = Visualizer.MEASUREMENT_MODE_PEAK_RMS
                visualizer.enabled = true
                visualizer
            } catch (e: RuntimeException) {
                Log.w(TAG, "Visualizer unavailable", e)
                visualizer?.release()
                null
            }
        }

        private fun close(visualizer: Visualizer) {
            try {
                visualizer.enabled = false
            } catch (e: IllegalStateException) {
                Log.d(TAG, "Visualizer already gone", e)
            }
            visualizer.release()
        }
    }
}
