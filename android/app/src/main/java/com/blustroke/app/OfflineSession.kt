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

/** One offline decode: the recognized text and the word timeline that came with it, token times relative to the segment's start. */
data class OfflineResult(
    val text: String,
    val words: List<RecognizedWord> = emptyList(),
)

interface OfflineDecoder {
    /** Recognizes one whole segment of 16 kHz mono floats. */
    fun transcribe(samples: FloatArray): OfflineResult

    val reportsTokenTimes: Boolean
        get() = true

    /** Releases the native recognizer. Must not race a [transcribe]. */
    fun release()
}

class OfflineSession private constructor(
    private val recognizer: OfflineRecognizer,
    override val reportsTokenTimes: Boolean,
) : OfflineDecoder {
    companion object {
        /** The rate [transcribe] feeds; the app records and resamples to it. */
        const val SAMPLE_RATE: Int = SherpaSession.SAMPLE_RATE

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

internal val ModelFamily.reportsTokenTimes: Boolean
    get() = this == ModelFamily.SENSE_VOICE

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

        ModelFamily.TRANSDUCER, ModelFamily.TONE_CTC, ModelFamily.TINY_ASR -> {
            error("${entry.family.label} is a streaming family, not an offline one")
        }
    }

internal fun whisperLanguage(
    entry: ModelEntry,
    hint: Language?,
): String {
    entry.languages.languages
        .singleOrNull()
        ?.let { return it.tag }
    return hint?.takeIf { entry.languages.supports(it) }?.tag.orEmpty()
}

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

internal class BatchTranscriber(
    private val engine: BatchEngine,
    private val totalSamples: Long,
    private val cancelled: () -> Boolean = { false },
    private val onProgress: (Float) -> Unit = {},
    private val pause: () -> Unit = {},
    private val maxBacklogSeconds: Double = MAX_BACKLOG_SECONDS,
) {
    companion object {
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
