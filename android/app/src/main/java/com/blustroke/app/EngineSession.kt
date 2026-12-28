package com.blustroke.app

import java.io.File

internal fun streamingSession(
    dir: File,
    entry: ModelEntry,
    decoding: DecodingMode,
    hotwords: List<Hotword>,
    vocab: File?,
    cap: SegmentCap,
    language: Language?,
    onLog: (String) -> Unit,
): EngineSession {
    if (entry.family != ModelFamily.TINY_ASR) {
        return SherpaSession.build(dir, entry, decoding, hotwords, vocab, cap, language, onLog)
    }
    val tag = entry.tinyAsrLanguage(language)
    onLog("TinyASR language $tag, ${decoding.token}")
    return TinyAsrSession(TinyAsrStream.open(ModelFiles(dir, entry), tag, decoding), cap)
}

/** The live dictation engine, streaming or buffered. */
interface EngineSession {
    /** Feeds one 16 kHz mono chunk and returns the current step. */
    fun feed(chunk: FloatArray): Recognition

    /** The session clock now, in seconds. */
    fun sessionSeconds(): Float

    /** The word timeline behind the display, for the caller that renders it. */
    fun displayWords(): List<RecognizedWord>

    /** Labels the finalized segment [index] with [runs]; null when it is gone. */
    fun labelSegment(
        index: Long,
        runs: List<SpeakerRun>,
    ): List<RecognizedWord>?

    /** Colours the in-progress words from one live provisional run. */
    fun labelLive(run: SpeakerRun): List<RecognizedWord>

    /** Relabels every segment from a whole-session pass on the session clock. */
    fun relabelSession(runs: List<SpeakerRun>): List<RecognizedWord>?

    /** Forgets every recognized word and restarts the engine empty (Clear). */
    fun reset()

    /** Drops the in-progress segment without touching the committed text (Undo). */
    fun discardSegment()

    /** Seeds an already-committed transcript into a rebuilt engine. */
    fun seed(
        transcript: String,
        words: List<RecognizedWord> = emptyList(),
    )

    /** Flushes the input and returns the final text. */
    fun finish(): String

    /** Releases the native resources. */
    fun release()

    /** Whether the text grows through an in-progress partial. */
    val holdsPartial: Boolean
        get() = true

    /** Queued audio not yet decoded or typed; zero for a streaming engine. */
    fun pendingSeconds(): Double = 0.0

    /** Flushes the tail of the mic input into the queue; offline only. */
    fun finishInput() {}
}
