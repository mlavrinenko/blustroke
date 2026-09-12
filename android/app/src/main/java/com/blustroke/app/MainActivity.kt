package com.blustroke.app

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.blustroke.proto.Frame
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

class MainActivity : Activity() {

    private companion object {
        const val TAG = "BlustrokeProbe"
        const val SAMPLE_RATE = 16000
        const val CHUNK_SAMPLES = SAMPLE_RATE / 10
        const val RECORD_REQUEST = 1
        const val CONNECT_REQUEST = 2
        const val ENCODER = "encoder-epoch-99-avg-1-chunk-16-left-64.int8.onnx"
        const val DECODER = "decoder-epoch-99-avg-1-chunk-16-left-64.onnx"
        const val JOINER = "joiner-epoch-99-avg-1-chunk-16-left-64.int8.onnx"
        const val TOKENS = "tokens.txt"
        const val WAV = "sample.wav"
    }

    private lateinit var partialView: TextView
    private lateinit var metricsView: TextView
    private var worker: Thread? = null
    private var link: DongleLink? = null
    private var pendingText: String? = null

    @Volatile
    private var running = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val startMic = Button(this).apply { text = "Start mic" }
        val startWav = Button(this).apply { text = "Start WAV" }
        val stop = Button(this).apply { text = "Stop" }
        val connect = Button(this).apply { text = "Connect" }

        partialView = TextView(this).apply {
            textSize = 20f
            setTextColor(getColor(R.color.oled_text))
        }
        metricsView = TextView(this).apply {
            textSize = 12f
            setTextColor(getColor(R.color.oled_text_dim))
        }

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(startMic)
            addView(startWav)
            addView(stop)
            addView(connect)
        }
        val content = LinearLayout(this).apply {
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
        connect.setOnClickListener { connectAndSend("hello from the app") }

        appendLog("assets in ${modelDir().absolutePath}")
        if (intent?.getBooleanExtra("selftest", false) == true) {
            appendLog("selftest: connecting to the dongle")
            connectAndSend("hello from the app")
        }
        if (intent?.getBooleanExtra("autorun", false) == true) {
            start(mic = intent.getBooleanExtra("mic", false))
        }
    }

    /** Task-1 selftest: connect and write one fixed snapshot once linked. */
    private fun connectAndSend(text: String) {
        val needed = Permissions.runtime(Build.VERSION.SDK_INT, withNotifications = false)
        val missing = Permissions.missing(this, needed)
        if (missing.isNotEmpty()) {
            pendingText = text
            requestPermissions(missing.toTypedArray(), CONNECT_REQUEST)
            return
        }
        doConnectAndSend(text)
    }

    private fun doConnectAndSend(text: String) {
        Thread {
            val current = link ?: DongleLink(this, { state -> appendLog("link: $state") })
                .also { link = it }
            if (!current.connect()) {
                appendLog("selftest: connect failed")
                return@Thread
            }
            runCatching { current.send(Frame.Text(text)) }
                .onSuccess { appendLog("selftest: sent \"$text\"") }
                .onFailure { appendLog("selftest: send failed: ${it.message}") }
        }.start()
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
        if (requestCode == CONNECT_REQUEST) {
            val text = pendingText
            pendingText = null
            if (grantResults.all { it == PackageManager.PERMISSION_GRANTED } && text != null) {
                doConnectAndSend(text)
            } else {
                appendLog("Bluetooth/location permission denied")
            }
        }
    }

    private fun start(mic: Boolean) {
        if (running) {
            appendLog("already running")
            return
        }
        running = true
        worker = Thread {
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
        val recognizer: OnlineRecognizer = buildRecognizer()
        val stream = recognizer.createStream()
        val startedNanos = SystemClock.elapsedRealtimeNanos()
        var audioSamples = 0L
        var committed = ""
        var partial = ""
        var latencySumMs = 0.0
        var latencyCount = 0

        fun feed(chunk: FloatArray): Boolean {
            val feedStart = SystemClock.elapsedRealtimeNanos()
            stream.acceptWaveform(chunk, SAMPLE_RATE)
            audioSamples += chunk.size
            var text = partial
            while (recognizer.isReady(stream)) {
                recognizer.decode(stream)
                text = recognizer.getResult(stream).text
            }
            if (text != partial) {
                latencySumMs += (SystemClock.elapsedRealtimeNanos() - feedStart) / 1e6
                latencyCount++
                partial = text
                renderPartial(display())
            }
            if (recognizer.isEndpoint(stream)) {
                if (partial.isNotEmpty()) {
                    committed = (committed + " " + partial).trim()
                }
                recognizer.reset(stream)
                partial = ""
                renderPartial(display())
            }
            return running
        }

        fun display(): String = (committed + " " + partial).trim()

        fun finish() {
            stream.inputFinished()
            while (recognizer.isReady(stream)) {
                recognizer.decode(stream)
            }
            partial = recognizer.getResult(stream).text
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
                audioSec, wallSec, rtf, realtime, latency, latencyCount, peakMb, text,
            )
        }

        fun release() {
            stream.release()
            recognizer.release()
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
        val buffer = intArrayOf(
            AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ),
            CHUNK_SAMPLES * 2 * 4,
        ).maxOrNull()!!
        val record = createRecorder(buffer) ?: run {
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
            val record = AudioRecord(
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

    private fun buildRecognizer(): OnlineRecognizer {
        val dir = modelDir().absolutePath
        for (name in arrayOf(ENCODER, DECODER, JOINER, TOKENS)) {
            require(File(dir, name).isFile) { "missing model file $name" }
        }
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
        appendLog("recognizer ready in ${SystemClock.elapsedRealtime() - start}ms")
        return recognizer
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

    private fun peakRssKb(): Long = runCatching {
        File("/proc/self/status").readLines()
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

    private fun resample(input: FloatArray, from: Int, to: Int): FloatArray {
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
