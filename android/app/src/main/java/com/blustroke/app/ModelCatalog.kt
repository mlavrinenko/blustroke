package com.blustroke.app

import android.content.res.AssetManager

/**
 * One recognized file from a catalog model entry.
 *
 * [role] is the recognizer's name for the slot (encoder, decoder, joiner,
 * tokens); sherpa-onnx needs to know which file plays which part. [name] is the
 * on-device file name, [sha256] the pinned digest and [url] the HTTPS source.
 */
data class ModelFile(
    val role: String,
    val name: String,
    val sha256: String,
    val url: String,
)

/**
 * How a model's hotwords are encoded: sherpa-onnx's [modelingUnit] and, when
 * the unit needs one, the vocab asset (under `assets/hotwords/`) its
 * sentencepiece encoder reads. A `cjkchar` model splits phrases into
 * characters and needs no vocab, so [asset] is null there; every bpe-style
 * unit needs the file and the [modelSha256]/[modelUrl] pins of the `bpe.model`
 * it was exported from. The app never fetches that model,
 * `just android-hotwords-vocab` does, so the committed asset stays
 * reproducible from the catalog alone. A model without this metadata cannot be
 * biased, which is every CTC model and every 2-pass family.
 */
data class HotwordVocabulary(
    val modelingUnit: String,
    val asset: String? = null,
    val modelSha256: String? = null,
    val modelUrl: String? = null,
)

/** The modeling units sherpa-onnx's hotword encoder understands. */
private val HOTWORD_UNITS = setOf("bpe", "cjkchar", "cjkchar+bpe", "bbpe")

/** How the recognizer consumes the model: live streaming, or a 2-pass rewrite. */
enum class ModelMode(
    val label: String,
) {
    STREAMING("streaming"),
    TWO_PASS("2-pass"),
    ;

    companion object {
        /** Parses the catalog token; throws on an unknown mode. */
        fun parse(token: String): ModelMode =
            when (token) {
                "streaming" -> STREAMING
                "2pass" -> TWO_PASS
                else -> throw IllegalArgumentException("unknown model mode: $token")
            }
    }
}

/**
 * The recognizer family an entry feeds: a streaming family (transducer or CTC,
 * used for live dictation) or an offline family (a 2-pass re-recognizer).
 * The family decides which sherpa config one entry's [ModelFile.role]s build.
 */
enum class ModelFamily(
    val label: String,
) {
    TRANSDUCER("transducer"),
    TONE_CTC("tone-ctc"),
    WHISPER("whisper"),
    MOONSHINE("moonshine"),
    SENSE_VOICE("sense-voice"),
    ;

    /** True when this family recognizes live and can back the Listen toggle. */
    val streaming: Boolean
        get() =
            when (this) {
                TRANSDUCER, TONE_CTC -> true
                WHISPER, MOONSHINE, SENSE_VOICE -> false
            }

    /**
     * True when the family's decoder can run `modified_beam_search`. Only a
     * transducer has the per-token joiner that path needs; T-one's CTC decoder
     * is greedy-only in sherpa-onnx, so a beam choice can never be honored
     * there and the Settings control refuses it.
     */
    val canBeam: Boolean
        get() =
            when (this) {
                TRANSDUCER -> true
                TONE_CTC, WHISPER, MOONSHINE, SENSE_VOICE -> false
            }

    companion object {
        /** Parses the catalog token; throws on an unknown family. */
        fun parse(token: String): ModelFamily =
            when (token) {
                "transducer" -> TRANSDUCER
                "tone-ctc" -> TONE_CTC
                "whisper" -> WHISPER
                "moonshine" -> MOONSHINE
                "sense-voice" -> SENSE_VOICE
                else -> throw IllegalArgumentException("unknown model family: $token")
            }
    }
}

/**
 * One selectable model from the tracked catalog: its identity, what it costs,
 * what it recognizes in [languages], the [files] to fetch, and whether it is
 * the fallback default.
 */
data class ModelEntry(
    val id: String,
    val name: String,
    val sizeMb: Int,
    val mode: ModelMode,
    val family: ModelFamily,
    val languages: LanguageCoverage,
    val rtf: Double,
    val memoryMb: Int,
    val isDefault: Boolean,
    val files: List<ModelFile>,
    val hotwordVocabulary: HotwordVocabulary? = null,
) {
    /** True when this entry can back live dictation rather than a second pass. */
    val isStreaming: Boolean
        get() = mode == ModelMode.STREAMING && family.streaming

    /** True when the live recognizer can be biased toward hotwords. */
    val canBias: Boolean
        get() = family.canBeam && hotwordVocabulary != null
}

/**
 * Parses the tracked catalog asset that both the app and the Android asset
 * recipes read, so the file names, URLs and hashes live in exactly one place.
 *
 * The format is `[model <id>]` sections with `key value` metadata lines,
 * `file <role> <name> <sha256> <url>` lines and, where hotwords are supported,
 * `hotwords <unit> <asset> <sha256> <url>`. Blank lines and lines starting
 * with `#` are ignored; a malformed or unknown line throws.
 */
object ModelCatalog {
    const val ASSET: String = "model-catalog.txt"

    private class Builder(
        val id: String,
    ) {
        var name: String = id
        var sizeMb: Int = 0
        var mode: ModelMode = ModelMode.STREAMING
        var family: ModelFamily = ModelFamily.TRANSDUCER
        var codes: List<Language> = emptyList()
        var mixing: Boolean = false
        var rtf: Double = 0.0
        var memoryMb: Int = 0
        var isDefault: Boolean = false
        var hotwordVocabulary: HotwordVocabulary? = null
        val files: MutableList<ModelFile> = mutableListOf()

        fun build(): ModelEntry {
            require(codes.isNotEmpty()) { "model '$id' declares no languages" }
            return ModelEntry(
                id = id,
                name = name,
                sizeMb = sizeMb,
                mode = mode,
                family = family,
                languages = LanguageCoverage(codes, mixing),
                rtf = rtf,
                memoryMb = memoryMb,
                isDefault = isDefault,
                files = files.toList(),
                hotwordVocabulary = hotwordVocabulary,
            )
        }
    }

    /**
     * Parses [text] into entries; throws if any line is malformed, a model
     * declares no language, or a tag is missing from the [languages] registry.
     */
    fun parse(
        text: String,
        languages: LanguageCatalog,
    ): List<ModelEntry> {
        val entries = mutableListOf<ModelEntry>()
        var current: Builder? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            if (line.startsWith("[model ") && line.endsWith("]")) {
                current?.let { entries.add(it.build()) }
                val id = line.removePrefix("[model ").removeSuffix("]").trim()
                require(id.isNotEmpty()) { "model section without id: $line" }
                current = Builder(id)
                continue
            }
            val builder = current ?: throw IllegalArgumentException("catalog line outside a model: $line")
            val space = line.indexOf(' ')
            require(space > 0) { "malformed model catalog line: $line" }
            val key = line.substring(0, space)
            val rest = line.substring(space + 1).trim()
            when (key) {
                "name" -> {
                    builder.name = rest
                }

                "size" -> {
                    builder.sizeMb = rest.toInt()
                }

                "mode" -> {
                    builder.mode = ModelMode.parse(rest)
                }

                "family" -> {
                    builder.family = ModelFamily.parse(rest)
                }

                "languages" -> {
                    builder.codes =
                        rest
                            .split(Regex("\\s+"))
                            .filter { it.isNotEmpty() }
                            .map { languages.require(Language.parse(it)) }
                }

                "mix" -> {
                    builder.mixing = rest.toBooleanStrict()
                }

                "rtf" -> {
                    builder.rtf = rest.toDouble()
                }

                "memory" -> {
                    builder.memoryMb = rest.toInt()
                }

                "default" -> {
                    builder.isDefault = rest.toBooleanStrict()
                }

                "file" -> {
                    builder.files.add(parseFile(rest, line))
                }

                "hotwords" -> {
                    builder.hotwordVocabulary = parseHotwordVocabulary(rest, line)
                }

                else -> {
                    throw IllegalArgumentException("unknown model catalog key '$key': $line")
                }
            }
        }
        current?.let { entries.add(it.build()) }
        require(entries.isNotEmpty()) { "model catalog has no entries" }
        require(entries.map { it.id }.toSet().size == entries.size) { "duplicate model id" }
        require(entries.count { it.isDefault } == 1) { "model catalog must mark exactly one default" }
        return entries
    }

    private fun parseFile(
        rest: String,
        line: String,
    ): ModelFile {
        val parts = rest.split(Regex("\\s+"))
        require(parts.size == 4) { "malformed file line: $line" }
        return ModelFile(role = parts[0], name = parts[1], sha256 = parts[2], url = parts[3])
    }

    /**
     * `hotwords <modeling-unit> [<vocab-asset> <sha256> <url>]`: the unit must
     * be one sherpa reads, and `cjkchar` splits phrases into characters, so it
     * carries no vocab while every bpe-style unit carries the asset and its
     * source pin.
     */
    private fun parseHotwordVocabulary(
        rest: String,
        line: String,
    ): HotwordVocabulary {
        val parts = rest.split(Regex("\\s+"))
        val unit = parts[0]
        require(unit in HOTWORD_UNITS) { "unknown hotword modeling unit '$unit': $line" }
        if (unit == "cjkchar") {
            require(parts.size == 1) { "the cjkchar unit takes no vocab: $line" }
            return HotwordVocabulary(modelingUnit = unit)
        }
        require(parts.size == 4) { "malformed hotwords line: $line" }
        return HotwordVocabulary(
            modelingUnit = parts[0],
            asset = parts[1],
            modelSha256 = parts[2],
            modelUrl = parts[3],
        )
    }

    /** Loads [ASSET] and parses it against the [languages] registry. */
    fun load(
        assets: AssetManager,
        languages: LanguageCatalog,
    ): List<ModelEntry> = assets.open(ASSET).bufferedReader().use { parse(it.readText(), languages) }
}
