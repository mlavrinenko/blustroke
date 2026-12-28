package com.blustroke.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

object Permissions {
    fun bluetooth(api: Int): List<String> =
        if (api >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun listening(api: Int): List<String> =
        buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (api >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
        }

    fun missing(
        context: Context,
        permissions: List<String>,
    ): List<String> =
        permissions.filter {
            context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }
}
