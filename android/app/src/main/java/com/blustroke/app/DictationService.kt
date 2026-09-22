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
import com.blustroke.app.ui.keys.KeyRegistryPrefs
import com.blustroke.proto.Layout
import com.blustroke.proto.Mods
import com.blustroke.proto.SwitchChord
import com.blustroke.proto.UsEnglish
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max

/**
 * Owns the microphone, the recognizer and the BLE link while dictating.
 *
 * Starting posts a persistent notification and loads the recognizer on a
 * worker thread behind a "starting" state. Recognized text is coalesced and
 * sent to the dongle as the current segment on a dedicated sender thread (so a
 * blocking write never stalls audio capture); a recognizer endpoint types the
 * closed segment and then resets the dongle's shadow, so a long dictation types
 * forward instead of replacing earlier text. Listen toggled off releases the
 * microphone and recognizer, releases every dongle key and drops the
 * notification.
 *
 * When the global second pass names a 2-pass model, the endpoint's audio is
 * also decoded by [SecondPass], and the result replaces the already-typed
 * draft through the dongle's snapshot diff (see [applyRevision]). The typing
 * session keeps the draft held open for that
 * rewrite; if the next utterance's first words arrive first, the hold is
 * committed and the pass is dropped, so a late rewrite can never retype across
 * segments.
 */
class DictationService : Service() {
    companion object {
        const val TAG = "BlustrokeService"

        const val ACTION_START = "com.blustroke.app.action.START"
        const val ACTION_STOP = "com.blustroke.app.action.STOP"

        /**
         * Rebuilds a live session in place: the worker and the recognizer are
         * replaced so a device switch reloads the model and the host layout,
         * while the dongle link is kept unless [EXTRA_FRESH_LINK] asks for a
         * reconnect. [EXTRA_CARRY] continues the on-screen transcript across a
         * recognizer-only rebuild (a decoding change) without touching the
         * link, where a device or model switch starts a fresh one. One intent,
         * so no stop/start race.
         */
        const val ACTION_RESTART = "com.blustroke.app.action.RESTART"
        const val EXTRA_FRESH_LINK = "fresh_link"
        const val EXTRA_CARRY = "carry_transcript"

        /** Sends one registry chord through the live link, instead of typing. */
        const val ACTION_SEND_KEY = "com.blustroke.app.action.SEND_KEY"
        const val EXTRA_MODS = "mods"
        const val EXTRA_SCANCODE = "scancode"

        /** Plays one configured command's steps through the live link, no text. */
        const val ACTION_SEND_COMMAND = "com.blustroke.app.action.SEND_COMMAND"
        const val EXTRA_COMMAND_ID = "command_id"

        /** Starts a fresh session; a live one is finished and saved first. */
        const val ACTION_NEW_SESSION = "com.blustroke.app.action.NEW_SESSION"

        /** Clears the dongle's stored bond through the live link, then stops. */
        const val ACTION_FORGET = "com.blustroke.app.action.FORGET"

        /** Deletes the current phrase on the host, leaving earlier segments alone. */
        const val ACTION_UNDO = "com.blustroke.app.action.UNDO"

        /** Releases the recognizers held warm, freeing their RAM, without listening. */
        const val ACTION_UNLOAD = "com.blustroke.app.action.UNLOAD"

        /**
         * Re-diarizes the live session's kept audio with the engine named by
         * [EXTRA_BUNDLE_ID]; the whole transcript is relabelled from the
         * chosen engine's session-global clustering.
         */
        const val ACTION_REDIARIZE = "com.blustroke.app.action.REDIARIZE"
        const val EXTRA_BUNDLE_ID = "bundle_id"

        /**
         * Restores a stored session's transcript and words onto the bus,
         * without listening; the session screen opens one and then Listen
         * continues it.
         */
        const val ACTION_OPEN_SESSION = "com.blustroke.app.action.OPEN_SESSION"
        const val EXTRA_SESSION_ID = "session_id"

        private const val CHANNEL_ID = "dictation"
        private const val NOTIFICATION_ID = 1
        private const val CHUNK_SAMPLES = SherpaSession.SAMPLE_RATE / 10

        /** How often to sample peak RSS; a file read per chunk would be waste. */
        private const val RSS_INTERVAL_NANOS = 1_000_000_000L

        /** How often the startup estimator republishes; four samples a second. */
        private const val STARTUP_PROGRESS_INTERVAL_MS = 250L
    }

    private var worker: Thread? = null
    private var senderThread: HandlerThread? = null
    private var sender: Handler? = null

    /**
     * Bumped on every session start and stop. A dongle connect that outlives
     * its session is stamped with the epoch it began under, so its result can
     * never publish a link state for the session that replaced it.
     */
    private val sessionEpoch = AtomicInteger(0)

    /** The registry the send path checks; read fresh so an edit is never stale. */
    private val registryPrefs by lazy { KeyRegistryPrefs(this) }

    /** The user's text commands; read fresh so an edit is never stale. */
    private val commandPrefs by lazy { CommandPrefs(this) }

    /** Every device's hotword list; the active device's biases its session. */
    private val hotwordPrefs by lazy { HotwordPrefs(this) }

    /** The learned per-model startup durations the Listen fill runs against. */
    private val startupTiming by lazy { StartupTiming(this) }

    /** When the current start entered Starting; the fill's origin. */
    @Volatile
    private var startedAtMs: Long = 0L

    @Volatile
    private var link: DongleLink? = null

    @Volatile
    private var linkSession: LinkSession? = null

    /**
     * The layout [linkSession] was built with. A session created before the
     * device was read (the link can report Linked while the worker is still
     * resolving it) would otherwise keep the previous layout for the whole run.
     */
    @Volatile
    private var linkSessionLayouts: List<Layout>? = null

    @Volatile
    private var sherpa: SherpaSession? = null

    /** The device's offline re-recognizer, or null when the mode is off. */
    private var secondPass: SecondPass? = null

    /** The segment diarizer, or null when the mode is off or unavailable. */
    private var diarization: DiarizationPass? = null

    /** The sessions directory, or null while recording is off. */
    private var sessionStore: SessionStore? = null

    /** The session being written, open from Listen to Stop. */
    private var sessionWriter: SessionWriter? = null

    /** The key [sherpa] was built or taken under; the warm hold's identity. */
    private var streamingKey: WarmModels.StreamingKey? = null

    /** The key [secondPass] was built or taken under. */
    private var secondPassKey: WarmModels.SecondPassKey? = null

    /** The key [diarization] was built or taken under. */
    private var diarizationKey: WarmModels.DiarizationKey? = null

    /** The ordered host layouts the session plans strokes across; one per session. */
    @Volatile
    private var layouts: List<Layout> = listOf(UsEnglish)

    /** The device's switch hotkey, or null when it configured none. */
    @Volatile
    private var switchChord: SwitchChord? = null

    /** The index into [layouts] whose table the dongle ships, or -1 for none. */
    @Volatile
    private var dongleIndex: Int = 0

    @Volatile
    private var record: AudioRecord? = null

    @Volatile
    private var listening = false

    /** The in-progress segment, updated by the recognizer and typed on send. */
    @Volatile
    private var latestSegment = ""

    /**
     * One closed segment waiting to be typed: its text and whether the link
     * should keep the typed draft open for a second-pass rewrite.
     */
    private class Finalized(
        val text: String,
        val hold: Boolean,
    )

    /** Segments the recognizer already closed, waiting to be typed and reset. */
    private val finalizedSegments = ConcurrentLinkedQueue<Finalized>()

    /**
     * Whether a text command fired in the current segment. A second pass would
     * type the spoken trigger again, so a segment with a command is not
     * re-recognized.
     */
    private var commandFired = false

    private var sessionStarted = false
    private val sendPending = AtomicBoolean(false)

    /** Bumped by Clear; the worker resets the recognizer when it sees a new value. */
    private val clearEpoch = AtomicInteger(0)

    /** The last clear epoch the worker has applied; worker thread only. */
    private var appliedClearEpoch = 0

    /** Bumped by Undo; the worker discards the segment when it sees a new value. */
    private val undoEpoch = AtomicInteger(0)

    /** The last undo epoch the worker has applied; worker thread only. */
    private var appliedUndoEpoch = 0

    /**
     * The fire-once latch for the current segment. Re-armed at an endpoint, a
     * Clear or a new session; read and written on the worker thread, with the
     * resets from the sender/main threads landing on the same fresh value.
     */
    @Volatile
    private var commandState = CommandState()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopListening()
            }

            ACTION_RESTART -> {
                restartListening(
                    intent.getBooleanExtra(EXTRA_FRESH_LINK, false),
                    intent.getBooleanExtra(EXTRA_CARRY, false),
                )
            }

            ACTION_NEW_SESSION -> {
                newSession()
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

            ACTION_SEND_COMMAND -> {
                sendCommand(intent)
            }

            ACTION_UNLOAD -> {
                unloadWarmModels()
            }

            ACTION_REDIARIZE -> {
                reDiarize(intent.getStringExtra(EXTRA_BUNDLE_ID))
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
        stopListening()
        super.onDestroy()
    }

    // --- lifecycle --------------------------------------------------------

    /**
     * Starts the session. [carry] continues the transcript on screen when a
     * link-only restart rebuilt the session; the default starts a fresh one.
     */
    private fun startListening(carry: RestartCarry = RestartCarry.FRESH) {
        if (listening) {
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            DictationBus.update {
                it.copy(phase = DictationBus.Phase.ERROR, message = "Microphone permission is required")
            }
            stopSelf()
            return
        }
        listening = true
        commandState = CommandState()
        startedAtMs = SystemClock.elapsedRealtime()
        startForegroundCompat(getString(R.string.notification_starting))
        val base = resumeCarry(carry)
        DictationBus.update {
            it.copy(
                phase = DictationBus.Phase.STARTING,
                text = base.transcript,
                words = base.words,
                message = "",
                metrics = DictationBus.Metrics(),
                startingProgress = STARTUP_FILL_FLOOR,
                diarizing = false,
            )
        }
        val thread = HandlerThread("blustroke-sender").also { it.start() }
        senderThread = thread
        sender = Handler(thread.looper)
        val epoch = sessionEpoch.incrementAndGet()
        worker = Thread { runSession(base, epoch) }.also { it.start() }
    }

    /**
     * The carry a start seeds from. An opened stored session is the base: its
     * transcript and timeline seed the recognizer and the recording is
     * appended, so Listen continues the session instead of starting over. An
     * explicit carry (a link-only restart) already holds the live text and
     * wins over the stored copy.
     */
    private fun resumeCarry(carry: RestartCarry): RestartCarry {
        if (carry.transcript.isNotEmpty()) return carry
        val id = SessionCursor.current() ?: return carry
        val meta = sessionStore().meta(id) ?: return carry
        return RestartCarry(meta.text, meta.words, continues = true)
    }

    private fun stopListening() {
        // Any connect attempt still in flight belongs to the session this stop
        // is ending; the bump keeps it from publishing after the stop.
        sessionEpoch.incrementAndGet()
        if (!listening) {
            // A stop that arrives after the worker already died must still
            // clear a listening-shaped state, or the screen stays on Listen
            // and every later stop is a no-op. A terminal state (an error) is
            // left alone.
            DictationBus.update {
                if (it.phase == DictationBus.Phase.LISTENING || it.phase == DictationBus.Phase.STARTING) {
                    it.copy(
                        phase = DictationBus.Phase.IDLE,
                        text = "",
                        link = LinkState.Idle,
                        message = "",
                        metrics = DictationBus.Metrics(),
                        startingProgress = null,
                        diarizing = false,
                        diarizeProgress = null,
                    )
                } else {
                    it
                }
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        listening = false
        runCatching { record?.stop() }
        worker?.join(3_000)
        worker = null
        val session = linkSession
        if (session != null) {
            runCatching { session.stop() }
        }
        linkSession = null
        linkSessionLayouts = null
        sessionStarted = false
        commandState = CommandState()
        link?.close()
        link = null
        senderThread?.quitSafely()
        senderThread = null
        sender = null
        DictationBus.update {
            it.copy(
                phase = DictationBus.Phase.IDLE,
                text = "",
                link = LinkState.Idle,
                message = "",
                metrics = DictationBus.Metrics(),
                startingProgress = null,
                diarizing = false,
                diarizeProgress = null,
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /**
     * Rebuilds a live session without going through stop/start: the reader and
     * the sender are replaced, and the recognizer and typing session are
     * rebuilt by the new worker, so a device switch picks up its model and
     * host layout. The dongle link is kept (a switch is not a reconnect)
     * unless [freshLink] asks for one; an idle service just starts.
     *
     * A link-only restart ([freshLink]) carries the on-screen transcript into
     * the rebuilt recognizer and drops the segment queues, so the user sees the
     * same session and the host is not retyped. A device or model switch
     * starts a fresh transcript; [carryTranscript] asks for the carry without
     * the link reconnect, which is what a decoding change needs.
     */
    private fun restartListening(
        freshLink: Boolean,
        carryTranscript: Boolean = false,
    ) {
        if (!listening) {
            if (freshLink) {
                link?.close()
                link = null
            }
            startListening()
            return
        }
        // A link-only reconnect continues the transcript on screen; a device
        // or model switch starts fresh. Capture it while the display is live.
        val carry = RestartCarry.of(freshLink || carryTranscript, DictationBus.state.text, DictationBus.state.words)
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
        linkSessionLayouts = null
        sessionStarted = false
        commandState = CommandState()
        // The surviving text is re-seeded as the recognizer's committed text,
        // so the queues that would retype it are dropped; a fresh session drops
        // them anyway.
        latestSegment = ""
        finalizedSegments.clear()
        if (freshLink) {
            link?.close()
            link = null
        }
        senderThread?.quitSafely()
        senderThread = null
        sender = null
        startListening(carry)
    }

    // --- new session ------------------------------------------------------

    /**
     * Starts a fresh session. A live recording is finished and saved first —
     * a stored transcript is append-only — then the recognizer, the dongle
     * shadow and the screen reset and a new recording opens, so dictation
     * continues into the next session. While idle there is nothing to finish:
     * the open binding drops and the screen clears.
     */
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

    /**
     * Resets the live transcript without touching any stored session: the bus
     * empties at once, and the sender thread releases every held key, resets
     * the dongle's shadow and drops a queued segment, so an abandoned
     * utterance is never typed. The recognizer resets on the worker (via
     * [clearEpoch]), so the next utterance starts at an empty transcript. Text
     * already on the host is left alone: `Reset` clears only the dongle's
     * shadow.
     */
    private fun resetTranscript() {
        clearEpoch.incrementAndGet()
        DictationBus.update { it.copy(text = "", words = emptyList()) }
        val handler = sender
        if (handler == null) {
            if (!listening) stopSelf()
            return
        }
        handler.post {
            latestSegment = ""
            finalizedSegments.clear()
            commandState = CommandState()
            val current = ensureSession()
            if (current == null) {
                logWarn("new session: link is not ready")
            } else {
                runCatching { current.clear() }.onFailure { logWarn("new session: link reset failed", it) }
            }
        }
    }

    // --- forget -----------------------------------------------------------

    /**
     * Asks the dongle to clear its stored bond over the live link, then stops
     * the session: a forgotten dongle will not accept the old bond again. The
     * blocking write goes to the sender thread so it serializes with the
     * segment sends, and the stop is posted back to the main thread only after
     * that write lands, so the service's own link is the one that delivers it.
     * A link that is gone, or firmware whose version cannot decode the frame,
     * is reported instead of being handed a frame it would drop.
     */
    private fun forgetBond() {
        val handler = sender
        if (handler == null) {
            stopListening()
            return
        }
        handler.post {
            val current = link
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
            Handler(Looper.getMainLooper()).post { stopListening() }
        }
    }

    // --- undo -------------------------------------------------------------

    /**
     * Deletes the current phrase on the host, leaving earlier finalized text
     * alone, and drops it from the app. The sender types nothing while a delete
     * is queued, so the dongle's shadow holds exactly [latestSegment]: the
     * dongle backspaces it and the link resets to the boundary. The worker is
     * then told, through [undoEpoch], to discard that segment so the next
     * utterance starts clean instead of retyping it, and the transcript loses
     * the phrase tail. A failed delete is logged and leaves the phrase and the
     * shadow untouched, so the next snapshot re-syncs rather than the app
     * believing a text the host may not hold.
     */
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
            if (current == null) {
                logWarn("undo: link is not ready")
                return@post
            }
            val deleted = runCatching { current.deleteSegment() }
            if (deleted.isFailure) {
                logWarn("undo failed", deleted.exceptionOrNull())
                return@post
            }
            commandState = CommandState()
            latestSegment = ""
            finalizedSegments.clear()
            undoEpoch.incrementAndGet()
            DictationBus.update {
                val text = it.text.removeSuffix(phrase)
                it.copy(text = text, words = WordTimeline.wordsForText(it.words, text))
            }
        }
    }

    // --- worker -----------------------------------------------------------

    private fun runSession(
        carry: RestartCarry,
        epoch: Int,
    ) {
        var crashed = false
        try {
            val base = getExternalFilesDir(null) ?: filesDir
            // The device comes first: the layout field must be current before
            // the link can report Linked and the sender can build its session.
            val device = deviceBook(DevicePrefs(this).load()).active
            // No device: US English, the layout a bare dongle is built for.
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
            // The dongle hunt and the recognizer build are independent: the
            // scan runs on its own thread so the mic and the transcript never
            // wait it out, and a link that answers later types the segment
            // that is current then.
            startLink(epoch)
            // The second pass is best-effort and resolves before the build, so
            // the learned duration is keyed by both models.
            val secondPassPlan = planSecondPass(base, derived, modelPrefs.secondPassId(), catalog)
            val diarizationPlan = planDiarization(base)
            val expectedMs =
                startupTiming.expectedMs(active.id, secondPassPlan?.first?.id)
                    ?: defaultStartupMs(active.sizeMb, secondPassPlan?.first?.sizeMb ?: 0)
            // The fill covers the model work alone: the link hunts in
            // parallel on its own thread and no longer sits on this path.
            val poller = startStartupProgress(expectedMs)
            // A warm session is taken out of the hold and reset to an empty
            // stream; a cold one is built. Only a build feeds the learned
            // duration, whose number must keep predicting the expensive path.
            val key = WarmModels.StreamingKey(active.id, decoding, hotwords)
            streamingKey = key
            val warm = WarmModels.takeStreaming(key)
            warm?.reset()
            val built = warm == null
            val session: SherpaSession
            try {
                session =
                    warm
                        ?: SherpaSession.build(
                            dir,
                            active,
                            decoding,
                            hotwords,
                            hotwordVocab(active, hotwords),
                            ::logSession,
                        )
                logInfo(if (built) "recognizer built from disk" else "recognizer reused from memory")
                // A link-only restart carried the on-screen transcript; seed it
                // as committed so the rebuilt recognizer continues the same
                // session and the next utterance opens a new segment after it.
                // The timeline comes with it, so speaker labels survive too.
                if (carry.transcript.isNotEmpty()) {
                    session.seed(carry.transcript, carry.words)
                }
                sherpa = session
                // A missing or unloadable second-pass model disables the mode
                // for this session instead of failing dictation.
                buildSecondPass(secondPassPlan, derived)
                buildDiarization(diarizationPlan)
                openSessionRecording()
            } finally {
                poller.interrupt()
            }
            DictationBus.update {
                it.copy(phase = DictationBus.Phase.LISTENING, startingProgress = null)
            }
            if (built) {
                startupTiming.record(active.id, secondPassPlan?.first?.id, SystemClock.elapsedRealtime() - startedAtMs)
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
                val epoch = clearEpoch.get()
                if (epoch != appliedClearEpoch) {
                    appliedClearEpoch = epoch
                    session.reset()
                    latestSegment = ""
                    finalizedSegments.clear()
                    commandState = CommandState()
                    commandFired = false
                    secondPass?.invalidate()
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
                    commandState = CommandState()
                    commandFired = false
                    secondPass?.invalidate()
                    diarization?.invalidate()
                }
                val chunk = FloatArray(read) { shorts[it] / 32768f }
                // Keep the whole segment for the offline pass; the unit caps
                // it at the endpoint rule plus a margin.
                secondPass?.append(chunk)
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
                // A clear that landed mid-chunk wins: its stale words are not
                // published and the next chunk starts from the reset stream.
                if (clearEpoch.get() == appliedClearEpoch) {
                    val published = publishRecognition(recognition)
                    if (recognition.endpoint) {
                        // The segment is closed whatever the hold: decode it
                        // only when the draft is held, else forget its audio
                        // so the next pass never spans two utterances. The
                        // diarizer labels the words either way; only an empty
                        // segment skips it.
                        if (published.hold) secondPass?.submit(::applyRevision) else secondPass?.drop()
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
                    }
                    DictationBus.update {
                        it.copy(
                            text = published.display,
                            words = published.words,
                            metrics = metrics.snapshot(feedEnd),
                        )
                    }
                    if (recognition.endpoint) {
                        saveSessionMeta()
                    }
                }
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

    /**
     * The hotword vocab file for [entry], or null when [hotwords] is empty or
     * the model cannot be biased. A cjkchar vocabulary has no asset and is
     * ready as-is. The phrases themselves never reach the log: only the count
     * does, because a list holds names the user dictates.
     */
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

    /**
     * Ends the worker's session. A normal end hands the recognizer and the
     * second pass to [WarmModels], so the next Listen with the same models
     * skips the load; a crashed one releases them, because a native failure
     * must never be warmed for reuse. Either way the microphone goes, and the
     * bus republishes whether anything is still held.
     */
    private fun endSession(keep: Boolean) {
        val session = sherpa
        sherpa = null
        val pass = secondPass
        secondPass = null
        val diarizer = diarization
        diarization = null
        // The recording belongs to the session that just ended.
        closeSessionRecording()
        if (keep) {
            streamingKey?.let { key -> session?.let { WarmModels.holdStreaming(key, it) } }
            secondPassKey?.let { key ->
                pass?.let {
                    // Drop the segment buffer and any in-flight result: the
                    // next session's audio must not join this one's.
                    it.invalidate()
                    WarmModels.holdSecondPass(key, it)
                }
            }
            diarizationKey?.let { key ->
                diarizer?.let {
                    it.invalidate()
                    WarmModels.holdDiarization(key, it)
                }
            }
        } else {
            session?.release()
            pass?.close()
            diarizer?.close()
        }
        streamingKey = null
        secondPassKey = null
        diarizationKey = null
        val audio = record
        record = null
        runCatching { audio?.stop() }
        runCatching { audio?.release() }
        if (keep && (session != null || pass != null || diarizer != null)) {
            logInfo("model kept in memory for the next Listen")
        }
        DictationBus.update { it.copy(modelHeld = WarmModels.held(), diarizing = false, diarizeProgress = null) }
    }

    /**
     * Opens this session's recording when the user keeps recordings. The
     * directory lives in app-private storage and never leaves the phone; a
     * failure only logs, because recording must never break dictation.
     */
    private fun openSessionRecording() {
        // A New session pressed while the model still loads already opened the
        // next recording; the worker's own call must not replace that writer.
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
        logInfo(if (opened != null) "session: continuing ${writer.meta.id}" else "session: recording to ${writer.meta.id}")
    }

    /** The session store in app-private storage; the one the screen lists. */
    private fun sessionStore(): SessionStore = SessionStore(File(filesDir, SessionStore.DIR))

    /** Appends the captured chunk, dropping the recording on the first failure. */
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

    /** Closes the recording and rewrites its meta; safe when none is open. */
    private fun closeSessionRecording() {
        val writer = sessionWriter
        sessionWriter = null
        sessionStore = null
        writer?.let {
            val state = DictationBus.state
            it.record(state.text, state.words, sessionSettings())
            it.close()
            logInfo("session: recorded %.1fs to ${it.meta.id}".format(it.seconds()))
        }
    }

    /**
     * Saves the transcript and settings into the open recording, when one is
     * open. [words] overrides the bus words for a caller that computed them
     * off the main thread, where a just-posted update is not visible yet.
     */
    private fun saveSessionMeta(words: List<RecognizedWord>? = null) {
        val writer = sessionWriter ?: return
        val state = DictationBus.state
        writer.record(state.text, words ?: state.words, sessionSettings())
    }

    /** The choices a session is recorded under, snapshotted into its meta. */
    private fun sessionSettings(): SessionSettings {
        val models = ModelPrefs(this)
        val diarization = DiarizationPrefs(this)
        return SessionSettings(
            model = models.activeId(),
            secondPass = models.secondPassId(),
            engine = diarizationKey?.modelId,
            cap = diarizationKey?.cap ?: diarization.cap(),
            format = diarization.format().token,
        )
    }

    /**
     * Restores a stored session's text and words onto the bus and makes it the
     * current session, so the next Listen seeds the stored transcript as its
     * base and appends the new audio to the same file. Refused while listening:
     * a live recognizer already owns the transcript and the recording.
     */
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
        DictationBus.update { it.copy(text = meta.text, words = meta.words) }
        logInfo("session: opened $id (%.1fs, %d words)".format(meta.seconds, meta.words.size))
    }

    /**
     * Hunts the dongle on its own thread, stamped with the session's [epoch].
     * The recognizer build and the microphone must never wait out a scan:
     * without a dongle dictation still recognizes, and with one the link's
     * Linked state makes the sender catch up on the current segment.
     */
    private fun startLink(epoch: Int) {
        if (epoch != sessionEpoch.get()) {
            return
        }
        Thread({ connectLink(epoch) }, "blustroke-link").start()
    }

    private fun connectLink(epoch: Int) {
        val existing = link
        if (existing != null && existing.isLinked()) {
            // A restart keeps the dongle link: only the recognizer and the
            // typing session change with a device.
            return
        }
        existing?.close()
        val current =
            DongleLink(
                this,
                { state -> onLinkState(epoch, state) },
                { message -> logInfo(message) },
            )
        link = current
        current.connect()
        if (epoch != sessionEpoch.get()) {
            // A stop or restart landed while the scan ran; this link belongs
            // to a session that is gone, and must not stay open.
            current.close()
            if (link === current) {
                link = null
            }
        }
    }

    private fun onLinkState(
        epoch: Int,
        state: LinkState,
    ) {
        // A link from a stopped or replaced session must not publish.
        if (epoch != sessionEpoch.get() || !listening) {
            return
        }
        DictationBus.update { it.copy(link = state) }
        if (state is LinkState.Linked) {
            // A late or restored link should catch up with the current segment.
            scheduleSend()
        } else {
            // The dongle releases held keys on its own when the link drops;
            // forget the current segment so a reconnect resends it.
            linkSession?.invalidate()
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

    // --- sending ----------------------------------------------------------

    /**
     * Records the recognizer's current segment, queues a closed one for a
     * reset, and schedules at most one in-flight send. The text commands run
     * here too: a trailing trigger is removed from the segment and, on its
     * first occurrence in this segment, its steps are queued on the sender.
     *
     * On an endpoint the closed segment is queued before [latestSegment] is
     * cleared, so a send that runs after the endpoint types the segment and
     * resets the shadow before it types anything newer; the command latch is
     * re-armed there, so the next utterance can fire again. A closed segment
     * is held for a second pass only when one is enabled and no command fired,
     * because a rewrite would type the command's spoken trigger again.
     *
     * Returns the text the screen should show, with any removed trigger
     * stripped, and whether the segment is held for a second pass.
     */
    private fun publishRecognition(recognition: Recognition): Published {
        val tick = commandState.tick(commandPrefs.load(), recognition.segment)
        commandState = tick.state
        latestSegment = tick.segment
        if (tick.match != null) {
            commandFired = true
        }
        var hold = false
        if (recognition.endpoint) {
            if (tick.segment.isNotEmpty()) {
                hold = secondPass != null && !commandFired
                finalizedSegments.add(Finalized(tick.segment, hold))
            }
            latestSegment = ""
            commandState = CommandState()
            commandFired = false
        }
        scheduleSend()
        tick.match?.let { scheduleCommand(it.command) }
        val display = replaceTail(recognition.display, recognition.segment, tick.segment)
        return Published(
            display,
            hold,
            WordTimeline.wordsForText(recognition.words, display),
            recognition.segmentIndex,
        )
    }

    /**
     * One recognition step's published state: the display, whether the segment
     * is held for a second pass, the word timeline that matches the display
     * after the trigger strip, and the index a diarization pass carries back.
     */
    private class Published(
        val display: String,
        val hold: Boolean,
        val words: List<RecognizedWord>,
        val segmentIndex: Long,
    )

    /**
     * Applies an offline result on the sender thread, where every typing frame
     * is serialized. The rewrite replaces the held draft only while the link
     * still holds it: once the next utterance's first partial has been typed
     * the draft is final, so the pass is dropped rather than retyping across
     * segments. A dropped pass leaves the streaming draft on the host. The
     * result's word timeline replaces the streaming one when the offline model
     * reported timestamps; otherwise the streaming times stay, because they
     * describe the same audio.
     */
    private fun applyRevision(result: OfflineResult) {
        val revised = result.text.trim()
        if (revised.isEmpty()) {
            logInfo("2pass: empty result; draft kept")
            return
        }
        val handler = sender ?: return
        handler.post {
            if (!listening) {
                return@post
            }
            val session =
                ensureSession() ?: run {
                    logInfo("2pass: dropped; link is not ready")
                    return@post
                }
            if (!session.revisionHeld()) {
                logInfo("2pass: dropped; the next utterance already started")
                return@post
            }
            // The sender thread must never see an uncaught write failure.
            runCatching {
                val tail = sherpa?.reviseSegment(revised, result.words) ?: return@post
                if (tail.isEmpty()) {
                    session.commit()
                    return@post
                }
                if (!session.revise(tail)) {
                    logInfo("2pass: dropped; the session moved on")
                    return@post
                }
                val current = sherpa ?: return@post
                val display = current.display()
                val words = WordTimeline.wordsForText(current.displayWords(), display)
                DictationBus.update { it.copy(text = display, words = words) }
                logInfo("2pass: revised the last segment")
            }.onFailure { logWarn("2pass: rewrite failed", it) }
        }
    }

    /**
     * Applies a diarization result on the pass's worker. The session labels
     * exactly the segment the pass heard, so a slow pass still colours its own
     * words; it is refused only once that segment left the transcript (a Clear
     * or an Undo). The transcript text is untouched — only the words' labels
     * change, and the bus republishes them trimmed to the display.
     */
    private fun applyLabels(
        index: Long,
        runs: List<SpeakerRun>,
    ) {
        if (!listening) {
            return
        }
        val words = sherpa?.labelSegment(index, runs)
        if (words == null) {
            logInfo("diarization: dropped; the segment is no longer in the transcript")
            return
        }
        val display = DictationBus.state.text
        DictationBus.update { it.copy(words = WordTimeline.wordsForText(words, display)) }
    }

    /**
     * Colours the in-progress words from one live provisional run, on the
     * diarization worker; the transcript text is untouched and the accurate
     * pass replaces these labels when the segment ends. A run that lands after
     * Stop, or on a session without a recognizer, is dropped.
     */
    private fun applyLive(run: SpeakerRun) {
        if (!listening) {
            return
        }
        val words = sherpa?.labelLive(run) ?: return
        val display = DictationBus.state.text
        DictationBus.update { it.copy(words = WordTimeline.wordsForText(words, display)) }
    }

    /**
     * Re-diarizes the whole session from its stored recording with the chosen
     * bundle. A session whose copy fits the RAM gate runs as one global pass
     * with the engine's own clustering; a longer one runs in consecutive
     * windows through the engine's session book, one window held at a time,
     * and reports its progress. The live pass builds a fresh engine for
     * [bundleId] on its worker, so the running engine is untouched. The
     * result replaces every word's speaker; a Clear or a Stop during the pass
     * drops it. Nothing here depends on the streaming path, so a failure only
     * logs.
     */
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

    /** The device's currently available RAM in MB; 0 when it cannot be read. */
    private fun availableMemoryMb(): Long {
        val manager = getSystemService(ActivityManager::class.java) ?: return 0
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        return info.availMem / (1024L * 1024L)
    }

    /** The app's Java-heap class in MB; the float copy's own bound. */
    private fun heapClassMb(): Long = Runtime.getRuntime().maxMemory() / (1024L * 1024L)

    /** One re-diarization window in samples. */
    private fun reDiarizeWindowSamples(): Int = (DiarizationPass.SESSION_WINDOW_SECONDS * SherpaSession.SAMPLE_RATE).toInt()

    /** Clears the re-diarization progress, whatever ended the pass. */
    private fun finishDiarizing() {
        DictationBus.update { it.copy(diarizing = false, diarizeProgress = null) }
    }

    /**
     * Applies a rolling-window pass on the diarization worker: [offset] is
     * where the window starts on the session clock, so its runs relabel every
     * word inside the window, the last utterances included.
     */
    private fun applyWindowLabels(
        offset: Float,
        runs: List<SpeakerRun>,
    ) {
        relabelAll(offset, runs, "window")
    }

    /**
     * Applies a whole-session pass on the diarization worker. [offset] is where
     * the kept audio starts on the session clock, so the runs are shifted onto
     * it before every segment is relabelled; the transcript text is untouched.
     */
    private fun applySessionLabels(
        offset: Float,
        runs: List<SpeakerRun>,
    ) {
        relabelAll(offset, runs, "session")
    }

    /**
     * Relabels every word the shifted runs claim; [what] names the pass in the
     * log. Nothing happens once the session stopped listening or the transcript
     * left the screen.
     */
    private fun relabelAll(
        offset: Float,
        runs: List<SpeakerRun>,
        what: String,
    ) {
        if (!listening) {
            return
        }
        val shifted = if (offset == 0f) runs else runs.map { it.shifted(offset) }
        val words = sherpa?.relabelSession(shifted)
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

    /**
     * The second-pass model this session should build and its directory, or
     * null when none is chosen, eligible or installed. Resolved before the
     * streaming build so the learned duration is keyed by both models;
     * dictation itself must not depend on the second pass.
     */
    private fun planSecondPass(
        base: File,
        languages: List<Language>,
        secondPassId: String?,
        catalog: List<ModelEntry>,
    ): Pair<ModelEntry, File>? {
        val entry = resolveSecondPassModel(languages, secondPassId, catalog)
        if (entry == null) {
            secondPassId?.let { named ->
                logWarn("2pass: model $named is not a 2-pass catalog entry; continuing without")
            }
            return null
        }
        val dir = ModelSelection.modelDir(base, entry.id)
        val missing = ModelStore.absent(dir, entry.files)
        if (missing.isNotEmpty()) {
            logWarn("2pass: ${entry.id} is missing ${missing.joinToString()}; continuing without")
            return null
        }
        return entry to dir
    }

    /**
     * Builds the planned offline recognizer, or takes the warm one when its key
     * still matches. Any failure disables the mode for this session and is
     * logged; dictation itself must not depend on the second pass.
     */
    private fun buildSecondPass(
        plan: Pair<ModelEntry, File>?,
        languages: List<Language>,
    ) {
        secondPassKey = null
        val (entry, dir) = plan ?: return
        val hint = languages.firstOrNull()
        val key = WarmModels.SecondPassKey(entry.id, hint?.tag)
        secondPassKey = key
        secondPass =
            WarmModels.takeSecondPass(key)
                ?: SecondPass.build(dir, entry, hint, SystemClock::elapsedRealtime, ::logSession, ::warnSession)
        secondPass?.let { logInfo("2pass: ${entry.id} enabled") }
    }

    /**
     * The diarization bundle this session should build and its directory, or
     * null when the mode is off, the catalog cannot supply the bundle or its
     * files are not installed. Dictation itself must not depend on it.
     */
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

    /**
     * Builds the planned diarizer, or takes the warm one when its key still
     * matches. Every session starts from an empty speaker set: the warm object
     * must not carry the previous session's speakers into this one. Any
     * failure disables the mode for this session and is logged.
     */
    private fun buildDiarization(plan: Pair<DiarizationBundle, File>?) {
        diarizationKey = null
        val (bundle, dir) = plan ?: return
        val prefs = DiarizationPrefs(this)
        val key = WarmModels.DiarizationKey(bundle.id, prefs.cap(), prefs.liveColors())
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
                )
        diarization?.setLiveSink(::applyLive)
        diarization?.reset()
        // The live ring shares the word timeline; a carried restart moved the
        // session clock past zero, so it starts where the transcript resumes.
        diarization?.setLiveOrigin(sherpa?.sessionSeconds() ?: 0f)
        diarization?.let { logInfo("diarization: ${bundle.id} enabled, cap ${key.cap}${if (key.live) ", live" else ""}") }
    }

    /**
     * Releases the warmed recognizers, freeing their RAM. Refused while a
     * session is live: a release racing the audio thread would free memory the
     * recognizer is still using. The native frees run on their own thread,
     * because a several-hundred-MB model must not block the main thread.
     */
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

    /**
     * Starts the thread that republishes the learned-duration fill every
     * [STARTUP_PROGRESS_INTERVAL_MS] until the load ends; the caller signals
     * that by interrupting it. The origin is [startedAtMs], so the fraction
     * covers the whole Starting phase, link included. A stop mid-load ends it
     * at the next tick.
     */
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

    /**
     * Queues one spoken command's steps behind the corrected snapshot on the
     * sender thread: [drain] types the segment (a no-op when it already
     * landed), so the dongle's diff backspaces the trigger before the first
     * chord. The steps then run as [play] does.
     *
     * The command id is logged, never its trigger or the dictated text.
     */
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

    /**
     * Plays one keybar command's steps on the sender thread, with no typed
     * text: the chords do not touch the dongle's typing shadow, so an active
     * dictation segment stays put. A command deleted or disabled since the bar
     * was drawn is dropped with a log line.
     */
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
                return
            }
        val steps = planSteps(command, registryPrefs.load())
        logInfo("command ${command.id}: playing ${steps.size} step(s)")
        playSteps(
            session = session,
            steps = steps,
            onError = { message, t -> logWarn("command ${command.id}: $message", t) },
            active = { listening },
        )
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
        runCatching {
            val session = ensureSession() ?: return
            while (true) {
                val entry = finalizedSegments.poll() ?: break
                session.update(entry.text)
                if (entry.hold) session.holdRevision() else session.commit()
            }
            session.update(latestSegment)
        }.onFailure { logWarn("segment send failed", it) }
    }

    /**
     * Sends one registry chord through the live session. Called on the
     * service's main thread; the blocking write goes on the sender thread so it
     * serializes with the segment sends. A reject or a dropped link is logged,
     * never thrown at the caller.
     */
    private fun sendChord(intent: Intent) {
        val bits = intent.getIntExtra(EXTRA_MODS, 0)
        val scancode = intent.getIntExtra(EXTRA_SCANCODE, -1)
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
            val session =
                ensureSession() ?: run {
                    logWarn("chord dropped: link is not ready")
                    return@post
                }
            runCatching { session.sendChord(mods, scancode) }
                .onFailure { logWarn("chord send failed", it) }
        }
    }

    private fun ensureSession(): LinkSession? {
        val current = link ?: return null
        if (!current.isLinked()) {
            return null
        }
        var session = linkSession
        if (session != null && linkSessionLayouts !== layouts) {
            // The session predates the current layouts (it can be built from
            // the link callback before the worker resolves the device); rebuild
            // it rather than type the wrong tables' strokes.
            runCatching { session.stop() }
            session = null
            linkSession = null
            sessionStarted = false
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
            linkSessionLayouts = layouts
        }
        if (!sessionStarted) {
            // A write can fail with a generic GATT error (133) or a drop right
            // after a reconnect. Never let that escape the sender thread: an
            // uncaught exception there kills the whole process. Log it and let
            // the next snapshot retry.
            val started = runCatching { session.start() }
            if (started.isFailure) {
                logWarn("session start failed", started.exceptionOrNull())
                return null
            }
            sessionStarted = true
        }
        return session
    }

    // --- notification -----------------------------------------------------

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
        val stop =
            PendingIntent.getService(
                this,
                1,
                Intent(this, DictationService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val stopAction =
            Notification.Action
                .Builder(
                    Icon.createWithResource(this, R.drawable.ic_mic),
                    getString(R.string.stop),
                    stop,
                ).build()
        return Notification
            .Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(stopAction)
            .build()
    }

    private fun fail(message: String) {
        logError(message)
        listening = false
        // The link belongs to the failed session: release the radio with it,
        // and stamp out a scan that is still in flight.
        sessionEpoch.incrementAndGet()
        link?.close()
        link = null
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

/**
 * The recognizer callbacks, as file-level functions: a warm recognizer outlives
 * the service instance that built it, so a captured `this` would pin a
 * destroyed service inside the hold.
 */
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
