package com.blustroke.app.ui.keys

import com.blustroke.app.Command
import com.blustroke.proto.CAPS_LOCK
import com.blustroke.proto.Mods

// The keycap toolbar's pure state: the visible items and their order, the
// modifier rules, the Caps Lock belief and the edit flag.
//
// An item is either a chord key or a reference to a configured command, so the
// bar can send a command's steps without typing its trigger. Nothing here
// touches Compose or Android, so `:app`'s JVM tests drive every rule — one tap
// applies a modifier to the next key, a double tap keeps it on, a locked
// modifier survives a key — without Robolectric. Edit-order logic (move, add,
// remove) lives here too, so persistence only has to store a list of ids.

/** What a keycap does when tapped. */
enum class KeyKind { SEND, MOD, CAPS, COMMAND }

/**
 * Prefixes a command reference in the persisted bar list, e.g. `@command-1`.
 * Key ids never carry it, so an older build that knows only keys drops the
 * references and keeps the rest of the bar intact.
 */
const val COMMAND_REF_PREFIX: String = "@"

/**
 * A keycap the toolbar can show and send. Modifier keys carry no scancode;
 * [mods] is the entry's fixed left-hand modifier mask, so a custom Ctrl+F5
 * sends Ctrl even with no sticky modifier held. A command keycap carries
 * [commandId] instead of a chord and plays that command's steps.
 */
data class Keycap(
    val id: String,
    val label: String,
    val kind: KeyKind,
    val scancode: Int = 0,
    val mods: Int = 0,
    val commandId: String = "",
)

/** A modifier in plain terms: off, applies to the next key, or stays on. */
enum class ModState { OFF, ONCE, LOCKED }

/** Two taps on a modifier within this window count as a double tap. */
const val DOUBLE_TAP_MS: Long = 320L

/** The sticky modifier keycaps; they carry no chord of their own. */
val MODIFIER_KEYS: List<Keycap> =
    listOf(
        Keycap("shift", "Shift", KeyKind.MOD),
        Keycap("ctrl", "Ctrl", KeyKind.MOD),
    )

/** The registry entry as a toolbar keycap; Caps Lock keeps its toggle role. */
fun RegistryKey.toKeycap(): Keycap =
    if (usageId == CAPS_LOCK && modifiers == 0) {
        Keycap(id, label, KeyKind.CAPS, usageId)
    } else {
        Keycap(id, label, KeyKind.SEND, usageId, modifiers)
    }

/** Every keycap the toolbar knows: the registry, then Shift and Ctrl. */
fun registryCatalog(registry: KeyRegistry): List<Keycap> = registry.entries.map { it.toKeycap() } + MODIFIER_KEYS

/** A configured command as a toolbar item; the id is its persisted reference. */
fun Command.toKeycap(): Keycap = Keycap(COMMAND_REF_PREFIX + id, trigger, KeyKind.COMMAND, commandId = id)

/** The editor's whole catalog: the registry keys, then the configured commands. */
fun keybarCatalog(
    registry: KeyRegistry,
    commands: List<Command>,
): List<Keycap> = registryCatalog(registry) + commands.map { it.toKeycap() }

/** The command a command keycap points at, or null when it has been deleted. */
fun Keycap.referencedCommand(commands: List<Command>): Command? =
    if (kind == KeyKind.COMMAND) commands.firstOrNull { it.id == commandId } else null

/** The keys the toolbar starts with, in order. */
val DEFAULT_KEYS: List<Keycap> =
    listOf(
        DEFAULT_REGISTRY_KEYS.first { it.id == "enter" }.toKeycap(),
        DEFAULT_REGISTRY_KEYS.first { it.id == "tab" }.toKeycap(),
        MODIFIER_KEYS.first { it.id == "shift" },
        MODIFIER_KEYS.first { it.id == "ctrl" },
        DEFAULT_REGISTRY_KEYS.first { it.id == "caps" }.toKeycap(),
    )

/** The editor's state. [lastTap] is timing bookkeeping for the double-tap rule. */
data class KeybarState(
    val keys: List<Keycap> = DEFAULT_KEYS,
    val mods: Map<String, ModState> = emptyMap(),
    val capsOn: Boolean = false,
    val editing: Boolean = false,
    val lastTap: Map<String, Long> = emptyMap(),
)

/** Applies a modifier tap, telling a single from a double by [nowMillis]. */
fun KeybarState.tapModifier(
    id: String,
    nowMillis: Long,
): KeybarState {
    val previous = lastTap[id] ?: 0L
    val doubled = previous != 0L && nowMillis - previous < DOUBLE_TAP_MS
    val current = mods[id] ?: ModState.OFF
    val next =
        if (doubled) {
            if (current == ModState.LOCKED) ModState.OFF else ModState.LOCKED
        } else {
            if (current == ModState.OFF) ModState.ONCE else ModState.OFF
        }
    return copy(
        mods = mods + (id to next),
        lastTap = lastTap + (id to if (doubled) 0L else nowMillis),
    )
}

/** Whether modifier [id] should hold the next chord (one-shot or locked). */
private fun KeybarState.held(id: String): Boolean = mods[id] == ModState.ONCE || mods[id] == ModState.LOCKED

/** The modifier bits a chord holds right now. */
fun KeybarState.activeMods(): Mods {
    var bits = 0
    if (held("ctrl")) bits = bits or Mods.CTRL.bits
    if (held("shift")) bits = bits or Mods.SHIFT.bits
    return Mods.fromBits(bits)
}

/** A send key's chord: the modifiers it carries and the state after the press. */
data class KeyChord(
    val label: String,
    val mods: Mods,
    val scancode: Int,
    val state: KeybarState,
)

/** Builds the chord a send key produces, or null for a modifier or Caps. */
fun KeybarState.chord(key: Keycap): KeyChord? {
    if (key.kind != KeyKind.SEND) return null
    val active = activeMods()
    val mods = Mods.fromBits(active.bits or key.mods)
    return KeyChord(key.label, mods, key.scancode, clearOneShot())
}

/** A one-shot modifier is spent by the next key; a locked one stays on. */
private fun KeybarState.clearOneShot(): KeybarState =
    copy(mods = mods.mapValues { (_, mode) -> if (mode == ModState.ONCE) ModState.OFF else mode })

/** Flips the local Caps Lock belief; the caller sends `0x39` to match it. */
fun KeybarState.toggleCaps(): KeybarState = copy(capsOn = !capsOn)

/** Forgets a believed Caps Lock; the caller sends `0x39` to turn it off. */
fun KeybarState.clearCaps(): KeybarState = copy(capsOn = false)

/** Enters edit mode. */
fun KeybarState.startEditing(): KeybarState = copy(editing = true)

/** Leaves edit mode. */
fun KeybarState.stopEditing(): KeybarState = copy(editing = false)

/** Enters edit mode from outside it, leaves it from inside. */
fun KeybarState.toggleEditing(): KeybarState = copy(editing = !editing)

/** Moves the key at [from] to [to]; out-of-range moves are ignored. */
fun KeybarState.moveKey(
    from: Int,
    to: Int,
): KeybarState {
    if (from !in keys.indices || to !in keys.indices || from == to) return this
    val moved = keys.toMutableList()
    val key = moved.removeAt(from)
    moved.add(to, key)
    return copy(keys = moved)
}

/** Removes the first key with [id]; the catalog keeps it re-addable. */
fun KeybarState.removeKey(id: String): KeybarState = copy(keys = keys.filterNot { it.id == id })

/** Appends [key] unless it is already shown. */
fun KeybarState.addKey(key: Keycap): KeybarState = if (keys.any { it.id == key.id }) this else copy(keys = keys + key)

/** The catalog keys not currently shown, in catalog order. */
fun KeybarState.addableKeys(catalog: List<Keycap>): List<Keycap> = catalog.filter { candidate -> keys.none { it.id == candidate.id } }

/** The visible ids, comma-separated, for persistence; a command keeps its `@` reference. */
fun encodeKeyIds(keys: List<Keycap>): String = keys.joinToString(",") { it.id }

/**
 * Maps a persisted id list back to catalog items, dropping unknown ids (a key
 * this build no longer offers, a registry entry the user deleted, or a command
 * the user deleted) and falling back to the defaults when nothing maps, so a
 * fresh or damaged store still renders a usable bar.
 */
fun decodeKeyIds(
    stored: String?,
    catalog: List<Keycap>,
): List<Keycap> {
    val ids = stored?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
    if (ids.isNullOrEmpty()) return DEFAULT_KEYS
    val byId = catalog.associateBy { it.id }
    val keys = ids.mapNotNull { byId[it] }.distinctBy { it.id }
    return keys.ifEmpty { DEFAULT_KEYS }
}
