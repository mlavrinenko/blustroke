package com.blustroke.app.ui.settings

import com.blustroke.proto.Mods

/**
 * One physical key on the drawn keyboard: its HID usage and the legend on its
 * cap. The legends are keyboard symbols, not prose, so they stay in code.
 */
data class DrawnKey(
    val scancode: Int,
    val label: String,
)

/**
 * The main alphanumeric block, one list per physical row. Modifier usages are
 * deliberately absent — a layout picks its modifiers with the level chips, and
 * a modifier usage is not a valid entry scancode.
 */
val KEYBOARD_ROWS: List<List<DrawnKey>> =
    listOf(
        row(
            "`" to 0x35,
            "1" to 0x1e,
            "2" to 0x1f,
            "3" to 0x20,
            "4" to 0x21,
            "5" to 0x22,
            "6" to 0x23,
            "7" to 0x24,
            "8" to 0x25,
            "9" to 0x26,
            "0" to 0x27,
            "-" to 0x2d,
            "=" to 0x2e,
            "Backspace" to 0x2a,
        ),
        row(
            "Tab" to 0x2b,
            "Q" to 0x14,
            "W" to 0x1a,
            "E" to 0x08,
            "R" to 0x15,
            "T" to 0x17,
            "Y" to 0x1c,
            "U" to 0x18,
            "I" to 0x0c,
            "O" to 0x12,
            "P" to 0x13,
            "[" to 0x2f,
            "]" to 0x30,
            "\\" to 0x31,
        ),
        row(
            "Caps" to 0x39,
            "A" to 0x04,
            "S" to 0x16,
            "D" to 0x07,
            "F" to 0x09,
            "G" to 0x0a,
            "H" to 0x0b,
            "J" to 0x0d,
            "K" to 0x0e,
            "L" to 0x0f,
            ";" to 0x33,
            "'" to 0x34,
            "Enter" to 0x28,
        ),
        row(
            "Z" to 0x1d,
            "X" to 0x1b,
            "C" to 0x06,
            "V" to 0x19,
            "B" to 0x05,
            "N" to 0x11,
            "M" to 0x10,
            "," to 0x36,
            "." to 0x37,
            "/" to 0x38,
            "Space" to 0x2c,
        ),
    )

private fun row(vararg keys: Pair<String, Int>): List<DrawnKey> = keys.map { (label, scancode) -> DrawnKey(scancode, label) }

/** The cap legend for [scancode], or its hex usage when it is not drawn. */
fun keyLabel(scancode: Int): String =
    KEYBOARD_ROWS.flatten().firstOrNull { it.scancode == scancode }?.label
        ?: "0x%02X".format(scancode)

/** The seven modifier bits a layout level may hold, with their labels. */
val LAYOUT_LEVEL_MODIFIERS: List<Pair<String, Int>> =
    listOf(
        "Ctrl" to Mods.CTRL.bits,
        "Shift" to Mods.SHIFT.bits,
        "Alt" to Mods.ALT.bits,
        "Super" to Mods.GUI.bits,
        "AltGr" to Mods.RALT.bits,
        "RCtrl" to Mods.RCTRL.bits,
        "RShift" to Mods.RSHIFT.bits,
    )

/** "Shift+AltGr" for [mods], or "None" when no bit is held. */
fun modsLabel(mods: Mods): String {
    val held = LAYOUT_LEVEL_MODIFIERS.filter { mods.bits and it.second != 0 }.joinToString("+") { it.first }
    return held.ifEmpty { "None" }
}
