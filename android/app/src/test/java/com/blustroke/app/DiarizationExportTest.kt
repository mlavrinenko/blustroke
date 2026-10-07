package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pins the turn grouping, the text and JSON writers, the escaping and the
 * format registry. The JSON round-trip runs through the small reader below,
 * so the document a save writes is checked the way another program would read
 * it, not by comparing golden text.
 */
class DiarizationExportTest {
    private fun word(
        text: String,
        start: Float,
        end: Float,
        speaker: Int? = null,
        overlap: Boolean = false,
    ) = RecognizedWord(text, start, end, speaker, overlap)

    @Test
    fun `turns group consecutive words by speaker and slice the transcript`() {
        val words =
            listOf(
                word("HELLO", 0f, 1f, speaker = 1),
                word("THERE", 1f, 2f, speaker = 1),
                word("HI", 2.5f, 3f, speaker = 2),
                word("YOU", 3f, 3.5f, speaker = null),
            )

        assertEquals(
            listOf(
                SpeakerTurn(0f, 2f, 1, "Hello there"),
                SpeakerTurn(2.5f, 3f, 2, "hi"),
                SpeakerTurn(3f, 3.5f, null, "you"),
            ),
            DiarizationExport.turns(words, "Hello there hi you"),
        )
    }

    @Test
    fun `a 0_3 second interjection is its own turn`() {
        val words =
            listOf(
                word("HELLO", 0f, 0.5f, speaker = 1),
                word("WAIT", 0.6f, 0.9f, speaker = 2),
                word("MORE", 0.9f, 1.4f, speaker = 1),
            )

        val turns = DiarizationExport.turns(words, "Hello wait more")

        assertEquals(listOf(1, 2, 1), turns.map { it.speaker })
        assertEquals("Speaker 1: Hello\nSpeaker 2: wait\nSpeaker 1: more\n", DiarizationExport.text(turns))
    }

    @Test
    fun `an overlap word is an uncertain turn in text and JSON`() {
        val words =
            listOf(
                word("HELLO", 0f, 0.5f, speaker = 1),
                word("BOTH", 0.5f, 0.9f, speaker = null, overlap = true),
                word("BYE", 0.9f, 1.4f, speaker = 2),
            )

        val turns = DiarizationExport.turns(words, "Hello both bye")

        assertEquals(listOf(1, null, 2), turns.map { it.speaker })
        assertEquals(listOf(false, true, false), turns.map { it.overlap })
        assertEquals(
            "Speaker 1: Hello\n[overlap] both\nSpeaker 2: bye\n",
            DiarizationExport.text(turns),
        )
        assertEquals(turns, parseTurns(DiarizationExport.json(turns)))
    }

    @Test
    fun `turns are empty when the words cover nothing`() {
        assertEquals(emptyList(), DiarizationExport.turns(emptyList(), ""))
        assertEquals(emptyList(), DiarizationExport.turns(listOf(word("HELLO", 0f, 1f)), ""))
    }

    @Test
    fun `text labels turns and leaves an unlabelled tail bare`() {
        val turns =
            listOf(
                SpeakerTurn(0f, 2f, 1, "Hello there"),
                SpeakerTurn(2f, 2.5f, null, "and you"),
                SpeakerTurn(2.5f, 3f, 2, "bye"),
            )

        assertEquals("Speaker 1: Hello there\nand you\nSpeaker 2: bye\n", DiarizationExport.text(turns))
        assertEquals("", DiarizationExport.text(emptyList()))
    }

    @Test
    fun `json round-trips through a parser`() {
        val turns =
            listOf(
                SpeakerTurn(0.125f, 2.5f, 1, "Hello there"),
                SpeakerTurn(2.5f, 3.75f, 2, "bye"),
                SpeakerTurn(3.75f, 4f, null, "tail"),
            )

        val root = parseRoot(DiarizationExport.json(turns))

        assertEquals("blustroke-diarization", root["format"])
        assertEquals(2.0, root["version"])
        assertEquals(listOf(1.0, 2.0), root["speakers"])
        assertEquals(turns, parseTurns(DiarizationExport.json(turns)))
    }

    @Test
    fun `json escapes quotes backslashes and control characters`() {
        val turn = SpeakerTurn(0f, 1f, 1, "a\"b\\c\nd\te\u0001f")
        val document = DiarizationExport.json(listOf(turn))

        assertTrue(document.contains("a\\\"b\\\\c\\nd\\te\\u0001f"), document)
        assertEquals(listOf(turn), parseTurns(document))
    }

    @Test
    fun `serialize dispatches on the format and the registry names the file facts`() {
        val turns = listOf(SpeakerTurn(0f, 1f, 1, "hi"))

        assertEquals(DiarizationExport.text(turns), DiarizationExport.serialize(DiarizationFormat.TEXT, turns))
        assertEquals(DiarizationExport.json(turns), DiarizationExport.serialize(DiarizationFormat.JSON, turns))
        assertEquals("text/plain", DiarizationExport.formatOf(DiarizationFormat.TEXT).mimeType)
        assertEquals("txt", DiarizationExport.formatOf(DiarizationFormat.TEXT).extension)
        assertEquals("application/json", DiarizationExport.formatOf(DiarizationFormat.JSON).mimeType)
        assertEquals("json", DiarizationExport.formatOf(DiarizationFormat.JSON).extension)
    }

    private fun parseRoot(document: String): Map<String, Any?> {
        @Suppress("UNCHECKED_CAST")
        return JsonReader(document).parse() as Map<String, Any?>
    }

    private fun parseTurns(document: String): List<SpeakerTurn> {
        @Suppress("UNCHECKED_CAST")
        val turns = parseRoot(document)["turns"] as List<Map<String, Any?>>
        return turns.map { turn ->
            SpeakerTurn(
                startSeconds = (turn["start"] as Double).toFloat(),
                endSeconds = (turn["end"] as Double).toFloat(),
                speaker = (turn["speaker"] as? Double)?.toInt(),
                text = turn["text"] as String,
                overlap = turn["overlap"] as? Boolean ?: false,
            )
        }
    }

    /** A minimal JSON reader: enough for the exporter's own documents, strict on shape. */
    private class JsonReader(
        private val text: String,
    ) {
        private var at = 0

        fun parse(): Any? {
            val value = value()
            skipWhitespace()
            check(at == text.length) { "trailing input at $at" }
            return value
        }

        private fun value(): Any? {
            skipWhitespace()
            check(at < text.length) { "unexpected end" }
            return when (val c = text[at]) {
                '{' -> {
                    obj()
                }

                '[' -> {
                    array()
                }

                '"' -> {
                    string()
                }

                't' -> {
                    literal("true", true)
                }

                'f' -> {
                    literal("false", false)
                }

                'n' -> {
                    literal("null", null)
                }

                else -> {
                    check(c.isDigit() || c == '-') { "unexpected '$c' at $at" }
                    number()
                }
            }
        }

        private fun obj(): Map<String, Any?> {
            expect('{')
            val out = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (peek() == '}') {
                at++
                return out
            }
            while (true) {
                skipWhitespace()
                val key = string()
                skipWhitespace()
                expect(':')
                out[key] = value()
                skipWhitespace()
                when (peek()) {
                    ',' -> {
                        at++
                    }

                    '}' -> {
                        at++
                        return out
                    }

                    else -> {
                        error("expected ',' or '}' at $at")
                    }
                }
            }
        }

        private fun array(): List<Any?> {
            expect('[')
            val out = mutableListOf<Any?>()
            skipWhitespace()
            if (peek() == ']') {
                at++
                return out
            }
            while (true) {
                out.add(value())
                skipWhitespace()
                when (peek()) {
                    ',' -> {
                        at++
                    }

                    ']' -> {
                        at++
                        return out
                    }

                    else -> {
                        error("expected ',' or ']' at $at")
                    }
                }
            }
        }

        private fun string(): String {
            expect('"')
            val out = StringBuilder()
            while (true) {
                when (val c = text[at++]) {
                    '"' -> {
                        return out.toString()
                    }

                    '\\' -> {
                        when (val escape = text[at++]) {
                            '"' -> {
                                out.append('"')
                            }

                            '\\' -> {
                                out.append('\\')
                            }

                            '/' -> {
                                out.append('/')
                            }

                            'b' -> {
                                out.append('\b')
                            }

                            'f' -> {
                                out.append('\u000c')
                            }

                            'n' -> {
                                out.append('\n')
                            }

                            'r' -> {
                                out.append('\r')
                            }

                            't' -> {
                                out.append('\t')
                            }

                            'u' -> {
                                out.append(text.substring(at, at + 4).toInt(16).toChar())
                                at += 4
                            }

                            else -> {
                                error("bad escape \\$escape at $at")
                            }
                        }
                    }

                    else -> {
                        out.append(c)
                    }
                }
            }
        }

        private fun number(): Double {
            val start = at
            while (at < text.length && (text[at].isDigit() || text[at] in "-+.eE")) {
                at++
            }
            return text.substring(start, at).toDouble()
        }

        private fun literal(
            token: String,
            value: Any?,
        ): Any? {
            check(text.startsWith(token, at)) { "expected $token at $at" }
            at += token.length
            return value
        }

        private fun expect(c: Char) {
            skipWhitespace()
            check(peek() == c) { "expected '$c' at $at" }
            at++
        }

        private fun peek(): Char = text[at]

        private fun skipWhitespace() {
            while (at < text.length && text[at].isWhitespace()) {
                at++
            }
        }
    }
}
