package com.blustroke.app

import com.blustroke.proto.Frame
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
