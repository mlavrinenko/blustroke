package com.blustroke.app

import java.io.ByteArrayOutputStream

/**
 * One recognized word and its span in seconds on the timeline it belongs to.
 *
 * A recognizer result's words are relative to the segment they were decoded
 * from; the [WordLedger] and everything fed from it — the session, the bus, an
 * export — are on the session's clock, absolute from the start of the
 * dictation. [startSeconds] and [endSeconds] therefore only compare with a
 * [SpeakerRun] after both are on the same timeline ([shifted] moves a word
 * onto one).
 *
 * [text] is raw, as the recognizer wrote it (the English zipformer emits upper
 * case), so a consumer matching it against the displayed transcript must
 * compare case-insensitively. Times come from the token timestamps the sherpa
 * results carry; the streaming token times are quantized to
 * [WordTimeline.FRAME_SECONDS]. [speaker] is the session's speaker number
 * once diarization has labelled the word, null while it has not.
 */
data class RecognizedWord(
    val text: String,
    val startSeconds: Float,
    val endSeconds: Float,
    val speaker: Int? = null,
)

/** This word's span moved onto a timeline that starts [seconds] later. */
internal fun RecognizedWord.shifted(seconds: Float): RecognizedWord =
    copy(startSeconds = startSeconds + seconds, endSeconds = endSeconds + seconds)

/**
 * Turns sherpa tokens and their timestamps into words, and maps a word list
 * onto a trimmed transcript. Pure, so the JVM tests pin the grouping and the
 * coverage without the native recognizer.
 *
 * The token shapes the catalog's models emit:
 * - a BPE word start is a token with a leading space (`" THE"`), because
 *   sherpa's symbol table rewrites the SentencePiece marker before the result
 *   reaches Kotlin; a byte-level BPE model keeps the marker (`"▁THE"`);
 * - a byte-fallback piece is `<0xXX>` and belongs to the word around it;
 * - CJK comes as one character or run per token with no marker, so each such
 *   token is its own word — grouping a whole Chinese run into one word would
 *   leave a speaker change inside it uncolored.
 */
object WordTimeline {
    /**
     * How coarsely the streaming model reports token starts: 10 ms frames times
     * the transducer's subsampling factor. The last word of a segment ends here
     * at the earliest.
     */
    const val FRAME_SECONDS: Float = 0.04f

    /**
     * Groups [tokens] (parallel to their [timestamps], the token start times
     * in seconds) into words. [segmentSeconds] is the audio length of the
     * segment so far; the last word ends at it, because no later token marks
     * its end and trailing silence still belongs to the speaker who spoke it.
     */
    fun fromTokens(
        tokens: List<String>,
        timestamps: FloatArray,
        segmentSeconds: Float,
    ): List<RecognizedWord> {
        if (tokens.isEmpty()) {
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

    /**
     * The text [words] spell, mirroring sherpa's own join: one space between
     * words, except before punctuation and between two CJK characters, where
     * the engine drops it. Used to check a timeline against a transcript.
     */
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

    /**
     * The ranges of [text] that [words] cover, in order, stopping at the first
     * word that would cross the end. Separators follow [reconstruct]: a range
     * holds the word alone, never the space before it, so the ranges zip with
     * a transcript for styling, slicing or export grouping.
     */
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

    /**
     * The prefix of [words] that covers [text]: the words whose raw lengths,
     * joined the way [reconstruct] joins them, stay within [text]'s character
     * count. Case normalization preserves length, so raw lengths are the right
     * measure; the tail is then dropped exactly as [replaceTail] drops it from
     * the text.
     */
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

    /** The CJK ranges `RemoveSpaceBetweenCjk` in sherpa's `text-utils.cc` uses. */
    private fun isCjk(point: Int): Boolean =
        point in 0x1100..0x11FF ||
            point in 0x2E80..0xA4CF ||
            point in 0xA840..0xD7AF ||
            point in 0xF900..0xFAFF ||
            point in 0xFE30..0xFE4F ||
            point in 0xFF65..0xFFDC ||
            point in 0x20000..0x2FFFF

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

/**
 * The word timeline a [SherpaSession] carries beside its text: [committed]
 * words of the finalized segments and the in-progress segment's words on top.
 * Pure and single-threaded; the session calls every method under its own lock,
 * so the JVM tests pin the mutations without the native recognizer.
 */
internal class WordLedger {
    private var committed: List<RecognizedWord> = emptyList()
    private var lastSegment: List<RecognizedWord> = emptyList()
    private var current: List<RecognizedWord> = emptyList()

    /** The runs the last finalized segment was labelled with, if any. */
    private var lastRuns: List<SpeakerRun>? = null

    /**
     * The session time the last finalized segment started at. Its words are
     * already absolute; the diarizer's runs and an offline pass's words are
     * relative to that segment, so they are moved here before matching.
     */
    private var segmentBase: Float = 0f

    /** The absolute start of the last finalized segment. */
    val lastBaseSeconds: Float get() = segmentBase

    /**
     * Identifies the last finalized segment. A diarization pass carries the
     * index it was submitted for, so a late result can tell whether the words
     * it would label are still the ones it heard.
     */
    var lastIndex: Long = 0L
        private set

    private var nextIndex: Long = 1L

    /** The in-progress segment's words, as they arrive with each partial. */
    fun current(): List<RecognizedWord> = current

    /** Replaces the in-progress segment's words. */
    fun setPartial(words: List<RecognizedWord>) {
        current = words
    }

    /**
     * Folds the in-progress words into the transcript and returns them.
     * [baseSeconds] is where the segment starts on the session clock, kept so
     * a later diarization pass or rewrite can be aligned to its words.
     */
    fun commit(baseSeconds: Float = 0f): List<RecognizedWord> {
        val closing = current
        committed = committed + closing
        lastSegment = closing
        current = emptyList()
        lastRuns = null
        lastIndex = nextIndex++
        segmentBase = baseSeconds
        return closing
    }

    /**
     * Labels the last finalized segment with [runs] when [index] still names
     * it, and keeps the runs so a rewrite of the same words is relabelled. A
     * pass that arrives after a newer segment committed is refused: its runs
     * would land on another speaker's words.
     */
    fun label(
        index: Long,
        runs: List<SpeakerRun>,
    ): Boolean {
        if (index != lastIndex || lastSegment.isEmpty()) {
            return false
        }
        lastRuns = runs.map { it.shifted(segmentBase) }
        relabel()
        return true
    }

    /**
     * Replaces the last finalized segment's words with [words]. A null or
     * empty list keeps the streaming words: their times still describe the
     * audio, which is what the labels align to. [words] come from the offline
     * pass on the same segment audio, so they are moved onto the session clock
     * before they are stored; when the segment was already labelled, the new
     * words are aligned to the kept runs, so a second-pass rewrite does not
     * wash the colors out.
     */
    fun revise(words: List<RecognizedWord>?) {
        if (words.isNullOrEmpty()) {
            return
        }
        val absolute = words.map { it.shifted(segmentBase) }
        val labelled = lastRuns?.let { labelWords(absolute, it) } ?: absolute
        committed = committed.dropLast(lastSegment.size) + labelled
        lastSegment = labelled
    }

    /** Drops the in-progress segment without touching the transcript. */
    fun discard() {
        current = emptyList()
    }

    /** Forgets every word, for Clear. */
    fun reset() {
        committed = emptyList()
        lastSegment = emptyList()
        current = emptyList()
        lastRuns = null
        segmentBase = 0f
        lastIndex = nextIndex++
    }

    /** Starts a new transcript whose [words] the caller already committed. */
    fun seed(words: List<RecognizedWord>) {
        reset()
        committed = words
        lastSegment = words
    }

    /** The whole timeline: finalized words, then the in-progress ones. */
    fun display(): List<RecognizedWord> = committed + current

    /** Re-aligns the last segment's current words to the kept runs. */
    private fun relabel() {
        val runs = lastRuns ?: return
        val labelled = labelWords(lastSegment, runs)
        committed = committed.dropLast(lastSegment.size) + labelled
        lastSegment = labelled
    }
}
