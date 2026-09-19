package com.blustroke.app

import com.blustroke.proto.Mods
import com.blustroke.proto.SwitchChord

/**
 * The operating system of the computer a device names. It is the key the
 * typing plan resolves a per-OS layout table by; Linux is the table every
 * build ships and the default for a device stored before the field existed.
 * The labels are proper nouns, so they are not translated.
 */
enum class HostOs(
    val id: String,
    val label: String,
) {
    LINUX("linux", "Linux"),
    WINDOWS("windows", "Windows"),
    MACOS("macos", "macOS"),
    ;

    companion object {
        /** The OS [id] names, or null when it is not one this build knows. */
        fun fromId(id: String?): HostOs? = entries.firstOrNull { it.id == id }
    }
}

/**
 * One remote computer's typing setup: the host keyboard layouts the dongle
 * types through ([layoutIds], in the order the host cycles them), the
 * [switchChord] that cycles them and the [os] that picks the per-OS layout
 * table. A device is deliberately nothing but machine information — no
 * languages, no model references. The languages follow from the layouts
 * ([deviceLanguages]) and the model is a global choice that the Models
 * screen binds to a device at activation time.
 *
 * A device is pure data: the rules live in [DeviceBook] and the Android store
 * in [DevicePrefs], so the interesting half is exercised by JVM tests.
 */
data class Device(
    val id: String,
    val name: String,
    val layoutIds: List<String>,
    val switchChord: SwitchChord? = null,
    val os: HostOs = HostOs.LINUX,
)

/**
 * A stable key for "the live session must be rebuilt when this changes": the
 * host OS, the ordered layout ids and the switch chord, so a reorder, an
 * added layout, a new chord or a different OS restarts dictation instead of
 * leaving the old table in force.
 */
fun Device.layoutSignature(): String {
    val layouts = layoutIds.joinToString(">")
    val chord = switchChord?.let { "${it.mods.bits.toString(16)}:${it.scancode.toString(16)}" }.orEmpty()
    return "${os.id}|$layouts|$chord"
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
        os: HostOs,
        switchChord: SwitchChord? = null,
    ): DeviceBook {
        val device = Device(nextId(), name.trim(), layoutIds.distinct(), switchChord, os)
        return copy(devices = devices + device, activeId = activeId ?: device.id)
    }

    /** Replaces one device's fields, keeping its id. */
    fun update(
        id: String,
        name: String,
        layoutIds: List<String>,
        os: HostOs,
        switchChord: SwitchChord? = null,
    ): DeviceBook =
        copy(
            devices =
                devices.map { device ->
                    if (device.id == id) {
                        device.copy(
                            name = name.trim(),
                            layoutIds = layoutIds.distinct(),
                            switchChord = switchChord,
                            os = os,
                        )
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

    /**
     * Copies one device under a free name; the copy is not activated.
     * [copyFormat] is the localized `%1$s copy` pattern.
     */
    fun duplicate(
        id: String,
        copyFormat: String,
    ): DeviceBook {
        val source = devices.firstOrNull { it.id == id } ?: return this
        val copy = source.copy(id = nextId(), name = uniqueName(String.format(copyFormat, source.name)))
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
 * The starting values a new device's editor opens with: [name], [layoutIds]
 * and [os], defaulting to the US layout on Linux and no name. The Models
 * activation flow passes a prefill (a layout per language the model covers, a
 * name from the model), so creating the first device is one save.
 */
fun deviceDraft(
    name: String = "",
    layoutIds: List<String> = listOf(LayoutCatalog.DEFAULT_ID),
    os: HostOs = HostOs.LINUX,
): Device = Device(id = "", name = name, layoutIds = layoutIds, switchChord = null, os = os)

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
        .mapNotNull { layouts.resolve(it, device?.os).language }
        .distinct()

/** True when [entry] recognizes every language in [languages]. */
fun ModelEntry.covers(languages: List<Language>): Boolean = languages.all { this.languages.supports(it) }

/** True when [entry] recognizes the first language dictation falls back to. */
private fun ModelEntry.coversFirst(languages: List<Language>): Boolean =
    languages.firstOrNull()?.let { this.languages.supports(it) } ?: true

/** How well one model fits one device, in the picker's display order. */
enum class DeviceFit { FULL, PARTIAL, NONE }

/** One device's fit for a model, with the languages it cannot recognize. */
data class DeviceMatch(
    val device: Device,
    val fit: DeviceFit,
    val missing: List<Language>,
)

/**
 * Every device with its fit for [entry], full fits first and the given order
 * kept inside a fit. A device whose layouts name no language is a full fit:
 * there is nothing to check, and unknown never blocks activation.
 */
fun deviceMatches(
    entry: ModelEntry,
    devices: List<Device>,
    layouts: LayoutCatalog,
): List<DeviceMatch> =
    devices
        .map { device ->
            val derived = deviceLanguages(device, layouts)
            val missing = derived.filterNot { entry.languages.supports(it) }
            val fit =
                when {
                    missing.isEmpty() -> DeviceFit.FULL
                    missing.size < derived.size -> DeviceFit.PARTIAL
                    else -> DeviceFit.NONE
                }
            DeviceMatch(device, fit, missing)
        }.sortedBy { it.fit.ordinal }

/**
 * The device a long-press on a model's radio activates on without opening the
 * picker: the first match, i.e. a full-fitting device when the book has one.
 * Null only when there is no device to pick, which sends the caller back to
 * the tap flow.
 */
fun firstDeviceMatch(
    entry: ModelEntry,
    devices: List<Device>,
    layouts: LayoutCatalog,
): DeviceMatch? = deviceMatches(entry, devices, layouts).firstOrNull()

/**
 * The languages dictation uses: the device's derived list, or the active
 * model's coverage when no layout names one (a fresh install, a custom-only
 * device), so a second pass is checked against what is actually recognized.
 */
fun languagesInUse(
    derived: List<Language>,
    main: ModelEntry?,
): List<Language> = derived.ifEmpty { main?.languages?.languages.orEmpty() }

/**
 * The built-in layout for [entry] when the model recognizes exactly one
 * language and a shipped layout types it, so the first device can be created
 * without opening the editor. Null sends the user to the editor instead.
 */
fun autoDeviceLayout(
    entry: ModelEntry,
    layouts: LayoutCatalog,
): String? {
    val language = entry.languages.languages.singleOrNull() ?: return null
    return layouts.builtIn.firstOrNull { it.language == language }?.id
}

/**
 * The device editor prefill for [entry]: a layout for every covered language
 * that ships one, the US layout when none does (the editor needs a row to
 * start from), and the model's language label as a name.
 */
fun activationSeed(
    entry: ModelEntry,
    layouts: LayoutCatalog,
    languages: LanguageCatalog,
): Device {
    val matched =
        entry.languages.languages
            .mapNotNull { language -> layouts.builtIn.firstOrNull { it.language == language }?.id }
            .distinct()
    return deviceDraft(
        name = languages.label(entry.languages),
        layoutIds = matched.ifEmpty { listOf(LayoutCatalog.DEFAULT_ID) },
    )
}

/**
 * The catalog entry dictation uses. The global choice is authoritative: an
 * explicit pick wins even when a device types languages it cannot recognize,
 * because activation showed the fit and the user confirmed. Without a usable
 * pick, the entry covering the most derived languages wins and the catalog
 * default breaks the tie; nothing covering the first language, or no derived
 * languages at all, means the default. Only streaming entries compete; an
 * offline entry is a second pass, never the live recognizer.
 */
fun resolveDictationModel(
    languages: List<Language>,
    globalModelId: String?,
    entries: List<ModelEntry>,
): ModelEntry {
    val streaming = entries.filter { it.isStreaming }
    require(streaming.isNotEmpty()) { "the model catalog has no streaming entries" }
    // An explicit pick always wins, even when a device types languages it
    // cannot recognize: the activation picker said so, and silently swapping
    // the model would undo the user's choice.
    streaming.firstOrNull { it.id == globalModelId }?.let { return it }
    if (languages.isEmpty()) return streaming.first { it.isDefault }
    val covering = streaming.filter { it.coversFirst(languages) }
    if (covering.isEmpty()) return streaming.first { it.isDefault }
    val rank =
        compareBy<ModelEntry> { entry ->
            languages.count { entry.languages.supports(it) }
        }.thenBy { entry -> if (entry.isDefault) 1 else 0 }
    return covering.reduce { best, entry -> if (rank.compare(entry, best) > 0) entry else best }
}

/**
 * The languages [device] derives that [model] cannot recognize, or nothing
 * when either side is unknown or the model covers them all. The Dictate
 * warning and the Models active row both show what this returns.
 */
fun missingLanguages(
    device: Device?,
    model: ModelEntry?,
    layouts: LayoutCatalog,
): List<Language> {
    if (device == null || model == null) return emptyList()
    return deviceLanguages(device, layouts).filterNot { model.languages.supports(it) }
}

/**
 * The compact one-line summary of a device: the host OS when it is not the
 * Linux default, the layout cycle and the languages those layouts derive, as
 * the Devices screen and the model picker both show it.
 */
fun deviceSummary(
    device: Device,
    layouts: LayoutCatalog,
    languages: LanguageCatalog,
): String {
    val host = device.os.takeIf { it != HostOs.LINUX }?.label
    val cycle = device.layoutIds.joinToString(" → ") { layouts.name(it) }
    val derived = languages.label(deviceLanguages(device, layouts))
    return listOfNotNull(host, cycle, derived).filter { it.isNotEmpty() }.joinToString(" · ")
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
private const val TYPING_SEPARATOR = ','

/**
 * Encodes the devices, one record per line: `id, name, layouts, chord,os`.
 * The layouts are one ordered, host-cycle-ordered list; the typing field is
 * the chord, `mods:scancode` in hex, a comma and the OS id, either part empty
 * when unset.
 */
fun encodeDevices(devices: List<Device>): String =
    devices.joinToString(RECORD_SEPARATOR.toString()) { device ->
        val chord =
            device.switchChord
                ?.let { "${it.mods.bits.toString(16)}${CHORD_SEPARATOR}${it.scancode.toString(16)}" }
                .orEmpty()
        listOf(
            device.id,
            device.name,
            device.layoutIds.joinToString(LAYOUT_SEPARATOR.toString()),
            "$chord$TYPING_SEPARATOR${device.os.id}",
        ).joinToString(FIELD_SEPARATOR.toString())
    }

/**
 * Decodes stored devices, dropping every malformed or duplicate record so a
 * damaged store degrades to fewer devices instead of poisoning the app.
 *
 * A four-field record is the current shape. Its typing field carries the
 * chord and the OS id joined by a comma; a record from before the OS existed
 * has no comma and reads as Linux. A five-to-seven-field record is a profile
 * from before the rename: its language list, model pin and second-pass ref are
 * gone, and the ordered layout list and switch chord are kept, so an upgrade
 * loses nothing the device still carries.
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
        val typing = fields.getOrNull(typingField(fields.size)).orEmpty()
        val parts = typing.split(TYPING_SEPARATOR, limit = 2)
        val chord = decodeSwitchChord(parts[0])
        val os = HostOs.fromId(parts.getOrNull(1)) ?: HostOs.LINUX
        devices.add(Device(id, name, layoutIds, chord, os))
    }
    return devices
}

/** The current record carries the typing field at index 3; a legacy one at 5. */
private const val MIN_FIELD_COUNT = 4
private const val MAX_FIELD_COUNT = 7
private const val CURRENT_FIELD_COUNT = 4
private const val LEGACY_CHORD_FIELD = 5

private fun typingField(size: Int): Int = if (size == CURRENT_FIELD_COUNT) 3 else LEGACY_CHORD_FIELD

/** `mods:scancode` in hex to a [SwitchChord], or null when it is not one. */
private fun decodeSwitchChord(field: String): SwitchChord? {
    val parts = field.split(CHORD_SEPARATOR)
    if (parts.size != 2) return null
    val mods = parts[0].toIntOrNull(16) ?: return null
    val scancode = parts[1].toIntOrNull(16) ?: return null
    if (scancode !in 0x01..0xff) return null
    return SwitchChord(Mods.fromBits(mods), scancode)
}
