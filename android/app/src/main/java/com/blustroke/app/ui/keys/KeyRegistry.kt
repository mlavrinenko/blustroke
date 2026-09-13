package com.blustroke.app.ui.keys

import com.blustroke.proto.ARROW_DOWN
import com.blustroke.proto.ARROW_LEFT
import com.blustroke.proto.ARROW_RIGHT
import com.blustroke.proto.ARROW_UP
import com.blustroke.proto.BACKSPACE
import com.blustroke.proto.CAPS_LOCK
import com.blustroke.proto.DELETE
import com.blustroke.proto.END
import com.blustroke.proto.ENTER
import com.blustroke.proto.ESCAPE
import com.blustroke.proto.HOME
import com.blustroke.proto.MODIFIER_USAGE_FIRST
import com.blustroke.proto.MODIFIER_USAGE_LAST
import com.blustroke.proto.Mods
import com.blustroke.proto.PAGE_DOWN
import com.blustroke.proto.PAGE_UP
import com.blustroke.proto.TAB

// The user-editable key registry: the fixed defaults plus the user's entries.
//
// One entry is a label, a HID usage ID and left-hand modifiers; the keybar
// offers every entry, and the send path admits a usage only when some entry
// names it. The defaults are the old chord allowlist, kept as named entries so
// the editor can group them; they are not editable or deletable.
//
// The whole holder is pure — no Compose, no Android — so `:app`'s JVM tests
// pin every rule without Robolectric. Persistence stores only the custom
// entries, so a future default appears without a migration.

/** One chord key: a label, a HID usage ID and left-hand modifier bits. */
data class RegistryKey(
    val id: String,
    val label: String,
    val usageId: Int,
    val modifiers: Int = 0,
)

/** `Ctrl+Alt+` for the left-hand bits, for display. */
fun modifierPrefix(modifiers: Int): String =
    buildString {
        if (modifiers and Mods.CTRL.bits != 0) append("Ctrl+")
        if (modifiers and Mods.SHIFT.bits != 0) append("Shift+")
        if (modifiers and Mods.ALT.bits != 0) append("Alt+")
    }

/**
 * The modifier bits the key registry and the command editor offer: the
 * left-hand Ctrl/Shift/Alt combination a keycap can hold. The wire carries the
 * whole HID byte; the right-hand and Gui bits arrive with the layout-switch
 * chord, which owns its own picker.
 */
val CHORD_MODIFIER_MASK: Int = 0x01 or 0x02 or 0x04

/** Why a registry edit was refused. */
enum class KeyRegistryError {
    /** The label is blank after trimming. */
    EMPTY_LABEL,

    /** The label carries a control character, which the store cannot encode. */
    LABEL_CONTROL,

    /** The usage ID is outside the keyboard page's `0x01..0xFF`. */
    USAGE_OUT_OF_RANGE,

    /** The usage ID is one of the held modifier usages `0xE0..0xE7`. */
    MODIFIER_USAGE,

    /** The modifier bits are not a left-hand combination. */
    BAD_MODIFIERS,

    /** Another entry already presses the same usage with the same modifiers. */
    DUPLICATE,
}

/** The plain-language refusal the Settings editor shows. */
val KeyRegistryError.description: String
    get() =
        when (this) {
            KeyRegistryError.EMPTY_LABEL -> "Enter a label."
            KeyRegistryError.LABEL_CONTROL -> "The label cannot contain tabs or line breaks."
            KeyRegistryError.USAGE_OUT_OF_RANGE -> "Usage ID must be 01-FF."
            KeyRegistryError.MODIFIER_USAGE -> "E0-E7 are modifier usages, not keys."
            KeyRegistryError.BAD_MODIFIERS -> "Only the left-hand modifiers are allowed."
            KeyRegistryError.DUPLICATE -> "Another key already presses that usage."
        }

/** The keys the keybar starts with, in the order the editor offers them. */
val DEFAULT_REGISTRY_KEYS: List<RegistryKey> =
    listOf(
        RegistryKey("enter", "Enter", ENTER),
        RegistryKey("tab", "Tab", TAB),
        RegistryKey("escape", "Esc", ESCAPE),
        RegistryKey("backspace", "Backspace", BACKSPACE),
        RegistryKey("caps", "Caps", CAPS_LOCK),
        RegistryKey("delete", "Del", DELETE),
        RegistryKey("home", "Home", HOME),
        RegistryKey("end", "End", END),
        RegistryKey("pageup", "PgUp", PAGE_UP),
        RegistryKey("pagedown", "PgDn", PAGE_DOWN),
        RegistryKey("arrowleft", "←", ARROW_LEFT),
        RegistryKey("arrowright", "→", ARROW_RIGHT),
        RegistryKey("arrowup", "↑", ARROW_UP),
        RegistryKey("arrowdown", "↓", ARROW_DOWN),
    )

/** The registry with only its custom entries persisted. */
data class KeyRegistry(
    val custom: List<RegistryKey> = emptyList(),
) {
    /** Defaults first, then the user's entries, in edit order. */
    val entries: List<RegistryKey> get() = DEFAULT_REGISTRY_KEYS + custom

    /** Whether any entry names [usageId]; the send path's membership gate. */
    fun containsUsage(usageId: Int): Boolean = entries.any { it.usageId == usageId }

    /**
     * Validates a candidate entry, ignoring the entry named by [exceptId] when
     * editing. Returns null when the entry may be saved.
     */
    fun validate(
        label: String,
        usageId: Int,
        modifiers: Int,
        exceptId: String? = null,
    ): KeyRegistryError? {
        if (label.isBlank()) return KeyRegistryError.EMPTY_LABEL
        if (label.any { it.isISOControl() }) return KeyRegistryError.LABEL_CONTROL
        if (usageId !in 0x01..0xff) return KeyRegistryError.USAGE_OUT_OF_RANGE
        if (usageId in MODIFIER_USAGE_FIRST..MODIFIER_USAGE_LAST) {
            return KeyRegistryError.MODIFIER_USAGE
        }
        if (modifiers and CHORD_MODIFIER_MASK.inv() != 0) return KeyRegistryError.BAD_MODIFIERS
        val duplicate =
            entries.any {
                it.id != exceptId && it.usageId == usageId && it.modifiers == modifiers
            }
        if (duplicate) return KeyRegistryError.DUPLICATE
        return null
    }

    /** Appends a validated entry under a fresh `custom-N` id. */
    fun add(
        label: String,
        usageId: Int,
        modifiers: Int,
    ): KeyRegistry {
        require(validate(label, usageId, modifiers) == null) { "invalid registry entry" }
        return copy(custom = custom + RegistryKey(nextId(), label.trim(), usageId, modifiers))
    }

    /** Rewrites one custom entry; the fixed defaults are never touched. */
    fun update(
        id: String,
        label: String,
        usageId: Int,
        modifiers: Int,
    ): KeyRegistry {
        require(validate(label, usageId, modifiers, exceptId = id) == null) {
            "invalid registry entry"
        }
        return copy(
            custom =
                custom.map {
                    if (it.id == id) RegistryKey(id, label.trim(), usageId, modifiers) else it
                },
        )
    }

    /** Removes one custom entry; a default id is left alone. */
    fun remove(id: String): KeyRegistry = copy(custom = custom.filterNot { it.id == id })

    /** The next free custom id, so an edit never renames the entry. */
    private fun nextId(): String {
        val taken = entries.map { it.id }.toSet()
        var n = 1
        while ("custom-$n" in taken) n++
        return "custom-$n"
    }
}

private const val RECORD_SEPARATOR = '\u001e'
private const val FIELD_SEPARATOR = '\u001f'

/** Encodes the custom entries, one record per line: `id, label, usage, mods`. */
fun encodeRegistry(registry: KeyRegistry): String =
    registry.custom.joinToString(RECORD_SEPARATOR.toString()) { key ->
        listOf(key.id, key.label, key.usageId.toString(16), key.modifiers.toString(16))
            .joinToString(FIELD_SEPARATOR.toString())
    }

/**
 * Decodes stored entries, dropping every malformed, duplicate or invalid record
 * so a damaged store falls back to the defaults instead of poisoning the
 * toolbar.
 */
fun decodeRegistry(stored: String?): KeyRegistry {
    if (stored.isNullOrEmpty()) return KeyRegistry()
    var registry = KeyRegistry()
    for (record in stored.split(RECORD_SEPARATOR)) {
        if (record.isEmpty()) continue
        val fields = record.split(FIELD_SEPARATOR)
        if (fields.size != 4) continue
        val id = fields[0]
        val label = fields[1]
        val usageId = fields[2].toIntOrNull(16) ?: continue
        val modifiers = fields[3].toIntOrNull(16) ?: continue
        if (id.isEmpty() || registry.entries.any { it.id == id }) continue
        if (registry.validate(label, usageId, modifiers) != null) continue
        registry = registry.copy(custom = registry.custom + RegistryKey(id, label, usageId, modifiers))
    }
    return registry
}
