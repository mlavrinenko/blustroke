package com.blustroke.app

import android.content.res.AssetManager
import com.blustroke.proto.Layout
import com.blustroke.proto.Mods
import com.blustroke.proto.Stroke
import com.blustroke.proto.Strokes
import com.blustroke.proto.UnknownChar

/**
 * A host keyboard layout the dongle can type through, by stable id.
 *
 * Layouts are data, not a Kotlin `when`: `layouts.txt` is generated from xkb
 * data by `just layouts`, and a profile names one by id. An id this build no
 * longer knows resolves to the default, so a store from another build still
 * yields a layout instead of crashing dictation.
 */
data class LayoutChoice(
    val id: String,
    val name: String,
    val layout: Layout,
)

/**
 * The tracked `layouts.txt` registry: host layout id to display name and the
 * reverse map that types its characters.
 *
 * The map is generated (`just layouts`, from `scripts/layouts.tsv`), so adding
 * a layout is a data change and no hand table is left to drift. A character the
 * layout cannot type is absent, and [Layout.strokesFor] refuses it.
 */
class LayoutCatalog private constructor(
    private val choices: List<LayoutChoice>,
) {
    /** The layouts in picker order. */
    val builtIn: List<LayoutChoice> get() = choices

    /** The choice named by [id], or the default when it is unknown or null. */
    fun resolve(id: String?): LayoutChoice = choices.firstOrNull { it.id == id } ?: choices.first { it.id == DEFAULT_ID }

    /** The display name for [id], for lists that are not pickers. */
    fun name(id: String?): String = resolve(id).name

    companion object {
        /** The id a profile uses until it names another; the dongle's own table. */
        const val DEFAULT_ID: String = "us"

        const val ASSET: String = "layouts.txt"

        /** The fallback registry while the asset has not loaded; refuses every character. */
        val EMPTY: LayoutCatalog = LayoutCatalog(listOf(LayoutChoice(DEFAULT_ID, DEFAULT_ID, EmptyLayout)))

        /** Parses the registry; throws on a malformed line, a blank name or a duplicate id. */
        fun parse(text: String): LayoutCatalog {
            val choices = mutableListOf<LayoutChoice>()
            var id: String? = null
            var name: String? = null
            var mapping = mutableMapOf<Int, Stroke.Key>()

            fun flush() {
                val currentId = id
                val currentName = name
                if (currentId != null && currentName != null) {
                    choices += LayoutChoice(currentId, currentName, MappedLayout(mapping))
                }
                id = null
                name = null
                mapping = mutableMapOf()
            }

            for (raw in text.lineSequence()) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val fields = line.split('\t')
                when (fields.size) {
                    2 -> {
                        flush()
                        require(fields[0].isNotBlank()) { "layout with a blank id" }
                        require(fields[1].isNotBlank()) { "layout '${fields[0]}' has no name" }
                        id = fields[0]
                        name = fields[1]
                    }

                    3 -> {
                        require(id != null) { "layout mapping before any layout: $line" }
                        val point = fields[0].toIntOrNull(16)
                        val scancode = fields[1].toIntOrNull(16)
                        val mods = fields[2].toIntOrNull(16)
                        require(point != null && scancode != null && mods != null) { "malformed layout mapping: $line" }
                        mapping[point] = Stroke.Key(scancode, Mods.fromBits(mods))
                    }

                    else -> {
                        throw IllegalArgumentException("malformed layout asset line: $line")
                    }
                }
            }
            flush()
            require(choices.isNotEmpty()) { "layout catalog has no entries" }
            require(choices.map { it.id }.distinct().size == choices.size) { "duplicate layout id" }
            return LayoutCatalog(choices)
        }

        /** Loads [ASSET] and parses it. */
        fun load(assets: AssetManager): LayoutCatalog = assets.open(ASSET).bufferedReader().use { parse(it.readText()) }
    }
}

/** A layout whose reverse map was generated into the asset. */
private class MappedLayout(
    private val mapping: Map<Int, Stroke.Key>,
) : Layout {
    override fun strokesFor(character: Int): Strokes {
        val key = mapping[character] ?: throw UnknownChar(character)
        return Strokes(listOf(key))
    }
}

/** The placeholder that refuses every character until the asset loads. */
private object EmptyLayout : Layout {
    override fun strokesFor(character: Int): Strokes = throw UnknownChar(character)
}
