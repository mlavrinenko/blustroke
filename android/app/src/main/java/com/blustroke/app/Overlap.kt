package com.blustroke.app

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The longest patch one separation runs on. RAM and latency scale with the
 * patch, not the segment (the spike measured 210 MB for 2 s against 516 MB
 * for 7.7 s), so a longer overlap is cut at the cap instead of run whole.
 */
internal const val OVERLAP_PATCH_SECONDS: Float = 2f

/** Padding either side of an overlap, so the model hears the voices enter. */
internal const val OVERLAP_PAD_SECONDS: Float = 0.25f

/** One attribution frame: short enough to follow a word, long enough to hold. */
internal const val OVERLAP_FRAME_SECONDS: Float = 0.05f

/** The energy ratio (6 dB) by which one stream must lead to take a frame. */
internal const val OVERLAP_RATIO: Float = 2f

/** Below this RMS a frame is silence, and no stream can claim it. */
internal const val OVERLAP_SILENCE_RMS: Float = 0.005f

/** One stretch of audio to separate, on the diarizer's clock. */
internal data class OverlapPatch(
    val startSeconds: Float,
    val endSeconds: Float,
    /** The session speakers whose runs overlap here; the streams map back onto them. */
    val speakers: Set<Int> = emptySet(),
)

/** One raw stretch where two runs of different speakers concur. */
internal data class OverlapSpan(
    val startSeconds: Float,
    val endSeconds: Float,
    val speakers: Set<Int> = emptySet(),
)

/**
 * Every span where two runs of different speakers overlap, merged into
 * disjoint clusters and carrying the speakers that concur. Only genuinely
 * overlapping spans merge, so a tiled boundary — two runs that merely touch —
 * is not a concurrence; a chain of overlaps through a shared stretch still
 * comes out as one cluster. Runs of one speaker do not overlap in time; a
 * speaker that takes a second turn after another has no span. A null-speaker
 * gap run is not an attribution: it never marks a word overlap. This is the
 * raw concurrence: [overlapPatches] pads and caps it for separation, and
 * [labelWords] marks it uncertain.
 */
internal fun overlapSpans(runs: List<SpeakerRun>): List<OverlapSpan> {
    val attributed = runs.mapNotNull { run -> run.speaker?.let { run to it } }
    val spans = mutableListOf<OverlapSpan>()
    for (i in attributed.indices) {
        for (j in i + 1 until attributed.size) {
            val (left, leftSpeaker) = attributed[i]
            val (right, rightSpeaker) = attributed[j]
            if (leftSpeaker == rightSpeaker) {
                continue
            }
            val start = max(left.startSeconds, right.startSeconds)
            val end = min(left.endSeconds, right.endSeconds)
            if (end > start) {
                spans.add(OverlapSpan(start, end, setOf(leftSpeaker, rightSpeaker)))
            }
        }
    }
    if (spans.isEmpty()) {
        return emptyList()
    }
    val merged = mutableListOf<OverlapSpan>()
    for (span in spans.sortedBy { it.startSeconds }) {
        val last = merged.lastOrNull()
        if (last != null && span.startSeconds < last.endSeconds) {
            merged[merged.size - 1] =
                OverlapSpan(last.startSeconds, max(last.endSeconds, span.endSeconds), last.speakers + span.speakers)
        } else {
            merged.add(span)
        }
    }
    return merged
}

/**
 * [overlapSpans] padded by [padSeconds] and cut at [maxSeconds] centred on the
 * cluster, so one separation stays bounded. The caller clamps the patches to
 * the audio it holds.
 */
internal fun overlapPatches(
    runs: List<SpeakerRun>,
    maxSeconds: Float = OVERLAP_PATCH_SECONDS,
    padSeconds: Float = OVERLAP_PAD_SECONDS,
): List<OverlapPatch> =
    overlapSpans(runs).map { span ->
        val paddedStart = span.startSeconds - padSeconds
        val paddedEnd = span.endSeconds + padSeconds
        if (paddedEnd - paddedStart <= maxSeconds) {
            OverlapPatch(paddedStart, paddedEnd, span.speakers)
        } else {
            val middle = (span.startSeconds + span.endSeconds) / 2f
            OverlapPatch(middle - maxSeconds / 2f, middle + maxSeconds / 2f, span.speakers)
        }
    }

/**
 * [original] with the [patch] span replaced by runs read off the separated
 * [streams]. Each frame goes to the stream that leads the other by
 * [OVERLAP_RATIO] and is not silence; a frame no stream wins keeps the
 * speaker of the original run that covers it, so a wrong separation never
 * colours worse than the max-overlap guess it replaces. Streams whose session
 * speakers are unusable ([streamSpeakers] holding null or one number twice)
 * leave [original] untouched.
 */
internal fun attributedRuns(
    original: List<SpeakerRun>,
    patch: OverlapPatch,
    streams: List<FloatArray>,
    streamSpeakers: List<Int?>,
    sampleRate: Int = SherpaSession.SAMPLE_RATE,
): List<SpeakerRun> {
    if (streams.size != 2 || streamSpeakers.size != 2) {
        return original
    }
    val first = streamSpeakers[0]
    val second = streamSpeakers[1]
    if (first == null || second == null || first == second) {
        return original
    }
    val frameSamples = (OVERLAP_FRAME_SECONDS * sampleRate).toInt()
    val count = min(streams[0].size, streams[1].size)
    if (frameSamples <= 0 || count < frameSamples) {
        return original
    }

    val frames = mutableListOf<Triple<Float, Float, Int?>>()
    var from = 0
    while (from + frameSamples <= count) {
        val to = from + frameSamples
        val left = rms(streams[0], from, to)
        val right = rms(streams[1], from, to)
        val startSeconds = patch.startSeconds + from.toFloat() / sampleRate
        val endSeconds = patch.startSeconds + to.toFloat() / sampleRate
        val speaker =
            when {
                left < OVERLAP_SILENCE_RMS && right < OVERLAP_SILENCE_RMS -> null
                left >= right * OVERLAP_RATIO -> first
                right >= left * OVERLAP_RATIO -> second
                else -> null
            } ?: speakerAt(RecognizedWord("", startSeconds, endSeconds), original)
        if (frames.isNotEmpty() && frames.last().third == speaker) {
            frames[frames.size - 1] = Triple(frames.last().first, endSeconds, speaker)
        } else {
            frames.add(Triple(startSeconds, endSeconds, speaker))
        }
        from = to
    }

    val replaced = mutableListOf<SpeakerRun>()
    for (run in original) {
        val insideStart = max(run.startSeconds, patch.startSeconds)
        val insideEnd = min(run.endSeconds, patch.endSeconds)
        if (insideEnd <= insideStart) {
            replaced.add(run)
            continue
        }
        if (run.startSeconds < patch.startSeconds) {
            replaced.add(run.copy(endSeconds = patch.startSeconds))
        }
        if (run.endSeconds > patch.endSeconds) {
            replaced.add(run.copy(startSeconds = patch.endSeconds))
        }
    }
    for ((start, end, speaker) in frames) {
        if (speaker != null) {
            replaced.add(SpeakerRun(start, end, speaker))
        }
    }
    return replaced.sortedWith(compareBy({ it.startSeconds }, { it.endSeconds }))
}

/** [samples]' RMS over `[from, to)`, the frame attribution's energy read. */
private fun rms(
    samples: FloatArray,
    from: Int,
    to: Int,
): Float {
    var sum = 0.0
    for (i in from until to) {
        sum += samples[i].toDouble() * samples[i]
    }
    return if (to <= from) 0f else kotlin.math.sqrt(sum / (to - from)).toFloat()
}

/**
 * [samples]' audio inside [patch], or null when the span maps to nothing.
 * The same slicing the diarizer uses for a run, on the patch's clock.
 */
internal fun slicePatch(
    samples: FloatArray,
    patch: OverlapPatch,
    sampleRate: Int = SherpaSession.SAMPLE_RATE,
): FloatArray? {
    val from = (patch.startSeconds * sampleRate).toInt().coerceIn(0, samples.size)
    val to = (patch.endSeconds * sampleRate).toInt().coerceIn(from, samples.size)
    return if (to > from) samples.copyOfRange(from, to) else null
}

/** True when [patch] covers at least one sample of [samples]. */
internal fun patchInBounds(
    samples: FloatArray,
    patch: OverlapPatch,
    sampleRate: Int = SherpaSession.SAMPLE_RATE,
): Boolean = slicePatch(samples, patch, sampleRate)?.let { it.size >= (0.25f * sampleRate).toInt() } == true

/** The seconds [patch] spans, for the log line. */
internal fun OverlapPatch.seconds(): Float = abs(endSeconds - startSeconds)
