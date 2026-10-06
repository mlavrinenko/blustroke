package com.blustroke.app

import java.io.File

/**
 * Accumulates the live metrics the status sheet shows while a dictation session
 * runs: real-time factor, peak RSS and mean partial-update latency.
 *
 * The service feeds it one [record] per audio chunk with the wall-clock span of
 * the recognizer step, so the same numbers the probe measured become the ones
 * the sheet renders. It holds no Android state: the times are passed in, which
 * keeps it unit-testable off a device.
 */
class SessionMetrics(
    private val sampleRate: Int = SherpaSession.SAMPLE_RATE,
) {
    private var audioSamples = 0L
    private var startedNanos = 0L
    private var feedNanos = 0L
    private var latencySumMs = 0.0
    private var latencyCount = 0
    private var lastText = ""
    private var peakRssMb = 0.0

    /**
     * Records one recognizer step: [samples] mono samples at [sampleRate], the
     * step's wall-clock span, and the [display] text it produced. Latency is
     * counted only when the text changed, mirroring the probe.
     */
    fun record(
        samples: Int,
        feedStartNanos: Long,
        feedEndNanos: Long,
        display: String,
    ) {
        if (startedNanos == 0L) {
            startedNanos = feedStartNanos
        }
        audioSamples += samples
        feedNanos += feedEndNanos - feedStartNanos
        if (display != lastText) {
            latencySumMs += (feedEndNanos - feedStartNanos) / 1e6
            latencyCount++
            lastText = display
        }
    }

    /**
     * The model's own real-time factor: the recognizer's feed spans over the
     * audio seconds. The live [snapshot] rtf paces at audio rate, so it cannot
     * tell two models apart; this one is the number the catalog records and the
     * Models row stores per model.
     */
    fun computeRtf(): Double {
        val audioSec = audioSamples.toDouble() / sampleRate
        return if (audioSec > 0) feedNanos / 1e9 / audioSec else 0.0
    }

    /** Raises the peak RSS watermark to [mb], ignoring lower readings. */
    fun observeRss(mb: Double) {
        if (mb > peakRssMb) {
            peakRssMb = mb
        }
    }

    /** The metrics as of [nowNanos]; zero fields mean "not measured yet". */
    fun snapshot(nowNanos: Long): DictationBus.Metrics {
        val audioSec = audioSamples.toDouble() / sampleRate
        val wallSec = if (startedNanos == 0L) 0.0 else (nowNanos - startedNanos) / 1e9
        return DictationBus.Metrics(
            rtf = if (audioSec > 0) wallSec / audioSec else 0.0,
            peakRssMb = peakRssMb,
            partialLatencyMs = if (latencyCount > 0) latencySumMs / latencyCount else 0.0,
        )
    }
}

/** One `Vm*:` field of a `/proc/self/status` body in MB, or 0 when absent. */
internal fun statusFieldMb(
    status: String,
    field: String,
): Double {
    val kb =
        status
            .lineSequence()
            .firstOrNull { it.startsWith(field) }
            ?.split(Regex("\\s+"))
            ?.getOrNull(1)
            ?.toLongOrNull() ?: 0L
    return kb / 1024.0
}

/** One `Vm*:` field of this process's status in MB, or 0 when unreadable. */
private fun rssFieldMb(field: String): Double = runCatching { statusFieldMb(File("/proc/self/status").readText(), field) }.getOrDefault(0.0)

/** This process's peak resident set (`VmHWM`) in MB, or 0 when unreadable. */
fun peakRssMb(): Double = rssFieldMb("VmHWM:")
