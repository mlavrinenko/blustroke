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
 * `just android hotwords-vocab` does, so the committed asset stays
 * reproducible from the catalog alone. A model without this metadata cannot be
 * biased, which is every CTC model and every offline family.
 */
data class HotwordVocabulary(
    val modelingUnit: String,
    val asset: String? = null,
    val modelSha256: String? = null,
    val modelUrl: String? = null,
)

/** The modeling units sherpa-onnx's hotword encoder understands. */
private val HOTWORD_UNITS = setOf("bpe", "cjkchar", "cjkchar+bpe", "bbpe")

/** How the recognizer consumes the model: live streaming, or a whole-segment offline decode. */
enum class ModelMode(
    val label: String,
) {
    STREAMING("streaming"),
    OFFLINE("offline"),
    ;

    companion object {
        /** Parses the catalog token; throws on an unknown mode. */
        fun parse(token: String): ModelMode =
            when (token) {
                "streaming" -> STREAMING
                "offline" -> OFFLINE
                else -> throw IllegalArgumentException("unknown model mode: $token")
            }
    }
}

/**
 * The recognizer family an entry feeds: a streaming family (transducer or CTC,
 * used for live dictation) or an offline family (a whole-segment decode).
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
    QWEN3_ASR("qwen3-asr"),
    NEMO_TRANSDUCER("nemo-transducer"),
    CANARY("canary"),
    OMNILINGUAL("omnilingual"),
    ;

    /** True when this family recognizes live and can back the Listen toggle. */
    val streaming: Boolean
        get() =
            when (this) {
                TRANSDUCER, TONE_CTC -> true
                WHISPER, MOONSHINE, SENSE_VOICE, QWEN3_ASR, NEMO_TRANSDUCER, CANARY, OMNILINGUAL -> false
            }

    /**
     * True when the family's decoder can run `modified_beam_search`. A
     * transducer has the per-token joiner that path needs, streaming or
     * offline; T-one's CTC decoder is greedy-only in sherpa-onnx, so a beam
     * choice can never be honored there and the Settings control refuses it.
     */
    val canBeam: Boolean
        get() =
            when (this) {
                TRANSDUCER, NEMO_TRANSDUCER -> true
                TONE_CTC, WHISPER, MOONSHINE, SENSE_VOICE, QWEN3_ASR, CANARY, OMNILINGUAL -> false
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
                "qwen3-asr" -> QWEN3_ASR
                "nemo-transducer" -> NEMO_TRANSDUCER
                "canary" -> CANARY
                "omnilingual" -> OMNILINGUAL
                else -> throw IllegalArgumentException("unknown model family: $token")
            }
    }
}

/**
 * The auxiliary files the diarizer loads: a pyannote speaker-segmentation
 * model and a speaker-embedding extractor, plus what they cost and how the
 * engine is tuned. A bundle is not a recognizer: it has no mode and no
 * family. The two required roles are the slots the engine names; [segmentation]
 * and [embedding] expose them, and [vad] is the optional speech gate the live
 * layer adds.
 *
 * Several bundles may be listed; exactly one carries [isDefault] and is the
 * fallback until the user chooses another. [languages] is advisory, the
 * coverage the Settings list shows. The tuning fields are the engine's:
 * [clusteringThreshold] is the clustering cosine distance, [matchThreshold]
 * is the session book's similarity floor, [vadThreshold] the live VAD's
 * speech probability floor, and [minDurationOn]/[minDurationOff] are the run
 * and gap floors in seconds.
 */
data class DiarizationBundle(
    val id: String,
    val name: String,
    val sizeMb: Int,
    val rtf: Double,
    val memoryMb: Int,
    val isDefault: Boolean = false,
    val languages: List<String> = emptyList(),
    val clusteringThreshold: Float = DEFAULT_CLUSTERING,
    val matchThreshold: Float = DEFAULT_MATCH,
    val vadThreshold: Float = DEFAULT_VAD,
    val minDurationOn: Float = DEFAULT_MIN_ON,
    val minDurationOff: Float = DEFAULT_MIN_OFF,
    val files: List<ModelFile>,
) {
    /** The pyannote segmentation model. */
    val segmentation: ModelFile
        get() = files.first { it.role == SEGMENTATION_ROLE }

    /** The speaker-embedding extractor. */
    val embedding: ModelFile
        get() = files.first { it.role == EMBEDDING_ROLE }

    /**
     * The Silero VAD that gates the live layer, or null when the bundle does
     * not carry one: live windows then fall back to the RMS floor alone.
     */
    val vad: ModelFile?
        get() = files.firstOrNull { it.role == VAD_ROLE }

    companion object {
        const val SEGMENTATION_ROLE: String = "segmentation"
        const val EMBEDDING_ROLE: String = "embedding"
        const val VAD_ROLE: String = "vad"

        /** Clustering cosine distance: smaller cuts more clusters. */
        const val DEFAULT_CLUSTERING: Float = 0.5f

        /** Similarity at or above which a voice joins a session speaker. */
        const val DEFAULT_MATCH: Float = 0.5f

        /** Speech probability at or above which the live VAD passes a window. */
        const val DEFAULT_VAD: Float = 0.5f

        /**
         * A run shorter than this is breath, not a turn. The native filter is
         * strictly greater, so a 0.3 s interjection needs a floor below it.
         */
        const val DEFAULT_MIN_ON: Float = 0.2f

        /** Gaps shorter than this are inside one turn. */
        const val DEFAULT_MIN_OFF: Float = 0.4f
    }
}

/**
 * One optional separator the app can download: the SepFormer ONNX that splits
 * an overlapped patch into two streams. Like a diarization bundle it is not a
 * recognizer — no mode, no family — and it is one file. [memoryMb] is the
 * peak RSS a 2 s patch adds, measured on the Honor, and [rtf] its four-thread
 * separation speed; both scale with the patch, which is why the pass cuts
 * short patches instead of whole windows.
 */
data class SeparatorEntry(
    val id: String,
    val name: String,
    val sizeMb: Int,
    val memoryMb: Int,
    val rtf: Double,
    val file: ModelFile,
) {
    /** The one file this entry installs, as the shared download machinery wants. */
    val files: List<ModelFile>
        get() = listOf(file)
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
    /** True when this entry can back live dictation rather than an offline decode. */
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
 * The format is `[model <id>]` and `[diarization <id>]` sections with
 * `key value` metadata lines, `file <role> <name> <sha256> <url>` lines and,
 * where hotwords are supported, `hotwords <unit> <asset> <sha256> <url>`.
 * Blank lines and lines starting with `#` are ignored; a malformed or unknown
 * line throws. [parse] owns the recognizer invariants (one default, language
 * coverage) and skips the diarization sections; [parseDiarizations] owns the
 * bundles and skips the models.
 */
object ModelCatalog {
    const val ASSET: String = "model-catalog.txt"

    /** The role a separator's one file carries. */
    const val SEPARATOR_ROLE: String = "model"

    private const val MODEL_SECTION = "model"
    private const val DIARIZATION_SECTION = "diarization"
    private const val SEPARATOR_SECTION = "separator"

    /** One section header plus the lines under it, still unparsed. */
    private class Section(
        val kind: String,
        val id: String,
        val lines: List<String>,
    )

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
        val entries =
            sections(text)
                .filter { it.kind == MODEL_SECTION }
                .map { section ->
                    val builder = Builder(section.id)
                    for (line in section.lines) applyModelLine(builder, line, languages)
                    builder.build()
                }
        require(entries.isNotEmpty()) { "model catalog has no entries" }
        require(entries.map { it.id }.toSet().size == entries.size) { "duplicate model id" }
        require(entries.count { it.isDefault } == 1) { "model catalog must mark exactly one default" }
        return entries
    }

    /**
     * Parses every `[diarization <id>]` bundle; throws when none is present,
     * an id repeats, a role is missing, or more or fewer than one bundle is
     * marked default.
     */
    fun parseDiarizations(text: String): List<DiarizationBundle> {
        val bundles = sections(text).filter { it.kind == DIARIZATION_SECTION }.map(::parseBundle)
        require(bundles.isNotEmpty()) { "model catalog has no diarization bundle" }
        require(bundles.map { it.id }.toSet().size == bundles.size) { "duplicate diarization bundle id" }
        require(bundles.count { it.isDefault } == 1) { "diarization catalog must mark exactly one default bundle" }
        return bundles
    }

    /**
     * Parses every `[separator <id>]` entry; throws when an id repeats or a
     * section carries anything but one `model` file. An empty list is legal:
     * the catalog then carries no separator and the feature stays unavailable.
     */
    fun parseSeparators(text: String): List<SeparatorEntry> {
        val entries = sections(text).filter { it.kind == SEPARATOR_SECTION }.map(::parseSeparator)
        require(entries.map { it.id }.toSet().size == entries.size) { "duplicate separator id" }
        return entries
    }

    /** Parses one separator section: metadata and the one model file. */
    private fun parseSeparator(section: Section): SeparatorEntry {
        var name = section.id
        var sizeMb = 0
        var memoryMb = 0
        var rtf = 0.0
        val files = mutableListOf<ModelFile>()
        for (line in section.lines) {
            val space = line.indexOf(' ')
            require(space > 0) { "malformed separator catalog line: $line" }
            val key = line.substring(0, space)
            val rest = line.substring(space + 1).trim()
            when (key) {
                "name" -> {
                    name = rest
                }

                "size" -> {
                    sizeMb = rest.toInt()
                }

                "memory" -> {
                    memoryMb = rest.toInt()
                }

                "rtf" -> {
                    rtf = rest.toDouble()
                }

                "file" -> {
                    files.add(parseFile(rest, line))
                }

                else -> {
                    throw IllegalArgumentException("unknown separator catalog key '$key': $line")
                }
            }
        }
        require(files.size == 1 && files[0].role == SEPARATOR_ROLE) {
            "separator '${section.id}' needs one $SEPARATOR_ROLE file"
        }
        return SeparatorEntry(section.id, name, sizeMb, memoryMb, rtf, files[0])
    }

    /**
     * Splits [text] into its `[kind id]` sections, so each parser sees only
     * the lines it owns and an unknown section kind fails both. Content before
     * any header is an error.
     */
    private fun sections(text: String): List<Section> {
        val out = mutableListOf<Section>()
        var kind: String? = null
        var id = ""
        var lines = mutableListOf<String>()

        fun flush() {
            val current = kind
            if (current != null) out.add(Section(current, id, lines.toList()))
            lines = mutableListOf()
        }
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            if (line.startsWith("[") && line.endsWith("]")) {
                flush()
                val head = line.removePrefix("[").removeSuffix("]").trim()
                val space = head.indexOf(' ')
                require(space > 0) { "malformed catalog section: $line" }
                kind = head.substring(0, space)
                require(kind == MODEL_SECTION || kind == DIARIZATION_SECTION || kind == SEPARATOR_SECTION) {
                    "unknown catalog section '$kind': $line"
                }
                id = head.substring(space + 1).trim()
                require(id.isNotEmpty()) { "catalog section without id: $line" }
                continue
            }
            require(kind != null) { "catalog line outside a section: $line" }
            lines.add(line)
        }
        flush()
        return out
    }

    /** Applies one model section line to [builder]; unknown keys throw. */
    private fun applyModelLine(
        builder: Builder,
        line: String,
        languages: LanguageCatalog,
    ) {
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

    /** Parses one diarization section: metadata, tuning and the two roles. */
    private fun parseBundle(section: Section): DiarizationBundle {
        var name = section.id
        var sizeMb = 0
        var rtf = 0.0
        var memoryMb = 0
        var isDefault = false
        var languages: List<String> = emptyList()
        var clustering = DiarizationBundle.DEFAULT_CLUSTERING
        var match = DiarizationBundle.DEFAULT_MATCH
        var vad = DiarizationBundle.DEFAULT_VAD
        var minOn = DiarizationBundle.DEFAULT_MIN_ON
        var minOff = DiarizationBundle.DEFAULT_MIN_OFF
        val files = mutableListOf<ModelFile>()
        for (line in section.lines) {
            val space = line.indexOf(' ')
            require(space > 0) { "malformed diarization catalog line: $line" }
            val key = line.substring(0, space)
            val rest = line.substring(space + 1).trim()
            when (key) {
                "name" -> {
                    name = rest
                }

                "size" -> {
                    sizeMb = rest.toInt()
                }

                "rtf" -> {
                    rtf = rest.toDouble()
                }

                "memory" -> {
                    memoryMb = rest.toInt()
                }

                "default" -> {
                    isDefault = rest.toBooleanStrict()
                }

                "languages" -> {
                    languages = rest.split(Regex("\\s+")).filter { it.isNotEmpty() }
                }

                "threshold" -> {
                    clustering = rest.toFloat()
                }

                "match" -> {
                    match = rest.toFloat()
                }

                "vad_threshold" -> {
                    vad = rest.toFloat()
                }

                "min_duration_on" -> {
                    minOn = rest.toFloat()
                }

                "min_duration_off" -> {
                    minOff = rest.toFloat()
                }

                "file" -> {
                    files.add(parseFile(rest, line))
                }

                else -> {
                    throw IllegalArgumentException("unknown diarization catalog key '$key': $line")
                }
            }
        }
        val roles = files.map { it.role }
        require(roles.toSet().size == roles.size) { "duplicate file role in diarization bundle '${section.id}'" }
        require(DiarizationBundle.SEGMENTATION_ROLE in roles && DiarizationBundle.EMBEDDING_ROLE in roles) {
            "diarization bundle '${section.id}' needs a segmentation and an embedding file"
        }
        return DiarizationBundle(
            id = section.id,
            name = name,
            sizeMb = sizeMb,
            rtf = rtf,
            memoryMb = memoryMb,
            isDefault = isDefault,
            languages = languages,
            clusteringThreshold = clustering,
            matchThreshold = match,
            vadThreshold = vad,
            minDurationOn = minOn,
            minDurationOff = minOff,
            files = files,
        )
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

    /** Loads [ASSET] and parses its diarization bundles. */
    fun loadDiarizations(assets: AssetManager): List<DiarizationBundle> =
        assets.open(ASSET).bufferedReader().use { parseDiarizations(it.readText()) }

    /** Loads [ASSET] and parses its separator entries; empty when it carries none. */
    fun loadSeparators(assets: AssetManager): List<SeparatorEntry> =
        assets.open(ASSET).bufferedReader().use { parseSeparators(it.readText()) }
}
