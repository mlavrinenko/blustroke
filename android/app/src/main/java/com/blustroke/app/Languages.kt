package com.blustroke.app

import android.content.res.AssetManager

/**
 * A language a model can recognize, as a BCP-47 primary tag (`en`, `ru`, `zh`,
 * `yue`). The tag is the machine identity: profiles will store one and an
 * engine config will carry it. The display name is [LanguageCatalog]'s job, so
 * adding a language never means editing code.
 */
@JvmInline
value class Language private constructor(val tag: String) {
    companion object {
        /** Parses [tag], trimming and lowercasing it; rejects a blank tag. */
        fun parse(tag: String): Language {
            val normalized = tag.trim().lowercase()
            require(normalized.isNotEmpty()) { "empty language tag" }
            return Language(normalized)
        }
    }
}

/**
 * What one model recognizes: the [languages] it covers and whether it switches
 * between them inside a single utterance.
 *
 * A focused model covers one language. A multilingual model covers several;
 * [mixing] is true when code-switching is the point (the zh-en zipformer) and
 * false when the model picks one language per utterance (Whisper, SenseVoice).
 */
data class LanguageCoverage(
    val languages: List<Language>,
    val mixing: Boolean,
) {
    init {
        require(languages.isNotEmpty()) { "a model must cover at least one language" }
        require(languages.distinct().size == languages.size) { "duplicate language in coverage" }
    }

    /** True when [language] is one the model recognizes. */
    fun supports(language: Language): Boolean = language in languages
}

/**
 * The tracked `languages.txt` registry: language tag to English display name.
 *
 * The names live in an asset, not a Kotlin `when`, so a catalog entry can name
 * a language the app has never heard of without a code change; [require] makes
 * an unregistered tag a load error rather than a raw tag reaching the screen.
 */
class LanguageCatalog private constructor(private val names: Map<String, String>) {

    /** The display name for [language], falling back to its tag. */
    fun name(language: Language): String = names[language.tag] ?: language.tag

    /** The compact label for a model's coverage, e.g. `Chinese + English`. */
    fun label(coverage: LanguageCoverage): String =
        coverage.languages.joinToString(" + ") { name(it) }

    /** The compact label for an ordered preference list, e.g. `English + Russian`. */
    fun label(languages: List<Language>): String =
        languages.joinToString(" + ") { name(it) }

    /**
     * One sentence on what the model covers and whether it mixes, generated
     * from the coverage so the UI never restates what the catalog cannot check.
     */
    fun note(coverage: LanguageCoverage): String {
        val labels = coverage.languages.joinToString(" and ") { name(it) }
        return when {
            coverage.languages.size == 1 -> "$labels only."
            coverage.mixing -> "Freely mixes $labels in one utterance."
            else -> "$labels, one language per utterance."
        }
    }

    /** Returns [language] when the registry names it; throws otherwise. */
    fun require(language: Language): Language {
        require(names.containsKey(language.tag)) {
            "language '${language.tag}' is not in $ASSET"
        }
        return language
    }

    companion object {
        const val ASSET: String = "languages.txt"

        /** The fallback registry while the asset has not loaded, showing tags. */
        val EMPTY: LanguageCatalog = LanguageCatalog(emptyMap())

        /** Parses the registry; throws on a malformed, blank or duplicate line. */
        fun parse(text: String): LanguageCatalog {
            val names = mutableMapOf<String, String>()
            for (raw in text.lineSequence()) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val space = line.indexOf(' ')
                require(space > 0) { "malformed language catalog line: $line" }
                val tag = Language.parse(line.substring(0, space)).tag
                val name = line.substring(space + 1).trim()
                require(name.isNotEmpty()) { "language '$tag' has no name" }
                require(names.put(tag, name) == null) { "duplicate language '$tag'" }
            }
            require(names.isNotEmpty()) { "language catalog has no entries" }
            return LanguageCatalog(names)
        }

        /** Loads [ASSET] and parses it. */
        fun load(assets: AssetManager): LanguageCatalog =
            assets.open(ASSET).bufferedReader().use { parse(it.readText()) }
    }
}
