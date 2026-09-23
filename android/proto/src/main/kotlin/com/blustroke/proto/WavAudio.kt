package com.blustroke.proto

import java.io.File
import kotlin.math.min

/**
 * Reads 16-bit PCM WAV files and resamples them, for the measurement paths of
 * both Android apps. It lives in `:proto` because that is the only plain-JVM
 * module the `app` and `moonshine` modules share; each used to carry its own
 * verbatim copy until `just check-dry` grew a Kotlin arm.
 */
object WavAudio {
    /** Decodes [file] to mono floats and its sample rate. */
    fun read(file: File): Pair<FloatArray, Int> {
        val bytes = file.readBytes()
        val buffer =
            java.nio.ByteBuffer
                .wrap(bytes)
                .order(java.nio.ByteOrder.LITTLE_ENDIAN)
        require(bytes.size > 44 && buffer.getInt(0) == 0x46464952) { "not a RIFF file" }
        var pos = 12
        var sampleRate = 0
        var bits = 16
        var channels = 1
        var dataOffset = -1
        var dataLen = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val size = buffer.getInt(pos + 4)
            val body = pos + 8
            when (id) {
                "fmt " -> {
                    channels = buffer.getShort(body + 2).toInt()
                    sampleRate = buffer.getInt(body + 4)
                    bits = buffer.getShort(body + 14).toInt()
                }

                "data" -> {
                    dataOffset = body
                    dataLen = min(size, bytes.size - body)
                }
            }
            pos = body + size + (size and 1)
        }
        require(dataOffset >= 0) { "no data chunk" }
        require(bits == 16) { "only 16-bit PCM supported, got $bits" }
        val frames = dataLen / 2 / channels
        val out = FloatArray(frames)
        for (i in 0 until frames) {
            var acc = 0f
            for (c in 0 until channels) {
                val sample = buffer.getShort(dataOffset + (i * channels + c) * 2)
                acc += sample / 32768f
            }
            out[i] = acc / channels
        }
        return out to sampleRate
    }

    /** Linearly resamples [input] from one rate to another. */
    fun resample(
        input: FloatArray,
        from: Int,
        to: Int,
    ): FloatArray {
        if (from == to || input.isEmpty()) return input
        val out = FloatArray((input.size.toLong() * to / from).toInt())
        for (i in out.indices) {
            val pos = i.toDouble() * from / to
            val lo = pos.toInt()
            val hi = min(lo + 1, input.size - 1)
            val frac = (pos - lo).toFloat()
            out[i] = input[lo] * (1 - frac) + input[hi] * frac
        }
        return out
    }
}
