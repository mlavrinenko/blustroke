package com.blustroke.app

/**
 * A bounded ring of the most recent audio, held by the diarization pass as its
 * rolling window: each endpoint diarizes the last [WINDOW_SECONDS][DiarizationPass.WINDOW_SECONDS]
 * of speech rather than one short segment.
 *
 * The buffer is bounded by [maxSeconds]; once it is full the oldest chunks are
 * dropped and [baseSeconds] records how much audio that is, so a snapshot's
 * times can be shifted back onto the session clock instead of restarting at
 * zero. Pure, so the JVM tests pin the bound and the offset without a device.
 */
internal class SessionAudio(
    private val maxSeconds: Float,
    private val sampleRate: Int = SherpaSession.SAMPLE_RATE,
) {
    private val chunks = ArrayDeque<FloatArray>()
    private var samples = 0L
    private var dropped = 0L

    /** The session time, in seconds, where [snapshot]'s audio starts. */
    val baseSeconds: Float
        get() = dropped.toFloat() / sampleRate

    /** The audio kept, in seconds; never more than [maxSeconds]. */
    fun seconds(): Float = samples.toFloat() / sampleRate

    fun isEmpty(): Boolean = samples == 0L

    /** Keeps [chunk], dropping the oldest audio once the bound is reached. */
    fun append(chunk: FloatArray) {
        if (chunk.isEmpty()) {
            return
        }
        chunks.addLast(chunk)
        samples += chunk.size
        val cap = (maxSeconds * sampleRate).toLong()
        while (samples > cap && chunks.size > 1) {
            val first = chunks.removeFirst()
            samples -= first.size
            dropped += first.size
        }
    }

    /** The buffered audio as one array, or an empty one when nothing was kept. */
    fun snapshot(): FloatArray {
        val out = FloatArray(samples.toInt())
        var at = 0
        for (chunk in chunks) {
            chunk.copyInto(out, at)
            at += chunk.size
        }
        return out
    }

    /** Releases the audio; the next session starts at time zero. */
    fun clear() {
        chunks.clear()
        samples = 0L
        dropped = 0L
    }
}
