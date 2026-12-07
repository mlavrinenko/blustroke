package com.blustroke.app

import kotlin.math.sqrt

/**
 * The microphone's loudness, published by the capture loop for the stroke.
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
