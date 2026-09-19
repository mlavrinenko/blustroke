package com.blustroke.app

import android.content.Context

/**
 * Persists how long each model pair takes to come up, so the Listen button can
 * fill against a prior run instead of an opaque wait.
 *
 * One entry per (streaming, second-pass) pair in the app's default
 * `SharedPreferences`, like the other preference stores. A fresh install has
 * none and fills against [defaultStartupMs]; every successful start blends its
 * observed duration in, so the estimate converges on the device's real load
 * without a probe run.
 */
class StartupTiming(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("blustroke", Context.MODE_PRIVATE)

    /** The learned duration for one pair, or null before its first success. */
    fun expectedMs(
        streamingId: String,
        secondPassId: String?,
    ): Long? = prefs.getLong(key(streamingId, secondPassId), 0L).takeIf { it > 0L }

    /** Blends one successful start's [observedMs] into the pair's estimate. */
    fun record(
        streamingId: String,
        secondPassId: String?,
        observedMs: Long,
    ) {
        val next = blendStartupMs(expectedMs(streamingId, secondPassId), observedMs)
        prefs.edit().putLong(key(streamingId, secondPassId), next).apply()
    }

    private fun key(
        streamingId: String,
        secondPassId: String?,
    ): String = "$KEY_PREFIX$streamingId|${secondPassId ?: NO_SECOND_PASS}"

    private companion object {
        const val KEY_PREFIX = "startup_ms_"
        const val NO_SECOND_PASS = ""
    }
}

/** The fixed startup cost (link, catalog, mic) the default always adds. */
const val STARTUP_BASE_MS: Long = 2_000L

/**
 * The default's per-MB rate, deliberately pessimistic: the shipped 73 MB
 * zipformer measured ~3.0 s (~41 ms/MB) on the target, and an unlearned pair
 * should err long so the bar lags a fast load rather than stalling at its
 * ceiling through a slow one.
 */
const val STARTUP_MS_PER_MB: Long = 60L

/** The shortest observation the estimate will store; a fluke start is ignored. */
const val STARTUP_MIN_MS: Long = 200L

/** The longest observation the estimate will store; a catastrophic run is clamped. */
const val STARTUP_MAX_MS: Long = 60_000L

/** A visible sliver from the first frame; not a completion claim. */
const val STARTUP_FILL_FLOOR: Float = 0.05f

/** The most time alone may claim; the phase flip finishes the bar. */
const val STARTUP_FILL_CEILING: Float = 0.95f

/**
 * The next learned duration: the first [observedMs] alone, then a quarter-weight
 * blend, so one slow start (a cold link, a busy device) cannot swing the fill.
 * The observation is clamped to a sane range first.
 */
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

/**
 * The first-run estimate for a model pair: [sizesMb] loaded at
 * [STARTUP_MS_PER_MB] plus [STARTUP_BASE_MS] of fixed startup. The rate sits
 * above the target's measured init, so an unlearned pair errs long; the first
 * successful start replaces it with the observed duration.
 */
fun defaultStartupMs(vararg sizesMb: Int): Long =
    (STARTUP_BASE_MS + sizesMb.sumOf { it.toLong() } * STARTUP_MS_PER_MB).coerceAtMost(STARTUP_MAX_MS)
