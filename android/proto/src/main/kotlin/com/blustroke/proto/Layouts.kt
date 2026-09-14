package com.blustroke.proto

/** One generated host layout: its stable id, display name and reversed map. */
data class LayoutData(
    val id: String,
    val name: String,
    val mapping: Map<Int, Stroke.Key>,
)

/** A layout whose character map was generated into the `layouts.txt` asset. */
class MappedLayout(
    private val mapping: Map<Int, Stroke.Key>,
) : Layout {
    override fun strokesFor(character: Int): Strokes {
        val key = mapping[character] ?: throw UnknownChar(character)
        return Strokes(listOf(key))
    }
}

/**
 * The generated host-layout registry, read from the asset `just layouts`
 * writes and `LayoutCatalog` parses.
 *
 * A layout line is `id<TAB>display name`; each mapping line under it is
 * `<code point><TAB><HID scancode><TAB><HID modifier byte>`, all hex. The
 * module carries the asset as a classpath resource so [UsEnglish] and the
 * golden-vector suite read the same bytes the app ships, not a second hand
 * table that could drift.
 */
object Layouts {
    /** The asset name and classpath resource the generator writes. */
    const val ASSET: String = "layouts.txt"

    private const val RESOURCE: String = "/$ASSET"

    /**
     * Parses the registry.
     *
     * @throws IllegalArgumentException on a malformed line, a blank name, a
     *   mapping before any layout, no entries, or a duplicate id.
     */
    fun parse(text: String): List<LayoutData> {
        val layouts = mutableListOf<LayoutData>()
        var id: String? = null
        var name: String? = null
        var mapping = mutableMapOf<Int, Stroke.Key>()

        fun flush() {
            val currentId = id
            val currentName = name
            if (currentId != null && currentName != null) {
                layouts += LayoutData(currentId, currentName, mapping)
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
        require(layouts.isNotEmpty()) { "layout catalog has no entries" }
        require(layouts.map { it.id }.distinct().size == layouts.size) { "duplicate layout id" }
        return layouts
    }

    /** Loads [ASSET] off the classpath; fails fast when it is absent. */
    fun load(): List<LayoutData> {
        val stream =
            Layouts::class.java.getResourceAsStream(RESOURCE)
                ?: error("missing generated $ASSET")
        return stream.bufferedReader().use { parse(it.readText()) }
    }
}
