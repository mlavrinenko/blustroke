package com.blustroke.app

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.blustroke.proto.Frame
import java.io.File
import kotlin.math.min

class MainActivity : Activity() {

    private companion object {
        const val TAG = "BlustrokeProbe"
        const val PERMISSION_REQUEST = 1
        const val CONNECT_REQUEST = 2
        const val WAV = "sample.wav"
        const val CHUNK_SAMPLES = SherpaSession.SAMPLE_RATE / 10
    }

    private lateinit var partialView: TextView
    private lateinit var statusView: TextView
    private lateinit var metricsView: TextView
    private lateinit var listenButton: Button

    private var worker: Thread? = null
    private var link: DongleLink? = null
    private var pendingAction: (() -> Unit)? = null

    @Volatile
    private var running = false

    private val busListener: (DictationBus.State) -> Unit = { state -> render(state) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        listenButton = Button(this).apply { text = "Listen" }
        val startWav = Button(this).apply { text = "Start WAV" }
        val stop = Button(this).apply { text = "Stop" }

        partialView = TextView(this).apply {
            textSize = 22f
            setTextColor(getColor(R.color.oled_text))
        }
        statusView = TextView(this).apply {
            textSize = 13f
            setTextColor(getColor(R.color.oled_text_dim))
        }
        metricsView = TextView(this).apply {
            textSize = 12f
            setTextColor(getColor(R.color.oled_text_dim))
        }

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(listenButton)
            addView(startWav)
            addView(stop)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
            addView(buttons)
            addView(partialView)
            addView(statusView)
            addView(metricsView)
        }
        setContentView(ScrollView(this).apply { addView(content) })

        listenButton.setOnClickListener { toggleListen() }
        startWav.setOnClickListener { startWav() }
        stop.setOnClickListener { stopProbe() }

        appendLog("assets in ${modelDir().absolutePath}")
        if (intent?.getBooleanExtra("selftest", false) == true) {
            appendLog("selftest: connecting to the dongle")
            connectAndSend("hello from the app")
        }
        if (intent?.getBooleanExtra("autorun", false) == true) {
            startWav()
        }
        if (intent?.getBooleanExtra("autolisten", false) == true) {
            listenButton.post { toggleListen() }
        }
    }

    override fun onResume() {
        super.onResume()
        render(DictationBus.addListener(busListener))
    }

    override fun onPause() {
        DictationBus.removeListener(busListener)
        super.onPause()
    }

    override fun onDestroy() {
        stopProbe()
        super.onDestroy()
    }

    // --- dictation toggle -------------------------------------------------

    private fun toggleListen() {
        if (DictationBus.state.phase == DictationBus.Phase.LISTENING ||
            DictationBus.state.phase == DictationBus.Phase.STARTING
        ) {
            startService(
                Intent(this, DictationService::class.java).setAction(DictationService.ACTION_STOP),
            )
            return
        }
        val needed = Permissions.runtime(Build.VERSION.SDK_INT, withNotifications = true)
        val missing = Permissions.missing(this, needed)
        if (missing.isNotEmpty()) {
            pendingAction = { startListening() }
            requestPermissions(missing.toTypedArray(), PERMISSION_REQUEST)
            return
        }
        startListening()
    }

    private fun startListening() {
        startForegroundService(
            Intent(this, DictationService::class.java).setAction(DictationService.ACTION_START),
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val action = pendingAction
        pendingAction = null
        when (requestCode) {
            PERMISSION_REQUEST -> if (grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                action?.invoke()
            } else {
                appendLog("permission denied; dictation needs the microphone")
            }

            CONNECT_REQUEST -> if (grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                action?.invoke()
            } else {
                appendLog("Bluetooth/location permission denied")
            }
        }
    }

    private fun render(state: DictationBus.State) {
        partialView.text = if (state.text.isEmpty()) "…" else state.text
        listenButton.text = when (state.phase) {
            DictationBus.Phase.LISTENING, DictationBus.Phase.STARTING -> "Stop listening"
            else -> "Listen"
        }
        val phase = when (state.phase) {
            DictationBus.Phase.IDLE -> "idle"
            DictationBus.Phase.STARTING -> "starting"
            DictationBus.Phase.LISTENING -> "listening"
            DictationBus.Phase.ERROR -> "error"
        }
        val link = describeLink(state.link)
        statusView.text = if (state.message.isEmpty()) "$phase · $link" else "$phase · $link · ${state.message}"
    }

    private fun describeLink(state: LinkState): String = when (state) {
        LinkState.Idle -> "link idle"
        LinkState.Scanning -> "scanning"
        LinkState.Connecting -> "connecting"
        is LinkState.Linked -> if (state.bonded) "linked (bonded)" else "linked"
        is LinkState.Pairing -> "pairing: ${state.detail}"
        is LinkState.Failed -> "link failed: ${state.message}"
    }

    // --- task-1 selftest --------------------------------------------------

    private fun connectAndSend(text: String) {
        val needed = Permissions.runtime(Build.VERSION.SDK_INT, withNotifications = false)
        val missing = Permissions.missing(this, needed)
        if (missing.isNotEmpty()) {
            pendingAction = { doConnectAndSend(text) }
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

    // --- WAV probe (measurement path) -------------------------------------

    private fun startWav() {
        if (running) {
            appendLog("already running")
            return
        }
        running = true
        worker = Thread {
            try {
                runWav()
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
        worker?.join(2_000)
        worker = null
    }

    private fun runWav() {
        val file = File(modelDir(), WAV)
        if (!file.isFile) {
            appendLog("missing ${file.absolutePath}; push models first")
            return
        }
        val missing = SherpaSession.missing(modelDir())
        if (missing.isNotEmpty()) {
            appendLog("missing model file(s): ${missing.joinToString()}")
            return
        }
        val (pcm, rate) = WavAudio.read(file)
        val samples = WavAudio.resample(pcm, rate, SherpaSession.SAMPLE_RATE)
        appendLog("WAV ${file.name}: ${"%.2f".format(pcm.size.toDouble() / rate)}s @ ${rate}Hz")
        val session = SherpaSession.build(modelDir()) { appendLog(it) }
        try {
            val started = SystemClock.elapsedRealtimeNanos()
            var audioSamples = 0L
            var i = 0
            while (running && i < samples.size) {
                val n = min(CHUNK_SAMPLES, samples.size - i)
                session.feed(samples.copyOfRange(i, i + n))
                audioSamples += n
                i += n
            }
            if (running) {
                session.finish()
            }
            val wallSec = (SystemClock.elapsedRealtimeNanos() - started) / 1e9
            val audioSec = audioSamples.toDouble() / SherpaSession.SAMPLE_RATE
            val rtf = if (audioSec > 0) wallSec / audioSec else 0.0
            appendLog(
                "audio %.2fs wall %.2fs RTF(wall/audio) %.3f (%.1fx realtime) peakRSS %.0fMB | %s"
                    .format(audioSec, wallSec, rtf, if (wallSec > 0) audioSec / wallSec else 0.0, peakRssKb() / 1024.0, session.display()),
            )
        } finally {
            session.release()
        }
    }

    private fun modelDir(): File = getExternalFilesDir(null) ?: filesDir

    private fun peakRssKb(): Long = runCatching {
        File("/proc/self/status").readLines()
            .firstOrNull { it.startsWith("VmHWM:") }
            ?.split(Regex("\\s+"))
            ?.getOrNull(1)
            ?.toLongOrNull() ?: 0L
    }.getOrDefault(0L)

    private fun appendLog(line: String) {
        Log.i(TAG, line)
        runOnUiThread {
            val existing = metricsView.text?.toString().orEmpty()
            metricsView.text = if (existing.isEmpty()) line else "$existing\n$line"
        }
    }
}
