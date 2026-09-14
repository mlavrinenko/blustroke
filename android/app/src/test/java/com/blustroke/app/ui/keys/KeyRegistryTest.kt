package com.blustroke.app.ui.keys

import com.blustroke.proto.ENTER
import com.blustroke.proto.MODIFIER_USAGE_FIRST
import com.blustroke.proto.MODIFIER_USAGE_LAST
import com.blustroke.proto.Mods
import com.blustroke.proto.isChordKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the registry's validation, edit rules and store codec without Android. */
class KeyRegistryTest {
    @Test
    fun `the defaults are the named chord keys in editor order`() {
        val registry = KeyRegistry()
        assertEquals(DEFAULT_REGISTRY_KEYS, registry.entries)
        assertEquals(14, DEFAULT_REGISTRY_KEYS.size)
        assertEquals(
            listOf("enter", "tab", "escape", "backspace", "caps", "delete"),
            DEFAULT_REGISTRY_KEYS.take(6).map { it.id },
        )
        assertEquals(ENTER, DEFAULT_REGISTRY_KEYS.first().usageId)
        assertTrue(registry.containsUsage(ENTER))
    }

    @Test
    fun `add appends a trimmed entry under a fresh id`() {
        val registry = KeyRegistry().add("  F5  ", 0x3e, 0)
        assertEquals(1, registry.custom.size)
        assertEquals("custom-1", registry.custom.single().id)
        assertEquals("F5", registry.custom.single().label)
        assertEquals(0x3e, registry.custom.single().usageId)
        assertEquals(0, registry.custom.single().modifiers)
        assertTrue(registry.containsUsage(0x3e))
    }

    @Test
    fun `add keeps counting past stored ids`() {
        val stored = decodeRegistry("custom-1\u001fF5\u001f3e\u001f0")
        assertEquals(
            "custom-2",
            stored
                .add("F6", 0x3f, 0)
                .custom
                .last()
                .id,
        )
    }

    @Test
    fun `an entry may carry left-hand modifiers`() {
        val registry = KeyRegistry().add("Ctrl+F5", 0x3e, Mods.CTRL.bits)
        assertEquals(Mods.CTRL.bits, registry.custom.single().modifiers)
    }

    @Test
    fun `validate refuses a blank or control-character label`() {
        assertEquals(KeyRegistryError.EMPTY_LABEL, KeyRegistry().validate("   ", 0x3e, 0))
        assertEquals(KeyRegistryError.LABEL_CONTROL, KeyRegistry().validate("a\tb", 0x3e, 0))
    }

    @Test
    fun `validate refuses a usage outside the keyboard page`() {
        assertEquals(
            KeyRegistryError.USAGE_OUT_OF_RANGE,
            KeyRegistry().validate("Zero", 0x00, 0),
        )
        assertEquals(
            KeyRegistryError.USAGE_OUT_OF_RANGE,
            KeyRegistry().validate("Too big", 0x100, 0),
        )
        assertEquals(KeyRegistryError.MODIFIER_USAGE, KeyRegistry().validate("LCtrl", 0xe0, 0))
        assertEquals(
            KeyRegistryError.MODIFIER_USAGE,
            KeyRegistry().validate("RGui", 0xe7, 0),
        )
    }

    @Test
    fun `validate refuses right-hand and gui modifier bits`() {
        for (bits in listOf(0x08, 0x10, 0x20, 0x40, 0x80, 0xff)) {
            assertEquals(
                "$bits",
                KeyRegistryError.BAD_MODIFIERS,
                KeyRegistry().validate("K", 0x3e, bits),
            )
        }
        for (bits in listOf(0x00, 0x01, 0x02, 0x04, 0x07)) {
            assertNull(KeyRegistry().validate("K", 0x3e, bits))
        }
    }

    @Test
    fun `validate refuses a duplicate usage and modifiers pair`() {
        assertEquals(KeyRegistryError.DUPLICATE, KeyRegistry().validate("Enter", ENTER, 0))
        val custom = KeyRegistry().add("F5", 0x3e, 0)
        assertEquals(KeyRegistryError.DUPLICATE, custom.validate("F5 again", 0x3e, 0))
        assertNull(custom.validate("F5 shifted", 0x3e, Mods.SHIFT.bits))
    }

    @Test
    fun `editing an entry may keep its own usage`() {
        val custom = KeyRegistry().add("F5", 0x3e, 0)
        assertNull(custom.validate("F5 renamed", 0x3e, 0, exceptId = "custom-1"))
        assertEquals(
            KeyRegistryError.DUPLICATE,
            custom.validate("Enter again", ENTER, 0, exceptId = "custom-1"),
        )
    }

    @Test
    fun `update rewrites a custom entry and keeps its id`() {
        val custom = KeyRegistry().add("F5", 0x3e, 0)
        val edited = custom.update("custom-1", "F6", 0x3f, Mods.CTRL.bits)
        assertEquals(1, edited.custom.size)
        assertEquals("custom-1", edited.custom.single().id)
        assertEquals("F6", edited.custom.single().label)
        assertEquals(0x3f, edited.custom.single().usageId)
        assertEquals(Mods.CTRL.bits, edited.custom.single().modifiers)
    }

    @Test
    fun `defaults cannot be updated or removed`() {
        val registry = KeyRegistry()
        assertEquals(registry, registry.update("enter", "Return", 0x28, 0))
        assertEquals(registry, registry.remove("enter"))
    }

    @Test
    fun `remove drops only the named custom entry`() {
        val registry = KeyRegistry().add("F5", 0x3e, 0).add("F6", 0x3f, 0)
        val trimmed = registry.remove("custom-1")
        assertEquals(listOf("custom-2"), trimmed.custom.map { it.id })
        assertFalse(trimmed.containsUsage(0x3e))
        assertTrue(trimmed.containsUsage(0x3f))
    }

    @Test
    fun `the store codec round-trips the custom entries`() {
        val registry =
            KeyRegistry()
                .add("F5", 0x3e, 0)
                .add("Ctrl+Alt+J", 0x0d, Mods.CTRL.bits or Mods.ALT.bits)
        assertEquals(registry, decodeRegistry(encodeRegistry(registry)))
    }

    @Test
    fun `an empty or absent store decodes to the defaults`() {
        assertEquals(KeyRegistry(), decodeRegistry(null))
        assertEquals(KeyRegistry(), decodeRegistry(""))
    }

    @Test
    fun `decode drops malformed, duplicate and invalid records`() {
        val stored =
            listOf(
                "custom-1\u001fF5\u001f3e\u001f0",
                "custom-1\u001fAgain\u001f3f\u001f0",
                "custom-2\u001fShort\u001f3e",
                "custom-3\u001fNot hex\u001fzz\u001f0",
                "custom-4\u001fZero\u001f0\u001f0",
                "custom-5\u001fModifier\u001fe0\u001f0",
                "custom-6\u001fEnter again\u001f28\u001f0",
                "custom-7\u001fTab\u001f09\u001f0",
                "\u001fNo id\u001f40\u001f0",
                "custom-8\u001fRight hand\u001f40\u001f8",
            ).joinToString("\u001e")
        val registry = decodeRegistry(stored)
        assertEquals(listOf("custom-1", "custom-7"), registry.custom.map { it.id })
    }

    @Test
    fun `the usage rule agrees with the proto chord rule`() {
        for (usage in 0..0xff) {
            val error = KeyRegistry().validate("K", usage, 0)
            if (!isChordKey(usage)) {
                assertNotNull("$usage must be refused", error)
                assertTrue(
                    error == KeyRegistryError.USAGE_OUT_OF_RANGE ||
                        error == KeyRegistryError.MODIFIER_USAGE,
                )
            }
        }
        assertTrue(MODIFIER_USAGE_FIRST <= MODIFIER_USAGE_LAST)
    }

    @Test
    fun `every refusal names a message resource`() {
        val ids = KeyRegistryError.entries.map { it.descriptionRes }
        assertTrue("$ids", ids.none { it == 0 })
        assertEquals(ids.size, ids.distinct().size)
    }
}
