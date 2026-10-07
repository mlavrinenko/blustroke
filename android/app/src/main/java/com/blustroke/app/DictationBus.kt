package com.blustroke.app

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The session the transcript belongs to, published by [DictationService]. It
 * survives the service a pause takes down, so the screen can still name the
 * session and show its age. [id] is null with recordings off; [name] is null
 * for an unnamed session, which the screen then dates.
 */
data class SessionRef(
    val id: String?,
    val name: String?,
    val startedMillis: Long,
)

/**
 * Observable dictation state shared by [DictationService] and the screen.
 *
 * Updates are posted to the main thread and listeners are invoked there, so a
 * listener can touch views directly. This is the whole glue: no AndroidX, no
 * binder, no state library.
 */
object DictationBus {
    /** What the service is doing. */
    enum class Phase {
        /** Not listening. */
        IDLE,

        /** Starting: the service is up, the recognizer is still loading. */
        STARTING,

        /** Microphone and recognizer are running. */
        LISTENING,

        /**
         * The mic is released but the session lives on: the link, the
         * transcript, the words and the recording binding stay on screen, and
         * only New resets. The service may be gone; Resume restarts it and
         * appends to the same recording.
         */
        PAUSED,

        /** The service failed to start (e.g. missing model). */
        ERROR,
    }

    /**
     * Live engine metrics published by [DictationService] while a session is
     * running. Zero means "not measured yet"; the screen renders those as "—".
     */
    data class Metrics(
        val rtf: Double = 0.0,
        val peakRssMb: Double = 0.0,
        val partialLatencyMs: Double = 0.0,
    )

    /** A snapshot of everything the screen renders. */
    data class State(
        val phase: Phase = Phase.IDLE,
        val text: String = "",
        /**
         * The word timeline behind [text], one entry per word, in the same
         * order and in the recognizer's raw case; empty when the engine gave
         * none. Consumers match against [text] case-insensitively.
         */
        val words: List<RecognizedWord> = emptyList(),
        /**
         * The keystrokes sent in this session, in call order; the meta's
         * `sends` array. A send with no link still lands here as NO_LINK.
         */
        val sends: List<SendEvent> = emptyList(),
        /**
         * The words' session clock, as the service last fed it. A send is
         * stamped with it; a pause freezes it.
         */
        val sessionSeconds: Float = 0f,
        val link: LinkState = LinkState.Idle,
        /**
         * The session the transcript belongs to, or null before one starts.
         * The line over the controls names it and shows its age.
         */
        val session: SessionRef? = null,
        val message: String = "",
        val metrics: Metrics = Metrics(),
        /**
         * The startup fill, `0..1`, against the duration learned from prior
         * starts; only meaningful in [Phase.STARTING].
         */
        val startingProgress: Float? = null,
        /**
         * Audio captured but not yet decoded or typed by an offline engine, in
         * seconds; zero for a streaming engine. The screen shows the backlog
         * while it drains.
         */
        val backlogSeconds: Float = 0f,
        /**
         * Whether a built recognizer is held warm for the next Listen. The
         * unload control needs this and no live session.
         */
        val modelHeld: Boolean = false,
        /**
         * Whether a whole-session re-diarization is running. The screen shows
         * its progress and refuses a second run while it is set.
         */
        val diarizing: Boolean = false,
        /**
         * How far the windowed re-diarization has read, `0..1`; null while
         * none is running and for the one-pass form, which has no steps to
         * report and shows an indeterminate bar.
         */
        val diarizeProgress: Float? = null,
        /**
         * Whether a stored-session batch transcription is running. The
         * Sessions screen shows its progress and refuses a second run while
         * it is set.
         */
        val transcribing: Boolean = false,
        /** How far the batch pass has read, `0..1`. */
        val transcribeProgress: Float = 0f,
        /**
         * The stored session the batch pass last finished, or null; the
         * result dialog matches it so another session's text never shows.
         */
        val transcribeSession: String? = null,
        /** The model the batch pass last ran with, or null. */
        val transcribeModel: String? = null,
        /** The batch pass's finished text, empty while none or while running. */
        val transcribeText: String = "",
    )

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<(State) -> Unit>()

    @Volatile
    var state: State = State()
        private set

    /** Registers [listener], returning the current state for the first render. */
    fun addListener(listener: (State) -> Unit): State {
        listeners.add(listener)
        return state
    }

    /** Unregisters [listener]. */
    fun removeListener(listener: (State) -> Unit) {
        listeners.remove(listener)
    }

    /**
     * Applies [block] to the state and notifies listeners. Called on the main
     * thread it runs inline, so a caller can append and read back a list — the
     * send ledger — without racing its own post; called off it, it posts.
     */
    fun update(block: (State) -> State) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            apply(block)
        } else {
            main.post { apply(block) }
        }
    }

    private fun apply(block: (State) -> State) {
        val next = block(state)
        state = next
        for (listener in listeners) {
            listener(next)
        }
    }
}

/**
 * What a session restart carries across. A device or model switch starts a
 * new transcript; a recognizer-only rebuild (a decoding or hotword change)
 * continues the one on screen, so the host is not retyped. [words] is the
 * timeline that belongs to [transcript]. The decision is pure so the JVM tests
 * pin it without the service.
 */
data class RestartCarry(
    val transcript: String,
    val words: List<RecognizedWord> = emptyList(),
    val continues: Boolean,
) {
    companion object {
        /** A fresh transcript: the rebuilt recognizer starts empty. */
        val FRESH = RestartCarry("", continues = false)

        /**
         * The carry for a restart of [carryTranscript]: [display] and its
         * [words] survive a recognizer-only rebuild, and are dropped for a
         * device or model switch.
         */
        fun of(
            carryTranscript: Boolean,
            display: String,
            words: List<RecognizedWord> = emptyList(),
        ): RestartCarry = if (carryTranscript) RestartCarry(display, words, continues = true) else FRESH

        /**
         * The base a start seeds from: an explicit carry first, then the
         * paused screen's live transcript, then the stored session. A pause
         * keeps the bus text exactly as the user saw it, so it beats the last
         * saved meta; a cold start has no live text and reads the store. The
         * choice is pure so the JVM tests pin it without the service.
         */
        fun resume(
            explicit: RestartCarry,
            paused: Boolean,
            liveText: String,
            liveWords: List<RecognizedWord> = emptyList(),
            stored: RestartCarry? = null,
        ): RestartCarry =
            when {
                explicit.transcript.isNotEmpty() -> explicit
                paused && liveText.isNotEmpty() -> RestartCarry(liveText, liveWords, continues = true)
                stored != null -> stored
                else -> explicit
            }
    }
}
