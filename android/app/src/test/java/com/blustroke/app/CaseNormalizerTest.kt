package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertEquals

/** The sentence-case rules the recognizer output passes through. */
class CaseNormalizerTest {
    private val cases =
        listOf(
            "" to "",
            "hello world" to "Hello world",
            "THE QUICK BROWN FOX" to "The quick brown fox",
            "the quick brown fox. i am here" to "The quick brown fox. I am here",
            "i'm here i'll stay" to "I'm here I'll stay",
            "i've seen it i'd go" to "I've seen it I'd go",
            "hello. world! are you there? yes" to "Hello. World! Are you there? Yes",
            "HELLO\nWORLD" to "Hello\nWorld",
            "  HELLO   WORLD" to "  Hello   world",
            "IS THIS I OR I'M" to "Is this I or I'm",
            "HELLO " to "Hello ",
            "你好。world！hello" to "你好。World！Hello",
            "你好？world" to "你好？World",
        )

    @Test
    fun `normalizes the table of rules`() {
        for ((input, expected) in cases) {
            assertEquals(expected, CaseNormalizer.normalize(input), "input=<$input>")
        }
    }

    @Test
    fun `does not capitalise an i inside a word`() {
        assertEquals("This is it", CaseNormalizer.normalize("THIS IS IT"))
        assertEquals("Night", CaseNormalizer.normalize("NIGHT"))
    }

    @Test
    fun `is idempotent`() {
        for ((input, _) in cases) {
            val once = CaseNormalizer.normalize(input)
            assertEquals(once, CaseNormalizer.normalize(once), "input=<$input>")
        }
    }

    @Test
    fun `only rewrites case, never length or spacing`() {
        for ((input, _) in cases) {
            val out = CaseNormalizer.normalize(input)
            assertEquals(input.length, out.length, "input=<$input>")
            assertEquals(input.filter { !it.isLetter() }, out.filter { !it.isLetter() }, "input=<$input>")
        }
    }
}
