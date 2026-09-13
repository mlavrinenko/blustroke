package com.blustroke.app.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector

/** The three bottom-bar destinations. */
enum class Destination(
    val label: String,
) {
    DICTATE("Dictate"),
    MODELS("Models"),
    SETTINGS("Settings"),
    ;

    val icon: ImageVector
        get() =
            when (this) {
                DICTATE -> Icons.Filled.PlayArrow
                MODELS -> Icons.AutoMirrored.Filled.List
                SETTINGS -> Icons.Filled.Settings
            }
}
