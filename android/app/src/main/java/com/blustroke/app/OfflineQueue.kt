package com.blustroke.app

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * A closed range of the session's audio, in samples: the window an offline
 * decode reads, [fromSample] inclusive and [toSample] exclusive. The offsets
 * are absolute on the session clock the recording and the word timeline
 * share, so a decoded window can be placed without knowing how it was cut.
 */
data class AudioSpan(
    val fromSample: Long,
    val toSample: Long,
) {
    /** The window's length in samples. */
    val samples: Long
        get() = toSample - fromSample

    /** The window's length in seconds. */
    fun seconds(sampleRate: Int = SherpaSession.SAMPLE_RATE): Double = samples.toDouble() / sampleRate
}

/**
 * The audio behind a span when the queue does not already hold it: the live
 * session recording, sliced by absolute sample range. Null when the range is
 * outside what is stored — a span the writer has not flushed yet, or a session
 * with recording off — so the queue logs and skips that span instead of
 * decoding whatever happens to sit there.
 */
fun interface SpanAudio {
    /** The span's 16 kHz mono floats, or null when the range cannot be read. */
    fun slice(span: AudioSpan): FloatArray?
}

/**
 * One decoded window: [text] and its [words], whose times are relative to the
 * window's start, the [index] the queue assigns when it delivers the segment,
 * the absolute [span] the audio occupied on the session clock, and the
 * window's audio [seconds]. A consumer maps the segment-relative words onto
 * the timeline by shifting them to the span's start.
 */
data class OfflineSegment(
    val text: String,
    val words: List<RecognizedWord>,
    val index: Long,
    val span: AudioSpan,
    val seconds: Double,
)

/**
 * The serial offline decode queue: spans go in, [OfflineSegment]s come out in
 * submission order, one worker thread at a time.
 *
 * An earlier one-segment pass proved the shape; this queue holds a backlog
 * instead. [enqueue] takes a span plus, when the caller already holds the
 * samples, the audio beside it: otherwise the injected [SpanAudio] slices the
 * live session recording on the worker, so the audio thread never reads the
 * file. A null slice or a failed decode logs and skips that span, never the
 * queue. A completed decode measures its wall time with [clock] and reports
 * the audio seconds and elapsed time through [onDecode] — the model's measured
 * RTF — before [onResult] receives the segment.
 *
 * [invalidate] moves the generation, so queued and in-flight spans drop
 * themselves before decoding and again before delivering: a Clear or an Undo
 * must not land a result on a transcript that moved on. [pending] is the
 * backlog a caller can show. [close] queues the decoder's release behind any
 * in-flight decode, then lets the worker die; this call is not blocked by the
 * decode, and no result is delivered after it.
 *
 * A decoder that reports no token times cannot place a word in time, so
 * [runSplitter] is asked for the diarizer's runs and the span is cut into
 * [DecodeUnit]s: a run's exclusive audio decodes once with its speaker, a
 * null-speaker run — speech the diarizer's runs miss — decodes once with none,
 * and a stretch two runs concur over decodes once with none, so shared audio
 * is never read twice. A stretch no run covers makes no unit, so silence is
 * never decoded. The splitter runs on the worker, so it may block; null, no
 * runs or an empty split falls back to one whole-span decode.
 *
 * The threading discipline: one single-threaded executor, generation-guarded
 * before and after the engine call, callbacks on the worker, never on the
 * audio thread.
 */
class OfflineQueue internal constructor(
    private val decoder: OfflineDecoder,
    private val spanAudio: SpanAudio,
    private val clock: () -> Long,
    private val runSplitter: ((FloatArray) -> List<SpeakerRun>?)? = null,
    private val onLog: (String) -> Unit = {},
    private val onWarn: (String, Throwable?) -> Unit = { _, _ -> },
    private val onDecode: (seconds: Double, elapsedMs: Long) -> Unit = { _, _ -> },
    private val onResult: (OfflineSegment) -> Unit = {},
) {
    /** Runs the decodes serially, off the audio thread. */
    private val worker: ExecutorService =
        Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "blustroke-offline") }

    /** The newest enqueue or invalidate; an older task drops itself. */
    private val generation = AtomicInteger(0)

    /** The index handed to the next [OfflineSegment] as it is delivered. */
    private val nextIndex = AtomicLong(0)

    /** Spans enqueued but not yet decoded, dropped or delivered. */
    private val outstanding = AtomicInteger(0)

    /** The still-outstanding spans' audio samples, for the backlog figure. */
    private val waiting = ConcurrentHashMap<Request, Long>()

    /** The samples of the span being decoded right now, or zero. */
    private val inFlight = AtomicLong(0)

    @Volatile
    private var closed = false

    /** The spans waiting for or inside a decode, in submission order. */
    val pending: Int
        get() = outstanding.get()

    /**
     * The audio waiting behind the decode, in seconds: the outstanding spans
     * minus the one being decoded now, so a fast model reads zero between
     * windows instead of one window's length.
     */
    fun pendingSeconds(sampleRate: Int = SherpaSession.SAMPLE_RATE): Double {
        val waitingSamples = waiting.values.sumOf { it } - inFlight.get()
        return waitingSamples.coerceAtLeast(0L).toDouble() / sampleRate
    }

    /**
     * Queues one span. [audio] is the span's samples when the caller holds
     * them; null lets the worker slice them from the session recording.
     * Ignored after [close].
     */
    fun enqueue(
        span: AudioSpan,
        audio: FloatArray? = null,
    ) {
        if (closed) {
            return
        }
        val request = Request(span, audio, generation.get())
        outstanding.incrementAndGet()
        waiting[request] = span.samples
        runCatching { worker.execute { decode(request) } }
            .onFailure {
                outstanding.decrementAndGet()
                onWarn("offline: enqueue failed", it)
            }
    }

    /**
     * Drops every queued and in-flight span: a task that is no longer the
     * newest generation skips itself before decoding and again before
     * delivering, so nothing from the dropped work reaches [onResult].
     */
    fun invalidate() {
        generation.incrementAndGet()
        waiting.clear()
    }

    /** One decode: resolve the audio, transcribe, then deliver in order. */
    private fun decode(request: Request) {
        try {
            if (request.generation != generation.get()) {
                return
            }
            inFlight.set(request.span.samples)
            val samples = request.audio ?: spanAudio.slice(request.span)
            if (samples == null) {
                onWarn(
                    "offline: no audio for span ${request.span.fromSample}..${request.span.toSample}; skipped",
                    null,
                )
                return
            }
            val seconds = samples.size.toDouble() / SherpaSession.SAMPLE_RATE
            val runs = splitRuns(samples)
            val started = clock()
            val results =
                runCatching { transcribe(samples, runs) }
                    .onFailure { onWarn("offline: decode failed", it) }
                    .getOrNull() ?: return
            val elapsed = clock() - started
            if (request.generation != generation.get()) {
                return
            }
            onLog("offline: %.2fs audio in %dms (RTF %.2f)".format(seconds, elapsed, elapsed / 1000.0 / seconds))
            onDecode(seconds, elapsed)
            for (result in results) {
                onResult(OfflineSegment(result.text, result.words, nextIndex.getAndIncrement(), request.span, seconds))
            }
        } finally {
            inFlight.set(0)
            waiting.remove(request)
            outstanding.decrementAndGet()
        }
    }

    /**
     * The diarizer's runs for [samples], or null when the decoder places its
     * own times or the split failed or found nothing, letting the caller
     * decode the whole span. Kept out of [transcribe] so the split's wait is
     * not charged to the model's measured decode time.
     */
    private fun splitRuns(samples: FloatArray): List<SpeakerRun>? =
        runSplitter
            ?.takeIf { !decoder.reportsTokenTimes }
            ?.invoke(samples)
            ?.filter { it.endSeconds > it.startSeconds }
            ?.sortedBy { it.startSeconds }
            ?.takeIf { it.isNotEmpty() }

    /**
     * The results of one span: one whole-span decode when [runs] is null, else
     * one per [DecodeUnit], so a word carries the speaker of the run that
     * covers it and shared audio is read once. A unit whose slice maps to
     * nothing is skipped; a split that leaves no usable slice falls back to
     * the whole span, so a failed split never loses audio.
     */
    private fun transcribe(
        samples: FloatArray,
        runs: List<SpeakerRun>?,
    ): List<OfflineResult> {
        if (runs == null) {
            return listOf(decoder.transcribe(samples))
        }
        val units = decodeUnits(runs)
        if (units.isEmpty()) {
            return listOf(decoder.transcribe(samples))
        }
        val parts = mutableListOf<Pair<DecodeUnit, OfflineResult>>()
        for (unit in units) {
            val slice = sliceUnit(samples, unit) ?: continue
            parts.add(unit to decoder.transcribe(slice))
        }
        if (parts.isEmpty()) {
            return listOf(decoder.transcribe(samples))
        }
        val words =
            parts.flatMap { (unit, result) ->
                if (result.words.isNotEmpty()) {
                    result.words.map { it.shifted(unit.startSeconds) }
                } else {
                    // A family without token times returns text only: the unit
                    // is the decode, so its whole span carries its text.
                    result.text
                        .trim()
                        .takeIf { it.isNotEmpty() }
                        ?.let { listOf(RecognizedWord(it, unit.startSeconds, unit.endSeconds)) }
                        .orEmpty()
                }
            }
        val text = joinUnitText(parts.map { it.second.text.trim() }.filter { it.isNotEmpty() })
        return listOf(OfflineResult(text, labelWords(words, runs)))
    }

    /** One unit's audio inside the span, or null when it maps to nothing. */
    private fun sliceUnit(
        samples: FloatArray,
        unit: DecodeUnit,
    ): FloatArray? {
        val from = (unit.startSeconds * SherpaSession.SAMPLE_RATE).toInt().coerceIn(0, samples.size)
        val to = (unit.endSeconds * SherpaSession.SAMPLE_RATE).toInt().coerceIn(from, samples.size)
        return if (to > from) samples.copyOfRange(from, to) else null
    }

    /**
     * Queues the decoder's release behind any in-flight decode, then lets the
     * worker die: this call is not blocked by the decode, and no result is
     * delivered after it.
     */
    fun close() {
        if (closed) {
            return
        }
        closed = true
        invalidate()
        runCatching { worker.execute { decoder.release() } }
        worker.shutdown()
    }

    /** One queued span: its audio and generation. */
    private class Request(
        val span: AudioSpan,
        val audio: FloatArray?,
        val generation: Int,
    )
}

/**
 * One stretch of a span to decode as a unit: a run's exclusive audio carries
 * its [speaker], a stretch two speakers' runs concur over carries null and is
 * decoded once for both. Times are relative to the span.
 */
internal data class DecodeUnit(
    val startSeconds: Float,
    val endSeconds: Float,
    val speaker: Int?,
)

/**
 * [runs] cut into the stretches a decoder without token times reads without
 * hearing any sample twice. Every elementary interval between run edges
 * becomes the single covering run's unit, or a null-speaker unit when several
 * runs concur; adjacent units of one speaker merge, so a turn broken by a
 * short concurrence stays as few decodes as the audio allows. Audio no run
 * covers makes no unit: with the VAD's gap runs in [runs], that is silence
 * alone, exactly as no run used to mean.
 */
internal fun decodeUnits(runs: List<SpeakerRun>): List<DecodeUnit> {
    val sorted = runs.filter { it.endSeconds > it.startSeconds }.sortedBy { it.startSeconds }
    if (sorted.isEmpty()) {
        return emptyList()
    }
    val edges = sorted.flatMap { listOf(it.startSeconds, it.endSeconds) }.distinct().sorted()
    val units = mutableListOf<DecodeUnit>()
    for (index in 0 until edges.size - 1) {
        val start = edges[index]
        val end = edges[index + 1]
        val covering = sorted.filter { it.startSeconds <= start && it.endSeconds >= end }
        if (covering.isEmpty()) {
            continue
        }
        val speaker = covering.map { it.speaker }.distinct().singleOrNull()
        val last = units.lastOrNull()
        if (last != null && last.endSeconds == start && last.speaker == speaker) {
            units[units.size - 1] = last.copy(endSeconds = end)
        } else {
            units.add(DecodeUnit(start, end, speaker))
        }
    }
    return units
}

/**
 * [parts] joined the way one whole-span sherpa decode spaces them: a single
 * space between pieces, dropped only where both sides of the boundary are CJK
 * — the one place sherpa's own space removal joins them. An empty piece
 * leaves no seam.
 */
internal fun joinUnitText(parts: List<String>): String {
    val joined = StringBuilder()
    var previous: Int? = null
    for (part in parts) {
        if (part.isEmpty()) {
            continue
        }
        if (previous != null && !(isCjk(previous) && isCjk(part.codePointAt(0)))) {
            joined.append(' ')
        }
        joined.append(part)
        previous = part.codePointBefore(part.length)
    }
    return joined.toString()
}
