@file:Suppress("DEPRECATION") // android.media.audiofx.Virtualizer, see SpatialVirtualizer

package com.example.equalizer.audio

import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.EnvironmentalReverb
import android.media.audiofx.Virtualizer
import android.util.Log
import com.example.equalizer.dsp.AudioSettings
import com.example.equalizer.dsp.Dynamics
import com.example.equalizer.dsp.EnginePlan
import com.example.equalizer.dsp.HallRoom
import com.example.equalizer.dsp.MbcBandPlan
import com.example.equalizer.dsp.ResponseCurve
import java.lang.reflect.Method
import java.nio.ByteOrder
import java.util.UUID

private const val TAG = "AudioEngine"
private const val GLOBAL_SESSION = 0

sealed interface EngineStatus {
    data object Stopped : EngineStatus

    /**
     * [sessions] is the number of apps that announced an audio session. [dynamicsSupported] is
     * false if the device refused the multiband stage, so Compressor, Dynamic Bass and Gate do
     * nothing.
     */
    data class Running(
        val global: Boolean,
        val sessions: Int,
        val dynamicsSupported: Boolean = true,
        /** True if the effect reaches every app, false if only announced sessions. */
        val hallGlobal: Boolean = false,
        val virtualizerGlobal: Boolean = false,
    ) : EngineStatus

    data object Unavailable : EngineStatus
}

/**
 * Owns all Android audio effects. Not thread-safe: every call must come from the same thread.
 *
 * All effects run on the global output mix where the device allows it, so they reach every app.
 * Reverb needs a detour for that (see [InsertEffect]). Whatever cannot be created globally is
 * inserted into each session announced by a player instead.
 */
class AudioEngine(private val onStatus: (EngineStatus) -> Unit) {
    private class Session(
        val hall: Hall?,
        val virtualizer: SpatialVirtualizer?,
        val dynamics: DynamicsChain?,
    )

    private var global: DynamicsChain? = null
    private var globalHall: Hall? = null
    private var globalVirtualizer: SpatialVirtualizer? = null
    private val sessions = HashMap<Int, Session>()
    private var settings = AudioSettings()
    private var plan = ResponseCurve.enginePlan(settings, 1f)

    fun start() {
        createGlobalEffects()
        publishStatus()
    }

    /**
     * The reverb is created first so that it sits in front of the limiter, which then also catches
     * the peaks the reverb adds.
     */
    private fun createGlobalEffects() {
        globalHall = Hall.createGlobal()
        globalVirtualizer = SpatialVirtualizer.createGlobal()
        global = DynamicsChain.create(GLOBAL_SESSION)
        // Sessions announced so far keep their own reverb only while there is no global one.
        if (globalHall != null || globalVirtualizer != null) {
            sessions.keys.toList().forEach { id ->
                val session = sessions.getValue(id)
                if (globalHall != null) session.hall?.release()
                if (globalVirtualizer != null) session.virtualizer?.release()
                sessions[id] = Session(
                    hall = session.hall.takeIf { globalHall == null },
                    virtualizer = session.virtualizer.takeIf { globalVirtualizer == null },
                    dynamics = session.dynamics,
                )
            }
        }
    }

    private fun releaseGlobalEffects() {
        global?.release()
        globalHall?.release()
        globalVirtualizer?.release()
        global = null
        globalHall = null
        globalVirtualizer = null
    }

    fun apply(newSettings: AudioSettings, volumeFraction: Float) {
        settings = newSettings
        plan = ResponseCurve.enginePlan(newSettings, volumeFraction)

        if (global?.apply(plan) == false) {
            // Effects die with the audio server, so a failed update means they must be rebuilt.
            releaseGlobalEffects()
            createGlobalEffects()
            global?.apply(plan)
            publishStatus()
        }
        globalHall?.apply(settings)
        globalVirtualizer?.apply(settings)
        sessions.values.forEach { session ->
            session.hall?.apply(settings)
            session.virtualizer?.apply(settings)
            session.dynamics?.apply(plan)
        }
    }

    fun openSession(id: Int) {
        if (id == GLOBAL_SESSION || id in sessions) return
        val session = Session(
            hall = if (globalHall == null) Hall.create(id) else null,
            virtualizer = if (globalVirtualizer == null) SpatialVirtualizer.create(id) else null,
            dynamics = if (global == null) DynamicsChain.create(id) else null,
        )
        session.hall?.apply(settings)
        session.virtualizer?.apply(settings)
        session.dynamics?.apply(plan)
        sessions[id] = session
        publishStatus()
    }

    fun closeSession(id: Int) {
        val session = sessions.remove(id) ?: return
        session.hall?.release()
        session.virtualizer?.release()
        session.dynamics?.release()
        publishStatus()
    }

    fun release() {
        sessions.keys.toList().forEach(::closeSession)
        releaseGlobalEffects()
        onStatus(EngineStatus.Stopped)
    }

    private fun publishStatus() {
        val chains = listOfNotNull(global) + sessions.values.mapNotNull { it.dynamics }
        val sessionCount = sessions.size
        val dynamics = chains.isNotEmpty() && chains.all { it.hasMbc }
        val hallGlobal = globalHall != null
        val virtualizerGlobal = globalVirtualizer != null
        onStatus(
            when {
                chains.isNotEmpty() -> EngineStatus.Running(
                    global = global != null,
                    sessions = sessionCount,
                    dynamicsSupported = dynamics,
                    hallGlobal = hallGlobal,
                    virtualizerGlobal = virtualizerGlobal,
                )

                else -> EngineStatus.Unavailable
            },
        )
    }
}

private class DynamicsChain private constructor(
    private val effect: DynamicsProcessing,
    val hasMbc: Boolean,
) {
    private val bandCount = ResponseCurve.ENGINE_CUTOFFS.size
    private val appliedLeftBands = FloatArray(bandCount) { Float.NaN }
    private val appliedRightBands = FloatArray(bandCount) { Float.NaN }
    private var appliedLeft = Float.NaN
    private var appliedRight = Float.NaN
    private val appliedMbc = arrayOfNulls<MbcBandPlan>(Dynamics.CROSSOVERS_HZ.size)
    private var appliedLimiter: Pair<Boolean, Float>? = null

    /** Sends only what changed, as every parameter is a call into the audio server. */
    fun apply(plan: EnginePlan): Boolean = try {
        applyEq(plan)
        if (plan.leftGainDb != appliedLeft || plan.rightGainDb != appliedRight) {
            for (channel in 0 until effect.channelCount) {
                val gain = if (channel % 2 == 0) plan.leftGainDb else plan.rightGainDb
                effect.setInputGainbyChannel(channel, gain)
            }
            appliedLeft = plan.leftGainDb
            appliedRight = plan.rightGainDb
        }
        if (hasMbc) {
            plan.mbcBands.forEachIndexed { band, bandPlan ->
                if (bandPlan != appliedMbc[band]) {
                    effect.setMbcBandAllChannelsTo(band, mbcBand(bandPlan))
                    appliedMbc[band] = bandPlan
                }
            }
        }
        val limiter = plan.limiterEnabled to plan.limiterThresholdDb
        if (limiter != appliedLimiter) {
            effect.setLimiterAllChannelsTo(limiter(limiter.first, limiter.second))
            appliedLimiter = limiter
        }
        true
    } catch (e: RuntimeException) {
        Log.w(TAG, "Updating DynamicsProcessing failed", e)
        false
    }

    private fun applyEq(plan: EnginePlan) {
        for (band in 0 until bandCount) {
            val left = plan.leftBandGainsDb[band]
            val right = plan.rightBandGainsDb[band]
            if (left == appliedLeftBands[band] && right == appliedRightBands[band]) continue
            if (left == right) {
                effect.setPreEqBandAllChannelsTo(band, eqBand(band, left))
            } else {
                for (channel in 0 until effect.channelCount) {
                    val gain = if (channel % 2 == 0) left else right
                    effect.setPreEqBandByChannelIndex(channel, band, eqBand(band, gain))
                }
            }
            appliedLeftBands[band] = left
            appliedRightBands[band] = right
        }
    }

    fun release() = effect.release()

    companion object {
        /**
         * The frame length sets the FFT resolution of the effect. Measured with the default 10 ms,
         * a fader at 125 Hz peaks near 200 Hz; 40 ms brings it within about 2 dB of the curve while
         * the added delay stays below what is noticeable in videos. Some devices cap the value, so
         * the shorter frame is the fallback. Devices that refuse the multiband stage still get EQ
         * and limiter.
         */
        private val ATTEMPTS = listOf(40f to true, 10f to true, 40f to false, 10f to false)
        private const val CHANNELS = 2
        private const val LIMITER_LINK_GROUP = 0
        private const val LIMITER_ATTACK_MS = 1f
        private const val LIMITER_RELEASE_MS = 60f
        private const val LIMITER_RATIO = 20f

        private fun eqBand(band: Int, gainDb: Float) =
            DynamicsProcessing.EqBand(true, ResponseCurve.ENGINE_CUTOFFS[band], gainDb)

        private fun mbcBand(p: MbcBandPlan) = DynamicsProcessing.MbcBand(
            true, p.cutoffHz, p.attackMs, p.releaseMs, p.ratio, p.thresholdDb, p.kneeDb,
            p.gateThresholdDb, p.expanderRatio, p.preGainDb, p.postGainDb,
        )

        private fun limiter(enabled: Boolean, thresholdDb: Float) = DynamicsProcessing.Limiter(
            true, enabled, LIMITER_LINK_GROUP, LIMITER_ATTACK_MS, LIMITER_RELEASE_MS,
            LIMITER_RATIO, thresholdDb, 0f,
        )

        fun create(session: Int): DynamicsChain? =
            ATTEMPTS.firstNotNullOfOrNull { (frame, mbc) -> create(session, frame, mbc) }

        private fun create(session: Int, frameDurationMs: Float, withMbc: Boolean): DynamicsChain? =
            try {
                val bandCount = ResponseCurve.ENGINE_CUTOFFS.size
                val eq = DynamicsProcessing.Eq(true, true, bandCount)
                for (band in 0 until bandCount) eq.setBand(band, eqBand(band, 0f))

                val mbcBands = Dynamics.bands(AudioSettings())
                val builder = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    CHANNELS,
                    true, bandCount,
                    withMbc, if (withMbc) mbcBands.size else 0,
                    false, 0,
                    true,
                )
                    .setPreferredFrameDuration(frameDurationMs)
                    .setPreEqAllChannelsTo(eq)
                    .setLimiterAllChannelsTo(limiter(false, 0f))
                if (withMbc) {
                    val mbc = DynamicsProcessing.Mbc(true, true, mbcBands.size)
                    mbcBands.forEachIndexed { i, band -> mbc.setBand(i, mbcBand(band)) }
                    builder.setMbcAllChannelsTo(mbc)
                }

                val effect = DynamicsProcessing(0, session, builder.build())
                effect.enabled = true
                DynamicsChain(effect, withMbc)
            } catch (e: RuntimeException) {
                Log.w(
                    TAG,
                    "DynamicsProcessing unavailable: session $session, $frameDurationMs ms, mbc=$withMbc",
                    e,
                )
                null
            }
    }
}

/** Reverb parameters per room; the ranges are scaled by the size slider. */
private class RoomShape(
    val decayMs: ClosedFloatingPointRange<Float>,
    val decayHfRatio: Int,
    val reflectionsDelayMs: ClosedFloatingPointRange<Float>,
    val reverbDelayMs: ClosedFloatingPointRange<Float>,
    val density: Int,
    val diffusion: Int,
    val roomHfLevel: Int,
)

private val HallRoom.shape
    get() = when (this) {
        HallRoom.ROOM -> RoomShape(300f..1200f, 800, 2f..10f, 5f..20f, 1000, 1000, -300)
        HallRoom.HALL -> RoomShape(1200f..6000f, 700, 10f..40f, 20f..70f, 1000, 1000, -600)
        HallRoom.PLATE -> RoomShape(800f..3500f, 1200, 0f..3f, 5f..15f, 1000, 1000, -100)
        HallRoom.CATHEDRAL -> RoomShape(3000f..12000f, 500, 20f..80f, 40f..100f, 600, 1000, -1200)
    }

/**
 * Reverb in one of two forms: the public EnvironmentalReverb on a player's session, or the insert
 * implementation on the output mix, which reaches every app (see [InsertEffect]).
 */
private class Hall private constructor(
    private val effect: AudioEffect,
    private val setParameter: (param: Int, value: Int, isShort: Boolean) -> Unit,
) {
    private var applied: Triple<HallRoom, Float, Float>? = null

    fun apply(settings: AudioSettings) {
        try {
            val values = Triple(settings.hallRoom, settings.hallSize, settings.hallMix)
            if (values != applied) {
                applyRoom(settings)
                applied = values
            }
            if (effect.enabled != settings.hallEnabled) effect.enabled = settings.hallEnabled
        } catch (e: RuntimeException) {
            Log.w(TAG, "Updating reverb failed", e)
        }
    }

    private fun applyRoom(settings: AudioSettings) {
        val size = settings.hallSize
        val mix = settings.hallMix
        val room = settings.hallRoom.shape
        fun int(param: Int, value: Float) = attempt { setParameter(param, value.toInt(), false) }
        fun short(param: Int, value: Float) = attempt { setParameter(param, value.toInt(), true) }
        // Not every implementation supports every property, so each one may fail on its own.
        int(EnvironmentalReverb.PARAM_DECAY_TIME, room.decayMs.lerp(size))
        short(EnvironmentalReverb.PARAM_DECAY_HF_RATIO, room.decayHfRatio.toFloat())
        int(EnvironmentalReverb.PARAM_REFLECTIONS_DELAY, room.reflectionsDelayMs.lerp(size))
        int(EnvironmentalReverb.PARAM_REVERB_DELAY, room.reverbDelayMs.lerp(size))
        short(EnvironmentalReverb.PARAM_DENSITY, room.density.toFloat())
        short(EnvironmentalReverb.PARAM_DIFFUSION, room.diffusion.toFloat())
        short(EnvironmentalReverb.PARAM_ROOM_HF_LEVEL, room.roomHfLevel.toFloat())
        short(EnvironmentalReverb.PARAM_ROOM_LEVEL, lerp(-3000f, 0f, mix))
        short(EnvironmentalReverb.PARAM_REFLECTIONS_LEVEL, lerp(-3000f, -600f, mix))
        short(EnvironmentalReverb.PARAM_REVERB_LEVEL, lerp(-3000f, 0f, mix))
    }

    fun release() = effect.release()

    companion object {
        /** Reverb on one player's session. */
        fun create(session: Int): Hall? = try {
            val reverb = EnvironmentalReverb(0, session)
            Hall(reverb) { param, value, _ -> reverb.setTyped(param, value) }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Reverb unavailable on session $session", e)
            null
        }

        /** Reverb in the output mix, for every app, or null if the device has no such variant. */
        fun createGlobal(): Hall? {
            val effect = InsertEffect.create(AudioEffect.EFFECT_TYPE_ENV_REVERB) ?: return null
            return Hall(effect) { param, value, isShort -> InsertEffect.setParameter(effect, param, value, isShort) }
        }

        private fun EnvironmentalReverb.setTyped(param: Int, value: Int) {
            when (param) {
                EnvironmentalReverb.PARAM_DECAY_TIME -> decayTime = value
                EnvironmentalReverb.PARAM_DECAY_HF_RATIO -> decayHFRatio = value.toShort()
                EnvironmentalReverb.PARAM_REFLECTIONS_DELAY -> reflectionsDelay = value
                EnvironmentalReverb.PARAM_REVERB_DELAY -> reverbDelay = value
                EnvironmentalReverb.PARAM_DENSITY -> density = value.toShort()
                EnvironmentalReverb.PARAM_DIFFUSION -> diffusion = value.toShort()
                EnvironmentalReverb.PARAM_ROOM_HF_LEVEL -> roomHFLevel = value.toShort()
                EnvironmentalReverb.PARAM_ROOM_LEVEL -> roomLevel = value.toShort()
                EnvironmentalReverb.PARAM_REFLECTIONS_LEVEL -> reflectionsLevel = value.toShort()
                EnvironmentalReverb.PARAM_REVERB_LEVEL -> reverbLevel = value.toShort()
            }
        }
    }
}

/**
 * Creates the insert variant of an effect on the output mix.
 *
 * Android has two reverb implementations: an auxiliary one, which only receives audio from players
 * that explicitly attach to it, and an insert one, which processes everything passing through. The
 * public constructors pick the auxiliary one on the output mix, so the insert one can only be
 * chosen by its UUID, through a constructor the SDK hides.
 *
 * Only members on the "unsupported" hidden API list may be used by apps; the plain setters such
 * as setParameter(int, int) are blocked. setParameter(int[], short[]) is allowed and carries up to
 * two shorts, which is also how a 32-bit value is passed (see [setParameter]). Measured on API 37.
 * If a device blocks any of this, [create] returns null and the app falls back to per-session
 * effects.
 */
private object InsertEffect {
    private val constructor by lazy {
        try {
            AudioEffect::class.java.getDeclaredConstructor(
                UUID::class.java, UUID::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            )
        } catch (e: ReflectiveOperationException) {
            Log.w(TAG, "AudioEffect constructor not accessible", e)
            null
        }
    }
    private val setter: Method? by lazy {
        try {
            AudioEffect::class.java.getMethod("setParameter", IntArray::class.java, ShortArray::class.java)
        } catch (e: ReflectiveOperationException) {
            Log.w(TAG, "AudioEffect.setParameter not accessible", e)
            null
        }
    }

    fun create(type: UUID): AudioEffect? {
        val descriptor = AudioEffect.queryEffects()
            ?.firstOrNull { it.type == type && it.connectMode == AudioEffect.EFFECT_INSERT }
            ?: return null.also { Log.i(TAG, "No insert implementation of $type") }
        val constructor = constructor ?: return null
        if (setter == null) return null
        return try {
            constructor.newInstance(type, descriptor.uuid, 0, GLOBAL_SESSION) as AudioEffect
        } catch (e: ReflectiveOperationException) {
            Log.w(TAG, "Insert effect ${descriptor.name} unavailable on the output mix", e)
            null
        } catch (e: RuntimeException) {
            Log.w(TAG, "Insert effect ${descriptor.name} unavailable on the output mix", e)
            null
        }
    }

    /**
     * The shorts are serialised one after another in native byte order, so a 32-bit value is
     * passed as its two halves in that same order.
     */
    fun setParameter(effect: AudioEffect, param: Int, value: Int, isShort: Boolean) {
        val low = (value and 0xFFFF).toShort()
        val high = (value ushr 16).toShort()
        val shorts = when {
            isShort -> shortArrayOf(value.toShort())
            ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN -> shortArrayOf(low, high)
            else -> shortArrayOf(high, low)
        }
        val status = try {
            setter!!.invoke(effect, intArrayOf(param), shorts)
        } catch (e: ReflectiveOperationException) {
            throw UnsupportedOperationException("setParameter failed", e)
        } as Int
        when {
            status == AudioEffect.SUCCESS -> Unit
            status == AudioEffect.ERROR_BAD_VALUE -> throw IllegalArgumentException("Bad value $value for $param")
            status == AudioEffect.ERROR_INVALID_OPERATION -> throw UnsupportedOperationException("Param $param")
            // Lost control or a dead audio server; surfaces like the typed setters would.
            else -> throw IllegalStateException("setParameter($param) returned $status")
        }
    }
}

/**
 * Virtualizer is deprecated in favour of the system Spatializer, which apps cannot drive for other
 * apps' audio. It still works on the sessions of players that announce them.
 */
private class SpatialVirtualizer private constructor(private val effect: Virtualizer) {
    private var appliedStrength: Short? = null

    fun apply(settings: AudioSettings) {
        try {
            val strength = (settings.virtualizerStrength.coerceIn(0f, 1f) * 1000f).toInt().toShort()
            if (strength != appliedStrength && effect.strengthSupported) {
                attempt { effect.setStrength(strength) }
                appliedStrength = strength
            }
            if (effect.enabled != settings.virtualizerEnabled) {
                effect.enabled = settings.virtualizerEnabled
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Updating virtualizer failed", e)
        }
    }

    fun release() = effect.release()

    companion object {
        fun create(session: Int): SpatialVirtualizer? = try {
            SpatialVirtualizer(Virtualizer(0, session))
        } catch (e: RuntimeException) {
            Log.w(TAG, "Virtualizer unavailable on session $session", e)
            null
        }

        /**
         * Virtualizer only exists as an insert effect, so on the output mix it processes every app.
         * Android discourages this but many devices still allow it.
         */
        fun createGlobal(): SpatialVirtualizer? = create(GLOBAL_SESSION)
    }
}

private inline fun attempt(block: () -> Unit) {
    try {
        block()
    } catch (e: IllegalArgumentException) {
        Log.d(TAG, "Effect property rejected", e)
    } catch (e: UnsupportedOperationException) {
        Log.d(TAG, "Effect property unsupported", e)
    }
}

private fun lerp(from: Float, to: Float, t: Float) = from + (to - from) * t

private fun ClosedFloatingPointRange<Float>.lerp(t: Float) = lerp(start, endInclusive, t)
