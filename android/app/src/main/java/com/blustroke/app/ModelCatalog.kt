package com.blustroke.app

import android.content.res.AssetManager

/**
 * One recognized file from a catalog model entry.
 */
data class ModelFile(
    val role: String,
    val name: String,
    val sha256: String,
    val url: String,
)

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

/** The recognizer family an entry feeds: streaming (live dictation) or offline (whole-segment decode). */
enum class ModelFamily(
    val label: String,
) {
    TRANSDUCER("transducer"),
    TONE_CTC("tone-ctc"),
    TINY_ASR("tinyasr"),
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
                TRANSDUCER, TONE_CTC, TINY_ASR -> true
                WHISPER, MOONSHINE, SENSE_VOICE, QWEN3_ASR, NEMO_TRANSDUCER, CANARY, OMNILINGUAL -> false
            }

    val canBeam: Boolean
        get() =
            when (this) {
                TRANSDUCER, NEMO_TRANSDUCER, TINY_ASR -> true
                TONE_CTC, WHISPER, MOONSHINE, SENSE_VOICE, QWEN3_ASR, CANARY, OMNILINGUAL -> false
            }

    companion object {
        /** Parses the catalog token; throws on an unknown family. */
        fun parse(token: String): ModelFamily =
            when (token) {
                "transducer" -> TRANSDUCER
                "tone-ctc" -> TONE_CTC
                "tinyasr" -> TINY_ASR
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

        const val DEFAULT_MIN_ON: Float = 0.2f

        /** Gaps shorter than this are inside one turn. */
        const val DEFAULT_MIN_OFF: Float = 0.4f
    }
}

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

    fun parseDiarizations(text: String): List<DiarizationBundle> {
        val bundles = sections(text).filter { it.kind == DIARIZATION_SECTION }.map(::parseBundle)
        require(bundles.isNotEmpty()) { "model catalog has no diarization bundle" }
        require(bundles.map { it.id }.toSet().size == bundles.size) { "duplicate diarization bundle id" }
        require(bundles.count { it.isDefault } == 1) { "diarization catalog must mark exactly one default bundle" }
        return bundles
    }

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
