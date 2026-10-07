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
 * window's start, the submission [index] that orders it, the absolute [span]
 * the audio occupied on the session clock, and the window's audio [seconds].
 * A consumer maps the segment-relative words onto the timeline by shifting
 * them to the span's start.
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
 * The threading discipline: one single-threaded executor, generation-guarded
 * before and after the engine call, callbacks on the worker, never on the
 * audio thread.
 */
class OfflineQueue internal constructor(
    private val decoder: OfflineDecoder,
    private val spanAudio: SpanAudio,
    private val clock: () -> Long,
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

    /** The submission order handed to [OfflineSegment.index]. */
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
        val request = Request(span, audio, nextIndex.getAndIncrement(), generation.get())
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
            val started = clock()
            val result =
                runCatching { decoder.transcribe(samples) }
                    .onFailure { onWarn("offline: decode failed", it) }
                    .getOrNull() ?: return
            val elapsed = clock() - started
            if (request.generation != generation.get()) {
                return
            }
            onLog("offline: %.2fs audio in %dms (RTF %.2f)".format(seconds, elapsed, elapsed / 1000.0 / seconds))
            onDecode(seconds, elapsed)
            onResult(OfflineSegment(result.text, result.words, request.index, request.span, seconds))
        } finally {
            inFlight.set(0)
            waiting.remove(request)
            outstanding.decrementAndGet()
        }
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

    /** One queued span: its audio, submission index and generation. */
    private class Request(
        val span: AudioSpan,
        val audio: FloatArray?,
        val index: Long,
        val generation: Int,
    )
}
