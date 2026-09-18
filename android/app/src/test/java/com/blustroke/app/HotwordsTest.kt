package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Pins the hotword store and the string the recognizer's stream is built from. */
class HotwordsTest {
    @Test
    fun `the store round-trips phrases and scores`() {
        val stored = encodeHotwords(listOf(Hotword("Blustroke"), Hotword("Kubernetes", 2.0f)))

        assertEquals("Blustroke\nKubernetes :2.0", stored)
        assertEquals(listOf(Hotword("Blustroke"), Hotword("Kubernetes", 2.0f)), parseHotwords(stored))
    }

    @Test
    fun `parsing drops blanks duplicates lone scores and bad characters`() {
        val stored = "Blustroke\n\n  \nBlustroke\n:2.0\nblustroke\na/b\nKubernetes :2.0"

        assertEquals(
            listOf(Hotword("Blustroke"), Hotword("Kubernetes", 2.0f)),
            parseHotwords(stored),
        )
    }

    @Test
    fun `a phrase may carry its score with or without a space`() {
        assertEquals(Hotword("Blustroke", 3.0f), parseHotword("Blustroke:3.0"))
        assertEquals(Hotword("Blustroke", 3.5f), parseHotword(" Blustroke : 3.5 "))
        assertNull(parseHotword("Blustroke:"))
        assertNull(parseHotword(":3.0"))
        assertNull(parseHotword("Blustroke :x"))
    }

    @Test
    fun `the stream string uppercases and separates phrases with a slash`() {
        assertEquals(
            "BLUSTROKE/KUBERNETES :2.0",
            hotwordStreamText(listOf(Hotword("blustroke"), Hotword("Kubernetes", 2.0f))),
        )
        assertEquals("", hotwordStreamText(emptyList()))
    }

    @Test
    fun `the editor refuses blanks duplicates bad scores and separators`() {
        val existing = listOf(Hotword("Blustroke"))

        assertEquals(HotwordError.EMPTY, hotwordProblem("  ", existing))
        assertEquals(HotwordError.DUPLICATE, hotwordProblem("blustroke", existing))
        assertEquals(HotwordError.SCORE, hotwordProblem("Blustroke:", existing))
        assertEquals(HotwordError.SCORE, hotwordProblem("Blustroke :x", existing))
        assertEquals(HotwordError.INVALID, hotwordProblem("a/b", existing))
        assertNull(hotwordProblem("Kubernetes :2.0", existing))
    }
}
