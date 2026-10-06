package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/** Pins the shared segment buffer's cap and its drain order. */
class SegmentBufferTest {
    private fun chunk(seconds: Float) = FloatArray((seconds * SherpaSession.SAMPLE_RATE).toInt())

    @Test
    fun `a drain returns the chunks in order and empties the buffer`() {
        val buffer = SegmentBuffer(maxSeconds = 1f)
        buffer.add(floatArrayOf(1f, 2f))
        buffer.add(floatArrayOf(3f))

        assertContentEquals(floatArrayOf(1f, 2f, 3f), buffer.drain())
        assertEquals(0, buffer.drain().size)
    }

    @Test
    fun `past the cap the oldest chunk is dropped`() {
        val buffer = SegmentBuffer(maxSeconds = 0.3f)
        for (index in 1..4) {
            buffer.add(FloatArray(1600) { index.toFloat() })
        }

        val drained = buffer.drain()
        assertEquals(4800, drained.size)
        assertEquals(2f, drained.first())
    }

    @Test
    fun `an unbounded buffer keeps every chunk`() {
        val buffer = SegmentBuffer(maxSeconds = null)
        repeat(50) { buffer.add(chunk(0.1f)) }

        assertEquals(50 * 1600, buffer.drain().size)
    }

    @Test
    fun `forCap keeps the cap plus its margin`() {
        val buffer = SegmentBuffer.forCap(SegmentCap.TEN)
        repeat(121) { buffer.add(chunk(0.1f)) }

        assertEquals((12 * SherpaSession.SAMPLE_RATE), buffer.drain().size)
    }

    @Test
    fun `forCap on until-pause is unbounded`() {
        val buffer = SegmentBuffer.forCap(SegmentCap.UNTIL_PAUSE)
        repeat(200) { buffer.add(chunk(0.1f)) }

        assertEquals(200 * 1600, buffer.drain().size)
    }

    @Test
    fun `clear forgets the buffered chunks`() {
        val buffer = SegmentBuffer(maxSeconds = 1f)
        buffer.add(floatArrayOf(1f))
        buffer.clear()

        assertEquals(0, buffer.drain().size)
    }
}
