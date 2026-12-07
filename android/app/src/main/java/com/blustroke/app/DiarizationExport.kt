package com.blustroke.app

import java.util.Locale

/** One speaker turn: consecutive words by one speaker, timed on the session clock. */
data class SpeakerTurn(
    val startSeconds: Float,
    val endSeconds: Float,
    val speaker: Int?,
    val text: String,
    val overlap: Boolean = false,
)

object DiarizationExport {
    /** A format's file facts and the writer that renders its turns. */
    class Format(
        val mimeType: String,
        val extension: String,
        val serialize: (List<SpeakerTurn>) -> String,
    )

    fun turns(
        words: List<RecognizedWord>,
        transcript: String,
    ): List<SpeakerTurn> {
        val kept = words.filter { it.text.isNotEmpty() }
        val ranges = WordTimeline.wordRanges(kept, transcript)
        if (ranges.isEmpty()) {
            return emptyList()
        }
        val turns = mutableListOf<SpeakerTurn>()
        var start = 0
        for (index in 1..ranges.size) {
            val changed =
                index == ranges.size ||
                    kept[index].speaker != kept[start].speaker ||
                    kept[index].overlap != kept[start].overlap
            if (changed) {
                val first = ranges[start]
                val last = ranges[index - 1]
                turns.add(
                    SpeakerTurn(
                        startSeconds = kept[start].startSeconds,
                        endSeconds = kept[index - 1].endSeconds,
                        speaker = kept[start].speaker,
                        text = transcript.substring(first.first, last.last + 1),
                        overlap = kept[start].overlap,
                    ),
                )
                start = index
            }
        }
        return turns
    }

    /** Speaker-labelled text, one turn per line; an uncertain turn is tagged. */
    fun text(turns: List<SpeakerTurn>): String =
        turns.joinToString(separator = "\n", postfix = if (turns.isEmpty()) "" else "\n") { turn ->
            val label =
                when {
                    turn.overlap -> "[overlap] "
                    turn.speaker != null -> "Speaker ${turn.speaker}: "
                    else -> ""
                }
            label + turn.text
        }

    /** The JSON document: the format tag and version, the speakers, then the turns. */
    fun json(turns: List<SpeakerTurn>): String {
        val out = StringBuilder()
        out.append("{\n")
        out.append("  \"format\": \"blustroke-diarization\",\n")
        out.append("  \"version\": 2,\n")
        out.append("  \"speakers\": [")
        out.append(
            turns
                .mapNotNull { it.speaker }
                .distinct()
                .sorted()
                .joinToString(", "),
        )
        out.append("],\n")
        out.append("  \"turns\": [")
        for ((index, turn) in turns.withIndex()) {
            out.append(if (index == 0) "\n" else ",\n")
            out
                .append("    {\"start\": ")
                .append(seconds(turn.startSeconds))
                .append(", \"end\": ")
                .append(seconds(turn.endSeconds))
                .append(", \"speaker\": ")
                .append(turn.speaker?.toString() ?: "null")
                .append(", \"overlap\": ")
                .append(turn.overlap)
                .append(", \"text\": \"")
                .append(escapeJson(turn.text))
                .append("\"}")
        }
        out.append(if (turns.isEmpty()) "]\n" else "\n  ]\n")
        out.append("}\n")
        return out.toString()
    }

    private val formats: Map<DiarizationFormat, Format> =
        mapOf(
            DiarizationFormat.TEXT to Format("text/plain", "txt", ::text),
            DiarizationFormat.JSON to Format("application/json", "json", ::json),
        )

    /** The format's file facts and serializer. */
    fun formatOf(format: DiarizationFormat): Format = formats.getValue(format)

    /** [turns] written the way [format] names. */
    fun serialize(
        format: DiarizationFormat,
        turns: List<SpeakerTurn>,
    ): String = formatOf(format).serialize(turns)

    private fun seconds(value: Float): String = String.format(Locale.ROOT, "%.3f", value)
}
