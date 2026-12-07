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

/**
 * Whether [scancode] may travel as the final key of a chord frame.
 *
 * `0x00` is the boot report's "no key" slot: a chord with no key is a
 * modifier-only hotkey such as Alt+Shift, which the host sees as the modifiers
 * going down and up. Every other usage follows [isChordKey].
 */
fun isChordScancode(scancode: Int): Boolean = scancode == 0 || isChordKey(scancode)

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

/**
 * The US-English QWERTY layout — the one table the firmware ships.
 *
 * The map is the generated `us` section of `layouts.txt`, so this mirror and
 * the app's runtime table cannot drift: both read the asset `just layouts`
 * writes. The golden-vector suite pins it against the Rust `UsEnglish` table,
 * which is what the firmware and the host CLI compile in.
 */
object UsEnglish : Layout {
    /** The id the generated registry gives this layout. */
    const val ID: String = "us"

    private val delegate: MappedLayout by lazy {
        MappedLayout(Layouts.load().first { it.id == ID }.mapping)
    }

    override fun strokesFor(character: Int): Strokes = delegate.strokesFor(character)
}
