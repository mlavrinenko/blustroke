package com.blustroke.app

/**
 * Estimates the recognizer build's completion from the process's own RAM
 * climb.
 *
 * The native build reports nothing, but the catalog carries each model's peak
 * RSS measured on the target (`memory` in `model-catalog.txt`, and the two-pass
 * entries are peaks with the streaming model resident), so the growth from
 * [baselineMb] to that peak is a real measure of the load in progress. The
 * estimate is monotonic — a dip never walks the bar back — and stops short of
 * [CEILING]; only the phase flip to listening finishes it.
 */
class StartupProgress(
    private val targetMb: Double,
    private val baselineMb: Double,
) {
    private var peak = FLOOR

    /**
     * Observes this process's [rssMb] and returns the fill to draw, or null
     * when no estimate is possible: the caller sweeps instead.
     */
    fun observe(rssMb: Double): Float? {
        if (baselineMb <= 0.0 || targetMb <= baselineMb) {
            return null
        }
        if (rssMb > 0.0) {
            val climbed = ((rssMb - baselineMb) / (targetMb - baselineMb)).toFloat()
            val scaled = FLOOR + climbed * (CEILING - FLOOR)
            if (scaled > peak) {
                peak = scaled.coerceAtMost(CEILING)
            }
        }
        return peak
    }

    companion object {
        /** A visible sliver before the climb can be measured; not a completion claim. */
        const val FLOOR: Float = 0.05f

        /** The most the estimate may claim; the phase flip finishes the bar. */
        const val CEILING: Float = 0.95f
    }
}
