package com.blustroke.app

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** A closed range of the session's audio in samples: [fromSample] inclusive, [toSample] exclusive. */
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

fun interface SpanAudio {
    /** The span's 16 kHz mono floats, or null when the range cannot be read. */
    fun slice(span: AudioSpan): FloatArray?
}

data class OfflineSegment(
    val text: String,
    val words: List<RecognizedWord>,
    val index: Long,
    val span: AudioSpan,
    val seconds: Double,
)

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

    fun pendingSeconds(sampleRate: Int = SherpaSession.SAMPLE_RATE): Double {
        val waitingSamples = waiting.values.sumOf { it } - inFlight.get()
        return waitingSamples.coerceAtLeast(0L).toDouble() / sampleRate
    }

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

    private fun splitRuns(samples: FloatArray): List<SpeakerRun>? =
        runSplitter
            ?.takeIf { !decoder.reportsTokenTimes }
            ?.invoke(samples)
            ?.filter { it.endSeconds > it.startSeconds }
            ?.sortedBy { it.startSeconds }
            ?.takeIf { it.isNotEmpty() }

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

internal data class DecodeUnit(
    val startSeconds: Float,
    val endSeconds: Float,
    val speaker: Int?,
)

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
