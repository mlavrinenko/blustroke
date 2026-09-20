package com.blustroke.app

import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * One offline decode: the recognized text and the word timeline that came with
 * it, token times relative to the segment's start. A family that reports no
 * token timestamps (Whisper without the flag) returns an empty timeline; the
 * caller keeps whatever the streaming session already had.
 */
data class OfflineResult(
    val text: String,
    val words: List<RecognizedWord> = emptyList(),
)

/**
 * The whole-segment decode step [SecondPass] runs on its worker.
 * [OfflineSession] is the real one; a JVM test injects a fake so the ordering
 * rules need neither the native recognizer nor the Android runtime.
 */
interface OfflineDecoder {
    /** Recognizes one whole segment of 16 kHz mono floats. */
    fun transcribe(samples: FloatArray): OfflineResult

    /** Releases the native recognizer. Must not race a [transcribe]. */
    fun release()
}

/**
 * The second pass over a finalized segment: one offline decoder, one worker
 * thread, the segment's audio and the ordering rules that keep a late result
 * from landing on the wrong draft.
 *
 * The service appends every captured chunk while the mode is on, then closes
 * the segment at the endpoint: [submit] decodes it and delivers the text, or
 * [drop] forgets it when the draft is already final. A result decodes and
 * arrives on the worker, never on the audio thread; a submission (or an
 * [invalidate] from Clear or Undo) bumps the sequence, so an older pass skips
 * itself before decoding and again before calling back. [close] queues the
 * release behind any in-flight decode and lets the worker die, so the native
 * release never races a decode and the caller is never blocked by one.
 */
class SecondPass internal constructor(
    private val decoder: OfflineDecoder,
    private val clock: () -> Long,
    private val onLog: (String) -> Unit = {},
    private val onWarn: (String, Throwable?) -> Unit = { _, _ -> },
) {
    companion object {
        /**
         * Shortest segment worth a second pass. Below this an offline model
         * tends to hallucinate words out of breath and lip noise, and the
         * streaming draft is the better text. A tenth of a second is below
         * any single word, so only a stray endpoint is skipped.
         */
        private const val MIN_SAMPLES = SherpaSession.SAMPLE_RATE / 10

        /**
         * Most audio chunks one segment may buffer. The endpoint rule closes a
         * segment at ten seconds, so this is that plus a margin; a stuck
         * endpoint drops the oldest audio rather than growing without bound.
         */
        private const val MAX_SEGMENT_CHUNKS = 120

        /**
         * Builds the offline recognizer for one 2-pass catalog [entry], or
         * returns null and logs when the model cannot load: dictation must not
         * depend on the second pass. [languageHint] is the active device's
         * first language, for a multilingual Whisper entry. [clock] times the
         * decode for the RTF line.
         */
        fun build(
            modelDir: File,
            entry: ModelEntry,
            languageHint: Language?,
            clock: () -> Long,
            onLog: (String) -> Unit,
            onWarn: (String, Throwable?) -> Unit,
        ): SecondPass? {
            val decoder =
                runCatching { OfflineSession.build(modelDir, entry, languageHint, onLog) }
                    .onFailure { onWarn("2pass: ${entry.id} failed to load; continuing without", it) }
                    .getOrNull() ?: return null
            return SecondPass(decoder, clock, onLog, onWarn)
        }
    }

    /** Runs second-pass decodes serially, off the audio thread. */
    private val worker: ExecutorService =
        Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "blustroke-2pass") }

    /** The newest submitted or invalidated pass; an older task drops itself. */
    private val sequence = AtomicInteger(0)

    /** The audio of the segment in progress, kept only for the second pass. */
    private var segment = ArrayList<FloatArray>()

    private var closed = false

    /**
     * Keeps [chunk] for the segment in progress. The cap is the endpoint rule
     * with margin, so a stuck endpoint cannot grow the buffer without bound.
     */
    fun append(chunk: FloatArray) {
        if (closed) {
            return
        }
        segment.add(chunk)
        if (segment.size > MAX_SEGMENT_CHUNKS) {
            segment.removeAt(0)
        }
    }

    /**
     * Forgets the segment in progress without decoding it, for an endpoint
     * whose draft is already final: a pass must never span two utterances.
     */
    fun drop() {
        segment = ArrayList()
    }

    /**
     * Forgets the segment and makes any in-flight pass stale, so a Clear or an
     * Undo drops a result the host no longer has a draft to rewrite.
     */
    fun invalidate() {
        segment = ArrayList()
        sequence.incrementAndGet()
    }

    /**
     * Ends the segment and, when it is long enough, decodes it on the worker
     * and hands the result to [onResult] there. A task that is no longer the
     * newest pass skips itself before decoding and again before calling back;
     * an empty or too-short segment logs and keeps the streaming draft.
     */
    fun submit(onResult: (OfflineResult) -> Unit) {
        if (closed) {
            return
        }
        val samples = drain()
        if (samples.size < MIN_SAMPLES) {
            onLog("2pass: segment too short; draft kept")
            return
        }
        val seq = sequence.incrementAndGet()
        val seconds = samples.size.toDouble() / SherpaSession.SAMPLE_RATE
        runCatching {
            worker.execute {
                if (seq != sequence.get()) {
                    return@execute
                }
                val started = clock()
                val result =
                    runCatching { decoder.transcribe(samples) }
                        .onFailure { onWarn("2pass decode failed", it) }
                        .getOrNull() ?: return@execute
                val elapsed = clock() - started
                if (seq != sequence.get()) {
                    return@execute
                }
                onLog("2pass: %.2fs audio in %dms (RTF %.2f)".format(seconds, elapsed, elapsed / 1000.0 / seconds))
                onResult(result)
            }
        }.onFailure { onWarn("2pass: submit failed", it) }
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

    /** Takes the buffered segment's samples, leaving an empty buffer. */
    private fun drain(): FloatArray {
        val chunks = segment
        segment = ArrayList()
        val samples = FloatArray(chunks.sumOf { it.size })
        var at = 0
        for (chunk in chunks) {
            chunk.copyInto(samples, at)
            at += chunk.size
        }
        return samples
    }
}
