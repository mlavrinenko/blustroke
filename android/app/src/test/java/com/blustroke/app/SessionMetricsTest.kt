package com.blustroke.app

import org.junit.Assert.assertEquals
import org.junit.Test

/** The live metrics accumulator behind the status sheet. */
class SessionMetricsTest {
    @Test
    fun `rtf is wall time over audio time`() {
        val metrics = SessionMetrics(16_000)
        metrics.record(samples = 16_000, feedStartNanos = 1_000_000_000L, feedEndNanos = 1_500_000_000L, display = "hi")
        val snapshot = metrics.snapshot(nowNanos = 1_500_000_000L)
        assertEquals(0.5, snapshot.rtf, 1e-9)
        assertEquals(500.0, snapshot.partialLatencyMs, 1e-9)
    }

    @Test
    fun `latency averages only the steps that changed the text`() {
        val metrics = SessionMetrics(16_000)
        metrics.record(16_000, 1_000_000_000L, 1_100_000_000L, "a")
        metrics.record(16_000, 1_100_000_000L, 1_300_000_000L, "a")
        metrics.record(16_000, 1_300_000_000L, 1_350_000_000L, "a b")
        val snapshot = metrics.snapshot(nowNanos = 1_350_000_000L)
        assertEquals(75.0, snapshot.partialLatencyMs, 1e-9)
        assertEquals(0.35 / 3.0, snapshot.rtf, 1e-9)
    }

    @Test
    fun `compute rtf sums only the recognizer spans`() {
        val metrics = SessionMetrics(16_000)
        metrics.record(samples = 8_000, feedStartNanos = 1_000_000_000L, feedEndNanos = 1_100_000_000L, display = "a")
        metrics.record(samples = 8_000, feedStartNanos = 1_500_000_000L, feedEndNanos = 1_650_000_000L, display = "a b")

        // The live rtf paces at audio rate (0.65 s wall over 1 s audio); the
        // model's own rtf is the two feed spans (0.1 s + 0.15 s) over the audio.
        assertEquals(0.65, metrics.snapshot(nowNanos = 1_650_000_000L).rtf, 1e-9)
        assertEquals(0.25, metrics.computeRtf(), 1e-9)
    }

    @Test
    fun `compute rtf is zero before any audio`() {
        assertEquals(0.0, SessionMetrics(16_000).computeRtf(), 1e-9)
    }

    @Test
    fun `peak rss keeps the watermark`() {
        val metrics = SessionMetrics(16_000)
        metrics.observeRss(120.0)
        metrics.observeRss(80.0)
        assertEquals(120.0, metrics.snapshot(nowNanos = 1).peakRssMb, 1e-9)
    }

    @Test
    fun `status fields parse to megabytes`() {
        val status =
            """
            Name:   blustroke
            VmHWM:   327680 kB
            VmRSS:   204800 kB
            Threads: 12
            """.trimIndent()
        assertEquals(320.0, statusFieldMb(status, "VmHWM:"), 1e-9)
        assertEquals(200.0, statusFieldMb(status, "VmRSS:"), 1e-9)
        assertEquals(0.0, statusFieldMb(status, "VmSwap:"), 1e-9)
    }

    @Test
    fun `an empty accumulator reports zeros`() {
        val snapshot = SessionMetrics(16_000).snapshot(nowNanos = 1_000_000_000L)
        assertEquals(0.0, snapshot.rtf, 1e-9)
        assertEquals(0.0, snapshot.peakRssMb, 1e-9)
        assertEquals(0.0, snapshot.partialLatencyMs, 1e-9)
    }
}
