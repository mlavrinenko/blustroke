package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Pins the pairing wire bytes against Rust `proto::PairingState` and
 * `proto::PairingCommand`, which carry their own stability tests. The two
 * languages cannot share a type, so these literals are the contract.
 */
class PairingStatusTest {
    @Test
    fun `pairing status bytes mirror the firmware`() {
        assertEquals(0x00, PairingStatus.UNBONDED.byte)
        assertEquals(0x01, PairingStatus.WINDOW_OPEN.byte)
        assertEquals(0x02, PairingStatus.BONDED.byte)
        assertEquals(0x03, PairingStatus.RESUME.byte)
        assertEquals(0x04, PairingStatus.FOREIGN.byte)
        assertEquals(0x05, PairingStatus.PAIRED_NO_BOND.byte)
    }

    @Test
    fun `a status byte round-trips and unknown bytes are unknown`() {
        for (status in PairingStatus.entries) {
            if (status != PairingStatus.UNKNOWN) {
                assertEquals(status, PairingStatus.fromByte(status.byte))
            }
        }
        assertEquals(PairingStatus.UNKNOWN, PairingStatus.fromByte(0x06))
        assertEquals(PairingStatus.UNKNOWN, PairingStatus.fromByte(-1))
    }

    @Test
    fun `pairing command bytes mirror the firmware`() {
        assertEquals(0x00, PairingCommand.DISARM.byte)
        assertEquals(0x01, PairingCommand.RESUME.byte)
        assertEquals(0x02, PairingCommand.ARM.byte)
    }
}
