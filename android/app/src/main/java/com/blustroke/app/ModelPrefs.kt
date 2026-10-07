package com.blustroke.app

import android.content.Context

/**
 * How the streaming recognizer decodes. [GREEDY] is one best path at every
 * step and the app's shipped default; [BEAM] weighs several hypotheses
 * (`modified_beam_search`), which only a transducer family can do. Stored as
 * its [token], so an unknown or absent value falls back to greedy.
 */
enum class DecodingMode(
    val token: String,
) {
    GREEDY("greedy"),
    BEAM("beam"),
    ;

    companion object {
        /** The mode [token] names, or greedy when it names none. */
        fun parse(token: String?): DecodingMode = entries.firstOrNull { it.token == token } ?: GREEDY
    }
}

/**
 * Persists the global model choices across app restarts: which catalog entry
 * is the live recognizer, how it decodes and the segment cap. None belongs to
 * a device — the Models screen binds the active model to a device at
 * activation time — so one store carries them all.
 */
interface ModelChoice {
    fun activeId(): String?

    fun setActiveId(id: String?)

    fun decoding(): DecodingMode

    fun setDecoding(mode: DecodingMode)

    fun segmentCap(): SegmentCap

    fun setSegmentCap(cap: SegmentCap)
}

/** A [ModelChoice] over the app's default [android.content.SharedPreferences]. */
class ModelPrefs(
    context: Context,
) : ModelChoice {
    private val prefs = context.getSharedPreferences("blustroke", Context.MODE_PRIVATE)

    override fun activeId(): String? = prefs.getString(KEY_ACTIVE, null)

    override fun setActiveId(id: String?) {
        prefs.edit().putString(KEY_ACTIVE, id).apply()
    }

    override fun decoding(): DecodingMode = DecodingMode.parse(prefs.getString(KEY_DECODING, null))

    override fun setDecoding(mode: DecodingMode) {
        prefs.edit().putString(KEY_DECODING, mode.token).apply()
    }

    override fun segmentCap(): SegmentCap = SegmentCap.parse(prefs.getString(KEY_SEGMENT_CAP, null))

    override fun setSegmentCap(cap: SegmentCap) {
        prefs.edit().putString(KEY_SEGMENT_CAP, cap.token).apply()
    }

    private companion object {
        const val KEY_ACTIVE = "active_model"
        const val KEY_DECODING = "decoding_method"
        const val KEY_SEGMENT_CAP = "segment_cap"
    }
}
