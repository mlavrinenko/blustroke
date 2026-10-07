package com.blustroke.app

import android.content.Context

/**
 * How a diarized transcript is exported. Stored as its [token], so an unknown
 * or absent value falls back to plain speaker-labelled text; the serializer
 * registry behind the token is what a future format joins.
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
 * The share of the currently available RAM the dictation stack may plan
 * into. The rest stays for the OS, the audio path and Compose; a device whose
 * remaining memory cannot carry the estimate is refused rather than allowed
 * to degrade into an out-of-memory kill mid-dictation.
 */
const val RAM_BUDGET_PERCENT: Long = 75

/**
 * The estimated resident set of the whole dictation stack: the live
 * recognizer, the second pass when one is chosen and the diarization bundle.
 *
 * The catalog figures are peak-RSS measurements of the app with that model
 * resident, so summing them counts the shared baseline (Compose, the link,
 * the service) more than once. The gate is deliberately conservative: it may
 * refuse a device that would in fact fit, never the reverse.
 */
fun estimatedDiarizationRssMb(
    active: ModelEntry?,
    secondPass: ModelEntry?,
    bundle: DiarizationBundle?,
): Int = (active?.memoryMb ?: 0) + (secondPass?.memoryMb ?: 0) + (bundle?.memoryMb ?: 0)

/**
 * True when [estimatedMb] fits inside [RAM_BUDGET_PERCENT] of the
 * [availableMb] the device reports. An unreadable available figure is zero,
 * which refuses every non-empty stack; that is the intended failure mode.
 */
fun diarizationFits(
    estimatedMb: Int,
    availableMb: Long,
): Boolean = estimatedMb <= availableMb * RAM_BUDGET_PERCENT / 100

/** Bytes in a mebibyte, the unit the RAM gates and the catalog figures share. */
private const val MB = 1024L * 1024L

/**
 * The float copy of [sampleCount] 16-bit samples: four bytes each, rounded
 * up to a whole MB so the gate never under-counts the heap it will hold.
 */
fun floatCopyMb(sampleCount: Long): Int = ((sampleCount * 4 + MB - 1) / MB).toInt()

/**
 * True when a re-diarization may run as one global pass. The copy of the
 * recording is a Java-heap allocation, so it may take at most a quarter of
 * the app's heap class [heapMb]; the engine the pass builds plus the copy
 * must also fit the RAM gate against the device's [availableMb]. A session
 * that does not fit is re-diarized in consecutive windows instead, one held
 * at a time, so its peak does not grow with the recording.
 */
fun wholeSessionFitsRam(
    sampleCount: Long,
    engineMb: Int,
    availableMb: Long,
    heapMb: Long,
): Boolean {
    val copyMb = floatCopyMb(sampleCount)
    return diarizationFits(engineMb + copyMb, availableMb) && copyMb <= heapMb / 4
}

/**
 * The bundle [chosenId] names, else the catalog's default, else the first
 * bundle; null only for an empty catalog. A stored id that no longer exists
 * falls back instead of disabling the feature.
 */
fun resolveDiarization(
    bundles: List<DiarizationBundle>,
    chosenId: String?,
): DiarizationBundle? =
    bundles.firstOrNull { it.id == chosenId }
        ?: bundles.firstOrNull { it.isDefault }
        ?: bundles.firstOrNull()

/**
 * Persists the opt-in diarization choice across app restarts: the master
 * switch, the chosen bundle, the speaker cap, the eight colour overrides and
 * the export format. Off by default — the feature costs a model download and a
 * live RAM budget — and the store is plain SharedPreferences beside the model
 * and theme stores.
 */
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

    /**
     * Whether the live provisional layer runs: words in the in-progress
     * segment get a speaker within a couple of seconds. On by default beside
     * the mode; off restores the first-release behaviour of colours arriving
     * one segment late.
     */
    fun liveColors(): Boolean = prefs.getBoolean(KEY_LIVE, true)

    fun setLiveColors(live: Boolean) {
        prefs.edit().putBoolean(KEY_LIVE, live).apply()
    }

    /**
     * Whether overlapped words are recoloured from separated streams: an
     * offline SepFormer pass on a short patch per overlap, off by default
     * because it costs a model download, ~210 MB of peak RSS and seconds per
     * patch.
     */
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
