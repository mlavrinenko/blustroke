package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TinyAsrSessionTest {
    private class Fake : TinyStream {
        var next = emptyList<TinyUpdate>()
        var finish = emptyList<TinyUpdate>()
        var resets = 0

        override fun step(samples: FloatArray?): List<TinyUpdate> = if (samples == null) finish else next

        override fun reset() {
            resets++
        }

        override fun release() = Unit
    }

    private val fake = Fake()
    private val session = TinyAsrSession(fake, SegmentCap.TEN)
    private val second = FloatArray(SherpaSession.SAMPLE_RATE)

    private fun update(
        text: String,
        final: Boolean = false,
    ) = TinyUpdate(listOf(RecognizedWord(text, 0f, 1f)), final)

    @Test
    fun `partial changes after a commit never duplicate or erase its prefix`() {
        fake.next = listOf(update("Hello"))
        assertEquals("Hello", session.feed(second).segment)
        fake.next = listOf(update("Hello.", true), update("Why"))
        val open = session.feed(second)
        assertFalse(open.endpoint)
        assertEquals("Hello. Why", open.display)
        fake.next = listOf(update("World!", true), TinyUpdate(emptyList()))
        val closed = session.feed(second)
        assertTrue(closed.endpoint)
        assertEquals("Hello. World!", closed.segment)
        assertEquals(closed.display, WordTimeline.reconstruct(closed.words))
        fake.next = listOf(update("Again"))
        val continued = session.feed(second)
        assertEquals(" Again", continued.segment)
        assertEquals(3f, continued.segmentBaseSeconds)
        assertEquals("Hello. World! Again", continued.display)
    }

    @Test
    fun `a natural endpoint gives the next segment a full cap`() {
        fake.next = listOf(update("Before.", true))
        assertTrue(session.feed(FloatArray(9 * second.size)).endpoint)
        fake.next = listOf(update("After"))
        assertFalse(session.feed(second).endpoint)
        assertEquals(0, fake.resets)
    }

    @Test
    fun `cap flushes full text and restarts the stream on the same timeline`() {
        fake.next = listOf(update("To"))
        fake.finish = listOf(update("Today.", true))
        val tick = session.feed(FloatArray(10 * second.size))
        assertTrue(tick.endpoint)
        assertEquals("Today.", tick.display)
        assertEquals(1, fake.resets)
        fake.next = listOf(update("Now"))
        assertEquals(
            10f,
            session
                .feed(second)
                .segmentWords
                .single()
                .startSeconds,
        )
        fake.finish = listOf(update("Now!", true))
        assertEquals("Today. Now!", session.finish())
        assertEquals(11f, session.displayWords().last().endSeconds)
    }

    @Test
    fun `resume undo and clear preserve the correct time origin`() {
        session.seed("Before.", listOf(RecognizedWord("Before.", 2f, 3f)))
        fake.next = listOf(update("Discard"))
        session.feed(second)
        session.discardSegment()
        fake.next = listOf(update("After"))
        val tick = session.feed(second)
        assertEquals("Before. After", tick.display)
        assertEquals(4f, tick.segmentWords.single().startSeconds)
        session.reset()
        assertTrue(session.displayWords().isEmpty())
        assertEquals(0f, session.sessionSeconds())
        assertEquals("After", session.feed(second).segment)
    }
}
