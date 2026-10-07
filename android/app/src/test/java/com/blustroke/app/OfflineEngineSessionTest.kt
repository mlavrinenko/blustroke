package com.blustroke.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The offline engine's seam against the service: a decoded window arrives as
 * an endpoint step, windows commit in order with one separating space, the
 * link state is fixed where the window began, and Clear/Undo empty the
 * transcript. A real [OfflineQueue] runs its worker, so the tests poll the
 * engine as the service's mic loop does.
 */
class OfflineEngineSessionTest {
    /** A decoder that hands out canned texts in call order. */
    private class FakeDecoder(
        private val texts: List<String>,
    ) : OfflineDecoder {
        private var at = 0

        override fun transcribe(samples: FloatArray): OfflineResult {
            val text = texts.getOrElse(at++) { "" }
            val words = listOf(RecognizedWord(text, 0f, samples.size / 16000f))
            return OfflineResult(text, words)
        }

        override fun release() = Unit
    }

    /** A 0.5 s cap closes every five 100 ms chunks with no VAD at all. */
    private fun engine(
        texts: List<String>,
        linked: () -> Boolean = { true },
    ): OfflineEngineSession {
        val session =
            OfflineEngineSession(
                decoder = FakeDecoder(texts),
                segmenter = SpeechSegmenter(CapSpeechDetector(0.5f)),
                memory = SessionAudio(5f),
                clock = { 0L },
            )
        session.begin(
            spanAudio = SpanAudio { null },
            linkNow = linked,
            onDecode = { _, _ -> },
            useRecording = { false },
        )
        return session
    }

    /** Feeds full silent chunks until [feed] closes a window, or fails. */
    private fun awaitEndpoint(
        session: OfflineEngineSession,
        chunks: Int = 40,
    ): Recognition {
        repeat(chunks) {
            val recognition = session.feed(FloatArray(1600) { 0.1f })
            if (recognition.endpoint && recognition.segment.isNotEmpty()) {
                return recognition
            }
            Thread.sleep(2)
        }
        error("no decoded window within $chunks chunks")
    }

    @Test
    fun `a decoded window arrives as an endpoint step`() {
        val session = engine(listOf("HELLO WORLD"))
        val recognition = awaitEndpoint(session)
        assertTrue(recognition.endpoint)
        assertEquals("Hello world", recognition.display)
        assertEquals("Hello world", recognition.segment)
        assertEquals(1, session.displayWords().size)
        assertFalse(session.holdsPartial)
    }

    @Test
    fun `windows commit in order with one separating space`() {
        val session = engine(listOf("ONE", "TWO TWO"))
        assertEquals("One", awaitEndpoint(session).display)
        val second = awaitEndpoint(session)
        assertEquals("One two two", second.display)
        // The separator is part of the tail, exactly as the streaming session
        // hands it to the sender.
        assertEquals(" two two", second.segment)
        assertEquals(2, session.displayWords().size)
    }

    /** Blocks the first decode until released, so a link flip is deterministic. */
    private class BlockingFirstDecoder(
        private val gate: java.util.concurrent.CountDownLatch,
    ) : OfflineDecoder {
        private var first = true

        override fun transcribe(samples: FloatArray): OfflineResult {
            if (first) {
                first = false
                gate.await()
            }
            return OfflineResult("WINDOW")
        }

        override fun release() = Unit
    }

    @Test
    fun `eligibility is fixed where the window began`() {
        val gate = java.util.concurrent.CountDownLatch(1)
        val session =
            OfflineEngineSession(
                decoder = BlockingFirstDecoder(gate),
                segmenter = SpeechSegmenter(CapSpeechDetector(0.5f)),
                memory = SessionAudio(5f),
                clock = { 0L },
            )
        var linked = false
        session.begin(SpanAudio { null }, { linked }, { _, _ -> }, { false })
        repeat(5) { session.feed(FloatArray(1600) { 0.1f }) }
        linked = true
        gate.countDown()
        val down = awaitResult(session)
        assertFalse(down.eligible!!)
        val up = awaitEndpoint(session)
        assertTrue(up.eligible!!)
    }

    /** Polls with empty chunks until a decoded window lands. */
    private fun awaitResult(session: OfflineEngineSession): Recognition {
        repeat(200) {
            val recognition = session.feed(FloatArray(0))
            if (recognition.endpoint && recognition.segment.isNotEmpty()) {
                return recognition
            }
            Thread.sleep(2)
        }
        error("no decoded window arrived")
    }

    @Test
    fun `discardSegment drops the last window and the queue`() {
        val session = engine(listOf("KEEP", "DROP"))
        awaitEndpoint(session)
        awaitEndpoint(session)
        assertEquals("Keep drop", session.finish())
        session.discardSegment()
        assertEquals("Keep", session.finish())
        assertEquals(1, session.displayWords().size)
        assertEquals(0.0, session.pendingSeconds(), 0.0)
    }

    @Test
    fun `reset clears the transcript and the pending audio`() {
        val session = engine(listOf("ONE"))
        awaitEndpoint(session)
        session.reset()
        assertEquals("", session.finish())
        assertTrue(session.displayWords().isEmpty())
        assertEquals(0.0, session.pendingSeconds(), 0.0)
    }

    @Test
    fun `a drain watching pending and results loses no window`() {
        val session = engine(listOf("ONE", "TWO"))
        val texts = mutableListOf<String>()

        // A burst closes two windows with no poll between them; an endpoint a
        // burst feed takes itself must be kept too, or the queue's race — a
        // result landing just as its span stops counting — loses one.
        fun take(recognition: Recognition) {
            if (recognition.endpoint && recognition.segment.isNotEmpty()) {
                texts.add(recognition.segment.trim())
            }
        }
        repeat(10) { take(session.feed(FloatArray(1600) { 0.1f })) }
        session.finishInput()
        val deadline = System.currentTimeMillis() + 5_000
        while ((session.pendingSeconds() > 0 || session.hasResult()) && System.currentTimeMillis() < deadline) {
            take(session.feed(FloatArray(0)))
            Thread.sleep(2)
        }
        assertEquals(listOf("One", "two"), texts)
    }

    @Test
    fun `seed continues the clock after the stored words`() {
        val session = engine(listOf("NEXT"))
        session.seed("Stored text", emptyList())
        val recognition = awaitEndpoint(session)
        assertEquals("Stored text next", recognition.display)
    }

    @Test
    fun `a decoder without token times decodes each diarizer run as its own unit`() {
        val decoder =
            object : OfflineDecoder {
                override val reportsTokenTimes = false

                override fun transcribe(samples: FloatArray) =
                    // The real contract for Whisper and Moonshine: text, no words.
                    OfflineResult("RUN")

                override fun release() = Unit
            }
        val session =
            OfflineEngineSession(
                decoder = decoder,
                segmenter = SpeechSegmenter(CapSpeechDetector(0.5f)),
                memory = SessionAudio(5f),
                clock = { 0L },
            )
        session.begin(
            spanAudio = SpanAudio { null },
            linkNow = { true },
            onDecode = { _, _ -> },
            useRecording = { false },
            runSplitter = { listOf(SpeakerRun(0f, 0.25f, 1), SpeakerRun(0.25f, 0.5f, 2)) },
        )

        val recognition = awaitEndpoint(session)

        assertEquals("Run run", recognition.segment)
        assertEquals(listOf(1, 2), recognition.segmentWords.map { it.speaker })
    }
}
