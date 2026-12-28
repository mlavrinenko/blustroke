package com.blustroke.app

/**
 * The recognizers kept warm across Listen sessions.
 */
internal object WarmModels {
    data class StreamingKey(
        val modelId: String,
        val decoding: DecodingMode,
        val hotwords: List<Hotword>,
        val cap: SegmentCap,
        val locale: String?,
    )

    data class OfflineKey(
        val modelId: String,
        val languageTag: String?,
        val cap: SegmentCap,
        val decoding: DecodingMode,
    )

    data class DiarizationKey(
        val modelId: String,
        val cap: Int,
        val live: Boolean,
        val segmentCap: SegmentCap,
        val separate: Boolean,
    )

    private val streaming = WarmSlot<EngineSession> { it.release() }
    private val offline = WarmSlot<OfflineEngineSession> { it.release() }
    private val diarization = WarmSlot<DiarizationPass> { it.close() }

    /** The held session when [key] matches, else null after releasing a mismatch. */
    fun takeStreaming(key: StreamingKey): EngineSession? = streaming.take(key)

    /** Holds [session] for the next Listen with the same [key]. */
    fun holdStreaming(
        key: StreamingKey,
        session: EngineSession,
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
