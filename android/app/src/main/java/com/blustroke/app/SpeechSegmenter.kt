package com.blustroke.app

import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.SpeechSegment
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File

/** The voice-activity seam: sherpa's [Vad] in the app, a scripted fake in the JVM tests. */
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

internal class CapSpeechDetector(
    override val maxSpeechDuration: Float,
) : SpeechDetector {
    private val buffer = ArrayList<FloatArray>()
    private var samples = 0
    private var base = 0L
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

class SpeechSegmenter internal constructor(
    private val detector: SpeechDetector,
    private val onLog: (String) -> Unit = {},
    private val onWarn: (String, Throwable?) -> Unit = { _, _ -> },
) {
    companion object {
        fun build(
            modelFile: File,
            cap: SegmentCap,
            onLog: (String) -> Unit = {},
            onWarn: (String, Throwable?) -> Unit = { _, _ -> },
        ): SpeechSegmenter? {
            val detector = SherpaSpeechDetector.build(modelFile, cap, onWarn) ?: return null
            return SpeechSegmenter(detector, onLog, onWarn)
        }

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
            val from = segment.start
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
