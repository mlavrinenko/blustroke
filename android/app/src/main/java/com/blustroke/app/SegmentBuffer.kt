package com.blustroke.app

/** The chunks of the segment in progress, capped like the endpoint and drained into one array. */
internal class SegmentBuffer(
    private val maxSeconds: Float? = DEFAULT_MAX_SECONDS,
) {
    companion object {
        /** The pre-choice default: ten seconds. */
        const val DEFAULT_MAX_SECONDS: Float = 10f

        const val MARGIN_SECONDS: Float = 2f

        fun forCap(cap: SegmentCap): SegmentBuffer = SegmentBuffer(cap.seconds?.plus(MARGIN_SECONDS))
    }

    private var chunks = ArrayList<FloatArray>()
    private var samples = 0L

    /** Keeps [chunk], dropping the oldest once the bound is reached. */
    fun add(chunk: FloatArray) {
        chunks.add(chunk)
        samples += chunk.size
        val cap = maxSeconds?.let { (it * SherpaSession.SAMPLE_RATE).toLong() } ?: return
        while (samples > cap && chunks.size > 1) {
            samples -= chunks.removeAt(0).size
        }
    }

    /** Forgets the buffered chunks without draining them. */
    fun clear() {
        chunks = ArrayList()
        samples = 0
    }

    /** Takes the buffered samples in order, leaving an empty buffer. */
    fun drain(): FloatArray {
        val held = chunks
        chunks = ArrayList()
        samples = 0
        val out = FloatArray(held.sumOf { it.size })
        var at = 0
        for (chunk in held) {
            chunk.copyInto(out, at)
            at += chunk.size
        }
        return out
    }
}
