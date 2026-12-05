package com.blustroke.app

import android.os.SystemClock
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

/**
 * The offline engine: the selected model is an offline sherpa family, so text
 * does not arrive as a live draft but as whole decoded windows.
 *
 * The mic chunks go through the [SpeechSegmenter] — paused speech, the
 * configured cap, or a quiet point near it — and every closed window is handed
 * to the [OfflineQueue], which decodes it off the audio thread and delivers it
 * in order. [feed] returns one drained result at most, as a [Recognition] with
 * `endpoint = true`, so the service's existing endpoint path types the window,
 * matches commands in it, labels it and saves the session. Between results
 * [feed] returns an empty non-endpoint step, exactly like a streaming model
 * between words.
 *
 * The audio a window decodes is not held per window: while the session
 * recording is open the queue slices the window back out of the file. With
 * recording off — or a writer that failed — the engine keeps a bounded ring of
 * the recent audio and hands the window's copy to the queue instead, so
 * dictation still works; a backlog then costs memory rather than disk.
 *
 * The window's eligibility is fixed where its audio began, not where its
 * decode returned: the engine samples the link once per chunk and stores the
 * transitions, so a window spoken while the link was down is never retyped by
 * a link that came back before its decode. [Recognition.eligible] carries that
 * decision to the service.
 */
class OfflineEngineSession internal constructor(
    private val decoder: OfflineDecoder,
    private val segmenter: SpeechSegmenter,
    private val memory: SessionAudio,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    onLog: (String) -> Unit = {},
    onWarn: (String, Throwable?) -> Unit = { _, _ -> },
) : LedgerEngine(),
    BatchEngine {
    companion object {
        /** The ring an uncapped, recording-off session may hold, in seconds. */
        const val RECORDING_OFF_MEMORY_SECONDS: Float = 120f

        /**
         * Builds the engine for [entry]'s files under [modelDir]: the offline
         * recognizer, the silero segmenter when [vadFile] is installed (else
         * the cap-only fallback), and the decode queue. [languageHint] is the
         * active device's first language, for a multilingual Whisper entry;
         * [decoding] reaches only a [ModelFamily.canBeam] family.
         * Blocks while the recognizer loads and must stay off the main thread.
         */
        fun build(
            modelDir: File,
            entry: ModelEntry,
            languageHint: Language?,
            cap: SegmentCap,
            vadFile: File?,
            decoding: DecodingMode = DecodingMode.GREEDY,
            onLog: (String) -> Unit = {},
            onWarn: (String, Throwable?) -> Unit = { _, _ -> },
        ): OfflineEngineSession {
            val decoder = OfflineSession.build(modelDir, entry, languageHint, decoding, onLog)
            val segmenter =
                vadFile?.let { SpeechSegmenter.build(it, cap, onLog, onWarn) }
                    ?: SpeechSegmenter.capOnly(cap, onLog, onWarn)
            val memorySeconds = cap.seconds?.plus(SegmentBuffer.MARGIN_SECONDS) ?: RECORDING_OFF_MEMORY_SECONDS
            return OfflineEngineSession(decoder, segmenter, SessionAudio(memorySeconds), onLog = onLog, onWarn = onWarn)
        }
    }

    /** Decoded windows waiting for the next [feed]; filled on the queue worker. */
    private val completed = ConcurrentLinkedQueue<OfflineSegment>()

    /**
     * The number of entries in [completed]. The producer adds then increments,
     * so a reader that sees a positive count knows the entry is visible; a
     * drain may not stop on `pendingSeconds == 0` alone, because the last
     * result is added just before the queue stops counting it.
     */
    private val completedCount = AtomicInteger(0)

    /** The per-session audio source; null until [begin]. */
    @Volatile
    private var spanAudio: SpanAudio? = null

    /** The per-session link probe; true until [begin] says otherwise. */
    @Volatile
    private var linkNow: () -> Boolean = { true }

    /** The per-session RTF sink, for the model's measured number. */
    @Volatile
    private var onDecode: ((Double, Long) -> Unit)? = null

    /** Whether the session recording is the audio source; false uses [memory]. */
    @Volatile
    private var useRecording: () -> Boolean = { true }

    /**
     * The per-session diarizer-run splitter for a decoder without token times;
     * null while diarization is off or the engine reports times itself.
     */
    @Volatile
    private var runSplitter: ((FloatArray) -> List<SpeakerRun>?)? = null

    /** The serial decode queue; slices [spanAudio] on its own worker. */
    private val queue: OfflineQueue =
        OfflineQueue(
            decoder = decoder,
            spanAudio = { span -> spanAudio?.slice(span) },
            clock = clock,
            runSplitter = { samples -> runSplitter?.invoke(samples) },
            onLog = onLog,
            onWarn = onWarn,
            onDecode = { seconds, elapsedMs -> onDecode?.invoke(seconds, elapsedMs) },
            onResult = {
                completed.add(it)
                completedCount.incrementAndGet()
            },
        )

    /** The raw decoded text of every window, joined; the display is its case fold. */
    private var committed = ""

    /** The raw text of the last committed window, for Undo's strip. */
    private var lastName = ""

    private var fedSamples = 0L

    private var clockOrigin = 0f

    /** Link transitions as `(sample, linked)`, in time order. */
    private val linkMarks = ArrayDeque<LinkMark>()

    /** One link transition at an absolute sample. */
    private class LinkMark(
        val atSample: Long,
        val linked: Boolean,
    )

    /** Rebinds the per-session audio source, link probe, RTF sink and run splitter. */
    fun begin(
        spanAudio: SpanAudio,
        linkNow: () -> Boolean,
        onDecode: (Double, Long) -> Unit,
        useRecording: () -> Boolean,
        runSplitter: ((FloatArray) -> List<SpeakerRun>?)? = null,
    ) {
        this.spanAudio = spanAudio
        this.linkNow = linkNow
        this.onDecode = onDecode
        this.useRecording = useRecording
        this.runSplitter = runSplitter
    }

    @Synchronized
    override fun feed(chunk: FloatArray): Recognition {
        if (chunk.isNotEmpty()) {
            memory.append(chunk)
            trackLink()
            fedSamples += chunk.size
            for (span in segmenter.feed(chunk)) {
                enqueue(span)
            }
        }
        val result = completed.poll() ?: return step()
        completedCount.decrementAndGet()
        return commit(result)
    }

    @Synchronized
    override fun sessionSeconds(): Float = clockOrigin + fedSamples.toFloat() / SherpaSession.SAMPLE_RATE

    @Synchronized
    override fun reset() {
        queue.invalidate()
        completed.clear()
        memory.clear()
        segmenter.reset()
        ledger.reset()
        committed = ""
        lastName = ""
        fedSamples = 0L
        clockOrigin = 0f
        linkMarks.clear()
    }

    @Synchronized
    override fun discardSegment() {
        queue.invalidate()
        completed.clear()
        memory.clear()
        segmenter.reset()
        val raw = lastName
        if (raw.isNotEmpty()) {
            if (committed.endsWith(raw)) {
                committed = committed.removeSuffix(raw).trim()
            }
            ledger.dropLast()
            lastName = ""
        }
    }

    @Synchronized
    override fun seed(
        transcript: String,
        words: List<RecognizedWord>,
    ) {
        committed = transcript.trim()
        ledger.seed(words)
        clockOrigin = words.maxOfOrNull { it.endSeconds } ?: 0f
        fedSamples = 0L
        linkMarks.clear()
    }

    @Synchronized
    override fun finish(): String = display()

    /** Flushes the tail of the mic input into the queue; call before draining. */
    @Synchronized
    override fun finishInput() {
        for (span in segmenter.stop()) {
            enqueue(span)
        }
    }

    /** Queued audio not yet decoded or typed, for the backlog figure. */
    override fun pendingSeconds(): Double = queue.pendingSeconds()

    /** Whether a decoded window is waiting for its next [feed] to be taken. */
    override fun hasResult(): Boolean = completedCount.get() > 0

    /** Whether a span is queued or inside a decode; the drain's own gate. */
    override fun hasQueued(): Boolean = queue.pending > 0

    override fun release() {
        queue.close()
        segmenter.release()
    }

    override val holdsPartial: Boolean
        get() = false

    /** Hands one closed window to the queue, with its audio when there is no file. */
    private fun enqueue(span: AudioSpan) {
        val audio = if (useRecording()) null else memory.slice(span.fromSample, span.toSample)
        queue.enqueue(span, audio)
    }

    /** Folds one decoded window into the transcript and returns its endpoint step. */
    private fun commit(segment: OfflineSegment): Recognition {
        val raw = segment.text.trim()
        val base = segment.span.fromSample.toFloat() / SherpaSession.SAMPLE_RATE
        val eligible = eligibleAt(segment.span.fromSample)
        if (raw.isEmpty()) {
            return Recognition(display(), "", endpoint = true, words = ledger.display(), segmentBaseSeconds = base, eligible = eligible)
        }
        val prefix = committed
        val tail = normalizedTail(prefix, raw)
        committed = joined(prefix, raw).trim()
        lastName = raw
        ledger.setPartial(segment.words.map { it.shifted(base) })
        val closing = ledger.commit(base)
        return Recognition(
            display(),
            tail,
            endpoint = true,
            words = ledger.display(),
            segmentWords = closing,
            segmentIndex = ledger.lastIndex,
            segmentBaseSeconds = base,
            eligible = eligible,
        )
    }

    /** The current step between decoded windows: a display with no new segment. */
    private fun step(): Recognition =
        Recognition(
            display(),
            "",
            endpoint = false,
            words = ledger.display(),
            segmentIndex = ledger.lastIndex,
            segmentBaseSeconds = fedSamples.toFloat() / SherpaSession.SAMPLE_RATE,
        )

    /** The committed text in natural case; the one place raw text is shown. */
    private fun display(): String = CaseNormalizer.normalize(committed).trim()

    /**
     * The normalized text [raw] adds after [prefix], so the service's display
     * and the segment it matches commands in agree exactly, as [SherpaSession]
     * guarantees.
     */
    private fun normalizedTail(
        prefix: String,
        raw: String,
    ): String {
        val full = CaseNormalizer.normalize(joined(prefix, raw)).trim()
        if (prefix.isEmpty()) {
            return full
        }
        return full.removePrefix(CaseNormalizer.normalize(prefix).trim())
    }

    /** Joins two raw pieces with exactly one separating space. */
    private fun joined(
        prefix: String,
        raw: String,
    ): String =
        when {
            prefix.isEmpty() -> raw
            raw.isEmpty() -> prefix
            raw.startsWith(" ") -> prefix + raw
            else -> "$prefix $raw"
        }

    /** Records the link state when it differs from the newest mark. */
    private fun trackLink() {
        val linked = linkNow()
        if (linkMarks.lastOrNull()?.linked != linked) {
            linkMarks.addLast(LinkMark(fedSamples, linked))
        }
    }

    /** Whether the link was up where the audio at [sample] began. */
    private fun eligibleAt(sample: Long): Boolean {
        var linked = linkMarks.firstOrNull()?.linked ?: linkNow()
        for (mark in linkMarks) {
            if (mark.atSample <= sample) {
                linked = mark.linked
            } else {
                break
            }
        }
        return linked
    }
}
