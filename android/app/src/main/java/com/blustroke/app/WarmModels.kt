package com.blustroke.app

/**
 * The recognizers kept warm across Listen sessions.
 *
 * A stopped session used to release its streaming recognizer and second pass,
 * so the next Listen paid the whole model load again. The process now keeps
 * the last built pair: one streaming session keyed by the model, decoding and
 * hotwords, and one second pass keyed by the model and the language hint. A
 * start with a matching key takes the held recognizer without touching the
 * files; a start with a different key releases the old one first, so a model
 * is dropped exactly when the user listens with another, and the process never
 * holds two generations at once. [clear] is the explicit unload behind the
 * Dictate overflow.
 *
 * The [SecondPass] object is held whole: it owns the offline decoder and its
 * single decode worker, and the slot must not close it while it is warm, or a
 * later reuse would decode on a released decoder.
 */
internal object WarmModels {
    /** What a streaming session was built from; any change needs a rebuild. */
    data class StreamingKey(
        val modelId: String,
        val decoding: DecodingMode,
        val hotwords: List<Hotword>,
        val cap: SegmentCap,
    )

    /** What a second pass was built from; [languageTag] is the device's first. */
    data class SecondPassKey(
        val modelId: String,
        val languageTag: String?,
        val cap: SegmentCap,
    )

    /**
     * What the diarizer was built from; the cap is baked into its speaker book
     * and [live] picks whether the provisional layer runs, so toggling either
     * rebuilds rather than reusing a pass with the old setting. [segmentCap]
     * sizes its fallback segment buffer the same way, and [separate] whether
     * the separator model is held beside the diarizer.
     */
    data class DiarizationKey(
        val modelId: String,
        val cap: Int,
        val live: Boolean,
        val segmentCap: SegmentCap,
        val separate: Boolean,
    )

    private val streaming = WarmSlot<SherpaSession> { it.release() }
    private val secondPass = WarmSlot<SecondPass> { it.close() }
    private val diarization = WarmSlot<DiarizationPass> { it.close() }

    /** The held session when [key] matches, else null after releasing a mismatch. */
    fun takeStreaming(key: StreamingKey): SherpaSession? = streaming.take(key)

    /** Holds [session] for the next Listen with the same [key]. */
    fun holdStreaming(
        key: StreamingKey,
        session: SherpaSession,
    ) {
        streaming.hold(key, session)
    }

    /** The held second pass when [key] matches, else null after closing a mismatch. */
    fun takeSecondPass(key: SecondPassKey): SecondPass? = secondPass.take(key)

    /** Holds [pass] for the next Listen with the same [key]. */
    fun holdSecondPass(
        key: SecondPassKey,
        pass: SecondPass,
    ) {
        secondPass.hold(key, pass)
    }

    /** The held diarizer when [key] matches, else null after closing a mismatch. */
    fun takeDiarization(key: DiarizationKey): DiarizationPass? = diarization.take(key)

    /** Holds [pass] for the next Listen with the same [key]. */
    fun holdDiarization(
        key: DiarizationKey,
        pass: DiarizationPass,
    ) {
        diarization.hold(key, pass)
    }

    /** Whether anything is held, for the unload control. */
    fun held(): Boolean = streaming.held() || secondPass.held() || diarization.held()

    /** Releases everything held; true when there was something to release. */
    fun clear(): Boolean {
        val hadStreaming = streaming.clear()
        val hadSecondPass = secondPass.clear()
        val hadDiarization = diarization.clear()
        return hadStreaming || hadSecondPass || hadDiarization
    }
}

/**
 * One warm value under one key. A [take] miss releases the mismatched value
 * before returning null, so the caller rebuilds while nothing is carried
 * across; [hold] and [clear] release outside the lock, because freeing a
 * native model can take a moment and must not block the other callers.
 */
internal class WarmSlot<T : Any>(
    private val release: (T) -> Unit,
) {
    private val lock = Any()
    private var held: Pair<Any, T>? = null

    /** Returns the held value when [key] matches, else null after releasing it. */
    fun take(key: Any): T? {
        val taken = detach() ?: return null
        if (taken.first == key) {
            return taken.second
        }
        releaseQuietly(taken.second)
        return null
    }

    /** Stores [value] under [key], releasing whatever was held before it. */
    fun hold(
        key: Any,
        value: T,
    ) {
        val previous =
            synchronized(lock) {
                val current = held
                held = key to value
                current
            }
        previous?.let { releaseQuietly(it.second) }
    }

    /** Releases and drops the held value; true when there was one. */
    fun clear(): Boolean {
        val current = detach() ?: return false
        releaseQuietly(current.second)
        return true
    }

    /** Whether a value is held. */
    fun held(): Boolean =
        synchronized(lock) {
            held != null
        }

    private fun detach(): Pair<Any, T>? =
        synchronized(lock) {
            val current = held
            held = null
            current
        }

    /** A release that fails must not strand the slot or crash the caller. */
    private fun releaseQuietly(value: T) {
        runCatching { release(value) }
    }
}
