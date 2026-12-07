package com.blustroke.proto

import java.io.File

/** Reads this process's peak resident set size from `/proc/self/status`, for the measurement paths of both Android apps. */
object ProcessMetrics {
    fun peakRssKb(statusFile: File = File("/proc/self/status")): Long =
        runCatching {
            statusFile
                .readLines()
                .firstOrNull { it.startsWith("VmHWM:") }
                ?.split(Regex("\\s+"))
                ?.getOrNull(1)
                ?.toLongOrNull() ?: 0L
        }.getOrDefault(0L)
}
