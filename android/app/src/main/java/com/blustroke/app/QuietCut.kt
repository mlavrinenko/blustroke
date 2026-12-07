package com.blustroke.app

import kotlin.math.sqrt

/** Decides whether the newest chunk is quiet enough to close a segment early when [SegmentCap] is near. */
internal object QuietCut {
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
