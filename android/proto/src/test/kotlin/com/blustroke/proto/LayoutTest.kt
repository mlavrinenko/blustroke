package com.blustroke.proto

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Pins the structural chord-key rule and the named defaults the UI groups. */
class LayoutTest {
    @Test
    fun defaultChordKeysAreValid() {
        assertTrue(DEFAULT_CHORD_KEYS.isNotEmpty())
        for (scancode in DEFAULT_CHORD_KEYS) {
            assertTrue(isChordKey(scancode), "default ${scancode.toString(16)}")
        }
    }

    @Test
    fun anyUsageOutsideTheModifierRangeIsValid() {
        for (scancode in listOf(0x04, 0x1e, 0x3a, 0x3e, 0x58, 0xff)) {
            assertTrue(isChordKey(scancode), "off-default ${scancode.toString(16)}")
        }
    }

    @Test
    fun zeroAndTheModifierUsagesAreRefused() {
        assertFalse(isChordKey(0x00))
        for (scancode in MODIFIER_USAGE_FIRST..MODIFIER_USAGE_LAST) {
            assertFalse(isChordKey(scancode), "modifier ${scancode.toString(16)}")
        }
    }

    @Test
    fun aChordFrameMayCarryNoKey() {
        assertTrue(isChordScancode(0x00), "a modifier-only chord has no key")
        assertTrue(isChordScancode(ENTER))
        assertFalse(isChordScancode(MODIFIER_USAGE_FIRST), "a modifier usage is not a key")
    }
}
