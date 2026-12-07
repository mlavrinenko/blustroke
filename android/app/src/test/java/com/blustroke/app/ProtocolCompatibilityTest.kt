package com.blustroke.app

import com.blustroke.proto.Frame
import com.blustroke.proto.PROTOCOL_VERSION
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProtocolCompatibilityTest {
    @Test
    fun versionZeroDisablesTheChord() {
        assertFalse(chordSupported(0))
    }

    @Test
    fun requiredVersionAndNewerEnableTheChord() {
        assertTrue(chordSupported(REQUIRED_PROTOCOL_VERSION))
        assertTrue(chordSupported(REQUIRED_PROTOCOL_VERSION + 1))
    }

    @Test
    fun clearBondNeedsTheVersionThatDecodesIt() {
        assertFalse(clearBondSupported(0))
        assertFalse(clearBondSupported(CLEAR_BOND_VERSION - 1))
        assertTrue(clearBondSupported(CLEAR_BOND_VERSION))
        assertTrue(clearBondSupported(PROTOCOL_VERSION))
    }

    @Test
    fun pairingNeedsTheVersionThatOwnsIt() {
        assertFalse(pairingSupported(0))
        assertFalse(pairingSupported(PAIRING_VERSION - 1))
        assertTrue(pairingSupported(PAIRING_VERSION))
        assertTrue(pairingSupported(PROTOCOL_VERSION))
    }

    @Test
    fun modifierOnlyChordsNeedTheVersionThatDecodesThem() {
        assertFalse(modifierOnlySupported(0))
        assertFalse(modifierOnlySupported(MODIFIER_ONLY_VERSION - 1))
        assertTrue(modifierOnlySupported(MODIFIER_ONLY_VERSION))
        assertTrue(modifierOnlySupported(PROTOCOL_VERSION))
    }

    @Test
    fun missingCharacteristicMapsToVersionZero() {
        assertEquals(0, protocolVersionFrom(null))
    }

    @Test
    fun shortOrNonVersionValueMapsToVersionZero() {
        assertEquals(0, protocolVersionFrom(byteArrayOf(0x06)))
        assertEquals(0, protocolVersionFrom(byteArrayOf(0x02, 0x00, 0x03)))
    }

    @Test
    fun aVersionFrameDecodesToItsVersion() {
        val frame = Frame.Version(1)
        val encoded = ByteArray(frame.encodedLength())
        frame.encode(encoded)
        assertEquals(1, protocolVersionFrom(encoded))
    }
}
