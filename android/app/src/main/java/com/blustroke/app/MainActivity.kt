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
import com.blustroke.proto.ENTER
import com.blustroke.proto.Frame
import com.blustroke.proto.Mods
import com.blustroke.proto.isChordKey
import java.io.File
import kotlin.math.min

/**
 * The single dictation screen.
 *
 * One black, OLED-safe screen: the Listen toggle, the live transcript, a
 * status line (engine, model, link, bond), on-screen pairing steps that follow
 * the link state, the model picker with download/activate/delete per entry, a
 * clear warning when the active model is missing, and the WAV probe kept
 * reachable for measurements.
 */
class MainActivity : Activity() {

    private companion object {
        const val TAG = "BlustrokeProbe"
        const val PERMISSION_REQUEST = 1
        const val CONNECT_REQUEST = 2
        const val WAV = "sample.wav"
        const val ENGINE = "sherpa-onnx"
        const val CHUNK_SAMPLES = SherpaSession.SAMPLE_RATE / 10

        /** Where the active-model check/download state machine currently is. */
        enum class ModelPhase { CHECKING, MISSING, DOWNLOADING, READY, ERROR }
    }

    private lateinit var listenButton: Button
    private lateinit var sendEnterButton: Button
    private lateinit var sendCtrlEnterButton: Button
    private lateinit var statusView: TextView
    private lateinit var nextStepView: TextView
    private lateinit var partialView: TextView
    private lateinit var modelWarning: TextView
    private lateinit var downloadButton: Button
    private lateinit var pickerContainer: LinearLayout
    private lateinit var metricsView: TextView

    private var worker: Thread? = null
    private var link: DongleLink? = null
    private var pendingAction: (() -> Unit)? = null
    private var lastMessage = ""

    private lateinit var prefs: ModelPrefs
    private var catalog: List<ModelEntry> = emptyList()
    private var active: ModelEntry? = null

    /** Per-entry installed (all files present and hashed true) state. */
    private var installed: Map<String, Boolean> = emptyMap()
    private var activeMissing: List<String> = emptyList()
    private var activeError = ""
    private var modelPhase = ModelPhase.CHECKING
    private var downloading: ModelEntry? = null
    private var downloadMessage = ""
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
        prefs = ModelPrefs(this)
        setContentView(buildContent())
        render(DictationBus.state)

        listenButton.setOnClickListener { toggleListen() }
        sendEnterButton.setOnClickListener { sendChord("Enter", Mods.NONE, ENTER) }
        sendCtrlEnterButton.setOnClickListener { sendChord("Ctrl+Enter", Mods.CTRL, ENTER) }
        downloadButton.setOnClickListener { active?.let { startDownload(it) } }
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
            downloadButton.post { active?.let { startDownload(it) } }
        }
        // Headless test hook: `--ez sendchord enter` or `--ez sendchord ctrl+enter`
        // connects and presses the chord without a tap, mirroring `selftest`.
        when (intent?.getStringExtra("sendchord")) {
            null -> Unit
            "enter" -> sendChord("Enter", Mods.NONE, ENTER)
            "ctrl+enter" -> sendChord("Ctrl+Enter", Mods.CTRL, ENTER)
            else -> appendLog("sendchord: unknown chord")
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
        sendEnterButton = Button(this).apply { text = "Send Enter" }
        sendCtrlEnterButton = Button(this).apply { text = "Ctrl+Enter (submit)" }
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
        val modelLabel = TextView(this).apply {
            text = getString(R.string.models_label)
            textSize = 13f
            setTextColor(getColor(R.color.oled_text_dim))
            setPadding(0, 16, 0, 4)
        }
        pickerContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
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
            addView(sendEnterButton)
            addView(sendCtrlEnterButton)
            addView(partialView)
            addView(modelWarning)
            addView(downloadButton)
            addView(modelLabel)
            addView(pickerContainer)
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
        val chordsOk = (state.link as? LinkState.Linked)?.let {
            chordSupported(it.protocolVersion)
        } ?: true
        sendEnterButton.isEnabled = chordsOk
        sendCtrlEnterButton.isEnabled = chordsOk
        nextStepView.text = nextStep(state)
        renderModel()
        if (state.message.isNotEmpty() && state.message != lastMessage) {
            lastMessage = state.message
            appendLog(state.message)
        }
    }

    // --- model check and download -----------------------------------------

    /** Renders the status line and the warning/progress area, gating Listen. */
    private fun renderModel() {
        val link = DictationBus.state.link
        val modelStatus = when {
            downloading != null -> "downloading ${downloading?.id}"
            modelPhase == ModelPhase.READY -> "model ready"
            modelPhase == ModelPhase.CHECKING -> "model checking"
            else -> "model missing"
        }
        statusView.text =
            "engine $ENGINE · $modelStatus · ${describeLink(link)} · ${describeBond(link)}"
        listenButton.isEnabled = modelPhase == ModelPhase.READY
        downloadButton.text = getString(R.string.model_download)
        when {
            downloading != null -> {
                modelWarning.visibility = View.VISIBLE
                modelWarning.text = downloadMessage
                downloadButton.visibility = View.GONE
            }

            modelPhase == ModelPhase.CHECKING -> {
                modelWarning.visibility = View.VISIBLE
                modelWarning.text = getString(R.string.model_checking)
                downloadButton.visibility = View.GONE
            }

            modelPhase == ModelPhase.READY -> {
                modelWarning.visibility = View.GONE
                downloadButton.visibility = View.GONE
            }

            else -> {
                modelWarning.visibility = View.VISIBLE
                val entry = active
                val missing = getString(
                    R.string.model_missing,
                    entry?.name ?: "?",
                    activeMissing.joinToString(),
                    modelDir().absolutePath,
                )
                modelWarning.text = if (activeError.isEmpty()) missing else "$missing\n$activeError"
                downloadButton.visibility = View.VISIBLE
                if (modelPhase == ModelPhase.ERROR) {
                    downloadButton.text = getString(R.string.model_retry)
                }
            }
        }
    }

    /** Rebuilds the per-entry picker rows from the catalog and current state. */
    private fun renderPicker() {
        pickerContainer.removeAllViews()
        for (entry in catalog) {
            pickerContainer.addView(modelRow(entry))
        }
    }

    private fun modelRow(entry: ModelEntry): View {
        val isActive = active?.id == entry.id
        val isInstalled = installed[entry.id] == true
        val isDownloading = downloading?.id == entry.id

        val title = TextView(this).apply {
            text = entry.name
            textSize = 15f
            setTextColor(getColor(R.color.oled_text))
            setPadding(0, 12, 0, 0)
        }
        val meta = TextView(this).apply {
            text = getString(
                R.string.model_row_meta,
                entry.sizeMb,
                entry.mode.label,
                entry.language,
                entry.rtf,
                entry.memoryMb,
            )
            textSize = 12f
            setTextColor(getColor(R.color.oled_text_dim))
        }
        val status = TextView(this).apply {
            text = when {
                isDownloading -> getString(R.string.model_row_downloading)
                isActive && isInstalled -> getString(R.string.model_row_active)
                isActive -> getString(R.string.model_row_active_missing)
                isInstalled -> getString(R.string.model_row_installed)
                else -> getString(R.string.model_row_available)
            }
            textSize = 12f
            setTextColor(getColor(R.color.oled_warn))
        }
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        if (!isInstalled && !isDownloading) {
            actions.addView(rowButton(getString(R.string.model_download_short)) { startDownload(entry) })
        }
        if (isInstalled && !isActive) {
            actions.addView(rowButton(getString(R.string.model_activate)) { activate(entry) })
        }
        if (isInstalled && !entry.isDefault) {
            actions.addView(rowButton(getString(R.string.model_delete)) { delete(entry) })
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(title)
            addView(meta)
            addView(status)
            addView(actions)
        }
    }

    private fun rowButton(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            setOnClickListener { action() }
        }

    /** Loads the catalog, migrates a legacy install and verifies every entry. */
    private fun refreshModel() {
        val generation = ++modelGeneration
        modelPhase = ModelPhase.CHECKING
        activeError = ""
        activeMissing = emptyList()
        renderModel()
        renderPicker()
        val entries = loadCatalog()
        catalog = entries
        if (entries.isEmpty()) {
            modelPhase = ModelPhase.ERROR
            activeError = getString(R.string.model_catalog_error)
            renderModel()
            return
        }
        active = ModelSelection.resolve(entries, prefs.activeId())
        val base = modelDir()
        modelThread = Thread {
            ModelSelection.migrateLegacy(base, entries)
            val missing = entries.associate { it.id to ModelSelection.missing(base, it) }
            runOnUiThread {
                if (generation != modelGeneration) return@runOnUiThread
                applyStatus(missing)
            }
        }.also { it.start() }
    }

    /** Applies a fresh per-entry missing map to the views. Main thread only. */
    private fun applyStatus(missing: Map<String, List<ModelFile>>) {
        installed = missing.mapValues { it.value.isEmpty() }
        val entry = active
        activeMissing = if (entry == null) emptyList() else missing[entry.id].orEmpty().map { it.name }
        modelPhase = if (entry != null && installed[entry.id] == true) ModelPhase.READY else ModelPhase.MISSING
        renderModel()
        renderPicker()
        if (modelPhase == ModelPhase.READY) startAutoListen()
    }

    private fun startAutoListen() {
        if (!autoListen) return
        autoListen = false
        toggleListen()
    }

    private fun loadCatalog(): List<ModelEntry> = runCatching {
        ModelCatalog.load(assets)
    }.getOrElse {
        Log.e(TAG, "cannot load ${ModelCatalog.ASSET}", it)
        emptyList()
    }

    /** Fetches every missing file of [entry], then re-verifies all entries. */
    private fun startDownload(entry: ModelEntry) {
        if (downloading != null) {
            appendLog("a download is already running")
            return
        }
        val generation = ++modelGeneration
        val base = modelDir()
        downloading = entry
        downloadMessage = getString(R.string.model_download_named, entry.name)
        activeError = ""
        renderModel()
        renderPicker()
        modelThread = Thread {
            try {
                val dir = ModelSelection.modelDir(base, entry.id)
                ModelDownloader.download(dir, entry.files, HttpFetcher) { file, done, total ->
                    val line = progressLine(file.name, done, total)
                    runOnUiThread {
                        if (generation != modelGeneration) return@runOnUiThread
                        downloadMessage = line
                        renderModel()
                    }
                }
                val missing = catalog.associate { it.id to ModelSelection.missing(base, it) }
                runOnUiThread {
                    if (generation != modelGeneration) return@runOnUiThread
                    downloading = null
                    downloadMessage = ""
                    applyStatus(missing)
                }
            } catch (t: Throwable) {
                Log.e(TAG, "model download failed", t)
                runOnUiThread {
                    if (generation != modelGeneration) return@runOnUiThread
                    downloading = null
                    activeError = getString(
                        R.string.model_download_failed,
                        t.message ?: t.javaClass.simpleName,
                    )
                    modelPhase = ModelPhase.ERROR
                    renderModel()
                    renderPicker()
                }
            }
        }.also { it.start() }
    }

    private fun activate(entry: ModelEntry) {
        if (installed[entry.id] != true) {
            appendLog("download ${entry.name} before activating it")
            return
        }
        prefs.setActiveId(entry.id)
        appendLog("active model: ${entry.name}")
        refreshModel()
    }

    /** Deletes a non-default entry; an active one falls back to the default. */
    private fun delete(entry: ModelEntry) {
        if (entry.isDefault) return
        val dir = ModelSelection.modelDir(modelDir(), entry.id)
        for (file in entry.files) {
            File(dir, file.name).delete()
        }
        dir.delete()
        if (active?.id == entry.id) {
            val fallback = catalog.first { it.isDefault }
            prefs.setActiveId(fallback.id)
            appendLog("active model deleted; falling back to ${fallback.name}")
        } else {
            appendLog("deleted model ${entry.name}")
        }
        refreshModel()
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
        is LinkState.Linked -> if (chordSupported(linkState.protocolVersion)) {
            getString(R.string.step_linked)
        } else {
            getString(R.string.step_firmware_old)
        }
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

    // --- chord send -------------------------------------------------------

    /**
     * Sends one allowlisted chord. While the service is listening it goes
     * through the service's live link; otherwise the screen connects its own.
     * Any failure is a logged line, never a crash.
     */
    private fun sendChord(name: String, mods: Mods, scancode: Int) {
        if (!isChordKey(scancode)) {
            appendLog("refusing $name: not on the chord allowlist")
            return
        }
        val phase = DictationBus.state.phase
        if (phase == DictationBus.Phase.LISTENING || phase == DictationBus.Phase.STARTING) {
            startService(
                Intent(this, DictationService::class.java)
                    .setAction(DictationService.ACTION_SEND_KEY)
                    .putExtra(DictationService.EXTRA_MODS, mods.bits)
                    .putExtra(DictationService.EXTRA_SCANCODE, scancode),
            )
            appendLog("send: $name")
            return
        }
        sendChordDirect(name, mods, scancode)
    }

    private fun sendChordDirect(name: String, mods: Mods, scancode: Int) {
        val needed = Permissions.runtime(Build.VERSION.SDK_INT, withNotifications = false)
        val missing = Permissions.missing(this, needed)
        if (missing.isNotEmpty()) {
            pendingAction = { sendChordDirect(name, mods, scancode) }
            requestPermissions(missing.toTypedArray(), CONNECT_REQUEST)
            return
        }
        Thread {
            val current = screenLink()
            if (!current.connect()) {
                appendLog("send $name failed: no link")
                return@Thread
            }
            runCatching { current.send(Frame.Key(mods, scancode)) }
                .onSuccess { appendLog("sent $name") }
                .onFailure { appendLog("send $name failed: ${it.message}") }
        }.start()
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
            val current = screenLink()
            if (!current.connect()) {
                appendLog("selftest: connect failed")
                return@Thread
            }
            runCatching { current.send(Frame.Text(text)) }
                .onSuccess { appendLog("selftest: sent \"$text\"") }
                .onFailure { appendLog("selftest: send failed: ${it.message}") }
        }.start()
    }

    /**
     * The screen's own link for a chord or selftest while the service is not
     * listening. It feeds [DictationBus] too, so the version it reads reaches
     * the chord controls and the compatibility line.
     */
    private fun screenLink(): DongleLink = link ?: DongleLink(
        this,
        { state ->
            appendLog("link: $state")
            DictationBus.update { it.copy(link = state) }
        },
    ).also { link = it }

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
        val entry = active
        if (entry == null) {
            appendLog("model catalog unavailable")
            return
        }
        val base = modelDir()
        val file = File(base, WAV)
        if (!file.isFile) {
            appendLog("missing ${file.absolutePath}; download or push models first")
            return
        }
        val missing = ModelSelection.missing(base, entry)
        if (missing.isNotEmpty()) {
            appendLog("missing model file(s): ${missing.joinToString { it.name }}")
            return
        }
        val (pcm, rate) = WavAudio.read(file)
        val samples = WavAudio.resample(pcm, rate, SherpaSession.SAMPLE_RATE)
        appendLog("WAV ${file.name}: ${"%.2f".format(pcm.size.toDouble() / rate)}s @ ${rate}Hz")
        appendLog("model ${entry.id} (${entry.mode.label}, ${entry.sizeMb} MB)")
        val dir = ModelSelection.modelDir(base, entry.id)
        val session = SherpaSession.build(dir, entry.files) { appendLog(it) }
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
