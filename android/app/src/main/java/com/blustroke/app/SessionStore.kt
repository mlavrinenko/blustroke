package com.blustroke.app

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile

/** One recorded session as [SessionStore.list] reports it. */
internal data class SessionMeta(
    val id: String,
    val startedMillis: Long,
    val sampleRate: Int,
    var samples: Long,
    /** The transcript as last saved; empty while nothing has been recognized. */
    var text: String = "",
    /** The word timeline behind [text], speakers included. */
    var words: List<RecognizedWord> = emptyList(),
    /** The keystrokes sent during the session, in call order. */
    var sends: List<SendEvent> = emptyList(),
    /** The choices the session ran under, or null before the first save. */
    var settings: SessionSettings? = null,
    /** The user's display name, or null to show the recording date. */
    var name: String? = null,
) {
    /** The recorded length, in seconds. */
    val seconds: Float
        get() = samples.toFloat() / sampleRate
}

/**
 * The on-disk store for recorded sessions: one directory per Listen session
 * under `filesDir/sessions/<id>/`, holding the captured 16 kHz mono 16-bit
 * `audio.pcm` and a small `meta.json`.
 *
 * The recording is what makes a session survive the process and what lets a
 * long one be re-diarized later, so the live path never has to hold the whole
 * session in memory. Pure file I/O, so the JVM tests pin the round-trip, the
 * ordering and the deletion without a device.
 */
internal class SessionStore(
    private val root: File,
) {
    /** Every session, newest first; a directory without a readable meta is skipped. */
    fun list(): List<SessionMeta> =
        root
            .listFiles()
            .orEmpty()
            .filter { it.isDirectory }
            .mapNotNull { readMeta(File(it, META)) }
            .sortedByDescending { it.startedMillis }

    /** Creates a session directory and its audio file, or null when it cannot. */
    fun create(startedMillis: Long = System.currentTimeMillis()): SessionWriter? {
        val dir = File(root, freshId(startedMillis))
        return try {
            if (!dir.mkdirs()) return null
            val meta = SessionMeta(dir.name, startedMillis, SherpaSession.SAMPLE_RATE, 0L)
            writeMeta(dir, meta)
            SessionWriter(dir, meta)
        } catch (_: IOException) {
            null
        }
    }

    /** Deletes the session's directory and everything in it. */
    fun delete(id: String): Boolean = File(root, id).deleteRecursively()

    /**
     * Deletes every session directory, damaged ones included; true when the
     * store is left empty. A directory that cannot be removed is reported, not
     * skipped, so the caller's list can stay honest about what remains.
     */
    fun clear(): Boolean {
        var ok = true
        for (dir in root.listFiles().orEmpty()) {
            if (dir.isDirectory && !dir.deleteRecursively()) {
                ok = false
            }
        }
        return ok
    }

    /**
     * Reopens the stored [id] for continuation: its audio is appended and its
     * meta written back, so a session that is reopened and continued stays one
     * file and one transcript. Null when the session is gone or cannot be
     * opened.
     */
    fun open(id: String): SessionWriter? {
        val meta = meta(id) ?: return null
        return try {
            SessionWriter(File(root, id), meta, append = true)
        } catch (_: IOException) {
            null
        }
    }

    /** Sets the display [name]; null or blank restores the date label. */
    fun rename(
        id: String,
        name: String?,
    ): Boolean {
        val meta = meta(id) ?: return false
        meta.name = name?.takeIf { it.isNotBlank() }
        return writeMeta(File(root, id), meta)
    }

    fun meta(id: String): SessionMeta? = readMeta(File(File(root, id), META))

    fun audioFile(id: String): File = File(File(root, id), AUDIO)

    /** The session's audio as floats, or null when it cannot be read. */
    fun readAudio(id: String): FloatArray? = readPcm16(audioFile(id))

    /**
     * The session's audio as consecutive [windowSamples]-sized float windows,
     * or null when it has no readable file. Reading is lazy: one window is
     * held at a time, so a whole session is never in memory.
     */
    fun windows(
        id: String,
        windowSamples: Int,
    ): AudioWindows? = audioFile(id).takeIf { it.isFile }?.let { Pcm16Windows(it, windowSamples) }

    /** An id no existing directory uses, so two sessions in one second never collide. */
    private fun freshId(startedMillis: Long): String {
        var id = "session-$startedMillis"
        var n = 1
        while (File(root, id).exists()) {
            id = "session-$startedMillis-${++n}"
        }
        return id
    }

    companion object {
        /** The directory under `filesDir` that holds the sessions. */
        const val DIR = "sessions"
        const val AUDIO = "audio.pcm"
        const val META = "meta.json"
    }
}

/**
 * The stored session the app has open, shared by the controller and the
 * service: opening one from the Sessions screen makes it current, the next
 * Listen seeds its stored transcript as the base and appends to its audio, and
 * New session drops it. It outlives the service — Stop destroys that — but not
 * the process, so a relaunched app starts fresh.
 */
internal object SessionCursor {
    @Volatile
    private var openId: String? = null

    fun open(id: String) {
        openId = id
    }

    fun clear() {
        openId = null
    }

    fun current(): String? = openId
}

/**
 * An open session being written: one [append] per captured chunk through a
 * buffered stream, so a session of any length costs a fixed block of memory.
 * A failed write marks the writer unhealthy and the service stops recording
 * rather than crashing dictation.
 */
internal class SessionWriter internal constructor(
    private val dir: File,
    val meta: SessionMeta,
    append: Boolean = false,
) : Closeable {
    private val out = BufferedOutputStream(FileOutputStream(File(dir, SessionStore.AUDIO), append))
    private var closed = false

    /** False once a write failed; the service drops the writer on the next chunk. */
    var healthy = true
        private set

    val audioFile: File
        get() = File(dir, SessionStore.AUDIO)

    @Synchronized
    fun seconds(): Float = meta.seconds

    /** Flushes what has been written so a reader sees the audio so far. */
    @Synchronized
    fun flush() {
        if (closed) return
        runCatching { out.flush() }
    }

    /** Appends [count] samples of [shorts] as little-endian 16-bit PCM. */
    @Synchronized
    fun append(
        shorts: ShortArray,
        count: Int,
    ): Boolean {
        if (closed || !healthy) return false
        return try {
            val bytes = ByteArray(count * 2)
            for (i in 0 until count) {
                val v = shorts[i].toInt()
                bytes[i * 2] = (v and 0xFF).toByte()
                bytes[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
            }
            out.write(bytes)
            meta.samples += count
            true
        } catch (_: IOException) {
            healthy = false
            false
        }
    }

    /**
     * Saves the transcript, its words, the sent keystrokes and the settings
     * snapshot into the meta. Called at each endpoint and on Stop, so a session
     * that never gets one is still readable with whatever it had.
     */
    @Synchronized
    fun record(
        text: String,
        words: List<RecognizedWord>,
        settings: SessionSettings?,
        sends: List<SendEvent> = emptyList(),
    ) {
        meta.text = text
        meta.words = words
        meta.settings = settings
        meta.sends = sends
        writeMeta(dir, meta)
    }

    /** Flushes what has been written and rewrites the meta's sample count. */
    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        runCatching { out.flush() }
        runCatching { out.close() }
        writeMeta(dir, meta)
    }
}

/**
 * One window at a time out of a stored recording. [next] returns the next
 * float window, or null at the end; [close] releases the file even when the
 * consumer stops early, which is what a cancelled re-diarization does.
 */
internal interface AudioWindows : Closeable {
    fun next(): FloatArray?
}

/**
 * [AudioWindows] over a raw 16-bit little-endian mono file: reads at most
 * [windowSamples] per [next] through one buffered stream, so a session of any
 * length costs the window plus the read buffer.
 */
internal class Pcm16Windows(
    file: File,
    private val windowSamples: Int,
) : AudioWindows {
    init {
        require(windowSamples > 0) { "windowSamples must be positive" }
    }

    private val input = BufferedInputStream(FileInputStream(file))
    private val bytes = ByteArray(windowSamples * 2)
    private var closed = false

    override fun next(): FloatArray? {
        if (closed) {
            return null
        }
        var filled = 0
        while (filled < bytes.size) {
            val read = input.read(bytes, filled, bytes.size - filled)
            if (read < 0) {
                break
            }
            filled += read
        }
        if (filled == 0) {
            close()
            return null
        }
        return pcm16Floats(bytes, filled)
    }

    override fun close() {
        if (closed) {
            return
        }
        closed = true
        runCatching { input.close() }
    }
}

/** [count] bytes of little-endian 16-bit PCM as floats in `[-1, 1)`. */
private fun pcm16Floats(
    bytes: ByteArray,
    count: Int,
): FloatArray {
    val out = FloatArray(count / 2)
    pcm16Into(bytes, count, out, 0)
    return out
}

/** Decodes [count] bytes of little-endian 16-bit PCM into [out] from [at]. */
private fun pcm16Into(
    bytes: ByteArray,
    count: Int,
    out: FloatArray,
    at: Int,
) {
    for (i in 0 until count / 2) {
        val lo = bytes[i * 2].toInt() and 0xFF
        val hi = bytes[i * 2 + 1].toInt()
        out[at + i] = ((hi shl 8) or lo).toShort() / 32768f
    }
}

/** The read block [readPcm16] decodes through; small next to a whole copy. */
private const val READ_CHUNK_BYTES = 1 shl 16

/**
 * Reads the absolute sample range `[fromSample, toSample)` of a raw 16-bit
 * little-endian mono [file] as floats, or null when the range is not written
 * yet (the file is shorter than the range) or cannot be read. Bounded by the
 * range, so an offline engine can decode a window out of the live session
 * recording without a whole-file copy.
 */
internal fun readPcm16Range(
    file: File,
    fromSample: Long,
    toSample: Long,
): FloatArray? {
    if (toSample <= fromSample || fromSample < 0 || toSample > Int.MAX_VALUE) {
        return null
    }
    val bytes = ((toSample - fromSample) * 2).toInt()
    return runCatching {
        RandomAccessFile(file, "r").use { input ->
            if (input.length() < toSample * 2) {
                return@use null
            }
            input.seek(fromSample * 2)
            val buffer = ByteArray(bytes)
            input.readFully(buffer)
            pcm16Floats(buffer, bytes)
        }
    }.getOrNull()
}

/**
 * Reads a raw 16-bit little-endian mono [file] as floats, or null. The file
 * is streamed in blocks into the one pre-sized copy, so reading never doubles
 * the peak with an intermediate byte array.
 */
internal fun readPcm16(file: File): FloatArray? {
    val length = runCatching { file.length() }.getOrNull() ?: return null
    if (length % 2 != 0L || length / 2 > Int.MAX_VALUE) {
        return null
    }
    val out = FloatArray((length / 2).toInt())
    return runCatching {
        BufferedInputStream(FileInputStream(file)).use { input ->
            val bytes = ByteArray(READ_CHUNK_BYTES)
            var at = 0
            while (at < out.size) {
                val want = minOf(bytes.size, (out.size - at) * 2)
                val read = input.read(bytes, 0, want)
                if (read <= 0) {
                    break
                }
                pcm16Into(bytes, read, out, at)
                at += read / 2
            }
            if (at == out.size) out else null
        }
    }.getOrNull()
}

private fun writeMeta(
    dir: File,
    meta: SessionMeta,
): Boolean = runCatching { File(dir, SessionStore.META).writeText(SessionJson.encode(meta)) }.isSuccess

private fun readMeta(file: File): SessionMeta? {
    val text = runCatching { file.readText() }.getOrNull() ?: return null
    return SessionJson.decode(text)
}
