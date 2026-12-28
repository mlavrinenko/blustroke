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
 */
class DictationController(
    private val activity: ComponentActivity,
) {
    companion object {
        const val TAG = "BlustrokeProbe"
        const val PERMISSION_REQUEST = 1
        const val CONNECT_REQUEST = 2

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

    val engineLabel: Int
        get() =
            when (active?.family) {
                null -> R.string.common_none
                ModelFamily.TINY_ASR -> R.string.engine_tinyasr
                else -> R.string.engine_sherpa
            }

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

    var downloadFailure by mutableStateOf<DownloadFailure?>(null)
        private set

    var diarizationBundles by mutableStateOf<List<DiarizationBundle>>(emptyList())
        private set

    var diarizationBundle by mutableStateOf<DiarizationBundle?>(null)
        private set

    var diarizationEnabled by mutableStateOf(false)
        private set

    var diarizationCap by mutableStateOf(MAX_SPEAKERS)
        private set

    var diarizationLive by mutableStateOf(true)
        private set

    var separatorEntry by mutableStateOf<SeparatorEntry?>(null)
        private set

    var diarizationSeparate by mutableStateOf(false)
        private set

    var diarizationFormat by mutableStateOf(DiarizationFormat.TEXT)
        private set

    var diarizationColors by mutableStateOf(List(MAX_SPEAKERS) { null as String? })
        private set

    var sessionKeep by mutableStateOf(DEFAULT_KEEP_RECORDINGS)
        private set

    internal var sessionState by mutableStateOf(SessionsState(currentId = SessionCursor.current()))
        private set

    private val prefs = ModelPrefs(activity)
    private val diarizationPrefs = DiarizationPrefs(activity)
    private val sessionPrefs = SessionPrefs(activity)
    private val measuredModels = MeasuredModels(activity)

    private val sessionStore: SessionStore
        get() = SessionStore(File(activity.filesDir, SessionStore.DIR))

    val devices = DeviceController(DevicePrefs(activity)) { onDevicesChanged() }

    val layoutStore =
        LayoutController(
            LayoutPrefs(activity),
            inUse = { id -> devices.book.devices.any { id in it.layoutIds } },
            onChanged = { onLayoutsChanged() },
        )

    var decoding by mutableStateOf(DecodingMode.GREEDY)
        private set

    var segmentCap by mutableStateOf(SegmentCap.TEN)
        private set

    var measured by mutableStateOf<Map<String, ModelMeasurements>>(emptyMap())
        private set

    private var liveDeviceId: String? = null
    private var liveLayoutSignature: String? = null
    private var liveModelId: String? = null

    private var decodingProbe: DecodingMode? = null

    private var hotwordsProbe: List<Hotword>? = null

    private var wavProbe: String? = null

    private var liveProbe = false

    private var transcribeProbeId: String? = null

    val keyRegistry = KeyRegistryController(activity)

    val commands = CommandController(activity) { keyRegistry.registry }

    val hotwords = HotwordController(HotwordPrefs(activity)) { onHotwordsChanged() }

    private var knownDeviceIds: Set<String> =
        devices.book.devices
            .map { it.id }
            .toSet()

    private var pendingAction: (() -> Unit)? = null

    @Volatile
    private var pairing = false

    val pairingInFlight: Boolean
        get() = pairing

    private var worker: Thread? = null
    private var modelThread: Thread? = null
    private var modelGeneration = 0

    @Volatile
    private var running = false

    private var autoListen = false

    private val busListener: (DictationBus.State) -> Unit = { state ->
        // A live phase settling into idle or paused means the service just
        // wrote the session's measurement; pick it up for the Models rows.
        val wasLive = dictation.phase == DictationBus.Phase.LISTENING || dictation.phase == DictationBus.Phase.STARTING
        val settled = state.phase == DictationBus.Phase.IDLE || state.phase == DictationBus.Phase.PAUSED
        if (wasLive && settled) {
            measured = measuredModels.all()
        }
        if (transcribeProbeId != null && state.transcribeSession == transcribeProbeId &&
            !state.transcribing && state.transcribeText.isNotEmpty()
        ) {
            appendLog("transcribe probe: ${state.transcribeText}")
            transcribeProbeId = null
        }
        dictation = state
    }

    fun attach() {
        dictation = DictationBus.addListener(busListener)
        measured = measuredModels.all()
    }

    fun detach() {
        DictationBus.removeListener(busListener)
    }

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
        intent.getStringExtra("wavfile")?.let { wavProbe = it }
        liveProbe = intent.getBooleanExtra("live", false)
        intent.getStringExtra("decoding")?.let { decodingProbe = DecodingMode.parse(it) }
        intent.getStringExtra("hotwords")?.let { raw ->
            hotwordsProbe =
                if (raw.equals("none", ignoreCase = true)) emptyList() else parseHotwords(raw.replace(';', '\n'))
        }
        if (intent.getBooleanExtra("autorun", false)) {
            startWav(
                modelId = intent.getStringExtra("probemodel"),
                language = intent.getStringExtra("probelanguage")?.takeIf { it.isNotBlank() }?.let(Language::parse),
                paced = intent.getBooleanExtra("paced", false),
            )
        }
        if (intent.getBooleanExtra("download", false)) {
            active?.let { startDownload(it) }
        }
        when (intent.getStringExtra("sendchord")) {
            null -> Unit
            "enter" -> sendChord("Enter", Mods.NONE, ENTER)
            "ctrl+enter" -> sendChord("Ctrl+Enter", Mods.CTRL, ENTER)
            else -> appendLog("sendchord: unknown chord")
        }
        // Headless test hook: `--es sendcommand "do send now"` types the phrase
        // as a normal snapshot, then runs the same command path a partial would.
        intent.getStringExtra("sendcommand")?.let { sendCommandProbe(it) }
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

    private fun verifyAll(
        base: File,
        entries: List<ModelEntry>,
        bundles: List<DiarizationBundle>,
        separator: SeparatorEntry? = null,
    ): Map<String, List<ModelFile>> =
        entries.associate { it.id to ModelSelection.missing(base, it) } +
            bundles.associate { it.id to ModelSelection.missing(base, it) } +
            (separator?.let { listOf(it.id to ModelSelection.missing(base, it.id, it.files)) } ?: emptyList())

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

    fun startDownload(entry: ModelEntry) {
        startDownload(entry.id, entry.name, entry.files)
    }

    fun startDiarizationDownload(bundle: DiarizationBundle) {
        startDownload(bundle.id, bundle.name, bundle.files)
    }

    fun startSeparatorDownload() {
        val entry = separatorEntry ?: return
        startDownload(entry.id, entry.name, entry.files)
    }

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

    fun chooseDecoding(mode: DecodingMode) {
        if (prefs.decoding() == mode) return
        prefs.setDecoding(mode)
        decoding = mode
        appendLog("decoding: ${mode.token}")
        restartSession(carryTranscript = true)
    }

    fun chooseSegmentCap(cap: SegmentCap) {
        if (prefs.segmentCap() == cap) return
        prefs.setSegmentCap(cap)
        segmentCap = cap
        appendLog("segment cap: ${cap.token}")
        restartSession(carryTranscript = true)
    }

    fun chooseDiarization(enabled: Boolean) {
        if (diarizationPrefs.enabled() == enabled) return
        diarizationPrefs.setEnabled(enabled)
        diarizationEnabled = enabled
        appendLog(if (enabled) "diarization on" else "diarization off")
    }

    fun chooseDiarizationCap(cap: Int) {
        val next = cap.coerceIn(MIN_SPEAKERS, MAX_SPEAKERS)
        if (diarizationPrefs.cap() == next) return
        diarizationPrefs.setCap(next)
        diarizationCap = next
        appendLog("diarization speakers: $next")
    }

    fun chooseDiarizationLive(live: Boolean) {
        if (diarizationPrefs.liveColors() == live) return
        diarizationPrefs.setLiveColors(live)
        diarizationLive = live
        appendLog(if (live) "diarization live colors on" else "diarization live colors off")
    }

    fun chooseDiarizationSeparate(separate: Boolean) {
        if (diarizationPrefs.separateOverlap() == separate) return
        diarizationPrefs.setSeparateOverlap(separate)
        diarizationSeparate = separate
        appendLog(if (separate) "diarization: separate overlaps on" else "diarization: separate overlaps off")
    }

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

    internal fun newSession() {
        activity.startService(
            Intent(activity, DictationService::class.java).setAction(DictationService.ACTION_NEW_SESSION),
        )
        sessionState = sessionState.startedNew()
        appendLog("session: new")
    }

    internal fun closeSession(deleteId: String? = null) {
        if (deleteId != null && SessionCursor.current() != deleteId) return
        if (closeStopsMic(dictation)) {
            activity.startService(
                Intent(activity, DictationService::class.java)
                    .setAction(DictationService.ACTION_CLOSE_SESSION)
                    .putExtra(DictationService.EXTRA_DELETE_SESSION_ID, deleteId),
            )
        } else {
            if (deleteId != null) sessionStore.delete(deleteId)
            DictationBus.update(::clearedByClose)
            SessionCursor.clear()
        }
        sessionState = if (deleteId == null) sessionState.closed() else sessionState.deleted(deleteId)
        appendLog(if (deleteId == null) "session: closed" else "session: delete requested for $deleteId")
    }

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

    internal fun cancelTranscribe() {
        if (!dictation.transcribing) {
            return
        }
        activity.startService(
            Intent(activity, DictationService::class.java).setAction(DictationService.ACTION_TRANSCRIBE_CANCEL),
        )
        appendLog("transcribe: cancel requested")
    }

    internal fun clearTranscribe() {
        activity.startService(
            Intent(activity, DictationService::class.java).setAction(DictationService.ACTION_TRANSCRIBE_CLEAR),
        )
    }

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

    fun chooseDiarizationFormat(format: DiarizationFormat) {
        if (diarizationPrefs.format() == format) return
        diarizationPrefs.setFormat(format)
        diarizationFormat = format
        appendLog("diarization format: ${format.token}")
    }

    fun chooseDiarizationColor(
        slot: Int,
        hex: String?,
    ) {
        diarizationPrefs.setColor(slot, hex)
        diarizationColors = diarizationColors.toMutableList().also { it[slot] = hex }
    }

    fun availableMemoryMb(): Long {
        val manager = activity.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 0
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        return info.availMem / (1024L * 1024L)
    }

    fun chooseDiarizationBundle(id: String?) {
        if (diarizationPrefs.bundleId() == id) return
        diarizationPrefs.setBundleId(id)
        diarizationBundle = resolveDiarization(diarizationBundles, id)
        appendLog("diarization engine: ${diarizationBundle?.id ?: "none"}")
    }

    fun deleteDiarization(bundle: DiarizationBundle) {
        val dir = ModelSelection.modelDir(modelDir(), bundle.id)
        for (file in bundle.files) {
            File(dir, file.name).delete()
        }
        dir.delete()
        appendLog("deleted the diarization models")
        refreshModel()
    }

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

    fun reDiarize(bundle: DiarizationBundle) {
        appendLog("diarization: re-diarize with ${bundle.id}")
        activity.startService(
            Intent(activity, DictationService::class.java)
                .setAction(DictationService.ACTION_REDIARIZE)
                .putExtra(DictationService.EXTRA_BUNDLE_ID, bundle.id),
        )
    }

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

    private fun derivedLanguages(): List<Language> = deviceLanguages(devices.active, layouts)

    private fun onLayoutsChanged() {
        layouts = LayoutCatalog.load(layoutStore.book.layouts)
        restartSession()
    }

    private fun onHotwordsChanged() {
        restartSession(carryTranscript = true)
    }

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

    fun stopModelWork() {
        modelGeneration++
        modelThread?.join(500)
        modelThread = null
    }

    fun modelDir(): File = activity.getExternalFilesDir(null) ?: activity.filesDir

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

    fun unloadModel() {
        activity.startService(
            Intent(activity, DictationService::class.java).setAction(DictationService.ACTION_UNLOAD),
        )
    }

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

    fun reconnect() {
        appendLog("reconnect requested")
        Thread {
            DongleKeeper.disconnect()
            if (!DongleKeeper.connect(activity)) {
                appendLog("reconnect failed")
            }
        }.start()
    }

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

    fun cancelPairing() {
        appendLog("pairing cancelled")
        val current = DongleKeeper.current() ?: return
        Thread { current.cancelPairing() }.start()
    }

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

    private fun linkLive(): Boolean = DongleKeeper.current()?.isLinked() == true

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

    fun startWav(
        modelId: String? = null,
        language: Language? = null,
        paced: Boolean = false,
    ) {
        if (running) {
            appendLog("already running")
            return
        }
        running = true
        worker =
            Thread {
                try {
                    runWav(modelId, language, paced)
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

    private fun sampleFile(
        base: File,
        languages: List<Language>,
    ): File {
        val tagged = languages.firstOrNull()?.let { File(base, "sample-${it.tag}.wav") }
        return if (tagged != null && tagged.isFile) tagged else File(base, WAV)
    }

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

    private fun labelLine(words: List<RecognizedWord>): String =
        "diarization labels: " +
            words.joinToString(" ") {
                "${it.text}:${it.speaker ?: "-"}@%.2f-%.2f".format(it.startSeconds, it.endSeconds)
            }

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

    private fun runWav(
        modelId: String?,
        language: Language?,
        paced: Boolean,
    ) {
        val entry = if (modelId == null) active else catalog.firstOrNull { it.id == modelId && it.isStreaming }
        if (entry == null) {
            appendLog("model catalog unavailable")
            return
        }
        val base = modelDir()
        val languages = language?.let { listOf(it) } ?: derivedLanguages()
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
            streamingSession(
                dir,
                entry,
                decoding,
                hotwords,
                vocab,
                cap = prefs.segmentCap(),
                language = languages.firstOrNull(),
            ) {
                appendLog(it)
            }
        if (liveProbe) {
            runLiveProbe(session, samples, base, prefs.segmentCap())
            return
        }
        val diarizer = if (modelId == null) probeDiarizer(base) else null
        // The live layer runs first, on the fresh book; resetting it after
        // keeps the segment passes' measurement comparable to the documented one.
        diarizer?.let { logLiveDiarization(it, samples) }
        diarizer?.reset()
        try {
            val started = SystemClock.elapsedRealtimeNanos()
            var audioSamples = 0L
            val segment = mutableListOf<FloatArray>()
            var tailWords: List<RecognizedWord> = emptyList()
            var tailBase = 0f
            var display = ""
            var erased = 0
            var firstMs: Long? = null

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
                if (paced) {
                    val due = started + (audioSamples + n) * 1_000_000_000L / SherpaSession.SAMPLE_RATE
                    val delay = (due - SystemClock.elapsedRealtimeNanos()) / 1_000_000L
                    if (delay > 0) SystemClock.sleep(delay)
                }
                val feedStart = SystemClock.elapsedRealtimeNanos()
                val recognition = session.feed(chunk)
                val feedEnd = SystemClock.elapsedRealtimeNanos()
                metrics.record(n, feedStart, feedEnd, recognition.display)
                audioSamples += n
                i += n
                if (firstMs == null && recognition.display.isNotBlank()) firstMs = (feedEnd - started) / 1_000_000L
                erased += display.length - display.commonPrefixWith(recognition.display).length
                display = recognition.display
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
                val final = session.finish()
                erased += display.length - display.commonPrefixWith(final).length
                display = final
            }
            if (diarizer != null) {
                // The tail after the last endpoint: the streaming model was
                // flushed over it, so the diarizer sees it too.
                runPasses(drainSegments(segment))
            }
            val wallSec = (SystemClock.elapsedRealtimeNanos() - started) / 1e9
            val audioSec = audioSamples.toDouble() / SherpaSession.SAMPLE_RATE
            val rtf = if (audioSec > 0) wallSec / audioSec else 0.0
            appendLog("stream: paced=$paced feedRTF=${metrics.computeRtf()} firstMs=$firstMs erased=$erased/${display.length}")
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
            if (modelId == null) {
                measuredModels.recordProbe(entry.id, metrics.computeRtf(), ProcessMetrics.peakRssKb() / 1024.0)
                measured = measuredModels.all()
            }
        } finally {
            session.release()
            diarizer?.release()
        }
    }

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

    private fun probeDiarizer(base: File): Diarization? {
        val (bundle, dir) = probeDiarizationPlan(base) ?: return null
        return runCatching { Diarization.build(dir, bundle, diarizationCap, ::appendLog, probeSeparator(base)) }
            .onFailure { appendLog("diarization ${bundle.id}: ${reason(it)}") }
            .getOrNull()
    }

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

    private fun runLiveProbe(
        session: EngineSession,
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

    private fun drainSegments(segment: MutableList<FloatArray>): List<FloatArray> {
        val audio = segment.toList()
        segment.clear()
        return audio
    }

    fun appendLog(line: String) {
        Log.i(TAG, line)
        LogBus.log(LogLevel.INFO, line)
    }

    fun shutdown() {
        stopProbe()
        stopModelWork()
    }
}

private fun reason(t: Throwable): String = t.message ?: t.javaClass.simpleName
