package com.blustroke.app

import com.blustroke.proto.Frame
import com.blustroke.proto.Mods

/**
 * The dongle protocol version this app needs for its key chord.
 */
const val REQUIRED_PROTOCOL_VERSION: Int = 1

const val EXTENDED_MODIFIER_VERSION: Int = 2

const val CLEAR_BOND_VERSION: Int = 3

const val PAIRING_VERSION: Int = 4

const val MODIFIER_ONLY_VERSION: Int = 5

/** The modifier bits every protocol version carries: left Ctrl, Shift and Alt. */
private const val LEGACY_MODIFIER_MASK: Int = 0x07

fun chordSupported(version: Int): Boolean = version >= REQUIRED_PROTOCOL_VERSION

fun clearBondSupported(version: Int): Boolean = version >= CLEAR_BOND_VERSION

fun pairingSupported(version: Int): Boolean = version >= PAIRING_VERSION

fun modifierOnlySupported(version: Int): Boolean = version >= MODIFIER_ONLY_VERSION

/** The bits in [mods] that a dongle reporting [version] cannot decode. */
fun unsupportedModifierBits(
    mods: Mods,
    version: Int,
): Int = if (version >= EXTENDED_MODIFIER_VERSION) 0 else mods.bits and LEGACY_MODIFIER_MASK.inv()

fun protocolVersionFrom(bytes: ByteArray?): Int {
    val decoded = runCatching { bytes?.let { Frame.decode(it) } }.getOrNull() ?: return 0
    return when (val frame = decoded.first) {
        is Frame.Version -> frame.version
        else -> 0
    }
}
