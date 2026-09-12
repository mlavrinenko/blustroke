package com.blustroke.app

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.blustroke.proto.Frame
import java.io.File
import kotlin.math.min

/**
 * The single dictation screen.
 *
 * One black, OLED-safe screen: the Listen toggle, the live transcript, a
 * status line (engine, model, link, bond), on-screen pairing steps that follow
 * the link state, a clear warning when the model files are missing, and the
 * WAV probe kept reachable for measurements.
 */
class MainActivity : Activity() {

    private companion object {
        const val TAG = "BlustrokeProbe"
        const val PERMISSION_REQUEST = 1
        const val CONNECT_REQUEST = 2
        const val WAV = "sample.wav"
        const val ENGINE = "sherpa-onnx"
        const val CHUNK_SAMPLES = SherpaSession.SAMPLE_RATE / 10

        /** Where the model check/download state machine currently is. */
        enum class ModelPhase { CHECKING, MISSING, DOWNLOADING, READY, ERROR }
    }

    private lateinit var listenButton: Button
    private lateinit var statusView: TextView
    private lateinit var nextStepView: TextView
    private lateinit var partialView: TextView
    private lateinit var modelWarning: TextView
    private lateinit var downloadButton: Button
    private lateinit var metricsView: TextView

    private var worker: Thread? = null
    private var link: DongleLink? = null
    private var pendingAction: (() -> Unit)? = null
    private var lastMessage = ""

    private var catalog: List<ModelFile> = emptyList()
    private var modelPhase = ModelPhase.CHECKING
    private var modelMessage = ""
    private var modelMissing: List<String> = emptyList()
    private var modelThread: Thread? = null

    /** Set by the `autolisten` extra; fires once verification reports ready. */
    private var autoListen = false

    /**
     * Bumped whenever a new model task starts or the screen dies. A worker
     * posts its result on the main thread and drops it if the id moved on, so
     * a stale verification or download can never overwrite newer state.
     */
    private var modelGeneration = 0

    @Volatile
    private var running = false

    private val busListener: (DictationBus.State) -> Unit = { state -> render(state) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildContent())
        render(DictationBus.state)

        listenButton.setOnClickListener { toggleListen() }
        downloadButton.setOnClickListener { startDownload() }
        refreshModel()

        if (intent?.getBooleanExtra("selftest", false) == true) {
            appendLog("selftest: connecting to the dongle")
            connectAndSend("hello from the app")
        }
        if (intent?.getBooleanExtra("autolisten", false) == true) {
            autoListen = true
        }
        if (intent?.getBooleanExtra("autorun", false) == true) {
            startWav()
        }
        if (intent?.getBooleanExtra("download", false) == true) {
            downloadButton.post { startDownload() }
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
        stopModelWork()
        super.onDestroy()
    }

    // --- screen -----------------------------------------------------------

    private fun buildContent(): View {
        val header = TextView(this).apply {
            text = ENGINE
            textSize = 13f
            setTextColor(getColor(R.color.oled_text_dim))
            setPadding(0, 0, 0, 8)
        }
        statusView = TextView(this).apply {
            textSize = 14f
            setTextColor(getColor(R.color.oled_text))
        }
        nextStepView = TextView(this).apply {
            textSize = 15f
            setTextColor(getColor(R.color.oled_warn))
            setPadding(0, 8, 0, 16)
        }
        listenButton = Button(this).apply { text = "Listen" }
        partialView = TextView(this).apply {
            textSize = 24f
            setTextColor(getColor(R.color.oled_text))
            setPadding(0, 24, 0, 24)
        }
        modelWarning = TextView(this).apply {
            textSize = 14f
            setTextColor(getColor(R.color.oled_warn))
            visibility = View.GONE
        }
        downloadButton = Button(this).apply {
            text = getString(R.string.model_download)
            visibility = View.GONE
        }
        val instructions = TextView(this).apply {
            text = getString(R.string.instructions)
            textSize = 13f
            setTextColor(getColor(R.color.oled_text_dim))
            setPadding(0, 24, 0, 24)
        }
        val debugLabel = TextView(this).apply {
            text = "Debug"
            textSize = 12f
            setTextColor(getColor(R.color.oled_text_dim))
        }
        val wavButton = Button(this).apply { text = "Run WAV probe" }
        wavButton.setOnClickListener { startWav() }
        metricsView = TextView(this).apply {
            textSize = 11f
            setTextColor(getColor(R.color.oled_text_dim))
            setPadding(0, 8, 0, 0)
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
            addView(header)
            addView(statusView)
            addView(nextStepView)
            addView(listenButton)
            addView(partialView)
            addView(modelWarning)
            addView(downloadButton)
            addView(instructions)
            addView(debugLabel)
            addView(wavButton)
            addView(metricsView)
        }
        return ScrollView(this).apply { addView(content) }
    }

    private fun render(state: DictationBus.State) {
        partialView.text = if (state.text.isEmpty()) "…" else state.text
        listenButton.text = when (state.phase) {
            DictationBus.Phase.LISTENING, DictationBus.Phase.STARTING -> "Stop listening"
            else -> "Listen"
        }
        nextStepView.text = nextStep(state)
        renderModel()
        if (state.message.isNotEmpty() && state.message != lastMessage) {
            lastMessage = state.message
            appendLog(state.message)
        }
    }

    // --- model check and download -----------------------------------------

    private fun modelStatus(): String = when (modelPhase) {
        ModelPhase.READY -> "model ready"
        ModelPhase.CHECKING -> "model checking"
        ModelPhase.DOWNLOADING -> "model downloading"
        ModelPhase.MISSING, ModelPhase.ERROR -> "model missing"
    }

    /** Renders the status line and the warning/progress area, gating Listen. */
    private fun renderModel() {
        val link = DictationBus.state.link
        statusView.text =
            "engine $ENGINE · ${modelStatus()} · ${describeLink(link)} · ${describeBond(link)}"
        listenButton.isEnabled = modelPhase == ModelPhase.READY
        downloadButton.text = getString(R.string.model_download)
        when (modelPhase) {
            ModelPhase.READY -> {
                modelWarning.visibility = View.GONE
                downloadButton.visibility = View.GONE
            }

            ModelPhase.CHECKING -> {
                modelWarning.visibility = View.VISIBLE
                modelWarning.text = getString(R.string.model_checking)
                downloadButton.visibility = View.GONE
            }

            ModelPhase.MISSING, ModelPhase.ERROR -> {
                modelWarning.visibility = View.VISIBLE
                val missing = getString(
                    R.string.model_missing,
                    modelMissing.joinToString(),
                    modelDir().absolutePath,
                )
                modelWarning.text = if (modelMessage.isEmpty()) missing else "$missing\n$modelMessage"
                downloadButton.visibility = View.VISIBLE
                if (modelPhase == ModelPhase.ERROR) {
                    downloadButton.text = getString(R.string.model_retry)
                }
            }

            ModelPhase.DOWNLOADING -> {
                modelWarning.visibility = View.VISIBLE
                modelWarning.text = modelMessage
                downloadButton.visibility = View.GONE
            }
        }
    }

    /** Verifies the catalog against the files dir on a worker thread. */
    private fun refreshModel() {
        val generation = ++modelGeneration
        modelPhase = ModelPhase.CHECKING
        modelMessage = ""
        modelMissing = emptyList()
        renderModel()
        val entries = loadCatalog()
        catalog = entries
        if (entries.isEmpty()) {
            modelPhase = ModelPhase.ERROR
            modelMessage = getString(R.string.model_catalog_error)
            renderModel()
            return
        }
        val dir = modelDir()
        modelThread = Thread {
            val missing = ModelStore.missing(dir, entries)
            runOnUiThread {
                if (generation != modelGeneration) return@runOnUiThread
                modelMissing = missing.map { it.name }
                val ready = missing.isEmpty()
                modelPhase = if (ready) ModelPhase.READY else ModelPhase.MISSING
                renderModel()
                if (ready) startAutoListen()
            }
        }.also { it.start() }
    }

    private fun startAutoListen() {
        if (!autoListen) return
        autoListen = false
        toggleListen()
    }

    private fun loadCatalog(): List<ModelFile> = runCatching {
        ModelCatalog.load(assets)
    }.getOrElse {
        Log.e(TAG, "cannot load ${ModelCatalog.ASSET}", it)
        emptyList()
    }

    /** Fetches every missing catalog file, then re-verifies. */
    private fun startDownload() {
        if (catalog.isEmpty()) {
            refreshModel()
            return
        }
        val generation = ++modelGeneration
        val dir = modelDir()
        modelPhase = ModelPhase.DOWNLOADING
        modelMessage = getString(R.string.model_downloading)
        renderModel()
        modelThread = Thread {
            try {
                ModelDownloader.download(dir, catalog, HttpFetcher) { entry, done, total ->
                    val line = progressLine(entry.name, done, total)
                    runOnUiThread {
                        if (generation != modelGeneration) return@runOnUiThread
                        modelMessage = line
                        renderModel()
                    }
                }
                runOnUiThread {
                    if (generation != modelGeneration) return@runOnUiThread
                    modelPhase = ModelPhase.READY
                    modelMissing = emptyList()
                    modelMessage = ""
                    renderModel()
                }
            } catch (t: Throwable) {
                Log.e(TAG, "model download failed", t)
                runOnUiThread {
                    if (generation != modelGeneration) return@runOnUiThread
                    modelPhase = ModelPhase.ERROR
                    modelMessage = getString(
                        R.string.model_download_failed,
                        t.message ?: t.javaClass.simpleName,
                    )
                    renderModel()
                }
            }
        }.also { it.start() }
    }

    private fun progressLine(name: String, done: Long, total: Long): String =
        if (total > 0) {
            getString(R.string.model_progress, name, done * 100 / total, mb(done), mb(total))
        } else {
            getString(R.string.model_progress_unknown, name, mb(done))
        }

    private fun mb(bytes: Long): String = "%.1f".format(bytes / 1_000_000.0)

    /** Invalidates any in-flight model task so its result is ignored. */
    private fun stopModelWork() {
        modelGeneration++
        modelThread?.join(500)
        modelThread = null
    }

    private fun describeLink(state: LinkState): String = when (state) {
        LinkState.Idle -> "link idle"
        LinkState.Scanning -> "link scanning"
        LinkState.Connecting -> "link connecting"
        is LinkState.Linked -> "link linked"
        is LinkState.Pairing -> "link pairing"
        is LinkState.Failed -> "link failed"
    }

    private fun describeBond(state: LinkState): String = when (state) {
        is LinkState.Linked -> if (state.bonded) "bond yes" else "bond no"
        is LinkState.Pairing -> "bond needed"
        else -> "bond unknown"
    }

    private fun nextStep(state: DictationBus.State): String = when (val linkState = state.link) {
        LinkState.Idle -> getString(R.string.step_plug)
        LinkState.Scanning, LinkState.Connecting -> getString(R.string.step_searching)
        is LinkState.Linked -> getString(R.string.step_linked)
        is LinkState.Pairing -> linkState.detail
        is LinkState.Failed -> linkState.message
    }

    // --- dictation toggle -------------------------------------------------

    private fun toggleListen() {
        val phase = DictationBus.state.phase
        if (phase == DictationBus.Phase.LISTENING || phase == DictationBus.Phase.STARTING) {
            startService(
                Intent(this, DictationService::class.java).setAction(DictationService.ACTION_STOP),
            )
            return
        }
        if (modelPhase != ModelPhase.READY) {
            appendLog("model not ready")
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
        val granted = grantResults.all { it == PackageManager.PERMISSION_GRANTED }
        when (requestCode) {
            PERMISSION_REQUEST -> if (granted) {
                action?.invoke()
            } else {
                appendLog("permission denied; dictation needs the microphone")
            }

            CONNECT_REQUEST -> if (granted) {
                action?.invoke()
            } else {
                appendLog("Bluetooth/location permission denied")
            }
        }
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
        if (catalog.isEmpty()) {
            appendLog("model catalog unavailable")
            return
        }
        val file = File(modelDir(), WAV)
        if (!file.isFile) {
            appendLog("missing ${file.absolutePath}; download or push models first")
            return
        }
        val missing = ModelStore.missing(modelDir(), catalog)
        if (missing.isNotEmpty()) {
            appendLog("missing model file(s): ${missing.joinToString { it.name }}")
            return
        }
        val (pcm, rate) = WavAudio.read(file)
        val samples = WavAudio.resample(pcm, rate, SherpaSession.SAMPLE_RATE)
        appendLog("WAV ${file.name}: ${"%.2f".format(pcm.size.toDouble() / rate)}s @ ${rate}Hz")
        val session = SherpaSession.build(modelDir(), catalog) { appendLog(it) }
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
