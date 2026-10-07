package com.blustroke.app

import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Pins [BatchTranscriber]'s window walk with a fake engine and a list-backed
 * window source, so the pacing, the join, the progress and the cancellation
 * rules are tested without the native recognizer or a file.
 */
class BatchTranscriberTest {
    private companion object {
        /** One 100 ms window at 16 kHz. */
        const val WINDOW = SherpaSession.SAMPLE_RATE / 10
    }

    /** A batch engine the test scripts; [fed] keeps every chunk it was given. */
    private class FakeEngine : BatchEngine {
        val fed = CopyOnWriteArrayList<FloatArray>()
        var onFeed: (Int) -> Recognition = { Recognition("", "", endpoint = false) }
        var backlog: Double = 0.0
        var queued: Boolean = false
        var resultWaiting: Boolean = false
        var finishedInput: Boolean = false

        override fun feed(chunk: FloatArray): Recognition {
            fed.add(chunk)
            return onFeed(fed.size - 1)
        }

        override fun finishInput() {
            finishedInput = true
        }

        override fun hasQueued(): Boolean = queued

        override fun hasResult(): Boolean = resultWaiting

        override fun pendingSeconds(): Double = backlog
    }

    /** A window source that hands out [windows] then null, as the file does. */
    private class Tape(
        private val windows: List<FloatArray>,
    ) : AudioWindows {
        var closed = false
        private var at = 0

        override fun next(): FloatArray? = if (at < windows.size) windows[at++] else null

        override fun close() {
            closed = true
        }
    }

    @Test
    fun `feeds every window in order and joins endpoint texts`() {
        val engine = FakeEngine().apply { onFeed = { index -> Recognition("", "part${index + 1}", endpoint = true) } }
        val transcriber = BatchTranscriber(engine, totalSamples = 2L * WINDOW)

        val result = transcriber.run(Tape(listOf(FloatArray(WINDOW), FloatArray(WINDOW))))

        assertEquals("part1 part2", result.text)
        assertTrue(result.completed)
        assertTrue(engine.finishedInput)
        assertEquals(listOf(WINDOW, WINDOW), engine.fed.map { it.size })
    }

    @Test
    fun `empty endpoint texts do not leave double spaces`() {
        val engine = FakeEngine().apply { onFeed = { index -> Recognition("", if (index == 1) "  " else "word", endpoint = true) } }
        val transcriber = BatchTranscriber(engine, totalSamples = 3L * WINDOW)

        val result = transcriber.run(Tape(listOf(FloatArray(WINDOW), FloatArray(WINDOW), FloatArray(WINDOW))))

        assertEquals("word word", result.text)
    }

    @Test
    fun `cancellation stops before the next window and keeps the text`() {
        val engine = FakeEngine().apply { onFeed = { index -> Recognition("", "part${index + 1}", endpoint = true) } }
        val transcriber =
            BatchTranscriber(
                engine,
                totalSamples = 3L * WINDOW,
                cancelled = { engine.fed.size >= 1 },
            )

        val result = transcriber.run(Tape(listOf(FloatArray(WINDOW), FloatArray(WINDOW), FloatArray(WINDOW))))

        assertEquals("part1", result.text)
        assertFalse(result.completed)
        assertEquals(1, engine.fed.size)
    }

    @Test
    fun `the feeder waits while the backlog exceeds the bound`() {
        var pauses = 0
        val engine =
            FakeEngine().apply {
                backlog = 9.0
                onFeed = { index ->
                    if (index == 0) {
                        backlog = 0.0
                        Recognition("", "", endpoint = false)
                    } else {
                        Recognition("", "part", endpoint = true)
                    }
                }
            }
        val transcriber =
            BatchTranscriber(
                engine,
                totalSamples = WINDOW.toLong(),
                pause = { pauses++ },
            )

        val result = transcriber.run(Tape(listOf(FloatArray(WINDOW))))

        assertEquals("part", result.text)
        assertEquals(listOf(0, WINDOW), engine.fed.map { it.size })
        assertEquals(1, pauses)
    }

    @Test
    fun `progress reports the fraction of the total read`() {
        val progress = CopyOnWriteArrayList<Float>()
        val engine = FakeEngine().apply { onFeed = { Recognition("", "part", endpoint = true) } }
        val transcriber =
            BatchTranscriber(
                engine,
                totalSamples = 2L * WINDOW,
                onProgress = { progress.add(it) },
            )

        transcriber.run(Tape(listOf(FloatArray(WINDOW), FloatArray(WINDOW))))

        assertEquals(listOf(0.5f, 1f), progress)
    }

    @Test
    fun `a cancelled drain reports the pass unfinished`() {
        val engine =
            FakeEngine().apply {
                onFeed = { Recognition("", "part", endpoint = true) }
                resultWaiting = true
            }
        val transcriber =
            BatchTranscriber(
                engine,
                totalSamples = WINDOW.toLong(),
                cancelled = { engine.finishedInput },
            )

        val result = transcriber.run(Tape(listOf(FloatArray(WINDOW))))

        assertEquals("part", result.text)
        assertFalse(result.completed)
    }

    @Test
    fun `a failing feed stops the pass and reports it unfinished`() {
        val engine =
            FakeEngine().apply {
                onFeed = { index ->
                    if (index == 1) error("engine failed") else Recognition("", "part1", endpoint = true)
                }
            }
        val transcriber = BatchTranscriber(engine, totalSamples = 2L * WINDOW)

        val result = transcriber.run(Tape(listOf(FloatArray(WINDOW), FloatArray(WINDOW))))

        assertEquals("part1", result.text)
        assertFalse(result.completed)
    }
}
