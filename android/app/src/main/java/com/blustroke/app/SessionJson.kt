package com.blustroke.app

import java.util.Locale

/**
 * The session sidecar's format version. Version 2 adds the `sends` array;
 * version 1 stays readable and is rewritten as 2 on the next save.
 */
internal const val SESSION_META_VERSION = 2

/**
 * The settings a session was recorded under, snapshotted into its meta so a
 * reopened session shows how it was made. The ids are catalog ids; null means
 * the choice was unset at the time (the catalog default model, the default
 * engine).
 */
internal data class SessionSettings(
    val model: String?,
    val engine: String?,
    val cap: Int,
    val format: String,
)

/**
 * The session sidecar codec. The module ships no JSON library, so the meta is
 * written and read here by hand: [encode] renders a [SessionMeta] and [decode]
 * parses one strictly, returning null for anything malformed rather than
 * guessing. Pure Kotlin, so the JVM tests pin the round-trip.
 */
internal object SessionJson {
    /** [meta] as the `meta.json` document. */
    fun encode(meta: SessionMeta): String {
        val out = StringBuilder()
        out.append("{\n")
        out.append("  \"version\": $SESSION_META_VERSION,\n")
        out.append("  \"id\": ${quoted(meta.id)},\n")
        out.append("  \"name\": ${quoted(meta.name)},\n")
        out.append("  \"started\": ${meta.startedMillis},\n")
        out.append("  \"sampleRate\": ${meta.sampleRate},\n")
        out.append("  \"samples\": ${meta.samples},\n")
        out.append("  \"text\": ${quoted(meta.text)},\n")
        out.append("  \"words\": [")
        for ((index, word) in meta.words.withIndex()) {
            out.append(if (index == 0) "\n" else ",\n")
            out
                .append("    {\"text\": ")
                .append(quoted(word.text))
                .append(", \"start\": ")
                .append(seconds(word.startSeconds))
                .append(", \"end\": ")
                .append(seconds(word.endSeconds))
                .append(", \"speaker\": ")
                .append(word.speaker?.toString() ?: "null")
                .append(", \"overlap\": ")
                .append(word.overlap)
                .append("}")
        }
        out.append(if (meta.words.isEmpty()) "],\n" else "\n  ],\n")
        out.append("  \"sends\": [")
        for ((index, send) in meta.sends.withIndex()) {
            out.append(if (index == 0) "\n" else ",\n")
            out
                .append("    {\"at\": ")
                .append(seconds(send.at))
                .append(", \"label\": ")
                .append(quoted(send.label))
                .append(", \"outcome\": ")
                .append(quoted(send.outcome.name))
                .append("}")
        }
        out.append(if (meta.sends.isEmpty()) "],\n" else "\n  ],\n")
        out.append("  \"settings\": ")
        out.append(settings(meta.settings))
        out.append("\n}\n")
        return out.toString()
    }

    /** The meta [text] holds, or null when it is not a readable session document. */
    fun decode(text: String): SessionMeta? {
        val root = runCatching { JsonReader(text).parse() }.getOrNull() as? Map<*, *> ?: return null
        return runCatching {
            val version = (root["version"] as? Double)?.toInt() ?: SESSION_META_VERSION
            require(version in 1..SESSION_META_VERSION) { "unsupported version" }
            val words =
                root["words"]
                    ?.let { list ->
                        (list as? List<*> ?: throw IllegalArgumentException("words is not a list"))
                            .map { word(it) ?: throw IllegalArgumentException("malformed word") }
                    }.orEmpty()
            val sends =
                root["sends"]
                    ?.let { list ->
                        (list as? List<*> ?: throw IllegalArgumentException("sends is not a list"))
                            .map { send(it) ?: throw IllegalArgumentException("malformed send") }
                    }.orEmpty()
            val snapshot =
                root["settings"]?.let { value ->
                    val map = value as? Map<*, *> ?: throw IllegalArgumentException("settings is not an object")
                    settings(map) ?: throw IllegalArgumentException("malformed settings")
                }
            SessionMeta(
                id = root["id"] as? String ?: throw IllegalArgumentException("id"),
                startedMillis =
                    (root["started"] as? Double)?.toLong()
                        ?: throw IllegalArgumentException("started"),
                sampleRate = (root["sampleRate"] as? Double)?.toInt() ?: SherpaSession.SAMPLE_RATE,
                samples = (root["samples"] as? Double)?.toLong() ?: 0L,
                text = optionalString(root, "text") ?: "",
                words = words,
                settings = snapshot,
                name = optionalString(root, "name"),
                sends = sends,
            )
        }.getOrNull()
    }

    private fun word(value: Any?): RecognizedWord? {
        val map = value as? Map<*, *> ?: return null
        val wordText = map["text"] as? String ?: return null
        val start = (map["start"] as? Double)?.toFloat() ?: return null
        val end = (map["end"] as? Double)?.toFloat() ?: return null
        val speaker = map["speaker"]?.let { it as? Double ?: return null }?.toInt()
        val overlap = map["overlap"] as? Boolean ?: false
        return RecognizedWord(wordText, start, end, speaker, overlap)
    }

    private fun send(value: Any?): SendEvent? {
        val map = value as? Map<*, *> ?: return null
        val at = (map["at"] as? Double)?.toFloat() ?: return null
        val label = map["label"] as? String ?: return null
        val outcome = (map["outcome"] as? String)?.let { name -> SendOutcome.entries.firstOrNull { it.name == name } } ?: return null
        return SendEvent(at, label, outcome)
    }

    private fun settings(map: Map<*, *>): SessionSettings? {
        val cap = (map["cap"] as? Double)?.toInt() ?: return null
        val format = map["format"] as? String ?: return null
        // `secondPass` is a stale settings key from before the offline mode
        // was retired: read and dropped, so an old sidecar still opens.
        optionalString(map, "secondPass")
        return SessionSettings(
            model = optionalString(map, "model"),
            engine = optionalString(map, "engine"),
            cap = cap,
            format = format,
        )
    }

    private fun optionalString(
        map: Map<*, *>,
        key: String,
    ): String? {
        val value = map[key] ?: return null
        return value as? String ?: throw IllegalArgumentException("$key is not a string")
    }

    private fun settings(settings: SessionSettings?): String {
        if (settings == null) return "null"
        return "{\"model\": ${quoted(settings.model)}, " +
            "\"engine\": ${quoted(settings.engine)}, \"cap\": ${settings.cap}, " +
            "\"format\": ${quoted(settings.format)}}"
    }

    private fun quoted(value: String?): String = if (value == null) "null" else "\"${escapeJson(value)}\""

    /** Seconds as a fixed three-decimal number, locale-independent. */
    private fun seconds(value: Float): String = String.format(Locale.ROOT, "%.3f", value)
}

/** [text] as a JSON string body: quotes, backslashes and control characters. */
internal fun escapeJson(text: String): String {
    val out = StringBuilder(text.length + 8)
    for (c in text) {
        when {
            c == '"' -> out.append("\\\"")
            c == '\\' -> out.append("\\\\")
            c == '\n' -> out.append("\\n")
            c == '\r' -> out.append("\\r")
            c == '\t' -> out.append("\\t")
            c.code < 0x20 -> out.append(String.format(Locale.ROOT, "\\u%04x", c.code))
            else -> out.append(c)
        }
    }
    return out.toString()
}

/**
 * A strict recursive-descent JSON reader producing maps, lists, strings,
 * doubles, booleans and nulls. Anything else — a trailing token, an unquoted
 * key, a control character — throws, so [SessionJson.decode] can refuse a
 * damaged sidecar instead of half-reading it.
 */
private class JsonReader(
    private val text: String,
) {
    private var pos = 0

    fun parse(): Any? {
        val value = value()
        skipSpace()
        require(pos == text.length) { "trailing input at $pos" }
        return value
    }

    private fun value(): Any? {
        skipSpace()
        require(pos < text.length) { "unexpected end" }
        return when (text[pos]) {
            '{' -> obj()
            '[' -> array()
            '"' -> string()
            't' -> literal("true", true)
            'f' -> literal("false", false)
            'n' -> literal("null", null)
            else -> number()
        }
    }

    private fun obj(): Map<String, Any?> {
        expect('{')
        val out = LinkedHashMap<String, Any?>()
        skipSpace()
        if (peek() == '}') {
            pos++
            return out
        }
        while (true) {
            skipSpace()
            val key = string()
            skipSpace()
            expect(':')
            out[key] = value()
            skipSpace()
            when (peek()) {
                ',' -> {
                    pos++
                }

                '}' -> {
                    pos++
                    return out
                }

                else -> {
                    throw IllegalArgumentException("expected , or } at $pos")
                }
            }
        }
    }

    private fun array(): List<Any?> {
        expect('[')
        val out = mutableListOf<Any?>()
        skipSpace()
        if (peek() == ']') {
            pos++
            return out
        }
        while (true) {
            out.add(value())
            skipSpace()
            when (peek()) {
                ',' -> {
                    pos++
                }

                ']' -> {
                    pos++
                    return out
                }

                else -> {
                    throw IllegalArgumentException("expected , or ] at $pos")
                }
            }
        }
    }

    private fun string(): String {
        expect('"')
        val out = StringBuilder()
        while (true) {
            require(pos < text.length) { "unterminated string" }
            val c = text[pos++]
            when {
                c == '"' -> return out.toString()
                c == '\\' -> out.append(escape())
                c.code < 0x20 -> throw IllegalArgumentException("control character in string at $pos")
                else -> out.append(c)
            }
        }
    }

    private fun escape(): Char {
        require(pos < text.length) { "unterminated escape" }
        return when (val c = text[pos++]) {
            '"', '\\', '/' -> c
            'b' -> '\b'
            'f' -> '\u000c'
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            'u' -> unicode()
            else -> throw IllegalArgumentException("bad escape \\$c at $pos")
        }
    }

    private fun unicode(): Char {
        require(pos + 4 <= text.length) { "short unicode escape at $pos" }
        val hex = text.substring(pos, pos + 4)
        pos += 4
        return hex.toIntOrNull(16)?.toChar() ?: throw IllegalArgumentException("bad unicode escape at $pos")
    }

    private fun number(): Double {
        val start = pos
        if (peek() == '-') pos++
        while (pos < text.length && text[pos].isDigit()) pos++
        if (peek() == '.') {
            pos++
            while (pos < text.length && text[pos].isDigit()) pos++
        }
        if (peek() == 'e' || peek() == 'E') {
            pos++
            if (peek() == '+' || peek() == '-') pos++
            while (pos < text.length && text[pos].isDigit()) pos++
        }
        val value = text.substring(start, pos).toDoubleOrNull()
        require(value != null && pos > start) { "bad number at $start" }
        return value
    }

    private fun literal(
        token: String,
        value: Any?,
    ): Any? {
        require(text.startsWith(token, pos)) { "bad literal at $pos" }
        pos += token.length
        return value
    }

    private fun peek(): Char = if (pos < text.length) text[pos] else '\u0000'

    private fun expect(c: Char) {
        skipSpace()
        require(pos < text.length && text[pos] == c) { "expected $c at $pos" }
        pos++
    }

    private fun skipSpace() {
        while (pos < text.length && text[pos].isWhitespace()) pos++
    }
}
