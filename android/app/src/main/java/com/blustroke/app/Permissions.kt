package com.blustroke.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** The runtime permissions the app asks for, split by API level. */
object Permissions {
    /**
     * The permissions needed to scan, connect and listen.
     *
     * API 31+ replaced the legacy Bluetooth permissions and the location
     * permission BLE scanning needed with the runtime `BLUETOOTH_SCAN` /
     * `BLUETOOTH_CONNECT` pair; below that, scanning needs fine location.
     * `POST_NOTIFICATIONS` is a runtime permission only from API 33.
     */
    fun runtime(
        api: Int,
        withNotifications: Boolean,
    ): List<String> {
        val permissions = mutableListOf<String>()
        if (api >= Build.VERSION_CODES.S) {
            permissions.add(Manifest.permission.BLUETOOTH_SCAN)
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            permissions.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        permissions.add(Manifest.permission.RECORD_AUDIO)
        if (withNotifications && api >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return permissions
    }

    /** The subset of [permissions] not yet granted to [context]. */
    fun missing(
        context: Context,
        permissions: List<String>,
    ): List<String> =
        permissions.filter {
            context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }
}
