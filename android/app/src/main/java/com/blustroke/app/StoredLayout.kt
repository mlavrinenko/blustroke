package com.blustroke.app

import com.blustroke.proto.Layout
import com.blustroke.proto.Mods
import com.blustroke.proto.Stroke
import com.blustroke.proto.Strokes
import com.blustroke.proto.UnknownChar
import com.blustroke.proto.isChordKey

/**
 * One character bound to the physical key and modifiers that type it.
 *
 * [scancode] is a HID keyboard usage (a physical position, what the dongle
 * sends); [mods] are the held modifier bits at that level. A character is the
 * index, so one key naturally carries several characters — its shift levels —
 * instead of one character per key.
 */
data class LayoutEntry(
    val character: Int,
    val scancode: Int,
    val mods: Mods,
)

/**
 * A keyboard layout the user built: a named table of character to key stroke,
 * selected by a device exactly like a generated built-in.
 *
 * [defaultMods] is the level the editor opens on and the modifier set an entry
 * without its own mods falls back to; every entry keeps its own [LayoutEntry.mods]
 * so one key can type several characters. This is deliberately pure data: the
 * tolerant codec lives here beside [DeviceBook]'s, and the Android store lives
 * in [LayoutPrefs], so the interesting half is exercised by JVM tests.
 */
data class StoredLayout(
    val id: String,
    val name: String,
    val defaultMods: Mods,
    val entries: List<LayoutEntry>,
) : Layout {
    /** The character -> stroke map, first binding winning for a repeated character. */
    val mapping: Map<Int, Stroke.Key> =
        entries
            .distinctBy { it.character }
            .associate { it.character to Stroke.Key(it.scancode, it.mods) }

    override fun strokesFor(character: Int): Strokes {
        val key = mapping[character] ?: throw UnknownChar(character)
        return Strokes(listOf(key))
    }
}

/**
 * A refused layout edit, with the plain-language reason the screen shows.
 *
 * [IN_USE] is the delete guard: a device still names the layout, so removing
 * it would leave the device pointing at nothing.
 */
enum class LayoutError(
    val descriptionRes: Int,
) {
    NAME_REQUIRED(R.string.keyboard_layouts_error_name),
    NAME_TAKEN(R.string.keyboard_layouts_error_taken),
    IN_USE(R.string.keyboard_layouts_error_in_use),
}

/**
 * Every user layout. Built-ins live in [LayoutCatalog] and are read-only, so
 * they are not part of the book: the book only ever grows by the user's edits.
 */
data class LayoutBook(
    val layouts: List<StoredLayout>,
) {
    /** The reason [name] cannot be used for a layout, or null when it can. */
    fun validate(
        name: String,
        exceptId: String? = null,
    ): LayoutError? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return LayoutError.NAME_REQUIRED
        if (layouts.any { it.id != exceptId && it.name.equals(trimmed, ignoreCase = true) }) {
            return LayoutError.NAME_TAKEN
        }
        return null
    }

    /** Appends a layout. */
    fun add(
        name: String,
        defaultMods: Mods,
        entries: List<LayoutEntry>,
    ): LayoutBook {
        val layout = StoredLayout(nextId(), name.trim(), defaultMods, entries.distinctBy { it.character })
        return copy(layouts = layouts + layout)
    }

    /** Replaces one layout's fields, keeping its id. */
    fun update(
        id: String,
        name: String,
        defaultMods: Mods,
        entries: List<LayoutEntry>,
    ): LayoutBook =
        copy(
            layouts =
                layouts.map { layout ->
                    if (layout.id == id) {
                        layout.copy(
                            name = name.trim(),
                            defaultMods = defaultMods,
                            entries = entries.distinctBy { it.character },
                        )
                    } else {
                        layout
                    }
                },
        )

    /**
     * Copies one layout under a free name; an unknown id changes nothing.
     * [copyFormat] is the localized `%1$s copy` pattern.
     */
    fun duplicate(
        id: String,
        copyFormat: String,
    ): LayoutBook {
        val source = layouts.firstOrNull { it.id == id } ?: return this
        val copy = source.copy(id = nextId(), name = uniqueName(String.format(copyFormat, source.name)))
        return copy(layouts = layouts + copy)
    }

    /**
     * Removes one layout. A layout a device still names is kept: [inUse] says
     * whether some device's cycle lists [id], so the caller can refuse instead
     * of silently breaking that device.
     */
    fun remove(
        id: String,
        inUse: Boolean,
    ): LayoutBook = if (inUse) this else copy(layouts = layouts.filterNot { it.id == id })

    private fun nextId(): String {
        val taken = layouts.map { it.id }.toSet()
        var n = 1
        while ("layout-$n" in taken) n++
        return "layout-$n"
    }

    private fun uniqueName(base: String): String {
        val taken = layouts.map { it.name }.toSet()
        if (base !in taken) return base
        var n = 2
        while ("$base $n" in taken) n++
        return "$base $n"
    }
}

private const val RECORD_SEPARATOR = '\u001e'
private const val FIELD_SEPARATOR = '\u001f'
private const val ENTRY_SEPARATOR = ','
private const val PART_SEPARATOR = ':'
private const val FIELD_COUNT = 4

/**
 * Encodes the layouts, one record per line: `id, name, defaultMods, entries`.
 * The entries are one comma-separated list of `character:scancode:mods`, all
 * hex, so the whole table is one field and the codec stays a split.
 */
fun encodeLayouts(layouts: List<StoredLayout>): String =
    layouts.joinToString(RECORD_SEPARATOR.toString()) { layout ->
        listOf(
            layout.id,
            layout.name,
            layout.defaultMods.bits.toString(16),
            layout.entries.joinToString(ENTRY_SEPARATOR.toString()) { entry ->
                listOf(
                    entry.character.toString(16),
                    entry.scancode.toString(16),
                    entry.mods.bits.toString(16),
                ).joinToString(PART_SEPARATOR.toString())
            },
        ).joinToString(FIELD_SEPARATOR.toString())
    }

/**
 * Decodes stored layouts, dropping every malformed or duplicate record so a
 * damaged store degrades to fewer layouts instead of poisoning the app.
 *
 * A malformed entry (a bad code point, a scancode that is a modifier usage or
 * out of range, a repeated character) is dropped on its own and the rest of the
 * layout is kept; a record with no id or name is dropped whole. A missing mods
 * part means the layout's [StoredLayout.defaultMods], never a reason to lose the
 * entry. A stored id colliding with a built-in is left to [LayoutCatalog],
 * which is where the read-only built-ins win.
 */
fun decodeLayouts(stored: String?): List<StoredLayout> {
    if (stored.isNullOrEmpty()) return emptyList()
    val layouts = mutableListOf<StoredLayout>()
    for (record in stored.split(RECORD_SEPARATOR)) {
        if (record.isEmpty()) continue
        val fields = record.split(FIELD_SEPARATOR)
        if (fields.size != FIELD_COUNT) continue
        val id = fields[0]
        val name = fields[1].trim()
        if (id.isEmpty() || name.isEmpty()) continue
        if (layouts.any { it.id == id }) continue
        val defaultMods = fields[2].toIntOrNull(16)?.let { Mods.fromBits(it) } ?: Mods.NONE
        val seen = mutableSetOf<Int>()
        val entries = mutableListOf<LayoutEntry>()
        for (raw in fields[3].split(ENTRY_SEPARATOR)) {
            decodeEntry(raw, defaultMods, seen)?.let { entries.add(it) }
        }
        layouts.add(StoredLayout(id, name, defaultMods, entries))
    }
    return layouts
}

/** One `character:scancode[:mods]` entry, or null when malformed or repeated. */
private fun decodeEntry(
    raw: String,
    defaultMods: Mods,
    seen: MutableSet<Int>,
): LayoutEntry? {
    val parts = raw.split(PART_SEPARATOR)
    if (parts.size != 2 && parts.size != 3) return null
    val character = parts[0].toIntOrNull(16) ?: return null
    val scancode = parts[1].toIntOrNull(16) ?: return null
    if (!isScalarValue(character) || !isChordKey(scancode)) return null
    val mods =
        if (parts.size == 3) {
            parts[2].toIntOrNull(16)?.let { Mods.fromBits(it) } ?: return null
        } else {
            defaultMods
        }
    if (!seen.add(character)) return null
    return LayoutEntry(character, scancode, mods)
}

/** Whether [codePoint] is a Unicode scalar value, not a surrogate or out of range. */
private fun isScalarValue(codePoint: Int): Boolean = codePoint in 0..0x10ffff && codePoint !in 0xd800..0xdfff
