package com.blustroke.app

import android.Manifest
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.blustroke.app.ui.dictate.clearedByClose
import com.blustroke.app.ui.keys.KeyRegistryPrefs
import com.blustroke.proto.Layout
import com.blustroke.proto.Mods
import com.blustroke.proto.SwitchChord
import com.blustroke.proto.UsEnglish
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max

/**
 * Owns the microphone, the recognizer and the BLE link while dictating.
 */
class DictationService : Service() {
    companion object {
        const val TAG = "BlustrokeService"

        const val ACTION_START = "com.blustroke.app.action.START"

        const val ACTION_PAUSE = "com.blustroke.app.action.PAUSE"

        const val ACTION_DISCONNECT = "com.blustroke.app.action.DISCONNECT"

        const val ACTION_RESTART = "com.blustroke.app.action.RESTART"
        const val EXTRA_CARRY = "carry_transcript"

        const val ACTION_SEND_KEY = "com.blustroke.app.action.SEND_KEY"
        const val EXTRA_MODS = "mods"
        const val EXTRA_SCANCODE = "scancode"

        const val EXTRA_SEND_LABEL = "send_label"

        const val ACTION_SEND_REFUSED = "com.blustroke.app.action.SEND_REFUSED"

        const val ACTION_SEND_COMMAND = "com.blustroke.app.action.SEND_COMMAND"
        const val EXTRA_COMMAND_ID = "command_id"

        const val ACTION_NEW_SESSION = "com.blustroke.app.action.NEW_SESSION"

        const val ACTION_CLOSE_SESSION = "com.blustroke.app.action.CLOSE_SESSION"

        const val ACTION_FORGET = "com.blustroke.app.action.FORGET"

        const val ACTION_UNDO = "com.blustroke.app.action.UNDO"

        const val ACTION_UNLOAD = "com.blustroke.app.action.UNLOAD"

        const val ACTION_REDIARIZE = "com.blustroke.app.action.REDIARIZE"
        const val EXTRA_BUNDLE_ID = "bundle_id"

        const val ACTION_TRANSCRIBE = "com.blustroke.app.action.TRANSCRIBE"
        const val EXTRA_MODEL_ID = "model_id"

        const val ACTION_TRANSCRIBE_CANCEL = "com.blustroke.app.action.TRANSCRIBE_CANCEL"

        const val ACTION_TRANSCRIBE_CLEAR = "com.blustroke.app.action.TRANSCRIBE_CLEAR"

        const val ACTION_OPEN_SESSION = "com.blustroke.app.action.OPEN_SESSION"
        const val EXTRA_SESSION_ID = "session_id"
        const val EXTRA_DELETE_SESSION_ID = "delete_session_id"

        private const val CHANNEL_ID = "dictation"
        private const val NOTIFICATION_ID = 1
        private const val CHUNK_SAMPLES = SherpaSession.SAMPLE_RATE / 10

        private const val LEVEL_BLOCKS = 4

        private const val RSS_INTERVAL_NANOS = 1_000_000_000L

        private const val STARTUP_PROGRESS_INTERVAL_MS = 250L

        private const val DRAIN_TIMEOUT_MS = 2_000L

        private const val DRAIN_POLL_MS = 20L

        private const val BATCH_POLL_MS = 5L
    }

    private var worker: Thread? = null
    private var senderThread: HandlerThread? = null
    private var sender: Handler? = null

    private val registryPrefs by lazy { KeyRegistryPrefs(this) }

    private val commandPrefs by lazy { CommandPrefs(this) }

    private val hotwordPrefs by lazy { HotwordPrefs(this) }

    private val startupTiming by lazy { StartupTiming(this) }

    private val measuredModels by lazy { MeasuredModels(this) }

    @Volatile
    private var startedAtMs: Long = 0L

    @Volatile
    private var linkSession: LinkSession? = null

    @Volatile
    private var linkSessionLink: DongleLink? = null

    @Volatile
    private var linkSessionLayouts: List<Layout>? = null

    @Volatile
    private var engine: EngineSession? = null

    private var diarization: DiarizationPass? = null

    private var sessionStore: SessionStore? = null

    private var sessionWriter: SessionWriter? = null

    @Volatile
    private var transcribeThread: Thread? = null

    @Volatile
    private var transcribeCancelled = false

    private val sends = AtomicReference<List<SendEvent>>(emptyList())

    private var streamingKey: WarmModels.StreamingKey? = null

    private var offlineKey: WarmModels.OfflineKey? = null

    private var diarizationKey: WarmModels.DiarizationKey? = null

    @Volatile
    private var layouts: List<Layout> = listOf(UsEnglish)

    @Volatile
    private var switchChord: SwitchChord? = null

    @Volatile
    private var dongleIndex: Int = 0

    @Volatile
    private var record: AudioRecord? = null

    @Volatile
    private var listening = false

    @Volatile
    private var latestSegment = ""

    private class Finalized(
        val text: String,
        val eligible: Boolean,
    )

    private val finalizedSegments = ConcurrentLinkedQueue<Finalized>()

    private val segmentGate = SegmentGate()

    private val linkListener: (LinkState) -> Unit = { state ->
        if (listening) {
            if (state is LinkState.Linked) scheduleSend() else linkSession?.invalidate()
        }
    }

    private var sessionStarted = false
    private val sendPending = AtomicBoolean(false)

    private val clearEpoch = AtomicInteger(0)

    private var appliedClearEpoch = 0

    private val undoEpoch = AtomicInteger(0)

    private var appliedUndoEpoch = 0

    @Volatile
    private var commandState = CommandState()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        DongleKeeper.addListener(linkListener)
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        when (intent?.action) {
            ACTION_PAUSE -> {
                pauseListening()
            }

            ACTION_DISCONNECT -> {
                disconnectLink()
            }

            ACTION_RESTART -> {
                restartListening(intent.getBooleanExtra(EXTRA_CARRY, false))
            }

            ACTION_NEW_SESSION -> {
                newSession()
            }

            ACTION_CLOSE_SESSION -> {
                closeSession(intent.getStringExtra(EXTRA_DELETE_SESSION_ID))
            }

            ACTION_UNDO -> {
                undoPhrase()
            }

            ACTION_FORGET -> {
                forgetBond()
            }

            ACTION_SEND_KEY -> {
                sendChord(intent)
            }

            ACTION_SEND_REFUSED -> {
                recordRefusedSend(intent)
            }

            ACTION_SEND_COMMAND -> {
                sendCommand(intent)
            }

            ACTION_UNLOAD -> {
                unloadWarmModels()
            }

            ACTION_REDIARIZE -> {
                reDiarize(intent.getStringExtra(EXTRA_BUNDLE_ID))
            }

            ACTION_TRANSCRIBE -> {
                transcribeStoredSession(intent.getStringExtra(EXTRA_SESSION_ID), intent.getStringExtra(EXTRA_MODEL_ID))
            }

            ACTION_TRANSCRIBE_CANCEL -> {
                cancelTranscribe()
            }

            ACTION_TRANSCRIBE_CLEAR -> {
                DictationBus.update {
                    it.copy(transcribeSession = null, transcribeModel = null, transcribeText = "", transcribeProgress = 0f)
                }
            }

            ACTION_OPEN_SESSION -> {
                openSession(intent.getStringExtra(EXTRA_SESSION_ID))
            }

            else -> {
                startListening()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        DongleKeeper.removeListener(linkListener)
        stopListening()
        super.onDestroy()
    }

    private fun startListening(carry: RestartCarry = RestartCarry.FRESH) {
        if (listening) {
            return
        }
        cancelTranscribe()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            DictationBus.update {
                it.copy(phase = DictationBus.Phase.ERROR, message = "Microphone permission is required")
            }
            stopSelf()
            return
        }
        listening = true
        commandState = CommandState()
        latestSegment = ""
        finalizedSegments.clear()
        segmentGate.reset()
        startedAtMs = SystemClock.elapsedRealtime()
        startForegroundCompat(getString(R.string.notification_starting))
        sends.set(DictationBus.state.sends)
        val base = resumeCarry(carry)
        val session = startSessionRef()
        DictationBus.update {
            it.copy(
                phase = DictationBus.Phase.STARTING,
                text = base.transcript,
                words = base.words,
                session = session,
                message = "",
                metrics = DictationBus.Metrics(),
                startingProgress = STARTUP_FILL_FLOOR,
                diarizing = false,
            )
        }
        val thread = HandlerThread("blustroke-sender").also { it.start() }
        senderThread = thread
        sender = Handler(thread.looper)
        worker = Thread { runSession(base) }.also { it.start() }
    }

    private fun resumeCarry(carry: RestartCarry): RestartCarry {
        val stored =
            SessionCursor.current()?.let { id ->
                sessionStore().meta(id)?.let { RestartCarry(it.text, it.words, continues = true) }
            }
        val state = DictationBus.state
        return RestartCarry.resume(
            explicit = carry,
            paused = state.phase == DictationBus.Phase.PAUSED,
            liveText = state.text,
            liveWords = state.words,
            stored = stored,
        )
    }

    private fun startSessionRef(): SessionRef {
        val id = SessionCursor.current()
        val meta = id?.let { sessionStore().meta(it) }
        if (meta != null) return SessionRef(meta.id, meta.name, meta.startedMillis)
        val live = DictationBus.state
        return live.session?.takeIf { live.phase == DictationBus.Phase.PAUSED }
            ?: SessionRef(null, null, System.currentTimeMillis())
    }

    private fun pauseListening() {
        if (!listening) {
            // A pause that arrives after the worker already died must settle
            // the live-shaped state, or the screen stays on Listen with the
            // transcript still shown. A terminal error is left alone.
            settle(paused = true, clearText = false, onlyWhenLive = true)
            return
        }
        releaseSession()
        settle(paused = true, clearText = false)
    }

    private fun disconnectLink() {
        val handler = sender
        if (handler == null) {
            DongleKeeper.disconnect()
            return
        }
        handler.post {
            linkSession?.let { runCatching { it.stop() } }
            linkSession = null
            linkSessionLink = null
            linkSessionLayouts = null
            sessionStarted = false
            DongleKeeper.disconnect()
        }
    }

    private fun stopListening() {
        if (!listening) {
            settle(paused = false, clearText = true, onlyWhenLive = true)
            return
        }
        releaseSession()
        settle(paused = false, clearText = true)
    }

    private fun releaseSession() {
        listening = false
        VoiceMeter.reset()
        runCatching { record?.stop() }
        worker?.join(3_000)
        worker = null
        val session = linkSession
        if (session != null) {
            runCatching { session.stop() }
        }
        linkSession = null
        linkSessionLink = null
        linkSessionLayouts = null
        sessionStarted = false
        commandState = CommandState()
        senderThread?.quitSafely()
        senderThread = null
        sender = null
    }

    private fun settle(
        paused: Boolean,
        clearText: Boolean,
        onlyWhenLive: Boolean = false,
    ) {
        DictationBus.update {
            val live = it.phase == DictationBus.Phase.LISTENING || it.phase == DictationBus.Phase.STARTING
            when {
                onlyWhenLive && !live -> {
                    it
                }

                clearText -> {
                    sends.set(emptyList())
                    clearedByClose(it)
                }

                else -> {
                    it.copy(
                        phase = if (paused) DictationBus.Phase.PAUSED else DictationBus.Phase.IDLE,
                        message = "",
                        metrics = DictationBus.Metrics(),
                        startingProgress = null,
                        diarizing = false,
                        diarizeProgress = null,
                    )
                }
            }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun restartListening(carryTranscript: Boolean = false) {
        if (!listening) {
            startListening()
            return
        }
        val carry = RestartCarry.of(carryTranscript, DictationBus.state.text, DictationBus.state.words)
        listening = false
        runCatching { record?.stop() }
        val reader = worker
        worker = null
        reader?.join(3_000)
        if (reader?.isAlive == true) {
            logWarn("restart: the reader did not stop within 3 s")
            fail("could not restart dictation; try Listen again")
            return
        }
        val session = linkSession
        if (session != null) {
            runCatching { session.stop() }
        }
        linkSession = null
        linkSessionLink = null
        linkSessionLayouts = null
        sessionStarted = false
        commandState = CommandState()
        // The surviving text is re-seeded as the recognizer's committed text,
        // so the queues that would retype it are dropped; a fresh session drops
        // them anyway.
        latestSegment = ""
        finalizedSegments.clear()
        segmentGate.reset()
        senderThread?.quitSafely()
        senderThread = null
        sender = null
        startListening(carry)
    }

    private fun newSession() {
        if (listening) {
            closeSessionRecording()
        }
        SessionCursor.clear()
        resetTranscript()
        if (listening) {
            openSessionRecording()
        }
    }

    private fun closeSession(deleteId: String?) {
        if (deleteId != null && SessionCursor.current() != deleteId) return
        if (listening) {
            stopListening()
        } else {
            settle(paused = false, clearText = true)
        }
        SessionCursor.clear()
        if (deleteId != null && !sessionStore().delete(deleteId)) {
            logWarn("session: could not delete $deleteId")
        }
    }

    private fun resetTranscript() {
        clearEpoch.incrementAndGet()
        sends.set(emptyList())
        DictationBus.update {
            it.copy(
                phase = if (listening) it.phase else DictationBus.Phase.IDLE,
                text = "",
                words = emptyList(),
                sends = emptyList(),
                sessionSeconds = 0f,
                session = if (listening) SessionRef(null, null, System.currentTimeMillis()) else null,
            )
        }
        val handler = sender
        if (handler == null) {
            if (!listening) stopSelf()
            return
        }
        handler.post {
            latestSegment = ""
            finalizedSegments.clear()
            segmentGate.reset()
            commandState = CommandState()
            val current = ensureSession()
            if (current == null) {
                logWarn("new session: link is not ready")
            } else {
                runCatching { current.clear() }.onFailure { logWarn("new session: link reset failed", it) }
            }
        }
    }

    private fun forgetBond() {
        val handler = sender
        if (handler == null) {
            stopListening()
            return
        }
        handler.post {
            val current = DongleKeeper.current()
            if (current == null || !current.isLinked()) {
                logWarn("forget: link is not ready; the dongle's bond was not cleared")
            } else {
                runCatching { current.clearBond() }
                    .onSuccess { outcome ->
                        when (outcome) {
                            ClearBondOutcome.SENT -> logInfo("forget: asked the dongle to clear its bond")
                            ClearBondOutcome.OLD_FIRMWARE -> logWarn(getString(R.string.step_firmware_old))
                            ClearBondOutcome.NOT_LINKED -> logWarn("forget: link is not ready")
                        }
                    }.onFailure { logWarn("clearing the dongle bond failed", it) }
            }
            DongleKeeper.disconnect()
            Handler(Looper.getMainLooper()).post { stopListening() }
        }
    }

    private fun undoPhrase() {
        val handler = sender
        if (handler == null) {
            if (!listening) stopSelf()
            return
        }
        handler.post {
            val phrase = latestSegment
            if (phrase.isEmpty()) {
                logInfo("undo: no phrase to delete")
                return@post
            }
            val current = ensureSession()
            if (current != null) {
                val deleted = runCatching { current.deleteSegment() }
                if (deleted.isFailure) {
                    logWarn("undo failed", deleted.exceptionOrNull())
                    return@post
                }
            } else {
                logWarn("undo: no link; the host keeps its copy")
                linkSession = null
                linkSessionLink = null
                linkSessionLayouts = null
                sessionStarted = false
            }
            commandState = CommandState()
            latestSegment = ""
            finalizedSegments.clear()
            segmentGate.reset()
            undoEpoch.incrementAndGet()
            DictationBus.update {
                val text = it.text.removeSuffix(phrase)
                it.copy(text = text, words = WordTimeline.wordsForText(it.words, text))
            }
        }
    }

    private fun runSession(carry: RestartCarry) {
        var crashed = false
        try {
            val base = getExternalFilesDir(null) ?: filesDir
            val device = deviceBook(DevicePrefs(this).load()).active
            val layoutCatalog = LayoutCatalog.load(LayoutPrefs(this).load())
            val ids = device?.layoutIds?.takeIf { it.isNotEmpty() } ?: listOf(LayoutCatalog.DEFAULT_ID)
            val choices = ids.map { layoutCatalog.resolve(it, device?.os) }
            layouts = choices.map { it.layout }
            switchChord = device?.switchChord
            dongleIndex = choices.indexOfFirst { it.id == LayoutCatalog.DEFAULT_ID }
            val catalog = ModelCatalog.load(assets, LanguageCatalog.load(assets))
            ModelSelection.migrateLegacy(base, catalog)
            val modelPrefs = ModelPrefs(this)
            val derived = deviceLanguages(device, layoutCatalog)
            val active = resolveDictationModel(derived, modelPrefs.activeId(), catalog)
            val decoding = modelPrefs.decoding()
            val segmentCap = modelPrefs.segmentCap()
            val hotwords = device?.id?.let { hotwordPrefs.load(it) }.orEmpty()
            val dir = ModelSelection.modelDir(base, active.id)
            logInfo(
                "model ${active.id} (${active.mode.label}), decoding ${decoding.token}, " +
                    "hotwords ${hotwords.size}, layouts ${ids.joinToString(">")}",
            )
            val missing = ModelStore.absent(dir, active.files)
            if (missing.isNotEmpty()) {
                fail("Model files missing: ${missing.joinToString()}")
                return
            }
            val diarizationPlan = planDiarization(base)
            val expectedMs =
                startupTiming.expectedMs(active.id)
                    ?: defaultStartupMs(active.sizeMb)
            val poller = startStartupProgress(expectedMs)
            val built: Boolean
            val session: EngineSession
            try {
                if (active.isStreaming) {
                    val locale = derived.firstOrNull()?.tag
                    val key = WarmModels.StreamingKey(active.id, decoding, hotwords, segmentCap, locale)
                    streamingKey = key
                    val warm = WarmModels.takeStreaming(key)
                    warm?.reset()
                    built = warm == null
                    session =
                        warm
                            ?: streamingSession(
                                dir,
                                active,
                                decoding,
                                hotwords,
                                hotwordVocab(active, hotwords),
                                cap = segmentCap,
                                language = derived.firstOrNull(),
                                onLog = ::logSession,
                            )
                } else {
                    val key = WarmModels.OfflineKey(active.id, derived.firstOrNull()?.tag, segmentCap, decoding)
                    offlineKey = key
                    val warm = WarmModels.takeOffline(key)
                    warm?.reset()
                    built = warm == null
                    session =
                        warm
                            ?: OfflineEngineSession.build(
                                dir,
                                active,
                                derived.firstOrNull(),
                                segmentCap,
                                vadFile = vadFile(dir, active),
                                decoding = decoding,
                                onLog = ::logSession,
                                onWarn = ::logWarn,
                            )
                }
                logInfo(if (built) "engine built from disk" else "engine reused from memory")
                if (carry.transcript.isNotEmpty()) {
                    session.seed(carry.transcript, carry.words)
                }
                engine = session
                buildDiarization(diarizationPlan, segmentCap, base)
                openSessionRecording()
                if (session is OfflineEngineSession) {
                    session.begin(
                        spanAudio = SpanAudio(::sliceSessionAudio),
                        linkNow = { DongleKeeper.current()?.isLinked() == true },
                        onDecode = { seconds, elapsedMs ->
                            measuredModels.record(active.id, elapsedMs / 1000.0 / seconds, peakRssMb())
                        },
                        useRecording = { sessionWriter != null },
                        runSplitter = diarization?.let { pass -> { samples -> pass.split(samples) } },
                    )
                }
            } finally {
                poller.interrupt()
            }
            // A pause during Starting releases the mic before the load ended;
            // the session must not come up behind it. The finally still holds
            // the warm recognizer and closes the recording.
            if (!listening) {
                return
            }
            DictationBus.update {
                it.copy(phase = DictationBus.Phase.LISTENING, startingProgress = null)
            }
            if (built) {
                startupTiming.record(active.id, SystemClock.elapsedRealtime() - startedAtMs)
            }
            notifyText(getString(R.string.notification_listening))

            val audio =
                openRecorder() ?: run {
                    fail("Microphone unavailable")
                    return
                }
            record = audio
            audio.startRecording()
            logInfo("mic capture started")
            val metrics = SessionMetrics()
            var lastRssNanos = 0L
            val shorts = ShortArray(CHUNK_SAMPLES)
            while (listening) {
                val read = audio.read(shorts, 0, shorts.size)
                if (read <= 0) {
                    continue
                }
                publishLevel(shorts, read)
                val epoch = clearEpoch.get()
                if (epoch != appliedClearEpoch) {
                    appliedClearEpoch = epoch
                    session.reset()
                    latestSegment = ""
                    finalizedSegments.clear()
                    segmentGate.reset()
                    commandState = CommandState()
                    diarization?.reset()
                    diarization?.setLiveOrigin(session.sessionSeconds())
                    DictationBus.update { it.copy(text = "", words = emptyList()) }
                }
                val undo = undoEpoch.get()
                if (undo != appliedUndoEpoch) {
                    // The host already backspaced the segment; dropping the
                    // recognizer's partial makes the next utterance start at
                    // the boundary instead of retyping the deleted words.
                    appliedUndoEpoch = undo
                    session.discardSegment()
                    latestSegment = ""
                    finalizedSegments.clear()
                    segmentGate.reset()
                    commandState = CommandState()
                    diarization?.invalidate()
                }
                val chunk = FloatArray(read) { shorts[it] / 32768f }
                diarization?.append(chunk)
                appendToRecording(shorts, read)
                val feedStart = SystemClock.elapsedRealtimeNanos()
                val recognition = session.feed(chunk)
                val feedEnd = SystemClock.elapsedRealtimeNanos()
                metrics.record(read, feedStart, feedEnd, recognition.display)
                if (feedEnd - lastRssNanos >= RSS_INTERVAL_NANOS) {
                    lastRssNanos = feedEnd
                    metrics.observeRss(peakRssMb())
                }
                if (clearEpoch.get() == appliedClearEpoch) {
                    val published = publishRecognition(recognition)
                    if (recognition.endpoint) {
                        if (session.holdsPartial) {
                            if (recognition.segmentWords.isEmpty()) {
                                diarization?.drop()
                            } else {
                                // The rolling window carries the neighbours'
                                // context; the per-segment pass is the fallback
                                // when the window is off or too short.
                                val pass = diarization
                                if (pass == null || !pass.window(::applyWindowLabels)) {
                                    pass?.submit(published.segmentIndex, ::applyLabels)
                                }
                            }
                        } else {
                            // An offline window is labelled by the rolling
                            // window's absolute runs: its decode lands late,
                            // so the per-segment buffer no longer matches it.
                            diarization?.window(::applyWindowLabels)
                        }
                    }
                    val clock = session.sessionSeconds()
                    DictationBus.update {
                        it.copy(
                            text = published.display,
                            words = published.words,
                            sessionSeconds = clock,
                            metrics = metrics.snapshot(feedEnd),
                            backlogSeconds = session.pendingSeconds().toFloat(),
                        )
                    }
                    if (recognition.endpoint) {
                        saveSessionMeta()
                    }
                }
            }
            if (session is OfflineEngineSession) {
                drainBacklog(session)
            } else {
                if (session is TinyAsrSession && clearEpoch.get() == appliedClearEpoch && undoEpoch.get() == appliedUndoEpoch) {
                    val published = publishRecognition(session.flush())
                    DictationBus.update { it.copy(text = published.display, words = published.words) }
                }
                measuredModels.record(active.id, metrics.computeRtf(), peakRssMb())
            }
        } catch (t: Throwable) {
            crashed = true
            Log.e(TAG, "session failed", t)
            LogBus.log(LogLevel.ERROR, "session failed: ${t.message ?: t.javaClass.simpleName}")
            fail(t.message ?: "dictation failed")
        } finally {
            endSession(keep = !crashed)
        }
    }

    private fun hotwordVocab(
        entry: ModelEntry,
        hotwords: List<Hotword>,
    ): File? {
        if (hotwords.isEmpty()) return null
        val vocabulary = entry.hotwordVocabulary
        if (vocabulary == null) {
            logWarn("hotwords: ${entry.id} cannot use them; ignoring ${hotwords.size}")
            return null
        }
        val asset = vocabulary.asset ?: return null
        val file = HotwordVocab.ensure(this, asset)
        if (file == null) {
            logWarn("hotwords: the $asset vocabulary is unavailable; ignoring ${hotwords.size}")
        }
        return file
    }

    private fun drainBacklog(session: OfflineEngineSession) {
        session.finishInput()
        val deadline = SystemClock.elapsedRealtime() + DRAIN_TIMEOUT_MS
        while (SystemClock.elapsedRealtime() < deadline) {
            val recognition = session.feed(FloatArray(0))
            if (recognition.endpoint) {
                val published = publishRecognition(recognition)
                diarization?.window(::applyWindowLabels)
                DictationBus.update {
                    it.copy(
                        text = published.display,
                        words = published.words,
                        sessionSeconds = session.sessionSeconds(),
                        backlogSeconds = session.pendingSeconds().toFloat(),
                    )
                }
                saveSessionMeta()
            }
            if (!session.hasQueued() && !session.hasResult()) {
                return
            }
            Thread.sleep(DRAIN_POLL_MS)
        }
        val left = session.pendingSeconds()
        if (left > 0.0) {
            logInfo("offline: %.1fs left undecoded; it stays in the session recording".format(left))
        }
    }

    private fun vadFile(
        dir: File,
        entry: ModelEntry,
    ): File? = entry.files.firstOrNull { it.role == "vad" }?.let { File(dir, it.name) }

    private fun sliceSessionAudio(span: AudioSpan): FloatArray? {
        val writer = sessionWriter ?: return null
        writer.flush()
        return readPcm16Range(writer.audioFile, span.fromSample, span.toSample)
    }

    private fun endSession(keep: Boolean) {
        val session = engine
        engine = null
        val diarizer = diarization
        diarization = null
        closeSessionRecording()
        if (keep) {
            if (session is OfflineEngineSession) {
                offlineKey?.let { WarmModels.holdOffline(it, session) }
            } else {
                streamingKey?.let { key -> session?.let { WarmModels.holdStreaming(key, it) } }
            }
            diarizationKey?.let { key ->
                diarizer?.let {
                    it.invalidate()
                    WarmModels.holdDiarization(key, it)
                }
            }
        } else {
            session?.release()
            diarizer?.close()
        }
        streamingKey = null
        offlineKey = null
        diarizationKey = null
        val audio = record
        record = null
        runCatching { audio?.stop() }
        runCatching { audio?.release() }
        if (keep && (session != null || diarizer != null)) {
            logInfo("model kept in memory for the next Listen")
        }
        DictationBus.update { it.copy(modelHeld = WarmModels.held(), diarizing = false, diarizeProgress = null) }
    }

    private fun openSessionRecording() {
        if (sessionWriter != null) return
        val keep =
            runCatching { SessionPrefs(this).keepRecordings() }
                .getOrDefault(DEFAULT_KEEP_RECORDINGS)
        if (!keep) {
            logInfo("session: recording is off")
            return
        }
        val store = sessionStore()
        val resume = SessionCursor.current()
        val opened = resume?.let { store.open(it) }
        if (resume != null && opened == null) {
            logWarn("session: $resume is gone; starting a new recording")
            SessionCursor.clear()
        }
        val writer = opened ?: store.create()
        if (writer == null) {
            logWarn("session: cannot open a recording; dictation continues")
            return
        }
        sessionStore = store
        sessionWriter = writer
        SessionCursor.open(writer.meta.id)
        DictationBus.update {
            it.copy(session = SessionRef(writer.meta.id, writer.meta.name, writer.meta.startedMillis))
        }
        logInfo(if (opened != null) "session: continuing ${writer.meta.id}" else "session: recording to ${writer.meta.id}")
    }

    private fun sessionStore(): SessionStore = SessionStore(File(filesDir, SessionStore.DIR))

    private fun appendToRecording(
        shorts: ShortArray,
        count: Int,
    ) {
        val writer = sessionWriter ?: return
        if (!writer.append(shorts, count)) {
            writer.close()
            sessionWriter = null
            logWarn("session: recording stopped; the file could not be written")
        }
    }

    private fun closeSessionRecording() {
        val writer = sessionWriter
        sessionWriter = null
        sessionStore = null
        writer?.let {
            val state = DictationBus.state
            it.record(state.text, state.words, sessionSettings(), sends.get())
            it.close()
            logInfo("session: recorded %.1fs to ${it.meta.id}".format(it.seconds()))
        }
    }

    private fun saveSessionMeta(words: List<RecognizedWord>? = null) {
        val writer = sessionWriter ?: return
        val state = DictationBus.state
        writer.record(state.text, words ?: state.words, sessionSettings(), sends.get())
    }

    private fun sessionSettings(): SessionSettings {
        val models = ModelPrefs(this)
        val diarization = DiarizationPrefs(this)
        return SessionSettings(
            model = models.activeId(),
            engine = diarizationKey?.modelId,
            cap = diarizationKey?.cap ?: diarization.cap(),
            format = diarization.format().token,
        )
    }

    private fun openSession(id: String?) {
        if (id == null) {
            return
        }
        if (listening) {
            logWarn("session: stop listening before opening $id")
            return
        }
        val meta = sessionStore().meta(id)
        if (meta == null) {
            logWarn("session: cannot open $id")
            return
        }
        SessionCursor.open(id)
        sends.set(meta.sends)
        val clock = meta.words.maxOfOrNull { it.endSeconds } ?: meta.sends.lastOrNull()?.at ?: 0f
        DictationBus.update {
            it.copy(
                text = meta.text,
                words = meta.words,
                sends = meta.sends,
                sessionSeconds = clock,
                session = SessionRef(meta.id, meta.name, meta.startedMillis),
            )
        }
        logInfo("session: opened $id (%.1fs, %d words)".format(meta.seconds, meta.words.size))
    }

    private fun publishLevel(
        shorts: ShortArray,
        read: Int,
    ) {
        val blocks = LEVEL_BLOCKS
        val per = read / blocks
        if (per <= 0) {
            VoiceMeter.publish(VoiceMeter.normalize(shorts, 0, read))
            return
        }
        for (block in 0 until blocks) {
            VoiceMeter.publish(VoiceMeter.normalize(shorts, block * per, per))
        }
    }

    private fun openRecorder(): AudioRecord? {
        val minBuffer =
            AudioRecord.getMinBufferSize(
                SherpaSession.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
        val buffer = max(minBuffer, CHUNK_SAMPLES * 2 * 4)
        for (source in intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
        )) {
            val audio =
                AudioRecord(
                    source,
                    SherpaSession.SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    buffer,
                )
            if (audio.state == AudioRecord.STATE_INITIALIZED) {
                return audio
            }
            audio.release()
        }
        return null
    }

    private fun publishRecognition(recognition: Recognition): Published {
        val tick = commandState.tick(commandPrefs.load(), recognition.segment)
        commandState = tick.state
        segmentGate.observe(tick.segment, DongleKeeper.current()?.isLinked() == true)
        latestSegment = tick.segment
        if (recognition.endpoint) {
            if (tick.segment.isNotEmpty()) {
                val eligible = recognition.eligible ?: segmentGate.close()
                finalizedSegments.add(Finalized(tick.segment, eligible))
            } else if (recognition.eligible == null) {
                segmentGate.close()
            }
            // An offline engine's last window is the last typed phrase, so
            // Undo can still delete it; a streaming engine clears the partial
            // because the window's text is already committed here.
            latestSegment = if (engine?.holdsPartial == false) tick.segment else ""
            commandState = CommandState()
        }
        scheduleSend()
        tick.match?.let { scheduleCommand(it.command) }
        val display = replaceTail(recognition.display, recognition.segment, tick.segment)
        return Published(
            display,
            WordTimeline.wordsForText(recognition.words, display),
            recognition.segmentIndex,
        )
    }

    private class Published(
        val display: String,
        val words: List<RecognizedWord>,
        val segmentIndex: Long,
    )

    private fun applyLabels(
        index: Long,
        runs: List<SpeakerRun>,
    ) {
        if (!listening) {
            return
        }
        val words = engine?.labelSegment(index, runs)
        if (words == null) {
            logInfo("diarization: dropped; the segment is no longer in the transcript")
            return
        }
        val display = DictationBus.state.text
        DictationBus.update { it.copy(words = WordTimeline.wordsForText(words, display)) }
    }

    private fun applyLive(run: SpeakerRun) {
        if (!listening) {
            return
        }
        val words = engine?.labelLive(run) ?: return
        val display = DictationBus.state.text
        DictationBus.update { it.copy(words = WordTimeline.wordsForText(words, display)) }
    }

    private fun reDiarize(bundleId: String?) {
        val pass = diarization
        val writer = sessionWriter
        val store = sessionStore
        if (!listening || pass == null || writer == null || store == null || writer.seconds() <= 0f) {
            logWarn("diarization: re-diarize ignored; no recorded session or engine")
            return
        }
        val base = getExternalFilesDir(null) ?: filesDir
        val bundles =
            runCatching { ModelCatalog.loadDiarizations(assets) }
                .onFailure { logWarn("diarization: cannot read the catalog", it) }
                .getOrNull()
                .orEmpty()
        val bundle =
            bundles.firstOrNull { it.id == bundleId }
                ?: resolveDiarization(bundles, DiarizationPrefs(this).bundleId())
                ?: run {
                    logWarn("diarization: re-diarize has no engine")
                    return
                }
        val dir = ModelSelection.modelDir(base, bundle.id)
        val missing = ModelStore.absent(dir, bundle.files)
        if (missing.isNotEmpty()) {
            logWarn("diarization: ${bundle.id} is missing ${missing.joinToString()}; cannot re-diarize")
            return
        }
        writer.flush()
        val samples = writer.meta.samples
        val seconds = samples.toDouble() / SherpaSession.SAMPLE_RATE
        val available = availableMemoryMb()
        val heap = heapClassMb()
        val cap = DiarizationPrefs(this).cap()
        val whole = wholeSessionFitsRam(samples, bundle.memoryMb, available, heap)
        logInfo(
            "diarization: re-diarizing %.1fs with ${bundle.id} (%s, %d MB free, %d MB heap)"
                .format(seconds, if (whole) "one pass" else "windows", available, heap),
        )
        DictationBus.update { it.copy(diarizing = true, diarizeProgress = if (whole) null else 0f) }
        if (whole) {
            pass.session(
                dir,
                bundle,
                cap,
                { store.readAudio(writer.meta.id) },
                { runs -> applySessionLabels(0f, runs) },
                ::finishDiarizing,
            )
            return
        }
        val windows = store.windows(writer.meta.id, reDiarizeWindowSamples())
        if (windows == null) {
            logWarn("diarization: cannot read the session recording")
            finishDiarizing()
            return
        }
        pass.sessionWindows(
            dir,
            bundle,
            cap,
            windows,
            samples,
            { runs -> applySessionLabels(0f, runs) },
            { progress -> DictationBus.update { it.copy(diarizeProgress = progress) } },
            ::finishDiarizing,
        )
    }

    private fun availableMemoryMb(): Long {
        val manager = getSystemService(ActivityManager::class.java) ?: return 0
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        return info.availMem / (1024L * 1024L)
    }

    private fun heapClassMb(): Long = Runtime.getRuntime().maxMemory() / (1024L * 1024L)

    private fun reDiarizeWindowSamples(): Int = (DiarizationPass.SESSION_WINDOW_SECONDS * SherpaSession.SAMPLE_RATE).toInt()

    private fun finishDiarizing() {
        DictationBus.update { it.copy(diarizing = false, diarizeProgress = null) }
    }

    private fun transcribeStoredSession(
        sessionId: String?,
        modelId: String?,
    ) {
        if (sessionId == null || modelId == null) {
            logWarn("transcribe: missing session or model")
            return
        }
        if (listening || transcribeThread != null) {
            logWarn("transcribe: refused; dictation or another batch is running")
            return
        }
        val entry =
            runCatching { ModelCatalog.load(assets, LanguageCatalog.load(assets)) }
                .onFailure { logWarn("transcribe: cannot read the catalog", it) }
                .getOrNull()
                ?.firstOrNull { it.id == modelId && !it.isStreaming }
                ?: run {
                    logWarn("transcribe: $modelId is not an offline catalog entry")
                    return
                }
        val base = getExternalFilesDir(null) ?: filesDir
        val dir = ModelSelection.modelDir(base, entry.id)
        val missing = ModelStore.absent(dir, entry.files)
        if (missing.isNotEmpty()) {
            logWarn("transcribe: ${entry.id} is missing ${missing.joinToString()}")
            return
        }
        val store = sessionStore()
        val meta = store.meta(sessionId)
        if (meta == null || meta.samples <= 0L) {
            logWarn("transcribe: no stored session $sessionId")
            return
        }
        val cap = ModelPrefs(this).segmentCap()
        val windows = store.windows(sessionId, CHUNK_SAMPLES)
        if (windows == null) {
            logWarn("transcribe: cannot read the session recording")
            return
        }
        logInfo("transcribe: %.1fs with ${entry.id} (cap ${cap.token})".format(meta.seconds))
        transcribeCancelled = false
        DictationBus.update {
            it.copy(
                transcribing = true,
                transcribeProgress = 0f,
                transcribeSession = sessionId,
                transcribeModel = entry.id,
                transcribeText = "",
            )
        }
        runCatching { startTranscribeForeground(getString(R.string.notification_transcribing)) }
            .onFailure { logWarn("transcribe: foreground refused", it) }
        val device = deviceBook(DevicePrefs(this).load()).active
        val derived = deviceLanguages(device, LayoutCatalog.load(LayoutPrefs(this).load()))
        val thread =
            Thread({
                var engine: OfflineEngineSession? = null
                try {
                    val vadFile = entry.files.firstOrNull { it.role == "vad" }?.let { File(dir, it.name) }
                    engine =
                        OfflineEngineSession.build(
                            dir,
                            entry,
                            derived.firstOrNull(),
                            cap,
                            vadFile,
                            decoding = ModelPrefs(this).decoding(),
                            onLog = ::logInfo,
                            onWarn = ::logWarn,
                        )
                    engine.begin(
                        spanAudio = SpanAudio { null },
                        linkNow = { true },
                        onDecode = { audioSeconds, elapsedMs ->
                            logInfo(
                                "transcribe: %.2fs in %dms (RTF %.2f)".format(
                                    audioSeconds,
                                    elapsedMs,
                                    if (audioSeconds > 0) elapsedMs / 1000.0 / audioSeconds else 0.0,
                                ),
                            )
                        },
                        useRecording = { false },
                    )
                    val transcriber =
                        BatchTranscriber(
                            engine,
                            totalSamples = meta.samples,
                            cancelled = { transcribeCancelled },
                            onProgress = { progress -> DictationBus.update { it.copy(transcribeProgress = progress) } },
                            pause = { Thread.sleep(BATCH_POLL_MS) },
                        )
                    val result = transcriber.run(windows)
                    when {
                        result.completed -> logInfo("transcribe: done, %d character(s)".format(result.text.length))
                        transcribeCancelled -> logInfo("transcribe: cancelled; partial text dropped")
                        else -> logWarn("transcribe: stopped at a failed window", null)
                    }
                    DictationBus.update {
                        it.copy(
                            transcribing = false,
                            transcribeProgress = if (result.completed) 1f else 0f,
                            transcribeText = if (transcribeCancelled) "" else result.text,
                        )
                    }
                } catch (t: Throwable) {
                    logWarn("transcribe: failed", t)
                    DictationBus.update { it.copy(transcribing = false, transcribeProgress = 0f) }
                } finally {
                    runCatching { engine?.release() }
                    stopForeground(Service.STOP_FOREGROUND_REMOVE)
                    transcribeThread = null
                }
            }, "blustroke-transcribe")
        transcribeThread = thread
        thread.start()
    }

    private fun cancelTranscribe() {
        if (!DictationBus.state.transcribing && transcribeThread == null) {
            return
        }
        transcribeCancelled = true
        logInfo("transcribe: cancel requested")
    }

    private fun startTranscribeForeground(text: String) {
        val open =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val cancel =
            PendingIntent.getService(
                this,
                2,
                Intent(this, DictationService::class.java).setAction(ACTION_TRANSCRIBE_CANCEL),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val cancelAction =
            Notification.Action
                .Builder(
                    Icon.createWithResource(this, R.drawable.ic_mic),
                    getString(R.string.action_cancel),
                    cancel,
                ).build()
        val notification =
            Notification
                .Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_mic)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .addAction(cancelAction)
                .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun applyWindowLabels(
        offset: Float,
        runs: List<SpeakerRun>,
    ) {
        relabelAll(offset, runs, "window")
    }

    private fun applySessionLabels(
        offset: Float,
        runs: List<SpeakerRun>,
    ) {
        relabelAll(offset, runs, "session")
    }

    private fun relabelAll(
        offset: Float,
        runs: List<SpeakerRun>,
        what: String,
    ) {
        if (!listening) {
            return
        }
        val shifted = if (offset == 0f) runs else runs.map { it.shifted(offset) }
        val words = engine?.relabelSession(shifted)
        if (words == null) {
            logInfo("diarization: $what pass dropped; the transcript is empty")
            return
        }
        val display = DictationBus.state.text
        val trimmed = WordTimeline.wordsForText(words, display)
        DictationBus.update { it.copy(words = trimmed) }
        // The bus update lands on the main thread, so the words just computed
        // are saved directly instead of re-reading the state that is still
        // the old one here.
        saveSessionMeta(trimmed)
        logInfo("diarization: $what labels applied")
    }

    private fun planDiarization(base: File): Pair<DiarizationBundle, File>? {
        val prefs = DiarizationPrefs(this)
        if (!prefs.enabled()) {
            return null
        }
        val bundles =
            runCatching { ModelCatalog.loadDiarizations(assets) }
                .onFailure { logWarn("diarization: cannot read the catalog", it) }
                .getOrNull() ?: return null
        val bundle = resolveDiarization(bundles, prefs.bundleId()) ?: return null
        val dir = ModelSelection.modelDir(base, bundle.id)
        val missing = ModelStore.absent(dir, bundle.files)
        if (missing.isNotEmpty()) {
            logWarn("diarization: ${bundle.id} is missing ${missing.joinToString()}; continuing without")
            return null
        }
        return bundle to dir
    }

    private fun buildDiarization(
        plan: Pair<DiarizationBundle, File>?,
        segmentCap: SegmentCap,
        base: File,
    ) {
        diarizationKey = null
        val (bundle, dir) = plan ?: return
        val prefs = DiarizationPrefs(this)
        val key = WarmModels.DiarizationKey(bundle.id, prefs.cap(), prefs.liveColors(), segmentCap, prefs.separateOverlap())
        diarizationKey = key
        diarization =
            WarmModels.takeDiarization(key)
                ?: DiarizationPass.build(
                    dir,
                    bundle,
                    key.cap,
                    SystemClock::elapsedRealtime,
                    ::logSession,
                    ::warnSession,
                    key.live,
                    segmentCap,
                    planSeparator(base),
                )
        diarization?.setLiveSink(::applyLive)
        diarization?.reset()
        diarization?.setLiveOrigin(engine?.sessionSeconds() ?: 0f)
        diarization?.let {
            logInfo(
                "diarization: ${bundle.id} enabled, cap ${key.cap}${if (key.live) ", live" else ""}" +
                    if (key.separate) ", separate overlaps" else "",
            )
        }
    }

    private fun planSeparator(base: File): Separator? {
        val prefs = DiarizationPrefs(this)
        if (!prefs.separateOverlap()) {
            return null
        }
        if (!NativeSeparator.available) {
            logWarn("diarization: this build carries no separator runtime; overlaps stay as they are")
            return null
        }
        val entry =
            runCatching { ModelCatalog.loadSeparators(assets).firstOrNull() }
                .onFailure { logWarn("diarization: cannot read the separator catalog", it) }
                .getOrNull() ?: return null
        val dir = ModelSelection.modelDir(base, entry.id)
        val missing = ModelStore.absent(dir, entry.files)
        if (missing.isNotEmpty()) {
            logWarn("diarization: separator ${entry.id} is missing ${missing.joinToString()}; overlaps stay as they are")
            return null
        }
        return NativeSeparator
            .build(File(dir, entry.file.name).absolutePath)
            ?.also { logInfo("diarization: separator ${entry.id} on") }
            ?: run {
                logWarn("diarization: separator ${entry.id} failed to load; overlaps stay as they are")
                null
            }
    }

    private fun unloadWarmModels() {
        if (listening) {
            logWarn("unload ignored: a session is live")
            return
        }
        Thread {
            if (WarmModels.clear()) {
                Log.i(TAG, "model unloaded from memory")
                LogBus.log(LogLevel.INFO, "model unloaded from memory")
                DictationBus.update { it.copy(modelHeld = false) }
            }
        }.start()
        stopSelf()
    }

    private fun startStartupProgress(expectedMs: Long): Thread {
        val origin = startedAtMs
        val thread =
            Thread({
                while (listening && !Thread.currentThread().isInterrupted) {
                    val elapsed = SystemClock.elapsedRealtime() - origin
                    DictationBus.update {
                        it.copy(startingProgress = startupFill(elapsed, expectedMs))
                    }
                    try {
                        Thread.sleep(STARTUP_PROGRESS_INTERVAL_MS)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                    }
                }
            }, "blustroke-starting")
        thread.start()
        return thread
    }

    private fun scheduleCommand(command: Command) {
        val handler =
            sender ?: run {
                logWarn("command ${command.id} dropped: sender thread is not up")
                return
            }
        handler.post {
            drain()
            play(command)
        }
    }

    private fun sendCommand(intent: Intent) {
        val id = intent.getStringExtra(EXTRA_COMMAND_ID) ?: return
        val command = commandPrefs.load().commands.firstOrNull { it.id == id && it.enabled }
        if (command == null) {
            logWarn("command $id dropped: no such enabled command")
            return
        }
        val handler =
            sender ?: run {
                logWarn("command $id dropped: sender thread is not up")
                return
            }
        handler.post { play(command) }
    }

    private fun play(command: Command) {
        val session =
            ensureSession() ?: run {
                logWarn("command ${command.id} dropped: link is not ready")
                recordSend(command.trigger, commandOutcome(reached = false, sent = 0))
                return
            }
        val steps = planSteps(command, registryPrefs.load())
        logInfo("command ${command.id}: playing ${steps.size} step(s)")
        val sent =
            playSteps(
                session = session,
                steps = steps,
                onError = { message, t -> logWarn("command ${command.id}: $message", t) },
                active = { listening },
            )
        recordSend(command.trigger, commandOutcome(reached = true, sent = sent))
    }

    private fun recordSend(
        label: String,
        outcome: SendOutcome,
    ) {
        val clock = engine?.sessionSeconds() ?: DictationBus.state.sessionSeconds
        val next = SendTimeline.append(sends.get(), clock, label, outcome)
        sends.set(next)
        DictationBus.update { it.copy(sends = next, sessionSeconds = clock) }
        saveSessionMeta()
    }

    private fun recordRefusedSend(intent: Intent) {
        val label = intent.getStringExtra(EXTRA_SEND_LABEL) ?: return
        val handler = sender
        if (handler == null) {
            recordSend(label, SendOutcome.NO_LINK)
        } else {
            handler.post { recordSend(label, SendOutcome.NO_LINK) }
        }
    }

    private fun scheduleSend() {
        if (!sendPending.compareAndSet(false, true)) {
            return
        }
        val handler = sender
        if (handler == null || !handler.post { drain() }) {
            sendPending.set(false)
        }
    }

    private fun drain() {
        sendPending.set(false)
        finalizedSegments.removeAll { !it.eligible }
        runCatching {
            val session = ensureSession() ?: return
            while (true) {
                val entry = finalizedSegments.poll() ?: break
                session.update(entry.text)
                session.commit()
            }
            if (engine?.holdsPartial != false && segmentGate.eligible()) session.update(latestSegment)
        }.onFailure { logWarn("segment send failed", it) }
    }

    private fun sendChord(intent: Intent) {
        val bits = intent.getIntExtra(EXTRA_MODS, 0)
        val scancode = intent.getIntExtra(EXTRA_SCANCODE, -1)
        val label = intent.getStringExtra(EXTRA_SEND_LABEL) ?: "chord"
        val mods = Mods.fromBits(bits)
        if (!registryPrefs.load().containsUsage(scancode)) {
            logWarn("chord refused: mods=$bits scancode=$scancode")
            return
        }
        val handler =
            sender ?: run {
                logWarn("chord dropped: sender thread is not up")
                return
            }
        handler.post {
            val session = ensureSession()
            if (session == null) {
                logWarn("chord dropped: link is not ready")
                recordSend(label, SendOutcome.NO_LINK)
                return@post
            }
            runCatching { session.sendChord(mods, scancode) }
                .onSuccess { accepted -> recordSend(label, if (accepted) SendOutcome.SENT else SendOutcome.FAILED) }
                .onFailure {
                    logWarn("chord send failed", it)
                    recordSend(label, SendOutcome.FAILED)
                }
        }
    }

    private fun ensureSession(): LinkSession? {
        val current = DongleKeeper.current() ?: return null
        if (!current.isLinked()) {
            return null
        }
        var session = linkSession
        if (session != null && (linkSessionLink !== current || linkSessionLayouts !== layouts)) {
            runCatching { session.stop() }
            session = null
            linkSession = null
            sessionStarted = false
            linkSessionLink = null
            linkSessionLayouts = null
        }
        if (session == null) {
            session =
                LinkSession(
                    current,
                    { registryPrefs.load().containsUsage(it) },
                    { message -> logError(message) },
                    layouts,
                    switchChord,
                    { current.protocolVersion },
                    dongleIndex,
                )
            linkSession = session
            linkSessionLink = current
            linkSessionLayouts = layouts
        }
        if (!sessionStarted) {
            val started = runCatching { session.start() }
            if (started.isFailure) {
                logWarn("session start failed", started.exceptionOrNull())
                return null
            }
            sessionStarted = true
        }
        return session
    }

    private fun createChannel() {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val channel =
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_dictation),
                NotificationManager.IMPORTANCE_LOW,
            )
        manager.createNotificationChannel(channel)
    }

    private fun startForegroundCompat(text: String) {
        val notification = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun notifyText(text: String) {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val open =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val pause =
            PendingIntent.getService(
                this,
                1,
                Intent(this, DictationService::class.java).setAction(ACTION_PAUSE),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val pauseAction =
            Notification.Action
                .Builder(
                    Icon.createWithResource(this, R.drawable.ic_mic),
                    getString(R.string.pause),
                    pause,
                ).build()
        return Notification
            .Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(pauseAction)
            .build()
    }

    private fun fail(message: String) {
        logError(message)
        listening = false
        VoiceMeter.reset()
        DictationBus.update {
            it.copy(phase = DictationBus.Phase.ERROR, message = message, startingProgress = null)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // --- logging ----------------------------------------------------------

    /** Mirrors one line to logcat and the in-app [LogBus]; never any text. */
    private fun logInfo(message: String) {
        Log.i(TAG, message)
        LogBus.log(LogLevel.INFO, message)
    }

    private fun logWarn(
        message: String,
        t: Throwable? = null,
    ) {
        if (t != null) Log.w(TAG, message, t) else Log.w(TAG, message)
        LogBus.log(LogLevel.WARN, message)
    }

    private fun logError(message: String) {
        Log.e(TAG, message)
        LogBus.log(LogLevel.ERROR, message)
    }
}

private fun logSession(message: String) {
    Log.i(DictationService.TAG, message)
    LogBus.log(LogLevel.INFO, message)
}

private fun warnSession(
    message: String,
    t: Throwable?,
) {
    if (t != null) Log.w(DictationService.TAG, message, t) else Log.w(DictationService.TAG, message)
    LogBus.log(LogLevel.WARN, message)
}
