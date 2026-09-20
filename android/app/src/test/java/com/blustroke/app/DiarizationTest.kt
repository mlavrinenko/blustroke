package com.blustroke.app

import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Pins the word-to-run alignment and the session speaker numbering. */
class DiarizationTest {
    private fun word(
        text: String,
        start: Float,
        end: Float,
    ) = RecognizedWord(text, start, end)

    private fun run(
        start: Float,
        end: Float,
        speaker: Int,
    ) = SpeakerRun(start, end, speaker)

    @Test
    fun `a word takes the speaker of its largest overlap`() {
        val runs = listOf(run(0f, 2f, 1), run(2f, 3f, 2))

        assertEquals(1, speakerAt(word("a", 1f, 2.1f), runs))
        assertEquals(2, speakerAt(word("b", 2f, 3f), runs))
    }

    @Test
    fun `a word between runs falls back to the nearest edge`() {
        val runs = listOf(run(0f, 2f, 1), run(2.5f, 3f, 2))

        assertEquals(1, speakerAt(word("a", 2.05f, 2.15f), runs))
        assertEquals(2, speakerAt(word("b", 2.35f, 2.45f), runs))
    }

    @Test
    fun `a word far from every run stays unlabelled`() {
        val runs = listOf(run(0f, 1f, 1), run(4f, 5f, 2))

        assertNull(speakerAt(word("a", 2f, 2.5f), runs))
        assertNull(speakerAt(word("b", 3f, 3.5f), runs))
    }

    @Test
    fun `labelling marks every covered word and keeps the rest null`() {
        val words = listOf(word("one", 0.1f, 0.5f), word("two", 1.5f, 1.9f), word("three", 3f, 3.2f))
        val labelled = labelWords(words, listOf(run(0f, 1f, 3), run(1f, 2f, 4)))

        assertEquals(listOf(3, 4, null), labelled.map { it.speaker })
        assertEquals(words.map { it.text }, labelled.map { it.text })
    }

    @Test
    fun `alternating voices keep their numbers across ten segments`() {
        val book = SpeakerBook(cap = 8)
        val first = floatArrayOf(1f, 0f, 0f, 0f)
        val second = floatArrayOf(0f, 1f, 0f, 0f)

        for (round in 1..10) {
            assertEquals(1, book.assign(first), "round $round")
            assertEquals(2, book.assign(second), "round $round")
        }
        assertEquals(2, book.size)
    }

    @Test
    fun `a weak resemblance joins the existing speaker instead of duplicating`() {
        val book = SpeakerBook(cap = 8)
        assertEquals(1, book.assign(floatArrayOf(1f, 0f)))

        // Cosine similarity 0.3: above the floor, below a confident match.
        val weak = floatArrayOf(0.3f, sqrt(1f - 0.3f * 0.3f))
        assertEquals(1, book.assign(weak))
        assertEquals(1, book.size)
    }

    @Test
    fun `past the cap a stranger matches its nearest speaker`() {
        val book = SpeakerBook(cap = 2)
        assertEquals(1, book.assign(floatArrayOf(1f, 0f, 0f)))
        assertEquals(2, book.assign(floatArrayOf(0f, 1f, 0f)))

        val stranger = floatArrayOf(0f, 0f, 1f)
        val assigned = book.assign(stranger)
        assertTrue(assigned == 1 || assigned == 2, "assigned $assigned")
        assertEquals(2, book.size)
    }

    @Test
    fun `a reset starts the next voice at speaker one`() {
        val book = SpeakerBook(cap = 8)
        assertEquals(1, book.assign(floatArrayOf(1f, 0f)))
        book.reset()
        assertEquals(0, book.size)
        assertEquals(1, book.assign(floatArrayOf(0f, 1f)))
    }
}
