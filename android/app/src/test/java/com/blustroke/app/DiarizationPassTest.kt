package com.blustroke.app

import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Pins [DiarizationPass]'s ordering with a fake diarizer, so the rules around
 * a segment pass are tested without the native models or an Android runtime.
 */
class DiarizationPassTest {
    private companion object {
        /** One full second, safely above the pass's floor. */
        const val SECOND = SherpaSession.SAMPLE_RATE

        const val WAIT_SECONDS = 5L
    }

    /** A diarizer whose bodies the test controls; records what it was asked to do. */
    private class FakeDiarizer(
        private val provisionalBody: (FloatArray) -> Int? = { null },
        private val segmentRunsBody: ((FloatArray) -> List<SpeakerRun>)? = null,
        private val segmentBody: ((FloatArray) -> List<SpeakerRun>)? = null,
        private val speechBody: (FloatArray) -> List<SpeakerRun> = { emptyList() },
        private val body: (FloatArray) -> List<SpeakerRun> = { listOf(SpeakerRun(0f, 1f, 1)) },
    ) : Diarizer {
        val processed = CopyOnWriteArrayList<FloatArray>()
        val segmented = CopyOnWriteArrayList<FloatArray>()
        val provisionalProcessed = CopyOnWriteArrayList<FloatArray>()
        val resets = AtomicInteger()
        val resetDone = CountDownLatch(1)
        val released = CountDownLatch(1)

        override fun process(samples: FloatArray): List<SpeakerRun> {
            processed.add(samples)
            return body(samples)
        }

        override fun segmentRuns(samples: FloatArray): List<SpeakerRun> = segmentRunsBody?.invoke(samples) ?: process(samples)

        override fun speechRegions(samples: FloatArray): List<SpeakerRun> = speechBody(samples)

        /**
         * [segmentBody] scripts the split's runs directly; without it the
         * interface's own merge of [segmentRuns] and [speechRegions] runs, so
         * both knobs work.
         */
        override fun segment(samples: FloatArray): List<SpeakerRun> {
            segmented.add(samples)
            segmentBody?.let { return it(samples) }
            val runs = segmentRuns(samples)
            return (runs + uncoveredSpeech(runs, speechRegions(samples))).sortedBy { it.startSeconds }
        }

        override fun provisional(samples: FloatArray): Int? {
            provisionalProcessed.add(samples)
            return provisionalBody(samples)
        }

        override fun reset() {
            resets.incrementAndGet()
            resetDone.countDown()
        }

        override fun release() {
            released.countDown()
        }
    }

    /** Feeds [seconds] of speech in tenth-second chunks, as the microphone does. */
    private fun feed(
        pass: DiarizationPass,
        seconds: Int,
        level: Float = 0.5f,
    ) {
        repeat(seconds * 10) { pass.append(FloatArray(SECOND / 10) { level }) }
    }

    /** Waits for [thread] to park in [state], so a test acts on a real wait. */
    private fun awaitState(
        thread: Thread,
        state: Thread.State,
    ) {
        val deadline = System.nanoTime() + WAIT_SECONDS * 1_000_000_000
        while (thread.state != state && System.nanoTime() < deadline) {
            Thread.sleep(1)
        }
        assertEquals(state, thread.state, "thread never reached $state")
    }

    /**
     * A fake whose worker call counts [started] down and then blocks until
     * [mayFinish], so a test can hold the split queue behind it.
     */
    private fun blockingDiarizer(
        started: CountDownLatch,
        mayFinish: CountDownLatch,
    ): FakeDiarizer =
        FakeDiarizer(
            body = { samples ->
                if (samples[0] == 1f) {
                    started.countDown()
                    mayFinish.await(WAIT_SECONDS, TimeUnit.SECONDS)
                }
                listOf(SpeakerRun(0f, 1f, 1))
            },
            segmentBody = { listOf(SpeakerRun(0f, 1f, 1)) },
        )

    /**
     * A pass whose worker is blocked inside a first submission until
     * [mayFinish], so a later split queues behind it.
     */
    private fun heldPass(
        started: CountDownLatch,
        mayFinish: CountDownLatch,
    ): DiarizationPass {
        val pass = DiarizationPass(blockingDiarizer(started, mayFinish), clock = { 0L }, splitTimeoutMillis = WAIT_SECONDS * 1000)
        pass.append(FloatArray(SECOND) { 1f })
        pass.submit(1) { _, _ -> }
        assertTrue(started.await(WAIT_SECONDS, TimeUnit.SECONDS))
        return pass
    }

    /** One split on its own thread: the thread, its result and its final interrupt state. */
    private class SplitRun(
        pass: DiarizationPass,
    ) {
        val result = AtomicReference<List<SpeakerRun>?>(null)
        val interrupted = AtomicBoolean(false)
        val thread =
            Thread {
                result.set(pass.split(FloatArray(SECOND) { 2f }))
                interrupted.set(Thread.currentThread().isInterrupted)
            }
    }

    /** Starts one [DiarizationPass.split] on its own thread; the caller holds the wait. */
    private fun splitInBackground(pass: DiarizationPass): SplitRun {
        val run = SplitRun(pass)
        run.thread.start()
        return run
    }

    @Test
    fun `a submission delivers its index and runs on the worker`() {
        val diarizer = FakeDiarizer { listOf(SpeakerRun(0.2f, 1.4f, 5)) }
        val index = AtomicInteger(-1)
        val runs = CopyOnWriteArrayList<List<SpeakerRun>>()
        val done = CountDownLatch(1)
        val pass = DiarizationPass(diarizer, clock = { 0L })
        try {
            pass.append(FloatArray(SECOND) { 0.5f })
            pass.submit(7) { submitted, result ->
                index.set(submitted.toInt())
                runs.add(result)
                done.countDown()
            }

            assertTrue(done.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertEquals(7, index.get())
            assertEquals(listOf(SpeakerRun(0.2f, 1.4f, 5)), runs.single())
            assertEquals(SECOND, diarizer.processed.single().size)
        } finally {
            pass.close()
        }
    }

    @Test
    fun `split runs the diarizer synchronously and returns its runs`() {
        // No speech regions: a bundle without a VAD keeps the runs-only split.
        val diarizer = FakeDiarizer { listOf(SpeakerRun(0.1f, 0.4f, 3)) }
        val pass = DiarizationPass(diarizer, clock = { 0L })
        try {
            val runs = pass.split(FloatArray(SECOND) { 0.5f })

            assertEquals(listOf(SpeakerRun(0.1f, 0.4f, 3)), runs)
            assertEquals(SECOND, diarizer.processed.single().size)
        } finally {
            pass.close()
        }
    }

    @Test
    fun `split asks for the unseparated runs`() {
        // The separator's overlap attribution comes as 50 ms frames, too short
        // for a decoder without token times; split must take the diarizer's own
        // utterance-scale runs instead.
        val diarizer =
            FakeDiarizer(
                body = { listOf(SpeakerRun(0f, 0.05f, 1), SpeakerRun(0.05f, 0.1f, 2)) },
                segmentRunsBody = { listOf(SpeakerRun(0f, 1f, 1)) },
            )
        val pass = DiarizationPass(diarizer, clock = { 0L })
        try {
            assertEquals(listOf(SpeakerRun(0f, 1f, 1)), pass.split(FloatArray(SECOND) { 0.5f }))
        } finally {
            pass.close()
        }
    }

    @Test
    fun `split turns the speech regions the runs miss into null-speaker runs`() {
        val diarizer =
            FakeDiarizer(
                body = { listOf(SpeakerRun(0f, 1f, 1), SpeakerRun(3f, 4f, 2)) },
                speechBody = { listOf(SpeakerRun(0f, 4f, null)) },
            )
        val pass = DiarizationPass(diarizer, clock = { 0L })
        try {
            val runs = pass.split(FloatArray(4 * SECOND) { 0.5f })

            assertEquals(
                listOf(SpeakerRun(0f, 1f, 1), SpeakerRun(1f, 3f, null), SpeakerRun(3f, 4f, 2)),
                runs,
            )
        } finally {
            pass.close()
        }
    }

    @Test
    fun `reset waits for the in-flight pass`() {
        val started = CountDownLatch(1)
        val mayFinish = CountDownLatch(1)
        val reset = CountDownLatch(1)
        val order = CopyOnWriteArrayList<String>()
        val diarizer =
            object : Diarizer {
                override fun process(samples: FloatArray): List<SpeakerRun> {
                    order.add("process")
                    started.countDown()
                    mayFinish.await(WAIT_SECONDS, TimeUnit.SECONDS)
                    order.add("process-end")
                    return listOf(SpeakerRun(0f, 1f, 1))
                }

                override fun reset() {
                    order.add("reset")
                    reset.countDown()
                }

                override fun release() = Unit
            }
        val pass = DiarizationPass(diarizer, clock = { 0L })
        try {
            pass.append(FloatArray(SECOND) { 0.5f })
            pass.submit(1) { _, _ -> }
            assertTrue(started.await(WAIT_SECONDS, TimeUnit.SECONDS))

            pass.reset()
            assertFalse(reset.await(200, TimeUnit.MILLISECONDS))

            mayFinish.countDown()
            assertTrue(reset.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertEquals(listOf("process", "process-end", "reset"), order)
        } finally {
            pass.close()
        }
    }

    @Test
    fun `split returns null after close`() {
        val pass = DiarizationPass(FakeDiarizer(), clock = { 0L })
        pass.close()

        assertNull(pass.split(FloatArray(SECOND)))
    }

    @Test
    fun `a timed-out split returns null and a later split still works`() {
        val started = CountDownLatch(1)
        val mayFinish = CountDownLatch(1)
        val diarizer = blockingDiarizer(started, mayFinish)
        val logs = CopyOnWriteArrayList<String>()
        val warns = CopyOnWriteArrayList<String>()
        val pass =
            DiarizationPass(
                diarizer,
                clock = { 0L },
                onLog = { logs.add(it) },
                onWarn = { message, _ -> warns.add(message) },
                splitTimeoutMillis = 500,
            )
        try {
            pass.append(FloatArray(SECOND) { 1f })
            pass.submit(1) { _, _ -> }
            assertTrue(started.await(WAIT_SECONDS, TimeUnit.SECONDS))

            assertNull(pass.split(FloatArray(SECOND) { 2f }))

            // The expected fallback is an info-level note, not a failure.
            assertTrue(logs.any { it.contains("timed out") }, logs.toString())
            assertTrue(warns.isEmpty(), warns.toString())

            mayFinish.countDown()
            assertEquals(listOf(SpeakerRun(0f, 1f, 1)), pass.split(FloatArray(SECOND) { 3f }))
            // The timed-out task was cancelled while queued, so the later
            // split is the only one that reached the diarizer.
            assertEquals(1, diarizer.segmented.size)
        } finally {
            pass.close()
        }
    }

    @Test
    fun `close while a split waits returns null without hanging`() {
        val started = CountDownLatch(1)
        val mayFinish = CountDownLatch(1)
        val pass = heldPass(started, mayFinish)
        try {
            val run = splitInBackground(pass)
            awaitState(run.thread, Thread.State.TIMED_WAITING)
            pass.close()
            mayFinish.countDown()
            run.thread.join(WAIT_SECONDS * 1000)

            assertFalse(run.thread.isAlive, "the split hung after close")
            assertNull(run.result.get())
        } finally {
            mayFinish.countDown()
            pass.close()
        }
    }

    @Test
    fun `a generation moved during a split drops the result`() {
        val started = CountDownLatch(1)
        val mayFinish = CountDownLatch(1)
        val diarizer =
            FakeDiarizer(
                segmentBody = {
                    started.countDown()
                    mayFinish.await(WAIT_SECONDS, TimeUnit.SECONDS)
                    listOf(SpeakerRun(0f, 1f, 1))
                },
            )
        val result = AtomicReference<List<SpeakerRun>?>(null)
        val pass = DiarizationPass(diarizer, clock = { 0L }, splitTimeoutMillis = WAIT_SECONDS * 1000)
        try {
            val splitter = Thread { result.set(pass.split(FloatArray(SECOND))) }
            splitter.start()
            assertTrue(started.await(WAIT_SECONDS, TimeUnit.SECONDS))

            pass.invalidate()
            mayFinish.countDown()
            splitter.join(WAIT_SECONDS * 1000)

            assertFalse(splitter.isAlive)
            assertNull(result.get())
        } finally {
            mayFinish.countDown()
            pass.close()
        }
    }

    @Test
    fun `an interrupted split restores the thread's interrupt flag`() {
        val started = CountDownLatch(1)
        val mayFinish = CountDownLatch(1)
        val pass = heldPass(started, mayFinish)
        try {
            val run = splitInBackground(pass)
            run.thread.interrupt()
            run.thread.join(WAIT_SECONDS * 1000)

            assertFalse(run.thread.isAlive)
            assertNull(run.result.get())
            assertTrue(run.interrupted.get(), "the interrupt flag was not restored")
        } finally {
            mayFinish.countDown()
            pass.close()
        }
    }

    @Test
    fun `a slow pass still reports its own segment after a newer submission`() {
        val started = CountDownLatch(1)
        val mayFinish = CountDownLatch(1)
        val diarizer =
            FakeDiarizer { samples ->
                if (samples[0] == 1f) {
                    started.countDown()
                    mayFinish.await(WAIT_SECONDS, TimeUnit.SECONDS)
                    listOf(SpeakerRun(0f, 1f, 1))
                } else {
                    listOf(SpeakerRun(0f, 1f, 2))
                }
            }
        val indexes = CopyOnWriteArrayList<Long>()
        val done = CountDownLatch(2)
        val pass = DiarizationPass(diarizer, clock = { 0L })
        try {
            pass.append(FloatArray(SECOND) { 1f })
            pass.submit(1) { index, _ ->
                indexes.add(index)
                done.countDown()
            }
            assertTrue(started.await(WAIT_SECONDS, TimeUnit.SECONDS))

            pass.append(FloatArray(SECOND) { 2f })
            pass.submit(2) { index, _ ->
                indexes.add(index)
                done.countDown()
            }
            mayFinish.countDown()

            assertTrue(done.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertEquals(listOf(1L, 2L), indexes)
        } finally {
            pass.close()
        }
    }

    @Test
    fun `an invalidated pass never calls back`() {
        val started = CountDownLatch(1)
        val mayFinish = CountDownLatch(1)
        val diarizer =
            FakeDiarizer {
                started.countDown()
                mayFinish.await(WAIT_SECONDS, TimeUnit.SECONDS)
                listOf(SpeakerRun(0f, 1f, 1))
            }
        val called = CountDownLatch(1)
        val pass = DiarizationPass(diarizer, clock = { 0L })
        try {
            pass.append(FloatArray(SECOND))
            pass.submit(1) { _, _ -> called.countDown() }
            assertTrue(started.await(WAIT_SECONDS, TimeUnit.SECONDS))
            pass.invalidate()
            mayFinish.countDown()

            assertTrue(!called.await(500, TimeUnit.MILLISECONDS))
        } finally {
            pass.close()
        }
    }

    @Test
    fun `a dropped or short segment never reaches the diarizer`() {
        val logs = CopyOnWriteArrayList<String>()
        val diarizer = FakeDiarizer()
        val called = CountDownLatch(1)
        val pass = DiarizationPass(diarizer, clock = { 0L }, onLog = { logs.add(it) })
        try {
            pass.append(FloatArray(SECOND))
            pass.drop()
            pass.submit(1) { _, _ -> called.countDown() }
            pass.append(FloatArray(SECOND / 4))
            pass.submit(2) { _, _ -> called.countDown() }

            assertTrue(!called.await(300, TimeUnit.MILLISECONDS))
            assertTrue(diarizer.processed.isEmpty())
            assertTrue(logs.all { it.contains("too short") }, logs.toString())
        } finally {
            pass.close()
        }
    }

    @Test
    fun `reset forgets the speakers and drops the buffered audio`() {
        val diarizer = FakeDiarizer()
        val called = CountDownLatch(1)
        val pass = DiarizationPass(diarizer, clock = { 0L })
        try {
            pass.append(FloatArray(SECOND))
            pass.reset()
            assertTrue(diarizer.resetDone.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertEquals(1, diarizer.resets.get())

            pass.submit(1) { _, _ -> called.countDown() }
            assertTrue(!called.await(300, TimeUnit.MILLISECONDS))
            assertTrue(diarizer.processed.isEmpty())
        } finally {
            pass.close()
        }
    }

    @Test
    fun `close queues the release behind the worker`() {
        val diarizer = FakeDiarizer()
        val pass = DiarizationPass(diarizer, clock = { 0L })
        pass.close()

        assertTrue(diarizer.released.await(WAIT_SECONDS, TimeUnit.SECONDS))
        pass.append(FloatArray(SECOND))
        pass.drop()
        assertTrue(diarizer.processed.isEmpty())
    }

    @Test
    fun `a session pass runs through the session book, delivers runs and always finishes`() {
        val runs = CopyOnWriteArrayList<List<SpeakerRun>>()
        val done = CountDownLatch(1)
        val built = FakeDiarizer { listOf(SpeakerRun(0f, 2f, 1), SpeakerRun(2f, 4f, 2)) }
        val pass =
            DiarizationPass(
                FakeDiarizer(),
                clock = { 0L },
                engineFactory = { _, _, _ -> built },
            )
        try {
            pass.session(
                File("."),
                bundle(),
                8,
                { FloatArray(SECOND * 4) },
                { runs.add(it) },
                { done.countDown() },
            )

            assertTrue(done.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertEquals(listOf(SpeakerRun(0f, 2f, 1), SpeakerRun(2f, 4f, 2)), runs.single())
            // One pass calls the book-backed process, never a separate global renumber.
            assertEquals(1, built.processed.size)
            assertTrue(built.released.await(WAIT_SECONDS, TimeUnit.SECONDS))
        } finally {
            pass.close()
        }
    }

    @Test
    fun `a reset during a session pass drops the runs but still finishes`() {
        val started = CountDownLatch(1)
        val mayFinish = CountDownLatch(1)
        val built =
            FakeDiarizer {
                started.countDown()
                mayFinish.await(WAIT_SECONDS, TimeUnit.SECONDS)
                listOf(SpeakerRun(0f, 1f, 1))
            }
        val called = CountDownLatch(1)
        val done = CountDownLatch(1)
        val pass =
            DiarizationPass(
                FakeDiarizer(),
                clock = { 0L },
                engineFactory = { _, _, _ -> built },
            )
        try {
            pass.session(File("."), bundle(), 8, { FloatArray(SECOND) }, { called.countDown() }, { done.countDown() })
            assertTrue(started.await(WAIT_SECONDS, TimeUnit.SECONDS))
            pass.reset()
            mayFinish.countDown()

            assertTrue(!called.await(500, TimeUnit.MILLISECONDS))
            assertTrue(done.await(WAIT_SECONDS, TimeUnit.SECONDS))
        } finally {
            pass.close()
        }
    }

    /** A scripted [AudioWindows]: hands out each window once, then null. */
    private class FakeWindows(
        private val windows: List<FloatArray>,
    ) : AudioWindows {
        var closed = false
        private var at = 0

        override fun next(): FloatArray? = windows.getOrNull(at++)

        override fun close() {
            closed = true
        }
    }

    @Test
    fun `a windowed session pass unions its windows onto the session clock`() {
        val runs = CopyOnWriteArrayList<List<SpeakerRun>>()
        val progress = CopyOnWriteArrayList<Float>()
        val done = CountDownLatch(1)
        val built = FakeDiarizer { samples -> listOf(SpeakerRun(0f, 1f, if (samples[0] == 1f) 1 else 2)) }
        val windows =
            FakeWindows(
                listOf(FloatArray(SECOND) { 1f }, FloatArray(SECOND) { 2f }, FloatArray(SECOND) { 3f }),
            )
        val pass =
            DiarizationPass(
                FakeDiarizer(),
                clock = { 0L },
                engineFactory = { _, _, _ -> built },
            )
        try {
            pass.sessionWindows(
                File("."),
                bundle(),
                8,
                windows,
                2L * SECOND,
                { runs.add(it) },
                { progress.add(it) },
                { done.countDown() },
            )

            assertTrue(done.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertEquals(listOf(SpeakerRun(0f, 1f, 1), SpeakerRun(1f, 2f, 2)), runs.single())
            assertEquals(listOf(0.5f, 1f), progress)
            // The third window is past the requested recording and is not read.
            assertEquals(2, built.processed.size)
            assertTrue(windows.closed)
            assertTrue(built.released.await(WAIT_SECONDS, TimeUnit.SECONDS))
        } finally {
            pass.close()
        }
    }

    @Test
    fun `a reset stops a windowed session pass before the next window`() {
        val started = CountDownLatch(1)
        val mayFinish = CountDownLatch(1)
        val built =
            FakeDiarizer {
                started.countDown()
                mayFinish.await(WAIT_SECONDS, TimeUnit.SECONDS)
                listOf(SpeakerRun(0f, 1f, 1))
            }
        val delivered = CopyOnWriteArrayList<List<SpeakerRun>>()
        val done = CountDownLatch(1)
        val windows = FakeWindows(listOf(FloatArray(SECOND), FloatArray(SECOND), FloatArray(SECOND)))
        val pass =
            DiarizationPass(
                FakeDiarizer(),
                clock = { 0L },
                engineFactory = { _, _, _ -> built },
            )
        try {
            pass.sessionWindows(
                File("."),
                bundle(),
                8,
                windows,
                3L * SECOND,
                { delivered.add(it) },
                {},
                { done.countDown() },
            )
            assertTrue(started.await(WAIT_SECONDS, TimeUnit.SECONDS))
            pass.reset()
            mayFinish.countDown()

            assertTrue(done.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertEquals(1, built.processed.size)
            assertTrue(delivered.isEmpty())
            assertTrue(windows.closed)
        } finally {
            pass.close()
        }
    }

    @Test
    fun `a window pass delivers its offset and runs`() {
        val diarizer = FakeDiarizer { listOf(SpeakerRun(0f, 1f, 3)) }
        val offsets = CopyOnWriteArrayList<Float>()
        val runs = CopyOnWriteArrayList<List<SpeakerRun>>()
        val done = CountDownLatch(1)
        val pass = DiarizationPass(diarizer, clock = { 0L })
        try {
            pass.append(FloatArray(SECOND) { 0.5f })
            assertTrue(
                pass.window { offset, result ->
                    offsets.add(offset)
                    runs.add(result)
                    done.countDown()
                },
            )

            assertTrue(done.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertEquals(listOf(0f), offsets)
            assertEquals(listOf(SpeakerRun(0f, 1f, 3)), runs.single())
            assertEquals(SECOND, diarizer.processed.single().size)
        } finally {
            pass.close()
        }
    }

    @Test
    fun `a newer window replaces the one still waiting`() {
        val calls = AtomicInteger()
        val started = CountDownLatch(1)
        val mayFinish = CountDownLatch(1)
        val diarizer =
            FakeDiarizer {
                if (calls.incrementAndGet() == 1) {
                    started.countDown()
                    mayFinish.await(WAIT_SECONDS, TimeUnit.SECONDS)
                }
                listOf(SpeakerRun(0f, 1f, 1))
            }
        val delivered = AtomicInteger()
        val done = CountDownLatch(2)
        val pass = DiarizationPass(diarizer, clock = { 0L })
        try {
            pass.append(FloatArray(SECOND) { 0.5f })
            pass.window { _, _ ->
                delivered.incrementAndGet()
                done.countDown()
            }
            assertTrue(started.await(WAIT_SECONDS, TimeUnit.SECONDS))

            // Two more endpoints while the first window is still running: the
            // middle one is replaced, so only the newest reaches the diarizer.
            pass.append(FloatArray(SECOND) { 0.6f })
            pass.window { _, _ ->
                delivered.incrementAndGet()
                done.countDown()
            }
            pass.append(FloatArray(SECOND) { 0.7f })
            pass.window { _, _ ->
                delivered.incrementAndGet()
                done.countDown()
            }
            mayFinish.countDown()

            assertTrue(done.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertEquals(2, calls.get())
            assertEquals(2, delivered.get())
        } finally {
            pass.close()
        }
    }

    @Test
    fun `a live window reaches the diarizer and hands back a run`() {
        val diarizer = FakeDiarizer(provisionalBody = { 2 })
        val runs = CopyOnWriteArrayList<SpeakerRun>()
        val done = CountDownLatch(1)
        val pass =
            DiarizationPass(diarizer, clock = { 0L }, liveEnabled = true, onLive = {
                runs.add(it)
                done.countDown()
            })
        try {
            feed(pass, seconds = 2)

            assertTrue(done.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertEquals(2, runs.first().speaker)
            assertEquals(0f, runs.first().startSeconds, 1e-4f)
            assertEquals(1.5f, runs.first().endSeconds, 1e-4f)
        } finally {
            pass.close()
        }
    }

    @Test
    fun `live windows are off unless enabled`() {
        val diarizer = FakeDiarizer(provisionalBody = { 1 })
        val pass = DiarizationPass(diarizer, clock = { 0L })
        try {
            feed(pass, seconds = 3)
            Thread.sleep(150)

            assertTrue(diarizer.provisionalProcessed.isEmpty())
        } finally {
            pass.close()
        }
    }

    @Test
    fun `a quiet live window never reaches the diarizer`() {
        val diarizer = FakeDiarizer(provisionalBody = { 1 })
        val pass = DiarizationPass(diarizer, clock = { 0L }, liveEnabled = true)
        try {
            feed(pass, seconds = 3, level = 0f)
            Thread.sleep(150)

            assertTrue(diarizer.provisionalProcessed.isEmpty())
        } finally {
            pass.close()
        }
    }

    @Test
    fun `live runs keep the session clock across a dropped segment`() {
        val diarizer = FakeDiarizer(provisionalBody = { 1 })
        val runs = CopyOnWriteArrayList<SpeakerRun>()
        val afterDrop = CountDownLatch(1)
        val pass =
            DiarizationPass(
                diarizer,
                clock = { 0L },
                liveEnabled = true,
                onLive = {
                    runs.add(it)
                    if (it.startSeconds >= 1f) afterDrop.countDown()
                },
            )
        try {
            // A segment ends with no words (an empty endpoint drops it), then
            // speech resumes: the live offset must follow the session clock,
            // not restart at zero. A slow worker may coalesce either window,
            // so only the clock continuity is asserted, not which callbacks
            // survive.
            feed(pass, seconds = 2)
            pass.drop()
            feed(pass, seconds = 2)

            assertTrue(afterDrop.await(WAIT_SECONDS, TimeUnit.SECONDS), "no live run past the drop: ${runs.map { it.startSeconds }}")
        } finally {
            pass.close()
        }
    }

    @Test
    fun `a held live voice never calls back`() {
        val diarizer = FakeDiarizer(provisionalBody = { null })
        val called = CountDownLatch(1)
        val pass = DiarizationPass(diarizer, clock = { 0L }, liveEnabled = true, onLive = { called.countDown() })
        try {
            feed(pass, seconds = 2)
            Thread.sleep(150)

            assertTrue(diarizer.provisionalProcessed.isNotEmpty())
            assertTrue(!called.await(100, TimeUnit.MILLISECONDS))
        } finally {
            pass.close()
        }
    }

    @Test
    fun `an invalidated live window never calls back`() {
        val started = CountDownLatch(1)
        val mayFinish = CountDownLatch(1)
        val diarizer =
            FakeDiarizer(
                provisionalBody = {
                    started.countDown()
                    mayFinish.await(WAIT_SECONDS, TimeUnit.SECONDS)
                    1
                },
            )
        val called = CountDownLatch(1)
        val pass = DiarizationPass(diarizer, clock = { 0L }, liveEnabled = true, onLive = { called.countDown() })
        try {
            feed(pass, seconds = 2)
            assertTrue(started.await(WAIT_SECONDS, TimeUnit.SECONDS))
            pass.invalidate()
            mayFinish.countDown()

            assertTrue(!called.await(300, TimeUnit.MILLISECONDS))
        } finally {
            pass.close()
        }
    }

    private fun bundle(): DiarizationBundle =
        DiarizationBundle(
            id = "diarizer",
            name = "Diarizer",
            sizeMb = 1,
            rtf = 0.0,
            memoryMb = 1,
            files = emptyList(),
        )
}
