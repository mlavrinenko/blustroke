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
 *
 * Starting posts a persistent notification and loads the recognizer on a
 * worker thread behind a "starting" state. Recognized text is coalesced and
 * sent to the dongle as the current segment on a dedicated sender thread (so a
 * blocking write never stalls audio capture); a recognizer endpoint types the
 * closed segment and then resets the dongle's shadow, so a long dictation types
 * forward instead of replacing earlier text. Listen toggled off releases the
 * microphone and recognizer, releases every dongle key and drops the
 * notification.
 */
class DictationService : Service() {
    companion object {
        const val TAG = "BlustrokeService"

        const val ACTION_START = "com.blustroke.app.action.START"

        /**
         * Releases the mic and the held keys but keeps the session: the link,
         * the transcript, the words and the recording binding stay on screen,
         * and only New resets. Resume is [ACTION_START].
         */
        const val ACTION_PAUSE = "com.blustroke.app.action.PAUSE"

        /**
         * The dongle pill's disconnect while listening: releases every held key
         * on the sender thread, then closes the shared link. The session keeps
         * running without typing, so the mic and the transcript stay put.
         */
        const val ACTION_DISCONNECT = "com.blustroke.app.action.DISCONNECT"

        /**
         * Rebuilds a live session in place: the worker and the recognizer are
         * replaced so a device switch reloads the model and the host layout.
         * [EXTRA_CARRY] continues the on-screen transcript across a
         * recognizer-only rebuild (a decoding change) without touching the
         * link, where a device or model switch starts a fresh one. One intent,
         * so no stop/start race.
         */
        const val ACTION_RESTART = "com.blustroke.app.action.RESTART"
        const val EXTRA_CARRY = "carry_transcript"

        /** Sends one registry chord through the live link, instead of typing. */
        const val ACTION_SEND_KEY = "com.blustroke.app.action.SEND_KEY"
        const val EXTRA_MODS = "mods"
        const val EXTRA_SCANCODE = "scancode"

        /** The chord's display label, for the session's send timeline. */
        const val EXTRA_SEND_LABEL = "send_label"

        /**
         * Records one refused send as NO_LINK on the listening phase's ledger.
         * The screen refuses a send with no link before dispatching it, but it
         * must not write the meta while the service is the live writer.
         */
        const val ACTION_SEND_REFUSED = "com.blustroke.app.action.SEND_REFUSED"

        /** Plays one configured command's steps through the live link, no text. */
        const val ACTION_SEND_COMMAND = "com.blustroke.app.action.SEND_COMMAND"
        const val EXTRA_COMMAND_ID = "command_id"

        /** Starts a fresh session; a live one is finished and saved first. */
        const val ACTION_NEW_SESSION = "com.blustroke.app.action.NEW_SESSION"

        /**
         * Ends the current session without starting another: the open
         * recording is saved, the screen clears cold and the stored binding
         * drops. The link is untouched; the mic goes only when it was live.
         */
        const val ACTION_CLOSE_SESSION = "com.blustroke.app.action.CLOSE_SESSION"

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
         * Batch-transcribes the stored session named by [EXTRA_SESSION_ID]
         * with the installed offline model named by [EXTRA_MODEL_ID], whole
         * file on its own worker and behind a foreground notification. Runs
         * only while not listening, so the live engine stays untouched.
         */
        const val ACTION_TRANSCRIBE = "com.blustroke.app.action.TRANSCRIBE"
        const val EXTRA_MODEL_ID = "model_id"

        /** Stops a batch transcription at the next window. */
        const val ACTION_TRANSCRIBE_CANCEL = "com.blustroke.app.action.TRANSCRIBE_CANCEL"

        /** Drops the last batch result from the bus, for a dismissed dialog. */
        const val ACTION_TRANSCRIBE_CLEAR = "com.blustroke.app.action.TRANSCRIBE_CLEAR"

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

        /** Sub-blocks per chunk the stroke reads, so it moves at 40 Hz. */
        private const val LEVEL_BLOCKS = 4

        /** How often to sample peak RSS; a file read per chunk would be waste. */
        private const val RSS_INTERVAL_NANOS = 1_000_000_000L

        /** How often the startup estimator republishes; four samples a second. */
        private const val STARTUP_PROGRESS_INTERVAL_MS = 250L

        /**
         * How long Stop waits for an offline backlog to drain before it leaves
         * the rest in the session recording. It stays inside the worker join
         * the pause path allows, so the sender is still alive to type it.
         */
        private const val DRAIN_TIMEOUT_MS = 2_000L

        /** How long the drain pump waits between polls, one feed each. */
        private const val DRAIN_POLL_MS = 20L

        /** How long the batch feeder waits between polls while the queue catches up. */
        private const val BATCH_POLL_MS = 5L
    }

    private var worker: Thread? = null
    private var senderThread: HandlerThread? = null
    private var sender: Handler? = null

    /** The registry the send path checks; read fresh so an edit is never stale. */
    private val registryPrefs by lazy { KeyRegistryPrefs(this) }

    /** The user's text commands; read fresh so an edit is never stale. */
    private val commandPrefs by lazy { CommandPrefs(this) }

    /** Every device's hotword list; the active device's biases its session. */
    private val hotwordPrefs by lazy { HotwordPrefs(this) }

    /** The learned per-model startup durations the Listen fill runs against. */
    private val startupTiming by lazy { StartupTiming(this) }

    /** What this phone measured per model; the Models rows read the same store. */
    private val measuredModels by lazy { MeasuredModels(this) }

    /** When the current start entered Starting; the fill's origin. */
    @Volatile
    private var startedAtMs: Long = 0L

    @Volatile
    private var linkSession: LinkSession? = null

    /**
     * The link [linkSession] was built for. An explicit reconnect builds a new
     * [DongleLink], and the old session's sender would write into the closed
     * one, so the session is rebuilt with the link object it belongs to.
     */
    @Volatile
    private var linkSessionLink: DongleLink? = null

    /**
     * The layout [linkSession] was built with. A session created before the
     * device was read (the link can report Linked while the worker is still
     * resolving it) would otherwise keep the previous layout for the whole run.
     */
    @Volatile
    private var linkSessionLayouts: List<Layout>? = null

    @Volatile
    private var engine: EngineSession? = null

    /** The segment diarizer, or null when the mode is off or unavailable. */
    private var diarization: DiarizationPass? = null

    /** The sessions directory, or null while recording is off. */
    private var sessionStore: SessionStore? = null

    /** The session being written, open from Listen to Stop. */
    private var sessionWriter: SessionWriter? = null

    /**
     * The batch transcription worker, or null when none runs. One pass at a
     * time; it holds its own decoder, so the live engine is never touched.
     */
    @Volatile
    private var transcribeThread: Thread? = null

    /** Set by [ACTION_TRANSCRIBE_CANCEL]; the batch pass checks it per window. */
    @Volatile
    private var transcribeCancelled = false

    /**
     * The listening phase's send ledger, appended on the sender thread and
     * published to [DictationBus]. Seeded from the bus on start so a resumed
     * session keeps the sends a pause left there.
     */
    private val sends = AtomicReference<List<SendEvent>>(emptyList())

    /** The key [engine] was built or taken under, when it is a streaming one. */
    private var streamingKey: WarmModels.StreamingKey? = null

    /** The key [engine] was built or taken under, when it is an offline one. */
    private var offlineKey: WarmModels.OfflineKey? = null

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
     * One closed segment waiting to be typed: its text and whether the
     * segment is eligible to be typed at all.
     */
    private class Finalized(
        val text: String,
        val eligible: Boolean,
    )

    /** Segments the recognizer already closed, waiting to be typed and reset. */
    private val finalizedSegments = ConcurrentLinkedQueue<Finalized>()

    /** Fixes each segment's typing eligibility when the segment starts. */
    private val segmentGate = SegmentGate()

    /**
     * Reacts to the keeper's link while a session is live: a link that arrives
     * catches the current segment up, a drop invalidates the typing session so
     * a return heals it. The keeper is the only publisher; this only reacts.
     */
    private val linkListener: (LinkState) -> Unit = { state ->
        if (listening) {
            if (state is LinkState.Linked) scheduleSend() else linkSession?.invalidate()
        }
    }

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
                closeSession()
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

    // --- lifecycle --------------------------------------------------------

    /**
     * Starts the session. [carry] continues the transcript on screen when a
     * link-only restart rebuilt the session; the default starts a fresh one.
     */
    private fun startListening(carry: RestartCarry = RestartCarry.FRESH) {
        if (listening) {
            return
        }
        // Dictation wins: a running batch pass stops at its next window, so
        // the mic never waits behind a stored-session decode.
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
        // A resumed session keeps the sends a pause left on the bus; a fresh
        // one starts empty.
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

    /**
     * The carry a start seeds from. An opened stored session is the base: its
     * transcript and timeline seed the recognizer and the recording is
     * appended, so Listen continues the session instead of starting over. An
     * explicit carry (a link-only restart) already holds the live text and
     * wins; a paused screen holds the text the user saw, so it beats the last
     * saved meta.
     */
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

    /**
     * The session identity a start publishes. An opened or already-recorded
     * session's meta wins, so a pause and resume keep its id, name and start;
     * a paused screen with recordings off keeps the ref it already showed;
     * anything else starts the wall clock now.
     */
    private fun startSessionRef(): SessionRef {
        val id = SessionCursor.current()
        val meta = id?.let { sessionStore().meta(it) }
        if (meta != null) return SessionRef(meta.id, meta.name, meta.startedMillis)
        val live = DictationBus.state
        return live.session?.takeIf { live.phase == DictationBus.Phase.PAUSED }
            ?: SessionRef(null, null, System.currentTimeMillis())
    }

    /**
     * Pauses the session: releases the mic and the typing session (which drops
     * every held key) but keeps the link, the transcript, the words and the
     * recording binding, then removes the notification. The recording is
     * closed and the recognizer held warm, so Resume appends to the same
     * session on the same clock. The service may be gone while paused; Resume
     * starts it again.
     */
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

    /**
     * The pill's disconnect while the mic is live: releases every key the
     * dongle holds on the sender, forgets the typing session and closes the
     * shared link. The mic and the recognizer are untouched, so dictation
     * carries on transcript-only until the next link-on.
     */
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

    /**
     * Stops the session: releases everything and clears the screen. Used for
     * teardown (a destroyed service, a forgotten bond), not for the Listen
     * control, which pauses.
     */
    private fun stopListening() {
        if (!listening) {
            // A stop that arrives after the worker already died must still
            // clear a listening-shaped state, or the screen stays on Listen
            // and every later stop is a no-op. A terminal state (an error) is
            // left alone.
            settle(paused = false, clearText = true, onlyWhenLive = true)
            return
        }
        releaseSession()
        settle(paused = false, clearText = true)
    }

    /** Releases the mic, the worker, the typing session and the sender. */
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

    /**
     * Publishes the state a release ends in and takes the service down. Pause
     * keeps the on-screen text; a stop clears it. [onlyWhenLive] leaves a
     * terminal state alone rather than overwriting an error.
     */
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

    /**
     * Rebuilds a live session without going through stop/start: the reader and
     * the sender are replaced, and the recognizer and typing session are
     * rebuilt by the new worker, so a device switch picks up its model and
     * host layout. An idle service just starts.
     *
     * A carry continues the on-screen transcript into the rebuilt recognizer
     * and drops the segment queues, so the user sees the same session and the
     * host is not retyped. A device or model switch starts a fresh transcript;
     * [carryTranscript] asks for the carry, which is what a decoding change
     * needs.
     */
    private fun restartListening(carryTranscript: Boolean = false) {
        if (!listening) {
            startListening()
            return
        }
        // A carry continues the transcript on screen; a device or model switch
        // starts fresh. Capture it while the display is live.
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

    // --- new and close session --------------------------------------------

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
     * Ends the current session: a live one goes through the normal stop, which
     * saves the open recording and releases the mic, then the stored binding
     * drops and the screen settles cold. The link is never touched; a paused
     * or idle screen only needed this clear.
     */
    private fun closeSession() {
        if (listening) {
            stopListening()
        } else {
            settle(paused = false, clearText = true)
        }
        SessionCursor.clear()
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
        sends.set(emptyList())
        // New from a paused screen resets to Listen: the session binding is
        // gone, so the next start is a fresh one, not a resume.
        DictationBus.update {
            it.copy(
                phase = if (listening) it.phase else DictationBus.Phase.IDLE,
                text = "",
                words = emptyList(),
                sends = emptyList(),
                sessionSeconds = 0f,
                session = null,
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

    // --- undo -------------------------------------------------------------

    /**
     * Deletes the current phrase, leaving earlier finalized text alone. It is
     * local-first: the transcript always loses the phrase tail, and only a live
     * link also backspaces the host. The sender types nothing while a delete is
     * queued, so the dongle's shadow holds exactly [latestSegment]: a live link
     * backspaces it and resets to the boundary, while a missing one drops the
     * typing session so a later link-on opens with a Reset and leaves the
     * host's copy untouched. Either way the worker is told, through
     * [undoEpoch], to discard that segment so the next utterance starts clean.
     * A failed host delete is logged and leaves the phrase and the shadow
     * untouched, so the next snapshot re-syncs rather than the app believing a
     * text the host may not hold.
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
            if (current != null) {
                val deleted = runCatching { current.deleteSegment() }
                if (deleted.isFailure) {
                    logWarn("undo failed", deleted.exceptionOrNull())
                    return@post
                }
            } else {
                // No link to backspace the host, so drop the phrase here and let
                // the host keep its copy. Forgetting the typing session makes
                // the next link-on open with a Reset, not a diff against the
                // deleted phrase that would erase that copy after all.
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

    // --- worker -----------------------------------------------------------

    private fun runSession(carry: RestartCarry) {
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
            // The fill covers the model work alone: the link hunts in
            // parallel on its own thread and no longer sits on this path.
            val poller = startStartupProgress(expectedMs)
            // A warm engine is taken out of the hold and reset to an empty
            // stream; a cold one is built. Only a build feeds the learned
            // duration, whose number must keep predicting the expensive path.
            // The family decides the engine: a streaming model keeps today's
            // live dictation, an offline one decodes whole windows.
            val built: Boolean
            val session: EngineSession
            try {
                if (active.isStreaming) {
                    val locale = nemotronLocale(derived.firstOrNull())
                    val key = WarmModels.StreamingKey(active.id, decoding, hotwords, segmentCap, locale)
                    streamingKey = key
                    val warm = WarmModels.takeStreaming(key)
                    warm?.reset()
                    built = warm == null
                    session =
                        warm
                            ?: SherpaSession.build(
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
                // A link-only restart carried the on-screen transcript; seed it
                // as committed so the rebuilt engine continues the same session
                // and the next utterance opens a new segment after it. The
                // timeline comes with it, so speaker labels survive too.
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
                // Keep the whole segment for the diarization pass; the unit
                // caps it at the endpoint rule plus a margin.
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
                        if (session.holdsPartial) {
                            // The diarizer labels the closed segment; only an
                            // empty one skips it.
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
                // The session's own numbers, after the last chunk: the live rtf
                // paces at audio rate, so the recognizer's feed spans are the
                // model's rtf. The store is what the Models row shows. An
                // offline engine records each decode's own RTF as it lands.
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
     * Feeds the segmenter's tail and pumps the offline queue until it drains
     * or [DRAIN_TIMEOUT_MS] passes, publishing and typing each window that
     * lands. A model slower than real time may leave audio undecoded; it stays
     * in the session recording, and the log says how much, so nothing is
     * silently dropped.
     */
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

    /**
     * The VAD file the catalog pins beside offline [entry] in [dir], so the
     * segmenter cuts natural windows; null (cap-only windows) when the entry
     * names none.
     */
    private fun vadFile(
        dir: File,
        entry: ModelEntry,
    ): File? = entry.files.firstOrNull { it.role == "vad" }?.let { File(dir, it.name) }

    /**
     * One span's audio out of the live session recording: the writer is
     * flushed so the bytes are there, then the range is read. Null when the
     * writer is gone (recording off), which lets the engine use its ring.
     */
    private fun sliceSessionAudio(span: AudioSpan): FloatArray? {
        val writer = sessionWriter ?: return null
        writer.flush()
        return readPcm16Range(writer.audioFile, span.fromSample, span.toSample)
    }

    /**
     * Ends the worker's session. A normal end hands the engine and the
     * diarizer to [WarmModels], so the next Listen with the same model skips
     * the load; a crashed one releases them, because a native failure must
     * never be warmed for reuse. Either way the microphone goes, and the bus
     * republishes whether anything is still held.
     */
    private fun endSession(keep: Boolean) {
        val session = engine
        engine = null
        val diarizer = diarization
        diarization = null
        // The recording belongs to the session that just ended.
        closeSessionRecording()
        if (keep) {
            if (session is OfflineEngineSession) {
                offlineKey?.let { WarmModels.holdOffline(it, session) }
            } else {
                streamingKey?.let { key -> (session as? SherpaSession)?.let { WarmModels.holdStreaming(key, it) } }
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
        SessionCursor.open(writer.meta.id)
        DictationBus.update {
            it.copy(session = SessionRef(writer.meta.id, writer.meta.name, writer.meta.startedMillis))
        }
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
            it.record(state.text, state.words, sessionSettings(), sends.get())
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
        writer.record(state.text, words ?: state.words, sessionSettings(), sends.get())
    }

    /** The choices a session is recorded under, snapshotted into its meta. */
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
        sends.set(meta.sends)
        // The clock a new send is stamped with resumes past the stored words,
        // where a continued recording's recognizer also starts.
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

    /**
     * Publishes the block's loudness for the stroke, in four sub-blocks so the
     * ribbon moves at 40 Hz instead of stepping once per 100 ms chunk.
     */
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
     * re-armed there, so the next utterance can fire again.
     *
     * Returns the text the screen should show, with any removed trigger
     * stripped.
     */
    private fun publishRecognition(recognition: Recognition): Published {
        val tick = commandState.tick(commandPrefs.load(), recognition.segment)
        commandState = tick.state
        segmentGate.observe(tick.segment, DongleKeeper.current()?.isLinked() == true)
        latestSegment = tick.segment
        if (recognition.endpoint) {
            if (tick.segment.isNotEmpty()) {
                // An offline window carries the eligibility it fixed at its
                // start; a streaming segment reads the gate the service owns.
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

    /**
     * One recognition step's published state: the display, the word timeline
     * that matches the display after the trigger strip, and the index a
     * diarization pass carries back.
     */
    private class Published(
        val display: String,
        val words: List<RecognizedWord>,
        val segmentIndex: Long,
    )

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
        val words = engine?.labelSegment(index, runs)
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
        val words = engine?.labelLive(run) ?: return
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

    // --- batch transcription ----------------------------------------------

    /**
     * Batch-transcribes the stored session [sessionId] with the installed
     * offline model [modelId], on its own worker and behind a foreground
     * notification. Refused while listening or while another batch runs, so
     * the live engine is never touched; [ACTION_TRANSCRIBE_CANCEL] stops the
     * walk between windows. The joined text lands on the bus for the Sessions
     * screen, which offers Copy and Send.
     */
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
        // The file is fed to the same segmenter the live engine uses, in the
        // same chunk size, so the batch text is the per-segment run's.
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
        // The pass still runs if the platform refuses the foreground; it just
        // loses its kill protection while the app is backgrounded.
        runCatching { startTranscribeForeground(getString(R.string.notification_transcribing)) }
            .onFailure { logWarn("transcribe: foreground refused", it) }
        // The device hint is the same one a live offline dictation would use,
        // so a multilingual Whisper cannot flip language on a short window.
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

    /** Asks the running batch pass to stop at the next window. */
    private fun cancelTranscribe() {
        if (!DictationBus.state.transcribing && transcribeThread == null) {
            return
        }
        transcribeCancelled = true
        logInfo("transcribe: cancel requested")
    }

    /** The batch pass's foreground notification, with its own Cancel action. */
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
        // The live ring shares the word timeline; a carried restart moved the
        // session clock past zero, so it starts where the transcript resumes.
        diarization?.setLiveOrigin(engine?.sessionSeconds() ?: 0f)
        diarization?.let {
            logInfo(
                "diarization: ${bundle.id} enabled, cap ${key.cap}${if (key.live) ", live" else ""}" +
                    if (key.separate) ", separate overlaps" else "",
            )
        }
    }

    /**
     * The optional separator the current preferences ask for, or null when the
     * switch is off, this build carries no shim, the catalog has no entry or
     * its model is not installed. Dictation continues without it in every
     * case; the reason is logged once.
     */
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

    /**
     * Appends one send to the session timeline at the live clock, publishes it
     * and saves the open meta. Called on the sender thread, the phase's one
     * writer, so the meta stays atomic.
     */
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

    /** Records the screen's refused keycap or command as NO_LINK, in order. */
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
        // A segment that began while the link was down is transcript-only.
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

    /**
     * Sends one registry chord through the live session. Called on the
     * service's main thread; the blocking write goes on the sender thread so it
     * serializes with the segment sends. A reject or a dropped link is logged,
     * never thrown at the caller.
     */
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
            // The session predates the current link or layouts (it can be
            // built from the link callback before the worker resolves the
            // device); rebuild it rather than write into a closed link or type
            // the wrong tables' strokes.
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
        // The link is the keeper's, not the session's, so a failure leaves it
        // for the next session.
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
