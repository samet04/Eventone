package com.example.equalizer.dsp

/** Character of the reverb. Size and mix still scale within each room. */
enum class HallRoom { ROOM, HALL, PLATE, CATHEDRAL }

/** Complete user configuration. Pure data, so it can be tested and persisted without Android. */
data class AudioSettings(
    val enabled: Boolean = false,

    val eqEnabled: Boolean = true,
    /** Both channels while [eqLinked], otherwise only the left one. */
    val eqGainsDb: List<Float> = flatEq(),
    /** When false, the right channel uses [eqGainsRightDb]. */
    val eqLinked: Boolean = true,
    val eqGainsRightDb: List<Float> = flatEq(),

    /** Lowers the input by the highest boost of the curve, so that boosts cannot clip. */
    val autoPreamp: Boolean = true,

    val loudnessEnabled: Boolean = false,
    /** 0..1, scales the ISO 226 compensation. */
    val loudnessAmount: Float = 1f,

    val attenuatorEnabled: Boolean = false,
    /** 0..[MAX_ATTENUATION_DB], amount of level reduction. */
    val attenuationDb: Float = 6f,

    val limiterEnabled: Boolean = true,
    /** [MIN_LIMITER_THRESHOLD_DB]..0 */
    val limiterThresholdDb: Float = -1f,

    val balanceEnabled: Boolean = false,
    /** -1 = left only, 0 = centre, +1 = right only. */
    val balance: Float = 0f,

    val bassEnabled: Boolean = false,
    /** 0..[MAX_BASS_GAIN_DB] */
    val bassGainDb: Float = 6f,
    /** [MIN_BASS_FREQUENCY_HZ]..[MAX_BASS_FREQUENCY_HZ], shelf corner. */
    val bassFrequencyHz: Float = 90f,

    val trebleEnabled: Boolean = false,
    /** 0..[MAX_TREBLE_GAIN_DB] */
    val trebleGainDb: Float = 4f,
    /** [MIN_TREBLE_FREQUENCY_HZ]..[MAX_TREBLE_FREQUENCY_HZ], shelf corner. */
    val trebleFrequencyHz: Float = 6000f,

    val compressorEnabled: Boolean = false,
    /** 0..1, gentle levelling to strong night mode. */
    val compressorAmount: Float = 0.5f,

    /** Slow levelling that evens out loud and quiet songs without touching their inner dynamics. */
    val levelerEnabled: Boolean = false,
    /** 0..1 */
    val levelerAmount: Float = 0.5f,

    val dynamicBassEnabled: Boolean = false,
    /** 0..[MAX_DYNAMIC_BASS_DB], boost of quiet bass. */
    val dynamicBassDb: Float = 6f,

    val gateEnabled: Boolean = false,
    /** [MIN_GATE_THRESHOLD_DB]..[MAX_GATE_THRESHOLD_DB] */
    val gateThresholdDb: Float = -60f,

    val hallEnabled: Boolean = false,
    val hallRoom: HallRoom = HallRoom.HALL,
    /** 0..1, small to large room. */
    val hallSize: Float = 0.5f,
    /** 0..1, amount of reverberated signal. */
    val hallMix: Float = 0.35f,

    val virtualizerEnabled: Boolean = false,
    /** 0..1 */
    val virtualizerStrength: Float = 0.5f,

    /** Headphone correction, e.g. imported from AutoEQ. */
    val correctionEnabled: Boolean = false,
    val correctionName: String = "",
    /** Gain per [ResponseCurve.ENGINE_FREQUENCIES], or empty if nothing was imported. */
    val correctionDb: List<Float> = emptyList(),

    /** Personal correction from the hearing test. */
    val hearingEnabled: Boolean = false,
    /** 0..1 */
    val hearingAmount: Float = 1f,
    /** Threshold in dBFS per [HearingProfile.FREQUENCIES], or empty if not measured. */
    val hearingLeftDb: List<Float> = emptyList(),
    val hearingRightDb: List<Float> = emptyList(),
) {
    val hasCorrection get() = correctionDb.size == ResponseCurve.ENGINE_FREQUENCIES.size
    val hasHearingProfile
        get() = hearingLeftDb.size == HearingProfile.FREQUENCIES.size &&
            hearingRightDb.size == HearingProfile.FREQUENCIES.size

    /** All processing off, used to compare against the original sound. */
    fun bypassed() = AudioSettings(
        enabled = enabled,
        eqEnabled = false,
        autoPreamp = false,
        limiterEnabled = false,
    )

    companion object {
        const val MAX_EQ_GAIN_DB = 12f
        const val MAX_ATTENUATION_DB = 40f
        const val MIN_LIMITER_THRESHOLD_DB = -24f
        const val MAX_BASS_GAIN_DB = 15f
        const val MIN_BASS_FREQUENCY_HZ = 40f
        const val MAX_BASS_FREQUENCY_HZ = 160f
        const val MAX_TREBLE_GAIN_DB = 12f
        const val MIN_TREBLE_FREQUENCY_HZ = 2000f
        const val MAX_TREBLE_FREQUENCY_HZ = 12000f
        const val MAX_DYNAMIC_BASS_DB = 12f
        const val MIN_GATE_THRESHOLD_DB = -80f
        const val MAX_GATE_THRESHOLD_DB = -30f

        /** The ten octave faders shown to the user. */
        val EQ_FREQUENCIES = floatArrayOf(
            31.25f, 62.5f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f,
        )

        fun flatEq() = List(EQ_FREQUENCIES.size) { 0f }
    }
}
