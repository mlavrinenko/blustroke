package com.blustroke.app

import android.os.SystemClock
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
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
         */
        fun build(
            modelDir: File,
            entry: ModelEntry,
            languageHint: Language? = null,
            onLog: (String) -> Unit = {},
        ): OfflineSession {
            require(entry.mode == ModelMode.OFFLINE) { "${entry.id} is not an offline entry" }
            val files = ModelFiles(modelDir, entry)
            val config =
                OfflineRecognizerConfig(
                    featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                    modelConfig = offlineModelConfig(entry, languageHint, files::get),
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
 * flipped with it. Moonshine never does.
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
