package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/** Pins the shared segment buffer's cap and its drain order. */
class SegmentBufferTest {
    @Test
    fun `a drain returns the chunks in order and empties the buffer`() {
        val buffer = SegmentBuffer(maxChunks = 4)
        buffer.add(floatArrayOf(1f, 2f))
        buffer.add(floatArrayOf(3f))

        assertContentEquals(floatArrayOf(1f, 2f, 3f), buffer.drain())
        assertEquals(0, buffer.drain().size)
    }

    @Test
    fun `past the cap the oldest chunk is dropped`() {
        val buffer = SegmentBuffer(maxChunks = 2)
        buffer.add(floatArrayOf(1f))
        buffer.add(floatArrayOf(2f))
        buffer.add(floatArrayOf(3f))

        assertContentEquals(floatArrayOf(2f, 3f), buffer.drain())
    }

    @Test
    fun `clear forgets the buffered chunks`() {
        val buffer = SegmentBuffer(maxChunks = 4)
        buffer.add(floatArrayOf(1f))
        buffer.clear()

        assertEquals(0, buffer.drain().size)
    }
}
