package com.example.equalizer.dsp

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

enum class Channel { LEFT, RIGHT }

/** One band of the multiband compressor, in the units of DynamicsProcessing.MbcBand. */
data class MbcBandPlan(
    val cutoffHz: Float,
    val attackMs: Float,
    val releaseMs: Float,
    val ratio: Float,
    val thresholdDb: Float,
    val kneeDb: Float,
    val gateThresholdDb: Float,
    val expanderRatio: Float,
    val preGainDb: Float,
    val postGainDb: Float,
)

/** Parameters for the DynamicsProcessing chain: input gain -> EQ -> compressor -> limiter. */
data class EnginePlan(
    val leftBandGainsDb: FloatArray,
    val rightBandGainsDb: FloatArray,
    /** Includes attenuator, balance and [preampDb]. */
    val leftGainDb: Float,
    val rightGainDb: Float,
    val preampDb: Float,
    val mbcBands: List<MbcBandPlan>,
    val limiterEnabled: Boolean,
    val limiterThresholdDb: Float,
) {
    /** Kept for callers that do not care about separate channels. */
    val bandGainsDb get() = leftBandGainsDb
}

/**
 * Graphic EQ, Equal Loudness, Bass and Treble Booster, headphone correction and hearing profile are
 * all frequency-dependent gains, so they are summed into one curve per channel. The engine then
 * needs a single EQ stage and the UI can display exactly what the engine applies.
 */
object ResponseCurve {
    private const val MAX_TOTAL_GAIN_DB = 30f
    private const val SILENT_CHANNEL_DB = -80f
    private const val TOP_BAND_CUTOFF_HZ = 20000f

    /** ISO third-octave centres. 31 bands stay below the 32-band limit of the Android effect. */
    val ENGINE_FREQUENCIES = floatArrayOf(
        20f, 25f, 31.5f, 40f, 50f, 63f, 80f, 100f, 125f, 160f, 200f, 250f, 315f, 400f, 500f, 630f,
        800f, 1000f, 1250f, 1600f, 2000f, 2500f, 3150f, 4000f, 5000f, 6300f, 8000f, 10000f,
        12500f, 16000f, 20000f,
    )

    /** Upper edge of each engine band: the geometric mean to the next centre frequency. */
    val ENGINE_CUTOFFS = FloatArray(ENGINE_FREQUENCIES.size) { i ->
        if (i == ENGINE_FREQUENCIES.lastIndex) TOP_BAND_CUTOFF_HZ
        else sqrt(ENGINE_FREQUENCIES[i] * ENGINE_FREQUENCIES[i + 1])
    }

    private val ENGINE_FREQUENCIES_D = ENGINE_FREQUENCIES.toDoubles()
    private val EQ_FREQUENCIES_D = AudioSettings.EQ_FREQUENCIES.toDoubles()
    private val HEARING_FREQUENCIES_D = HearingProfile.FREQUENCIES.toDoubles()

    /** Total gain in dB at each of [frequencies] for one [channel]. */
    fun gainsDb(
        settings: AudioSettings,
        volumeFraction: Float,
        frequencies: FloatArray,
        channel: Channel = Channel.LEFT,
    ): FloatArray {
        val attenuation = if (settings.attenuatorEnabled) settings.attenuationDb else 0f
        val loudness = if (settings.loudnessEnabled) {
            EqualLoudness.compensationTable(
                EqualLoudness.listeningPhon(volumeFraction, attenuation),
            )
        } else {
            null
        }
        val eqGains = when {
            channel == Channel.RIGHT && !settings.eqLinked -> settings.eqGainsRightDb
            else -> settings.eqGainsDb
        }.toDoubles()
        val correction = if (settings.correctionEnabled && settings.hasCorrection) {
            settings.correctionDb.toDoubles()
        } else {
            null
        }
        val hearing = if (settings.hearingEnabled && settings.hasHearingProfile) {
            val (left, right) = HearingProfile.correction(settings.hearingLeftDb, settings.hearingRightDb)
            if (channel == Channel.LEFT) left else right
        } else {
            null
        }

        return FloatArray(frequencies.size) { i ->
            val f = frequencies[i].toDouble()
            var gain = 0.0
            if (settings.eqEnabled) gain += interpolateLogFrequency(EQ_FREQUENCIES_D, eqGains, f)
            if (loudness != null) {
                gain += settings.loudnessAmount *
                    interpolateLogFrequency(EqualLoudness.FREQUENCIES, loudness, f)
            }
            if (settings.bassEnabled) {
                gain += lowShelfDb(f, settings.bassFrequencyHz.toDouble(), settings.bassGainDb.toDouble())
            }
            if (settings.trebleEnabled) {
                gain += highShelfDb(
                    f, settings.trebleFrequencyHz.toDouble(), settings.trebleGainDb.toDouble(),
                )
            }
            if (correction != null) gain += interpolateLogFrequency(ENGINE_FREQUENCIES_D, correction, f)
            if (hearing != null) {
                gain += settings.hearingAmount *
                    interpolateLogFrequency(HEARING_FREQUENCIES_D, hearing, f)
            }
            gain.toFloat().coerceIn(-MAX_TOTAL_GAIN_DB, MAX_TOTAL_GAIN_DB)
        }
    }

    /** Level reduction that keeps the highest boost of both curves at 0 dB. */
    fun preampDb(left: FloatArray, right: FloatArray): Float =
        -maxOf(left.max(), right.max(), 0f)

    fun enginePlan(settings: AudioSettings, volumeFraction: Float): EnginePlan {
        val left = gainsDb(settings, volumeFraction, ENGINE_FREQUENCIES, Channel.LEFT)
        val right = gainsDb(settings, volumeFraction, ENGINE_FREQUENCIES, Channel.RIGHT)
        val preamp = if (settings.autoPreamp) preampDb(left, right) else 0f
        val attenuation = if (settings.attenuatorEnabled) -settings.attenuationDb else 0f
        val balance = if (settings.balanceEnabled) settings.balance else 0f
        return EnginePlan(
            leftBandGainsDb = left,
            rightBandGainsDb = right,
            leftGainDb = attenuation + preamp + balanceTrimDb(maxOf(balance, 0f)),
            rightGainDb = attenuation + preamp + balanceTrimDb(maxOf(-balance, 0f)),
            preampDb = preamp,
            mbcBands = Dynamics.bands(settings),
            limiterEnabled = settings.limiterEnabled,
            limiterThresholdDb = settings.limiterThresholdDb,
        )
    }

    /** Half the gain is reached at [cornerHz]; the shelf fades out above it. */
    private fun lowShelfDb(frequencyHz: Double, cornerHz: Double, gainDb: Double): Double =
        gainDb / (1.0 + (frequencyHz / cornerHz).pow(2))

    /** Half the gain is reached at [cornerHz]; the shelf fades out below it. */
    private fun highShelfDb(frequencyHz: Double, cornerHz: Double, gainDb: Double): Double =
        gainDb / (1.0 + (cornerHz / frequencyHz).pow(2))

    /** Level reduction of the channel opposite to the balance direction, [amount] in 0..1. */
    private fun balanceTrimDb(amount: Float): Float {
        val linear = 1f - abs(amount)
        return if (linear <= 0f) SILENT_CHANNEL_DB
        else (20f * log10(linear)).coerceAtLeast(SILENT_CHANNEL_DB)
    }
}
