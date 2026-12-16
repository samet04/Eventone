package com.example.equalizer

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.equalizer.audio.AudioEngine
import com.example.equalizer.audio.EngineStatus
import com.example.equalizer.dsp.AudioSettings
import com.example.equalizer.dsp.HallRoom
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalTime
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.sin

/**
 * Plays real sine tones through the Android effect chain and measures what reaches the output.
 *
 * The level comes from the signal power history of the audio server, which records the finished
 * sink buffer. Visualizer is no option: it is sorted in front of DynamicsProcessing in a chain and
 * would never see its result.
 *
 * Do not run this on a phone in use: it plays audible tones at full volume.
 */
@RunWith(AndroidJUnit4::class)
class AudioEngineSignalTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    // Without the automatic preamp, so that boosts show up as level changes.
    private val neutral = AudioSettings(enabled = true, limiterEnabled = false, autoPreamp = false)
    private lateinit var engine: AudioEngine
    private var tone: Tone? = null

    @Before
    fun setUp() {
        val stream = AudioManager.STREAM_MUSIC
        audioManager.setStreamVolume(stream, audioManager.getStreamMaxVolume(stream), 0)
        engine = AudioEngine {}
    }

    @After
    fun tearDown() {
        tone?.stop()
        engine.release()
    }

    private fun play(hz: Double, left: Float = 1f, right: Float = 1f, amplitude: Float = 0.25f) {
        engine.start()
        engine.apply(neutral, 1f)
        tone = Tone(audioManager.generateAudioSessionId(), hz, left, right, amplitude)
    }

    /** Median output level of the recent past, or silence if nothing was recorded. */
    private fun outputDb(settleMs: Long = 1200): Float {
        SystemClock.sleep(settleMs)
        val to = LocalTime.now().toSecondOfDay() * 1000L + LocalTime.now().nano / 1_000_000 - 100
        val levels = powerHistory().filter { it.first in (to - 400)..to }.map { it.second }.sorted()
        return if (levels.isEmpty()) SILENCE_DB else levels[levels.size / 2]
    }

    /** Pairs of (millisecond of day, level in dB) from the 50 ms power history. */
    private fun powerHistory(): List<Pair<Long, Float>> {
        val descriptor = instrumentation.uiAutomation.executeShellCommand("dumpsys media.audio_flinger")
        val lines = ParcelFileDescriptor.AutoCloseInputStream(descriptor).bufferedReader().readLines()
        val samples = mutableListOf<Pair<Long, Float>>()
        var inHistory = false
        for (line in lines) {
            if ("Signal power history" in line) {
                inHistory = "resolution: 50.0 ms" in line
                continue
            }
            val match = HISTORY_LINE.find(line)
            if (match == null) {
                inHistory = false
                continue
            }
            if (!inHistory) continue
            val time = LocalTime.parse(match.groupValues[1])
            val start = time.toSecondOfDay() * 1000L + time.nano / 1_000_000
            match.groupValues[2].substringBefore(']').trim().trimStart('[')
                .split(' ').filter(String::isNotBlank)
                .forEachIndexed { i, value ->
                    value.toFloatOrNull()?.let { samples += start + i * 50L to it }
                }
        }
        return samples
    }

    private fun assertChange(expectedDb: Float, change: AudioSettings, toleranceDb: Float = 1f) {
        val before = outputDb()
        engine.apply(change, 1f)
        val after = outputDb()
        assertTrue("no signal measured: $before dB", before > -40f)
        assertEquals("before=$before after=$after", expectedDb, after - before, toleranceDb)
    }

    @Test
    fun attenuatorLowersLevel() {
        play(1000.0)
        assertChange(-12f, neutral.copy(attenuatorEnabled = true, attenuationDb = 12f))
    }

    @Test
    fun graphicEqBoostsItsBand() {
        play(1000.0)
        assertChange(6f, neutral.copy(eqGainsDb = List(10) { if (it == 5) 6f else 0f }))
    }

    @Test
    fun graphicEqCutsItsBand() {
        play(4000.0)
        assertChange(-9f, neutral.copy(eqGainsDb = List(10) { if (it == 7) -9f else 0f }))
    }

    @Test
    fun graphicEqLeavesDistantBandsAlone() {
        play(250.0)
        assertChange(0f, neutral.copy(eqGainsDb = List(10) { if (it == 5) 6f else 0f }))
    }

    /** Guards the frame duration: with short frames this fader acts near 200 Hz instead. */
    @Test
    fun lowFaderActsAtItsOwnFrequency() {
        val fader = neutral.copy(eqGainsDb = List(10) { if (it == 2) 9f else 0f })
        play(125.0)
        assertChange(9f, fader, LOW_FREQUENCY_TOLERANCE_DB)
    }

    @Test
    fun lowFaderLeavesTheNextOctaveAlone() {
        val fader = neutral.copy(eqGainsDb = List(10) { if (it == 2) 9f else 0f })
        play(250.0)
        assertChange(0f, fader, LOW_FREQUENCY_TOLERANCE_DB)
    }

    @Test
    fun bassBoosterRaisesLows() {
        play(100.0)
        assertChange(
            6f,
            neutral.copy(bassEnabled = true, bassGainDb = 12f, bassFrequencyHz = 100f),
            LOW_FREQUENCY_TOLERANCE_DB,
        )
    }

    @Test
    fun bassBoosterLeavesMidsAlone() {
        play(2000.0)
        assertChange(0f, neutral.copy(bassEnabled = true, bassGainDb = 12f, bassFrequencyHz = 100f))
    }

    @Test
    fun equalLoudnessBoostsLowsWhenQuiet() {
        play(63.0)
        val before = outputDb()
        engine.apply(neutral.copy(loudnessEnabled = true), 0.3f)
        val after = outputDb()
        assertTrue("before=$before after=$after", after - before > 4f)
    }

    @Test
    fun equalLoudnessLeavesReferenceFrequencyAlone() {
        play(1000.0)
        val before = outputDb()
        engine.apply(neutral.copy(loudnessEnabled = true), 0.3f)
        assertEquals(before, outputDb(), 1f)
    }

    @Test
    fun balanceMutesTheOppositeChannel() {
        play(1000.0, left = 1f, right = 0f)
        val before = outputDb()
        engine.apply(neutral.copy(balanceEnabled = true, balance = 1f), 1f)
        val leftMuted = outputDb()
        engine.apply(neutral.copy(balanceEnabled = true, balance = -1f), 1f)
        val rightMuted = outputDb()
        assertTrue("before=$before leftMuted=$leftMuted", before - leftMuted > 30f)
        assertEquals(before, rightMuted, 1f)
    }

    @Test
    fun limiterHoldsBackPeaks() {
        val loud = neutral.copy(eqGainsDb = List(10) { 12f })
        play(1000.0, amplitude = 0.5f)
        engine.apply(loud, 1f)
        val unlimited = outputDb()
        engine.apply(loud.copy(limiterEnabled = true, limiterThresholdDb = -18f), 1f)
        val limited = outputDb()
        assertTrue("unlimited=$unlimited limited=$limited", unlimited - limited > 6f)
        assertTrue("limited=$limited", limited < -12f)
    }

    @Test
    fun hallLeavesATailAfterTheToneStops() {
        val session = audioManager.generateAudioSessionId()
        fun tailDb(hall: Boolean): Float {
            tone?.amplitude = 0.25f
            engine.apply(neutral.copy(hallEnabled = hall, hallSize = 1f, hallMix = 1f), 1f)
            SystemClock.sleep(1500)
            tone?.amplitude = 0f
            val tail = outputDb(settleMs = 1000)
            SystemClock.sleep(6000)
            return tail
        }

        engine.start()
        tone = Tone(session, 1000.0, 1f, 1f, 0.25f)
        engine.openSession(session)

        val dry = tailDb(hall = false)
        val wet = tailDb(hall = true)
        assertTrue("dry=$dry wet=$wet", wet - dry > 20f)
    }

    /** Same as above, but the player never announces its session, like most apps. */
    @Test
    fun hallReachesPlayersThatDoNotAnnounceTheirSession() {
        var status: EngineStatus = EngineStatus.Stopped
        engine = AudioEngine { status = it }
        fun tailDb(hall: Boolean): Float {
            tone?.amplitude = 0.25f
            engine.apply(neutral.copy(hallEnabled = hall, hallSize = 1f, hallMix = 1f), 1f)
            SystemClock.sleep(1500)
            tone?.amplitude = 0f
            val tail = outputDb(settleMs = 1000)
            SystemClock.sleep(6000)
            return tail
        }

        engine.start()
        assertTrue("status=$status", (status as EngineStatus.Running).hallGlobal)
        tone = Tone(audioManager.generateAudioSessionId(), 1000.0, 1f, 1f, 0.25f)

        val dry = tailDb(hall = false)
        val wet = tailDb(hall = true)
        assertTrue("dry=$dry wet=$wet", wet - dry > 20f)
    }

    /** Guards the 32-bit parameters of the global reverb, which travel as two shorts. */
    @Test
    fun hallRoomAndSizeSetTheDecay() {
        fun tailDb(settings: AudioSettings): Float {
            tone?.amplitude = 0.25f
            engine.apply(settings, 1f)
            SystemClock.sleep(2500)
            tone?.amplitude = 0f
            val tail = outputDb(settleMs = 2000)
            SystemClock.sleep(14000)
            return tail
        }

        engine.start()
        tone = Tone(audioManager.generateAudioSessionId(), 1000.0, 1f, 1f, 0.25f)
        val hall = neutral.copy(hallEnabled = true, hallMix = 1f)
        val small = tailDb(hall.copy(hallRoom = HallRoom.ROOM, hallSize = 0f))
        val large = tailDb(hall.copy(hallRoom = HallRoom.CATHEDRAL, hallSize = 1f))
        assertTrue("small=$small large=$large", large - small > 15f)
    }

    @Test
    fun trebleBoosterRaisesHighs() {
        play(8000.0)
        assertChange(
            6f,
            neutral.copy(trebleEnabled = true, trebleGainDb = 12f, trebleFrequencyHz = 8000f),
        )
    }

    @Test
    fun autoPreampKeepsBoostedBandAtUnity() {
        play(1000.0)
        assertChange(0f, neutral.copy(autoPreamp = true, eqGainsDb = List(10) { if (it == 5) 9f else 0f }))
    }

    @Test
    fun separateChannelsGetSeparateCurves() {
        val split = neutral.copy(
            eqLinked = false,
            eqGainsDb = List(10) { if (it == 5) -12f else 0f },
            eqGainsRightDb = AudioSettings.flatEq(),
        )
        play(1000.0, left = 1f, right = 0f)
        assertChange(-12f, split)
    }

    @Test
    fun compressorRaisesQuietPassages() {
        play(1000.0, amplitude = 0.02f)
        val before = outputDb()
        engine.apply(neutral.copy(compressorEnabled = true, compressorAmount = 1f), 1f)
        val after = outputDb()
        assertTrue("before=$before after=$after", after - before > 3f)
    }

    private class Tone(
        session: Int,
        hz: Double,
        private val left: Float,
        private val right: Float,
        @Volatile var amplitude: Float,
    ) {
        private val rate = 48000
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
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build(),
            )
            .setSessionId(session)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(rate * 2 * 4 / 5)
            .build()

        private val writer = thread {
            val buffer = FloatArray(960 * 2)
            var phase = 0.0
            val step = 2 * PI * hz / rate
            track.play()
            while (running) {
                for (i in 0 until buffer.size / 2) {
                    val sample = (sin(phase) * amplitude).toFloat()
                    buffer[2 * i] = sample * left
                    buffer[2 * i + 1] = sample * right
                    phase += step
                }
                phase %= 2 * PI
                track.write(buffer, 0, buffer.size, AudioTrack.WRITE_BLOCKING)
            }
        }

        fun stop() {
            running = false
            writer.join(1000)
            track.stop()
            track.release()
        }
    }

    private companion object {
        const val SILENCE_DB = -120f

        /** The FFT of the effect is coarse in the bass, so its curve is smeared there. */
        const val LOW_FREQUENCY_TOLERANCE_DB = 2.5f
        val HISTORY_LINE = Regex("""\d\d-\d\d (\d\d:\d\d:\d\d\.\d{3}):\s*(.*)$""")
    }
}
