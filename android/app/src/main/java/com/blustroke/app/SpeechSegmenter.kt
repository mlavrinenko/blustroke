package com.blustroke.app

import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.SpeechSegment
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File

/**
 * The voice-activity seam [SpeechSegmenter] runs on: sherpa's [Vad] in the
 * app, a scripted fake in the JVM tests, so the windowing rules need neither
 * the native silero model nor an Android runtime.
 *
 * [maxSpeechDuration] is the longest one speech run may hold before the
 * detector must close it — the offline face of [SegmentCap], set at build time
 * from the same choice the streaming path uses. The rest mirrors [Vad]: accept
 * 16 kHz mono audio, ask whether a voice is in progress and whether a closed
 * segment is waiting, take and pop it, force the in-progress segment out, and
 * start over ([reset]). [release] frees the native detector.
 */
interface SpeechDetector {
    /** The longest the detector buffers one speech run before closing it. */
    val maxSpeechDuration: Float

    /** Feeds one chunk of 16 kHz mono floats; any length is accepted. */
    fun acceptWaveform(samples: FloatArray)

    /** Whether a voice is in progress right now. */
    fun isSpeechDetected(): Boolean

    /** Whether a closed speech segment is waiting in the queue. */
    fun empty(): Boolean

    /** The oldest closed segment; only valid while [empty] is false. */
    fun front(): SpeechSegment

    /** Removes the segment [front] returned. */
    fun pop()

    /** Closes the in-progress segment, so a tail is never lost on stop. */
    fun flush()

    /** Forgets the in-progress segment and every queued one. */
    fun reset()

    /** Releases the native detector. Must not race a feed. */
    fun release()
}

/**
 * The production detector: sherpa's silero [Vad], configured and wrapped so
 * the segmenter sees only the seam. [SegmentCap.UNTIL_PAUSE] has no seconds,
 * so the detector gets [SherpaSession.NO_SEGMENT_CAP_SECONDS]: it then closes
 * on silence alone, and the segmenter's hard cut never arrives.
 *
 * Built off the audio thread from the pinned silero file the caller resolved;
 * a model that cannot load logs and yields null, because dictation must not
 * depend on the VAD.
 */
internal class SherpaSpeechDetector private constructor(
    private val vad: Vad,
    override val maxSpeechDuration: Float,
) : SpeechDetector {
    companion object {
        /** Builds the detector for one [cap], or null and a warning. */
        fun build(
            modelFile: File,
            cap: SegmentCap,
            onWarn: (String, Throwable?) -> Unit = { _, _ -> },
        ): SherpaSpeechDetector? {
            val capSeconds = cap.seconds ?: SherpaSession.NO_SEGMENT_CAP_SECONDS
            val vad =
                runCatching {
                    Vad(
                        config =
                            VadModelConfig(
                                sileroVadModelConfig =
                                    SileroVadModelConfig(
                                        model = modelFile.absolutePath,
                                        maxSpeechDuration = capSeconds,
                                    ),
                            ),
                    )
                }.onFailure { onWarn("segmenter: ${modelFile.name} failed to load; continuing without VAD", it) }
                    .getOrNull() ?: return null
            return SherpaSpeechDetector(vad, capSeconds)
        }
    }

    override fun acceptWaveform(samples: FloatArray) = vad.acceptWaveform(samples)

    override fun isSpeechDetected(): Boolean = vad.isSpeechDetected()

    override fun empty(): Boolean = vad.empty()

    override fun front(): SpeechSegment = vad.front()

    override fun pop() = vad.pop()

    override fun flush() = vad.flush()

    override fun reset() = vad.reset()

    override fun release() = vad.release()
}

/**
 * The offline fallback when no silero model is installed: it calls every chunk
 * speech and only ever closes on [flush], so [SpeechSegmenter]'s cap and
 * quiet-point rules are the whole windowing — silence cannot end a window, the
 * configured [SegmentCap] always can. [SegmentCap.UNTIL_PAUSE] therefore means
 * one window for the whole session here, which is why the real model is pinned
 * beside every offline entry.
 */
internal class CapSpeechDetector(
    override val maxSpeechDuration: Float,
) : SpeechDetector {
    private val buffer = ArrayList<FloatArray>()
    private var samples = 0
    private var base = 0
    private var queued: SpeechSegment? = null

    override fun acceptWaveform(samples: FloatArray) {
        buffer.add(samples)
        this.samples += samples.size
    }

    override fun isSpeechDetected(): Boolean = true

    override fun empty(): Boolean = queued == null

    override fun front(): SpeechSegment = queued ?: error("no queued segment")

    override fun pop() {
        queued = null
    }

    override fun flush() {
        if (samples == 0) {
            return
        }
        val audio = FloatArray(samples)
        var at = 0
        for (chunk in buffer) {
            chunk.copyInto(audio, at)
            at += chunk.size
        }
        buffer.clear()
        samples = 0
        queued = SpeechSegment(base, audio)
        base += audio.size
    }

    override fun reset() {
        buffer.clear()
        samples = 0
        base = 0
        queued = null
    }

    override fun release() = Unit
}

/**
 * The bridge from the microphone to the offline queue: it turns the 100 ms
 * chunks the service feeds into closed [AudioSpan]s an offline model can
 * decode whole.
 *
 * The injected [SpeechDetector] does the voice activity; the segmenter only
 * tracks where a run starts and ends on the absolute sample cursor. A natural
 * close is the detector's own: once a pause is accepted,
 * [SpeechDetector.empty]/[front]/[pop] hand over the segment, and it is
 * emitted as its own `[fromSample, toSample)` span. Two overrides cut a long
 * monologue without waiting for silence: inside the cap's last
 * [QuietCut.LOOKBACK_SECONDS] a quiet chunk that [QuietCut] calls a cut point
 * forces the segment out, and a run that never goes quiet is cut at the cap
 * itself — the detector's `maxSpeechDuration`, which is
 * [SherpaSession.NO_SEGMENT_CAP_SECONDS] when the user chose
 * [SegmentCap.UNTIL_PAUSE]. [stop] flushes the tail, so a session's last words
 * are still decoded.
 *
 * Pure over the seam, so the JVM tests pin the windowing with a scripted
 * detector and no native VAD; all methods run on the caller's thread and the
 * worker decodes whatever [feed] and [stop] hand it.
 */
class SpeechSegmenter internal constructor(
    private val detector: SpeechDetector,
    private val onLog: (String) -> Unit = {},
    private val onWarn: (String, Throwable?) -> Unit = { _, _ -> },
) {
    companion object {
        /**
         * Builds the silero detector over [modelFile] with [cap] as its
         * longest run, or null and a warning when the model cannot load.
         */
        fun build(
            modelFile: File,
            cap: SegmentCap,
            onLog: (String) -> Unit = {},
            onWarn: (String, Throwable?) -> Unit = { _, _ -> },
        ): SpeechSegmenter? {
            val detector = SherpaSpeechDetector.build(modelFile, cap, onWarn) ?: return null
            return SpeechSegmenter(detector, onLog, onWarn)
        }

        /**
         * A segmenter with no model: [CapSpeechDetector] calls everything
         * speech, so the cap and quiet-point rules cut every window. Built when
         * the silero file is absent, so dictation still works.
         */
        fun capOnly(
            cap: SegmentCap,
            onLog: (String) -> Unit = {},
            onWarn: (String, Throwable?) -> Unit = { _, _ -> },
        ): SpeechSegmenter =
            SpeechSegmenter(
                CapSpeechDetector(cap.seconds ?: SherpaSession.NO_SEGMENT_CAP_SECONDS),
                onLog,
                onWarn,
            )
    }

    /** The newest [QuietCut.WINDOW_CHUNKS] chunk energies; cleared at a close. */
    private val energies = ArrayDeque<Float>()

    /** Absolute samples fed since the segmenter was built. */
    private var cursor = 0L

    /** Where the in-progress run began on the cursor, or -1 between runs. */
    private var speechStart = -1L

    /**
     * Feeds one chunk and returns the spans it closed, in order; usually none.
     * A chunk that trips the cap's quiet point or the hard cap closes the run
     * here, as does the detector's own pause.
     */
    fun feed(chunk: FloatArray): List<AudioSpan> {
        if (chunk.isEmpty()) {
            return emptyList()
        }
        val chunkStart = cursor
        cursor += chunk.size
        runCatching { detector.acceptWaveform(chunk) }
            .onFailure {
                onWarn("segmenter: VAD feed failed", it)
                return emptyList()
            }
        energies.addLast(QuietCut.energy(chunk))
        while (energies.size > QuietCut.WINDOW_CHUNKS) {
            energies.removeFirst()
        }
        val detected = detector.isSpeechDetected()
        if (!detected) {
            speechStart = -1L
        } else if (speechStart < 0L) {
            speechStart = chunkStart
        }
        if (speechStart >= 0L && cutDue()) {
            runCatching { detector.flush() }
                .onFailure { onWarn("segmenter: VAD flush failed", it) }
        }
        val spans = drain()
        if (spans.isNotEmpty()) {
            speechStart = -1L
            energies.clear()
        }
        return spans
    }

    /**
     * Flushes the tail and returns the spans it closed: the session's last
     * words must not wait for a pause that never comes. The detector is not
     * released — a warm engine keeps it and calls [release] when it is done.
     */
    fun stop(): List<AudioSpan> {
        runCatching { detector.flush() }
            .onFailure { onWarn("segmenter: VAD flush failed", it) }
        val spans = drain()
        if (spans.isNotEmpty()) {
            speechStart = -1L
            energies.clear()
        }
        return spans
    }

    /**
     * Forgets the in-progress run and the detector's own state, so a Clear or
     * an Undo restarts the windowing on a zeroed cursor. The warmed detector is
     * kept; only [release] frees it.
     */
    fun reset() {
        runCatching { detector.reset() }
            .onFailure { onWarn("segmenter: VAD reset failed", it) }
        cursor = 0L
        speechStart = -1L
        energies.clear()
    }

    /** Releases the native detector. Must not race a [feed] or [stop]. */
    fun release() {
        runCatching { detector.release() }
            .onFailure { onWarn("segmenter: VAD release failed", it) }
    }

    /**
     * True when the cap says close now: the hard cut at the cap, or a quiet
     * point in the cap's last [QuietCut.LOOKBACK_SECONDS]. An uncapped choice
     * pushes both past any real session.
     */
    private fun cutDue(): Boolean {
        val capSamples = (detector.maxSpeechDuration * SherpaSession.SAMPLE_RATE).toLong()
        val held = cursor - speechStart
        if (held >= capSamples) {
            return true
        }
        val opensAt = capSamples - (QuietCut.LOOKBACK_SECONDS * SherpaSession.SAMPLE_RATE).toLong()
        return held >= opensAt && QuietCut.isCutPoint(energies.toList())
    }

    /** Takes every closed segment the detector queued, as absolute spans. */
    private fun drain(): List<AudioSpan> {
        val spans = ArrayList<AudioSpan>()
        while (!detector.empty()) {
            val segment =
                runCatching { detector.front() }
                    .onFailure { onWarn("segmenter: VAD front failed", it) }
                    .getOrNull() ?: return spans
            val popped =
                runCatching { detector.pop() }
                    .onFailure { onWarn("segmenter: VAD pop failed", it) }
            if (popped.isFailure) {
                return spans
            }
            val from = segment.start.toLong()
            val to = from + segment.samples.size
            if (to > from) {
                spans.add(AudioSpan(from, to))
            }
        }
        if (spans.isNotEmpty()) {
            onLog("segmenter: closed %d window(s) to sample %d".format(spans.size, cursor))
        }
        return spans
    }
}
