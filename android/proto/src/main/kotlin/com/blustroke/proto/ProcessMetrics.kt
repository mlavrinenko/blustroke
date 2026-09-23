package com.blustroke.proto

import java.io.File

/**
 * Reads this process's peak resident set size from `/proc/self/status`, for the
 * measurement paths of both Android apps. It lives in `:proto` because that is
 * the only plain-JVM module the `app` and `moonshine` modules share; each used
 * to carry its own verbatim copy until `just check-dry` grew a Kotlin arm.
 */
object ProcessMetrics {
    /**
     * The high-water-mark RSS in kB: the `VmHWM:` line of [statusFile], or 0
     * when the file or the line is missing.
     */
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
