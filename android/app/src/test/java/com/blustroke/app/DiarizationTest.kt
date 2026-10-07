package com.blustroke.app

import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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

    /**
     * Fills a capped book with two voices, then assigns a stranger through
     * [assign] and asserts it folds into one of them instead of minting a
     * third speaker.
     */
    private fun assertStrangerFolds(assign: (SpeakerBook, FloatArray) -> Int?) {
        val book = SpeakerBook(cap = 2)
        assertEquals(1, book.assign(floatArrayOf(1f, 0f, 0f)))
        assertEquals(2, book.assign(floatArrayOf(0f, 1f, 0f)))

        val stranger = floatArrayOf(0f, 0f, 1f)
        val assigned = assign(book, stranger)
        assertTrue(assigned == 1 || assigned == 2, "assigned $assigned")
        assertEquals(2, book.size)
    }

    @Test
    fun `a word takes the speaker of its largest overlap`() {
        val runs = listOf(run(0f, 2f, 1), run(2f, 3f, 2))

        assertEquals(1, speakerAt(word("a", 1f, 2.1f), runs))
        assertEquals(2, speakerAt(word("b", 2f, 3f), runs))
    }

    @Test
    fun `a word in a short gap falls back to the nearest run edge`() {
        val runs = listOf(run(0f, 2f, 1), run(2.5f, 3f, 2))

        assertEquals(1, speakerAt(word("a", 2.05f, 2.15f), runs))
        assertEquals(2, speakerAt(word("b", 2.35f, 2.45f), runs))
    }

    @Test
    fun `a word beyond the edge tolerance is claimed by neither`() {
        val runs = listOf(run(0f, 1f, 1), run(3f, 4f, 2))

        assertNull(speakerAt(word("a", 1.6f, 1.8f), runs))
        assertNull(speakerAt(word("b", 2.2f, 2.4f), runs))
    }

    @Test
    fun `a word where two runs overlap is marked overlap, never one speaker`() {
        val runs = listOf(run(0f, 2f, 1), run(1f, 3f, 2))
        val labelled = labelWords(listOf(word("both", 0.5f, 1.5f), word("later", 2f, 2.5f)), runs)

        assertNull(labelled[0].speaker)
        assertTrue(labelled[0].overlap)
        assertEquals(2, labelled[1].speaker)
        assertFalse(labelled[1].overlap)
    }

    @Test
    fun `a word outside the overlap keeps its run's speaker`() {
        val runs = listOf(run(0f, 2f, 1), run(1f, 3f, 2))

        assertEquals(1, speakerAt(word("early", 0f, 0.5f), runs))
        assertEquals(2, speakerAt(word("late", 2.5f, 3f), runs))
    }

    @Test
    fun `a later pass clears an overlap mark it can attribute`() {
        val marked = listOf(word("a", 0f, 0.5f).copy(overlap = true))

        val labelled = labelWords(marked, listOf(run(0f, 1f, 4)))

        assertEquals(4, labelled.single().speaker)
        assertFalse(labelled.single().overlap)
    }

    @Test
    fun `a gap run leaves its words unlabelled and unmarked`() {
        val runs = listOf(run(0f, 1f, 3), SpeakerRun(1f, 2f, null), run(2f, 3f, 4))
        val words = listOf(word("a", 0.1f, 0.5f), word("b", 1.2f, 1.4f), word("c", 2.2f, 2.5f))

        val labelled = labelWords(words, runs)

        assertEquals(listOf(3, null, 4), labelled.map { it.speaker })
        assertEquals(listOf(false, false, false), labelled.map { it.overlap })
    }

    @Test
    fun `uncovered speech subtracts the runs exactly`() {
        val runs = listOf(run(1f, 2f, 1), run(3f, 4f, 2))
        val regions = listOf(SpeakerRun(0f, 5f, null))

        assertEquals(
            listOf(SpeakerRun(0f, 1f, null), SpeakerRun(2f, 3f, null), SpeakerRun(4f, 5f, null)),
            uncoveredSpeech(runs, regions),
        )
    }

    @Test
    fun `uncovered speech drops a region the runs already cover`() {
        assertEquals(
            emptyList<SpeakerRun>(),
            uncoveredSpeech(listOf(run(0f, 5f, 1)), listOf(SpeakerRun(1f, 2f, null))),
        )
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
    fun `an unclaimed word keeps the label an earlier pass gave it`() {
        val words = listOf(word("a", 0f, 1f).copy(speaker = 3), word("b", 5f, 6f))

        val labelled = labelWords(words, listOf(run(4f, 7f, 1)))

        assertEquals(listOf(3, 1), labelled.map { it.speaker })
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
    fun `an unmatched voice takes a new speaker while the cap has room`() {
        val book = SpeakerBook(cap = 8)
        assertEquals(1, book.assign(floatArrayOf(1f, 0f)))

        // Cosine similarity 0.3: below the match threshold, so a new voice.
        val stranger = floatArrayOf(0.3f, sqrt(1f - 0.3f * 0.3f))
        assertEquals(2, book.assign(stranger))
        assertEquals(2, book.size)
    }

    @Test
    fun `averaging unit vectors returns their normalized mean`() {
        val mean = averageEmbeddings(listOf(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)))!!

        // The mean (0.5, 0.5) is re-normalized to (0.7071, 0.7071).
        assertEquals(0.70710677f, mean[0], 1e-5f)
        assertEquals(0.70710677f, mean[1], 1e-5f)
    }

    @Test
    fun `averaging skips degenerate vectors and rejects an empty list`() {
        assertNull(averageEmbeddings(emptyList()))
        assertNull(averageEmbeddings(listOf(floatArrayOf(0f, 0f))))
        assertEquals(1f, averageEmbeddings(listOf(floatArrayOf(0f, 0f), floatArrayOf(1f, 0f)))!![0], 1e-5f)
    }

    @Test
    fun `a word in a wide gap is never given the dominant speaker`() {
        val words = listOf(word("a", 2.5f, 2.6f), word("b", 4.5f, 4.6f))
        val labelled = labelWords(words, listOf(run(0f, 2f, 1), run(3f, 4f, 2)))

        assertNull(labelled[0].speaker)
        assertNull(labelled[1].speaker)
    }

    @Test
    fun `past the cap a stranger matches its nearest speaker`() {
        assertStrangerFolds { book, stranger -> book.assign(stranger) }
    }

    @Test
    fun `a reset starts the next voice at speaker one`() {
        val book = SpeakerBook(cap = 8)
        assertEquals(1, book.assign(floatArrayOf(1f, 0f)))
        book.reset()
        assertEquals(0, book.size)
        assertEquals(1, book.assign(floatArrayOf(0f, 1f)))
    }

    @Test
    fun `the first provisional voice is held until it repeats`() {
        val book = SpeakerBook(cap = 8)

        assertNull(book.assignProvisional(floatArrayOf(1f, 0f, 0f)))
        assertEquals(1, book.assignProvisional(floatArrayOf(1f, 0f, 0f)))
        assertEquals(1, book.size)
    }

    @Test
    fun `a one-off room-tone window never takes a cap slot`() {
        val book = SpeakerBook(cap = 2)

        // A quiet pre-speech window is not a voice, even though it passes the
        // pass's RMS gate and the extractor returns a vector for it.
        assertNull(book.assignProvisional(floatArrayOf(0f, 1f)))
        // The first real voice is held, then named Speaker 1.
        val voice = floatArrayOf(1f, 0f)
        assertNull(book.assignProvisional(voice))
        assertEquals(1, book.assignProvisional(voice))
        // With the cap at two, the second voice still has its own number.
        val other = floatArrayOf(0f, 0f, 1f)
        assertNull(book.assignProvisional(other))
        assertEquals(2, book.assignProvisional(other))
    }

    @Test
    fun `a new provisional voice is held until it repeats`() {
        val book = SpeakerBook(cap = 8)
        assertNull(book.assignProvisional(floatArrayOf(1f, 0f, 0f)))
        assertEquals(1, book.assignProvisional(floatArrayOf(1f, 0f, 0f)))

        // Cosine 0.3 to Speaker 1: a stranger, held on its first window.
        val stranger = floatArrayOf(0.3f, sqrt(1f - 0.3f * 0.3f), 0f)
        assertNull(book.assignProvisional(stranger))
        assertEquals(2, book.assignProvisional(stranger))
        assertEquals(2, book.size)
    }

    @Test
    fun `a one-off provisional stranger never opens a speaker`() {
        val book = SpeakerBook(cap = 8)
        assertNull(book.assignProvisional(floatArrayOf(1f, 0f, 0f)))
        assertEquals(1, book.assignProvisional(floatArrayOf(1f, 0f, 0f)))
        assertNull(book.assignProvisional(floatArrayOf(0f, 1f, 0f)))

        // The next window is the known voice: the held stranger is dropped.
        assertEquals(1, book.assignProvisional(floatArrayOf(1f, 0f, 0f)))
        assertEquals(1, book.size)
    }

    @Test
    fun `an offline assign names a held voice and clears the hold`() {
        val book = SpeakerBook(cap = 8)
        assertEquals(1, book.assign(floatArrayOf(1f, 0f)))
        val stranger = floatArrayOf(0f, 1f)
        assertNull(book.assignProvisional(stranger))

        // The accurate pass names the stranger itself, so the hold is moot.
        assertEquals(2, book.assign(stranger))
        assertEquals(2, book.assignProvisional(stranger))
        assertEquals(2, book.size)
    }

    @Test
    fun `live windows never pull an existing centroid toward another voice`() {
        val book = SpeakerBook(cap = 8)
        assertNull(book.assignProvisional(floatArrayOf(1f, 0f, 0f)))
        assertEquals(1, book.assignProvisional(floatArrayOf(1f, 0f, 0f)))

        // A turn-boundary window at cosine 0.5 to Speaker 1, twice: absorbing it
        // would drag the centroid half way to the other voice and fold it in.
        val boundary = floatArrayOf(0.5f, sqrt(1f - 0.5f * 0.5f), 0f)
        assertEquals(1, book.assignProvisional(boundary))
        assertEquals(1, book.assignProvisional(boundary))

        // The other voice must still get its own speaker.
        val other = floatArrayOf(0f, 1f, 0f)
        assertNull(book.assignProvisional(other))
        assertEquals(2, book.assignProvisional(other))
    }

    @Test
    fun `past the cap a provisional stranger folds into its nearest speaker`() {
        assertStrangerFolds { book, stranger -> book.assignProvisional(stranger) }
    }

    @Test
    fun `rms measures a window's level`() {
        assertEquals(0f, rms(FloatArray(0)))
        assertEquals(0f, rms(FloatArray(10)))
        assertEquals(0.5f, rms(FloatArray(10) { 0.5f }), 1e-6f)
    }

    @Test
    fun `matchAmong picks the closest candidate and mints nothing`() {
        val book = SpeakerBook(cap = 2)
        assertEquals(1, book.assign(floatArrayOf(1f, 0f, 0f)))
        assertEquals(2, book.assign(floatArrayOf(0f, 1f, 0f)))

        val match = book.matchAmong(setOf(1, 2), floatArrayOf(0.9f, 0.1f, 0f))

        assertEquals(1, match?.first)
        assertTrue(match!!.second > 0.9f, "${match.second}")
        assertEquals(2, book.size)

        // A vector unlike either candidate still only picks one of them.
        val stranger = book.matchAmong(setOf(1, 2), floatArrayOf(0f, 0f, 1f))
        assertTrue(stranger!!.first == 1 || stranger.first == 2, "${stranger.first}")
        assertEquals(2, book.size)
    }
}
