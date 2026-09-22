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
import kotlin.math.min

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
    private val onLog: (String) -> Unit,
) {
    companion object {
        const val SAMPLE_RATE: Int = 16000

        /**
         * Longest a single segment may run before the recognizer must close it.
         * rule3 fires an endpoint after this many seconds even with no silence,
         * so a segment stays a small fraction of [com.blustroke.proto.MAX_TEXT_LEN]
         * at any realistic speaking rate; an unbroken sentence can no longer
         * grow into the frame limit.
         */
        const val MAX_SEGMENT_SECONDS: Float = 10.0f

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
         * [HOTWORDS_SCORE].
         */
        fun build(
            modelDir: File,
            entry: ModelEntry,
            decoding: DecodingMode = DecodingMode.GREEDY,
            hotwords: List<Hotword> = emptyList(),
            hotwordVocab: File? = null,
            onLog: (String) -> Unit = {},
        ): SherpaSession {
            val byRole = entry.files.associateBy { it.role }

            fun path(role: String): String {
                val file = byRole[role] ?: error("model catalog has no $role entry")
                val onDevice = File(modelDir, file.name)
                require(onDevice.isFile) { "missing model file: ${file.name}" }
                return onDevice.absolutePath
            }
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
                            path = ::path,
                        ),
                    endpointConfig =
                        EndpointConfig(
                            rule3 = EndpointRule(false, 0.0f, MAX_SEGMENT_SECONDS),
                        ),
                    enableEndpoint = true,
                    decodingMethod = method,
                    maxActivePaths = activePaths,
                    hotwordsScore = HOTWORDS_SCORE,
                )
            val start = SystemClock.elapsedRealtime()
            val recognizer = OnlineRecognizer(config = config)
            onLog(
                "recognizer ready in ${SystemClock.elapsedRealtime() - start}ms" +
                    " ($method${if (bias) ", hotwords ${hotwords.size}" else ""})",
            )
            return SherpaSession(recognizer, if (bias) hotwordStreamText(hotwords) else "", onLog)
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

                ModelFamily.WHISPER, ModelFamily.MOONSHINE, ModelFamily.SENSE_VOICE -> {
                    error("${family.label} is an offline family; build it with OfflineSession")
                }
            }
    }

    private val stream = recognizer.createStream(hotwords)
    private var committed = ""
    private var partial = ""

    /** The word timeline behind [committed] and [partial], in the same order. */
    private val ledger = WordLedger()

    /** Audio fed since the last endpoint, so the last word knows its end. */
    private var segmentSamples: Long = 0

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
     * before [CaseNormalizer] and any command stripping ran. A second pass
     * replaces exactly this tail, so the prefix keeps its meaning.
     */
    private var lastEndpointPartial = ""

    /** Feeds one 16 kHz mono chunk and returns the current recognition step. */
    @Synchronized
    fun feed(chunk: FloatArray): Recognition {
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
        if (recognizer.isEndpoint(stream)) {
            val segment = currentSegment()
            val raw = partial.trim()
            committed = joined(committed, raw).trim()
            lastEndpointPartial = raw
            val closing = ledger.commit(segmentBase())
            recognizer.reset(stream)
            partial = ""
            segmentSamples = 0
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

    /** The word timeline behind [display], for the caller that renders it. */
    @Synchronized
    fun displayWords(): List<RecognizedWord> = ledger.display()

    /**
     * Labels the finalized segment [index] with [runs] and returns the whole
     * timeline; null when that segment is no longer in the transcript (a
     * Clear, an Undo, or a pass from an earlier session), so the caller drops
     * the late result instead of colouring another speaker's words. A pass
     * that finishes after a newer segment committed still labels its own.
     */
    @Synchronized
    fun labelSegment(
        index: Long,
        runs: List<SpeakerRun>,
    ): List<RecognizedWord>? = if (ledger.label(index, runs)) ledger.display() else null

    /**
     * Colours the in-progress segment from one live provisional run and returns
     * the whole timeline, so the screen recolors while the words are still
     * arriving. The run is dropped with the segment at the endpoint, when the
     * accurate pass takes over. Called on the diarization worker, so [feed] on
     * the audio thread and this stay synchronized.
     */
    @Synchronized
    fun labelLive(run: SpeakerRun): List<RecognizedWord> {
        ledger.addLiveRun(run)
        return ledger.display()
    }

    /**
     * Relabels every segment from a whole-session pass whose [runs] are on the
     * session clock and returns the whole timeline; null when there is nothing
     * to label. Used by the on-demand re-diarization, which replaces the
     * segment-by-segment labels with the chosen engine's session-global ones.
     */
    @Synchronized
    fun relabelSession(runs: List<SpeakerRun>): List<RecognizedWord>? = ledger.labelAll(runs)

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
    fun sessionSeconds(): Float = clockOrigin + fedSamples.toFloat() / SAMPLE_RATE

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
    fun reset() {
        recognizer.reset(stream)
        committed = ""
        partial = ""
        lastEndpointPartial = ""
        ledger.reset()
        segmentSamples = 0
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
    fun discardSegment() {
        recognizer.reset(stream)
        partial = ""
        lastEndpointPartial = ""
        ledger.discard()
        segmentSamples = 0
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
    fun seed(
        transcript: String,
        words: List<RecognizedWord> = emptyList(),
    ) {
        committed = transcript.trim()
        partial = ""
        lastEndpointPartial = ""
        ledger.seed(words)
        segmentSamples = 0
        fedSamples = 0
        clockOrigin = words.maxOfOrNull { it.endSeconds } ?: 0f
    }

    /** Flushes the stream and returns the final text. */
    @Synchronized
    fun finish(): String {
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
    fun release() {
        stream.release()
        recognizer.release()
    }
}

/** Reads 16-bit PCM WAV files and resamples them, for the measurement path. */
object WavAudio {
    /** Decodes [file] to mono floats and its sample rate. */
    fun read(file: File): Pair<FloatArray, Int> {
        val bytes = file.readBytes()
        val buffer =
            java.nio.ByteBuffer
                .wrap(bytes)
                .order(java.nio.ByteOrder.LITTLE_ENDIAN)
        require(bytes.size > 44 && buffer.getInt(0) == 0x46464952) { "not a RIFF file" }
        var pos = 12
        var sampleRate = 0
        var bits = 16
        var channels = 1
        var dataOffset = -1
        var dataLen = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val size = buffer.getInt(pos + 4)
            val body = pos + 8
            when (id) {
                "fmt " -> {
                    channels = buffer.getShort(body + 2).toInt()
                    sampleRate = buffer.getInt(body + 4)
                    bits = buffer.getShort(body + 14).toInt()
                }

                "data" -> {
                    dataOffset = body
                    dataLen = min(size, bytes.size - body)
                }
            }
            pos = body + size + (size and 1)
        }
        require(dataOffset >= 0) { "no data chunk" }
        require(bits == 16) { "only 16-bit PCM supported, got $bits" }
        val frames = dataLen / 2 / channels
        val out = FloatArray(frames)
        for (i in 0 until frames) {
            var acc = 0f
            for (c in 0 until channels) {
                val sample = buffer.getShort(dataOffset + (i * channels + c) * 2)
                acc += sample / 32768f
            }
            out[i] = acc / channels
        }
        return out to sampleRate
    }

    /** Linearly resamples [input] from one rate to another. */
    fun resample(
        input: FloatArray,
        from: Int,
        to: Int,
    ): FloatArray {
        if (from == to || input.isEmpty()) return input
        val out = FloatArray((input.size.toLong() * to / from).toInt())
        for (i in out.indices) {
            val pos = i.toDouble() * from / to
            val lo = pos.toInt()
            val hi = min(lo + 1, input.size - 1)
            val frac = (pos - lo).toFloat()
            out[i] = input[lo] * (1 - frac) + input[hi] * frac
        }
        return out
    }
}
