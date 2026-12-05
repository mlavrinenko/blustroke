package com.blustroke.app

/**
 * The recognizers kept warm across Listen sessions.
 *
 * A stopped session used to release its streaming recognizer and diarizer, so
 * the next Listen paid the whole model load again. The process now keeps the
 * last built pair: one engine — a streaming session keyed by the model,
 * decoding and hotwords, or an offline engine keyed by the model, language
 * hint and cap — and one diarization pass keyed by its engine and tuning. A start
 * with a matching key takes the held recognizer without touching the files; a
 * start with a different key releases the old one first, so a model is dropped
 * exactly when the user listens with another, and the process never holds two
 * generations at once. [clear] is the explicit unload behind the Dictate
 * overflow.
 */
internal object WarmModels {
    /**
     * What a streaming session was built from; any change needs a rebuild. The
     * locale is the language a multilingual NeMo transducer stream was told to
     * decode, so a device switch rebuilds rather than reusing the old stream.
     */
    data class StreamingKey(
        val modelId: String,
        val decoding: DecodingMode,
        val hotwords: List<Hotword>,
        val cap: SegmentCap,
        val locale: String?,
    )

    /**
     * What an offline engine was built from: the model, the device language
     * hint its Whisper entry takes, the segment cap baked into its segmenter,
     * and the decoding method baked into its recognizer. The link and audio
     * bindings are per session and rebound by [OfflineEngineSession.begin], so
     * they are not part of the key.
     */
    data class OfflineKey(
        val modelId: String,
        val languageTag: String?,
        val cap: SegmentCap,
        val decoding: DecodingMode,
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
    private val offline = WarmSlot<OfflineEngineSession> { it.release() }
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

    /** The held offline engine when [key] matches, else null after releasing a mismatch. */
    fun takeOffline(key: OfflineKey): OfflineEngineSession? = offline.take(key)

    /** Holds [engine] for the next Listen with the same [key]. */
    fun holdOffline(
        key: OfflineKey,
        engine: OfflineEngineSession,
    ) {
        offline.hold(key, engine)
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
    fun held(): Boolean = streaming.held() || offline.held() || diarization.held()

    /** Releases everything held; true when there was something to release. */
    fun clear(): Boolean {
        val hadStreaming = streaming.clear()
        val hadOffline = offline.clear()
        val hadDiarization = diarization.clear()
        return hadStreaming || hadOffline || hadDiarization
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
