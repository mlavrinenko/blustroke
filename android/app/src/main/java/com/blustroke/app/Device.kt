package com.blustroke.app

import com.blustroke.proto.Mods
import com.blustroke.proto.SwitchChord

/**
 * One remote computer's typing setup: the host keyboard layouts the dongle
 * types through ([layoutIds], in the order the host cycles them) and the
 * [switchChord] that cycles them. A device is deliberately nothing but machine
 * information — no languages, no model references. The languages follow from
 * the layouts ([deviceLanguages]) and the model is a global choice that the
 * Models screen binds to a device at activation time.
 *
 * A device is pure data: the rules live in [DeviceBook] and the Android store
 * in [DevicePrefs], so the interesting half is exercised by JVM tests.
 */
data class Device(
    val id: String,
    val name: String,
    val layoutIds: List<String>,
    val switchChord: SwitchChord? = null,
)

/**
 * A stable key for "the live session must be rebuilt when this changes": the
 * ordered layout ids plus the switch chord, so a reorder, an added layout or a
 * new chord restarts dictation instead of leaving the old table in force.
 */
fun Device.layoutSignature(): String {
    val layouts = layoutIds.joinToString(">")
    val chord = switchChord?.let { "${it.mods.bits.toString(16)}:${it.scancode.toString(16)}" }.orEmpty()
    return "$layouts|$chord"
}

/** A refused device edit, with the plain-language reason the screen shows. */
enum class DeviceError(
    val descriptionRes: Int,
) {
    NAME_REQUIRED(R.string.device_error_name),
    NAME_TAKEN(R.string.device_error_taken),
    LAST_DEVICE(R.string.device_error_last),
}

/**
 * Every device plus which one is active. The active id may name a device this
 * build no longer has (a store from a future version, a damaged line), so
 * [active] falls back to the first device and never returns null while any
 * device exists.
 */
data class DeviceBook(
    val devices: List<Device>,
    val activeId: String?,
) {
    /** The active device, falling back to the first one. */
    val active: Device?
        get() = devices.firstOrNull { it.id == activeId } ?: devices.firstOrNull()

    /** The reason [name] cannot be used for a device, or null when it can. */
    fun validate(
        name: String,
        exceptId: String? = null,
    ): DeviceError? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return DeviceError.NAME_REQUIRED
        if (devices.any { it.id != exceptId && it.name.equals(trimmed, ignoreCase = true) }) {
            return DeviceError.NAME_TAKEN
        }
        return null
    }

    /** Appends a device; the first one becomes active. */
    fun add(
        name: String,
        layoutIds: List<String>,
        switchChord: SwitchChord? = null,
    ): DeviceBook {
        val device = Device(nextId(), name.trim(), layoutIds.distinct(), switchChord)
        return copy(devices = devices + device, activeId = activeId ?: device.id)
    }

    /** Replaces one device's fields, keeping its id. */
    fun update(
        id: String,
        name: String,
        layoutIds: List<String>,
        switchChord: SwitchChord? = null,
    ): DeviceBook =
        copy(
            devices =
                devices.map { device ->
                    if (device.id == id) {
                        device.copy(name = name.trim(), layoutIds = layoutIds.distinct(), switchChord = switchChord)
                    } else {
                        device
                    }
                },
        )

    /** Removes a device; the last one is kept, and the active one falls back. */
    fun remove(id: String): DeviceBook {
        if (devices.size <= 1) return this
        val remaining = devices.filterNot { it.id == id }
        return copy(
            devices = remaining,
            activeId = if (activeId == id) remaining.first().id else activeId,
        )
    }

    /** Copies one device under a free name; the copy is not activated. */
    fun duplicate(id: String): DeviceBook {
        val source = devices.firstOrNull { it.id == id } ?: return this
        val copy = source.copy(id = nextId(), name = uniqueName("${source.name} copy"))
        return copy(devices = devices + copy)
    }

    /** Makes [id] active; an unknown id changes nothing. */
    fun activate(id: String): DeviceBook = if (devices.any { it.id == id }) copy(activeId = id) else this

    private fun nextId(): String {
        val taken = devices.map { it.id }.toSet()
        var n = 1
        while ("device-$n" in taken) n++
        return "device-$n"
    }

    private fun uniqueName(base: String): String {
        val taken = devices.map { it.name }.toSet()
        if (base !in taken) return base
        var n = 2
        while ("$base $n" in taken) n++
        return "$base $n"
    }
}

/**
 * The starting values a new device's editor opens with: [name] and
 * [layoutIds], defaulting to the US layout and no name. The Models activation
 * flow passes a prefill (a layout per language the model covers, a name from
 * the model), so creating the first device is one save.
 */
fun deviceDraft(
    name: String = "",
    layoutIds: List<String> = listOf(LayoutCatalog.DEFAULT_ID),
): Device = Device(id = "", name = name, layoutIds = layoutIds, switchChord = null)

/**
 * The stored book, or an empty one. The app never invents a device, so a fresh
 * or cleared store yields no active device and dictation falls back to the
 * global model choice and the US layout.
 */
fun deviceBook(stored: DeviceBook?): DeviceBook = stored ?: DeviceBook(emptyList(), null)

/**
 * The languages a device recognizes, in layout-cycle order: the tag each
 * built-in layout names, duplicates dropped. A user layout names no language,
 * so it contributes nothing and an unknown layout contributes nothing either —
 * the derived list may be empty, which never blocks activation.
 */
fun deviceLanguages(
    device: Device?,
    layouts: LayoutCatalog,
): List<Language> =
    device
        ?.layoutIds
        .orEmpty()
        .mapNotNull { layouts.resolve(it).language }
        .distinct()

/** True when [entry] recognizes every language in [languages]. */
fun ModelEntry.covers(languages: List<Language>): Boolean = languages.all { this.languages.supports(it) }

/** True when [entry] recognizes the first language dictation falls back to. */
private fun ModelEntry.coversFirst(languages: List<Language>): Boolean =
    languages.firstOrNull()?.let { this.languages.supports(it) } ?: true

/**
 * The catalog entry dictation uses. The model is a global choice: it wins when
 * it covers every derived language, and otherwise the entry covering the most
 * of them wins, with the catalog default breaking the tie. When nothing covers
 * the first language the default wins, exactly as a single unknown language
 * did. An empty list means no derived languages: the global choice wins, else
 * the default. Only streaming entries compete; an offline entry is a second
 * pass, never the live recognizer.
 */
fun resolveDictationModel(
    languages: List<Language>,
    globalModelId: String?,
    entries: List<ModelEntry>,
): ModelEntry {
    val streaming = entries.filter { it.isStreaming }
    require(streaming.isNotEmpty()) { "the model catalog has no streaming entries" }
    if (languages.isEmpty()) {
        return streaming.firstOrNull { it.id == globalModelId } ?: streaming.first { it.isDefault }
    }
    val pinned = streaming.firstOrNull { it.id == globalModelId }
    if (pinned != null && pinned.covers(languages)) return pinned
    val covering = streaming.filter { it.coversFirst(languages) }
    if (covering.isEmpty()) return streaming.first { it.isDefault }
    val rank =
        compareBy<ModelEntry> { entry ->
            languages.count { entry.languages.supports(it) }
        }.thenBy { entry -> if (entry.isDefault) 1 else 0 }
    return covering.reduce { best, entry -> if (rank.compare(entry, best) > 0) entry else best }
}

/**
 * Whether [entry] may serve as the second pass for [languages]: an offline
 * entry that recognizes every language dictation resolves. When no language is
 * derived, any 2-pass entry is eligible.
 */
fun secondPassEligible(
    entry: ModelEntry,
    languages: List<Language>,
): Boolean = entry.mode == ModelMode.TWO_PASS && entry.covers(languages)

/**
 * The 2-pass entry [secondPassId] names for [languages], or null when it is
 * unset, gone, not an offline model or unable to cover every language. The
 * mode is off by default: null is the normal case.
 */
fun resolveSecondPassModel(
    languages: List<Language>,
    secondPassId: String?,
    entries: List<ModelEntry>,
): ModelEntry? {
    val id = secondPassId ?: return null
    return entries.firstOrNull { it.id == id && secondPassEligible(it, languages) }
}

private const val RECORD_SEPARATOR = '\u001e'
private const val FIELD_SEPARATOR = '\u001f'
private const val LAYOUT_SEPARATOR = '>'
private const val CHORD_SEPARATOR = ':'

/**
 * Encodes the devices, one record per line: `id, name, layouts, chord`. The
 * layouts are one ordered, host-cycle-ordered list; the chord is
 * `mods:scancode` in hex or empty when unset.
 */
fun encodeDevices(devices: List<Device>): String =
    devices.joinToString(RECORD_SEPARATOR.toString()) { device ->
        listOf(
            device.id,
            device.name,
            device.layoutIds.joinToString(LAYOUT_SEPARATOR.toString()),
            device.switchChord
                ?.let { "${it.mods.bits.toString(16)}${CHORD_SEPARATOR}${it.scancode.toString(16)}" }
                .orEmpty(),
        ).joinToString(FIELD_SEPARATOR.toString())
    }

/**
 * Decodes stored devices, dropping every malformed or duplicate record so a
 * damaged store degrades to fewer devices instead of poisoning the app.
 *
 * A four-field record is the current shape. A five-to-seven-field record is a
 * profile from before the rename: its language list, model pin and second-pass
 * ref are gone, and the ordered layout list and switch chord are kept, so an
 * upgrade loses nothing the device still carries.
 */
fun decodeDevices(stored: String?): List<Device> {
    if (stored.isNullOrEmpty()) return emptyList()
    val devices = mutableListOf<Device>()
    for (record in stored.split(RECORD_SEPARATOR)) {
        if (record.isEmpty()) continue
        val fields = record.split(FIELD_SEPARATOR)
        if (fields.size !in MIN_FIELD_COUNT..MAX_FIELD_COUNT) continue
        val id = fields[0]
        val name = fields[1].trim()
        val layoutIds = fields[2].split(LAYOUT_SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }
        if (id.isEmpty() || name.isEmpty() || layoutIds.isEmpty()) continue
        if (devices.any { it.id == id }) continue
        val chord = fields.getOrNull(chordField(fields.size))?.let { decodeSwitchChord(it) }
        devices.add(Device(id, name, layoutIds, chord))
    }
    return devices
}

/** The current record carries the chord at index 3; a legacy one at index 5. */
private const val MIN_FIELD_COUNT = 4
private const val MAX_FIELD_COUNT = 7
private const val CURRENT_FIELD_COUNT = 4
private const val LEGACY_CHORD_FIELD = 5

private fun chordField(size: Int): Int = if (size == CURRENT_FIELD_COUNT) 3 else LEGACY_CHORD_FIELD

/** `mods:scancode` in hex to a [SwitchChord], or null when it is not one. */
private fun decodeSwitchChord(field: String): SwitchChord? {
    val parts = field.split(CHORD_SEPARATOR)
    if (parts.size != 2) return null
    val mods = parts[0].toIntOrNull(16) ?: return null
    val scancode = parts[1].toIntOrNull(16) ?: return null
    if (scancode !in 0x01..0xff) return null
    return SwitchChord(Mods.fromBits(mods), scancode)
}
