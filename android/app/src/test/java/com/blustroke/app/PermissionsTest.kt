package com.blustroke.app

import android.Manifest.permission
import org.junit.Assert.assertEquals
import org.junit.Test

class PermissionsTest {
    @Test
    fun `pairing asks only for discovery and connection permissions`() {
        assertEquals(listOf(permission.ACCESS_FINE_LOCATION), Permissions.bluetooth(30))
        val nearby = listOf(permission.BLUETOOTH_SCAN, permission.BLUETOOTH_CONNECT)
        assertEquals(nearby, Permissions.bluetooth(31))
        assertEquals(nearby, Permissions.bluetooth(36))
    }

    @Test
    fun `dictation without a dongle needs neither location nor Bluetooth`() {
        val mic = permission.RECORD_AUDIO
        assertEquals(listOf(mic), Permissions.listening(30))
        assertEquals(listOf(mic), Permissions.listening(32))
        assertEquals(listOf(mic, permission.POST_NOTIFICATIONS), Permissions.listening(33))
    }
}
