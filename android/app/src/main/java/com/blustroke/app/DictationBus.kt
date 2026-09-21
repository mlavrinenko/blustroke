package com.blustroke.app

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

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
        val link: LinkState = LinkState.Idle,
        val message: String = "",
        val metrics: Metrics = Metrics(),
        /**
         * The startup fill, `0..1`, against the duration learned from prior
         * starts; only meaningful in [Phase.STARTING].
         */
        val startingProgress: Float? = null,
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

    /** Applies [block] to the state on the main thread and notifies listeners. */
    fun update(block: (State) -> State) {
        main.post {
            val next = block(state)
            state = next
            for (listener in listeners) {
                listener(next)
            }
        }
    }
}

/**
 * What a session restart carries across. A device or model switch starts a
 * new transcript; a link-only reconnect continues the one on screen, so the
 * words recognized while the link was down do not vanish and the host is not
 * retyped. [words] is the timeline that belongs to [transcript]. The decision
 * is pure so the JVM tests pin it without the service.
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
         * The carry for a restart of [freshLink]: [display] and its [words]
         * survive a link-only reconnect, and are dropped for a device or model
         * switch.
         */
        fun of(
            freshLink: Boolean,
            display: String,
            words: List<RecognizedWord> = emptyList(),
        ): RestartCarry = if (freshLink) RestartCarry(display, words, continues = true) else FRESH
    }
}
