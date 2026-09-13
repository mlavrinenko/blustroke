package com.blustroke.proto

/**
 * Maximum strokes one character can expand to.
 *
 * One for every key in [UsEnglish]; the room is for layouts where a character is
 * a dead key plus a base, or a layout switch plus a key.
 */
const val MAX_STROKES_PER_CHAR: Int = 4

/** HID usage ID of Enter. */
const val ENTER: Int = 0x28

/** HID usage ID of Escape. */
const val ESCAPE: Int = 0x29

/** HID usage ID of Backspace. */
const val BACKSPACE: Int = 0x2a

/** HID usage ID of Tab. */
const val TAB: Int = 0x2b

/**
 * HID usage ID of Caps Lock.
 *
 * Caps Lock is a toggle on the host, not a held modifier: a chord that presses
 * it flips the host's Caps Lock state, and the phone cannot read that state
 * back.
 */
const val CAPS_LOCK: Int = 0x39

/** HID usage ID of Home. */
const val HOME: Int = 0x4a

/** HID usage ID of Page Up. */
const val PAGE_UP: Int = 0x4b

/** HID usage ID of Delete. */
const val DELETE: Int = 0x4c

/** HID usage ID of End. */
const val END: Int = 0x4d

/** HID usage ID of Page Down. */
const val PAGE_DOWN: Int = 0x4e

/** HID usage ID of the Right Arrow. */
const val ARROW_RIGHT: Int = 0x4f

/** HID usage ID of the Left Arrow. */
const val ARROW_LEFT: Int = 0x50

/** HID usage ID of the Down Arrow. */
const val ARROW_DOWN: Int = 0x51

/** HID usage ID of the Up Arrow. */
const val ARROW_UP: Int = 0x52

/**
 * First HID modifier usage ID (Left Ctrl).
 *
 * The eight modifier usages `0xE0..0xE7` are held bits, not keys, and never
 * travel as the scancode of a chord.
 */
const val MODIFIER_USAGE_FIRST: Int = 0xe0

/** Last HID modifier usage ID (Right Gui). */
const val MODIFIER_USAGE_LAST: Int = 0xe7

/** The keys the keybar offers before any user entry, for the UI's grouping. */
val DEFAULT_CHORD_KEYS: List<Int> =
    listOf(
        ENTER,
        ESCAPE,
        BACKSPACE,
        TAB,
        CAPS_LOCK,
        HOME,
        PAGE_UP,
        DELETE,
        END,
        PAGE_DOWN,
        ARROW_RIGHT,
        ARROW_LEFT,
        ARROW_DOWN,
        ARROW_UP,
    )

/**
 * Whether [scancode] is structurally valid as a standalone chord key.
 *
 * Any keyboard-page usage `0x01..0xFF` works except the modifier usages
 * `0xE0..0xE7`. The fixed allowlist is gone: the app keeps the user inside
 * their own registry, and a host that does not know a usage simply ignores it,
 * so a reserved usage is harmless.
 */
fun isChordKey(scancode: Int): Boolean = scancode in 0x01..0xff && scancode !in MODIFIER_USAGE_FIRST..MODIFIER_USAGE_LAST

/** The HID keyboard modifier byte, as held bits. */
data class Mods(
    val bits: Int,
) {
    companion object {
        /** No modifiers held. */
        val NONE: Mods = Mods(0)

        /** Left Ctrl held. */
        val CTRL: Mods = Mods(0x01)

        /** Left Shift held. */
        val SHIFT: Mods = Mods(0x02)

        /** Left Alt held. */
        val ALT: Mods = Mods(0x04)

        /** Left Gui held — Super on Linux, Windows on Windows, Command on macOS. */
        val GUI: Mods = Mods(0x08)

        /** Right Ctrl held. */
        val RCTRL: Mods = Mods(0x10)

        /** Right Shift held. */
        val RSHIFT: Mods = Mods(0x20)

        /** Right Alt held; AltGr on the layouts that put level 3 there. */
        val RALT: Mods = Mods(0x40)

        /** Right Gui held. */
        val RGUI: Mods = Mods(0x80)

        /** The whole HID modifier byte; every value is valid. */
        const val ALL: Int = 0xFF

        /** Builds [Mods] from a raw HID modifier byte. */
        fun fromBits(bits: Int): Mods = Mods(bits and ALL)
    }
}

/** One HID action in a typing sequence. */
sealed interface Stroke {
    /** Press a scancode while holding [mods]. */
    data class Key(
        val scancode: Int,
        val mods: Mods,
    ) : Stroke

    /** Switch the host keyboard layout through a hotkey. */
    data class SwitchLayout(
        val scancode: Int,
        val mods: Mods,
    ) : Stroke

    companion object {
        /** The Backspace key, pressed alone. */
        fun backspace(): Stroke = Key(BACKSPACE, Mods.NONE)
    }
}

/** A short, inline sequence of strokes. */
class Strokes(
    private val slots: List<Stroke>,
) {
    /** Returns the number of strokes. */
    val size: Int get() = slots.size

    /** Returns whether the sequence has no strokes. */
    val isEmpty: Boolean get() = slots.isEmpty()

    /** Returns the strokes in typing order. */
    fun asList(): List<Stroke> = slots

    operator fun iterator(): Iterator<Stroke> = slots.iterator()
}

/** A character the layout cannot type, named by its Unicode code point. */
class UnknownChar(
    val character: Int,
) : Exception("no stroke mapping for ${String(Character.toChars(character))}")

/** A mapping from characters to the strokes that type them. */
interface Layout {
    /**
     * Returns the strokes that type [character] (a Unicode code point), in order.
     *
     * @throws UnknownChar when this layout cannot type the character.
     */
    fun strokesFor(character: Int): Strokes

    /**
     * Returns the strokes that type [character], in order.
     *
     * @throws UnknownChar when this layout cannot type the character.
     */
    fun strokesFor(character: Char): Strokes = strokesFor(character.code)
}

/** The US-English QWERTY layout. */
object UsEnglish : Layout {
    override fun strokesFor(character: Int): Strokes {
        val mapping = MAPPING[character] ?: throw UnknownChar(character)
        val mods = if (mapping.shifted) Mods.SHIFT else Mods.NONE
        return Strokes(listOf(Stroke.Key(mapping.scancode, mods)))
    }
}

private data class Mapping(
    val scancode: Int,
    val shifted: Boolean,
)

/** `(code point, scancode, shifted)` for every character [UsEnglish] can type. */
private val US_TABLE: List<Triple<Int, Int, Boolean>> =
    listOf(
        // Letters, unshifted then shifted.
        Triple('a'.code, 0x04, false),
        Triple('b'.code, 0x05, false),
        Triple('c'.code, 0x06, false),
        Triple('d'.code, 0x07, false),
        Triple('e'.code, 0x08, false),
        Triple('f'.code, 0x09, false),
        Triple('g'.code, 0x0a, false),
        Triple('h'.code, 0x0b, false),
        Triple('i'.code, 0x0c, false),
        Triple('j'.code, 0x0d, false),
        Triple('k'.code, 0x0e, false),
        Triple('l'.code, 0x0f, false),
        Triple('m'.code, 0x10, false),
        Triple('n'.code, 0x11, false),
        Triple('o'.code, 0x12, false),
        Triple('p'.code, 0x13, false),
        Triple('q'.code, 0x14, false),
        Triple('r'.code, 0x15, false),
        Triple('s'.code, 0x16, false),
        Triple('t'.code, 0x17, false),
        Triple('u'.code, 0x18, false),
        Triple('v'.code, 0x19, false),
        Triple('w'.code, 0x1a, false),
        Triple('x'.code, 0x1b, false),
        Triple('y'.code, 0x1c, false),
        Triple('z'.code, 0x1d, false),
        Triple('A'.code, 0x04, true),
        Triple('B'.code, 0x05, true),
        Triple('C'.code, 0x06, true),
        Triple('D'.code, 0x07, true),
        Triple('E'.code, 0x08, true),
        Triple('F'.code, 0x09, true),
        Triple('G'.code, 0x0a, true),
        Triple('H'.code, 0x0b, true),
        Triple('I'.code, 0x0c, true),
        Triple('J'.code, 0x0d, true),
        Triple('K'.code, 0x0e, true),
        Triple('L'.code, 0x0f, true),
        Triple('M'.code, 0x10, true),
        Triple('N'.code, 0x11, true),
        Triple('O'.code, 0x12, true),
        Triple('P'.code, 0x13, true),
        Triple('Q'.code, 0x14, true),
        Triple('R'.code, 0x15, true),
        Triple('S'.code, 0x16, true),
        Triple('T'.code, 0x17, true),
        Triple('U'.code, 0x18, true),
        Triple('V'.code, 0x19, true),
        Triple('W'.code, 0x1a, true),
        Triple('X'.code, 0x1b, true),
        Triple('Y'.code, 0x1c, true),
        Triple('Z'.code, 0x1d, true),
        // Digits and their shifted symbols.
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
        Triple('@'.code, 0x1f, true),
        Triple('#'.code, 0x20, true),
        Triple('$'.code, 0x21, true),
        Triple('%'.code, 0x22, true),
        Triple('^'.code, 0x23, true),
        Triple('&'.code, 0x24, true),
        Triple('*'.code, 0x25, true),
        Triple('('.code, 0x26, true),
        Triple(')'.code, 0x27, true),
        // Whitespace and control.
        Triple('\n'.code, 0x28, false),
        Triple('\t'.code, 0x2b, false),
        Triple(' '.code, 0x2c, false),
        // Punctuation, unshifted and shifted.
        Triple('-'.code, 0x2d, false),
        Triple('_'.code, 0x2d, true),
        Triple('='.code, 0x2e, false),
        Triple('+'.code, 0x2e, true),
        Triple('['.code, 0x2f, false),
        Triple('{'.code, 0x2f, true),
        Triple(']'.code, 0x30, false),
        Triple('}'.code, 0x30, true),
        Triple('\\'.code, 0x31, false),
        Triple('|'.code, 0x31, true),
        Triple(';'.code, 0x33, false),
        Triple(':'.code, 0x33, true),
        Triple('\''.code, 0x34, false),
        Triple('"'.code, 0x34, true),
        Triple('`'.code, 0x35, false),
        Triple('~'.code, 0x35, true),
        Triple(','.code, 0x36, false),
        Triple('<'.code, 0x36, true),
        Triple('.'.code, 0x37, false),
        Triple('>'.code, 0x37, true),
        Triple('/'.code, 0x38, false),
        Triple('?'.code, 0x38, true),
    )

private val MAPPING: Map<Int, Mapping> =
    US_TABLE.associate { (code, scancode, shifted) -> code to Mapping(scancode, shifted) }
