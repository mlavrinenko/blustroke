package com.blustroke.app

import java.io.ByteArrayOutputStream

/** One recognized word and its span in seconds on the timeline it belongs to. */
data class RecognizedWord(
    val text: String,
    val startSeconds: Float,
    val endSeconds: Float,
    val speaker: Int? = null,
    val overlap: Boolean = false,
)

/** This word's span moved onto a timeline that starts [seconds] later. */
internal fun RecognizedWord.shifted(seconds: Float): RecognizedWord =
    copy(startSeconds = startSeconds + seconds, endSeconds = endSeconds + seconds)

object WordTimeline {
    const val FRAME_SECONDS: Float = 0.04f

    fun fromTokens(
        tokens: List<String>,
        timestamps: FloatArray,
        segmentSeconds: Float,
    ): List<RecognizedWord> {
        if (tokens.isEmpty() || timestamps.size < tokens.size) {
            // A family without token times (the pinned Whisper and Moonshine
            // exports) has no word timeline at all; the caller decodes the
            // diarizer's runs as its units instead of guessing times here.
            return emptyList()
        }
        val found = mutableListOf<Pair<String, Float>>()
        val pieces = mutableListOf<String>()
        var start = 0f

        fun flush() {
            if (pieces.isEmpty()) {
                return
            }
            val text = decode(pieces)
            if (text.isNotEmpty()) {
                found.add(text to start)
            }
            pieces.clear()
        }

        for (index in tokens.indices) {
            val token = tokens[index]
            val at = timestamps.getOrElse(index) { start }
            val marker = token.startsWith(" ") || token.startsWith("\u2581")
            val body = if (marker) token.substring(1) else token
            if (marker || allCjk(body)) {
                flush()
                start = at
            } else if (pieces.isEmpty()) {
                start = at
            }
            if (body.isNotEmpty()) {
                pieces.add(body)
            }
        }
        flush()

        return found.mapIndexed { index, (text, begin) ->
            val next = found.getOrNull(index + 1)?.second
            val end = next ?: maxOf(segmentSeconds, begin + FRAME_SECONDS)
            RecognizedWord(text, begin, maxOf(end, begin))
        }
    }

    fun reconstruct(words: List<RecognizedWord>): String {
        val out = StringBuilder()
        var previous: Int? = null
        for (word in words) {
            if (word.text.isEmpty()) {
                continue
            }
            val first = word.text.codePointAt(0)
            if (out.isNotEmpty() && previous != null && !spaceDropped(previous, first)) {
                out.append(' ')
            }
            out.append(word.text)
            previous = word.text.codePointBefore(word.text.length)
        }
        return out.toString()
    }

    internal fun wordRanges(
        words: List<RecognizedWord>,
        text: String,
    ): List<IntRange> {
        val ranges = mutableListOf<IntRange>()
        var offset = 0
        var previous: Int? = null
        for (word in words) {
            if (word.text.isEmpty()) {
                continue
            }
            val first = word.text.codePointAt(0)
            val separator = if (ranges.isNotEmpty() && previous != null && !spaceDropped(previous, first)) 1 else 0
            val start = offset + separator
            val end = start + word.text.length
            if (end > text.length) {
                break
            }
            ranges.add(start until end)
            offset = end
            previous = word.text.codePointBefore(word.text.length)
        }
        return ranges
    }

    internal fun wordsForText(
        words: List<RecognizedWord>,
        text: String,
    ): List<RecognizedWord> = words.take(wordRanges(words, text).size)

    /** Decodes a word's pieces: byte-fallback runs to UTF-8, the rest as text. */
    private fun decode(pieces: List<String>): String {
        val out = StringBuilder()
        val bytes = ByteArrayOutputStream()

        fun flushBytes() {
            if (bytes.size() > 0) {
                out.append(String(bytes.toByteArray(), Charsets.UTF_8))
                bytes.reset()
            }
        }

        for (piece in pieces) {
            val byte = byteOf(piece)
            if (byte != null) {
                bytes.write(byte)
            } else {
                flushBytes()
                out.append(piece)
            }
        }
        flushBytes()
        return out.toString()
    }

    /** The byte a `<0xXX>` fallback piece carries, or null for a normal piece. */
    private fun byteOf(piece: String): Int? {
        if (piece.length != 6 || !piece.startsWith("<0x") || piece.last() != '>') {
            return null
        }
        return piece.substring(3, 5).toIntOrNull(16)
    }

    /** True when every code point of [text] is CJK and [text] is not empty. */
    private fun allCjk(text: String): Boolean {
        if (text.isEmpty()) {
            return false
        }
        var index = 0
        while (index < text.length) {
            val point = text.codePointAt(index)
            if (!isCjk(point)) {
                return false
            }
            index += Character.charCount(point)
        }
        return true
    }

    /** True when sherpa drops the space between [previous] and [next]. */
    private fun spaceDropped(
        previous: Int,
        next: Int,
    ): Boolean = isPunctuation(next) || (isCjk(previous) && isCjk(next))

    /** The punctuation ranges the same function drops a preceding space before. */
    private fun isPunctuation(point: Int): Boolean =
        point in 0x21..0x2F ||
            point in 0x3A..0x40 ||
            point in 0x5B..0x60 ||
            point in 0x7B..0x7E ||
            point in 0x3000..0x303F ||
            point in 0xFF01..0xFF0F ||
            point in 0xFF1A..0xFF20 ||
            point in 0xFF3B..0xFF40 ||
            point in 0xFF5B..0xFF65
}

/** The CJK ranges `RemoveSpaceBetweenCjk` in sherpa's `text-utils.cc` uses. */
internal fun isCjk(point: Int): Boolean =
    point in 0x1100..0x11FF ||
        point in 0x2E80..0xA4CF ||
        point in 0xA840..0xD7AF ||
        point in 0xF900..0xFAFF ||
        point in 0xFE30..0xFE4F ||
        point in 0xFF65..0xFFDC ||
        point in 0x20000..0x2FFFF

internal class WordLedger {
    private class Segment(
        val index: Long,
        val base: Float,
        var words: List<RecognizedWord>,
        var runs: List<SpeakerRun>? = null,
    )

    private companion object {
        const val MAX_LIVE_RUNS: Int = 16
    }

    private val segments = mutableListOf<Segment>()
    private var current: List<RecognizedWord> = emptyList()
    private var liveRuns: List<SpeakerRun> = emptyList()
    private var nextIndex: Long = 1L

    /** The absolute start of the last finalized segment. */
    val lastBaseSeconds: Float get() = segments.lastOrNull()?.base ?: 0f

    var lastIndex: Long = 0L
        private set

    /** The in-progress segment's words, as they arrive with each partial. */
    fun current(): List<RecognizedWord> = current

    /** Replaces the in-progress segment's words. */
    fun setPartial(words: List<RecognizedWord>) {
        current = words
    }

    fun addLiveRun(run: SpeakerRun) {
        val tiled =
            liveRuns.lastOrNull()?.let { last ->
                run.copy(startSeconds = maxOf(run.startSeconds, last.endSeconds))
            } ?: run
        liveRuns = if (liveRuns.size >= MAX_LIVE_RUNS) liveRuns.drop(1) + tiled else liveRuns + tiled
    }

    fun commit(baseSeconds: Float = 0f): List<RecognizedWord> {
        val closing = labelWords(current, liveRuns)
        val provisional = liveRuns
        segments.add(Segment(nextIndex, baseSeconds, closing, provisional.takeIf { it.isNotEmpty() }))
        current = emptyList()
        liveRuns = emptyList()
        lastIndex = nextIndex++
        return closing
    }

    fun label(
        index: Long,
        runs: List<SpeakerRun>,
    ): Boolean {
        val segment = segments.firstOrNull { it.index == index } ?: return false
        if (segment.words.isEmpty()) {
            return false
        }
        val absolute = runs.map { it.shifted(segment.base) }
        segment.runs = absolute
        segment.words = labelWords(segment.words, absolute)
        return true
    }

    fun labelAll(runs: List<SpeakerRun>): List<RecognizedWord>? {
        if (segments.isEmpty() || runs.isEmpty()) {
            return null
        }
        val from = runs.minOf { it.startSeconds }
        val to = runs.maxOf { it.endSeconds }
        var labelled = false
        for (segment in segments) {
            if (segment.words.isEmpty()) {
                continue
            }
            if (segment.words.none { it.endSeconds >= from && it.startSeconds <= to }) {
                continue
            }
            segment.runs = runs
            segment.words = labelWords(segment.words, runs)
            labelled = true
        }
        return if (labelled) display() else null
    }

    fun revise(words: List<RecognizedWord>?) {
        if (words.isNullOrEmpty()) {
            return
        }
        val segment = segments.lastOrNull() ?: return
        val absolute = words.map { it.shifted(segment.base) }
        segment.words = segment.runs?.let { labelWords(absolute, it) } ?: absolute
    }

    /** Drops the in-progress segment without touching the transcript. */
    fun discard() {
        current = emptyList()
        liveRuns = emptyList()
    }

    fun dropLast() {
        segments.removeLastOrNull()
    }

    /** Forgets every word, for Clear. */
    fun reset() {
        segments.clear()
        current = emptyList()
        liveRuns = emptyList()
        lastIndex = nextIndex++
    }

    /** Starts a new transcript whose [words] the caller already committed. */
    fun seed(words: List<RecognizedWord>) {
        reset()
        segments.add(Segment(nextIndex, 0f, words))
        lastIndex = nextIndex++
    }

    fun display(): List<RecognizedWord> = segments.flatMap { it.words } + labelWords(current, liveRuns)
}
