package com.blustroke.app

/**
 * The chunks of the segment in progress, shared by the two pass owners:
 * [DiarizationPass] and [SecondPass] cap the buffer the same way, and both
 * drain it into one array for their worker at the endpoint.
 */
internal class SegmentBuffer(
    private val maxChunks: Int = MAX_SEGMENT_CHUNKS,
) {
    companion object {
        /**
         * Most audio chunks one segment may buffer. The endpoint rule closes a
         * segment at ten seconds, so this is that plus a margin; a stuck
         * endpoint drops the oldest audio rather than growing without bound.
         */
        const val MAX_SEGMENT_CHUNKS = 120
    }

    private var chunks = ArrayList<FloatArray>()

    /** Keeps [chunk], dropping the oldest once the cap is reached. */
    fun add(chunk: FloatArray) {
        chunks.add(chunk)
        if (chunks.size > maxChunks) {
            chunks.removeAt(0)
        }
    }

    /** Forgets the buffered chunks without draining them. */
    fun clear() {
        chunks = ArrayList()
    }

    /** Takes the buffered samples in order, leaving an empty buffer. */
    fun drain(): FloatArray {
        val held = chunks
        chunks = ArrayList()
        val samples = FloatArray(held.sumOf { it.size })
        var at = 0
        for (chunk in held) {
            chunk.copyInto(samples, at)
            at += chunk.size
        }
        return samples
    }
}
