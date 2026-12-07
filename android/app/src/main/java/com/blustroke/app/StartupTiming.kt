package com.blustroke.app

import android.content.Context

/** Persists how long each model takes to come up, so the Listen button can fill against a prior run instead of an opaque wait. */
class StartupTiming(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("blustroke", Context.MODE_PRIVATE)

    /** The learned duration for one model, or null before its first success. */
    fun expectedMs(streamingId: String): Long? = prefs.getLong(key(streamingId), 0L).takeIf { it > 0L }

    /** Blends one successful start's [observedMs] into the model's estimate. */
    fun record(
        streamingId: String,
        observedMs: Long,
    ) {
        val next = blendStartupMs(expectedMs(streamingId), observedMs)
        prefs.edit().putLong(key(streamingId), next).apply()
    }

    private fun key(streamingId: String): String = "$KEY_PREFIX$streamingId"

    private companion object {
        const val KEY_PREFIX = "startup_ms_"
    }
}

/** The fixed startup cost (link, catalog, mic) the default always adds. */
const val STARTUP_BASE_MS: Long = 2_000L

const val STARTUP_MS_PER_MB: Long = 60L

/** The shortest observation the estimate will store; a fluke start is ignored. */
const val STARTUP_MIN_MS: Long = 200L

/** The longest observation the estimate will store; a catastrophic run is clamped. */
const val STARTUP_MAX_MS: Long = 60_000L

/** A visible sliver from the first frame; not a completion claim. */
const val STARTUP_FILL_FLOOR: Float = 0.05f

/** The most time alone may claim; the phase flip finishes the bar. */
const val STARTUP_FILL_CEILING: Float = 0.95f

fun blendStartupMs(
    previousMs: Long?,
    observedMs: Long,
): Long {
    val observed = observedMs.coerceIn(STARTUP_MIN_MS, STARTUP_MAX_MS)
    val previous = previousMs?.takeIf { it > 0L } ?: return observed
    return (previous * 3 + observed) / 4
}

/** The learned-duration fill: elapsed over expected, floored and capped. */
fun startupFill(
    elapsedMs: Long,
    expectedMs: Long,
): Float = (elapsedMs.toFloat() / expectedMs.coerceAtLeast(1L)).coerceIn(STARTUP_FILL_FLOOR, STARTUP_FILL_CEILING)

fun defaultStartupMs(vararg sizesMb: Int): Long =
    (STARTUP_BASE_MS + sizesMb.sumOf { it.toLong() } * STARTUP_MS_PER_MB).coerceAtMost(STARTUP_MAX_MS)
