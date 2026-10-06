package com.blustroke.app

import android.content.Context

/**
 * One run's numbers: the real-time factor the recognizer ran at and the peak
 * resident set the run reached.
 */
data class ModelMeasurement(
    val rtf: Double,
    val peakRssMb: Double,
)

/**
 * The two sources this phone can have for one model: [live] is a real
 * dictation session (what the app actually costs while listening) and [probe]
 * is a WAV probe run (the model fed as fast as it consumes it, the catalog's
 * own condition). Either may be absent.
 */
data class ModelMeasurements(
    val live: ModelMeasurement? = null,
    val probe: ModelMeasurement? = null,
)

/**
 * Persists the numbers this phone measured per model, so a Models row can show
 * the device's own RTF and peak RSS instead of the catalog's one-off reference.
 *
 * One entry per catalog model id per source in the app's default
 * `SharedPreferences`, like the other stores. The first RTF observation is
 * stored alone; later ones blend a quarter at a time ([blendRtf]), so one busy
 * session cannot swing the row. Peak RSS is a watermark ([blendPeakRss]).
 */
class MeasuredModels(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("blustroke", Context.MODE_PRIVATE)

    /** Both sources for [modelId], each null before its first run. */
    fun get(modelId: String): ModelMeasurements =
        ModelMeasurements(
            live = read(KEY_LIVE_RTF, KEY_LIVE_RSS, modelId),
            probe = read(KEY_PROBE_RTF, KEY_PROBE_RSS, modelId),
        )

    /** Every model this phone has measured, keyed by model id. */
    fun all(): Map<String, ModelMeasurements> =
        prefs.all.keys
            .mapNotNull { key ->
                val id =
                    when {
                        key.startsWith(KEY_LIVE_RTF) -> key.removePrefix(KEY_LIVE_RTF)
                        key.startsWith(KEY_PROBE_RTF) -> key.removePrefix(KEY_PROBE_RTF)
                        else -> return@mapNotNull null
                    }
                id.takeIf { it.isNotEmpty() }
            }.distinct()
            .associateWith { get(it) }

    /** Blends one live session's [rtf] and peak [peakRssMb] into [modelId]. */
    fun record(
        modelId: String,
        rtf: Double,
        peakRssMb: Double,
    ) = write(KEY_LIVE_RTF, KEY_LIVE_RSS, modelId, rtf, peakRssMb)

    /** Blends one WAV probe's [rtf] and peak [peakRssMb] into [modelId]. */
    fun recordProbe(
        modelId: String,
        rtf: Double,
        peakRssMb: Double,
    ) = write(KEY_PROBE_RTF, KEY_PROBE_RSS, modelId, rtf, peakRssMb)

    private fun read(
        rtfKey: String,
        rssKey: String,
        modelId: String,
    ): ModelMeasurement? {
        val rtf = prefs.getFloat(rtfKey + modelId, 0f).toDouble()
        if (rtf <= 0.0) return null
        return ModelMeasurement(rtf, prefs.getFloat(rssKey + modelId, 0f).toDouble())
    }

    private fun write(
        rtfKey: String,
        rssKey: String,
        modelId: String,
        rtf: Double,
        peakRssMb: Double,
    ) {
        if (modelId.isEmpty() || rtf <= 0.0) return
        val previous = read(rtfKey, rssKey, modelId)
        prefs
            .edit()
            .putFloat(rtfKey + modelId, blendRtf(previous?.rtf, rtf).toFloat())
            .putFloat(rssKey + modelId, blendPeakRss(previous?.peakRssMb, peakRssMb).toFloat())
            .apply()
    }

    private companion object {
        const val KEY_LIVE_RTF = "measured_rtf_"
        const val KEY_LIVE_RSS = "measured_rss_"
        const val KEY_PROBE_RTF = "probe_rtf_"
        const val KEY_PROBE_RSS = "probe_rss_"
    }
}

/** The lowest RTF worth storing; below it the run measured nothing. */
const val RTF_MIN: Double = 0.01

/** The highest RTF worth storing; slower than this is a broken measurement. */
const val RTF_MAX: Double = 10.0

/** The highest peak RSS worth storing, in MB. */
const val RSS_MAX_MB: Double = 4096.0

/**
 * The next learned RTF: the first observation alone, then a quarter-weight
 * blend, so one busy run cannot swing the row. The observation is clamped to a
 * sane range first.
 */
fun blendRtf(
    previous: Double?,
    observed: Double,
): Double {
    val next = observed.coerceIn(RTF_MIN, RTF_MAX)
    val prior = previous?.takeIf { it > 0.0 } ?: return next
    return (prior * 3 + next) / 4
}

/** The peak RSS watermark: a higher reading replaces the stored one. */
fun blendPeakRss(
    previousMb: Double?,
    observedMb: Double,
): Double = maxOf(previousMb ?: 0.0, observedMb.coerceIn(0.0, RSS_MAX_MB))
