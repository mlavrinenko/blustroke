package com.blustroke.app

/** One hotword phrase the recognizer is biased toward, with sherpa-onnx's optional per-phrase boost [score]. */
data class Hotword(
    val phrase: String,
    val score: Float? = null,
) {
    /** The stored form: `Phrase` or `Phrase :2.0`. */
    val stored: String
        get() = if (score == null) phrase else "$phrase :$score"
}

/** Why the editor refused a hotword. */
enum class HotwordError {
    /** The line has no phrase, only blanks or a lone `:score`. */
    EMPTY,

    /** Another phrase in this device's list uppercases to the same words. */
    DUPLICATE,

    /** A colon is present but is not a trailing numeric score. */
    SCORE,

    /** The phrase carries `/` or a control character the store cannot carry. */
    INVALID,
}

/** The plain-language refusal the Settings editor shows. */
val HotwordError.descriptionRes: Int
    get() =
        when (this) {
            HotwordError.EMPTY -> R.string.hotwords_error_empty
            HotwordError.DUPLICATE -> R.string.hotwords_error_duplicate
            HotwordError.SCORE -> R.string.hotwords_error_score
            HotwordError.INVALID -> R.string.hotwords_error_invalid
        }

private val HOTWORD = Regex("""^(.*?)\s*:\s*(\d+(?:\.\d+)?)$""")

fun parseHotword(raw: String): Hotword? {
    val line = raw.trim()
    if (line.isEmpty() || line.any { it.isISOControl() } || '/' in line) return null
    val match = HOTWORD.matchEntire(line)
    val phrase = (match?.groupValues?.get(1) ?: line).trim()
    if (phrase.isEmpty() || ':' in phrase) return null
    val score = match?.groupValues?.get(2)?.toFloatOrNull()
    return Hotword(phrase, score)
}

fun parseHotwords(stored: String?): List<Hotword> {
    if (stored.isNullOrEmpty()) return emptyList()
    val hotwords = mutableListOf<Hotword>()
    for (line in stored.lineSequence()) {
        val hotword = parseHotword(line) ?: continue
        if (hotwords.any { it.phrase.equals(hotword.phrase, ignoreCase = true) }) continue
        hotwords.add(hotword)
    }
    return hotwords
}

/** The stored text: one phrase per line, scores in their `:2.0` form. */
fun encodeHotwords(hotwords: List<Hotword>): String = hotwords.joinToString("\n") { it.stored }

fun hotwordStreamText(hotwords: List<Hotword>): String =
    hotwords.joinToString("/") { hotword ->
        val phrase = hotword.phrase.uppercase()
        if (hotword.score == null) phrase else "$phrase :${hotword.score}"
    }

/** The refusal [raw] earns against [existing], or null when it may be added. */
fun hotwordProblem(
    raw: String,
    existing: List<Hotword>,
): HotwordError? {
    val line = raw.trim()
    if (line.isEmpty()) return HotwordError.EMPTY
    if (line.any { it.isISOControl() } || '/' in line) return HotwordError.INVALID
    val hotword = parseHotword(line) ?: return if (':' in line) HotwordError.SCORE else HotwordError.EMPTY
    if (existing.any { it.phrase.equals(hotword.phrase, ignoreCase = true) }) return HotwordError.DUPLICATE
    return null
}
