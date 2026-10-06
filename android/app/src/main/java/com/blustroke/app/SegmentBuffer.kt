package com.blustroke.app

/**
 * The chunks of the segment in progress, shared by the two pass owners:
 * [DiarizationPass] and [SecondPass] cap the buffer the same way, and both
 * drain it into one array for their worker at the endpoint.
 *
 * The bound is in seconds, not chunks, so the same [SegmentCap] the endpoint
 * runs under also decides how much audio an offline pass may hold; past the
 * bound the oldest audio is dropped rather than growing without bound. A null
 * bound keeps the whole utterance.
 */
internal class SegmentBuffer(
    private val maxSeconds: Float? = DEFAULT_MAX_SECONDS,
) {
    companion object {
        /** The pre-choice default: ten seconds. */
        const val DEFAULT_MAX_SECONDS: Float = 10f

        /**
         * Extra audio kept past the cap. The endpoint fires at the cap, so the
         * margin is headroom for a late drain, not a second segment.
         */
        const val MARGIN_SECONDS: Float = 2f

        /**
         * A buffer sized for [cap]: the cap plus [MARGIN_SECONDS], unbounded
         * when [SegmentCap.UNTIL_PAUSE] leaves only silence to close a segment.
         */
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
