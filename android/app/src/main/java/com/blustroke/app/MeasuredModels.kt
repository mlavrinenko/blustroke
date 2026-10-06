package com.blustroke.app

import android.content.Context

/**
 * What this phone measured for one model: the real-time factor its recognizer
 * ran at and the peak resident set the run reached.
 */
data class ModelMeasurement(
    val rtf: Double,
    val peakRssMb: Double,
)

/**
 * Persists the numbers this phone measured per model, so a Models row can show
 * the device's own RTF and peak RSS instead of the catalog's one-off reference.
 *
 * One entry per catalog model id in the app's default `SharedPreferences`, like
 * the other stores. The first RTF observation is stored alone; later ones blend
 * a quarter at a time ([blendRtf]), so one busy session cannot swing the row.
 * Peak RSS is a watermark ([blendPeakRss]).
 */
class MeasuredModels(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("blustroke", Context.MODE_PRIVATE)

    /** This phone's measurement for [modelId], or null before its first run. */
    fun get(modelId: String): ModelMeasurement? {
        val rtf = prefs.getFloat(KEY_RTF + modelId, 0f).toDouble()
        if (rtf <= 0.0) return null
        return ModelMeasurement(rtf, prefs.getFloat(KEY_RSS + modelId, 0f).toDouble())
    }

    /** Every model this phone has measured, keyed by model id. */
    fun all(): Map<String, ModelMeasurement> =
        prefs.all.keys
            .filter { it.startsWith(KEY_RTF) }
            .mapNotNull { key ->
                key
                    .removePrefix(KEY_RTF)
                    .takeIf { it.isNotEmpty() }
                    ?.let { id -> get(id)?.let { id to it } }
            }.toMap()

    /** Blends one run's [rtf] and peak [peakRssMb] into [modelId]'s entry. */
    fun record(
        modelId: String,
        rtf: Double,
        peakRssMb: Double,
    ) {
        if (modelId.isEmpty() || rtf <= 0.0) return
        val previous = get(modelId)
        prefs
            .edit()
            .putFloat(KEY_RTF + modelId, blendRtf(previous?.rtf, rtf).toFloat())
            .putFloat(KEY_RSS + modelId, blendPeakRss(previous?.peakRssMb, peakRssMb).toFloat())
            .apply()
    }

    private companion object {
        const val KEY_RTF = "measured_rtf_"
        const val KEY_RSS = "measured_rss_"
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
