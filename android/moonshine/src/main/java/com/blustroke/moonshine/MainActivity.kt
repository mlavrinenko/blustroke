package com.blustroke.moonshine

import ai.moonshine.voice.JNI
import ai.moonshine.voice.Transcriber
import ai.moonshine.voice.TranscriptEvent
import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Moonshine Voice streaming probe, the counterpart to the sherpa-onnx probe in
 * the `app` module. It lives in its own application module because both engines
 * package a `libonnxruntime.so`; keeping them apart avoids a duplicate-native-
 * library clash without `pickFirsts`.
 *
 * It uses the base [Transcriber] rather than `MicTranscriber` so the same
 * engine can be fed from a WAV as fast as it consumes it (the RTF path) or from
 * `AudioRecord` at audio rate (the partial-latency path). `MicTranscriber`
 * is a thin wrapper over this class anyway; its `onText`/`onLine` callbacks
 * fall out of the `LineTextChanged`/`LineCompleted` events dispatched here.
 */
class MainActivity : Activity() {
    private companion object {
        const val TAG = "BlustrokeProbe"
        const val SAMPLE_RATE = 16000
        const val CHUNK_SAMPLES = SAMPLE_RATE / 10
        const val RECORD_REQUEST = 1
        const val UPDATE_INTERVAL_SEC = 0.5
        const val ARCH = JNI.MOONSHINE_MODEL_ARCH_TINY_STREAMING
        const val WAV = "sample.wav"
        val MODEL_FILES =
            arrayOf(
                "encoder.ort",
                "adapter.ort",
                "cross_kv.ort",
                "decoder_kv.ort",
                "frontend.model.ort",
                "frontend.weights.ort",
                "streaming_config.json",
                "tokenizer.bin",
            )
    }

    private lateinit var partialView: TextView
    private lateinit var metricsView: TextView
    private var worker: Thread? = null

    @Volatile
    private var running = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val startMic = Button(this).apply { text = "Start mic" }
        val startWav = Button(this).apply { text = "Start WAV" }
        val stop = Button(this).apply { text = "Stop" }

        partialView =
            TextView(this).apply {
                textSize = 20f
                setTextColor(getColor(R.color.oled_text))
            }
        metricsView =
            TextView(this).apply {
                textSize = 12f
                setTextColor(getColor(R.color.oled_text_dim))
            }

        val buttons =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(startMic)
                addView(startWav)
                addView(stop)
            }
        val content =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(24, 24, 24, 24)
                addView(buttons)
                addView(partialView)
                addView(metricsView)
            }
        setContentView(ScrollView(this).apply { addView(content) })

        startMic.setOnClickListener { requestMic() }
        startWav.setOnClickListener { start(mic = false) }
        stop.setOnClickListener { stopProbe() }

        appendLog("assets in ${modelDir().absolutePath}")
        if (intent?.getBooleanExtra("autorun", false) == true) {
            start(mic = intent.getBooleanExtra("mic", false))
        }
    }

    override fun onDestroy() {
        stopProbe()
        super.onDestroy()
    }

    private fun modelDir(): File = getExternalFilesDir(null) ?: filesDir

    private fun requestMic() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            start(mic = true)
        } else {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), RECORD_REQUEST)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == RECORD_REQUEST) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                start(mic = true)
            } else {
                appendLog("RECORD_AUDIO denied; use Start WAV")
            }
        }
    }

    private fun start(mic: Boolean) {
        if (running) {
            appendLog("already running")
            return
        }
        running = true
        worker =
            Thread {
                try {
                    if (mic) runMic() else runWav()
                } catch (t: Throwable) {
                    Log.e(TAG, "run failed", t)
                    appendLog("run failed: ${t.message}")
                } finally {
                    running = false
                }
            }.also { it.start() }
    }

    private fun stopProbe() {
        running = false
        worker?.join(2000)
        worker = null
    }

    private inner class Session {
        val transcriber = Transcriber()
        val stream: Int
        val startedNanos = SystemClock.elapsedRealtimeNanos()
        var audioSamples = 0L
        var committed = ""
        var partial = ""
        var latencySumMs = 0.0
        var latencyCount = 0
        private var feedStartNanos = 0L
        private var textChanged = false

        init {
            val dir = modelDir()
            for (name in MODEL_FILES) {
                require(File(dir, name).isFile) { "missing model file $name" }
            }
            transcriber.setUpdateInterval(UPDATE_INTERVAL_SEC)
            transcriber.addListener { onEvent(it) }
            val start = SystemClock.elapsedRealtime()
            transcriber.loadFromFiles(dir.absolutePath, ARCH)
            appendLog("transcriber ready in ${SystemClock.elapsedRealtime() - start}ms")
            stream = transcriber.createStream()
            transcriber.startStream(stream)
        }

        private fun onEvent(event: TranscriptEvent) {
            when (event) {
                is TranscriptEvent.LineTextChanged -> {
                    val text = event.line.text ?: ""
                    if (text != partial) {
                        textChanged = true
                        partial = text
                        renderPartial(display())
                    }
                }

                is TranscriptEvent.LineCompleted -> {
                    val text = event.line.text ?: ""
                    if (text.isNotEmpty()) {
                        committed = (committed + " " + text).trim()
                    }
                    partial = ""
                    renderPartial(display())
                }

                is TranscriptEvent.Error -> {
                    Log.e(TAG, "transcription error", event.cause)
                    appendLog("transcription error: ${event.cause.message}")
                }

                else -> {
                    Unit
                }
            }
        }

        fun feed(chunk: FloatArray): Boolean {
            feedStartNanos = SystemClock.elapsedRealtimeNanos()
            textChanged = false
            transcriber.addAudioToStream(stream, chunk, SAMPLE_RATE)
            audioSamples += chunk.size
            if (textChanged) {
                latencySumMs += (SystemClock.elapsedRealtimeNanos() - feedStartNanos) / 1e6
                latencyCount++
            }
            return running
        }

        fun display(): String = (committed + " " + partial).trim()

        fun finish() {
            transcriber.stopStream(stream)
        }

        fun report(): String {
            val audioSec = audioSamples.toDouble() / SAMPLE_RATE
            val wallSec = (SystemClock.elapsedRealtimeNanos() - startedNanos) / 1e9
            val rtf = if (audioSec > 0) wallSec / audioSec else 0.0
            val realtime = if (wallSec > 0) audioSec / wallSec else 0.0
            val latency = if (latencyCount > 0) latencySumMs / latencyCount else 0.0
            val peakMb = peakRssKb() / 1024.0
            val text = (committed + " " + partial).trim()
            return (
                "audio %.2fs wall %.2fs RTF(wall/audio) %.3f (%.1fx realtime) " +
                    "partial %.1fms n=%d peakRSS %.0fMB | %s"
            ).format(
                audioSec,
                wallSec,
                rtf,
                realtime,
                latency,
                latencyCount,
                peakMb,
                text,
            )
        }

        fun release() {
            runCatching { transcriber.freeStream(stream) }
            transcriber.close()
        }
    }

    private fun runWav() {
        val file = File(modelDir(), WAV)
        if (!file.isFile) {
            appendLog("missing ${file.absolutePath}; push models first")
            return
        }
        val (pcm, rate) = readWav16(file)
        val samples = resample(pcm, rate, SAMPLE_RATE)
        appendLog("WAV ${file.name}: ${"%.2f".format(pcm.size.toDouble() / rate)}s @ ${rate}Hz")
        val session = Session()
        try {
            renderPartial("")
            var i = 0
            while (running && i < samples.size) {
                val n = min(CHUNK_SAMPLES, samples.size - i)
                if (!session.feed(samples.copyOfRange(i, i + n))) break
                i += n
            }
            if (running) session.finish()
            publish(session.report())
        } finally {
            session.release()
        }
    }

    private fun runMic() {
        val buffer =
            intArrayOf(
                AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ),
                CHUNK_SAMPLES * 2 * 4,
            ).maxOrNull()!!
        val record =
            createRecorder(buffer) ?: run {
                appendLog("AudioRecord failed to initialize")
                return
            }
        val session = Session()
        val shorts = ShortArray(CHUNK_SAMPLES)
        try {
            renderPartial("")
            record.startRecording()
            appendLog("mic capture started")
            val seconds = intent?.getIntExtra("seconds", 8) ?: 8
            val maxSamples = SAMPLE_RATE.toLong() * seconds.coerceAtLeast(1)
            while (running) {
                val read = record.read(shorts, 0, shorts.size)
                if (read <= 0) continue
                val chunk = FloatArray(read) { shorts[it] / 32768f }
                if (!session.feed(chunk)) break
                if (session.audioSamples >= maxSamples) break
            }
            session.finish()
            publish(session.report())
        } finally {
            runCatching { record.stop() }
            record.release()
            session.release()
        }
    }

    private fun createRecorder(buffer: Int): AudioRecord? {
        for (source in intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
        )) {
            val record =
                AudioRecord(
                    source,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    buffer,
                )
            if (record.state == AudioRecord.STATE_INITIALIZED) return record
            record.release()
        }
        return null
    }

    private fun renderPartial(text: String) {
        runOnUiThread { partialView.text = if (text.isEmpty()) "…" else text }
    }

    private fun publish(line: String) {
        appendLog(line)
    }

    private fun appendLog(line: String) {
        Log.i(TAG, line)
        runOnUiThread {
            val existing = metricsView.text?.toString().orEmpty()
            metricsView.text = if (existing.isEmpty()) line else "$existing\n$line"
        }
    }

    private fun peakRssKb(): Long =
        runCatching {
            File("/proc/self/status")
                .readLines()
                .firstOrNull { it.startsWith("VmHWM:") }
                ?.split(Regex("\\s+"))
                ?.getOrNull(1)
                ?.toLongOrNull() ?: 0L
        }.getOrDefault(0L)

    private fun readWav16(file: File): Pair<FloatArray, Int> {
        val bytes = file.readBytes()
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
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

    private fun resample(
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
