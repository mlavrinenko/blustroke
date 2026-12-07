package com.blustroke.app

/**
 * Puts recognized text into natural sentence case.
 */
object CaseNormalizer {
    /** The standalone word `i` and the contractions that continue it. */
    private val CONTRACTIONS =
        listOf(
            "'m",
            "'ve",
            "'ll",
            "'d",
            "\u2019m",
            "\u2019ve",
            "\u2019ll",
            "\u2019d",
        )

    /** Returns [text] in sentence case, preserving every space and character. */
    fun normalize(text: String): String {
        if (text.isEmpty()) return text
        val lower = text.lowercase()
        val out = StringBuilder(lower.length)
        var sentenceStart = true
        for (index in lower.indices) {
            val c = lower[index]
            if (c.isLetter() && sentenceStart) {
                out.append(c.uppercaseChar())
                sentenceStart = false
            } else if (c == 'i' && isPronoun(lower, index)) {
                out.append('I')
            } else {
                out.append(c)
                if (c == '\n') {
                    sentenceStart = true
                }
            }
            if (c == '.' || c == '?' || c == '!' || c == '。' || c == '！' || c == '？') {
                sentenceStart = true
            }
        }
        return out.toString()
    }

    private fun isPronoun(
        text: String,
        index: Int,
    ): Boolean {
        if (index > 0 && text[index - 1].isLetterOrDigit()) return false
        if (index + 1 >= text.length) return true
        val next = text[index + 1]
        if (next == '\'' || next == '\u2019') {
            val contraction =
                CONTRACTIONS.firstOrNull { text.startsWith(it, index + 1) }
                    ?: return false
            val after = index + 1 + contraction.length
            return after >= text.length || !text[after].isLetterOrDigit()
        }
        return !next.isLetterOrDigit()
    }
}
