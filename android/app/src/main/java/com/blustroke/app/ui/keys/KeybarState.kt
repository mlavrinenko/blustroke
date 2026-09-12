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
import com.blustroke.proto.Mods
import com.blustroke.proto.PAGE_DOWN
import com.blustroke.proto.PAGE_UP
import com.blustroke.proto.TAB

/**
 * The keycap toolbar's pure state: the visible keys and their order, the
 * modifier rules, the Caps Lock belief and the edit flag.
 *
 * Nothing here touches Compose or Android, so `:app`'s JVM tests drive every
 * rule — one tap applies a modifier to the next key, a double tap keeps it on,
 * a locked modifier survives a key — without Robolectric. Edit-order logic
 * (move, add, remove) lives here too, so persistence only has to store a list
 * of ids.
 */

/** What a keycap does when tapped. */
enum class KeyKind { SEND, MOD, CAPS }

/** A keycap the toolbar can show and send. Modifier keys carry no scancode. */
data class Keycap(val id: String, val label: String, val kind: KeyKind, val scancode: Int = 0)

/** A modifier in plain terms: off, applies to the next key, or stays on. */
enum class ModState { OFF, ONCE, LOCKED }

/** Two taps on a modifier within this window count as a double tap. */
const val DOUBLE_TAP_MS: Long = 320L

/** The keys the toolbar starts with, in order. */
val DEFAULT_KEYS: List<Keycap> = listOf(
    Keycap("enter", "Enter", KeyKind.SEND, ENTER),
    Keycap("tab", "Tab", KeyKind.SEND, TAB),
    Keycap("shift", "Shift", KeyKind.MOD),
    Keycap("ctrl", "Ctrl", KeyKind.MOD),
    Keycap("caps", "Caps", KeyKind.CAPS, CAPS_LOCK),
)

/**
 * The other allowlisted chord keys edit mode can add. There are no arbitrary
 * labels: a key the phone cannot encode is not offered.
 */
val ADDABLE_KEYS: List<Keycap> = listOf(
    Keycap("escape", "Esc", KeyKind.SEND, ESCAPE),
    Keycap("backspace", "Backspace", KeyKind.SEND, BACKSPACE),
    Keycap("delete", "Del", KeyKind.SEND, DELETE),
    Keycap("home", "Home", KeyKind.SEND, HOME),
    Keycap("end", "End", KeyKind.SEND, END),
    Keycap("pageup", "PgUp", KeyKind.SEND, PAGE_UP),
    Keycap("pagedown", "PgDn", KeyKind.SEND, PAGE_DOWN),
    Keycap("arrowleft", "←", KeyKind.SEND, ARROW_LEFT),
    Keycap("arrowright", "→", KeyKind.SEND, ARROW_RIGHT),
    Keycap("arrowup", "↑", KeyKind.SEND, ARROW_UP),
    Keycap("arrowdown", "↓", KeyKind.SEND, ARROW_DOWN),
)

/** Every key the toolbar knows, defaults first then the addable ones. */
val KEY_CATALOG: List<Keycap> = DEFAULT_KEYS + ADDABLE_KEYS

private val CATALOG_BY_ID: Map<String, Keycap> = KEY_CATALOG.associateBy { it.id }

/** The editor's state. [lastTap] is timing bookkeeping for the double-tap rule. */
data class KeybarState(
    val keys: List<Keycap> = DEFAULT_KEYS,
    val mods: Map<String, ModState> = emptyMap(),
    val capsOn: Boolean = false,
    val editing: Boolean = false,
    val lastTap: Map<String, Long> = emptyMap(),
)

/** Applies a modifier tap, telling a single from a double by [nowMillis]. */
fun KeybarState.tapModifier(id: String, nowMillis: Long): KeybarState {
    val previous = lastTap[id] ?: 0L
    val doubled = previous != 0L && nowMillis - previous < DOUBLE_TAP_MS
    val current = mods[id] ?: ModState.OFF
    val next = if (doubled) {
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
private fun KeybarState.held(id: String): Boolean =
    mods[id] == ModState.ONCE || mods[id] == ModState.LOCKED

/** The modifier bits a chord holds right now. */
fun KeybarState.activeMods(): Mods {
    var bits = 0
    if (held("ctrl")) bits = bits or Mods.CTRL.bits
    if (held("shift")) bits = bits or Mods.SHIFT.bits
    return Mods.fromBits(bits) ?: Mods.NONE
}

/** A send key's chord: the modifiers it carries and the state after the press. */
data class KeyChord(val label: String, val mods: Mods, val scancode: Int, val state: KeybarState)

/** Builds the chord a send key produces, or null for a modifier or Caps. */
fun KeybarState.chord(key: Keycap): KeyChord? {
    if (key.kind != KeyKind.SEND) return null
    return KeyChord(key.label, activeMods(), key.scancode, clearOneShot())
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
fun KeybarState.moveKey(from: Int, to: Int): KeybarState {
    if (from !in keys.indices || to !in keys.indices || from == to) return this
    val moved = keys.toMutableList()
    val key = moved.removeAt(from)
    moved.add(to, key)
    return copy(keys = moved)
}

/** Removes the first key with [id]; the catalog keeps it re-addable. */
fun KeybarState.removeKey(id: String): KeybarState =
    copy(keys = keys.filterNot { it.id == id })

/** Appends [key] unless it is already shown. */
fun KeybarState.addKey(key: Keycap): KeybarState =
    if (keys.any { it.id == key.id }) this else copy(keys = keys + key)

/** The catalog keys not currently shown, in catalog order. */
fun KeybarState.addableKeys(): List<Keycap> =
    KEY_CATALOG.filter { candidate -> keys.none { it.id == candidate.id } }

/** The visible key ids, comma-separated, for persistence. */
fun encodeKeyIds(keys: List<Keycap>): String = keys.joinToString(",") { it.id }

/**
 * Maps a persisted id list back to catalog keys, dropping unknown ids (a key
 * this build no longer offers) and falling back to the defaults when nothing
 * maps, so a fresh or damaged store still renders a usable bar.
 */
fun decodeKeyIds(stored: String?): List<Keycap> {
    val ids = stored?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
    if (ids.isNullOrEmpty()) return DEFAULT_KEYS
    val keys = ids.mapNotNull { CATALOG_BY_ID[it] }.distinctBy { it.id }
    return keys.ifEmpty { DEFAULT_KEYS }
}
