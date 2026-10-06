package com.blustroke.app

import kotlin.math.sqrt

/**
 * Decides whether the newest audio chunk is a quiet point to close a segment
 * at early, when the configured [SegmentCap] is near: a chunk at or below the
 * [FLOOR_RMS] that no chunk in the lookback [WINDOW_CHUNKS] was quieter than.
 * Moving the cap's cut there keeps a word whole that a hard cut would split;
 * when no such point arrives, the recognizer's own cap stays the fallback.
 *
 * Pure over per-chunk RMS energies, so a JVM test pins the rule without a
 * recognizer. The floor is a heuristic: speech in a normal room sits well
 * above it, and a noisier room simply falls back to the hard cap.
 */
internal object QuietCut {
    /**
     * The chunks a cut looks back over: one second at the service's 100 ms
     * feeds ([DictationService.CHUNK_SAMPLES]).
     */
    const val WINDOW_CHUNKS: Int = 10

    /** The seconds before the cap in which a quiet point may move the cut. */
    const val LOOKBACK_SECONDS: Float = 1f

    /** At or below this RMS a chunk counts as quiet. */
    const val FLOOR_RMS: Float = 0.01f

    /** The RMS of [chunk]; zero for an empty one. */
    fun energy(chunk: FloatArray): Float {
        if (chunk.isEmpty()) {
            return 0f
        }
        var sum = 0.0
        for (sample in chunk) {
            sum += sample.toDouble() * sample
        }
        return sqrt(sum / chunk.size).toFloat()
    }

    /**
     * True when the newest of [energies] is at or below [floor] and is the
     * quietest of the last [window] entries. A tie keeps the newest chunk, so
     * the cut lands as late as the quiet stretch allows.
     */
    fun isCutPoint(
        energies: List<Float>,
        floor: Float = FLOOR_RMS,
        window: Int = WINDOW_CHUNKS,
    ): Boolean {
        val last = energies.lastOrNull() ?: return false
        if (last > floor) {
            return false
        }
        val from = maxOf(0, energies.size - window)
        for (index in from until energies.size - 1) {
            if (energies[index] < last) {
                return false
            }
        }
        return true
    }
}
