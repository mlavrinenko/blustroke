package com.blustroke.app

import com.blustroke.proto.Layout
import com.blustroke.proto.LayoutData
import com.blustroke.proto.Layouts
import com.blustroke.proto.MappedLayout
import com.blustroke.proto.UsEnglish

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
        const val DEFAULT_ID: String = UsEnglish.ID

        /** The fallback registry while the asset has not loaded; refuses every character. */
        val EMPTY: LayoutCatalog = LayoutCatalog(listOf(LayoutChoice(DEFAULT_ID, DEFAULT_ID, MappedLayout(emptyMap()))))

        /** Parses the registry; throws on a malformed line, a blank name or a duplicate id. */
        fun parse(text: String): LayoutCatalog = of(Layouts.parse(text))

        /** Loads the generated `layouts.txt` classpath resource [Layouts] owns and parses it. */
        fun load(): LayoutCatalog = of(Layouts.load())

        private fun of(data: List<LayoutData>): LayoutCatalog =
            LayoutCatalog(data.map { LayoutChoice(it.id, it.name, MappedLayout(it.mapping)) })
    }
}
