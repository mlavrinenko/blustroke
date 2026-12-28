package com.blustroke.app

import android.os.SystemClock
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizerResult
import com.k2fsa.sherpa.onnx.OnlineToneCtcModelConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.io.File

/** One recognition step: what the screen shows and what the dongle has not yet typed. */
data class Recognition(
    val display: String,
    val segment: String,
    val endpoint: Boolean,
    val words: List<RecognizedWord> = emptyList(),
    val segmentWords: List<RecognizedWord> = emptyList(),
    val segmentIndex: Long = 0L,
    val segmentBaseSeconds: Float = 0f,
    val eligible: Boolean? = null,
)

class SherpaSession private constructor(
    private val recognizer: OnlineRecognizer,
    hotwords: String,
    private val capSeconds: Float?,
    locale: String?,
    private val onLog: (String) -> Unit,
) : LedgerEngine() {
    companion object {
        const val SAMPLE_RATE: Int = 16000

        const val NO_SEGMENT_CAP_SECONDS: Float = 3600.0f

        const val FLUSH_SILENCE_SECONDS: Float = 1.0f

        /** The bounded zero pad [finish] feeds before flushing its stream. */
        internal fun flushSilence(sampleRate: Int = SAMPLE_RATE): FloatArray = FloatArray((sampleRate * FLUSH_SILENCE_SECONDS).toInt())

        fun build(
            modelDir: File,
            entry: ModelEntry,
            decoding: DecodingMode = DecodingMode.GREEDY,
            hotwords: List<Hotword> = emptyList(),
            hotwordVocab: File? = null,
            cap: SegmentCap = SegmentCap.TEN,
            language: Language? = null,
            onLog: (String) -> Unit = {},
        ): SherpaSession {
            val files = ModelFiles(modelDir, entry)
            val vocabulary = entry.hotwordVocabulary
            // A cjkchar vocabulary carries no file: the encoder splits phrases
            // into characters, so only a bpe-style unit needs the asset.
            val bias =
                hotwords.isNotEmpty() &&
                    vocabulary != null &&
                    (vocabulary.asset == null || hotwordVocab != null)
            val (method, activePaths) = decodingConfig(entry.family, decoding, bias)
            val config =
                OnlineRecognizerConfig(
                    featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                    modelConfig =
                        modelConfig(
                            entry.family,
                            modelingUnit = if (bias) vocabulary?.modelingUnit.orEmpty() else "",
                            bpeVocab = if (bias) hotwordVocab?.absolutePath.orEmpty() else "",
                            path = files::get,
                        ),
                    endpointConfig =
                        EndpointConfig(
                            rule3 = EndpointRule(false, 0.0f, cap.seconds ?: NO_SEGMENT_CAP_SECONDS),
                        ),
                    enableEndpoint = true,
                    decodingMethod = method,
                    maxActivePaths = activePaths,
                    hotwordsScore = HOTWORDS_SCORE,
                )
            val start = SystemClock.elapsedRealtime()
            val recognizer = OnlineRecognizer(config = config)
            val locale = nemotronLocale(language)
            onLog(
                "recognizer ready in ${SystemClock.elapsedRealtime() - start}ms" +
                    " ($method${if (bias) ", hotwords ${hotwords.size}" else ""}" +
                    "${if (locale == null) "" else ", language $locale"})",
            )
            return SherpaSession(
                recognizer,
                if (bias) hotwordStreamText(hotwords) else "",
                cap.seconds,
                locale,
                onLog,
            )
        }

        const val BEAM_PATHS: Int = 4

        const val HOTWORDS_SCORE: Float = 1.5f

        internal fun decodingConfig(
            family: ModelFamily,
            decoding: DecodingMode,
            hotwords: Boolean = false,
        ): Pair<String, Int> =
            if ((decoding == DecodingMode.BEAM || hotwords) && family.canBeam) {
                "modified_beam_search" to BEAM_PATHS
            } else {
                "greedy_search" to BEAM_PATHS
            }

        internal fun modelConfig(
            family: ModelFamily,
            modelingUnit: String = "",
            bpeVocab: String = "",
            path: (String) -> String,
        ): OnlineModelConfig =
            when (family) {
                ModelFamily.TRANSDUCER -> {
                    OnlineModelConfig(
                        transducer =
                            OnlineTransducerModelConfig(
                                encoder = path("encoder"),
                                decoder = path("decoder"),
                                joiner = path("joiner"),
                            ),
                        tokens = path("tokens"),
                        numThreads = 2,
                        debug = false,
                        provider = "cpu",
                        modelingUnit = modelingUnit,
                        bpeVocab = bpeVocab,
                    )
                }

                ModelFamily.TONE_CTC -> {
                    OnlineModelConfig(
                        toneCtc = OnlineToneCtcModelConfig(model = path("model")),
                        tokens = path("tokens"),
                        numThreads = 2,
                        debug = false,
                        provider = "cpu",
                        modelingUnit = modelingUnit,
                        bpeVocab = bpeVocab,
                    )
                }

                ModelFamily.TINY_ASR -> {
                    error("TinyASR uses its own runtime")
                }

                ModelFamily.WHISPER, ModelFamily.MOONSHINE, ModelFamily.SENSE_VOICE, ModelFamily.QWEN3_ASR,
                ModelFamily.NEMO_TRANSDUCER, ModelFamily.CANARY, ModelFamily.OMNILINGUAL,
                -> {
                    error("${family.label} is an offline family; build it with OfflineSession")
                }
            }
    }

    private val stream =
        recognizer.createStream(hotwords).also { stream ->
            // A multilingual NeMo transducer takes its language per stream, and
            // an unset option is the model's auto-detect default.
            locale?.let { stream.setOption("language", it) }
        }
    private var committed = ""
    private var partial = ""

    /** Audio fed since the last endpoint, so the last word knows its end. */
    private var segmentSamples: Long = 0

    private val recentEnergies = ArrayDeque<Float>()

    private var fedSamples: Long = 0
    private var clockOrigin: Float = 0f

    private var lastEndpointPartial = ""

    /** Feeds one 16 kHz mono chunk and returns the current recognition step. */
    @Synchronized
    override fun feed(chunk: FloatArray): Recognition {
        stream.acceptWaveform(chunk, SAMPLE_RATE)
        segmentSamples += chunk.size
        fedSamples += chunk.size
        var result: OnlineRecognizerResult? = null
        var text = partial
        while (recognizer.isReady(stream)) {
            recognizer.decode(stream)
            result = recognizer.getResult(stream)
            text = result.text
        }
        if (text != partial) {
            partial = text
        }
        if (result != null) {
            ledger.setPartial(wordsOf(result))
        }
        trackQuiet(chunk)
        if (recognizer.isEndpoint(stream) || quietCutDue()) {
            return closeSegment()
        }
        return Recognition(
            display(),
            currentSegment(),
            endpoint = false,
            words = ledger.display(),
            segmentWords = ledger.current(),
            segmentIndex = ledger.lastIndex,
            segmentBaseSeconds = segmentBase(),
        )
    }

    private fun closeSegment(): Recognition {
        val segment = currentSegment()
        val raw = partial.trim()
        committed = joined(committed, raw).trim()
        lastEndpointPartial = raw
        val closing = ledger.commit(segmentBase())
        recognizer.reset(stream)
        partial = ""
        segmentSamples = 0
        recentEnergies.clear()
        return Recognition(
            display(),
            segment,
            endpoint = true,
            words = ledger.display(),
            segmentWords = closing,
            segmentIndex = ledger.lastIndex,
            segmentBaseSeconds = ledger.lastBaseSeconds,
        )
    }

    /** Keeps the newest [QuietCut.WINDOW_CHUNKS] chunk energies. */
    private fun trackQuiet(chunk: FloatArray) {
        if (capSeconds == null) {
            return
        }
        recentEnergies.addLast(QuietCut.energy(chunk))
        while (recentEnergies.size > QuietCut.WINDOW_CHUNKS) {
            recentEnergies.removeFirst()
        }
    }

    private fun quietCutDue(): Boolean {
        val cap = capSeconds ?: return false
        val opensAt = ((cap - QuietCut.LOOKBACK_SECONDS) * SAMPLE_RATE).toLong()
        return segmentSamples >= opensAt && QuietCut.isCutPoint(recentEnergies.toList())
    }

    private fun segmentBase(): Float = clockOrigin + (fedSamples - segmentSamples).toFloat() / SAMPLE_RATE

    @Synchronized
    override fun sessionSeconds(): Float = clockOrigin + fedSamples.toFloat() / SAMPLE_RATE

    private fun wordsOf(result: OnlineRecognizerResult): List<RecognizedWord> {
        val base = segmentBase()
        val words =
            WordTimeline.fromTokens(
                result.tokens.toList(),
                result.timestamps,
                segmentSamples.toFloat() / SAMPLE_RATE,
            )
        return words.map { it.shifted(base) }
    }

    @Synchronized
    fun reviseSegment(
        revised: String,
        words: List<RecognizedWord>? = null,
    ): String? {
        val raw = revised.trim()
        if (raw.isEmpty() || lastEndpointPartial.isEmpty()) {
            return null
        }
        val prefix = committed.removeSuffix(lastEndpointPartial)
        if (prefix == committed) {
            return null
        }
        committed = joined(prefix.trimEnd(), raw).trim()
        lastEndpointPartial = raw
        ledger.revise(words)
        val full = CaseNormalizer.normalize(committed)
        val head = CaseNormalizer.normalize(prefix.trimEnd())
        return full.removePrefix(head)
    }

    @Synchronized
    fun display(): String = CaseNormalizer.normalize(joined(committed, partial)).trim()

    private fun currentSegment(): String =
        if (committed.isEmpty()) {
            display()
        } else {
            val full = joined(committed, partial)
            CaseNormalizer.normalize(full).removePrefix(CaseNormalizer.normalize(committed))
        }

    private fun joined(
        committed: String,
        partial: String,
    ): String =
        when {
            committed.isEmpty() -> partial
            partial.isEmpty() -> committed
            partial.startsWith(" ") -> committed + partial
            else -> "$committed $partial"
        }

    @Synchronized
    override fun reset() {
        recognizer.reset(stream)
        committed = ""
        partial = ""
        lastEndpointPartial = ""
        ledger.reset()
        segmentSamples = 0
        recentEnergies.clear()
        fedSamples = 0
        clockOrigin = 0f
    }

    @Synchronized
    override fun discardSegment() {
        recognizer.reset(stream)
        partial = ""
        lastEndpointPartial = ""
        ledger.discard()
        segmentSamples = 0
        recentEnergies.clear()
    }

    @Synchronized
    override fun seed(
        transcript: String,
        words: List<RecognizedWord>,
    ) {
        committed = transcript.trim()
        partial = ""
        lastEndpointPartial = ""
        ledger.seed(words)
        segmentSamples = 0
        recentEnergies.clear()
        fedSamples = 0
        clockOrigin = words.maxOfOrNull { it.endSeconds } ?: 0f
    }

    /** Flushes the stream and returns the final text. */
    @Synchronized
    override fun finish(): String {
        val pad = flushSilence()
        stream.acceptWaveform(pad, SAMPLE_RATE)
        segmentSamples += pad.size
        fedSamples += pad.size
        stream.inputFinished()
        while (recognizer.isReady(stream)) {
            recognizer.decode(stream)
        }
        val result = recognizer.getResult(stream)
        partial = result.text
        ledger.setPartial(wordsOf(result))
        return display()
    }

    /** Releases the native stream and recognizer. */
    @Synchronized
    override fun release() {
        stream.release()
        recognizer.release()
    }
}

internal fun nemotronLocale(language: Language?): String? = language?.tag?.takeIf { it in NEMOTRON_LANGUAGES }

/** The tags [nemotronLocale] passes through; the catalog entry's coverage. */
internal val NEMOTRON_LANGUAGES: Set<String> = setOf("en", "ru", "de", "fr", "es")
