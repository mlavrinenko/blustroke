package com.blustroke.app

import org.json.JSONArray
import java.io.File
import java.util.zip.GZIPInputStream

private object TinyAsrNative {
    init {
        System.loadLibrary("blustroke-tinyasr")
    }

    external fun load(
        asr: String,
        vad: String,
    ): Long

    external fun reset(
        handle: Long,
        language: String,
        beam: Int,
    )

    external fun step(
        handle: Long,
        samples: FloatArray?,
    ): ByteArray

    external fun release(handle: Long)
}

/** The runtime needs uncompressed files only during load. Keep the pinned downloads intact. */
private inline fun <T> unpack(
    path: String,
    use: (String) -> T,
): T {
    val file = File.createTempFile("tinyasr", null)
    try {
        File(path).inputStream().buffered().use { input ->
            GZIPInputStream(input).use { gzip -> file.outputStream().use { gzip.copyTo(it) } }
        }
        return use(file.absolutePath)
    } finally {
        file.delete()
    }
}

internal class TinyAsrStream private constructor(
    private var handle: Long,
    private val language: String,
    private val beam: Int,
) : TinyStream {
    companion object {
        fun open(
            files: ModelFiles,
            language: String,
            decoding: DecodingMode,
        ): TinyAsrStream {
            val handle = unpack(files["model"]) { asr -> unpack(files["vad"]) { vad -> TinyAsrNative.load(asr, vad) } }
            val stream = TinyAsrStream(handle, language, if (decoding == DecodingMode.BEAM) SherpaSession.BEAM_PATHS else 1)
            try {
                stream.reset()
                return stream
            } catch (failure: Throwable) {
                stream.release()
                throw failure
            }
        }
    }

    override fun reset() {
        check(handle != 0L)
        TinyAsrNative.reset(handle, language, beam)
    }

    override fun step(samples: FloatArray?): List<TinyUpdate> {
        check(handle != 0L)
        val events = JSONArray(TinyAsrNative.step(handle, samples).decodeToString())
        return buildList {
            for (index in 0 until events.length()) {
                val event = events.getJSONObject(index)
                when (val type = event.getString("type")) {
                    "commit" -> add(TinyUpdate(event.getJSONArray("words").words(), final = true))

                    "partial" -> add(TinyUpdate(event.getJSONArray("open").words() + event.getJSONArray("tail").words()))

                    "eou" -> Unit

                    // A pause prediction is not a commitment.
                    else -> error("Unexpected TinyASR event: $type")
                }
            }
        }
    }

    override fun release() {
        if (handle != 0L) TinyAsrNative.release(handle)
        handle = 0L
    }
}

private fun JSONArray.words(): List<RecognizedWord> =
    List(length()) { index ->
        val word = getJSONObject(index)
        RecognizedWord(word.getString("text"), word.getDouble("start").toFloat(), word.getDouble("end").toFloat())
    }
