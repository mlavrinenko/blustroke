package com.blustroke.proto

import java.nio.charset.StandardCharsets
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Runs the same golden vectors the Rust `proto` suite reads.
 *
 * `proto/testdata/vectors.txt` is wired in as a test resource by this module's
 * Gradle build, so the two codecs are checked against one set of frozen bytes.
 */
class GoldenVectorsTest {
    private val records: List<Record> = load()

    @Test
    fun frameVectorsEncodeAndRoundTrip() {
        for (record in records.filter { it.kind == "frame" }) {
            val kind = field(record, 0)
            val text = hexToString(field(record, 1))
            val encoded = hexToBytes(field(record, 2))
            val frame = frameFrom(kind, text)

            val out = ByteArray(encoded.size)
            val written = frame.encode(out)
            assertContentEquals(encoded, out, "encoding $kind $text")
            assertEquals(encoded.size, written)

            val (decoded, consumed) = Frame.decode(encoded)
            assertEquals(frame, decoded)
            assertEquals(encoded.size, consumed)
        }
    }

    @Test
    fun chordVectorsEncodeAndRoundTrip() {
        for (record in records.filter { it.kind == "chord" }) {
            val bits = parseHexU8(field(record, 0))
            val mods = Mods.fromBits(bits)
            val scancode = parseHexU8(field(record, 1))
            assertTrue(isChordScancode(scancode), "vector key is allowed")
            val encoded = hexToBytes(field(record, 2))
            val frame = Frame.Key(mods, scancode)

            val out = ByteArray(encoded.size)
            assertEquals(encoded.size, frame.encode(out))
            assertContentEquals(encoded, out, "encoding chord $bits $scancode")

            val (decoded, consumed) = Frame.decode(encoded)
            assertEquals(frame, decoded)
            assertEquals(encoded.size, consumed)
        }
    }

    @Test
    fun versionVectorsEncodeAndRoundTrip() {
        for (record in records.filter { it.kind == "version" }) {
            val version = field(record, 0).toInt()
            val encoded = hexToBytes(field(record, 1))
            val frame = Frame.Version(version)

            val out = ByteArray(encoded.size)
            assertEquals(encoded.size, frame.encode(out))
            assertContentEquals(encoded, out, "encoding version $version")

            val (decoded, consumed) = Frame.decode(encoded)
            assertEquals(frame, decoded)
            assertEquals(encoded.size, consumed)
        }
    }

    @Test
    fun frameVectorsDecodeFromALongerBuffer() {
        for (record in records.filter { it.kind == "decode_front" }) {
            val buffer = hexToBytes(field(record, 0))
            val kind = field(record, 1)
            val text = hexToString(field(record, 2))
            val consumed = field(record, 3).toInt()

            val (decoded, got) = Frame.decode(buffer)
            assertEquals(frameFrom(kind, text), decoded)
            assertEquals(consumed, got)
        }
    }

    @Test
    fun decodeErrorVectorsMatch() {
        for (record in records.filter { it.kind == "decode_err" }) {
            val buffer = hexToBytes(field(record, 0))
            val expected = decodeError(field(record, 1))
            val thrown = runCatching { Frame.decode(buffer) }.exceptionOrNull()
            assertEquals(expected, thrown, "decoding ${buffer.toList()}")
        }
    }

    @Test
    fun encodeErrorVectorsMatch() {
        for (record in records.filter { it.kind == "encode_err" }) {
            val kind = field(record, 0)
            val text = hexToString(field(record, 1))
            val capacity = field(record, 2).toInt()
            val expected = encodeError(field(record, 3))

            val thrown =
                runCatching { frameFrom(kind, text).encode(ByteArray(capacity)) }
                    .exceptionOrNull()
            assertEquals(expected, thrown)
        }
    }

    @Test
    fun layoutKeyVectorsMatch() {
        for (record in records.filter { it.kind == "key" }) {
            val character = hexToCodePoint(field(record, 0))
            val scancode = parseHexU8(field(record, 1))
            val mods = if (field(record, 2) == "1") Mods.SHIFT else Mods.NONE

            val strokes = UsEnglish.strokesFor(character)
            assertEquals(1, strokes.size, "$character is one stroke")
            assertEquals(Stroke.Key(scancode, mods), strokes.asList().first())
        }
    }

    @Test
    fun unknownLayoutVectorsMatch() {
        for (record in records.filter { it.kind == "unknown" }) {
            val character = hexToCodePoint(field(record, 0))
            val thrown = runCatching { UsEnglish.strokesFor(character) }.exceptionOrNull()
            assertIs<UnknownChar>(thrown)
            assertEquals(character, thrown.character)
        }
    }

    @Test
    fun diffVectorsMatch() {
        for (record in records.filter { it.kind == "diff" }) {
            val old = hexToString(field(record, 0))
            val new = hexToString(field(record, 1))
            val expected = parseStrokes(field(record, 2))

            val emitted = mutableListOf<Stroke>()
            plan(old, new, UsEnglish) { emitted.add(it) }
            assertEquals(expected, emitted, "diff $old -> $new")
        }
    }

    @Test
    fun diffErrorVectorsEmitNothing() {
        for (record in records.filter { it.kind == "diff_err" }) {
            val old = hexToString(field(record, 0))
            val new = hexToString(field(record, 1))
            val character = hexToCodePoint(field(record, 2))

            var emitted = 0
            val thrown = runCatching { plan(old, new, UsEnglish) { emitted++ } }.exceptionOrNull()
            assertIs<UnknownChar>(thrown)
            assertEquals(character, thrown.character)
            assertEquals(0, emitted, "no stroke may precede the error")
        }
    }
}

/** One non-comment vector line, split into its tab-separated fields. */
private data class Record(
    val kind: String,
    val fields: List<String>,
)

/** Returns a field, or `""` when the vector line omits it. */
private fun field(
    record: Record,
    index: Int,
): String = record.fields.getOrElse(index) { "" }

private fun load(): List<Record> {
    val stream =
        GoldenVectorsTest::class.java.getResourceAsStream("/vectors.txt")
            ?: error("shared vectors resource is missing")
    val text = stream.use { it.readBytes().toString(StandardCharsets.UTF_8) }
    return text
        .lineSequence()
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .map { line ->
            val fields = line.split("\t")
            Record(fields[0], fields.drop(1))
        }.toList()
}

private fun hexToBytes(hex: String): ByteArray {
    val digits = hex.map { character -> Character.digit(character, 16) }
    return ByteArray(digits.size / 2) { index ->
        val high = digits[index * 2]
        val low = if (index * 2 + 1 < digits.size) digits[index * 2 + 1] else 0
        ((high shl 4) or low).toByte()
    }
}

private fun hexToString(hex: String): String = hexToBytes(hex).toString(StandardCharsets.UTF_8)

private fun hexToCodePoint(hex: String): Int {
    val text = hexToString(hex)
    assertEquals(1, text.codePointCount(0, text.length), "vector char $hex is one code point")
    return text.codePointAt(0)
}

private fun parseHexU8(value: String): Int = value.removePrefix("0x").toInt(16)

private fun frameFrom(
    kind: String,
    text: String,
): Frame =
    when (kind) {
        "text" -> Frame.Text(text)
        "release_all" -> Frame.ReleaseAll
        "ping" -> Frame.Ping
        "reset" -> Frame.Reset
        "clear_bond" -> Frame.ClearBond
        else -> error("unknown frame kind: $kind")
    }

private fun decodeError(token: String): DecodeException {
    val parts = token.split(":", limit = 2)
    return when (parts[0]) {
        "incomplete" -> DecodeException.Incomplete
        "empty" -> DecodeException.Empty
        "invalid_utf8" -> DecodeException.InvalidUtf8
        "unexpected_payload" -> DecodeException.UnexpectedPayload
        "too_large" -> DecodeException.TooLarge(parts[1].toInt())
        "unknown_opcode" -> DecodeException.UnknownOpcode(parseHexU8(parts[1]))
        "disallowed_key" -> DecodeException.DisallowedKey(parseHexU8(parts[1]))
        else -> error("unknown decode error token: $token")
    }
}

private fun encodeError(token: String): EncodeException {
    val parts = token.split(":")
    return when (parts[0]) {
        "too_large" -> {
            EncodeException.TooLarge
        }

        "buffer_too_small" -> {
            EncodeException.BufferTooSmall(needed = parts[1].toInt(), got = parts[2].toInt())
        }

        else -> {
            error("unknown encode error token: $token")
        }
    }
}

private fun parseStrokes(spec: String): List<Stroke> =
    spec
        .split(" ")
        .filter { it.isNotEmpty() }
        .map { token ->
            when {
                token == "BS" -> Stroke.backspace()
                token.startsWith("K") -> Stroke.Key(parseHexU8(token.substring(1)), Mods.NONE)
                token.startsWith("S") -> Stroke.Key(parseHexU8(token.substring(1)), Mods.SHIFT)
                else -> error("unknown stroke token: $token")
            }
        }
