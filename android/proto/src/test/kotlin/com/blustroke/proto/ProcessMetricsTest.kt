package com.blustroke.proto

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** The shared `/proc` reader both Android apps' measurement paths call. */
class ProcessMetricsTest {
    private fun statusFile(text: String): File {
        val file = File.createTempFile("process-metrics-test", ".txt")
        file.deleteOnExit()
        file.writeText(text)
        return file
    }

    @Test
    fun `reads the VmHWM line`() {
        val status = statusFile("Name:\tprobe\nVmHWM:\t  12345 kB\nVmRSS:\t 100 kB\n")

        assertEquals(12345L, ProcessMetrics.peakRssKb(status))
    }

    @Test
    fun `a missing line is zero`() {
        assertEquals(0L, ProcessMetrics.peakRssKb(statusFile("Name:\tprobe\n")))
    }

    @Test
    fun `a missing file is zero`() {
        assertEquals(0L, ProcessMetrics.peakRssKb(File("/nonexistent/status")))
    }
}
