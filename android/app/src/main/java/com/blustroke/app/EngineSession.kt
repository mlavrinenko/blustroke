package com.blustroke.app

/**
 * The live dictation engine the service drives for a whole session: the
 * streaming [SherpaSession] or the offline [OfflineEngineSession]. The service
 * feeds mic chunks, publishes the steps [feed] returns, and never needs to
 * know which family is behind it; the family decides whether text is typed
 * from partials or from whole decoded windows.
 *
 * [holdsPartial] is what differs at the typing seam: a streaming engine has an
 * in-progress partial the sender keeps updated, while an offline engine's text
 * only exists once a window has decoded, so the service never re-sends its
 * last segment as a partial.
 *
 * [pendingSeconds] and [finishInput] exist for the offline backlog: the
 * service flushes the input at Stop and drains what is still queued. A
 * streaming engine has neither.
 */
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
