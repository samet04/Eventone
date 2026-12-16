package com.example.equalizer.dsp

/**
 * Compressor, Dynamic Bass and Noise Gate all live in the multiband compressor stage of
 * DynamicsProcessing. Its band count is fixed when the effect is created, so the three bands always
 * exist and are made neutral (ratio 1, no gain) when nothing uses them.
 */
object Dynamics {
    /** Upper edge of the bass, mid and treble band. */
    val CROSSOVERS_HZ = floatArrayOf(150f, 4000f, 20000f)
    const val BASS_BAND = 0

    private const val NEUTRAL_GATE_DB = -90f
    private const val GATE_EXPANDER_RATIO = 3f

    /** Share of the static gain reduction that is given back as make-up gain. */
    private const val MAKEUP_FRACTION = 0.35f

    private const val DYNAMIC_BASS_THRESHOLD_DB = -24f
    private const val DYNAMIC_BASS_RATIO = 3f

    private const val LEVELER_ATTACK_MS = 1500f
    private const val LEVELER_RELEASE_MS = 5000f

    fun bands(settings: AudioSettings): List<MbcBandPlan> =
        CROSSOVERS_HZ.mapIndexed { band, cutoff -> band(settings, band, cutoff) }

    /** True if any of the dynamic effects changes the signal. */
    fun isActive(settings: AudioSettings) = settings.compressorEnabled ||
        settings.levelerEnabled || settings.dynamicBassEnabled || settings.gateEnabled

    private fun band(settings: AudioSettings, band: Int, cutoff: Float): MbcBandPlan {
        var attack = 10f
        var release = 150f
        var ratio = 1f
        var threshold = 0f
        var knee = 0f
        var preGain = 0f
        var postGain = 0f

        if (settings.dynamicBassEnabled && band == BASS_BAND) {
            // Quiet bass gets the full boost, loud bass is compressed back towards its original
            // level, so the boost cannot make the woofer distort at high volume.
            preGain = settings.dynamicBassDb
            threshold = DYNAMIC_BASS_THRESHOLD_DB
            ratio = DYNAMIC_BASS_RATIO
            knee = 6f
            attack = 20f
            release = 200f
        }
        val shapedByBass = settings.dynamicBassEnabled && band == BASS_BAND
        if (settings.levelerEnabled && !settings.compressorEnabled) {
            // Seconds instead of milliseconds: the gain follows the loudness of the whole song, not
            // of single beats, so a loud master is turned down without squashing its dynamics.
            val amount = settings.levelerAmount.coerceIn(0f, 1f)
            val levelThreshold = lerp(-16f, -30f, amount)
            val levelRatio = lerp(1.5f, 3f, amount)
            if (!shapedByBass) {
                threshold = levelThreshold
                ratio = levelRatio
                knee = 10f
                attack = LEVELER_ATTACK_MS
                release = LEVELER_RELEASE_MS
            }
            // Same make-up on every band, so the tonal balance stays as it is.
            postGain = MAKEUP_FRACTION * -levelThreshold * (1f - 1f / levelRatio)
        }
        // The compressor is the faster and stronger form of the same thing and replaces it.
        if (settings.compressorEnabled) {
            val amount = settings.compressorAmount.coerceIn(0f, 1f)
            val compThreshold = lerp(-10f, -36f, amount)
            val compRatio = lerp(1.5f, 5f, amount)
            threshold = minOf(threshold, compThreshold)
            ratio = maxOf(ratio, compRatio)
            knee = 8f
            attack = 15f
            release = 250f
            postGain = MAKEUP_FRACTION * -compThreshold * (1f - 1f / compRatio)
        }
        val gate = if (settings.gateEnabled) settings.gateThresholdDb else NEUTRAL_GATE_DB
        val expander = if (settings.gateEnabled) GATE_EXPANDER_RATIO else 1f

        return MbcBandPlan(
            cutoffHz = cutoff,
            attackMs = attack,
            releaseMs = release,
            ratio = ratio,
            thresholdDb = threshold,
            kneeDb = knee,
            gateThresholdDb = gate,
            expanderRatio = expander,
            preGainDb = preGain,
            postGainDb = postGain,
        )
    }

    private fun lerp(from: Float, to: Float, t: Float) = from + (to - from) * t
}
