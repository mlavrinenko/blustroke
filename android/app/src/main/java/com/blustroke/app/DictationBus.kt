package com.blustroke.app

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The session the transcript belongs to, published by [DictationService].
 */
data class SessionRef(
    val id: String?,
    val name: String?,
    val startedMillis: Long,
)

object DictationBus {
    /** What the service is doing. */
    enum class Phase {
        /** Not listening. */
        IDLE,

        /** Starting: the service is up, the recognizer is still loading. */
        STARTING,

        /** Microphone and recognizer are running. */
        LISTENING,

        PAUSED,

        /** The service failed to start (e.g. missing model). */
        ERROR,
    }

    data class Metrics(
        val rtf: Double = 0.0,
        val peakRssMb: Double = 0.0,
        val partialLatencyMs: Double = 0.0,
    )

    /** A snapshot of everything the screen renders. */
    data class State(
        val phase: Phase = Phase.IDLE,
        val text: String = "",
        val words: List<RecognizedWord> = emptyList(),
        val sends: List<SendEvent> = emptyList(),
        val sessionSeconds: Float = 0f,
        val link: LinkState = LinkState.Idle,
        val session: SessionRef? = null,
        val message: String = "",
        val metrics: Metrics = Metrics(),
        val startingProgress: Float? = null,
        val backlogSeconds: Float = 0f,
        val modelHeld: Boolean = false,
        val diarizing: Boolean = false,
        val diarizeProgress: Float? = null,
        val transcribing: Boolean = false,
        /** How far the batch pass has read, `0..1`. */
        val transcribeProgress: Float = 0f,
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

data class RestartCarry(
    val transcript: String,
    val words: List<RecognizedWord> = emptyList(),
    val continues: Boolean,
) {
    companion object {
        /** A fresh transcript: the rebuilt recognizer starts empty. */
        val FRESH = RestartCarry("", continues = false)

        fun of(
            carryTranscript: Boolean,
            display: String,
            words: List<RecognizedWord> = emptyList(),
        ): RestartCarry = if (carryTranscript) RestartCarry(display, words, continues = true) else FRESH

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
