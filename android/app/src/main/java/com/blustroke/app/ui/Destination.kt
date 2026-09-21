package com.blustroke.app.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import com.blustroke.app.R

/** The four bottom-bar destinations. */
enum class Destination(
    val labelRes: Int,
) {
    DICTATE(R.string.destination_dictate),
    SESSIONS(R.string.destination_sessions),
    MODELS(R.string.destination_models),
    SETTINGS(R.string.destination_settings),
    ;

    val icon: ImageVector
        get() =
            when (this) {
                DICTATE -> Icons.Filled.PlayArrow
                SESSIONS -> Icons.Filled.DateRange
                MODELS -> Icons.AutoMirrored.Filled.List
                SETTINGS -> Icons.Filled.Settings
            }
}
