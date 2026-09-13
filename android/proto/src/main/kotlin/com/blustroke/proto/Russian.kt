package com.blustroke.proto

/**
 * The Russian ЙЦУКЕН layout, as XKB's `ru` rule maps it onto a PC keyboard.
 *
 * Letters sit on the same physical keys as their QWERTY neighbours (й on Q, ц
 * on W, …), so the scancodes are the US table's positions; uppercase is Shift
 * plus the unshifted key. Digits keep the US positions, while Shift turns them
 * into the Russian punctuation set (`!`, `"`, `№`, `;`, `%`, `:`, `?`, `*`,
 * `(`, `)`), and `.`/`,` share one unshifted/shifted key.
 *
 * Direct access only: XKB yields nothing for `«`, `»` or an em dash without a
 * compose step, so [Russian] refuses them rather than type a lookalike. A
 * character with no stroke is an error, never a silent drop.
 */
object Russian : Layout {
    override fun strokesFor(character: Int): Strokes {
        val mapping = MAPPING[character] ?: throw UnknownChar(character)
        val mods = if (mapping.shifted) Mods.SHIFT else Mods.NONE
        return Strokes(listOf(Stroke.Key(mapping.scancode, mods)))
    }
}

private data class RussianMapping(
    val scancode: Int,
    val shifted: Boolean,
)

/** `(code point, scancode, shifted)` for every character [Russian] can type. */
private val RU_TABLE: List<Triple<Int, Int, Boolean>> =
    listOf(
        // Lowercase letters, in physical key order.
        Triple('й'.code, 0x14, false),
        Triple('ц'.code, 0x1a, false),
        Triple('у'.code, 0x08, false),
        Triple('к'.code, 0x15, false),
        Triple('е'.code, 0x17, false),
        Triple('н'.code, 0x1c, false),
        Triple('г'.code, 0x18, false),
        Triple('ш'.code, 0x0c, false),
        Triple('щ'.code, 0x12, false),
        Triple('з'.code, 0x13, false),
        Triple('х'.code, 0x2f, false),
        Triple('ъ'.code, 0x30, false),
        Triple('ф'.code, 0x04, false),
        Triple('ы'.code, 0x16, false),
        Triple('в'.code, 0x07, false),
        Triple('а'.code, 0x09, false),
        Triple('п'.code, 0x0a, false),
        Triple('р'.code, 0x0b, false),
        Triple('о'.code, 0x0d, false),
        Triple('л'.code, 0x0e, false),
        Triple('д'.code, 0x0f, false),
        Triple('ж'.code, 0x33, false),
        Triple('э'.code, 0x34, false),
        Triple('я'.code, 0x1d, false),
        Triple('ч'.code, 0x1b, false),
        Triple('с'.code, 0x06, false),
        Triple('м'.code, 0x19, false),
        Triple('и'.code, 0x05, false),
        Triple('т'.code, 0x11, false),
        Triple('ь'.code, 0x10, false),
        Triple('б'.code, 0x36, false),
        Triple('ю'.code, 0x37, false),
        Triple('ё'.code, 0x35, false),
        // Uppercase letters, Shift plus the same key.
        Triple('Й'.code, 0x14, true),
        Triple('Ц'.code, 0x1a, true),
        Triple('У'.code, 0x08, true),
        Triple('К'.code, 0x15, true),
        Triple('Е'.code, 0x17, true),
        Triple('Н'.code, 0x1c, true),
        Triple('Г'.code, 0x18, true),
        Triple('Ш'.code, 0x0c, true),
        Triple('Щ'.code, 0x12, true),
        Triple('З'.code, 0x13, true),
        Triple('Х'.code, 0x2f, true),
        Triple('Ъ'.code, 0x30, true),
        Triple('Ф'.code, 0x04, true),
        Triple('Ы'.code, 0x16, true),
        Triple('В'.code, 0x07, true),
        Triple('А'.code, 0x09, true),
        Triple('П'.code, 0x0a, true),
        Triple('Р'.code, 0x0b, true),
        Triple('О'.code, 0x0d, true),
        Triple('Л'.code, 0x0e, true),
        Triple('Д'.code, 0x0f, true),
        Triple('Ж'.code, 0x33, true),
        Triple('Э'.code, 0x34, true),
        Triple('Я'.code, 0x1d, true),
        Triple('Ч'.code, 0x1b, true),
        Triple('С'.code, 0x06, true),
        Triple('М'.code, 0x19, true),
        Triple('И'.code, 0x05, true),
        Triple('Т'.code, 0x11, true),
        Triple('Ь'.code, 0x10, true),
        Triple('Б'.code, 0x36, true),
        Triple('Ю'.code, 0x37, true),
        Triple('Ё'.code, 0x35, true),
        // Whitespace and control.
        Triple('\n'.code, 0x28, false),
        Triple('\t'.code, 0x2b, false),
        Triple(' '.code, 0x2c, false),
        // Digits, unshifted then the Russian shifted symbols.
        Triple('1'.code, 0x1e, false),
        Triple('2'.code, 0x1f, false),
        Triple('3'.code, 0x20, false),
        Triple('4'.code, 0x21, false),
        Triple('5'.code, 0x22, false),
        Triple('6'.code, 0x23, false),
        Triple('7'.code, 0x24, false),
        Triple('8'.code, 0x25, false),
        Triple('9'.code, 0x26, false),
        Triple('0'.code, 0x27, false),
        Triple('!'.code, 0x1e, true),
        Triple('"'.code, 0x1f, true),
        Triple('№'.code, 0x20, true),
        Triple(';'.code, 0x21, true),
        Triple('%'.code, 0x22, true),
        Triple(':'.code, 0x23, true),
        Triple('?'.code, 0x24, true),
        Triple('*'.code, 0x25, true),
        Triple('('.code, 0x26, true),
        Triple(')'.code, 0x27, true),
        // Punctuation keys.
        Triple('-'.code, 0x2d, false),
        Triple('_'.code, 0x2d, true),
        Triple('='.code, 0x2e, false),
        Triple('+'.code, 0x2e, true),
        Triple('\\'.code, 0x31, false),
        Triple('/'.code, 0x31, true),
        Triple('|'.code, 0x64, true),
        Triple('.'.code, 0x38, false),
        Triple(','.code, 0x38, true),
    )

private val MAPPING: Map<Int, RussianMapping> =
    RU_TABLE.associate { (code, scancode, shifted) -> code to RussianMapping(scancode, shifted) }
