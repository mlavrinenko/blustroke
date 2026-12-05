package com.blustroke.app

import android.os.SystemClock
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineCanaryModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineOmnilingualAsrCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineQwen3AsrModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import java.io.File

/**
 * One offline decode: the recognized text and the word timeline that came with
 * it, token times relative to the segment's start. A family that reports no
 * token timestamps (the pinned Whisper and Moonshine exports) returns an empty
 * timeline; [OfflineDecoder.reportsTokenTimes] tells the queue to decode the
 * diarizer's runs as its units so every word still carries a speaker.
 */
data class OfflineResult(
    val text: String,
    val words: List<RecognizedWord> = emptyList(),
)

/**
 * The whole-segment decode step an offline pass runs on its worker.
 * [OfflineSession] is the real one; a JVM test injects a fake so the ordering
 * rules need neither the native recognizer nor the Android runtime.
 */
interface OfflineDecoder {
    /** Recognizes one whole segment of 16 kHz mono floats. */
    fun transcribe(samples: FloatArray): OfflineResult

    /**
     * Whether [transcribe] returns word times. False means the result's
     * timeline is empty and the caller must cut the audio into the diarizer's
     * runs and decode each as its own unit; the family decides, not the
     * result, because a whole decode is wasted otherwise.
     */
    val reportsTokenTimes: Boolean
        get() = true

    /** Releases the native recognizer. Must not race a [transcribe]. */
    fun release()
}

/**
 * One offline sherpa-onnx recognizer, used for a whole-segment decode: unlike
 * the streaming session it sees the whole utterance at once, so it can return
 * a better text than the live draft.
 *
 * The offline API is create stream, feed all samples, decode once, read the
 * result. One instance is not safe to decode from two threads at a time, so
 * [OfflineQueue] serializes every call on its worker. Building the recognizer
 * loads the model and must stay off the main thread.
 */
class OfflineSession private constructor(
    private val recognizer: OfflineRecognizer,
    override val reportsTokenTimes: Boolean,
) : OfflineDecoder {
    companion object {
        /** The rate [transcribe] feeds; the app records and resamples to it. */
        const val SAMPLE_RATE: Int = SherpaSession.SAMPLE_RATE

        /**
         * Builds the recognizer from one offline catalog [entry]; blocks for a
         * few seconds while the model loads. The on-device file names come from
         * the catalog, the single tracked source, never repeated here.
         * [languageHint] is the active device's first language and only reaches
         * a multilingual Whisper entry, whose decode would otherwise
         * auto-detect from the segment alone; a focused entry keeps its pin.
         * [decoding] reaches only a [ModelFamily.canBeam] family, through the
         * same guard the streaming path uses.
         */
        fun build(
            modelDir: File,
            entry: ModelEntry,
            languageHint: Language? = null,
            decoding: DecodingMode = DecodingMode.GREEDY,
            onLog: (String) -> Unit = {},
        ): OfflineSession {
            require(entry.mode == ModelMode.OFFLINE) { "${entry.id} is not an offline entry" }
            val files = ModelFiles(modelDir, entry)
            val (method, paths) = SherpaSession.decodingConfig(entry.family, decoding)
            val config =
                OfflineRecognizerConfig(
                    featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                    modelConfig = offlineModelConfig(entry, languageHint, files::get),
                    decodingMethod = method,
                    maxActivePaths = paths,
                )
            val start = SystemClock.elapsedRealtime()
            val recognizer = OfflineRecognizer(config = config)
            onLog("offline ${entry.id} ready in ${SystemClock.elapsedRealtime() - start}ms")
            return OfflineSession(recognizer, entry.family.reportsTokenTimes)
        }
    }

    /**
     * Recognizes one whole segment of 16 kHz mono floats and returns its text
     * exactly as the model wrote it (the caller normalizes case), plus the word
     * timeline when the family reports token timestamps.
     */
    override fun transcribe(samples: FloatArray): OfflineResult {
        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            recognizer.decode(stream)
            val result = recognizer.getResult(stream)
            val words =
                WordTimeline.fromTokens(
                    result.tokens.toList(),
                    result.timestamps,
                    samples.size.toFloat() / SAMPLE_RATE,
                )
            return OfflineResult(result.text, words)
        } finally {
            stream.release()
        }
    }

    /** Releases the native recognizer. Must not race a [transcribe]. */
    override fun release() {
        recognizer.release()
    }
}

/**
 * Whether an offline [ModelFamily] fills the recognizer's token timestamps.
 * SenseVoice always does. Whisper does only from models exported with
 * attention outputs, which the pinned `csukuangfj/sherpa-onnx-whisper-*`
 * files are not — a re-exported catalog entry needs
 * `enableTokenTimestamps = true` in [offlineModelConfig] and this property
 * flipped with it. Moonshine and Qwen3-ASR never do. A NeMo transducer is not
 * declared here: whether the pinned GigaAM export fills the timeline is
 * unmeasured, and a false negative only costs a per-run decode when the
 * diarizer splits the span.
 */
internal val ModelFamily.reportsTokenTimes: Boolean
    get() = this == ModelFamily.SENSE_VOICE

/**
 * The sherpa model config for one offline [entry], resolving each role through
 * [path]. Pure except for [path], so a JVM test pins the role wiring without
 * the native recognizer. [languageHint] is the active device's first language,
 * used by a multilingual Whisper entry only.
 *
 * A transducer's or CTC model's family is not offline: those go through
 * [SherpaSession], and asking here is a programming error.
 */
internal fun offlineModelConfig(
    entry: ModelEntry,
    languageHint: Language? = null,
    path: (String) -> String,
): OfflineModelConfig =
    when (entry.family) {
        ModelFamily.WHISPER -> {
            OfflineModelConfig(
                whisper =
                    OfflineWhisperModelConfig(
                        encoder = path("encoder"),
                        decoder = path("decoder"),
                        language = whisperLanguage(entry, languageHint),
                    ),
                tokens = path("tokens"),
                numThreads = 2,
                debug = false,
                provider = "cpu",
            )
        }

        ModelFamily.MOONSHINE -> {
            OfflineModelConfig(
                moonshine =
                    OfflineMoonshineModelConfig(
                        encoder = path("encoder"),
                        mergedDecoder = path("decoder"),
                    ),
                tokens = path("tokens"),
                numThreads = 2,
                debug = false,
                provider = "cpu",
            )
        }

        ModelFamily.SENSE_VOICE -> {
            OfflineModelConfig(
                senseVoice =
                    OfflineSenseVoiceModelConfig(
                        model = path("model"),
                        // Empty means the model detects the language itself,
                        // which is what a bilingual device needs.
                        language = "",
                        useInverseTextNormalization = true,
                    ),
                tokens = path("tokens"),
                numThreads = 2,
                debug = false,
                provider = "cpu",
            )
        }

        ModelFamily.QWEN3_ASR -> {
            OfflineModelConfig(
                qwen3Asr =
                    OfflineQwen3AsrModelConfig(
                        convFrontend = path("conv-frontend"),
                        encoder = path("encoder"),
                        decoder = path("decoder"),
                        // The tokenizer is a directory of vocab, merges and
                        // config, not one tokens file.
                        tokenizer = path("tokenizer"),
                    ),
                numThreads = 2,
                debug = false,
                provider = "cpu",
            )
        }

        ModelFamily.NEMO_TRANSDUCER -> {
            OfflineModelConfig(
                transducer =
                    OfflineTransducerModelConfig(
                        encoder = path("encoder"),
                        decoder = path("decoder"),
                        joiner = path("joiner"),
                    ),
                tokens = path("tokens"),
                // Without it the recognizer warns `Invalid model_type` and
                // loads the encoder once more just to read its type.
                modelType = "nemo_transducer",
                numThreads = 2,
                debug = false,
                provider = "cpu",
            )
        }

        ModelFamily.CANARY -> {
            val language = canaryLanguage(entry, languageHint)
            OfflineModelConfig(
                canary =
                    OfflineCanaryModelConfig(
                        encoder = path("encoder"),
                        decoder = path("decoder"),
                        // Dictation, not translation: both sides are the same.
                        srcLang = language,
                        tgtLang = language,
                        usePnc = true,
                    ),
                tokens = path("tokens"),
                numThreads = 2,
                debug = false,
                provider = "cpu",
            )
        }

        ModelFamily.OMNILINGUAL -> {
            OfflineModelConfig(
                omnilingual = OfflineOmnilingualAsrCtcModelConfig(model = path("model")),
                tokens = path("tokens"),
                numThreads = 2,
                debug = false,
                provider = "cpu",
            )
        }

        ModelFamily.TRANSDUCER, ModelFamily.TONE_CTC -> {
            error("${entry.family.label} is a streaming family, not an offline one")
        }
    }

/**
 * The language Whisper decodes with. A focused entry pins its one language,
 * whatever the device says. A multilingual entry takes [hint] when it covers
 * it, so a short or noisy segment cannot flip to the wrong language; without
 * a hint, or with one the model does not cover, Whisper auto-detects.
 */
internal fun whisperLanguage(
    entry: ModelEntry,
    hint: Language?,
): String {
    entry.languages.languages
        .singleOrNull()
        ?.let { return it.tag }
    return hint?.takeIf { entry.languages.supports(it) }?.tag.orEmpty()
}

/**
 * The language Canary decodes with. A focused entry pins its one language; a
 * multilingual entry takes [hint] when it covers it. Canary has no auto-detect,
 * so an uncovered hint falls back to `en` rather than Whisper's empty string.
 */
internal fun canaryLanguage(
    entry: ModelEntry,
    hint: Language?,
): String {
    entry.languages.languages
        .singleOrNull()
        ?.let { return it.tag }
    return hint?.takeIf { entry.languages.supports(it) }?.tag ?: "en"
}

/** One batch pass's outcome: the joined [text] and whether the source ended. */
internal data class BatchResult(
    val text: String,
    val completed: Boolean,
)

/**
 * The offline engine as [BatchTranscriber] drives it: chunks in, endpoint
 * results out, with the backlog it reports so a file is never fed faster than
 * the queue decodes. [OfflineEngineSession] is the production one; a fake
 * stands in for the JVM tests.
 */
internal interface BatchEngine {
    /** Feeds one chunk and returns the current step. */
    fun feed(chunk: FloatArray): Recognition

    /** Flushes the segmenter's tail into the queue. */
    fun finishInput()

    /** Whether a window is queued or being decoded. */
    fun hasQueued(): Boolean

    /** Whether a decoded window waits for its next [feed]. */
    fun hasResult(): Boolean

    /** Queued audio not yet decoded, in seconds; the pacing signal. */
    fun pendingSeconds(): Double
}

/**
 * One batch decode over a stored session: [engine] is fed [windows] no faster
 * than its backlog drains, and every endpoint's text joins with a single
 * space, so a model too slow for live dictation still reads the recording.
 * [onProgress] receives the fraction of [totalSamples] read, [cancelled] is
 * checked before each window, and [pause] yields while the queue catches up —
 * a real sleep on the device, a no-op in tests. [run] closes the source; the
 * caller releases the engine. A cancellation or a failed feed ends the pass
 * with [BatchResult.completed] false and the text read so far.
 */
internal class BatchTranscriber(
    private val engine: BatchEngine,
    private val totalSamples: Long,
    private val cancelled: () -> Boolean = { false },
    private val onProgress: (Float) -> Unit = {},
    private val pause: () -> Unit = {},
    private val maxBacklogSeconds: Double = MAX_BACKLOG_SECONDS,
) {
    companion object {
        /**
         * Queued audio the feeder lets the queue hold before it waits. Below
         * the engine's shortest memory ring (the cap plus its margin), so a
         * window's audio is never overwritten before it is decoded.
         */
        const val MAX_BACKLOG_SECONDS: Double = 5.0
    }

    /** Walks [windows] until the source ends, the caller cancels or a feed fails. */
    fun run(windows: AudioWindows): BatchResult {
        val text = StringBuilder()
        var read = 0L
        var completed = false
        try {
            while (!cancelled()) {
                if (engine.pendingSeconds() > maxBacklogSeconds) {
                    runCatching { engine.feed(FloatArray(0)) }.getOrNull()?.let { collect(it, text) } ?: break
                    pause()
                    continue
                }
                val window = windows.next()
                if (window == null) {
                    completed = true
                    break
                }
                runCatching { engine.feed(window) }.getOrNull()?.let { collect(it, text) } ?: break
                read += window.size
                onProgress(if (totalSamples > 0) (read.toDouble() / totalSamples).coerceIn(0.0, 1.0).toFloat() else 0f)
            }
            if (completed) {
                engine.finishInput()
                while (engine.hasQueued() || engine.hasResult()) {
                    if (cancelled()) {
                        completed = false
                        break
                    }
                    runCatching { engine.feed(FloatArray(0)) }.getOrNull()?.let { collect(it, text) } ?: break
                    pause()
                }
            }
        } finally {
            runCatching { windows.close() }
        }
        return BatchResult(text.toString(), completed)
    }

    /** Appends an endpoint's text, one space between windows. */
    private fun collect(
        recognition: Recognition,
        text: StringBuilder,
    ) {
        if (!recognition.endpoint) {
            return
        }
        val piece = recognition.segment.trim()
        if (piece.isEmpty()) {
            return
        }
        if (text.isNotEmpty()) {
            text.append(' ')
        }
        text.append(piece)
    }
}
