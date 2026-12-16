package com.example.equalizer.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.equalizer.dsp.Channel
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Pulsed sine tone on one ear for the hearing test. Pulses are easier to notice near the threshold
 * than a steady tone, and the short ramps keep them free of clicks.
 */
class TestTone {
    @Volatile var frequencyHz = 1000f
    @Volatile var levelDb = -40f
    @Volatile var channel = Channel.LEFT

    @Volatile private var running = true

    private val track = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build(),
        )
        .setAudioFormat(
            AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setSampleRate(RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build(),
        )
        .setTransferMode(AudioTrack.MODE_STREAM)
        .build()

    private val writer = thread(name = "TestTone") {
        val frames = RATE / 100
        val buffer = FloatArray(frames * 2)
        var phase = 0.0
        var position = 0L
        track.play()
        while (running) {
            val amplitude = 10.0.pow(levelDb / 20.0)
            val step = 2 * PI * frequencyHz / RATE
            val left = if (channel == Channel.LEFT) 1f else 0f
            val right = 1f - left
            for (i in 0 until frames) {
                val sample = (sin(phase) * amplitude * envelope(position)).toFloat()
                buffer[2 * i] = sample * left
                buffer[2 * i + 1] = sample * right
                phase = (phase + step) % (2 * PI)
                position++
            }
            track.write(buffer, 0, buffer.size, AudioTrack.WRITE_BLOCKING)
        }
    }

    private fun envelope(position: Long): Double {
        val t = position % PERIOD_FRAMES
        return when {
            t >= ON_FRAMES -> 0.0
            t < RAMP_FRAMES -> 0.5 - 0.5 * cos(PI * t / RAMP_FRAMES)
            t > ON_FRAMES - RAMP_FRAMES -> 0.5 - 0.5 * cos(PI * (ON_FRAMES - t) / RAMP_FRAMES)
            else -> 1.0
        }
    }

    fun release() {
        running = false
        writer.join(500)
        track.stop()
        track.release()
    }

    private companion object {
        const val RATE = 48000
        const val PERIOD_FRAMES = RATE / 2
        const val ON_FRAMES = RATE * 3 / 10
        const val RAMP_FRAMES = RATE / 50
    }
}
