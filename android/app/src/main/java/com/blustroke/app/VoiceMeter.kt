package com.blustroke.app

import kotlin.math.sqrt

/**
 * The microphone's loudness, published by the capture loop for the stroke.
 *
 * The audio thread writes [level] and the UI reads it; there is no listener
 * list and no main-thread hop, because the stroke samples it once per frame and
 * a missed sample is invisible. [level] is a normalised `0..1` loudness, not
 * raw RMS: the mapping lives in [normalize] so the JVM tests can pin it without
 * a microphone.
 */
object VoiceMeter {
    /** The current loudness, `0..1`; zero when nothing is being captured. */
    @Volatile
    var level: Float = 0f
        private set

    /** Publishes one block's loudness. Called from the capture thread. */
    fun publish(value: Float) {
        level = value.coerceIn(0f, 1f)
    }

    /** Drops the level when capture stops, so the stroke settles at once. */
    fun reset() {
        level = 0f
    }

    /**
     * Maps a block of 16-bit samples to `0..1` on a decibel scale.
     *
     * A linear RMS reading spends most of its range on the loudest syllable and
     * leaves ordinary speech near zero, which draws a flat line. Decibels from
     * [FLOOR_DB] to 0 spread speech across the whole stroke: a quiet room sits
     * at the bottom, a normal voice fills the middle, a shout reaches the top.
     */
    fun normalize(
        samples: ShortArray,
        offset: Int,
        count: Int,
    ): Float {
        if (count <= 0) {
            return 0f
        }
        var sum = 0.0
        for (i in offset until offset + count) {
            val v = samples[i] / 32768.0
            sum += v * v
        }
        val rms = sqrt(sum / count)
        if (rms <= 0.0) {
            return 0f
        }
        val db = 20.0 * kotlin.math.log10(rms)
        return ((db - FLOOR_DB) / -FLOOR_DB).toFloat().coerceIn(0f, 1f)
    }

    /** Below this the room is silent; the stroke's floor. */
    const val FLOOR_DB: Double = -60.0
}
