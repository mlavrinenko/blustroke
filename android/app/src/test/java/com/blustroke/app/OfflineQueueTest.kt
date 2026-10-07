package com.blustroke.app

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Pins [OfflineQueue]'s ordering and lifecycle with a fake decoder and an
 * in-memory slicer, so the rules around the offline backlog are tested without
 * the native recognizer, the session recording or an Android runtime.
 */
class OfflineQueueTest {
    private companion object {
        /** One 100 ms chunk at 16 kHz. */
        const val CHUNK = SherpaSession.SAMPLE_RATE / 10

        const val WAIT_SECONDS = 5L
    }

    /** A decoder the test scripts; [decoded] keeps the audio of every call. */
    private class ScriptedDecoder(
        override val reportsTokenTimes: Boolean = true,
        private val onTranscribe: (FloatArray) -> OfflineResult = { OfflineResult("text") },
    ) : OfflineDecoder {
        val decoded = CopyOnWriteArrayList<FloatArray>()
        val released = CountDownLatch(1)

        override fun transcribe(samples: FloatArray): OfflineResult {
            decoded.add(samples)
            return onTranscribe(samples)
        }

        override fun release() {
            released.countDown()
        }
    }

    /** The fed audio behind a [SpanAudio], sliced by sample range like the file. */
    private class Tape(
        private val audio: FloatArray,
    ) : SpanAudio {
        val slices = CopyOnWriteArrayList<AudioSpan>()

        override fun slice(span: AudioSpan): FloatArray? {
            slices.add(span)
            val from = span.fromSample.toInt()
            val to = span.toSample.toInt()
            return if (from in 0..audio.size && to in from..audio.size) audio.copyOfRange(from, to) else null
        }
    }

    /**
     * A diarizer whose utterance runs and VAD speech regions the test scripts:
     * the interface's own [Diarizer.segment] turns the regions the runs miss
     * into null-speaker runs, exactly as the native engine does.
     */
    private class GapDiarizer(
        private val runs: List<SpeakerRun>,
        private val regions: List<SpeakerRun>,
    ) : Diarizer {
        override fun process(samples: FloatArray): List<SpeakerRun> = runs

        override fun speechRegions(samples: FloatArray): List<SpeakerRun> = regions

        override fun reset() = Unit

        override fun release() = Unit
    }

    /** Waits until the queue's backlog is [count], failing after a bound. */
    private fun awaitPending(
        queue: OfflineQueue,
        count: Int,
    ) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS)
        while (queue.pending != count && System.nanoTime() < deadline) {
            Thread.sleep(5)
        }
        assertEquals(count, queue.pending)
    }

    @Test
    fun `a decoder without token times decodes each run as its own unit`() {
        val audio = FloatArray(CHUNK) { it.toFloat() }
        val decoder =
            ScriptedDecoder(reportsTokenTimes = false) {
                // The real contract for Whisper and Moonshine: text, no words.
                OfflineResult("part")
            }
        val runs = listOf(SpeakerRun(0f, 0.05f, 7), SpeakerRun(0.05f, 0.1f, 8))
        val results = CopyOnWriteArrayList<OfflineSegment>()
        val done = CountDownLatch(1)
        val queue =
            OfflineQueue(
                decoder,
                SpanAudio { null },
                clock = { 0L },
                runSplitter = { runs },
                onResult = {
                    results.add(it)
                    done.countDown()
                },
            )
        try {
            queue.enqueue(AudioSpan(0, CHUNK.toLong()), audio)
            assertTrue(done.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertEquals(2, decoder.decoded.size)
            assertEquals(2, results.single().words.size)
            assertEquals(listOf(7, 8), results.single().words.map { it.speaker })
            assertEquals(listOf(0f to 0.05f, 0.05f to 0.1f), results.single().words.map { it.startSeconds to it.endSeconds })
            assertEquals("part part", results.single().text)
        } finally {
            queue.close()
        }
    }

    /**
     * A queue whose clock advances 250 ms per read and whose decode reports
     * land in [reported], tripping [done] on the first.
     */
    private fun timedQueue(
        ticks: AtomicLong,
        reported: CopyOnWriteArrayList<Pair<Double, Long>>,
        done: CountDownLatch,
        decoder: ScriptedDecoder = ScriptedDecoder(),
        runSplitter: ((FloatArray) -> List<SpeakerRun>?)? = null,
    ): OfflineQueue =
        OfflineQueue(
            decoder,
            SpanAudio { null },
            clock = { ticks.addAndGet(250) },
            runSplitter = runSplitter,
            onDecode = { seconds, elapsed ->
                reported.add(seconds to elapsed)
                done.countDown()
            },
        )

    /** One span decoded through a [GapDiarizer] splitter: its decoder and result. */
    private fun decodeGap(
        runs: List<SpeakerRun>,
        regions: List<SpeakerRun>,
    ): Pair<ScriptedDecoder, OfflineSegment> {
        val pass = DiarizationPass(GapDiarizer(runs, regions), clock = { 0L })
        val decoder = ScriptedDecoder(reportsTokenTimes = false)
        val results = CopyOnWriteArrayList<OfflineSegment>()
        val done = CountDownLatch(1)
        val queue =
            OfflineQueue(
                decoder,
                SpanAudio { null },
                clock = { 0L },
                runSplitter = { pass.split(it) },
                onResult = {
                    results.add(it)
                    done.countDown()
                },
            )
        try {
            queue.enqueue(AudioSpan(0, CHUNK.toLong()), FloatArray(CHUNK))
            assertTrue(done.await(WAIT_SECONDS, TimeUnit.SECONDS))
            return decoder to results.single()
        } finally {
            queue.close()
            pass.close()
        }
    }

    @Test
    fun `speech a diarizer's runs miss decodes as an unlabelled unit`() {
        // The VAD heard speech between the runs, so it decodes as its own
        // unit; no run covers it, so its word stays unlabelled and is never
        // marked overlap.
        val (decoder, segment) =
            decodeGap(
                runs = listOf(SpeakerRun(0f, 0.04f, 1), SpeakerRun(0.07f, 0.1f, 2)),
                regions = listOf(SpeakerRun(0f, 0.1f, null)),
            )

        assertEquals(3, decoder.decoded.size)
        assertEquals("text text text", segment.text)
        assertEquals(listOf(1, null, 2), segment.words.map { it.speaker })
        assertEquals(listOf(false, false, false), segment.words.map { it.overlap })
    }

    @Test
    fun `a silent stretch between runs is never decoded`() {
        // The VAD calls only the two runs speech: the stretch between them
        // makes no unit, so it is never decoded.
        val (decoder, segment) =
            decodeGap(
                runs = listOf(SpeakerRun(0f, 0.04f, 1), SpeakerRun(0.07f, 0.1f, 2)),
                regions = listOf(SpeakerRun(0f, 0.04f, null), SpeakerRun(0.07f, 0.1f, null)),
            )

        assertEquals(2, decoder.decoded.size)
        assertEquals(listOf(640, 480), decoder.decoded.map { it.size })
        assertEquals(listOf(1, 2), segment.words.map { it.speaker })
    }

    @Test
    fun `the split wait is not charged to the decode time`() {
        val ticks = AtomicLong(0)
        val reported = CopyOnWriteArrayList<Pair<Double, Long>>()
        val done = CountDownLatch(1)
        val queue =
            timedQueue(ticks, reported, done, ScriptedDecoder(reportsTokenTimes = false)) {
                // The diarizer's pass takes real time; it must not land in the
                // model's measured RTF.
                ticks.addAndGet(1000)
                listOf(SpeakerRun(0f, 0.05f, 1))
            }
        try {
            queue.enqueue(AudioSpan(0, CHUNK.toLong()), FloatArray(CHUNK))
            assertTrue(done.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertEquals(250L, reported.single().second)
        } finally {
            queue.close()
        }
    }

    @Test
    fun `decode units cut overlapping runs into exclusive and shared stretches`() {
        val units = decodeUnits(listOf(SpeakerRun(0f, 2f, 1), SpeakerRun(1f, 3f, 2)))

        assertEquals(
            listOf(
                DecodeUnit(0f, 1f, 1),
                DecodeUnit(1f, 2f, null),
                DecodeUnit(2f, 3f, 2),
            ),
            units,
        )
    }

    @Test
    fun `decode units merge adjacent runs of one speaker`() {
        val units = decodeUnits(listOf(SpeakerRun(0f, 1f, 1), SpeakerRun(1f, 2f, 1)))

        assertEquals(listOf(DecodeUnit(0f, 2f, 1)), units)
    }

    @Test
    fun `decode units keep disjoint runs apart and skip the gaps`() {
        val units = decodeUnits(listOf(SpeakerRun(0f, 1f, 1), SpeakerRun(2f, 3f, 2)))

        assertEquals(listOf(DecodeUnit(0f, 1f, 1), DecodeUnit(2f, 3f, 2)), units)
    }

    @Test
    fun `decode units keep a gap run as an unlabelled stretch`() {
        val units = decodeUnits(listOf(SpeakerRun(0f, 1f, 1), SpeakerRun(1f, 2f, null), SpeakerRun(2f, 3f, 2)))

        assertEquals(
            listOf(DecodeUnit(0f, 1f, 1), DecodeUnit(1f, 2f, null), DecodeUnit(2f, 3f, 2)),
            units,
        )
    }

    @Test
    fun `a CJK boundary joins without a space`() {
        assertEquals("你好世界", joinUnitText(listOf("你好", "世界")))
    }

    @Test
    fun `a Latin boundary keeps its space beside CJK`() {
        assertEquals("hello 世界", joinUnitText(listOf("hello", "世界")))
        assertEquals("世界 hello", joinUnitText(listOf("世界", "hello")))
        assertEquals("hello world", joinUnitText(listOf("hello", "world")))
    }

    @Test
    fun `overlapping runs decode their shared audio once`() {
        val decoder = ScriptedDecoder(reportsTokenTimes = false)
        val results = CopyOnWriteArrayList<OfflineSegment>()
        val done = CountDownLatch(1)
        val queue =
            OfflineQueue(
                decoder,
                SpanAudio { null },
                clock = { 0L },
                runSplitter = { listOf(SpeakerRun(0f, 0.08f, 1), SpeakerRun(0.04f, 0.1f, 2)) },
                onResult = {
                    results.add(it)
                    done.countDown()
                },
            )
        try {
            queue.enqueue(AudioSpan(0, CHUNK.toLong()), FloatArray(CHUNK))
            assertTrue(done.await(WAIT_SECONDS, TimeUnit.SECONDS))

            // The shared [0.04, 0.08) is one decode, not one per run.
            assertEquals(3, decoder.decoded.size)
            assertEquals(listOf(640, 640, 320), decoder.decoded.map { it.size })
            val words = results.single().words
            assertEquals(listOf(1, null, 2), words.map { it.speaker })
            assertEquals(listOf(false, true, false), words.map { it.overlap })
        } finally {
            queue.close()
        }
    }

    @Test
    fun `a decoder with token times ignores the splitter`() {
        val decoder = ScriptedDecoder { OfflineResult("whole") }
        val results = CopyOnWriteArrayList<OfflineSegment>()
        val done = CountDownLatch(1)
        val queue =
            OfflineQueue(
                decoder,
                SpanAudio { null },
                clock = { 0L },
                runSplitter = { listOf(SpeakerRun(0f, 1f, 1)) },
                onResult = {
                    results.add(it)
                    done.countDown()
                },
            )
        try {
            queue.enqueue(AudioSpan(0, CHUNK.toLong()), FloatArray(CHUNK))
            assertTrue(done.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertEquals(1, decoder.decoded.size)
            assertEquals("whole", results.single().text)
        } finally {
            queue.close()
        }
    }

    @Test
    fun `results keep submission order and carry span and words`() {
        val decoder = ScriptedDecoder { OfflineResult("text-${it[0].toInt()}", listOf(RecognizedWord("w", 0f, 0.1f))) }
        val results = CopyOnWriteArrayList<OfflineSegment>()
        val all = CountDownLatch(3)
        val queue =
            OfflineQueue(
                decoder,
                SpanAudio { null },
                clock = { 0L },
                onResult = {
                    results.add(it)
                    all.countDown()
                },
            )
        try {
            for (index in 0 until 3) {
                queue.enqueue(
                    AudioSpan(index * CHUNK.toLong(), (index + 1) * CHUNK.toLong()),
                    FloatArray(CHUNK) { index.toFloat() },
                )
            }
            assertTrue(all.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertEquals(listOf("text-0", "text-1", "text-2"), results.map { it.text })
            assertEquals(listOf(0L, 1L, 2L), results.map { it.index })
            assertEquals(AudioSpan(CHUNK.toLong(), 2L * CHUNK), results[1].span)
            assertEquals(0.1, results[0].seconds, 1e-9)
            assertEquals(1, results[0].words.size)
        } finally {
            queue.close()
        }
    }

    @Test
    fun `a span without held audio is sliced from the recording`() {
        val audio = FloatArray(3 * CHUNK) { it.toFloat() }
        val tape = Tape(audio)
        val decoder = ScriptedDecoder { OfflineResult("sliced") }
        val done = CountDownLatch(1)
        val queue = OfflineQueue(decoder, tape, clock = { 0L }, onResult = { done.countDown() })
        try {
            queue.enqueue(AudioSpan(CHUNK.toLong(), 3L * CHUNK))
            assertTrue(done.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertEquals(listOf(AudioSpan(CHUNK.toLong(), 3L * CHUNK)), tape.slices)
            assertEquals(audio.copyOfRange(CHUNK, 3 * CHUNK).toList(), decoder.decoded.single().toList())
        } finally {
            queue.close()
        }
    }

    @Test
    fun `a null slice logs the skip and the queue still drains`() {
        val warnings = CopyOnWriteArrayList<String>()
        val decoder = ScriptedDecoder()
        val queue =
            OfflineQueue(
                decoder,
                SpanAudio { null },
                clock = { 0L },
                onWarn = { message, _ -> warnings.add(message) },
            )
        try {
            queue.enqueue(AudioSpan(0, CHUNK.toLong()))
            awaitPending(queue, 0)
            assertTrue(decoder.decoded.isEmpty())
            assertTrue(warnings.single().startsWith("offline: no audio for span"))
        } finally {
            queue.close()
        }
    }

    @Test
    fun `invalidate during an in-flight decode delivers nothing`() {
        val started = CountDownLatch(1)
        val mayFinish = CountDownLatch(1)
        val decoder =
            ScriptedDecoder {
                started.countDown()
                mayFinish.await(WAIT_SECONDS, TimeUnit.SECONDS)
                OfflineResult("late")
            }
        val results = CopyOnWriteArrayList<OfflineSegment>()
        val reports = CopyOnWriteArrayList<Pair<Double, Long>>()
        val queue =
            OfflineQueue(
                decoder,
                SpanAudio { null },
                clock = { 0L },
                onDecode = { seconds, elapsed -> reports.add(seconds to elapsed) },
                onResult = { results.add(it) },
            )
        try {
            queue.enqueue(AudioSpan(0, CHUNK.toLong()), FloatArray(CHUNK))
            assertTrue(started.await(WAIT_SECONDS, TimeUnit.SECONDS))
            queue.enqueue(AudioSpan(CHUNK.toLong(), 2L * CHUNK), FloatArray(CHUNK))
            queue.invalidate()
            mayFinish.countDown()

            awaitPending(queue, 0)
            assertTrue(results.isEmpty())
            assertTrue(reports.isEmpty())
        } finally {
            queue.close()
        }
    }

    @Test
    fun `pending falls to zero as the queue drains`() {
        val started = CountDownLatch(1)
        val mayFinish = CountDownLatch(1)
        val decoder =
            ScriptedDecoder {
                if (it[0] == 1f) {
                    started.countDown()
                    mayFinish.await(WAIT_SECONDS, TimeUnit.SECONDS)
                }
                OfflineResult("done")
            }
        val all = CountDownLatch(3)
        val queue = OfflineQueue(decoder, SpanAudio { null }, clock = { 0L }, onResult = { all.countDown() })
        try {
            for (index in 0 until 3) {
                queue.enqueue(
                    AudioSpan(index * CHUNK.toLong(), (index + 1) * CHUNK.toLong()),
                    FloatArray(CHUNK) { (index + 1).toFloat() },
                )
            }
            assertTrue(started.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertEquals(3, queue.pending)

            mayFinish.countDown()
            assertTrue(all.await(WAIT_SECONDS, TimeUnit.SECONDS))
            awaitPending(queue, 0)
        } finally {
            queue.close()
        }
    }

    @Test
    fun `close queues the release behind an in-flight decode`() {
        val started = CountDownLatch(1)
        val mayFinish = CountDownLatch(1)
        val decoder =
            ScriptedDecoder {
                started.countDown()
                mayFinish.await(WAIT_SECONDS, TimeUnit.SECONDS)
                OfflineResult("late")
            }
        val queue = OfflineQueue(decoder, SpanAudio { null }, clock = { 0L })
        queue.enqueue(AudioSpan(0, CHUNK.toLong()), FloatArray(CHUNK))
        assertTrue(started.await(WAIT_SECONDS, TimeUnit.SECONDS))

        queue.close()
        assertFalse(decoder.released.await(200, TimeUnit.MILLISECONDS))

        mayFinish.countDown()
        assertTrue(decoder.released.await(WAIT_SECONDS, TimeUnit.SECONDS))
    }

    @Test
    fun `a completed decode reports its audio seconds and wall time`() {
        val ticks = AtomicLong(0)
        val reported = CopyOnWriteArrayList<Pair<Double, Long>>()
        val done = CountDownLatch(1)
        val queue = timedQueue(ticks, reported, done)
        try {
            queue.enqueue(AudioSpan(0, CHUNK.toLong()), FloatArray(CHUNK))
            assertTrue(done.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertEquals(0.1, reported.single().first, 1e-9)
            assertEquals(250L, reported.single().second)
        } finally {
            queue.close()
        }
    }
}
