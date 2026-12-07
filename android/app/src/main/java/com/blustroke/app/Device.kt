package com.blustroke.app

import com.blustroke.proto.Mods
import com.blustroke.proto.SwitchChord

/**
 * The operating system of the computer a device names.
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
 */
data class Device(
    val id: String,
    val name: String,
    val layoutIds: List<String>,
    val switchChord: SwitchChord? = null,
    val os: HostOs = HostOs.LINUX,
)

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

fun deviceDraft(
    name: String = "",
    layoutIds: List<String> = listOf(LayoutCatalog.DEFAULT_ID),
    os: HostOs = HostOs.LINUX,
): Device = Device(id = "", name = name, layoutIds = layoutIds, switchChord = null, os = os)

fun deviceBook(stored: DeviceBook?): DeviceBook = stored ?: DeviceBook(emptyList(), null)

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

fun firstDeviceMatch(
    entry: ModelEntry,
    devices: List<Device>,
    layouts: LayoutCatalog,
): DeviceMatch? = deviceMatches(entry, devices, layouts).firstOrNull()

fun languagesInUse(
    derived: List<Language>,
    main: ModelEntry?,
): List<Language> = derived.ifEmpty { main?.languages?.languages.orEmpty() }

fun autoDeviceLayout(
    entry: ModelEntry,
    layouts: LayoutCatalog,
): String? {
    val language = entry.languages.languages.singleOrNull() ?: return null
    return layouts.builtIn.firstOrNull { it.language == language }?.id
}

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

fun resolveDictationModel(
    languages: List<Language>,
    globalModelId: String?,
    entries: List<ModelEntry>,
): ModelEntry {
    require(entries.isNotEmpty()) { "the model catalog is empty" }
    // An explicit pick always wins, even when a device types languages it
    // cannot recognize: the activation picker said so, and silently swapping
    // the model would undo the user's choice.
    entries.firstOrNull { it.id == globalModelId }?.let { return it }
    if (languages.isEmpty()) return entries.first { it.isDefault }
    val covering = entries.filter { it.coversFirst(languages) }
    if (covering.isEmpty()) return entries.first { it.isDefault }
    val rank =
        compareBy<ModelEntry> { entry ->
            if (entry.isStreaming) 1 else 0
        }.thenBy { entry ->
            languages.count { entry.languages.supports(it) }
        }.thenBy { entry -> if (entry.isDefault) 1 else 0 }
    return covering.reduce { best, entry -> if (rank.compare(entry, best) > 0) entry else best }
}

fun missingLanguages(
    device: Device?,
    model: ModelEntry?,
    layouts: LayoutCatalog,
): List<Language> {
    if (device == null || model == null) return emptyList()
    return deviceLanguages(device, layouts).filterNot { model.languages.supports(it) }
}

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

private const val RECORD_SEPARATOR = '\u001e'
private const val FIELD_SEPARATOR = '\u001f'
private const val LAYOUT_SEPARATOR = '>'
private const val CHORD_SEPARATOR = ':'
private const val TYPING_SEPARATOR = ','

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

private fun decodeSwitchChord(field: String): SwitchChord? {
    val parts = field.split(CHORD_SEPARATOR)
    if (parts.size != 2) return null
    val mods = parts[0].toIntOrNull(16) ?: return null
    val scancode = parts[1].toIntOrNull(16) ?: return null
    if (scancode !in 0x00..0xff) return null
    if (scancode == 0 && mods == 0) return null
    return SwitchChord(Mods.fromBits(mods), scancode)
}
