package com.blustroke.app

import android.Manifest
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
import android.os.SystemClock
import android.util.Log
import com.blustroke.app.ui.keys.KeyRegistryPrefs
import com.blustroke.proto.Mods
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
 */
class DictationService : Service() {

    companion object {
        const val TAG = "BlustrokeService"

        const val ACTION_START = "com.blustroke.app.action.START"
        const val ACTION_STOP = "com.blustroke.app.action.STOP"

        /** Sends one registry chord through the live link, instead of typing. */
        const val ACTION_SEND_KEY = "com.blustroke.app.action.SEND_KEY"
        const val EXTRA_MODS = "mods"
        const val EXTRA_SCANCODE = "scancode"

        /** Clears the app transcript and the dongle's shadow, without stopping. */
        const val ACTION_CLEAR = "com.blustroke.app.action.CLEAR"

        private const val CHANNEL_ID = "dictation"
        private const val NOTIFICATION_ID = 1
        private const val CHUNK_SAMPLES = SherpaSession.SAMPLE_RATE / 10

        /** How often to sample peak RSS; a file read per chunk would be waste. */
        private const val RSS_INTERVAL_NANOS = 1_000_000_000L
    }

    private var worker: Thread? = null
    private var senderThread: HandlerThread? = null
    private var sender: Handler? = null

    /** The registry the send path checks; read fresh so an edit is never stale. */
    private val registryPrefs by lazy { KeyRegistryPrefs(this) }

    @Volatile
    private var link: DongleLink? = null

    @Volatile
    private var linkSession: LinkSession? = null

    @Volatile
    private var sherpa: SherpaSession? = null

    @Volatile
    private var record: AudioRecord? = null

    @Volatile
    private var listening = false

    /** The in-progress segment, updated by the recognizer and typed on send. */
    @Volatile
    private var latestSegment = ""

    /** Segments the recognizer already closed, waiting to be typed and reset. */
    private val finalizedSegments = ConcurrentLinkedQueue<String>()

    private var sessionStarted = false
    private val sendPending = AtomicBoolean(false)

    /** Bumped by Clear; the worker resets the recognizer when it sees a new value. */
    private val clearEpoch = AtomicInteger(0)

    /** The last clear epoch the worker has applied; worker thread only. */
    private var appliedClearEpoch = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopListening()
            ACTION_CLEAR -> clearSession()
            ACTION_SEND_KEY -> sendChord(intent)
            else -> startListening()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopListening()
        super.onDestroy()
    }

    // --- lifecycle --------------------------------------------------------

    private fun startListening() {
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
        startForegroundCompat(getString(R.string.notification_starting))
        DictationBus.update {
            it.copy(
                phase = DictationBus.Phase.STARTING,
                text = "",
                message = "",
                metrics = DictationBus.Metrics(),
            )
        }
        val thread = HandlerThread("blustroke-sender").also { it.start() }
        senderThread = thread
        sender = Handler(thread.looper)
        worker = Thread { runSession() }.also { it.start() }
    }

    private fun stopListening() {
        if (!listening) {
            stopForeground(STOP_FOREGROUND_REMOVE)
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
        sessionStarted = false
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
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // --- clear ------------------------------------------------------------

    /**
     * Clears the app transcript and the dongle's typing shadow without stopping
     * dictation. The recognizer is reset on the worker (via [clearEpoch]) so the
     * next utterance starts at an empty transcript; the sender thread releases
     * every held key, resets the shadow and drops a queued segment, so an
     * abandoned utterance is never typed after the clear. Text already on the
     * host is left alone: `Reset` clears only the dongle's shadow.
     */
    private fun clearSession() {
        clearEpoch.incrementAndGet()
        DictationBus.update { it.copy(text = "") }
        val handler = sender
        if (handler == null) {
            if (!listening) stopSelf()
            return
        }
        handler.post {
            latestSegment = ""
            finalizedSegments.clear()
            val current = ensureSession()
            if (current == null) {
                logWarn("clear: link is not ready")
            } else {
                runCatching { current.clear() }.onFailure { logWarn("clear failed", it) }
            }
        }
    }

    // --- worker -----------------------------------------------------------

    private fun runSession() {
        try {
            connectLink()
            val base = getExternalFilesDir(null) ?: filesDir
            val catalog = ModelCatalog.load(assets)
            ModelSelection.migrateLegacy(base, catalog)
            val active = ModelSelection.resolve(catalog, ModelPrefs(this).activeId())
            val dir = ModelSelection.modelDir(base, active.id)
            logInfo("model ${active.id} (${active.mode.label})")
            val missing = ModelStore.absent(dir, active.files)
            if (missing.isNotEmpty()) {
                fail("Model files missing: ${missing.joinToString()}")
                return
            }
            val session = SherpaSession.build(dir, active.files) { logInfo(it) }
            sherpa = session
            DictationBus.update { it.copy(phase = DictationBus.Phase.LISTENING) }
            notifyText(getString(R.string.notification_listening))

            val audio = openRecorder() ?: run {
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
                    DictationBus.update { it.copy(text = "") }
                }
                val chunk = FloatArray(read) { shorts[it] / 32768f }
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
                    DictationBus.update {
                        it.copy(text = recognition.display, metrics = metrics.snapshot(feedEnd))
                    }
                    publishRecognition(recognition)
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "session failed", t)
            LogBus.log(LogLevel.ERROR, "session failed: ${t.message ?: t.javaClass.simpleName}")
            fail(t.message ?: "dictation failed")
        } finally {
            releaseSession()
        }
    }

    private fun releaseSession() {
        val audio = record
        record = null
        runCatching { audio?.stop() }
        runCatching { audio?.release() }
        sherpa?.release()
        sherpa = null
    }

    private fun connectLink() {
        val current = DongleLink(
            this,
            { state -> onLinkState(state) },
            { message -> logInfo(message) },
        )
        link = current
        current.connect()
    }

    private fun onLinkState(state: LinkState) {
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
        val minBuffer = AudioRecord.getMinBufferSize(
            SherpaSession.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val buffer = max(minBuffer, CHUNK_SAMPLES * 2 * 4)
        for (source in intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
        )) {
            val audio = AudioRecord(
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
     * reset, and schedules at most one in-flight send.
     *
     * On an endpoint the closed segment is queued before [latestSegment] is
     * cleared, so a send that runs after the endpoint types the segment and
     * resets the shadow before it types anything newer.
     */
    private fun publishRecognition(recognition: Recognition) {
        latestSegment = recognition.segment
        if (recognition.endpoint) {
            if (recognition.segment.isNotEmpty()) {
                finalizedSegments.add(recognition.segment)
            }
            latestSegment = ""
        }
        scheduleSend()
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
        val session = ensureSession() ?: return
        runCatching {
            while (true) {
                val segment = finalizedSegments.poll() ?: break
                session.update(segment)
                session.commit()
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
        if (mods == null || !registryPrefs.load().containsUsage(scancode)) {
            logWarn("chord refused: mods=$bits scancode=$scancode")
            return
        }
        val handler = sender ?: run {
            logWarn("chord dropped: sender thread is not up")
            return
        }
        handler.post {
            val session = ensureSession() ?: run {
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
        if (session == null) {
            session = LinkSession(
                current,
                { registryPrefs.load().containsUsage(it) },
            ) { message -> logError(message) }
            linkSession = session
        }
        if (!sessionStarted) {
            session.start()
            sessionStarted = true
        }
        return session
    }

    // --- notification -----------------------------------------------------

    private fun createChannel() {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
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
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, DictationService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stopAction = Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_mic),
            getString(R.string.stop),
            stop,
        ).build()
        return Notification.Builder(this, CHANNEL_ID)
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
        DictationBus.update {
            it.copy(phase = DictationBus.Phase.ERROR, message = message)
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

    private fun logWarn(message: String, t: Throwable? = null) {
        if (t != null) Log.w(TAG, message, t) else Log.w(TAG, message)
        LogBus.log(LogLevel.WARN, message)
    }

    private fun logError(message: String) {
        Log.e(TAG, message)
        LogBus.log(LogLevel.ERROR, message)
    }
}
