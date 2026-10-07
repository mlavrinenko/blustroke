package com.blustroke.app

import com.k2fsa.sherpa.onnx.FastClusteringConfig
import com.k2fsa.sherpa.onnx.OfflineSpeakerDiarization
import com.k2fsa.sherpa.onnx.OfflineSpeakerDiarizationConfig
import com.k2fsa.sherpa.onnx.OfflineSpeakerDiarizationSegment
import com.k2fsa.sherpa.onnx.OfflineSpeakerSegmentationModelConfig
import com.k2fsa.sherpa.onnx.OfflineSpeakerSegmentationPyannoteModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * One speaker run inside one segment, on that segment's clock: the diarizer's
 * local speaker already mapped to the session's speaker number. A local voice
 * the session cannot name produces no run, so its words stay unlabelled. A
 * null [speaker] marks a gap run: speech the diarizer's own runs do not cover,
 * decoded once by a split but never guessed onto a voice.
 */
data class SpeakerRun(
    val startSeconds: Float,
    val endSeconds: Float,
    val speaker: Int?,
)

/** This run moved onto a timeline that starts [seconds] later. */
internal fun SpeakerRun.shifted(seconds: Float): SpeakerRun = copy(startSeconds = startSeconds + seconds, endSeconds = endSeconds + seconds)

/**
 * How far outside a word's span a run still claims it. The segmentation is
 * quantised to its own window grid, so a word clipped at a run edge would
 * otherwise fall between two runs and lose its colour. This is an edge
 * tolerance only: a word in a wider gap is never guessed onto a run.
 */
const val LABEL_GAP_SECONDS: Float = 0.25f

/**
 * The speaker whose run overlaps [word] most; a word in a short gap falls
 * back to the nearest run edge within [LABEL_GAP_SECONDS]. Null when no run is
 * close enough. The runs are the attribution authority: a word between runs is
 * never guessed onto a dominant speaker, and a null-speaker gap run wins its
 * own stretch, so gap speech stays unlabelled.
 */
fun speakerAt(
    word: RecognizedWord,
    runs: List<SpeakerRun>,
): Int? {
    var best: SpeakerRun? = null
    var overlap = 0f
    for (run in runs) {
        val covered = min(run.endSeconds, word.endSeconds) - max(run.startSeconds, word.startSeconds)
        if (covered > overlap) {
            best = run
            overlap = covered
        }
    }
    if (best != null) {
        return best.speaker
    }
    var nearest: SpeakerRun? = null
    var gap = Float.MAX_VALUE
    for (run in runs) {
        val distance = max(run.startSeconds - word.endSeconds, word.startSeconds - run.endSeconds)
        if (distance in 0f..LABEL_GAP_SECONDS && distance < gap) {
            nearest = run
            gap = distance
        }
    }
    return nearest?.speaker
}

/**
 * [words] with each word labelled from [runs]. A word the concurrence covers
 * at least as much as its single best run is marked [RecognizedWord.overlap]
 * and keeps no speaker: simultaneous speech is never guessed onto one voice.
 * A word one run covers more than the concurrence keeps that run's speaker, so
 * a word mostly inside one voice is not blanked by the sliver of an adjacent
 * overlap. Every other word takes the run that covers it, and a word no run
 * claims keeps the label an earlier pass (or the live layer) gave it, so a
 * pass that cannot hear a quiet word — pyannote finds no run for it — never
 * blanks a colour it already had. A null-speaker gap run counts as claiming
 * its word, which therefore stays unlabelled: gap speech is decoded, never
 * attributed.
 */
fun labelWords(
    words: List<RecognizedWord>,
    runs: List<SpeakerRun>,
): List<RecognizedWord> {
    if (runs.isEmpty()) {
        return words
    }
    val concurrent = overlapSpans(runs)
    return words.map { word ->
        val best = bestCoveringRun(word, runs)
        if (best != null && concurrentCoverage(word, concurrent) >= best.second) {
            word.copy(speaker = null, overlap = true)
        } else {
            val speaker = best?.first?.speaker ?: speakerAt(word, runs)
            if (speaker != null) word.copy(speaker = speaker, overlap = false) else word
        }
    }
}

/**
 * [regions] with every stretch [runs] already cover cut out, so no sample is
 * decoded twice. Each returned run carries the region's null speaker: a piece
 * of speech the diarizer's segmentation missed. A region fully inside a run
 * yields nothing. Times are on the region's clock.
 */
internal fun uncoveredSpeech(
    runs: List<SpeakerRun>,
    regions: List<SpeakerRun>,
): List<SpeakerRun> {
    val cuts = runs.filter { it.endSeconds > it.startSeconds }
    val pieces = mutableListOf<SpeakerRun>()
    for (region in regions) {
        if (region.endSeconds <= region.startSeconds) {
            continue
        }
        var remaining = listOf(region)
        for (run in cuts) {
            remaining = remaining.flatMap { piece -> cut(piece, run) }
        }
        pieces.addAll(remaining)
    }
    return pieces.sortedBy { it.startSeconds }
}

/** [piece] split around [run]: the stretches the run does not cover. */
private fun cut(
    piece: SpeakerRun,
    run: SpeakerRun,
): List<SpeakerRun> {
    if (run.endSeconds <= piece.startSeconds || run.startSeconds >= piece.endSeconds) {
        return listOf(piece)
    }
    val pieces = mutableListOf<SpeakerRun>()
    if (run.startSeconds > piece.startSeconds) {
        pieces.add(piece.copy(endSeconds = run.startSeconds))
    }
    if (run.endSeconds < piece.endSeconds) {
        pieces.add(piece.copy(startSeconds = run.endSeconds))
    }
    return pieces
}

/**
 * The run covering the largest span of [word] and the seconds it covers, or
 * null when no run covers the word at all. The speaker of a word the
 * concurrence does not dominate comes from here.
 */
private fun bestCoveringRun(
    word: RecognizedWord,
    runs: List<SpeakerRun>,
): Pair<SpeakerRun, Float>? {
    var best: SpeakerRun? = null
    var covered = 0f
    for (run in runs) {
        val seconds = coveredSeconds(word.startSeconds, word.endSeconds, run.startSeconds, run.endSeconds)
        if (seconds > covered) {
            best = run
            covered = seconds
        }
    }
    return best?.let { it to covered }
}

/** How many seconds of [word] the [spans] cover in total. */
private fun concurrentCoverage(
    word: RecognizedWord,
    spans: List<OverlapSpan>,
): Float {
    var covered = 0f
    for (span in spans) {
        covered += coveredSeconds(word.startSeconds, word.endSeconds, span.startSeconds, span.endSeconds)
    }
    return covered
}

/** The seconds `[leftStart, leftEnd)` and `[rightStart, rightEnd)` share. */
private fun coveredSeconds(
    leftStart: Float,
    leftEnd: Float,
    rightStart: Float,
    rightEnd: Float,
): Float = max(0f, min(leftEnd, rightEnd) - max(leftStart, rightStart))

/**
 * The session's speaker set: one running centroid per speaker, matched by
 * cosine similarity. A voice at or above [matchThreshold] joins its speaker; a
 * voice with no resemblance takes the next number while [cap] has room, and
 * past the cap even a stranger is folded into its nearest speaker instead of
 * overflowing the palette. There is no weak-join band: a voice below the match
 * threshold is a different speaker, not a doubtful version of an existing one.
 *
 * The same book serves the offline pass through [assign] and the live layer
 * through [assignProvisional], so a provisional number is the one the accurate
 * pass goes on to use. The provisional path holds a new voice for
 * [holdWindows] consecutive windows before it names it, because one live
 * window can be a turn boundary or a noise burst; an offline pass names it at
 * once, since pyannote has already segmented it.
 *
 * Kept pure and free of Android and JNI, so the numbering rules are pinned by
 * JVM tests; the native extractor only supplies the embeddings.
 */
class SpeakerBook(
    private val cap: Int,
    private val matchThreshold: Float = MATCH_THRESHOLD,
    private val holdWindows: Int = HOLD_WINDOWS,
) {
    companion object {
        /** Cosine similarity at or above which a voice joins a speaker. */
        const val MATCH_THRESHOLD: Float = 0.5f

        /**
         * Provisional windows a new voice must match before it is named. Two
         * windows at the live cadence is about two and a half seconds.
         */
        const val HOLD_WINDOWS: Int = 2
    }

    /** A new voice waiting out its hold: the running mean and its supports. */
    private class Pending(
        val centroid: FloatArray,
        val count: Int,
    )

    private val centroids = LinkedHashMap<Int, FloatArray>()
    private val counts = HashMap<Int, Int>()
    private var pending: Pending? = null

    /** How many session speakers have been named. */
    val size: Int
        get() = centroids.size

    /** The session speaker for [embedding], or null for a degenerate vector. */
    fun assign(embedding: FloatArray): Int? {
        val unit = normalize(embedding) ?: return null
        pending = null
        val best = nearest(unit)
        val speaker =
            when {
                best == null -> newSpeaker(unit)
                best.second >= matchThreshold -> best.first
                centroids.size < cap -> newSpeaker(unit)
                else -> best.first
            }
        absorb(speaker, unit)
        return speaker
    }

    /**
     * The session speaker for one live window, or null while a new voice is
     * still held. A match to an existing centroid is named at once; any other
     * voice, the session's first included, must repeat on [holdWindows]
     * consecutive windows before it opens a speaker, so a room-tone window
     * before the first word cannot take a cap slot and force a real voice to
     * fold. Past the cap a stranger folds into its nearest speaker, as the
     * offline path does, so the palette never overflows.
     *
     * A match does not absorb the window: a 1.5 s window on a turn boundary is
     * a mix of two voices, and folding it into the speaker would drag that
     * centroid across and merge the voices the accurate pass keeps apart. Only
     * the offline pass, which embeds whole runs, refines a centroid.
     */
    fun assignProvisional(embedding: FloatArray): Int? {
        val unit = normalize(embedding) ?: return null
        val best = nearest(unit)
        if (best != null && best.second >= matchThreshold) {
            pending = null
            return best.first
        }
        if (centroids.size >= cap) {
            return best?.first
        }
        val candidate = pending
        if (candidate != null && cosine(candidate.centroid, unit) >= matchThreshold) {
            val count = candidate.count + 1
            val mean = mean(candidate.centroid, candidate.count, unit)
            return if (count >= holdWindows) {
                pending = null
                newSpeaker(mean)
            } else {
                pending = Pending(mean, count)
                null
            }
        }
        pending = Pending(unit, 1)
        return if (holdWindows <= 1) {
            pending = null
            newSpeaker(unit)
        } else {
            null
        }
    }

    /**
     * The speaker among [candidates] closest to [embedding] and its
     * similarity, or null when none has a centroid or the vector is
     * degenerate. The separated streams match this way instead of [assign]:
     * the overlap already names the two candidates, so a polluted stream must
     * neither mint a third speaker nor drag a centroid. Nothing is absorbed.
     */
    fun matchAmong(
        candidates: Collection<Int>,
        embedding: FloatArray,
    ): Pair<Int, Float>? {
        val unit = normalize(embedding) ?: return null
        return candidates
            .mapNotNull { id -> centroids[id]?.let { id to cosine(it, unit) } }
            .maxByOrNull { it.second }
    }

    /** Forgets every speaker; the next voice is Speaker 1 again. */
    fun reset() {
        centroids.clear()
        counts.clear()
        pending = null
    }

    /** The closest speaker to [unit] and its similarity, or null with none. */
    private fun nearest(unit: FloatArray): Pair<Int, Float>? =
        centroids.entries
            .map { it.key to cosine(it.value, unit) }
            .maxByOrNull { it.second }

    private fun newSpeaker(unit: FloatArray): Int {
        val id = centroids.size + 1
        centroids[id] = unit
        counts[id] = 1
        return id
    }

    /** The running mean of [centroid] over [count] supports and [unit]. */
    private fun mean(
        centroid: FloatArray,
        count: Int,
        unit: FloatArray,
    ): FloatArray {
        val next = FloatArray(centroid.size) { (centroid[it] * count + unit[it]) / (count + 1) }
        return normalize(next) ?: centroid
    }

    /** Folds [unit] into the speaker's running mean. */
    private fun absorb(
        id: Int,
        unit: FloatArray,
    ) {
        val count = counts[id] ?: 1
        centroids[id] = mean(centroids.getValue(id), count, unit)
        counts[id] = count + 1
    }
}

/**
 * The root mean square of [samples], the live gate's rough voicing test: a
 * window below the pass's floor is silence or room tone and never reaches the
 * embedding extractor.
 */
internal fun rms(samples: FloatArray): Float {
    if (samples.isEmpty()) {
        return 0f
    }
    var sum = 0.0
    for (sample in samples) {
        sum += sample.toDouble() * sample
    }
    return sqrt(sum / samples.size).toFloat()
}

private fun cosine(
    a: FloatArray,
    b: FloatArray,
): Float {
    val size = min(a.size, b.size)
    var dot = 0f
    var left = 0f
    var right = 0f
    for (i in 0 until size) {
        dot += a[i] * b[i]
        left += a[i] * a[i]
        right += b[i] * b[i]
    }
    val norm = sqrt(left) * sqrt(right)
    return if (norm <= 1e-6f) 0f else dot / norm
}

private fun normalize(v: FloatArray): FloatArray? {
    var sum = 0f
    for (value in v) {
        sum += value * value
    }
    if (sum <= 1e-6f) {
        return null
    }
    val norm = sqrt(sum)
    return FloatArray(v.size) { v[it] / norm }
}

/**
 * The native diarizer plus the session's speaker book: pyannote segmentation
 * finds a segment's voices, each voice is embedded by the second extractor
 * and matched against the book, and the result is runs on the segment's clock
 * with session-stable speaker numbers. When the bundle carries a Silero VAD,
 * the live path only embeds windows it calls speech.
 *
 * The vendored `OfflineSpeakerDiarization` clusters only the audio one call
 * sees, so its speaker indices are local and renumber per segment; the book
 * is what makes them stable across a session. [reset] clears it for Clear.
 */
class Diarization private constructor(
    private val diarizer: OfflineSpeakerDiarization,
    private val extractor: SpeakerEmbeddingExtractor,
    private val book: SpeakerBook,
    private val sampleRate: Int,
    private val vad: Vad? = null,
    private val onLog: (String) -> Unit = {},
    private val separator: Separator? = null,
) : Diarizer {
    companion object {
        /** Threads each ONNX session gets; the phone has cores to spare. */
        private const val THREADS: Int = 2

        /** Longest audio per local speaker used for one embedding. */
        private const val MAX_EMBED_SECONDS: Float = 6f

        /**
         * The similarity a separated stream must reach against one of the
         * overlap's two speakers. Below it the stream is a mix the separation
         * did not resolve, and the pyannote runs stay.
         */
        private const val STREAM_MATCH_FLOOR: Float = 0.3f

        /**
         * Builds the engine from one catalog [bundle]'s directory and tuning.
         * Throws when a model cannot load; the caller decides whether
         * dictation continues without diarization. A VAD that fails to load
         * only costs the live layer its gate, so it is logged and skipped.
         */
        fun build(
            dir: File,
            bundle: DiarizationBundle,
            cap: Int,
            onLog: (String) -> Unit = {},
            separator: Separator? = null,
        ): Diarization {
            val segmentation = File(dir, bundle.segmentation.name).absolutePath
            val embedding = File(dir, bundle.embedding.name).absolutePath
            val diarizer =
                OfflineSpeakerDiarization(
                    config =
                        OfflineSpeakerDiarizationConfig(
                            segmentation =
                                OfflineSpeakerSegmentationModelConfig(
                                    pyannote = OfflineSpeakerSegmentationPyannoteModelConfig(model = segmentation),
                                    numThreads = THREADS,
                                ),
                            embedding =
                                SpeakerEmbeddingExtractorConfig(
                                    model = embedding,
                                    numThreads = THREADS,
                                ),
                            clustering =
                                FastClusteringConfig(
                                    numClusters = -1,
                                    threshold = bundle.clusteringThreshold,
                                ),
                            minDurationOn = bundle.minDurationOn,
                            minDurationOff = bundle.minDurationOff,
                        ),
                )
            val extractor =
                SpeakerEmbeddingExtractor(
                    config = SpeakerEmbeddingExtractorConfig(model = embedding, numThreads = THREADS),
                )
            val vad =
                bundle.vad?.let { file ->
                    runCatching {
                        Vad(
                            config =
                                VadModelConfig(
                                    sileroVadModelConfig =
                                        SileroVadModelConfig(
                                            model = File(dir, file.name).absolutePath,
                                            threshold = bundle.vadThreshold,
                                        ),
                                ),
                        )
                    }.onFailure { onLog("diarization: VAD ${file.name} failed to load; live RMS gate only") }
                        .getOrNull()
                }
            return Diarization(
                diarizer = diarizer,
                extractor = extractor,
                book = SpeakerBook(cap, bundle.matchThreshold),
                sampleRate = diarizer.sampleRate(),
                vad = vad,
                onLog = onLog,
                separator = separator,
            )
        }
    }

    override fun process(samples: FloatArray): List<SpeakerRun> = separateOverlaps(samples, namedRuns(samples, logMapping = true))

    /**
     * The diarizer's own runs with session speakers, before [separateOverlaps]
     * replaces an overlap with attributed frames: what a decoder without token
     * times decodes. The split's call stays silent: [process], the pass that
     * owns the window, writes the one local-to-session mapping line, so a split
     * and the pass that follows it do not write it twice. See [Diarizer.segment].
     */
    override fun segmentRuns(samples: FloatArray): List<SpeakerRun> = namedRuns(samples, logMapping = false)

    /**
     * The bundle's silero regions for [samples], as null-speaker runs: speech
     * the pyannote segmentation may miss and a split must still decode. The
     * detector is stateful and shared with the live gate, so each span starts
     * it over as [isSpeech] does; a failure yields no regions, so a broken VAD
     * never blocks a decode.
     */
    override fun speechRegions(samples: FloatArray): List<SpeakerRun> {
        val detector = vad ?: return emptyList()
        return runCatching { detectSpeech(detector, samples) }
            .onFailure { onLog("diarization: VAD speech pass failed; gaps stay unlabelled") }
            .getOrDefault(emptyList())
    }

    /** One drained VAD pass over [samples], on the engine's clock. */
    private fun detectSpeech(
        detector: Vad,
        samples: FloatArray,
    ): List<SpeakerRun> {
        detector.reset()
        detector.acceptWaveform(samples)
        detector.flush()
        val regions = mutableListOf<SpeakerRun>()
        while (!detector.empty()) {
            val segment = detector.front()
            detector.pop()
            val start = segment.start.toFloat() / sampleRate
            val end = start + segment.samples.size.toFloat() / sampleRate
            if (end > start) {
                regions.add(SpeakerRun(start, end, null))
            }
        }
        return regions
    }

    /**
     * The native engine's runs named through the session book, in time order.
     * The engine's local ids are arbitrary, so the book is fed in time order:
     * whichever voice speaks first is Speaker 1 here, exactly as it was for the
     * live layer that numbered the same session. [logMapping] writes the one
     * local-to-session line.
     */
    private fun namedRuns(
        samples: FloatArray,
        logMapping: Boolean,
    ): List<SpeakerRun> {
        val runs = diarizer.process(samples)
        if (runs.isEmpty()) {
            return emptyList()
        }
        val groups = runs.groupBy { it.speaker }.entries.sortedBy { it.value.minOf { run -> run.start } }
        val named = HashMap<Int, Int?>()
        for ((local, group) in groups) {
            named[local] = embeddingFor(samples, group)?.let(book::assign)
        }
        if (logMapping) {
            onLog(
                "diarization: %d local speaker(s) -> %s".format(
                    named.size,
                    named.entries.sortedBy { it.key }.joinToString(",") { "${it.key}:${it.value ?: "-"}" },
                ),
            )
        }
        return runs.mapNotNull { run -> named[run.speaker]?.let { SpeakerRun(run.start, run.end, it) } }
    }

    /**
     * Replaces every overlap of two session speakers with runs read off the
     * separated streams: a short patch around the overlap is separated, each
     * stream embedded through the session book, and the patch's frames
     * attributed to the louder stream. A missing separator, a failed run, two
     * streams that map to one speaker, or frames no stream wins all keep the
     * pyannote runs, so the pass never colours worse than the max-overlap
     * guess. Off by default; nothing here runs while the switch is off.
     */
    private fun separateOverlaps(
        samples: FloatArray,
        runs: List<SpeakerRun>,
    ): List<SpeakerRun> {
        val separator = separator ?: return runs
        val patches = overlapPatches(runs).filter { patchInBounds(samples, it) }
        if (patches.isEmpty()) {
            return runs
        }
        var result = runs
        for (patch in patches) {
            val slice = slicePatch(samples, patch) ?: continue
            val startedAt = System.nanoTime()
            val streams =
                runCatching { separator.separate(slice) }
                    .onFailure { onLog("diarization: separation failed: ${it.message}") }
                    .getOrNull()
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
            if (streams == null || streams.size != 2) {
                continue
            }
            val first = streams[0].let { audio -> embed(audio)?.let { book.matchAmong(patch.speakers, it) } }
            val second = streams[1].let { audio -> embed(audio)?.let { book.matchAmong(patch.speakers, it) } }
            if (first == null || second == null || first.first == second.first || first.second < STREAM_MATCH_FLOOR ||
                second.second < STREAM_MATCH_FLOOR
            ) {
                onLog(
                    "diarization: streams at %.2fs matched %s and %s; runs kept".format(
                        patch.startSeconds,
                        first?.let { "%d (%.2f)".format(it.first, it.second) } ?: "-",
                        second?.let { "%d (%.2f)".format(it.first, it.second) } ?: "-",
                    ),
                )
                continue
            }
            result = attributedRuns(result, patch, streams, listOf(first.first, second.first))
            onLog(
                "diarization: separated %.2fs at %.2fs in %dms (RTF %.2f), streams %d (%.2f) and %d (%.2f)".format(
                    patch.seconds(),
                    patch.startSeconds,
                    elapsedMs,
                    elapsedMs / 1000.0 / patch.seconds(),
                    first.first,
                    first.second,
                    second.first,
                    second.second,
                ),
            )
        }
        return result
    }

    /**
     * The provisional speaker of one live window: the same extractor and the
     * same session book as [process], so a live number is the one the accurate
     * pass later uses. A window the bundle's Silero VAD does not call speech is
     * dropped before the extractor, and null is returned while the voice is
     * still held.
     */
    override fun provisional(samples: FloatArray): Int? {
        if (!isSpeech(samples)) {
            return null
        }
        return embed(samples)?.let(book::assignProvisional)
    }

    /**
     * Whether the live window holds speech. Without a VAD every window that
     * passed the pass's RMS floor counts as speech, exactly as before the gate.
     * The detector is stateful, so each window starts it over.
     */
    private fun isSpeech(samples: FloatArray): Boolean {
        val detector = vad ?: return true
        return runCatching {
            detector.reset()
            detector.acceptWaveform(samples)
            detector.isSpeechDetected()
        }.getOrDefault(true)
    }

    /** Drops the session's speakers, so Clear starts numbering at Speaker 1. */
    override fun reset() {
        book.reset()
    }

    override fun release() {
        runCatching { separator?.release() }
        runCatching { vad?.release() }
        runCatching { extractor.release() }
        runCatching { diarizer.release() }
    }

    /**
     * The embedding of one local speaker: each of its longest runs, up to
     * [MAX_EMBED_SECONDS] in total, is embedded separately and the unit
     * vectors are averaged. Concatenating the runs first would smear two
     * different acoustic conditions into one vector.
     */
    private fun embeddingFor(
        samples: FloatArray,
        runs: List<OfflineSpeakerDiarizationSegment>,
    ): FloatArray? {
        val embeddings =
            pickRuns(runs).mapNotNull { run ->
                slice(samples, run)?.let(::embed)
            }
        return averageEmbeddings(embeddings)
    }

    /** One run through the extractor, or null when the extractor is not ready. */
    private fun embed(audio: FloatArray): FloatArray? {
        val stream = extractor.createStream()
        return try {
            stream.acceptWaveform(audio, sampleRate)
            if (extractor.isReady(stream)) extractor.compute(stream) else null
        } finally {
            stream.release()
        }
    }

    /**
     * The longest runs of one local speaker, in time order, capped at
     * [MAX_EMBED_SECONDS].
     */
    private fun pickRuns(runs: List<OfflineSpeakerDiarizationSegment>): List<OfflineSpeakerDiarizationSegment> {
        val picked = mutableListOf<OfflineSpeakerDiarizationSegment>()
        var seconds = 0f
        for (run in runs.sortedByDescending { it.end - it.start }) {
            picked.add(run)
            seconds += run.end - run.start
            if (seconds >= MAX_EMBED_SECONDS) {
                break
            }
        }
        return picked.sortedBy { it.start }
    }

    /** One run's audio, or null when it maps to no samples. */
    private fun slice(
        samples: FloatArray,
        run: OfflineSpeakerDiarizationSegment,
    ): FloatArray? {
        val from = (run.start * sampleRate).toInt().coerceIn(0, samples.size)
        val to = (run.end * sampleRate).toInt().coerceIn(from, samples.size)
        return if (to > from) samples.copyOfRange(from, to) else null
    }
}

/**
 * The L2-normalized mean of [vectors], re-normalized; null when none is
 * usable. Averaging unit vectors is how sherpa's own speaker manager
 * aggregates several utterances of one voice.
 */
internal fun averageEmbeddings(vectors: List<FloatArray>): FloatArray? {
    if (vectors.isEmpty()) {
        return null
    }
    val size = vectors.minOf { it.size }
    if (size == 0) {
        return null
    }
    val sum = FloatArray(size)
    var used = 0
    for (vector in vectors) {
        val unit = normalize(vector) ?: continue
        for (i in 0 until size) {
            sum[i] += unit[i]
        }
        used++
    }
    return if (used == 0) null else normalize(sum)
}

/**
 * One diarizer as [DiarizationPass] uses it: the native engine in production,
 * a fake in the JVM tests, so the ordering rules need neither the models nor
 * the Android runtime.
 */
interface Diarizer {
    /**
     * Labels one slice of 16 kHz mono floats with session speakers: a
     * finalized segment, a rolling window, or a whole stored session. Every
     * caller maps through the same session book, so the numbering — and the
     * cap it enforces — is the same wherever the audio came from.
     */
    fun process(samples: FloatArray): List<SpeakerRun>

    /**
     * [process] without the separator's overlap resolution: the diarizer's own
     * utterance-scale runs, before the book names their voices. A decoder that
     * reports no token times decodes [segment]'s units; the separator's 50 ms
     * attributed frames are made for token times and are too short to
     * transcribe on their own. The default keeps a fake on [process].
     */
    fun segmentRuns(samples: FloatArray): List<SpeakerRun> = process(samples)

    /**
     * The speech regions of one span as null-speaker runs: the audio
     * [segmentRuns] may miss and a decoder without token times must still
     * transcribe. A bundle without a VAD returns none and keeps the runs-only
     * behavior; the default suits a fake.
     */
    fun speechRegions(samples: FloatArray): List<SpeakerRun> = emptyList()

    /**
     * [segmentRuns] plus every speech region no run covers, as null-speaker
     * runs, so a decoder without token times hears the runs and the speech
     * between them without reading any sample twice. A silent stretch carries
     * no region, so it makes no unit.
     */
    fun segment(samples: FloatArray): List<SpeakerRun> {
        val runs = segmentRuns(samples)
        return (runs + uncoveredSpeech(runs, speechRegions(samples))).sortedBy { it.startSeconds }
    }

    /**
     * The provisional speaker of one live window of 16 kHz mono floats, or
     * null while the window is silent or its voice is still held. The default
     * suits a fake; the real engine embeds the window through the same session
     * book as [process].
     */
    fun provisional(samples: FloatArray): Int? = null

    /** Forgets the session's speakers. Must not race a [process]. */
    fun reset()

    /** Releases the native models. Must not race a [process]. */
    fun release()
}

/**
 * The diarization pass over finalized segments: one diarizer, one worker
 * thread, the segment's audio and the ordering rules that keep a result off
 * words it did not hear.
 *
 * The service appends every captured chunk while the mode is on and submits
 * at the endpoint, tagged with the session's segment index; the session
 * labels exactly that segment, so a slow pass still colours its own words
 * after a newer one committed. The endpoint instead submits the last
 * [WINDOW_SECONDS] when the rolling window is on: a window replaces the one
 * still waiting, so the worker never queues a backlog, and its runs relabel
 * every word in the window. An [invalidate] from Undo or a [reset] from
 * Clear moves the generation, so a pass started before it skips itself before
 * processing and again before calling back. [close] queues the release behind
 * any in-flight process and lets the worker die.
 *
 * With [liveEnabled], [append] also feeds a 1.5 s live window to the worker
 * every second: the window is RMS-gated, embedded through the same session
 * book and handed to [onLive] as a provisional run, so the in-progress
 * segment's words get a speaker without a pyannote pass. Live windows replace
 * one another like the rolling window, so the worker never lags the audio, and
 * the layer is off by default — dictation then behaves exactly as it did.
 */
class DiarizationPass internal constructor(
    private val diarizer: Diarizer,
    private val clock: () -> Long,
    private val onLog: (String) -> Unit = {},
    private val onWarn: (String, Throwable?) -> Unit = { _, _ -> },
    private val engineFactory: (File, DiarizationBundle, Int) -> Diarizer? = { _, _, _ -> null },
    private val liveEnabled: Boolean = false,
    onLive: (SpeakerRun) -> Unit = {},
    segmentCap: SegmentCap = SegmentCap.TEN,
    private val splitTimeoutMillis: Long = SPLIT_TIMEOUT_SECONDS * 1000L,
) {
    /**
     * Where a live run goes. A warm pass outlives the service instance that
     * built it, so the current session points this at its own handler instead
     * of trusting the one frozen at build time.
     */
    @Volatile
    private var liveSink: (SpeakerRun) -> Unit = onLive

    /** Points the live callback at [sink]; called once per session. */
    fun setLiveSink(sink: (SpeakerRun) -> Unit) {
        liveSink = sink
    }

    companion object {
        /**
         * Shortest segment worth diarizing. The segmentation model works on
         * ten-second windows, so half a second is its practical floor; below
         * it the words simply stay unlabelled.
         */
        private const val MIN_SAMPLES = SherpaSession.SAMPLE_RATE / 2

        /**
         * The rolling window's length: the last twenty seconds of audio feed
         * each endpoint's pass, so a quiet or short turn borrows its
         * neighbours' context. Zero turns the window off and every segment is
         * diarized alone again.
         */
        const val WINDOW_SECONDS = 20f

        /**
         * A re-diarization window on the windowed path: long enough that the
         * engine sees several turns, short enough that one window's floats
         * stay a couple of MB whatever the session's length.
         */
        const val SESSION_WINDOW_SECONDS = 30f

        /**
         * A live window's length and the hop between windows: long enough for
         * a usable embedding, short enough that a voice is named within about
         * two seconds of speech.
         */
        const val LIVE_WINDOW_SECONDS = 1.5f
        const val LIVE_HOP_SECONDS = 1f

        /**
         * The live gate's voicing floor: a window quieter than this is room
         * tone and never reaches the extractor. Speech in a normal room sits
         * well above it.
         */
        const val LIVE_MIN_RMS = 0.005f

        /**
         * How long [split] waits for the worker before giving up. A window
         * pass at the measured RTF is seconds; past this the pass is wedged
         * and the caller's whole-window decode is the safer fallback.
         */
        private const val SPLIT_TIMEOUT_SECONDS: Long = 15L

        /** One live hop in samples. */
        private val LIVE_HOP_SAMPLES = (LIVE_HOP_SECONDS * SherpaSession.SAMPLE_RATE).toInt()

        /**
         * Builds the native diarizer for [bundle] in [dir], or returns null and
         * logs when it cannot load: dictation must not depend on it. [live]
         * turns on the provisional layer; the caller points its output with
         * [setLiveSink].
         */
        fun build(
            dir: File,
            bundle: DiarizationBundle,
            cap: Int,
            clock: () -> Long,
            onLog: (String) -> Unit,
            onWarn: (String, Throwable?) -> Unit,
            live: Boolean = false,
            segmentCap: SegmentCap = SegmentCap.TEN,
            separator: Separator? = null,
        ): DiarizationPass? {
            val engine =
                runCatching { Diarization.build(dir, bundle, cap, onLog, separator) }
                    .onFailure { onWarn("diarization: ${bundle.id} failed to load; continuing without", it) }
                    .getOrNull() ?: return null
            return DiarizationPass(engine, clock, onLog, onWarn, { dir, bundle, cap ->
                runCatching { Diarization.build(dir, bundle, cap, onLog) }
                    .onFailure { onWarn("diarization: ${bundle.id} failed to load; continuing without", it) }
                    .getOrNull()
            }, live, segmentCap = segmentCap)
        }
    }

    /** Runs diarizations serially, off the audio thread. */
    private val worker: ExecutorService =
        Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "blustroke-diar") }

    /**
     * The session generation; [invalidate] and [reset] move it so a pass
     * started before the change drops itself. A submission does not move it:
     * a slow pass still reports its own segment.
     */
    private val sequence = AtomicInteger(0)

    /** The audio of the segment in progress, kept while the mode is on. */
    private val segment = SegmentBuffer.forCap(segmentCap)

    /**
     * The last [WINDOW_SECONDS] of audio, the context a window pass sees; the
     * segment buffer beside it serves the window-off fallback.
     */
    private val recent = SessionAudio(WINDOW_SECONDS)

    /** The newest window waiting for the worker; a later one replaces it. */
    private val pending = AtomicReference<WindowRequest?>(null)

    /** True while a worker task drains [pending], so submissions never queue. */
    private val draining = AtomicBoolean(false)

    /** The last [LIVE_WINDOW_SECONDS] of audio feeding the live layer. */
    private val liveAudio = SessionAudio(LIVE_WINDOW_SECONDS)

    /** Samples appended since the last live window; the hop's pacing. */
    private var liveSinceHop = 0L

    /**
     * Where the live ring starts on the session clock; see [setLiveOrigin].
     * Written before the audio starts and read by the worker.
     */
    @Volatile
    private var liveOrigin = 0f

    /** The newest live window waiting for the worker; a later one replaces it. */
    private val pendingLive = AtomicReference<LiveRequest?>(null)

    /** True while a worker task drains [pendingLive], so live work never queues. */
    private val drainingLive = AtomicBoolean(false)

    @Volatile
    private var closed = false

    /** One window pass: its audio, its session-clock offset, its generation. */
    private class WindowRequest(
        val samples: FloatArray,
        val offset: Float,
        val generation: Int,
        val onRuns: (Float, List<SpeakerRun>) -> Unit,
    )

    /** One live pass: its window, its session-clock offset, its generation. */
    private class LiveRequest(
        val samples: FloatArray,
        val offset: Float,
        val generation: Int,
    )

    /** Keeps [chunk] for the segment in progress. */
    fun append(chunk: FloatArray) {
        if (closed) {
            return
        }
        segment.add(chunk)
        if (WINDOW_SECONDS > 0f) {
            recent.append(chunk)
        }
        if (liveEnabled) {
            liveAudio.append(chunk)
            liveSinceHop += chunk.size
            if (liveAudio.seconds() >= LIVE_WINDOW_SECONDS && liveSinceHop >= LIVE_HOP_SAMPLES) {
                liveSinceHop = 0
                publishLive()
            }
        }
    }

    /**
     * Forgets the segment in progress without diarizing it. The live ring is
     * kept: its offset follows the session clock, which an empty endpoint does
     * not move, and clearing it would misplace every later live run.
     */
    fun drop() {
        segment.clear()
    }

    /**
     * Forgets the segment and makes any in-flight pass stale, for an Undo that
     * removed the words a result would label. The speaker set is kept: the
     * remaining transcript still uses those numbers, and the session clock
     * keeps running over the dropped audio, so the live ring is kept too.
     */
    fun invalidate() {
        segment.clear()
        recent.clear()
        sequence.incrementAndGet()
    }

    /**
     * Forgets the segment, drops any in-flight result and forgets the speaker
     * set, for a Clear: the next words start a new session at Speaker 1, so the
     * live ring restarts on the session clock's own zero. The engine's reset
     * is queued behind any in-flight pass, so it cannot race one — a task
     * submitted after it runs after the book is clear.
     */
    fun reset() {
        invalidate()
        liveAudio.clear()
        liveSinceHop = 0
        liveOrigin = 0f
        runCatching {
            worker.execute {
                runCatching { diarizer.reset() }.onFailure { onWarn("diarization: reset failed", it) }
            }
        }.onFailure { onWarn("diarization: reset submit failed", it) }
    }

    /**
     * Where the live ring's audio starts on the session clock: zero for a fresh
     * session, the carried transcript's end for a link-only restart. Set once
     * per session before the first [append].
     */
    fun setLiveOrigin(seconds: Float) {
        liveOrigin = seconds
    }

    /**
     * Ends the segment and, when it is long enough, diarizes it on the worker
     * and hands the runs and the segment's [index] to [onRuns] there. A task
     * whose session generation moved (an Undo or a Clear) skips itself before
     * processing and again before calling back; a newer submission does not
     * cancel it, so a slow pass still labels its own segment. A too-short
     * segment logs and keeps the words unlabelled.
     */
    fun submit(
        index: Long,
        onRuns: (Long, List<SpeakerRun>) -> Unit,
    ) {
        if (closed) {
            return
        }
        val samples = segment.drain()
        if (samples.size < MIN_SAMPLES) {
            onLog("diarization: segment too short; words kept unlabelled")
            return
        }
        val generation = sequence.get()
        val seconds = samples.size.toDouble() / SherpaSession.SAMPLE_RATE
        runCatching {
            worker.execute {
                if (generation != sequence.get()) {
                    return@execute
                }
                val started = clock()
                val runs =
                    runCatching { diarizer.process(samples) }
                        .onFailure { onWarn("diarization failed", it) }
                        .getOrNull() ?: return@execute
                val elapsed = clock() - started
                if (generation != sequence.get()) {
                    return@execute
                }
                val speakers = runs.map { it.speaker }.distinct().size
                onLog(
                    "diarization: %.2fs audio in %dms (RTF %.2f), %d run(s), %d speaker(s)"
                        .format(seconds, elapsed, elapsed / 1000.0 / seconds, runs.size, speakers),
                )
                onRuns(index, runs)
            }
        }.onFailure { onWarn("diarization: submit failed", it) }
    }

    /**
     * Diarizes the last [WINDOW_SECONDS] on the worker and hands the runs and
     * the window's session-clock [offset] to [onRuns], so every word inside
     * the window is relabelled with the neighbours' context. A submission
     * replaces any window still waiting, so the worker never queues a backlog
     * and the newest window always wins. Returns false when the window is off,
     * closed or shorter than the diarizer's floor, letting the caller fall
     * back to the per-segment pass.
     */
    fun window(onRuns: (Float, List<SpeakerRun>) -> Unit): Boolean {
        if (closed || WINDOW_SECONDS <= 0f) {
            return false
        }
        val samples = recent.snapshot()
        if (samples.size < MIN_SAMPLES) {
            onLog("diarization: window too short; words kept unlabelled")
            return false
        }
        // The window replaces the segment pass, so its buffer is not needed.
        segment.drain()
        pending.set(WindowRequest(samples, recent.baseSeconds, sequence.get(), onRuns))
        if (draining.compareAndSet(false, true)) {
            runCatching { worker.execute(::drainWindows) }
                .onFailure {
                    onWarn("diarization: window submit failed", it)
                    draining.set(false)
                }
        }
        return true
    }

    /**
     * Runs the diarizer over one offline decode window synchronously on the
     * worker and returns its own runs plus the VAD speech they miss, so an
     * engine that reports no token times can decode each as its own unit.
     * [Diarizer.segment] rather than [Diarizer.process]: the separator's
     * frame-attributed patch is good under token times and too short to
     * transcribe on its own. The caller is an offline decode worker, never
     * this pass's worker, so the wait cannot deadlock. Null when the pass is
     * closed, the session generation moved, the wait timed out, the wait was
     * interrupted or the process failed, letting the caller fall back to one
     * whole-window decode. The wait is [splitTimeoutMillis], injectable so
     * tests drive it in milliseconds.
     */
    fun split(samples: FloatArray): List<SpeakerRun>? {
        if (closed) {
            return null
        }
        val generation = sequence.get()
        val task =
            runCatching {
                worker.submit<List<SpeakerRun>?> {
                    if (generation != sequence.get()) return@submit null
                    val runs = diarizer.segment(samples)
                    if (generation != sequence.get()) return@submit null
                    runs
                }
            }.onFailure { onWarn("diarization: split failed", it) }
                .getOrNull() ?: return null
        return try {
            task.get(splitTimeoutMillis, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            // The caller's thread keeps its interrupt: the wait ending early
            // is not this pass's business.
            Thread.currentThread().interrupt()
            task.cancel(false)
            onLog("diarization: split interrupted; whole-window decode")
            null
        } catch (_: TimeoutException) {
            // A timed-out wait is not a task that ran: drop it while it is
            // still queued, so a long session pass cannot leave a pile of
            // stale splits behind it. A call already inside the engine
            // cannot be stopped and finishes into nobody. The designed
            // fallback is the caller's whole-window decode, not a failure.
            task.cancel(false)
            onLog("diarization: split timed out after ${splitTimeoutMillis}ms; whole-window decode")
            null
        } catch (failed: ExecutionException) {
            onWarn("diarization: split failed", failed)
            null
        }
    }

    /** Processes the newest pending window until none is left; one task only. */
    private fun drainWindows() {
        while (true) {
            val request = pending.getAndSet(null)
            if (request == null) {
                draining.set(false)
                if (pending.get() != null && draining.compareAndSet(false, true)) {
                    continue
                }
                return
            }
            processWindow(request)
        }
    }

    /** One window pass: generation-guarded before and after the engine call. */
    private fun processWindow(request: WindowRequest) {
        if (request.generation != sequence.get()) {
            return
        }
        val started = clock()
        val runs =
            runCatching { diarizer.process(request.samples) }
                .onFailure { onWarn("diarization: window pass failed", it) }
                .getOrNull() ?: return
        val elapsed = clock() - started
        if (request.generation != sequence.get()) {
            return
        }
        val seconds = request.samples.size.toDouble() / SherpaSession.SAMPLE_RATE
        onLog(
            "diarization: window %.2fs at %.1fs in %dms (RTF %.2f), %d run(s), %d speaker(s)"
                .format(
                    seconds,
                    request.offset,
                    elapsed,
                    elapsed / 1000.0 / seconds,
                    runs.size,
                    runs.map { it.speaker }.distinct().size,
                ),
        )
        request.onRuns(request.offset, runs)
    }

    /**
     * Snapshots the current live window and schedules it unless it is too
     * quiet. A window replaces any still waiting, so the worker always embeds
     * the newest audio and never lags the microphone. Called from [append].
     */
    private fun publishLive() {
        if (closed) {
            return
        }
        val samples = liveAudio.snapshot()
        if (samples.size < MIN_SAMPLES || rms(samples) < LIVE_MIN_RMS) {
            return
        }
        pendingLive.set(LiveRequest(samples, liveOrigin + liveAudio.baseSeconds, sequence.get()))
        if (drainingLive.compareAndSet(false, true)) {
            runCatching { worker.execute(::drainLive) }
                .onFailure {
                    onWarn("diarization: live submit failed", it)
                    drainingLive.set(false)
                }
        }
    }

    /** Processes the newest pending live window until none is left; one task only. */
    private fun drainLive() {
        while (true) {
            val request = pendingLive.getAndSet(null)
            if (request == null) {
                drainingLive.set(false)
                if (pendingLive.get() != null && drainingLive.compareAndSet(false, true)) {
                    continue
                }
                return
            }
            processLive(request)
        }
    }

    /** One live pass: generation-guarded before and after the embedding. */
    private fun processLive(request: LiveRequest) {
        if (request.generation != sequence.get()) {
            return
        }
        val started = clock()
        val speaker =
            runCatching { diarizer.provisional(request.samples) }
                .onFailure { onWarn("diarization: live pass failed", it) }
                .getOrNull() ?: return
        val elapsed = clock() - started
        if (request.generation != sequence.get()) {
            return
        }
        val seconds = request.samples.size.toDouble() / SherpaSession.SAMPLE_RATE
        onLog(
            "diarization: live %.2fs at %.1fs in %dms (RTF %.2f), speaker %d"
                .format(seconds, request.offset, elapsed, elapsed / 1000.0 / seconds, speaker),
        )
        liveSink(SpeakerRun(request.offset, request.offset + seconds.toFloat(), speaker))
    }

    /**
     * Diarizes a whole stored session with [bundle] on the worker, building and
     * releasing an engine for it so the live one is untouched. The engine maps
     * the audio through its own [SpeakerBook], the same book and cap the live
     * pass uses, so a re-diarization numbers speakers the way dictation did
     * rather than trusting the engine's global clustering. [source] reads the
     * stored recording there too, so a large copy never blocks the caller; it
     * returns null when the audio cannot be read. [onRuns] receives runs on the
     * session clock; [onDone] always fires so the caller can clear its
     * progress. A generation moved by an Undo or a Clear drops the result.
     */
    fun session(
        dir: File,
        bundle: DiarizationBundle,
        cap: Int,
        source: () -> FloatArray?,
        onRuns: (List<SpeakerRun>) -> Unit,
        onDone: () -> Unit = {},
    ) {
        if (closed) {
            onDone()
            return
        }
        val generation = sequence.get()
        runCatching {
            worker.execute {
                val engine = engineFactory(dir, bundle, cap)
                if (engine == null) {
                    onDone()
                    return@execute
                }
                try {
                    if (generation != sequence.get()) {
                        return@execute
                    }
                    val samples =
                        runCatching { source() }
                            .onFailure { onWarn("diarization: session audio could not be read", it) }
                            .getOrNull()
                    if (samples == null || samples.isEmpty()) {
                        onWarn("diarization: session audio could not be read", null)
                        return@execute
                    }
                    val seconds = samples.size.toDouble() / SherpaSession.SAMPLE_RATE
                    val started = clock()
                    val runs =
                        runCatching { engine.process(samples) }
                            .onFailure { onWarn("diarization: session pass failed", it) }
                            .getOrNull() ?: return@execute
                    val elapsed = clock() - started
                    onLog(
                        "diarization: session %.2fs audio in %dms (RTF %.2f), %d run(s), %d speaker(s)"
                            .format(
                                seconds,
                                elapsed,
                                elapsed / 1000.0 / seconds,
                                runs.size,
                                runs.map { it.speaker }.distinct().size,
                            ),
                    )
                    if (generation != sequence.get()) {
                        return@execute
                    }
                    onRuns(runs)
                } finally {
                    runCatching { engine.release() }
                    onDone()
                }
            }
        }.onFailure {
            onWarn("diarization: session submit failed", it)
            onDone()
        }
    }

    /**
     * Re-diarizes a stored session too large to hold in one copy: [windows]
     * are read one at a time on the worker and run through a freshly built
     * engine's session book, so the speakers keep their numbers across
     * windows. The runs accumulate on the session clock and go out as one
     * union when the whole recording is done, so [onRuns] relabels end to end
     * exactly as the one-pass form does. [totalSamples] is the recording as it
     * was when the pass was asked for: the loop stops there, so audio the
     * microphone appends during the pass is not chased, and [onProgress]
     * reports the fraction read. A generation moved by an Undo or a Clear, a
     * read failure or an engine failure drops the union; the source and the
     * engine are always released and [onDone] always fires. One window is held
     * at a time, so the pass's peak does not grow with the recording.
     */
    internal fun sessionWindows(
        dir: File,
        bundle: DiarizationBundle,
        cap: Int,
        windows: AudioWindows,
        totalSamples: Long,
        onRuns: (List<SpeakerRun>) -> Unit,
        onProgress: (Float) -> Unit = {},
        onDone: () -> Unit = {},
    ) {
        if (closed) {
            runCatching { windows.close() }
            onDone()
            return
        }
        val generation = sequence.get()
        runCatching {
            worker.execute {
                val engine = engineFactory(dir, bundle, cap)
                if (engine == null) {
                    runCatching { windows.close() }
                    onDone()
                    return@execute
                }
                try {
                    val all = ArrayList<SpeakerRun>()
                    var done = 0L
                    var complete = true
                    val started = clock()
                    while (true) {
                        if (totalSamples > 0 && done >= totalSamples) {
                            break
                        }
                        val read = runCatching { windows.next() }
                        read.exceptionOrNull()?.let {
                            onWarn("diarization: reading the session failed", it)
                            complete = false
                        }
                        val window = read.getOrNull() ?: break
                        if (generation != sequence.get()) {
                            complete = false
                            break
                        }
                        val offset = done.toFloat() / SherpaSession.SAMPLE_RATE
                        done += window.size
                        val runs =
                            runCatching { engine.process(window) }
                                .onFailure { onWarn("diarization: window pass failed", it) }
                                .getOrNull()
                        if (runs == null || generation != sequence.get()) {
                            complete = false
                            break
                        }
                        all.addAll(if (offset == 0f) runs else runs.map { it.shifted(offset) })
                        if (totalSamples > 0) {
                            onProgress((done.toFloat() / totalSamples).coerceIn(0f, 1f))
                        }
                    }
                    val seconds = done.toDouble() / SherpaSession.SAMPLE_RATE
                    if (seconds > 0.0) {
                        val elapsed = clock() - started
                        onLog(
                            "diarization: windowed session %.2fs audio in %dms (RTF %.2f), %d run(s)"
                                .format(seconds, elapsed, elapsed / 1000.0 / seconds, all.size),
                        )
                    }
                    if (complete) {
                        onRuns(all)
                    }
                } finally {
                    runCatching { windows.close() }
                    runCatching { engine.release() }
                    onDone()
                }
            }
        }.onFailure {
            onWarn("diarization: session submit failed", it)
            runCatching { windows.close() }
            onDone()
        }
    }

    /**
     * Queues the diarizer's release behind any in-flight process, then lets
     * the worker die: this call is not blocked by the process, and no result
     * is delivered after it.
     */
    fun close() {
        if (closed) {
            return
        }
        closed = true
        invalidate()
        runCatching { worker.execute { diarizer.release() } }
        worker.shutdown()
    }
}
