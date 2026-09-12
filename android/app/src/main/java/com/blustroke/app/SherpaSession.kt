package com.blustroke.app

import android.os.SystemClock
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.io.File
import kotlin.math.min

/**
 * One streaming sherpa-onnx zipformer transducer session.
 *
 * Wraps the model config the probe measured, the recognizer, its stream and the
 * committed/partial text, so the foreground service and the WAV probe share one
 * copy. Building the recognizer takes about three seconds and must stay off the
 * main thread.
 */
class SherpaSession private constructor(
    private val recognizer: OnlineRecognizer,
    private val onLog: (String) -> Unit,
) {
    companion object {
        const val SAMPLE_RATE: Int = 16000

        const val ENCODER: String = "encoder-epoch-99-avg-1-chunk-16-left-64.int8.onnx"
        const val DECODER: String = "decoder-epoch-99-avg-1-chunk-16-left-64.onnx"
        const val JOINER: String = "joiner-epoch-99-avg-1-chunk-16-left-64.int8.onnx"
        const val TOKENS: String = "tokens.txt"

        /** The four files `just android-push-models` puts in the files dir. */
        val MODEL_FILES: List<String> = listOf(ENCODER, DECODER, JOINER, TOKENS)

        /** Which of [MODEL_FILES] are absent from [modelDir]. */
        fun missing(modelDir: File): List<String> =
            MODEL_FILES.filterNot { File(modelDir, it).isFile }

        /** Builds the recognizer; blocks for a few seconds. */
        fun build(modelDir: File, onLog: (String) -> Unit = {}): SherpaSession {
            val dir = modelDir.absolutePath
            val missing = missing(modelDir)
            require(missing.isEmpty()) { "missing model file(s): ${missing.joinToString()}" }
            val config = OnlineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                modelConfig = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(
                        encoder = "$dir/$ENCODER",
                        decoder = "$dir/$DECODER",
                        joiner = "$dir/$JOINER",
                    ),
                    tokens = "$dir/$TOKENS",
                    numThreads = 2,
                    debug = false,
                    provider = "cpu",
                ),
                endpointConfig = EndpointConfig(),
                enableEndpoint = true,
                decodingMethod = "greedy_search",
            )
            val start = SystemClock.elapsedRealtime()
            val recognizer = OnlineRecognizer(config = config)
            onLog("recognizer ready in ${SystemClock.elapsedRealtime() - start}ms")
            return SherpaSession(recognizer, onLog)
        }
    }

    private val stream = recognizer.createStream()
    private var committed = ""
    private var partial = ""

    /** Feeds one 16 kHz mono chunk and returns the current display text. */
    fun feed(chunk: FloatArray): String {
        stream.acceptWaveform(chunk, SAMPLE_RATE)
        var text = partial
        while (recognizer.isReady(stream)) {
            recognizer.decode(stream)
            text = recognizer.getResult(stream).text
        }
        if (text != partial) {
            partial = text
        }
        if (recognizer.isEndpoint(stream)) {
            if (partial.isNotEmpty()) {
                committed = (committed + " " + partial).trim()
            }
            recognizer.reset(stream)
            partial = ""
        }
        return display()
    }

    /** The committed text plus the in-progress partial. */
    fun display(): String = (committed + " " + partial).trim()

    /** Flushes the stream and returns the final text. */
    fun finish(): String {
        stream.inputFinished()
        while (recognizer.isReady(stream)) {
            recognizer.decode(stream)
        }
        partial = recognizer.getResult(stream).text
        return display()
    }

    /** Releases the native stream and recognizer. */
    fun release() {
        stream.release()
        recognizer.release()
    }
}

/** Reads 16-bit PCM WAV files and resamples them, for the measurement path. */
object WavAudio {
    /** Decodes [file] to mono floats and its sample rate. */
    fun read(file: File): Pair<FloatArray, Int> {
        val bytes = file.readBytes()
        val buffer = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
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
    fun resample(input: FloatArray, from: Int, to: Int): FloatArray {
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
