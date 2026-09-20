package com.blustroke.app

import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** One recorded session as [SessionStore.list] reports it. */
internal data class SessionMeta(
    val id: String,
    val startedMillis: Long,
    val sampleRate: Int,
    var samples: Long,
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

    fun meta(id: String): SessionMeta? = readMeta(File(File(root, id), META))

    fun audioFile(id: String): File = File(File(root, id), AUDIO)

    /** The session's audio as floats, or null when it cannot be read. */
    fun readAudio(id: String): FloatArray? = readPcm16(audioFile(id))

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
 * An open session being written: one [append] per captured chunk through a
 * buffered stream, so a session of any length costs a fixed block of memory.
 * A failed write marks the writer unhealthy and the service stops recording
 * rather than crashing dictation.
 */
internal class SessionWriter internal constructor(
    private val dir: File,
    val meta: SessionMeta,
) : Closeable {
    private val out = BufferedOutputStream(FileOutputStream(File(dir, SessionStore.AUDIO)))
    private var closed = false

    /** False once a write failed; the service drops the writer on the next chunk. */
    var healthy = true
        private set

    val audioFile: File
        get() = File(dir, SessionStore.AUDIO)

    fun seconds(): Float = meta.seconds

    /** Flushes what has been written so a reader sees the audio so far. */
    fun flush() {
        if (closed) return
        runCatching { out.flush() }
    }

    /** Appends [count] samples of [shorts] as little-endian 16-bit PCM. */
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

    /** Flushes what has been written and rewrites the meta's sample count. */
    override fun close() {
        if (closed) return
        closed = true
        runCatching { out.flush() }
        runCatching { out.close() }
        runCatching { writeMeta(dir, meta) }
    }
}

/** Reads a raw 16-bit little-endian mono file as floats, or null. */
internal fun readPcm16(file: File): FloatArray? {
    val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
    val out = FloatArray(bytes.size / 2)
    for (i in out.indices) {
        val lo = bytes[i * 2].toInt() and 0xFF
        val hi = bytes[i * 2 + 1].toInt()
        out[i] = ((hi shl 8) or lo).toShort() / 32768f
    }
    return out
}

private fun writeMeta(
    dir: File,
    meta: SessionMeta,
) {
    val text =
        "{\"id\":\"${meta.id}\",\"started\":${meta.startedMillis}," +
            "\"sampleRate\":${meta.sampleRate},\"samples\":${meta.samples}}"
    runCatching { File(dir, SessionStore.META).writeText(text) }
}

private fun readMeta(file: File): SessionMeta? {
    val fields = flatJson(runCatching { file.readText() }.getOrNull() ?: return null) ?: return null
    val id = fields["id"] ?: return null
    val started = fields["started"]?.toLongOrNull() ?: return null
    val rate = fields["sampleRate"]?.toIntOrNull() ?: SherpaSession.SAMPLE_RATE
    val samples = fields["samples"]?.toLongOrNull() ?: 0L
    return SessionMeta(id, started, rate, samples)
}

/**
 * A flat JSON object as string values, or null when [text] is not one. The
 * transcript sidecar that grows here later replaces this with a real codec;
 * for now the meta holds only numbers and a plain id.
 */
private fun flatJson(text: String): Map<String, String>? {
    val body = text.trim().removeSurrounding("{", "}").trim()
    if (body.isEmpty()) return emptyMap()
    val out = LinkedHashMap<String, String>()
    var i = 0
    while (i < body.length) {
        val keyStart = body.indexOf('"', i)
        val keyEnd = body.indexOf('"', keyStart + 1)
        if (keyStart < 0 || keyEnd < 0) return null
        val colon = body.indexOf(':', keyEnd + 1)
        if (colon < 0) return null
        val comma = nextComma(body, colon + 1)
        val end = if (comma < 0) body.length else comma
        val raw = body.substring(colon + 1, end).trim().trim('"')
        out[body.substring(keyStart + 1, keyEnd)] = raw
        i = end + 1
    }
    return out
}

private fun nextComma(
    text: String,
    from: Int,
): Int {
    var inString = false
    for (i in from until text.length) {
        when (text[i]) {
            '"' -> inString = !inString
            ',' -> if (!inString) return i
        }
    }
    return -1
}
