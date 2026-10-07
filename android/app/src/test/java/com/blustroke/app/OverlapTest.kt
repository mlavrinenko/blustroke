package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Pins the overlap patches and the stream attribution that replaces runs. */
class OverlapTest {
    private val sampleRate = SherpaSession.SAMPLE_RATE

    private fun run(
        start: Float,
        end: Float,
        speaker: Int,
    ) = SpeakerRun(start, end, speaker)

    /** One constant signal; its RMS over any whole frame is [value]. */
    private fun level(
        seconds: Float,
        value: Float,
    ) = FloatArray((seconds * sampleRate).toInt()) { value }

    private fun assertRun(
        expected: SpeakerRun,
        actual: SpeakerRun,
    ) {
        assertEquals(expected.speaker, actual.speaker)
        assertTrue(
            kotlin.math.abs(expected.startSeconds - actual.startSeconds) < 1e-3f &&
                kotlin.math.abs(expected.endSeconds - actual.endSeconds) < 1e-3f,
            "expected $expected, got $actual",
        )
    }

    @Test
    fun `runs that do not overlap make no patch`() {
        val runs = listOf(run(0f, 1f, 1), run(1.5f, 2.5f, 2))

        assertTrue(overlapPatches(runs).isEmpty())
    }

    @Test
    fun `one speaker's own runs make no patch`() {
        val runs = listOf(run(0f, 2f, 1), run(1f, 3f, 1))

        assertTrue(overlapPatches(runs).isEmpty())
    }

    @Test
    fun `two overlapping runs make one padded patch`() {
        val runs = listOf(run(0f, 2f, 1), run(1.5f, 3f, 2))

        val patches = overlapPatches(runs, padSeconds = 0.25f)

        assertEquals(1, patches.size)
        assertTrue(kotlin.math.abs(patches[0].startSeconds - 1.25f) < 1e-3f, "${patches[0]}")
        assertTrue(kotlin.math.abs(patches[0].endSeconds - 2.25f) < 1e-3f, "${patches[0]}")
        assertEquals(setOf(1, 2), patches[0].speakers)
    }

    @Test
    fun `chained overlaps merge into one patch`() {
        val runs = listOf(run(0f, 2.5f, 1), run(1.5f, 3f, 2), run(2.5f, 4f, 1))

        val patches = overlapPatches(runs, padSeconds = 0f)

        assertEquals(1, patches.size)
        assertTrue(kotlin.math.abs(patches[0].startSeconds - 1.5f) < 1e-3f, "${patches[0]}")
        assertTrue(kotlin.math.abs(patches[0].endSeconds - 3f) < 1e-3f, "${patches[0]}")
        assertEquals(setOf(1, 2), patches[0].speakers)
    }

    @Test
    fun `a patch longer than the cap is centred on the overlap`() {
        val runs = listOf(run(0f, 5f, 1), run(1f, 4f, 2))

        val patches = overlapPatches(runs, maxSeconds = 2f, padSeconds = 0.25f)

        assertEquals(1, patches.size)
        // The overlap is [1, 4], centred at 2.5; the cap wins over the pad.
        assertTrue(kotlin.math.abs(patches[0].startSeconds - 1.5f) < 1e-3f, "${patches[0]}")
        assertTrue(kotlin.math.abs(patches[0].endSeconds - 3.5f) < 1e-3f, "${patches[0]}")
        assertEquals(setOf(1, 2), patches[0].speakers)
    }

    @Test
    fun `unusable stream speakers keep the original runs`() {
        val original = listOf(run(0f, 1f, 1))
        val streams = listOf(level(1f, 0.2f), level(1f, 0.1f))
        val patch = OverlapPatch(0f, 1f)

        assertEquals(original, attributedRuns(original, patch, streams, listOf(null, 2)))
        assertEquals(original, attributedRuns(original, patch, streams, listOf(1, 1)))
    }

    @Test
    fun `each frame takes the louder stream`() {
        val original = listOf(run(0f, 1f, 1), run(0f, 1f, 2))
        val first = level(1f, 0f)
        val second = level(1f, 0f)
        for (i in 0 until first.size) {
            if (i < first.size / 2) {
                first[i] = 0.2f
                second[i] = 0.001f
            } else {
                first[i] = 0.001f
                second[i] = 0.2f
            }
        }

        val runs = attributedRuns(original, OverlapPatch(0f, 1f), listOf(first, second), listOf(1, 2))

        // The patch replaces both originals: stream one's half first, then two.
        assertEquals(2, runs.size)
        assertRun(run(0f, 0.5f, 1), runs[0])
        assertRun(run(0.5f, 1f, 2), runs[1])
    }

    @Test
    fun `a frame no stream wins keeps the original speaker`() {
        val original = listOf(run(0f, 1f, 2))
        val streams = listOf(level(1f, 0.2f), level(1f, 0.2f))

        val runs = attributedRuns(original, OverlapPatch(0f, 1f), streams, listOf(1, 2))

        assertEquals(1, runs.size)
        assertRun(run(0f, 1f, 2), runs[0])
    }

    @Test
    fun `original runs are clipped to the patch`() {
        val original = listOf(run(0f, 5f, 1), run(3f, 7f, 2))
        val streams = listOf(level(2f, 0.2f), level(2f, 0.001f))

        val runs = attributedRuns(original, OverlapPatch(3f, 5f), streams, listOf(1, 2))

        assertEquals(3, runs.size)
        assertRun(run(0f, 3f, 1), runs[0])
        assertRun(run(3f, 5f, 1), runs[1])
        assertRun(run(5f, 7f, 2), runs[2])
    }

    @Test
    fun `a word in the patch takes the attributed speaker`() {
        val original = listOf(run(0f, 1f, 1), run(0f, 1f, 2))
        val first = level(1f, 0.2f)
        val second = level(1f, 0.001f)
        val runs = attributedRuns(original, OverlapPatch(0f, 1f), listOf(first, second), listOf(2, 1))
        val words = listOf(RecognizedWord("word", 0.2f, 0.4f), RecognizedWord("other", 0.6f, 0.8f))

        val labelled = labelWords(words, runs)

        assertEquals(2, labelled[0].speaker)
        assertEquals(2, labelled[1].speaker)
    }
}
