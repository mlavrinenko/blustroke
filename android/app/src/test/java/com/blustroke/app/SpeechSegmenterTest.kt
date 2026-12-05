package com.blustroke.app

import com.k2fsa.sherpa.onnx.SpeechSegment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pins [SpeechSegmenter]'s windowing with a scripted detector, so the spans
 * are tested without the native silero model or an Android runtime.
 */
class SpeechSegmenterTest {
    private companion object {
        /** One 100 ms chunk at 16 kHz, the microphone's feed. */
        const val CHUNK = SherpaSession.SAMPLE_RATE / 10

        const val DEFAULT_CAP_SECONDS = 10f
    }

    /**
     * A detector the test scripts: [speaking] is what [isSpeechDetected]
     * reports, [segments] is the closed queue the test fills, and [flush]
     * emulates sherpa's by closing the run the fake has seen so far.
     */
    private class FakeDetector(
        override val maxSpeechDuration: Float = DEFAULT_CAP_SECONDS,
    ) : SpeechDetector {
        var speaking = false

        val segments = ArrayDeque<SpeechSegment>()

        var flushes = 0
            private set

        var released = false
            private set

        private var segmentStart = -1
        private var fed = 0

        override fun acceptWaveform(samples: FloatArray) {
            if (speaking && segmentStart < 0) {
                segmentStart = fed
            }
            fed += samples.size
        }

        override fun isSpeechDetected(): Boolean = speaking

        override fun empty(): Boolean = segments.isEmpty()

        override fun front(): SpeechSegment = segments.first()

        override fun pop() {
            segments.removeFirst()
        }

        override fun flush() {
            flushes++
            if (speaking && segmentStart >= 0) {
                segments.addLast(SpeechSegment(segmentStart.toLong(), FloatArray(fed - segmentStart)))
                segmentStart = -1
                speaking = false
            }
        }

        override fun reset() {
            segments.clear()
            speaking = false
            segmentStart = -1
            fed = 0
        }

        override fun release() {
            released = true
        }

        /** Queues a segment for `[from, to)` as the detector's own close would. */
        fun emit(
            from: Int,
            to: Int,
        ) {
            segments.addLast(SpeechSegment(from.toLong(), FloatArray(to - from)))
            segmentStart = -1
        }
    }

    private fun chunk(level: Float): FloatArray = FloatArray(CHUNK) { level }

    @Test
    fun `a pause closes the run and the next run is a separate span`() {
        val detector = FakeDetector()
        val segmenter = SpeechSegmenter(detector)
        val spans = mutableListOf<AudioSpan>()

        detector.speaking = true
        repeat(3) { spans += segmenter.feed(chunk(0.5f)) }
        assertTrue(spans.isEmpty())

        detector.segments.addLast(SpeechSegment(0L, FloatArray(3 * CHUNK)))
        detector.speaking = false
        spans += segmenter.feed(chunk(0.5f))
        assertEquals(listOf(AudioSpan(0, 3L * CHUNK)), spans)

        detector.speaking = true
        detector.segments.addLast(SpeechSegment((5 * CHUNK).toLong(), FloatArray(2 * CHUNK)))
        detector.speaking = false
        spans += segmenter.feed(chunk(0.5f))
        assertEquals(listOf(AudioSpan(0, 3L * CHUNK), AudioSpan(5L * CHUNK, 7L * CHUNK)), spans)
    }

    @Test
    fun `a quiet point inside the cap's last second cuts the window early`() {
        val detector = FakeDetector(maxSpeechDuration = 2f)
        val segmenter = SpeechSegmenter(detector)
        detector.speaking = true

        val spans = mutableListOf<AudioSpan>()
        repeat(10) { spans += segmenter.feed(chunk(0.5f)) }
        assertTrue(spans.isEmpty())

        spans += segmenter.feed(chunk(0.001f))
        assertEquals(listOf(AudioSpan(0, 11L * CHUNK)), spans)
        assertEquals(1, detector.flushes)
    }

    @Test
    fun `a monologue with no quiet point is cut at the cap`() {
        val detector = FakeDetector(maxSpeechDuration = 1f)
        val segmenter = SpeechSegmenter(detector)
        detector.speaking = true

        val spans = mutableListOf<AudioSpan>()
        repeat(10) { spans += segmenter.feed(chunk(0.5f)) }
        assertEquals(listOf(AudioSpan(0, 10L * CHUNK)), spans)
        assertEquals(1, detector.flushes)
    }

    @Test
    fun `an uncapped run is never cut before silence`() {
        val detector = FakeDetector(maxSpeechDuration = SherpaSession.NO_SEGMENT_CAP_SECONDS)
        val segmenter = SpeechSegmenter(detector)
        detector.speaking = true

        val spans = mutableListOf<AudioSpan>()
        repeat(30) { index -> spans += segmenter.feed(chunk(if (index % 2 == 0) 0.5f else 0.001f)) }
        assertTrue(spans.isEmpty())
        assertEquals(0, detector.flushes)

        spans += segmenter.stop()
        assertEquals(listOf(AudioSpan(0, 30L * CHUNK)), spans)
    }

    @Test
    fun `adjacent spans slice back to exactly the fed audio`() {
        val detector = FakeDetector()
        val segmenter = SpeechSegmenter(detector)
        val audio = FloatArray(6 * CHUNK) { it.toFloat() }
        detector.speaking = true

        val spans = mutableListOf<AudioSpan>()
        for (index in 0 until 6) {
            if (index == 2) {
                detector.emit(0, 2 * CHUNK)
            }
            if (index == 4) {
                detector.emit(2 * CHUNK, 4 * CHUNK)
            }
            spans += segmenter.feed(audio.copyOfRange(index * CHUNK, (index + 1) * CHUNK))
        }
        spans += segmenter.stop()

        assertEquals(3, spans.size)
        val joined = ArrayList<Float>(audio.size)
        for (span in spans) {
            for (sample in audio.copyOfRange(span.fromSample.toInt(), span.toSample.toInt())) {
                joined.add(sample)
            }
        }
        assertEquals(audio.toList(), joined)
    }

    @Test
    fun `stop flushes the tail and release reaches the detector`() {
        val detector = FakeDetector()
        val segmenter = SpeechSegmenter(detector)
        assertEquals(emptyList(), segmenter.stop())

        segmenter.release()
        assertTrue(detector.released)
    }
}
