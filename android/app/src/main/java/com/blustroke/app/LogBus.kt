package com.blustroke.app

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The three levels the Logs screen filters by. */
enum class LogLevel { INFO, WARN, ERROR }

/** One buffered event: when it happened, how bad, and a privacy-safe line. */
data class LogEntry(val at: Long, val level: LogLevel, val message: String)

/**
 * The in-app log ring buffer, oldest entries falling off at [capacity].
 *
 * Pure and JVM-testable: [LogBus] owns one and mirrors the platform log lines
 * into it, but the eviction and ordering rules live here.
 */
class LogRing(private val capacity: Int = 400) {

    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    private val items = ArrayDeque<LogEntry>(capacity)

    /** Appends [entry], evicting the oldest when the ring is full. */
    fun add(entry: LogEntry) {
        if (items.size == capacity) {
            items.removeFirst()
        }
        items.addLast(entry)
    }

    /** The buffered entries, oldest first. */
    fun snapshot(): List<LogEntry> = items.toList()

    /** Drops every buffered entry. */
    fun clear() = items.clear()
}

/**
 * The process-local log the Logs screen renders.
 *
 * Every call site keeps its `android.util.Log` line and mirrors it here, so the
 * on-device logcat view and the in-app view stay one story. The buffer holds no
 * bond, no device address and no transcript: callers only pass diagnostic
 * wording. Updates land on the main thread, so a Compose reader never races a
 * background writer.
 */
object LogBus {

    /** A few hundred entries, as the task asks. */
    const val CAPACITY: Int = 400

    private val lock = Any()
    private val ring = LogRing(CAPACITY)
    private val main = Handler(Looper.getMainLooper())

    var entries by mutableStateOf<List<LogEntry>>(emptyList())
        private set

    /** Buffers one line and schedules the observable update. */
    fun log(level: LogLevel, message: String) {
        if (message.isEmpty()) return
        val next = synchronized(lock) {
            ring.add(LogEntry(System.currentTimeMillis(), level, message))
            ring.snapshot()
        }
        main.post { entries = next }
    }

    /** Empties the buffer; the clear action logs itself afterwards. */
    fun clear() {
        synchronized(lock) { ring.clear() }
        main.post { entries = emptyList() }
    }
}
