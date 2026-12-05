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

/**
 * One recognition step: what the screen shows and what the dongle has not yet
 * typed.
 *
 * [display] is the whole transcript for the UI; [segment] is the text since the
 * last endpoint (a leading space carries the separator once the transcript is
 * under way), which is the only text a frame carries, so no snapshot is ever a
 * tail window of a longer transcript. [endpoint] is true on the chunk that
 * closes a segment, when the segment must be typed and then the dongle's shadow
 * reset.
 *
 * [words] is the word timeline behind [display], one entry per word, in the
 * same order; [segmentWords] is the slice of it that belongs to [segment], so
 * a consumer that trims the segment (a command trigger, say) can trim the
 * timeline with it. [segmentIndex] names the segment a diarization pass was
 * submitted for, so its labels can be refused when the words have moved on,
 * and [segmentBaseSeconds] is where that segment starts on the session clock,
 * so a segment-relative run or offline result can be moved onto the timeline.
 */
data class Recognition(
    val display: String,
    val segment: String,
    val endpoint: Boolean,
    val words: List<RecognizedWord> = emptyList(),
    val segmentWords: List<RecognizedWord> = emptyList(),
    val segmentIndex: Long = 0L,
    val segmentBaseSeconds: Float = 0f,
    /**
     * The eligibility the segment fixed at its start, when the engine knows it
     * itself (an offline window); null means the service's [SegmentGate] holds
     * the streaming rule.
     */
    val eligible: Boolean? = null,
)

/**
 * One streaming sherpa-onnx session: a zipformer transducer or a T-one CTC
 * model, whichever the catalog entry names.
 *
 * Wraps the model config the probe measured, the recognizer, its stream and the
 * committed/partial text, so the foreground service and the WAV probe share one
 * copy. The recognizer decodes as [DecodingMode] chooses — greedy by default,
 * `modified_beam_search` for a transducer when the user asked for it — and a
 * non-empty hotword list forces beam, because the engine's contextual biasing
 * only runs on that path. Building the recognizer takes about three seconds and
 * must stay off the main thread.
 */
class SherpaSession private constructor(
    private val recognizer: OnlineRecognizer,
    hotwords: String,
    private val capSeconds: Float?,
    locale: String?,
    private val onLog: (String) -> Unit,
) : LedgerEngine() {
    companion object {
        const val SAMPLE_RATE: Int = 16000

        /**
         * Longest a single segment may run before the recognizer must close it
         * even with no silence, when [SegmentCap.UNTIL_PAUSE] removes the user
         * cap. An hour is past any utterance the app records, so the rule
         * never fires; silence and the quiet-point cut still close segments.
         */
        const val NO_SEGMENT_CAP_SECONDS: Float = 3600.0f

        /**
         * Zero pad [finish] feeds once, before `inputFinished`, so the
         * streaming model's right context drains and the last words are not
         * dropped. One second clears the longest catalog right context with
         * margin, and capping it at a second keeps Stop from waiting on the
         * pad itself.
         */
        const val FLUSH_SILENCE_SECONDS: Float = 1.0f

        /** The bounded zero pad [finish] feeds before flushing its stream. */
        internal fun flushSilence(sampleRate: Int = SAMPLE_RATE): FloatArray = FloatArray((sampleRate * FLUSH_SILENCE_SECONDS).toInt())

        /**
         * Builds the recognizer from one catalog [entry]; blocks for a few
         * seconds. The on-device file names come from the catalog, the single
         * tracked source, rather than being repeated here. [decoding] is the
         * user's global choice; [decodingConfig] decides whether this entry can
         * honor it. A non-empty [hotwords] list with the entry's catalog
         * vocabulary biases the recognizer: the stream is built with the
         * phrases, the modeling unit comes from the catalog, a bpe-style unit
         * needs [hotwordVocab] materialized first, and the score comes from
         * [HOTWORDS_SCORE]. [cap] is the user's no-silence segment cap: it
         * sets the endpoint rule and, through the same value, how much audio
         * an offline pass may buffer.
         */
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

        /**
         * The hypotheses `modified_beam_search` keeps: the sherpa default and
         * the value the measured A/B used.
         */
        const val BEAM_PATHS: Int = 4

        /**
         * The per-token boost a hotword without its own `:score` gets. Sherpa's
         * default; the measured A/B records whether a phrase needed more.
         */
        const val HOTWORDS_SCORE: Float = 1.5f

        /**
         * The sherpa decoding method and active-path count for [family] under
         * [decoding]. Only a [ModelFamily.canBeam] family honors beam, so a
         * persisted beam choice cannot break a later CTC model; a non-beam
         * choice is always `greedy_search`. A non-empty hotword list forces
         * beam, because sherpa's contextual biasing runs only on that path.
         * Pure, so a JVM test pins all three without the native recognizer.
         */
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

        /**
         * The sherpa model config for one [family], resolving each role
         * through [path] and carrying the hotword tokenizer when the session is
         * biased. Pure except for [path], so a JVM test pins the role wiring
         * without the native recognizer.
         */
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

    /**
     * The current segment's chunk energies, newest last, for [quietCutDue]:
     * the cap's cut moves to a quiet point rather than through a word.
     */
    private val recentEnergies = ArrayDeque<Float>()

    /**
     * Audio fed since [reset] or [seed], and the session time that audio
     * began at. A segment's absolute start is the origin plus every sample fed
     * before the segment; [seed] moves the origin to the carried transcript's
     * end so a restart continues one clock.
     */
    private var fedSamples: Long = 0
    private var clockOrigin: Float = 0f

    /**
     * The raw text of the segment the last endpoint folded into [committed],
     * before [CaseNormalizer] and any command stripping ran. An offline
     * rewrite replaces exactly this tail, so the prefix keeps its meaning.
     */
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

    /**
     * Closes the segment in progress at [partial] — the endpoint path shared
     * by sherpa's own rules and the cap's quiet-point cut — and returns the
     * endpoint step.
     */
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

    /**
     * True when the cap is inside its last second and the newest chunk is a
     * quiet point, so the cut lands between words instead of through one. The
     * recognizer's own rule3 stays the fallback when no quiet point arrives.
     */
    private fun quietCutDue(): Boolean {
        val cap = capSeconds ?: return false
        val opensAt = ((cap - QuietCut.LOOKBACK_SECONDS) * SAMPLE_RATE).toLong()
        return segmentSamples >= opensAt && QuietCut.isCutPoint(recentEnergies.toList())
    }

    /**
     * Where the in-progress segment starts on the session clock: the origin
     * plus every sample fed before this segment's first one.
     */
    private fun segmentBase(): Float = clockOrigin + (fedSamples - segmentSamples).toFloat() / SAMPLE_RATE

    /**
     * The session clock now: the origin plus every sample fed since [reset] or
     * [seed]. The live diarization ring is placed here, so its runs share the
     * word timeline even after a carried restart moved the origin.
     */
    @Synchronized
    override fun sessionSeconds(): Float = clockOrigin + fedSamples.toFloat() / SAMPLE_RATE

    /**
     * The words of one result, moved from the current segment's clock onto the
     * session clock, so the whole ledger shares one timeline.
     */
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

    /**
     * Replaces the last finalized segment's raw text with [revised] and returns
     * the new normalized tail to type, or null when no endpoint is pending or
     * the revised text is empty. The session keeps the surrounding transcript,
     * so the revision is cased in context and later partials continue after it.
     * [words] is the offline result's timeline; a null or empty list keeps the
     * streaming words, whose times still describe the same audio.
     *
     * Called on the sender thread only after the link still holds the draft
     * open for a rewrite; [feed] runs on the audio thread, so both are
     * synchronized.
     */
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

    /**
     * The committed text plus the in-progress partial, one space between, in
     * natural case. [CaseNormalizer] runs here — the one place the recognizer
     * result becomes state — so this transcript and [currentSegment] agree.
     */
    @Synchronized
    fun display(): String = CaseNormalizer.normalize(joined(committed, partial)).trim()

    /**
     * The text since the last endpoint, including the space that separates it
     * from the committed text, so concatenating segments rebuilds the display.
     * Normalizing the whole text and dropping the already-normalized committed
     * prefix keeps this segment's case identical to its tail in [display].
     */
    private fun currentSegment(): String =
        if (committed.isEmpty()) {
            display()
        } else {
            val full = joined(committed, partial)
            CaseNormalizer.normalize(full).removePrefix(CaseNormalizer.normalize(committed))
        }

    /**
     * Joins [committed] and [partial] with exactly one separating space, whether
     * or not the recognizer already opens its partial with one.
     */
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

    /**
     * Forgets every recognized word and resets the stream, so the next feed
     * starts a new session at an empty transcript. Called by the Clear control,
     * which abandons the current utterance without stopping dictation.
     */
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

    /**
     * Drops the in-progress segment without touching the committed text, so the
     * next utterance appends after the last finalized boundary instead of
     * retyping the deleted words. Called by the Undo control after the host has
     * backspaced the segment. The native stream is reset; its next result
     * becomes the new partial, and the session clock keeps running over the
     * dropped audio so later words stay in real order.
     */
    @Synchronized
    override fun discardSegment() {
        recognizer.reset(stream)
        partial = ""
        lastEndpointPartial = ""
        ledger.discard()
        segmentSamples = 0
        recentEnergies.clear()
    }

    /**
     * Seeds the committed text of a recognizer rebuilt for a link-only restart,
     * so [display] continues the transcript on screen instead of starting at the
     * empty default. [words] is the timeline that came with it, so the labels
     * survive the restart too. The next partial appends a new segment after it,
     * and the service drops the segment it already typed, so the host is not
     * retyped. The native stream is untouched: its first result becomes the new
     * partial.
     */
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

/**
 * The language a multilingual NeMo transducer stream is told to decode, or
 * null to leave the option unset and let the model auto-detect.
 *
 * The five tags are the ones the catalog entry declares. The encoder's
 * `prompt_dictionary` metadata carries a bare key for each — `en` 0, `ru` 11,
 * `de` 9, `fr` 8, `es` 3 — so the tag is already the locale and no expansion
 * is needed. `es` resolves to the model's generic Spanish (3), not `es-ES`
 * (2), which is the model's own choice for a request that names no region.
 * Anything else stays unset: sherpa logs an unsupported language and falls
 * back to `auto` (101) anyway, so the app does not guess.
 */
internal fun nemotronLocale(language: Language?): String? = language?.tag?.takeIf { it in NEMOTRON_LANGUAGES }

/** The tags [nemotronLocale] passes through; the catalog entry's coverage. */
internal val NEMOTRON_LANGUAGES: Set<String> = setOf("en", "ru", "de", "fr", "es")
