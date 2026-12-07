package com.blustroke.app

import com.blustroke.proto.Frame
import com.blustroke.proto.Mods

/**
 * The dongle protocol version this app needs for its key chord. Version 0 is
 * the sentinel for firmware older than the version handshake; version 1 is the
 * first that decodes a `0x05` chord.
 */
const val REQUIRED_PROTOCOL_VERSION: Int = 1

/**
 * The first protocol version whose chord modifier byte carries all eight HID
 * bits. Version 1 accepted only left Ctrl/Shift/Alt; an older dongle rejects
 * any other bit as a decode error, which loses the frame, so the app must
 * never send one.
 */
const val EXTENDED_MODIFIER_VERSION: Int = 2

/**
 * The first protocol version whose firmware decodes the `0x07` clear-bond
 * frame. Older firmware answers it with an unknown-opcode decode error and
 * drops the frame, so Forget must not send it and says to update instead.
 */
const val CLEAR_BOND_VERSION: Int = 3

/**
 * The first protocol version whose firmware owns pairing: a pairing-state
 * characteristic to follow and a control characteristic to arm. Older
 * firmware can still dictate once bonded, but the app cannot pair it, so the
 * Pair affordance says to update instead.
 */
const val PAIRING_VERSION: Int = 4

/**
 * The first protocol version whose firmware decodes a chord with no key: the
 * boot report's zero scancode, for a modifier-only hotkey such as Alt+Shift.
 * Older firmware rejects it as a disallowed key and drops the frame, so the
 * app must never send one.
 */
const val MODIFIER_ONLY_VERSION: Int = 5

/** The modifier bits every protocol version carries: left Ctrl, Shift and Alt. */
private const val LEGACY_MODIFIER_MASK: Int = 0x07

/**
 * Whether a dongle reporting [version] supports the Send Enter / Ctrl+Enter
 * chord controls.
 *
 * Version 0 is the sentinel for firmware older than the version handshake: the
 * link, text and dictation still work, but the firmware drops the `0x06`-era
 * chord silently, so the controls are disabled and the screen names the fix.
 */
fun chordSupported(version: Int): Boolean = version >= REQUIRED_PROTOCOL_VERSION

/**
 * Whether a dongle reporting [version] can clear its stored bond over the
 * wire. A version below [CLEAR_BOND_VERSION] would drop the frame as an
 * unknown opcode, so the app reports the firmware instead of sending.
 */
fun clearBondSupported(version: Int): Boolean = version >= CLEAR_BOND_VERSION

/**
 * Whether a dongle reporting [version] supports app-driven pairing (follow
 * the state characteristic, arm the window). An older dongle dictates if it
 * already holds a bond, but the Pair screen can only ask for an update.
 */
fun pairingSupported(version: Int): Boolean = version >= PAIRING_VERSION

/**
 * Whether a dongle reporting [version] can press a modifier-only chord. An
 * older dongle drops the frame as a disallowed key, so the app reports the
 * firmware instead of sending.
 */
fun modifierOnlySupported(version: Int): Boolean = version >= MODIFIER_ONLY_VERSION

/** The bits in [mods] that a dongle reporting [version] cannot decode. */
fun unsupportedModifierBits(
    mods: Mods,
    version: Int,
): Int = if (version >= EXTENDED_MODIFIER_VERSION) 0 else mods.bits and LEGACY_MODIFIER_MASK.inv()

/**
 * Reads the dongle's protocol version from the version characteristic's raw
 * bytes.
 *
 * A missing characteristic ([bytes] null), a short or undecodable value, or a
 * frame that is not a version all map to 0. This is the compatibility
 * decision's only input, so it never throws on a stale dongle.
 */
fun protocolVersionFrom(bytes: ByteArray?): Int {
    val decoded = runCatching { bytes?.let { Frame.decode(it) } }.getOrNull() ?: return 0
    return when (val frame = decoded.first) {
        is Frame.Version -> frame.version
        else -> 0
    }
}
