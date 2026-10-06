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
 * Pins [SecondPass]'s ordering with a fake decoder, so the rules around the
 * second pass are tested without the native recognizer or an Android runtime.
 */
class SecondPassTest {
    private companion object {
        /** One chunk at the second pass's floor, so a submission is decodable. */
        const val CHUNK = SherpaSession.SAMPLE_RATE / 10

        const val WAIT_SECONDS = 5L
    }

    /** A decoder whose body the test controls; records what it was asked to do. */
    private class FakeDecoder(
        private val body: (FloatArray) -> String = { it[0].toInt().toString() },
    ) : OfflineDecoder {
        val decoded = CopyOnWriteArrayList<FloatArray>()
        val released = CountDownLatch(1)

        override fun transcribe(samples: FloatArray): OfflineResult {
            decoded.add(samples)
            return OfflineResult(body(samples))
        }

        override fun release() {
            released.countDown()
        }
    }

    @Test
    fun `a newer submission supersedes a running one`() {
        val started = CountDownLatch(1)
        val mayFinish = CountDownLatch(1)
        val decoder =
            FakeDecoder { samples ->
                if (samples[0] == 1f) {
                    started.countDown()
                    mayFinish.await(WAIT_SECONDS, TimeUnit.SECONDS)
                    "first"
                } else {
                    "second"
                }
            }
        val results = CopyOnWriteArrayList<String>()
        val done = CountDownLatch(1)
        val pass = SecondPass(decoder, clock = { 0L })
        try {
            pass.append(FloatArray(CHUNK) { 1f })
            pass.submit { results.add("stale:${it.text}") }
            assertTrue(started.await(WAIT_SECONDS, TimeUnit.SECONDS))

            pass.append(FloatArray(CHUNK) { 2f })
            pass.submit {
                results.add(it.text)
                done.countDown()
            }
            mayFinish.countDown()

            assertTrue(done.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertEquals(listOf("second"), results)
        } finally {
            pass.close()
        }
    }

    @Test
    fun `an invalidated pass never calls back`() {
        val started = CountDownLatch(1)
        val mayFinish = CountDownLatch(1)
        val decoder =
            FakeDecoder {
                started.countDown()
                mayFinish.await(WAIT_SECONDS, TimeUnit.SECONDS)
                "late"
            }
        val results = CopyOnWriteArrayList<String>()
        val pass = SecondPass(decoder, clock = { 0L })
        try {
            pass.append(FloatArray(CHUNK) { 1f })
            pass.submit { results.add(it.text) }
            assertTrue(started.await(WAIT_SECONDS, TimeUnit.SECONDS))

            pass.invalidate()
            mayFinish.countDown()
            pass.close()

            assertTrue(decoder.released.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertEquals(emptyList(), results)
        } finally {
            pass.close()
        }
    }

    @Test
    fun `close queues the release behind an in-flight decode`() {
        val started = CountDownLatch(1)
        val mayFinish = CountDownLatch(1)
        val decoder =
            FakeDecoder {
                started.countDown()
                mayFinish.await(WAIT_SECONDS, TimeUnit.SECONDS)
                "late"
            }
        val pass = SecondPass(decoder, clock = { 0L })
        pass.append(FloatArray(CHUNK) { 1f })
        pass.submit { }
        assertTrue(started.await(WAIT_SECONDS, TimeUnit.SECONDS))

        pass.close()
        assertFalse(decoder.released.await(200, TimeUnit.MILLISECONDS))

        mayFinish.countDown()
        assertTrue(decoder.released.await(WAIT_SECONDS, TimeUnit.SECONDS))
    }

    @Test
    fun `a segment below the floor is never decoded`() {
        val decoder = FakeDecoder()
        val logs = CopyOnWriteArrayList<String>()
        val pass = SecondPass(decoder, clock = { 0L }, onLog = { logs.add(it) })
        try {
            pass.append(FloatArray(CHUNK - 1) { 1f })
            pass.submit { }
            pass.close()

            assertTrue(decoder.decoded.isEmpty())
            assertEquals(listOf("2pass: segment too short; draft kept"), logs)
        } finally {
            pass.close()
        }
    }

    @Test
    fun `a completed decode reports its audio and wall time`() {
        val reported = CopyOnWriteArrayList<Pair<Double, Long>>()
        val done = CountDownLatch(1)
        val ticks = AtomicLong(0)
        val pass =
            SecondPass(
                FakeDecoder(),
                clock = { ticks.addAndGet(250) },
                onDecode = { seconds, elapsedMs ->
                    reported.add(seconds to elapsedMs)
                    done.countDown()
                },
            )
        try {
            pass.append(FloatArray(CHUNK))
            pass.submit { }

            assertTrue(done.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertEquals(0.1, reported.single().first, 1e-9)
            assertEquals(250L, reported.single().second)
        } finally {
            pass.close()
        }
    }

    @Test
    fun `the buffer drops the oldest chunks past the cap`() {
        val decoder = FakeDecoder()
        val done = CountDownLatch(1)
        val pass = SecondPass(decoder, clock = { 0L })
        try {
            repeat(121) { index -> pass.append(FloatArray(CHUNK) { index.toFloat() }) }
            pass.submit { done.countDown() }

            assertTrue(done.await(WAIT_SECONDS, TimeUnit.SECONDS))
            val samples = decoder.decoded.single()
            assertEquals(120 * CHUNK, samples.size)
            assertEquals(1f, samples[0])
        } finally {
            pass.close()
        }
    }
}
