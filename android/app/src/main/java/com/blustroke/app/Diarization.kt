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

/** One speaker run inside one segment, on that segment's clock, mapped to the session's speaker number. */
data class SpeakerRun(
    val startSeconds: Float,
    val endSeconds: Float,
    val speaker: Int?,
)

/** This run moved onto a timeline that starts [seconds] later. */
internal fun SpeakerRun.shifted(seconds: Float): SpeakerRun = copy(startSeconds = startSeconds + seconds, endSeconds = endSeconds + seconds)

const val LABEL_GAP_SECONDS: Float = 0.25f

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

class SpeakerBook(
    private val cap: Int,
    private val matchThreshold: Float = MATCH_THRESHOLD,
    private val holdWindows: Int = HOLD_WINDOWS,
) {
    companion object {
        /** Cosine similarity at or above which a voice joins a speaker. */
        const val MATCH_THRESHOLD: Float = 0.5f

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

        private const val STREAM_MATCH_FLOOR: Float = 0.3f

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

    override fun segmentRuns(samples: FloatArray): List<SpeakerRun> = namedRuns(samples, logMapping = false)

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

    override fun provisional(samples: FloatArray): Int? {
        if (!isSpeech(samples)) {
            return null
        }
        return embed(samples)?.let(book::assignProvisional)
    }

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

interface Diarizer {
    fun process(samples: FloatArray): List<SpeakerRun>

    fun segmentRuns(samples: FloatArray): List<SpeakerRun> = process(samples)

    fun speechRegions(samples: FloatArray): List<SpeakerRun> = emptyList()

    fun segment(samples: FloatArray): List<SpeakerRun> {
        val runs = segmentRuns(samples)
        return (runs + uncoveredSpeech(runs, speechRegions(samples))).sortedBy { it.startSeconds }
    }

    fun provisional(samples: FloatArray): Int? = null

    /** Forgets the session's speakers. Must not race a [process]. */
    fun reset()

    /** Releases the native models. Must not race a [process]. */
    fun release()
}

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
    @Volatile
    private var liveSink: (SpeakerRun) -> Unit = onLive

    /** Points the live callback at [sink]; called once per session. */
    fun setLiveSink(sink: (SpeakerRun) -> Unit) {
        liveSink = sink
    }

    companion object {
        private const val MIN_SAMPLES = SherpaSession.SAMPLE_RATE / 2

        const val WINDOW_SECONDS = 20f

        const val SESSION_WINDOW_SECONDS = 30f

        const val LIVE_WINDOW_SECONDS = 1.5f
        const val LIVE_HOP_SECONDS = 1f

        const val LIVE_MIN_RMS = 0.005f

        private const val SPLIT_TIMEOUT_SECONDS: Long = 15L

        /** One live hop in samples. */
        private val LIVE_HOP_SAMPLES = (LIVE_HOP_SECONDS * SherpaSession.SAMPLE_RATE).toInt()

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

    private val sequence = AtomicInteger(0)

    /** The audio of the segment in progress, kept while the mode is on. */
    private val segment = SegmentBuffer.forCap(segmentCap)

    private val recent = SessionAudio(WINDOW_SECONDS)

    /** The newest window waiting for the worker; a later one replaces it. */
    private val pending = AtomicReference<WindowRequest?>(null)

    private val draining = AtomicBoolean(false)

    private val liveAudio = SessionAudio(LIVE_WINDOW_SECONDS)

    private var liveSinceHop = 0L

    @Volatile
    private var liveOrigin = 0f

    private val pendingLive = AtomicReference<LiveRequest?>(null)

    private val drainingLive = AtomicBoolean(false)

    @Volatile
    private var closed = false

    private class WindowRequest(
        val samples: FloatArray,
        val offset: Float,
        val generation: Int,
        val onRuns: (Float, List<SpeakerRun>) -> Unit,
    )

    private class LiveRequest(
        val samples: FloatArray,
        val offset: Float,
        val generation: Int,
    )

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

    fun drop() {
        segment.clear()
    }

    fun invalidate() {
        segment.clear()
        recent.clear()
        sequence.incrementAndGet()
    }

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

    fun setLiveOrigin(seconds: Float) {
        liveOrigin = seconds
    }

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

    fun window(onRuns: (Float, List<SpeakerRun>) -> Unit): Boolean {
        if (closed || WINDOW_SECONDS <= 0f) {
            return false
        }
        val samples = recent.snapshot()
        if (samples.size < MIN_SAMPLES) {
            onLog("diarization: window too short; words kept unlabelled")
            return false
        }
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
            task.cancel(false)
            onLog("diarization: split timed out after ${splitTimeoutMillis}ms; whole-window decode")
            null
        } catch (failed: ExecutionException) {
            onWarn("diarization: split failed", failed)
            null
        }
    }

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
