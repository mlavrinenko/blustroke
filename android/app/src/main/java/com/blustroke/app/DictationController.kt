package com.blustroke.app

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.blustroke.app.ui.dictate.audioLive
import com.blustroke.app.ui.dictate.clearedByClose
import com.blustroke.app.ui.dictate.closeStopsMic
import com.blustroke.app.ui.keys.KeyRegistryController
import com.blustroke.app.ui.sessions.SessionsState
import com.blustroke.proto.ENTER
import com.blustroke.proto.Frame
import com.blustroke.proto.Mods
import com.blustroke.proto.ProcessMetrics
import com.blustroke.proto.WavAudio
import java.io.File
import kotlin.math.min

/** Where the active-model check/download state machine currently is. */
enum class ModelPhase { CHECKING, MISSING, DOWNLOADING, READY, ERROR }

/** The live progress of the one running model download. */
data class DownloadState(
    val entryId: String,
    val fileName: String,
    val done: Long,
    val total: Long,
    val verifying: Boolean,
)

/** A failed download, tied to the entry that was being fetched. */
data class DownloadFailure(
    val entryId: String,
    val message: String,
)

/**
 * Everything the Dictate, Models and Settings destinations render and do.
 *
 * This is the old `MainActivity` behaviour lifted out of the view tree: the
 * service/link wiring, the model readiness gate, the download/activate/delete
 * machine, the chord path and the WAV probe are unchanged; only the rendering
 * moved to Compose. [DictationBus] remains the single source of truth for live
 * dictation state, and the controller mirrors it into snapshot state.
 */
class DictationController(
    private val activity: ComponentActivity,
) {
    companion object {
        const val TAG = "BlustrokeProbe"
        const val PERMISSION_REQUEST = 1
        const val CONNECT_REQUEST = 2
        const val ENGINE = "sherpa-onnx"
        private const val WAV = "sample.wav"
        private const val CHUNK_SAMPLES = SherpaSession.SAMPLE_RATE / 10
    }

    // --- observable state -------------------------------------------------

    var dictation by mutableStateOf(DictationBus.state)
        private set

    var modelPhase by mutableStateOf(ModelPhase.CHECKING)
        private set

    var catalog by mutableStateOf<List<ModelEntry>>(emptyList())
        private set

    /** The display-name registry the model coverage labels resolve through. */
    var languages by mutableStateOf(LanguageCatalog.EMPTY)
        private set

    /** The host layout registry the device picker and typing plans resolve through. */
    var layouts by mutableStateOf(LayoutCatalog.EMPTY)
        private set

    var active by mutableStateOf<ModelEntry?>(null)
        private set

    var installed by mutableStateOf<Map<String, Boolean>>(emptyMap())
        private set

    var activeMissing by mutableStateOf<List<String>>(emptyList())
        private set

    var activeError by mutableStateOf("")
        private set

    var downloadingId by mutableStateOf<String?>(null)
        private set

    var downloadMessage by mutableStateOf("")
        private set

    /** The running download's structured progress, or null when idle. */
    var downloadState by mutableStateOf<DownloadState?>(null)
        private set

    /** The last failed download and its entry, cleared on retry or refresh. */
    var downloadFailure by mutableStateOf<DownloadFailure?>(null)
        private set

    /** Every diarization bundle the catalog carries; empty when it is broken. */
    var diarizationBundles by mutableStateOf<List<DiarizationBundle>>(emptyList())
        private set

    /** The chosen bundle, or the catalog default; null when there is none. */
    var diarizationBundle by mutableStateOf<DiarizationBundle?>(null)
        private set

    var diarizationEnabled by mutableStateOf(false)
        private set

    var diarizationCap by mutableStateOf(MAX_SPEAKERS)
        private set

    /** Whether the live provisional layer colours the in-progress segment. */
    var diarizationLive by mutableStateOf(true)
        private set

    /** The catalog's optional separator, or null when it carries none. */
    var separatorEntry by mutableStateOf<SeparatorEntry?>(null)
        private set

    /** Whether overlapped words are recoloured from separated streams. */
    var diarizationSeparate by mutableStateOf(false)
        private set

    var diarizationFormat by mutableStateOf(DiarizationFormat.TEXT)
        private set

    /** The eight speaker colours as `#RRGGBB`; null keeps the theme default. */
    var diarizationColors by mutableStateOf(List(MAX_SPEAKERS) { null as String? })
        private set

    /** True while Listen writes the session's audio to app storage. */
    var sessionKeep by mutableStateOf(DEFAULT_KEEP_RECORDINGS)
        private set

    /** The stored sessions, newest first, as the Sessions screen lists them. */
    internal var sessionState by mutableStateOf(SessionsState(currentId = SessionCursor.current()))
        private set

    // --- private machinery ------------------------------------------------

    private val prefs = ModelPrefs(activity)
    private val diarizationPrefs = DiarizationPrefs(activity)
    private val sessionPrefs = SessionPrefs(activity)
    private val measuredModels = MeasuredModels(activity)

    /** The on-disk session store; built per call, it holds no state of its own. */
    private val sessionStore: SessionStore
        get() = SessionStore(File(activity.filesDir, SessionStore.DIR))

    /** The per-computer devices; the active one drives the host layouts. */
    val devices = DeviceController(DevicePrefs(activity)) { onDevicesChanged() }

    /**
     * The user's own keyboard layouts. An edit re-resolves the registry and
     * restarts a live session, so a device that names the layout picks the
     * change up immediately. A layout a device names is refused deletion here,
     * where the device book is in reach.
     */
    val layoutStore =
        LayoutController(
            LayoutPrefs(activity),
            inUse = { id -> devices.book.devices.any { id in it.layoutIds } },
            onChanged = { onLayoutsChanged() },
        )

    /**
     * The global decoding choice, mirrored from [ModelPrefs] so Settings
     * renders it and a change can restart a live session. Only a transducer
     * model can honor beam; the section refuses it for the rest.
     */
    var decoding by mutableStateOf(DecodingMode.GREEDY)
        private set

    /**
     * The global no-silence segment cap, mirrored from [ModelPrefs] so
     * Settings renders it and a change can restart a live session. It sizes
     * the recognizer's endpoint rule and every offline pass's buffer.
     */
    var segmentCap by mutableStateOf(SegmentCap.TEN)
        private set

    /**
     * What this phone measured per model id, as the Models rows render it.
     * Refreshed when a session ends and when the activity resumes, since the
     * service writes the store from its own component.
     */
    var measured by mutableStateOf<Map<String, ModelMeasurements>>(emptyMap())
        private set

    /**
     * What the live session started with, so a device edit that leaves that
     * alone (a rename, another device's edit) skips the recognizer reload.
     */
    private var liveDeviceId: String? = null
    private var liveLayoutSignature: String? = null
    private var liveModelId: String? = null

    /** The `decoding` extra: one probe run decodes this way instead of the pref. */
    private var decodingProbe: DecodingMode? = null

    /** The `hotwords` extra: one probe run biases with this list, not the store. */
    private var hotwordsProbe: List<Hotword>? = null

    /**
     * The `wavfile` extra: one probe run reads this fixture instead of the
     * active device's `sample-<tag>.wav`, so a measurement can name a fixture
     * the language pick would never choose (the diarization probe's two-voice
     * clip).
     */
    private var wavProbe: String? = null

    /**
     * The `live` extra: run the fixture through the live diarization pass and
     * log the provisional word labels, instead of the offline re-diarization
     * probe. This is the end-to-end check for live speaker colours.
     */
    private var liveProbe = false

    /**
     * The `transcribesession` extra: the stored session whose batch result the
     * headless hook logs once the bus publishes it, then clears. Null in
     * normal use, so no transcript ever reaches the log unasked.
     */
    private var transcribeProbeId: String? = null

    /** The user's chord keys; the keybar and the send path read it. */
    val keyRegistry = KeyRegistryController(activity)

    /** The user's text commands; Settings edits them and the plan reads them. */
    val commands = CommandController(activity) { keyRegistry.registry }

    /**
     * The active device's hotword list. An edit persists per device and
     * restarts a live session, which rebuilds the recognizer with the new bias.
     */
    val hotwords = HotwordController(HotwordPrefs(activity)) { onHotwordsChanged() }

    /** Device ids seen at the last book change, so a deletion can drop its list. */
    private var knownDeviceIds: Set<String> =
        devices.book.devices
            .map { it.id }
            .toSet()

    private var pendingAction: (() -> Unit)? = null

    /** One pairing attempt at a time; a second tap would race the first's bond. */
    @Volatile
    private var pairing = false

    /** True while [pair] runs, so the Pairing card can disable its button. */
    val pairingInFlight: Boolean
        get() = pairing

    private var worker: Thread? = null
    private var modelThread: Thread? = null
    private var modelGeneration = 0

    @Volatile
    private var running = false

    /** Set by the `autolisten` extra; fires once verification reports ready. */
    private var autoListen = false

    private val busListener: (DictationBus.State) -> Unit = { state ->
        // A live phase settling into idle or paused means the service just
        // wrote the session's measurement; pick it up for the Models rows.
        val wasLive = dictation.phase == DictationBus.Phase.LISTENING || dictation.phase == DictationBus.Phase.STARTING
        val settled = state.phase == DictationBus.Phase.IDLE || state.phase == DictationBus.Phase.PAUSED
        if (wasLive && settled) {
            measured = measuredModels.all()
        }
        // A headless transcribe hook logs the finished text for the probe.
        if (transcribeProbeId != null && state.transcribeSession == transcribeProbeId &&
            !state.transcribing && state.transcribeText.isNotEmpty()
        ) {
            appendLog("transcribe probe: ${state.transcribeText}")
            transcribeProbeId = null
        }
        dictation = state
    }

    /** Registers the bus listener; call from the host's `onResume`. */
    fun attach() {
        dictation = DictationBus.addListener(busListener)
        measured = measuredModels.all()
    }

    /** Unregisters the bus listener; call from the host's `onPause`. */
    fun detach() {
        DictationBus.removeListener(busListener)
    }

    /** Handles the launch extras (`autolisten`, `autorun`, `download`, …). */
    fun handleIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra("selftest", false)) {
            appendLog("selftest: connecting to the dongle")
            connectAndSend("hello from the app")
        }
        if (intent.getBooleanExtra("autolisten", false)) {
            autoListen = true
            if (modelPhase == ModelPhase.READY) startAutoListen()
        }
        // Read before `autorun` starts the probe, so it sees the override.
        intent.getStringExtra("wavfile")?.let { wavProbe = it }
        liveProbe = intent.getBooleanExtra("live", false)
        intent.getStringExtra("decoding")?.let { decodingProbe = DecodingMode.parse(it) }
        intent.getStringExtra("hotwords")?.let { raw ->
            hotwordsProbe =
                if (raw.equals("none", ignoreCase = true)) emptyList() else parseHotwords(raw.replace(';', '\n'))
        }
        if (intent.getBooleanExtra("autorun", false)) {
            startWav()
        }
        if (intent.getBooleanExtra("download", false)) {
            active?.let { startDownload(it) }
        }
        // Headless test hook: `--es sendchord enter` or `--es sendchord ctrl+enter`
        when (intent.getStringExtra("sendchord")) {
            null -> Unit
            "enter" -> sendChord("Enter", Mods.NONE, ENTER)
            "ctrl+enter" -> sendChord("Ctrl+Enter", Mods.CTRL, ENTER)
            else -> appendLog("sendchord: unknown chord")
        }
        // Headless test hook: `--es sendcommand "do send now"` types the phrase
        // as a normal snapshot, then runs the same command path a partial would.
        intent.getStringExtra("sendcommand")?.let { sendCommandProbe(it) }
        // Headless test hook: `--es transcribesession <id> --es transcribemodel <id>`
        intent.getStringExtra("transcribesession")?.let { id ->
            val modelId = intent.getStringExtra("transcribemodel")
            val entry = catalog.firstOrNull { it.id == modelId && !it.isStreaming }
            if (entry == null) {
                appendLog("transcribe: unknown offline model ${modelId ?: "-"}")
            } else {
                transcribeProbeId = id
                transcribeSession(id, entry)
            }
        }
    }

    // --- model check and download -----------------------------------------

    /** Loads the catalog, migrates a legacy install and verifies every entry. */
    fun refreshModel() {
        val generation = ++modelGeneration
        modelPhase = ModelPhase.CHECKING
        activeError = ""
        activeMissing = emptyList()
        downloadFailure = null
        val entries = loadCatalog()
        catalog = entries
        if (entries.isEmpty()) {
            modelPhase = ModelPhase.ERROR
            activeError = activity.getString(R.string.model_catalog_error)
            return
        }
        val derived = derivedLanguages()
        active = resolveDictationModel(derived, prefs.activeId(), entries)
        decoding = prefs.decoding()
        segmentCap = prefs.segmentCap()
        diarizationEnabled = diarizationPrefs.enabled()
        diarizationCap = diarizationPrefs.cap()
        diarizationLive = diarizationPrefs.liveColors()
        diarizationSeparate = diarizationPrefs.separateOverlap()
        diarizationFormat = diarizationPrefs.format()
        diarizationColors = List(MAX_SPEAKERS) { diarizationPrefs.color(it) }
        sessionKeep = sessionPrefs.keepRecordings()
        hotwords.refresh(devices.active?.id)
        val base = modelDir()
        val separator = separatorEntry
        modelThread =
            Thread {
                ModelSelection.migrateLegacy(base, entries)
                val missing = verifyAll(base, entries, diarizationBundles, separator)
                activity.runOnUiThread {
                    if (generation != modelGeneration) return@runOnUiThread
                    applyStatus(missing)
                }
            }.also { it.start() }
    }

    /**
     * The missing or corrupt files of every catalog entry, every diarization
     * bundle and the optional separator, keyed by id: the map [applyStatus]
     * and a finished download both need.
     */
    private fun verifyAll(
        base: File,
        entries: List<ModelEntry>,
        bundles: List<DiarizationBundle>,
        separator: SeparatorEntry? = null,
    ): Map<String, List<ModelFile>> =
        entries.associate { it.id to ModelSelection.missing(base, it) } +
            bundles.associate { it.id to ModelSelection.missing(base, it) } +
            (separator?.let { listOf(it.id to ModelSelection.missing(base, it.id, it.files)) } ?: emptyList())

    /** Applies a fresh per-entry missing map. Main thread only. */
    private fun applyStatus(missing: Map<String, List<ModelFile>>) {
        installed = missing.mapValues { it.value.isEmpty() }
        val entry = active
        activeMissing = if (entry == null) emptyList() else missing[entry.id].orEmpty().map { it.name }
        modelPhase = if (entry != null && installed[entry.id] == true) ModelPhase.READY else ModelPhase.MISSING
        if (modelPhase == ModelPhase.READY) startAutoListen()
    }

    private fun startAutoListen() {
        if (!autoListen) return
        autoListen = false
        toggleListen()
    }

    private fun loadCatalog(): List<ModelEntry> =
        runCatching {
            val registry = LanguageCatalog.load(activity.assets)
            languages = registry
            layouts = LayoutCatalog.load(layoutStore.book.layouts)
            val loaded = ModelCatalog.load(activity.assets, registry)
            val bundles = ModelCatalog.loadDiarizations(activity.assets)
            diarizationBundles = bundles
            diarizationBundle = resolveDiarization(bundles, diarizationPrefs.bundleId())
            separatorEntry = ModelCatalog.loadSeparators(activity.assets).firstOrNull()
            loaded
        }.getOrElse {
            Log.e(TAG, "cannot load the speech model catalog", it)
            LogBus.log(LogLevel.ERROR, "cannot load the speech model catalog: ${reason(it)}")
            emptyList()
        }

    /** Fetches every missing file of [entry], then re-verifies all entries. */
    fun startDownload(entry: ModelEntry) {
        startDownload(entry.id, entry.name, entry.files)
    }

    /** Fetches every missing file of [bundle], then re-verifies the catalog. */
    fun startDiarizationDownload(bundle: DiarizationBundle) {
        startDownload(bundle.id, bundle.name, bundle.files)
    }

    /** Fetches the optional separator's model, then re-verifies the catalog. */
    fun startSeparatorDownload() {
        val entry = separatorEntry ?: return
        startDownload(entry.id, entry.name, entry.files)
    }

    /**
     * Fetches every missing file of one catalog target, then re-verifies the
     * whole catalog. One download runs at a time: the second caller is told
     * instead of silently racing the first.
     */
    private fun startDownload(
        id: String,
        name: String,
        files: List<ModelFile>,
    ) {
        if (downloadingId != null) {
            appendLog("a download is already running")
            return
        }
        val generation = ++modelGeneration
        val base = modelDir()
        downloadingId = id
        downloadMessage = activity.getString(R.string.model_download_named, name)
        activeError = ""
        downloadFailure = null
        modelThread =
            Thread {
                try {
                    val dir = ModelSelection.modelDir(base, id)
                    var latest = DownloadState(id, "", 0, 0, verifying = false)
                    ModelDownloader.download(
                        dir = dir,
                        catalog = files,
                        fetcher = HttpFetcher,
                        onProgress = { file, done, total ->
                            val line = progressLine(file.name, done, total)
                            latest = DownloadState(id, file.name, done, total, verifying = false)
                            activity.runOnUiThread {
                                if (generation != modelGeneration) return@runOnUiThread
                                downloadMessage = line
                                downloadState = latest
                            }
                        },
                        onVerifying = { file ->
                            latest = latest.copy(fileName = file.name, verifying = true)
                            activity.runOnUiThread {
                                if (generation != modelGeneration) return@runOnUiThread
                                downloadState = latest
                            }
                        },
                    )
                    val missing = verifyAll(base, catalog, diarizationBundles, separatorEntry)
                    activity.runOnUiThread {
                        if (generation != modelGeneration) return@runOnUiThread
                        downloadingId = null
                        downloadMessage = ""
                        downloadState = null
                        applyStatus(missing)
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "model download failed", t)
                    activity.runOnUiThread {
                        if (generation != modelGeneration) return@runOnUiThread
                        downloadingId = null
                        downloadState = null
                        val message = t.message ?: t.javaClass.simpleName
                        LogBus.log(LogLevel.ERROR, "download failed for $id: $message")
                        downloadFailure = DownloadFailure(id, message)
                        activeError = activity.getString(R.string.model_download_failed, message)
                        modelPhase = ModelPhase.ERROR
                    }
                }
            }.also { it.start() }
    }

    /**
     * Makes [entry] the global model for [device]: the model pref is written
     * first and the device is created or activated in one save, so the live
     * session restarts once with the final pair. The model choice is global by
     * design; the device only supplies the host layouts. Returns the device
     * refusal, or null when activated.
     */
    fun activateOn(
        entry: ModelEntry,
        device: Device,
    ): DeviceError? {
        if (installed[entry.id] != true) {
            appendLog("download ${entry.name} before activating it")
            return null
        }
        val refusal =
            if (device.id.isEmpty()) {
                devices.book.validate(device.name)
            } else {
                devices.book.validate(device.name, exceptId = device.id)
            }
        if (refusal != null) return refusal
        prefs.setActiveId(entry.id)
        devices.put(device)
        appendLog("active model: ${entry.name} for ${device.name}")
        return null
    }

    /**
     * Persists [mode] as the global decoding choice and restarts a live session
     * so the service rebuilds its recognizer. Unlike a model switch, the
     * restart carries the on-screen transcript; an idle session picks the
     * choice up on its next start. The Settings control refuses beam for a
     * family that cannot run it; the recognizer stays greedy there anyway.
     */
    fun chooseDecoding(mode: DecodingMode) {
        if (prefs.decoding() == mode) return
        prefs.setDecoding(mode)
        decoding = mode
        appendLog("decoding: ${mode.token}")
        restartSession(carryTranscript = true)
    }

    /**
     * Persists [cap] as the global no-silence segment cap and restarts a live
     * session so the service rebuilds its recognizer and offline buffers. As
     * with the decoding change, the restart carries the on-screen transcript;
     * an idle session picks the choice up on its next start.
     */
    fun chooseSegmentCap(cap: SegmentCap) {
        if (prefs.segmentCap() == cap) return
        prefs.setSegmentCap(cap)
        segmentCap = cap
        appendLog("segment cap: ${cap.token}")
        restartSession(carryTranscript = true)
    }

    /**
     * Persists the opt-in diarization switch. The service reads it when a
     * session starts, so a live session keeps the mode it began with; a RAM
     * refusal is the Settings section's to state, never this call's to hide.
     */
    fun chooseDiarization(enabled: Boolean) {
        if (diarizationPrefs.enabled() == enabled) return
        diarizationPrefs.setEnabled(enabled)
        diarizationEnabled = enabled
        appendLog(if (enabled) "diarization on" else "diarization off")
    }

    /** Persists the speaker cap; the engine never names more than this many. */
    fun chooseDiarizationCap(cap: Int) {
        val next = cap.coerceIn(MIN_SPEAKERS, MAX_SPEAKERS)
        if (diarizationPrefs.cap() == next) return
        diarizationPrefs.setCap(next)
        diarizationCap = next
        appendLog("diarization speakers: $next")
    }

    /** Persists the live provisional layer; the service reads it when a session starts. */
    fun chooseDiarizationLive(live: Boolean) {
        if (diarizationPrefs.liveColors() == live) return
        diarizationPrefs.setLiveColors(live)
        diarizationLive = live
        appendLog(if (live) "diarization live colors on" else "diarization live colors off")
    }

    /**
     * Persists the overlapped-speech switch. Turning it on is the caller's cue
     * to offer the separator's download; the service builds the model on the
     * next session and falls back to the plain runs when it cannot.
     */
    fun chooseDiarizationSeparate(separate: Boolean) {
        if (diarizationPrefs.separateOverlap() == separate) return
        diarizationPrefs.setSeparateOverlap(separate)
        diarizationSeparate = separate
        appendLog(if (separate) "diarization: separate overlaps on" else "diarization: separate overlaps off")
    }

    /**
     * Persists the session-recording switch. The service reads it when a
     * session starts, so a live session keeps the choice it began with.
     */
    fun chooseSessionKeep(keep: Boolean) {
        if (sessionPrefs.keepRecordings() == keep) return
        sessionPrefs.setKeepRecordings(keep)
        sessionKeep = keep
        appendLog(if (keep) "session recording on" else "session recording off")
    }

    // --- stored sessions --------------------------------------------------

    /** Reloads the stored session list; the Sessions screen calls it on entry. */
    internal fun refreshSessions() {
        sessionState = sessionState.loaded(sessionStore.list())
    }

    /**
     * Opens [id] into Dictate: the service publishes its stored transcript and
     * makes it current, so the next Listen continues it. Refused while a live
     * session owns the transcript and the recording.
     */
    internal fun openSession(id: String) {
        if (audioLive(dictation.phase)) {
            appendLog("stop listening before opening a session")
            return
        }
        activity.startService(
            Intent(activity, DictationService::class.java)
                .setAction(DictationService.ACTION_OPEN_SESSION)
                .putExtra(DictationService.EXTRA_SESSION_ID, id),
        )
        sessionState = sessionState.opened(id)
        appendLog("session: opening $id")
    }

    /**
     * Starts a fresh session. A live recording is finished and saved first and
     * dictation continues into the next one; either way the screen clears.
     * Stored transcripts are append-only, so nothing here ever empties one.
     */
    internal fun newSession() {
        activity.startService(
            Intent(activity, DictationService::class.java).setAction(DictationService.ACTION_NEW_SESSION),
        )
        sessionState = sessionState.startedNew()
        appendLog("session: new")
    }

    /**
     * Ends the current session: a live recording is finished and saved by the
     * service, the binding drops and the screen clears cold. A paused or idle
     * session has no mic to release, so its clear runs here; either way the
     * link is untouched.
     */
    internal fun closeSession() {
        if (closeStopsMic(dictation)) {
            activity.startService(
                Intent(activity, DictationService::class.java).setAction(DictationService.ACTION_CLOSE_SESSION),
            )
        } else {
            DictationBus.update(::clearedByClose)
            SessionCursor.clear()
        }
        sessionState = sessionState.closed()
        appendLog("session: closed")
    }

    /** Persists a display name on [id]; an empty name restores the date label. */
    internal fun renameSession(
        id: String,
        name: String,
    ) {
        if (audioLive(dictation.phase)) {
            appendLog("stop listening before renaming a session")
            return
        }
        sessionStore.rename(id, name.trim().ifEmpty { null })
        if (SessionCursor.current() == id) {
            DictationBus.update {
                it.copy(session = it.session?.copy(name = name.trim().ifEmpty { null }))
            }
        }
        refreshSessions()
        appendLog("session: renamed $id")
    }

    /**
     * Deletes [id] and its recording. Deleting the current session also drops
     * it from the screen: its text has no file behind it any more.
     */
    internal fun deleteSession(id: String) {
        if (audioLive(dictation.phase)) {
            appendLog("stop listening before deleting a session")
            return
        }
        sessionStore.delete(id)
        if (SessionCursor.current() == id) {
            SessionCursor.clear()
            DictationBus.update { it.copy(text = "", words = emptyList(), sends = emptyList(), session = null) }
        }
        sessionState = sessionState.deleted(id)
        appendLog("session: deleted $id")
    }

    /**
     * Deletes every stored session and drops the current binding, so the next
     * Listen records fresh. Refused while a live session owns the transcript
     * and the recording.
     */
    internal fun deleteAllSessions() {
        if (audioLive(dictation.phase)) {
            appendLog("stop listening before deleting sessions")
            return
        }
        sessionStore.clear()
        SessionCursor.clear()
        DictationBus.update { it.copy(text = "", words = emptyList(), sends = emptyList(), session = null) }
        sessionState = sessionState.cleared()
        appendLog("sessions: deleted all")
    }

    /**
     * Batch-transcribes the stored session [id] with the installed offline
     * [entry], on the service's own worker behind a foreground notification.
     * Refused while a live session owns the transcript or a batch is already
     * running; progress and the result come back on the bus.
     */
    internal fun transcribeSession(
        id: String,
        entry: ModelEntry,
    ) {
        if (audioLive(dictation.phase) || dictation.transcribing) {
            appendLog("stop listening before transcribing a session")
            return
        }
        // startService, not startForegroundService: the pass validates the
        // session and model first and can refuse before it foregrounds, and a
        // refused start must not trip the five-second deadline.
        activity.startService(
            Intent(activity, DictationService::class.java)
                .setAction(DictationService.ACTION_TRANSCRIBE)
                .putExtra(DictationService.EXTRA_SESSION_ID, id)
                .putExtra(DictationService.EXTRA_MODEL_ID, entry.id),
        )
        appendLog("transcribe: $id with ${entry.id}")
    }

    /** Asks the running batch pass to stop at its next window. */
    internal fun cancelTranscribe() {
        if (!dictation.transcribing) {
            return
        }
        activity.startService(
            Intent(activity, DictationService::class.java).setAction(DictationService.ACTION_TRANSCRIBE_CANCEL),
        )
        appendLog("transcribe: cancel requested")
    }

    /** Drops the finished batch text once the Sessions dialog is dismissed. */
    internal fun clearTranscribe() {
        activity.startService(
            Intent(activity, DictationService::class.java).setAction(DictationService.ACTION_TRANSCRIBE_CLEAR),
        )
    }

    /**
     * Types the finished batch [text] to the host through the same link
     * session the live path uses, one shot: connect if needed, type, stop. A
     * worker thread carries the blocking link work, so the screen never waits.
     */
    internal fun sendBatchText(text: String) {
        if (text.isBlank()) {
            appendLog("send: nothing to send")
            return
        }
        if (audioLive(dictation.phase)) {
            appendLog("stop listening before sending a stored transcript")
            return
        }
        val needed = Permissions.runtime(Build.VERSION.SDK_INT, withNotifications = false)
        val missing = Permissions.missing(activity, needed)
        if (missing.isNotEmpty()) {
            pendingAction = { sendBatchText(text) }
            activity.requestPermissions(missing.toTypedArray(), CONNECT_REQUEST)
            return
        }
        Thread {
            if (!DongleKeeper.connect(activity)) {
                appendLog("send: no link")
                return@Thread
            }
            val current = DongleKeeper.link(activity)
            val session =
                LinkSession(
                    current,
                    { keyRegistry.registry.containsUsage(it) },
                    onError = { appendLog(it) },
                    protocolVersion = { current.protocolVersion },
                )
            runCatching {
                session.start()
                session.update(text)
                session.commit()
                session.stop()
            }.onSuccess {
                appendLog("send: ${text.length} character(s) typed")
            }.onFailure { appendLog("send failed: ${reason(it)}") }
        }.start()
    }

    /** Persists the format the Dictate screen's copy and save actions export. */
    fun chooseDiarizationFormat(format: DiarizationFormat) {
        if (diarizationPrefs.format() == format) return
        diarizationPrefs.setFormat(format)
        diarizationFormat = format
        appendLog("diarization format: ${format.token}")
    }

    /** Persists one speaker colour as `#RRGGBB`; null restores the default. */
    fun chooseDiarizationColor(
        slot: Int,
        hex: String?,
    ) {
        diarizationPrefs.setColor(slot, hex)
        diarizationColors = diarizationColors.toMutableList().also { it[slot] = hex }
    }

    /** The device's currently available RAM in MB; 0 when it cannot be read. */
    fun availableMemoryMb(): Long {
        val manager = activity.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 0
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        return info.availMem / (1024L * 1024L)
    }

    /**
     * Persists [id] as the chosen diarization bundle; null restores the
     * catalog default. Like the cap, the service reads the choice when a
     * session starts, so a live session keeps the engine it began with.
     */
    fun chooseDiarizationBundle(id: String?) {
        if (diarizationPrefs.bundleId() == id) return
        diarizationPrefs.setBundleId(id)
        diarizationBundle = resolveDiarization(diarizationBundles, id)
        appendLog("diarization engine: ${diarizationBundle?.id ?: "none"}")
    }

    /** Deletes [bundle]'s files; the switch and the choice keep their state. */
    fun deleteDiarization(bundle: DiarizationBundle) {
        val dir = ModelSelection.modelDir(modelDir(), bundle.id)
        for (file in bundle.files) {
            File(dir, file.name).delete()
        }
        dir.delete()
        appendLog("deleted the diarization models")
        refreshModel()
    }

    /** Deletes the optional separator's model; the switch keeps its state. */
    fun deleteSeparator() {
        val entry = separatorEntry ?: return
        val dir = ModelSelection.modelDir(modelDir(), entry.id)
        for (file in entry.files) {
            File(dir, file.name).delete()
        }
        dir.delete()
        appendLog("deleted the separator model")
        refreshModel()
    }

    /**
     * Asks the service to re-diarize the live session with [bundle]. The audio
     * and the work stay in the service; the bus reports progress through
     * [DictationBus.State.diarizing].
     */
    fun reDiarize(bundle: DiarizationBundle) {
        appendLog("diarization: re-diarize with ${bundle.id}")
        activity.startService(
            Intent(activity, DictationService::class.java)
                .setAction(DictationService.ACTION_REDIARIZE)
                .putExtra(DictationService.EXTRA_BUNDLE_ID, bundle.id),
        )
    }

    /** Deletes a non-default entry; an active one falls back to the default. */
    fun delete(entry: ModelEntry) {
        if (entry.isDefault) return
        val dir = ModelSelection.modelDir(modelDir(), entry.id)
        for (file in entry.files) {
            File(dir, file.name).delete()
        }
        dir.delete()
        if (active?.id == entry.id) {
            prefs.setActiveId(null)
            appendLog(
                "active model deleted; falling back to " +
                    resolveDictationModel(derivedLanguages(), prefs.activeId(), catalog).name,
            )
        } else {
            appendLog("deleted model ${entry.name}")
        }
        refreshModel()
    }

    /**
     * Re-resolves the active model after a device edit or a global model
     * change, and restarts a live session so the service reloads the
     * recognizer and the host layout. An edit that leaves the active device's
     * layouts and the model choice alone (a rename, a duplicate, a change to
     * another device) does not interrupt dictation. While idle the next start
     * reads the choice itself, so there is nothing to do.
     */
    private fun onDevicesChanged() {
        val entries = catalog
        val derived = derivedLanguages()
        val next =
            if (entries.isEmpty()) {
                null
            } else {
                resolveDictationModel(derived, prefs.activeId(), entries)
            }
        if (next?.id != active?.id) {
            refreshModel()
        }
        val device = devices.active
        // A removed device's hotwords go with it: ids are reused, so keeping
        // the list would hand the old machine's names to its replacement. Then
        // point the editor at whichever device is active now.
        val currentIds =
            devices.book.devices
                .map { it.id }
                .toSet()
        (knownDeviceIds - currentIds).forEach { hotwords.forget(it) }
        knownDeviceIds = currentIds
        hotwords.refresh(device?.id)
        val liveChanged =
            device?.id != liveDeviceId ||
                device?.layoutSignature() != liveLayoutSignature ||
                next?.id != liveModelId
        if (liveChanged) restartSession()
    }

    /** The languages the active device's layouts name, in cycle order. */
    private fun derivedLanguages(): List<Language> = deviceLanguages(devices.active, layouts)

    /**
     * Re-resolves the layout registry after a user-layout edit and restarts a
     * live session so the service rebuilds its tables. Layout content is not
     * part of [Device.layoutSignature], so an edit needs its own restart; a
     * device that names the edited layout picks it up on the next start either
     * way.
     */
    private fun onLayoutsChanged() {
        layouts = LayoutCatalog.load(layoutStore.book.layouts)
        restartSession()
    }

    /**
     * Rebuilds a live session after a hotword edit, so the service builds its
     * stream with the new list. The rebuild carries the on-screen transcript,
     * like a decoding change; an idle session reads the list on its next start.
     */
    private fun onHotwordsChanged() {
        restartSession(carryTranscript = true)
    }

    /**
     * Rebuilds a live session in place so the service reloads the recognizer
     * and the host layout. One [DictationService.ACTION_RESTART] intent, so the
     * stop and the start cannot race; an idle service is left for the next
     * start, which reads the device itself. [carryTranscript] continues the
     * on-screen text across a recognizer-only rebuild, as a decoding change
     * needs; the default starts a fresh transcript, as a model switch does.
     */
    private fun restartSession(carryTranscript: Boolean = false) {
        val phase = dictation.phase
        if (phase != DictationBus.Phase.LISTENING && phase != DictationBus.Phase.STARTING) {
            return
        }
        activity.startForegroundService(
            Intent(activity, DictationService::class.java)
                .setAction(DictationService.ACTION_RESTART)
                .putExtra(DictationService.EXTRA_CARRY, carryTranscript),
        )
    }

    private fun progressLine(
        name: String,
        done: Long,
        total: Long,
    ): String =
        if (total > 0) {
            activity.getString(R.string.model_progress, name, done * 100 / total, mb(done), mb(total))
        } else {
            activity.getString(R.string.model_progress_unknown, name, mb(done))
        }

    private fun mb(bytes: Long): String = "%.1f".format(bytes / 1_000_000.0)

    /** Invalidates any in-flight model task so its result is ignored. */
    fun stopModelWork() {
        modelGeneration++
        modelThread?.join(500)
        modelThread = null
    }

    fun modelDir(): File = activity.getExternalFilesDir(null) ?: activity.filesDir

    // --- dictation toggle -------------------------------------------------

    fun toggleListen() {
        val phase = dictation.phase
        if (phase == DictationBus.Phase.LISTENING || phase == DictationBus.Phase.STARTING) {
            activity.startService(
                Intent(activity, DictationService::class.java).setAction(DictationService.ACTION_PAUSE),
            )
            return
        }
        if (modelPhase != ModelPhase.READY) {
            appendLog("model not ready")
            return
        }
        val needed = Permissions.runtime(Build.VERSION.SDK_INT, withNotifications = true)
        val missing = Permissions.missing(activity, needed)
        if (missing.isNotEmpty()) {
            pendingAction = { startListening() }
            activity.requestPermissions(missing.toTypedArray(), PERMISSION_REQUEST)
            return
        }
        startListening()
    }

    private fun startListening() {
        liveDeviceId = devices.active?.id
        liveLayoutSignature = devices.active?.layoutSignature()
        liveModelId = active?.id
        activity.startForegroundService(
            Intent(activity, DictationService::class.java).setAction(DictationService.ACTION_START),
        )
    }

    /**
     * Drops the recognizers held warm, freeing the model's RAM. The service
     * owns the hold, so this is an intent like the other dictation actions; a
     * live session is refused there rather than here.
     */
    fun unloadModel() {
        activity.startService(
            Intent(activity, DictationService::class.java).setAction(DictationService.ACTION_UNLOAD),
        )
    }

    // --- dongle pill ------------------------------------------------------

    /**
     * The pill's off or failed tap: request Bluetooth, then scan and connect
     * the one shared link. Listen and Stop never touch the link, so this is
     * the only path that opens it.
     */
    fun connectDongle() {
        val needed = Permissions.runtime(Build.VERSION.SDK_INT, withNotifications = false)
        val missing = Permissions.missing(activity, needed)
        if (missing.isNotEmpty()) {
            pendingAction = { connectDongle() }
            activity.requestPermissions(missing.toTypedArray(), CONNECT_REQUEST)
            return
        }
        appendLog("linking the dongle")
        Thread {
            if (!DongleKeeper.connect(activity)) {
                appendLog("link failed")
            }
        }.start()
    }

    /**
     * The pill's lit tap: drop the link. While the mic is live the service owns
     * the sender, so it releases any held keys on the sender thread before
     * closing; otherwise the keeper closes directly. No session state moves:
     * the mic, the transcript and the recording stay where they were.
     */
    fun disconnectDongle() {
        appendLog("dropping the dongle link")
        val phase = dictation.phase
        if (phase == DictationBus.Phase.LISTENING || phase == DictationBus.Phase.STARTING) {
            activity.startService(
                Intent(activity, DictationService::class.java).setAction(DictationService.ACTION_DISCONNECT),
            )
            return
        }
        DongleKeeper.disconnect()
    }

    /**
     * Drops the shared link and connects again. It no longer restarts the
     * service or rebuilds the recognizer, and behaves the same whether or not
     * Listen is live. Failures stay in the link state, never thrown.
     */
    fun reconnect() {
        appendLog("reconnect requested")
        Thread {
            DongleKeeper.disconnect()
            if (!DongleKeeper.connect(activity)) {
                appendLog("reconnect failed")
            }
        }.start()
    }

    /**
     * Scans and pairs. The shared link runs the dongle-driven SW1 flow before
     * it returns, so the button alone completes the bond; no service restart.
     * The link never calls `createBond()`.
     */
    fun pair() {
        appendLog("pairing: scanning for the dongle")
        if (pairing) {
            appendLog("pairing is already running; keep SW1 held")
            return
        }
        pairing = true
        Thread {
            try {
                if (!DongleKeeper.link(activity).pair()) {
                    appendLog("pairing failed; hold SW1 and retry")
                }
            } finally {
                pairing = false
            }
        }.start()
    }

    /**
     * Aborts the running Pair flow: the screen link drops the dongle's arm and
     * wakes its wait, so the user does not have to sit out the window clock.
     * The card returns to the dongle's own state.
     */
    fun cancelPairing() {
        appendLog("pairing cancelled")
        val current = DongleKeeper.current() ?: return
        Thread { current.cancelPairing() }.start()
    }

    /**
     * Forgets the dongle on both sides. The dongle's stored bond is cleared
     * over the wire with the `0x07` clear-bond frame, exactly as a SW1 long
     * press does, and only when the live link's `0x06` version says the
     * firmware can decode it — an old dongle is told to update instead of
     * being handed a frame it would drop. The phone's copy cannot be removed
     * by an app, so the system Bluetooth settings open for that half. While
     * the service is dictating it owns the radio and sends the frame itself
     * through [DictationService.ACTION_FORGET].
     */
    fun forget() {
        val phase = dictation.phase
        if (phase == DictationBus.Phase.LISTENING || phase == DictationBus.Phase.STARTING) {
            appendLog("forgetting the dongle; asking the live link to clear it")
            activity.startService(
                Intent(activity, DictationService::class.java).setAction(DictationService.ACTION_FORGET),
            )
            openBluetoothSettings()
            return
        }
        val needed = Permissions.runtime(Build.VERSION.SDK_INT, withNotifications = false)
        val missing = Permissions.missing(activity, needed)
        if (missing.isNotEmpty()) {
            pendingAction = { forgetDirect() }
            activity.requestPermissions(missing.toTypedArray(), CONNECT_REQUEST)
            return
        }
        forgetDirect()
    }

    /**
     * The idle path: connects the screen's own link, sends clear-bond when the
     * firmware can decode it, then opens the system settings. A dongle that is
     * out of range or too old for the frame is reported, never silently
     * skipped, and the settings screen is still opened for the phone's half.
     */
    private fun forgetDirect() {
        appendLog("forgetting the dongle")
        Thread {
            val current = DongleKeeper.link(activity)
            if (DongleKeeper.connect(activity)) {
                runCatching { current.clearBond() }
                    .onSuccess { outcome ->
                        when (outcome) {
                            ClearBondOutcome.SENT -> {
                                appendLog("asked the dongle to clear its bond; remove it in Bluetooth settings")
                            }

                            ClearBondOutcome.OLD_FIRMWARE -> {
                                appendLog(activity.getString(R.string.step_firmware_old))
                            }

                            ClearBondOutcome.NOT_LINKED -> {
                                appendLog("dongle not reachable; its bond was not cleared")
                            }
                        }
                    }.onFailure { appendLog("clearing the dongle bond failed: ${reason(it)}") }
            } else {
                appendLog("dongle not reachable; its bond was not cleared")
            }
            DongleKeeper.disconnect()
            openBluetoothSettings()
        }.start()
    }

    /** Opens the one screen that can remove the phone's side of the bond. */
    fun openBluetoothSettings() {
        activity.runOnUiThread {
            val opened =
                runCatching {
                    activity.startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))
                }.isSuccess
            if (!opened) {
                appendLog("no Bluetooth settings screen on this device")
            }
        }
    }

    // --- chord send -------------------------------------------------------

    /**
     * Sends one chord the registry knows. With no link it refuses outright —
     * one log line and one toast, never a scan and never a queue. While the
     * service is listening the write goes through its sender; otherwise the
     * screen writes the current link directly. Any failure is a logged line,
     * never a crash.
     */
    fun sendChord(
        name: String,
        mods: Mods,
        scancode: Int,
    ) {
        if (!keyRegistry.registry.containsUsage(scancode)) {
            appendLog("refusing $name: not in the key registry")
            return
        }
        if (!linkLive()) {
            refuseSend(name, name)
            return
        }
        val phase = dictation.phase
        if (phase == DictationBus.Phase.LISTENING || phase == DictationBus.Phase.STARTING) {
            activity.startService(
                Intent(activity, DictationService::class.java)
                    .setAction(DictationService.ACTION_SEND_KEY)
                    .putExtra(DictationService.EXTRA_MODS, mods.bits)
                    .putExtra(DictationService.EXTRA_SCANCODE, scancode)
                    .putExtra(DictationService.EXTRA_SEND_LABEL, name),
            )
            appendLog("send: $name")
            return
        }
        sendChordDirect(name, mods, scancode)
    }

    private fun sendChordDirect(
        name: String,
        mods: Mods,
        scancode: Int,
    ) {
        val current = DongleKeeper.current()
        Thread {
            if (current == null || !current.isLinked()) {
                appendLog("send $name failed: no link")
                recordPausedSend(name, SendOutcome.NO_LINK)
                return@Thread
            }
            runCatching { current.send(Frame.Key(mods, scancode)) }
                .onSuccess {
                    appendLog("sent $name")
                    recordPausedSend(name, SendOutcome.SENT)
                }.onFailure {
                    appendLog("send $name failed: ${it.message}")
                    recordPausedSend(name, SendOutcome.FAILED)
                }
        }.start()
    }

    /** Whether the one shared link is open for writes right now. */
    private fun linkLive(): Boolean = DongleKeeper.current()?.isLinked() == true

    /**
     * Refuses a send with no link: one log line, one toast and one NO_LINK
     * event, never a queue. [label] is what the timeline shows; [what] is the
     * log wording, which for a command is its id and never its trigger.
     */
    private fun refuseSend(
        label: String,
        what: String,
    ) {
        appendLog("refusing $what: no link")
        Toast.makeText(activity, R.string.send_no_link, Toast.LENGTH_SHORT).show()
        if (audioLive(dictation.phase)) {
            // The service owns the ledger while it listens; record there so the
            // controller never writes the meta behind the live writer.
            activity.startService(
                Intent(activity, DictationService::class.java)
                    .setAction(DictationService.ACTION_SEND_REFUSED)
                    .putExtra(DictationService.EXTRA_SEND_LABEL, label),
            )
        } else {
            recordPausedSend(label, SendOutcome.NO_LINK)
        }
    }

    /**
     * Appends one send to the session timeline while the service is down and,
     * with recordings on, writes the same list to the open — or a freshly
     * materialized — stored session, so a send with Listen off survives the
     * process. The bus is the live ledger; this phase's one writer is here.
     */
    private fun recordPausedSend(
        label: String,
        outcome: SendOutcome,
    ) {
        activity.runOnUiThread {
            val state = DictationBus.state
            val next = SendTimeline.append(state.sends, state.sessionSeconds, label, outcome)
            DictationBus.update { it.copy(sends = next) }
            persistSends(next)
        }
    }

    /** Writes [sends] to the current stored session, opening or creating one. */
    private fun persistSends(sends: List<SendEvent>) {
        if (!sessionKeep) return
        val store = sessionStore
        val cursor = SessionCursor.current()
        val opened = cursor?.let { store.open(it) }
        if (cursor != null && opened == null) {
            SessionCursor.clear()
            appendLog("session: $cursor is gone; recording a new one")
        }
        val writer =
            (opened ?: store.create()) ?: run {
                appendLog("session: cannot record the send")
                return
            }
        val state = DictationBus.state
        writer.record(state.text, state.words, writer.meta.settings, sends)
        if (opened == null) {
            SessionCursor.open(writer.meta.id)
            DictationBus.update {
                it.copy(session = SessionRef(writer.meta.id, writer.meta.name, writer.meta.startedMillis))
            }
        }
        writer.close()
    }

    /**
     * Plays one configured command from a keybar tap: no trigger text is typed,
     * so the dictation shadow is untouched. While the service is listening the
     * steps go through its live link, so they serialize with the segment sends;
     * otherwise the screen opens a transient session on its own link. A command
     * deleted or disabled since the bar was drawn is refused with a log line.
     */
    fun sendCommand(id: String) {
        val command = commands.store.commands.firstOrNull { it.id == id }
        if (command == null) {
            appendLog("command $id dropped: it was deleted")
            return
        }
        if (!command.enabled) {
            appendLog("command $id dropped: it is disabled")
            return
        }
        if (!linkLive()) {
            refuseSend(command.trigger, "command $id")
            return
        }
        val phase = dictation.phase
        if (phase == DictationBus.Phase.LISTENING || phase == DictationBus.Phase.STARTING) {
            activity.startService(
                Intent(activity, DictationService::class.java)
                    .setAction(DictationService.ACTION_SEND_COMMAND)
                    .putExtra(DictationService.EXTRA_COMMAND_ID, id),
            )
            appendLog("send command: $id")
            return
        }
        sendCommandDirect(command)
    }

    private fun sendCommandDirect(command: Command) {
        val current =
            DongleKeeper.current() ?: run {
                appendLog("command ${command.id} failed: no link")
                recordPausedSend(command.trigger, SendOutcome.NO_LINK)
                return
            }
        Thread {
            if (!current.isLinked()) {
                appendLog("command ${command.id} failed: no link")
                recordPausedSend(command.trigger, SendOutcome.NO_LINK)
                return@Thread
            }
            val session =
                LinkSession(
                    current,
                    { keyRegistry.registry.containsUsage(it) },
                    onError = { appendLog(it) },
                    protocolVersion = { current.protocolVersion },
                )
            runCatching {
                session.start()
                val sent = playSteps(session, planSteps(command, keyRegistry.registry))
                session.stop()
                sent
            }.onSuccess { sent ->
                appendLog("command ${command.id}: done")
                recordPausedSend(command.trigger, if (sent > 0) SendOutcome.SENT else SendOutcome.FAILED)
            }.onFailure {
                appendLog("command ${command.id} failed: ${reason(it)}")
                recordPausedSend(command.trigger, SendOutcome.FAILED)
            }
        }.start()
    }

    /**
     * Deletes the current phrase, leaving earlier text alone. The service is
     * local-first: it always drops the phrase from the transcript, and only a
     * live link also backspaces the host. Only a live service tracks a current
     * segment, so paused or idle there is nothing to delete. Returns whether a
     * delete was dispatched, for the caller's feedback.
     */
    fun undoTranscript(): Boolean {
        val phase = dictation.phase
        if (phase != DictationBus.Phase.LISTENING && phase != DictationBus.Phase.STARTING) {
            appendLog("undo: nothing is dictating")
            return false
        }
        activity.startService(
            Intent(activity, DictationService::class.java).setAction(DictationService.ACTION_UNDO),
        )
        appendLog("undo: deleting the last phrase on the host")
        return true
    }

    /** Routes the host's permission result to the pending action. */
    fun onRequestPermissionsResult(
        requestCode: Int,
        grantResults: IntArray,
    ) {
        val action = pendingAction
        pendingAction = null
        val granted = grantResults.all { it == PackageManager.PERMISSION_GRANTED }
        when (requestCode) {
            PERMISSION_REQUEST -> {
                if (granted) {
                    action?.invoke()
                } else {
                    appendLog("permission denied; dictation needs the microphone")
                }
            }

            CONNECT_REQUEST -> {
                if (granted) {
                    action?.invoke()
                } else {
                    appendLog("Bluetooth/location permission denied")
                }
            }
        }
    }

    // --- task-1 selftest --------------------------------------------------

    private fun connectAndSend(text: String) {
        val needed = Permissions.runtime(Build.VERSION.SDK_INT, withNotifications = false)
        val missing = Permissions.missing(activity, needed)
        if (missing.isNotEmpty()) {
            pendingAction = { doConnectAndSend(text) }
            activity.requestPermissions(missing.toTypedArray(), CONNECT_REQUEST)
            return
        }
        doConnectAndSend(text)
    }

    private fun doConnectAndSend(text: String) {
        Thread {
            if (!DongleKeeper.connect(activity)) {
                appendLog("selftest: connect failed")
                return@Thread
            }
            val current = DongleKeeper.link(activity)
            runCatching { current.send(Frame.Text(text)) }
                .onSuccess { appendLog("selftest: sent one fixed snapshot") }
                .onFailure { appendLog("selftest: send failed: ${reason(it)}") }
        }.start()
    }

    /**
     * Headless test hook for the full command path: types the phrase as a
     * normal `Text` snapshot, then runs the same matching and plan a live
     * partial would — the corrected snapshot that backspaces the trigger, then
     * the steps as `0x05` chords in the same session. The phrase itself is
     * never logged; only the command id and failures.
     */
    private fun sendCommandProbe(phrase: String) {
        if (phrase.isBlank()) {
            appendLog("sendcommand: empty phrase")
            return
        }
        val phase = dictation.phase
        if (phase == DictationBus.Phase.LISTENING || phase == DictationBus.Phase.STARTING) {
            appendLog("sendcommand: stop listening first")
            return
        }
        val needed = Permissions.runtime(Build.VERSION.SDK_INT, withNotifications = false)
        val missing = Permissions.missing(activity, needed)
        if (missing.isNotEmpty()) {
            pendingAction = { sendCommandProbe(phrase) }
            activity.requestPermissions(missing.toTypedArray(), CONNECT_REQUEST)
            return
        }
        Thread {
            if (!DongleKeeper.connect(activity)) {
                appendLog("sendcommand: no link")
                return@Thread
            }
            val current = DongleKeeper.link(activity)
            val session =
                LinkSession(
                    current,
                    { keyRegistry.registry.containsUsage(it) },
                    onError = { appendLog(it) },
                    protocolVersion = { current.protocolVersion },
                )
            val tick = CommandState().tick(commands.store, phrase)
            runCatching {
                session.start()
                session.update(phrase)
                session.update(tick.segment)
                tick.match?.let { match ->
                    playSteps(
                        session,
                        planSteps(match.command, keyRegistry.registry),
                        onError = { message, _ -> appendLog("sendcommand: $message") },
                    )
                }
                session.stop()
            }.onSuccess {
                appendLog("sendcommand: ${tick.match?.command?.id ?: "no match"}")
            }.onFailure { appendLog("sendcommand failed: ${reason(it)}") }
        }.start()
    }

    // --- WAV probe (measurement path) -------------------------------------

    fun startWav() {
        if (running) {
            appendLog("already running")
            return
        }
        running = true
        worker =
            Thread {
                try {
                    runWav()
                } catch (t: Throwable) {
                    Log.e(TAG, "run failed", t)
                    LogBus.log(LogLevel.ERROR, "WAV probe failed: ${reason(t)}")
                } finally {
                    running = false
                }
            }.also { it.start() }
    }

    fun stopProbe() {
        running = false
        worker?.join(2_000)
        worker = null
    }

    /**
     * The probe clip for the active device: `sample-<language>.wav` when a
     * language the device's layouts name has one and the file is present, else
     * the generic `sample.wav`, so a measurement uses speech in the model's
     * language.
     */
    private fun sampleFile(
        base: File,
        languages: List<Language>,
    ): File {
        val tagged = languages.firstOrNull()?.let { File(base, "sample-${it.tag}.wav") }
        return if (tagged != null && tagged.isFile) tagged else File(base, WAV)
    }

    /**
     * The WAV probe for an offline engine: the same [OfflineEngineSession] the
     * service runs, fed at real-time cadence so the queue's backlog and the
     * model's decode RTF are the production ones. When diarization is on, the
     * same [DiarizationPass] the service wires in is passed as the queue's
     * run splitter, so the probe exercises the split path end to end — the
     * pass's worker, generation and timeout included. Each closed window, the
     * drain, its speaker labels and the final transcript go to the log, and
     * the decode RTF is stored per model as the probe measurement.
     */
    private fun runOfflineWav(
        entry: ModelEntry,
        dir: File,
        base: File,
        samples: FloatArray,
        decoding: DecodingMode,
    ) {
        val vad = entry.files.firstOrNull { it.role == "vad" }?.let { File(dir, it.name) }
        val engine =
            OfflineEngineSession.build(
                dir,
                entry,
                derivedLanguages().firstOrNull(),
                prefs.segmentCap(),
                vad,
                decoding = decoding,
                onLog = { appendLog(it) },
                onWarn = { message, t -> appendLog(message + (t?.let { ": ${reason(it)}" } ?: "")) },
            )
        val pass = probeDiarizationPass(base)
        var decodeSeconds = 0.0
        var decodeElapsedMs = 0L
        var audioSamples = 0L
        var segments = 0
        var maxBacklog = 0f
        val started = SystemClock.elapsedRealtimeNanos()
        val display: String
        try {
            engine.begin(
                spanAudio = SpanAudio { null },
                linkNow = { true },
                onDecode = { seconds, elapsedMs ->
                    decodeSeconds += seconds
                    decodeElapsedMs += elapsedMs
                    appendLog("offline decode: %.2fs in %dms (RTF %.2f)".format(seconds, elapsedMs, elapsedMs / 1000.0 / seconds))
                },
                useRecording = { false },
                runSplitter = pass?.let { built -> { audio -> built.split(audio) } },
            )
            var i = 0
            while (running && i < samples.size) {
                val n = min(CHUNK_SAMPLES, samples.size - i)
                val recognition = engine.feed(samples.copyOfRange(i, i + n))
                audioSamples += n
                i += n
                segments = logOfflineSegment(segments, recognition)
                maxBacklog = maxOf(maxBacklog, engine.pendingSeconds().toFloat())
                Thread.sleep(n * 1000L / SherpaSession.SAMPLE_RATE)
            }
            engine.finishInput()
            while (running && (engine.hasQueued() || engine.hasResult())) {
                val recognition = engine.feed(FloatArray(0))
                segments = logOfflineSegment(segments, recognition)
                maxBacklog = maxOf(maxBacklog, engine.pendingSeconds().toFloat())
                Thread.sleep(20)
            }
            display = engine.finish()
        } finally {
            engine.release()
            pass?.close()
        }
        val wallSec = (SystemClock.elapsedRealtimeNanos() - started) / 1e9
        val audioSec = audioSamples.toDouble() / SherpaSession.SAMPLE_RATE
        val rtf = if (decodeSeconds > 0) decodeElapsedMs / 1000.0 / decodeSeconds else 0.0
        appendLog(
            "offline audio %.2fs wall %.2fs RTF(decode) %.3f max backlog %.1fs peakRSS %.0fMB | %s"
                .format(audioSec, wallSec, rtf, maxBacklog, ProcessMetrics.peakRssKb() / 1024.0, display),
        )
        measuredModels.recordProbe(entry.id, rtf, ProcessMetrics.peakRssKb() / 1024.0)
        measured = measuredModels.all()
    }

    /** Logs one decoded window when [recognition] ends one; returns the count. */
    private fun logOfflineSegment(
        count: Int,
        recognition: Recognition,
    ): Int {
        if (!recognition.endpoint || recognition.segment.isEmpty()) {
            return count
        }
        appendLog("offline segment %d: %s".format(count + 1, recognition.segment))
        if (recognition.segmentWords.isNotEmpty()) {
            appendLog(labelLine(recognition.segmentWords))
        }
        return count + 1
    }

    /**
     * The probe's `text:speaker@start-end` label line for [words], whose times
     * are session-absolute, so a fixture's turn table scores the labels without
     * the probe restating where each segment began. Shared by the streaming and
     * offline probes.
     */
    private fun labelLine(words: List<RecognizedWord>): String =
        "diarization labels: " +
            words.joinToString(" ") {
                "${it.text}:${it.speaker ?: "-"}@%.2f-%.2f".format(it.startSeconds, it.endSeconds)
            }

    /**
     * The probe's hotword vocab file, or null when the list is empty, the
     * model cannot be biased, or a cjkchar unit needs no asset. The phrases
     * never reach the log, only the count.
     */
    private fun probeHotwordVocab(
        entry: ModelEntry,
        hotwords: List<Hotword>,
    ): File? {
        if (hotwords.isEmpty()) return null
        val vocabulary = entry.hotwordVocabulary
        if (vocabulary == null) {
            appendLog("hotwords: ${entry.id} cannot use them; ignoring ${hotwords.size}")
            return null
        }
        val asset = vocabulary.asset ?: return null
        return HotwordVocab.ensure(activity, asset)
    }

    private fun runWav() {
        val entry = active
        if (entry == null) {
            appendLog("model catalog unavailable")
            return
        }
        val base = modelDir()
        val languages = derivedLanguages()
        val file = wavProbe?.let { File(base, it) } ?: sampleFile(base, languages)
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
        val decoding = decodingProbe ?: prefs.decoding()
        val hotwords = hotwordsProbe ?: hotwords.phrases
        val vocab = probeHotwordVocab(entry, hotwords)
        appendLog(
            "model ${entry.id} (${entry.mode.label}, ${entry.sizeMb} MB), decoding ${decoding.token}" +
                if (vocab == null) "" else ", hotwords ${hotwords.size}",
        )
        val dir = ModelSelection.modelDir(base, entry.id)
        if (!entry.isStreaming) {
            runOfflineWav(entry, dir, base, samples, decoding)
            return
        }
        val session =
            SherpaSession.build(
                dir,
                entry,
                decoding,
                hotwords,
                vocab,
                cap = prefs.segmentCap(),
                language = derivedLanguages().firstOrNull(),
            ) {
                appendLog(it)
            }
        if (liveProbe) {
            runLiveProbe(session, samples, base, prefs.segmentCap())
            return
        }
        val diarizer = probeDiarizer(base)
        // The live layer runs first, on the fresh book; resetting it after
        // keeps the segment passes' measurement comparable to the documented one.
        diarizer?.let { logLiveDiarization(it, samples) }
        diarizer?.reset()
        try {
            val started = SystemClock.elapsedRealtimeNanos()
            var audioSamples = 0L
            val segment = mutableListOf<FloatArray>()
            // The in-progress segment's words at the last feed, so the tail
            // after the loop can be labelled even without an endpoint. The
            // base is where that segment starts on the session clock, which
            // the diarizer's segment-relative runs are moved onto.
            var tailWords: List<RecognizedWord> = emptyList()
            var tailBase = 0f

            /**
             * Runs the diarizer over one drained segment, against the words
             * current at the call, so the tail after the loop is labelled even
             * without an endpoint.
             */
            fun runPasses(audio: List<FloatArray>) {
                diarizer?.let { logDiarization(it, audio, tailWords, tailBase) }
            }

            var i = 0
            val metrics = SessionMetrics()
            while (running && i < samples.size) {
                val n = min(CHUNK_SAMPLES, samples.size - i)
                val chunk = samples.copyOfRange(i, i + n)
                if (diarizer != null) {
                    segment.add(chunk)
                }
                val feedStart = SystemClock.elapsedRealtimeNanos()
                val recognition = session.feed(chunk)
                val feedEnd = SystemClock.elapsedRealtimeNanos()
                metrics.record(n, feedStart, feedEnd, recognition.display)
                audioSamples += n
                i += n
                tailWords = recognition.segmentWords
                tailBase = recognition.segmentBaseSeconds
                if (recognition.endpoint) {
                    appendLog(
                        "segment %d: %.2fs..%.2fs, %d word(s)".format(
                            recognition.segmentIndex,
                            recognition.segmentBaseSeconds,
                            audioSamples.toDouble() / SherpaSession.SAMPLE_RATE,
                            recognition.segmentWords.size,
                        ),
                    )
                    runPasses(drainSegments(segment))
                    tailWords = emptyList()
                }
            }
            if (running) {
                session.finish()
            }
            if (diarizer != null) {
                // The tail after the last endpoint: the streaming model was
                // flushed over it, so the diarizer sees it too.
                runPasses(drainSegments(segment))
            }
            val wallSec = (SystemClock.elapsedRealtimeNanos() - started) / 1e9
            val audioSec = audioSamples.toDouble() / SherpaSession.SAMPLE_RATE
            val rtf = if (audioSec > 0) wallSec / audioSec else 0.0
            val display = session.display()
            val words = session.displayWords()
            val timeline =
                if (WordTimeline.reconstruct(words).lowercase() == display.lowercase()) {
                    "matches"
                } else {
                    "differs"
                }
            appendLog(
                "timeline: %d word(s), %.2fs..%.2fs, reconstruct %s".format(
                    words.size,
                    words.firstOrNull()?.startSeconds ?: 0f,
                    words.lastOrNull()?.endSeconds ?: 0f,
                    timeline,
                ),
            )
            val realtime = if (wallSec > 0) audioSec / wallSec else 0.0
            appendLog(
                "audio %.2fs wall %.2fs RTF(wall/audio) %.3f (%.1fx realtime) peakRSS %.0fMB | %s"
                    .format(audioSec, wallSec, rtf, realtime, ProcessMetrics.peakRssKb() / 1024.0, display),
            )
            // The probe's own numbers, stored per model: the burst-condition
            // RTF and RSS the Models row shows next to the live session's. The
            // streaming number is the recognizer's feed spans alone. A probe
            // run is not a bus session, so the Models rows need the refresh
            // here.
            measuredModels.recordProbe(entry.id, metrics.computeRtf(), ProcessMetrics.peakRssKb() / 1024.0)
            measured = measuredModels.all()
        } finally {
            session.release()
            diarizer?.release()
        }
    }

    /**
     * The catalog bundle and its directory the probe should use, or null when
     * the mode is off, the catalog has no bundle or its files are missing.
     */
    private fun probeDiarizationPlan(base: File): Pair<DiarizationBundle, File>? {
        if (!diarizationEnabled) return null
        val bundle =
            diarizationBundle ?: run {
                appendLog("diarization: no catalog bundle")
                return null
            }
        val dir = ModelSelection.modelDir(base, bundle.id)
        val missing = ModelStore.missing(dir, bundle.files)
        if (missing.isNotEmpty()) {
            appendLog("diarization ${bundle.id}: missing ${missing.joinToString { it.name }}")
            return null
        }
        appendLog(
            "diarization engine: %s (threshold %.2f, match %.2f, on %.2f, off %.2f, cap %d)".format(
                bundle.id,
                bundle.clusteringThreshold,
                bundle.matchThreshold,
                bundle.minDurationOn,
                bundle.minDurationOff,
                diarizationCap,
            ),
        )
        return bundle to dir
    }

    /**
     * The probe's diarizer over the catalog bundle, or null when the mode is
     * off, the bundle is unavailable or its files are not installed.
     */
    private fun probeDiarizer(base: File): Diarization? {
        val (bundle, dir) = probeDiarizationPlan(base) ?: return null
        return runCatching { Diarization.build(dir, bundle, diarizationCap, ::appendLog, probeSeparator(base)) }
            .onFailure { appendLog("diarization ${bundle.id}: ${reason(it)}") }
            .getOrNull()
    }

    /**
     * The production pass the offline probe wires in, or null when diarization
     * is off or its engine is missing. Unlike [probeDiarizer] this is the
     * service's own [DiarizationPass], so the offline queue blocks on its
     * worker exactly as it does in production and the split path is what runs.
     */
    private fun probeDiarizationPass(base: File): DiarizationPass? {
        val (bundle, dir) = probeDiarizationPlan(base) ?: return null
        return runCatching {
            DiarizationPass.build(
                dir,
                bundle,
                diarizationCap,
                clock = { SystemClock.elapsedRealtime() },
                onLog = ::appendLog,
                onWarn = { message, t -> appendLog(message + (t?.let { ": ${reason(it)}" } ?: "")) },
                separator = probeSeparator(base),
            )
        }.onFailure { appendLog("diarization ${bundle.id}: ${reason(it)}") }
            .getOrNull()
    }

    /**
     * The separator the probe should hold, or null when the switch is off,
     * this build carries no shim, the catalog has no entry or its model is not
     * installed. Each miss logs why, so a probe run says what it measured.
     */
    private fun probeSeparator(base: File): Separator? {
        if (!diarizationSeparate) {
            return null
        }
        if (!NativeSeparator.available) {
            appendLog("separator: this build carries no runtime")
            return null
        }
        val entry =
            separatorEntry ?: run {
                appendLog("separator: the catalog carries none")
                return null
            }
        val dir = ModelSelection.modelDir(base, entry.id)
        val missing = ModelStore.absent(dir, entry.files)
        if (missing.isNotEmpty()) {
            appendLog("separator ${entry.id}: missing ${missing.joinToString()}")
            return null
        }
        return NativeSeparator
            .build(File(dir, entry.file.name).absolutePath)
            ?.also { appendLog("separator: ${entry.id} on") }
    }

    /**
     * Runs [LiveProbe] over the fixture: the live-colour end-to-end check. It
     * owns the session for the run and releases it.
     */
    private fun runLiveProbe(
        session: SherpaSession,
        samples: FloatArray,
        base: File,
        segmentCap: SegmentCap,
    ) {
        try {
            val (bundle, dir) =
                probeDiarizationPlan(base) ?: run {
                    appendLog("live: diarization is off or its engine is missing")
                    return
                }
            LiveProbe.run(
                session = session,
                samples = samples,
                bundle = bundle,
                dir = dir,
                cap = diarizationCap,
                segmentCap = segmentCap,
                chunkSamples = CHUNK_SAMPLES,
                log = ::appendLog,
            )
        } finally {
            session.release()
        }
    }

    /**
     * Runs the probe's diarizer over one segment and logs its runs, their
     * session speakers, the word labels and the peak RSS. [base] is where the
     * segment starts on the session clock, so the diarizer's segment-relative
     * runs are moved onto the words' timeline before they are matched. A
     * segment with no words (the tail) logs the runs alone.
     */
    private fun logDiarization(
        diarizer: Diarization,
        audio: List<FloatArray>,
        words: List<RecognizedWord>,
        base: Float,
    ) {
        if (audio.isEmpty()) return
        val samples = FloatArray(audio.sumOf { it.size })
        var at = 0
        for (chunk in audio) {
            chunk.copyInto(samples, at)
            at += chunk.size
        }
        val seconds = samples.size.toDouble() / SherpaSession.SAMPLE_RATE
        val started = SystemClock.elapsedRealtime()
        val runs =
            runCatching { diarizer.process(samples) }
                .onFailure { appendLog("diarization: ${reason(it)}") }
                .getOrNull() ?: return
        val wallMs = SystemClock.elapsedRealtime() - started
        val rtf = if (seconds > 0) wallMs / 1000.0 / seconds else 0.0
        appendLog(
            "diarization: %.2fs wall %dms (RTF %.2f) peakRSS %.0fMB, %d run(s), speaker(s) %s".format(
                seconds,
                wallMs,
                rtf,
                ProcessMetrics.peakRssKb() / 1024.0,
                runs.size,
                runs
                    .mapNotNull { it.speaker }
                    .distinct()
                    .sorted()
                    .joinToString(","),
            ),
        )
        if (words.isNotEmpty()) {
            val labelled = labelWords(words, runs.map { it.shifted(base) })
            appendLog(labelLine(labelled))
        }
    }

    /**
     * Measures the live provisional layer over the whole fixture with the same
     * 1.5 s window and one-second hop the pass uses: one line per voiced window
     * with its embedding wall time and speaker, then the aggregate RTF. Called
     * before the segment passes; the caller resets the book so they start
     * clean. A quiet window logs `skipped`, so the probe shows how much of the
     * audio the gate drops.
     */
    private fun logLiveDiarization(
        diarizer: Diarization,
        samples: FloatArray,
    ) {
        if (!diarizationLive) return
        val windowSamples = (DiarizationPass.LIVE_WINDOW_SECONDS * SherpaSession.SAMPLE_RATE).toInt()
        val hopSamples = (DiarizationPass.LIVE_HOP_SECONDS * SherpaSession.SAMPLE_RATE).toInt()
        var start = 0
        var voiced = 0
        var wallMs = 0L
        val speakers = HashMap<Int, Int>()
        while (start + windowSamples <= samples.size) {
            val slice = samples.copyOfRange(start, start + windowSamples)
            val offset = start.toFloat() / SherpaSession.SAMPLE_RATE
            if (rms(slice) < DiarizationPass.LIVE_MIN_RMS) {
                appendLog("diarization live: %.2fs skipped (quiet)".format(offset))
                start += hopSamples
                continue
            }
            val at = SystemClock.elapsedRealtime()
            val speaker =
                runCatching { diarizer.provisional(slice) }
                    .onFailure { appendLog("diarization live: ${reason(it)}") }
                    .getOrNull()
            val ms = SystemClock.elapsedRealtime() - at
            wallMs += ms
            voiced++
            speaker?.let { speakers[it] = (speakers[it] ?: 0) + 1 }
            appendLog("diarization live: %.2fs wall %dms speaker %s".format(offset, ms, speaker?.toString() ?: "-"))
            start += hopSamples
        }
        val audio = voiced * DiarizationPass.LIVE_WINDOW_SECONDS
        appendLog(
            "diarization live: %d window(s), audio %.2fs, wall %.2fs, RTF %.3f, speaker(s) %s".format(
                voiced,
                audio,
                wallMs / 1000.0,
                if (audio > 0) wallMs / 1000.0 / audio else 0.0,
                speakers.keys.sorted().joinToString(","),
            ),
        )
    }

    /** Takes the buffered segment audio, leaving the buffer empty. */
    private fun drainSegments(segment: MutableList<FloatArray>): List<FloatArray> {
        val audio = segment.toList()
        segment.clear()
        return audio
    }

    fun appendLog(line: String) {
        Log.i(TAG, line)
        LogBus.log(LogLevel.INFO, line)
    }

    /** Invalidates and releases every background task; call from `onDestroy`. */
    fun shutdown() {
        stopProbe()
        stopModelWork()
    }
}

/** A throwable's message, or its class name when it carries none. */
private fun reason(t: Throwable): String = t.message ?: t.javaClass.simpleName
