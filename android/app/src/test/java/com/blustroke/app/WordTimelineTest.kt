package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Pins the token-to-word grouping, the transcript join and the coverage trim
 * that the service's published timeline runs through. No native recognizer, so
 * every token shape the catalog's families produce can be written by hand.
 */
class WordTimelineTest {
    private fun word(
        text: String,
        start: Float,
        end: Float,
    ) = RecognizedWord(text, start, end)

    @Test
    fun `bpe word starts split and continuations join`() {
        val words =
            WordTimeline.fromTokens(
                tokens = listOf(" HEL", "LO", " WORLD"),
                timestamps = floatArrayOf(0.1f, 0.2f, 0.5f),
                segmentSeconds = 1.0f,
            )

        assertEquals(listOf(word("HELLO", 0.1f, 0.5f), word("WORLD", 0.5f, 1.0f)), words)
    }

    @Test
    fun `byte bpe marker starts a word and byte fallback decodes to one`() {
        val words =
            WordTimeline.fromTokens(
                tokens = listOf("\u2581HE", "<0xE2>", "<0x82>", "<0xAC>", "\u2581X"),
                timestamps = floatArrayOf(0.0f, 0.1f, 0.2f, 0.3f, 0.4f),
                segmentSeconds = 0.8f,
            )

        assertEquals(listOf(word("HE\u20AC", 0.0f, 0.4f), word("X", 0.4f, 0.8f)), words)
    }

    @Test
    fun `cjk tokens are one word each and join without spaces`() {
        val words =
            WordTimeline.fromTokens(
                tokens = listOf("\u4F60", "\u597D", "\u4E16", "\u754C"),
                timestamps = floatArrayOf(0.0f, 0.2f, 0.4f, 0.6f),
                segmentSeconds = 0.8f,
            )

        assertEquals(4, words.size)
        assertEquals("\u4F60\u597D\u4E16\u754C", WordTimeline.reconstruct(words))
    }

    @Test
    fun `an empty result has no timeline`() {
        assertTrue(WordTimeline.fromTokens(emptyList(), FloatArray(0), 1.0f).isEmpty())
    }

    @Test
    fun `tokens without timestamps have no timeline`() {
        assertTrue(WordTimeline.fromTokens(listOf(" HELLO", " WORLD"), FloatArray(0), 1.0f).isEmpty())
        assertTrue(WordTimeline.fromTokens(listOf(" HELLO", " WORLD"), floatArrayOf(0.1f), 1.0f).isEmpty())
    }

    @Test
    fun `a single token still ends at the segment or one frame later`() {
        val long = WordTimeline.fromTokens(listOf(" HEY"), floatArrayOf(0.2f), 0.5f)
        val short = WordTimeline.fromTokens(listOf(" HEY"), floatArrayOf(0.2f), 0.1f).single()

        assertEquals(listOf(word("HEY", 0.2f, 0.5f)), long)
        assertEquals("HEY", short.text)
        assertEquals(0.2f, short.startSeconds)
        assertEquals(0.24f, short.endSeconds, 1e-6f)
    }

    @Test
    fun `reconstruct drops the spaces the engine drops`() {
        assertEquals(
            "THE QUICK.",
            WordTimeline.reconstruct(
                listOf(word("THE", 0f, 1f), word("QUICK", 1f, 2f), word(".", 2f, 2.1f)),
            ),
        )
        assertEquals(
            "\u4F60\u597D\uFF01",
            WordTimeline.reconstruct(listOf(word("\u4F60", 0f, 1f), word("\u597D", 1f, 2f), word("\uFF01", 2f, 2.1f))),
        )
    }

    @Test
    fun `wordsForText keeps the prefix that covers the trimmed text`() {
        val words =
            listOf(
                word("HELLO", 0f, 1f),
                word("PLEASE", 1f, 2f),
                word("SEND", 2f, 3f),
                word("NOW", 3f, 4f),
            )

        assertEquals(words.take(2), WordTimeline.wordsForText(words, "Hello please"))
        assertEquals(words, WordTimeline.wordsForText(words, "Hello please send now"))
        assertTrue(WordTimeline.wordsForText(words, "").isEmpty())
    }

    @Test
    fun `wordRanges mark each word and drop the separator spaces`() {
        val words =
            listOf(
                word("HELLO", 0f, 1f),
                word(",", 1f, 1.1f),
                word("WORLD", 1.1f, 2f),
            )

        assertEquals(
            listOf(0 until 5, 5 until 6, 7 until 12),
            WordTimeline.wordRanges(words, "Hello, world"),
        )
        assertEquals(
            listOf(0 until 1, 1 until 2, 2 until 3),
            WordTimeline.wordRanges(
                listOf(word("\u4F60", 0f, 1f), word("\u597D", 1f, 2f), word("\uFF01", 2f, 2.1f)),
                "\u4F60\u597D\uFF01",
            ),
        )
        assertTrue(WordTimeline.wordRanges(words, "Hel").isEmpty())
        assertEquals(listOf(0 until 5), WordTimeline.wordRanges(words, "Hello"))
    }

    @Test
    fun `the ledger keeps committed and partial words in transcript order`() {
        val ledger = WordLedger()
        ledger.setPartial(listOf(word("ONE", 0f, 1f)))
        assertEquals(listOf(word("ONE", 0f, 1f)), ledger.display())

        ledger.commit()
        ledger.setPartial(listOf(word("TWO", 0f, 1f)))
        assertEquals(listOf(word("ONE", 0f, 1f), word("TWO", 0f, 1f)), ledger.display())

        ledger.discard()
        assertEquals(listOf(word("ONE", 0f, 1f)), ledger.display())
    }

    @Test
    fun `a revision replaces only the last segment's words`() {
        val ledger = WordLedger()
        ledger.setPartial(listOf(word("HELLO", 0f, 1f)))
        ledger.commit()
        ledger.setPartial(listOf(word("BLUSH", 0f, 1f), word("STROKE", 1f, 2f)))
        ledger.commit()

        ledger.revise(listOf(word("BLUSTROKE", 0f, 2f)))
        assertEquals(
            listOf(word("HELLO", 0f, 1f), word("BLUSTROKE", 0f, 2f)),
            ledger.display(),
        )

        ledger.revise(null)
        assertEquals(
            listOf(word("HELLO", 0f, 1f), word("BLUSTROKE", 0f, 2f)),
            ledger.display(),
        )
    }

    @Test
    fun `reset forgets and seed adopts committed words`() {
        val ledger = WordLedger()
        ledger.setPartial(listOf(word("HELLO", 0f, 1f)))
        ledger.commit()

        ledger.reset()
        assertTrue(ledger.display().isEmpty())

        ledger.seed(listOf(word("CARRIED", 0f, 1f)))
        assertEquals(listOf(word("CARRIED", 0f, 1f)), ledger.display())
    }

    @Test
    fun `a late pass labels its own segment after a newer one committed`() {
        val ledger = WordLedger()
        ledger.setPartial(listOf(word("HELLO", 0f, 1f)))
        ledger.commit()
        val first = ledger.lastIndex

        ledger.setPartial(listOf(word("AGAIN", 0f, 1f)))
        ledger.commit()

        assertTrue(ledger.label(first, listOf(SpeakerRun(0f, 1f, 4))))
        assertEquals(listOf(4, null), ledger.display().map { it.speaker })
    }

    @Test
    fun `an unknown segment index is refused`() {
        val ledger = WordLedger()
        ledger.setPartial(listOf(word("HELLO", 0f, 1f)))
        ledger.commit()

        assertFalse(ledger.label(ledger.lastIndex + 1, listOf(SpeakerRun(0f, 1f, 3))))
        assertEquals(listOf<Int?>(null), ledger.display().map { it.speaker })
    }

    @Test
    fun `a revision relabels the new words from the kept runs`() {
        val ledger = WordLedger()
        ledger.setPartial(listOf(word("BLUSH", 0f, 0.5f), word("STROKE", 0.5f, 1f)))
        ledger.commit()
        assertTrue(ledger.label(ledger.lastIndex, listOf(SpeakerRun(0f, 1f, 2))))

        ledger.revise(listOf(word("BLUSTROKE", 0f, 1f)))
        assertEquals(
            listOf(word("BLUSTROKE", 0f, 1f).copy(speaker = 2)),
            ledger.display(),
        )
    }

    @Test
    fun `a reset refuses a pending label pass`() {
        val ledger = WordLedger()
        ledger.setPartial(listOf(word("ONE", 0f, 1f)))
        ledger.commit()
        val pending = ledger.lastIndex

        ledger.reset()
        assertFalse(ledger.label(pending, listOf(SpeakerRun(0f, 1f, 2))))
        assertTrue(ledger.display().isEmpty())
    }

    @Test
    fun `a committed base moves segment runs onto the session clock`() {
        val ledger = WordLedger()
        ledger.setPartial(listOf(word("HELLO", 5.1f, 5.9f)))
        ledger.commit(baseSeconds = 5f)
        assertEquals(5f, ledger.lastBaseSeconds)

        assertTrue(ledger.label(ledger.lastIndex, listOf(SpeakerRun(0.1f, 0.9f, 2))))
        assertEquals(
            listOf(word("HELLO", 5.1f, 5.9f).copy(speaker = 2)),
            ledger.display(),
        )
    }

    @Test
    fun `a rewrite after a based commit keeps the labels and the clock`() {
        val ledger = WordLedger()
        ledger.setPartial(listOf(word("HELLO", 5.1f, 5.9f)))
        ledger.commit(baseSeconds = 5f)
        assertTrue(ledger.label(ledger.lastIndex, listOf(SpeakerRun(0.1f, 0.9f, 2))))

        ledger.revise(listOf(word("HELLO", 0.1f, 0.9f)))
        assertEquals(
            listOf(word("HELLO", 5.1f, 5.9f).copy(speaker = 2)),
            ledger.display(),
        )
    }

    @Test
    fun `a session pass relabels every segment`() {
        val ledger = WordLedger()
        ledger.setPartial(listOf(word("HELLO", 0f, 1f)))
        ledger.commit()
        ledger.setPartial(listOf(word("AGAIN", 2f, 3f)))
        ledger.commit()

        val timeline = ledger.labelAll(listOf(SpeakerRun(0f, 1f, 1), SpeakerRun(2f, 3f, 2)))

        assertEquals(listOf(1, 2), timeline?.map { it.speaker })
    }

    @Test
    fun `a session pass leaves a segment outside its span alone`() {
        val ledger = WordLedger()
        ledger.setPartial(listOf(word("OLD", 0f, 1f)))
        ledger.commit()
        assertTrue(ledger.label(ledger.lastIndex, listOf(SpeakerRun(0f, 1f, 1))))
        ledger.setPartial(listOf(word("NEW", 20f, 21f)))
        ledger.commit()

        val timeline = ledger.labelAll(listOf(SpeakerRun(20f, 21f, 2)))

        assertEquals(listOf(1, 2), timeline?.map { it.speaker })
    }

    @Test
    fun `live runs colour the in-progress words and the offline pass replaces them`() {
        val ledger = WordLedger()
        ledger.setPartial(listOf(word("HELLO", 0.1f, 0.4f), word("AGAIN", 1.0f, 1.3f)))
        ledger.addLiveRun(SpeakerRun(0f, 1.5f, 3))
        assertEquals(listOf(3, 3), ledger.display().map { it.speaker })

        // The provisional labels ride into the committed segment.
        ledger.commit()
        assertEquals(listOf(3, 3), ledger.display().map { it.speaker })

        // The accurate pass overwrites them.
        assertTrue(ledger.label(ledger.lastIndex, listOf(SpeakerRun(0f, 1.5f, 7))))
        assertEquals(listOf(7, 7), ledger.display().map { it.speaker })
    }

    @Test
    fun `live window overlap is not simultaneous speech`() {
        val ledger = WordLedger()
        // One word inside the first window, one straddling the tiled seam:
        // consecutive live windows overlap by 0.5 s, so their runs would
        // concur at every speaker change; the tiling pulls the second run's
        // start up to the first's end, leaving runs that only touch, and
        // neither word may be underlined.
        ledger.setPartial(listOf(word("ONE", 1.2f, 1.4f), word("SEAM", 1.4f, 1.6f)))
        ledger.addLiveRun(SpeakerRun(0f, 1.5f, 3))
        ledger.addLiveRun(SpeakerRun(1f, 2.5f, 4))

        val display = ledger.display()
        assertFalse(display[0].overlap)
        assertEquals(3, display[0].speaker)
        assertFalse(display[1].overlap)
        assertEquals(3, display[1].speaker)
    }

    @Test
    fun `a live run does not colour words outside its span`() {
        val ledger = WordLedger()
        ledger.setPartial(listOf(word("FAR", 8f, 8.3f)))
        ledger.addLiveRun(SpeakerRun(0f, 1.5f, 2))

        assertEquals(listOf<Int?>(null), ledger.display().map { it.speaker })
    }

    @Test
    fun `discard and reset drop the live runs`() {
        val ledger = WordLedger()
        ledger.setPartial(listOf(word("ONE", 0f, 1f)))
        ledger.addLiveRun(SpeakerRun(0f, 1.5f, 2))
        ledger.discard()
        assertTrue(ledger.display().isEmpty())

        ledger.setPartial(listOf(word("ONE", 0f, 1f)))
        ledger.addLiveRun(SpeakerRun(0f, 1.5f, 2))
        ledger.reset()
        assertTrue(ledger.display().isEmpty())
    }
}
