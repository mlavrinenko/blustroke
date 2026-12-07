package com.blustroke.app

import android.content.Context

/**
 * How a diarized transcript is exported.
 */
enum class DiarizationFormat(
    val token: String,
) {
    TEXT("text"),
    JSON("json"),
    ;

    companion object {
        /** The format [token] names, or [TEXT] when it names none. */
        fun parse(token: String?): DiarizationFormat = entries.firstOrNull { it.token == token } ?: TEXT
    }
}

/** The fewest speakers the diarizer accepts; one voice needs no diarization. */
const val MIN_SPEAKERS: Int = 2

/** The most speakers the diarizer accepts and the palette has colours for. */
const val MAX_SPEAKERS: Int = 8

/**
 * The share of the currently available RAM the dictation stack may plan into.
 */
const val RAM_BUDGET_PERCENT: Long = 75

fun estimatedDiarizationRssMb(
    active: ModelEntry?,
    bundle: DiarizationBundle?,
): Int = (active?.memoryMb ?: 0) + (bundle?.memoryMb ?: 0)

fun diarizationFits(
    estimatedMb: Int,
    availableMb: Long,
): Boolean = estimatedMb <= availableMb * RAM_BUDGET_PERCENT / 100

/** Bytes in a mebibyte, the unit the RAM gates and the catalog figures share. */
private const val MB = 1024L * 1024L

fun floatCopyMb(sampleCount: Long): Int = ((sampleCount * 4 + MB - 1) / MB).toInt()

fun wholeSessionFitsRam(
    sampleCount: Long,
    engineMb: Int,
    availableMb: Long,
    heapMb: Long,
): Boolean {
    val copyMb = floatCopyMb(sampleCount)
    return diarizationFits(engineMb + copyMb, availableMb) && copyMb <= heapMb / 4
}

fun resolveDiarization(
    bundles: List<DiarizationBundle>,
    chosenId: String?,
): DiarizationBundle? =
    bundles.firstOrNull { it.id == chosenId }
        ?: bundles.firstOrNull { it.isDefault }
        ?: bundles.firstOrNull()

class DiarizationPrefs(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("blustroke", Context.MODE_PRIVATE)

    fun enabled(): Boolean = prefs.getBoolean(KEY_ENABLED, false)

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    /** The speaker cap, clamped to [MIN_SPEAKERS]..[MAX_SPEAKERS]. */
    fun cap(): Int = prefs.getInt(KEY_CAP, MAX_SPEAKERS).coerceIn(MIN_SPEAKERS, MAX_SPEAKERS)

    fun setCap(cap: Int) {
        prefs.edit().putInt(KEY_CAP, cap.coerceIn(MIN_SPEAKERS, MAX_SPEAKERS)).apply()
    }

    fun liveColors(): Boolean = prefs.getBoolean(KEY_LIVE, true)

    fun setLiveColors(live: Boolean) {
        prefs.edit().putBoolean(KEY_LIVE, live).apply()
    }

    fun separateOverlap(): Boolean = prefs.getBoolean(KEY_SEPARATE, false)

    fun setSeparateOverlap(separate: Boolean) {
        prefs.edit().putBoolean(KEY_SEPARATE, separate).apply()
    }

    /** The `#RRGGBB` override for speaker [slot] (0-based), or null. */
    fun color(slot: Int): String? {
        require(slot in 0 until MAX_SPEAKERS) { "speaker slot out of range: $slot" }
        return prefs.getString(colorKey(slot), null)
    }

    fun setColor(
        slot: Int,
        hex: String?,
    ) {
        require(slot in 0 until MAX_SPEAKERS) { "speaker slot out of range: $slot" }
        val edit = prefs.edit()
        if (hex == null) edit.remove(colorKey(slot)) else edit.putString(colorKey(slot), hex)
        edit.apply()
    }

    fun format(): DiarizationFormat = DiarizationFormat.parse(prefs.getString(KEY_FORMAT, null))

    fun setFormat(format: DiarizationFormat) {
        prefs.edit().putString(KEY_FORMAT, format.token).apply()
    }

    /** The chosen bundle id, or null while the catalog's default applies. */
    fun bundleId(): String? = prefs.getString(KEY_BUNDLE, null)

    fun setBundleId(id: String?) {
        val edit = prefs.edit()
        if (id == null) edit.remove(KEY_BUNDLE) else edit.putString(KEY_BUNDLE, id)
        edit.apply()
    }

    private companion object {
        const val KEY_ENABLED = "diarization_enabled"
        const val KEY_CAP = "diarization_speakers"
        const val KEY_LIVE = "diarization_live"
        const val KEY_SEPARATE = "diarization_separate"
        const val KEY_FORMAT = "diarization_format"
        const val KEY_BUNDLE = "diarization_bundle"

        fun colorKey(slot: Int) = "diarization_color_$slot"
    }
}
