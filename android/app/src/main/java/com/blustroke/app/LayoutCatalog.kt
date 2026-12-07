package com.blustroke.app

import com.blustroke.proto.Layout
import com.blustroke.proto.LayoutData
import com.blustroke.proto.Layouts
import com.blustroke.proto.MappedLayout
import com.blustroke.proto.Stroke
import com.blustroke.proto.UsEnglish

/**
 * A host keyboard layout the dongle can type through, by stable id.
 */
data class LayoutChoice(
    val id: String,
    val name: String,
    val languageTag: String?,
    val layout: Layout,
    val entries: List<LayoutEntry>,
) {
    /** The language a model must cover to dictate through this layout, if any. */
    val language: Language?
        get() = languageTag?.takeIf { it.isNotEmpty() }?.let { Language.parse(it) }
}

class LayoutCatalog private constructor(
    private val builtIns: List<LayoutChoice>,
    private val stored: List<LayoutChoice>,
    private val overlays: Map<HostOs, List<LayoutChoice>>,
) {
    /** The generated layouts in picker order; read-only defaults. */
    val builtIn: List<LayoutChoice> get() = builtIns

    /** The user's own layouts in store order. */
    val user: List<LayoutChoice> get() = stored

    /** Every layout, built-ins first, for the device picker. */
    val all: List<LayoutChoice> get() = builtIns + stored

    fun resolve(
        id: String?,
        os: HostOs? = null,
    ): LayoutChoice =
        os?.let { host -> overlays[host]?.firstOrNull { it.id == id } }
            ?: builtIns.firstOrNull { it.id == id }
            ?: stored.firstOrNull { it.id == id }
            ?: defaultChoice

    /** The display name for [id], for lists that are not pickers. */
    fun name(id: String?): String = resolve(id).name

    /** The entries to seed a copy of [id], built-in or user, or null when unknown. */
    fun entriesOf(id: String?): List<LayoutEntry>? = all.firstOrNull { it.id == id }?.entries

    private val defaultChoice: LayoutChoice
        get() = builtIns.firstOrNull { it.id == DEFAULT_ID } ?: builtIns.first()

    companion object {
        /** The id a device uses until it names another; the dongle's own table. */
        const val DEFAULT_ID: String = UsEnglish.ID

        /** The fallback registry while the asset has not loaded; refuses every character. */
        val EMPTY: LayoutCatalog =
            LayoutCatalog(
                listOf(LayoutChoice(DEFAULT_ID, DEFAULT_ID, null, MappedLayout(emptyMap()), emptyList())),
                emptyList(),
                emptyMap(),
            )

        /** Parses the built-ins, merges the user's stored layouts and the given maps. */
        fun parse(
            text: String,
            user: List<StoredLayout> = emptyList(),
            overlayTexts: Map<HostOs, String> = emptyMap(),
        ): LayoutCatalog =
            of(
                Layouts.parse(text),
                user,
                overlayTexts.mapValues { Layouts.parse(it.value, allowEmpty = true) },
            )

        /** Loads the generated asset and every per-OS map this build ships. */
        fun load(user: List<StoredLayout> = emptyList()): LayoutCatalog =
            of(
                Layouts.load(),
                user,
                HostOs.entries.associateWith { Layouts.loadOverlay(it.id) },
            )

        private fun of(
            data: List<LayoutData>,
            user: List<StoredLayout>,
            overlayData: Map<HostOs, List<LayoutData>> = emptyMap(),
        ): LayoutCatalog {
            val builtIns = data.map(::choice)
            val builtInIds = builtIns.map { it.id }.toSet()
            val stored =
                user
                    .filterNot { it.id in builtInIds }
                    .map { LayoutChoice(it.id, it.name, null, it, it.entries) }
            // A map may only carry sections for ids this build knows, so it can
            // never invent a layout or shadow a user's own.
            val overlays =
                overlayData
                    .mapValues { (_, layouts) -> layouts.filter { it.id in builtInIds }.map(::choice) }
                    .filterValues { it.isNotEmpty() }
            return LayoutCatalog(builtIns, stored, overlays)
        }

        private fun choice(data: LayoutData): LayoutChoice =
            LayoutChoice(data.id, data.name, data.languageTag, MappedLayout(data.mapping), entriesFrom(data.mapping))

        private fun entriesFrom(mapping: Map<Int, Stroke.Key>): List<LayoutEntry> =
            mapping.map { LayoutEntry(it.key, it.value.scancode, it.value.mods) }
    }
}
