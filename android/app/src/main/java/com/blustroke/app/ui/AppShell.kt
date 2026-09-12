package com.blustroke.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.blustroke.app.DictationController
import com.blustroke.app.ui.dictate.DictateScreen
import com.blustroke.app.ui.models.ModelsScreen

/** The three bottom-bar destinations. */
enum class Destination(val label: String) {
    DICTATE("Dictate"),
    MODELS("Models"),
    SETTINGS("Settings"),
    ;

    val icon: ImageVector
        get() = when (this) {
            DICTATE -> Icons.Filled.PlayArrow
            MODELS -> Icons.AutoMirrored.Filled.List
            SETTINGS -> Icons.Filled.Settings
        }
}

/**
 * The Compose shell: a three-destination bottom bar over the shared
 * [DictationController] and [ThemeController].
 */
@Composable
fun BlustrokeApp(controller: DictationController, theme: ThemeController) {
    var destination by rememberSaveable { mutableStateOf(Destination.DICTATE) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            NavigationBar {
                for (item in Destination.entries) {
                    NavigationBarItem(
                        selected = destination == item,
                        onClick = { destination = item },
                        icon = { Icon(item.icon, contentDescription = item.label) },
                        label = { Text(item.label) },
                    )
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when (destination) {
                Destination.DICTATE -> DictateScreen(controller)
                Destination.MODELS -> ModelsScreen(controller)
                Destination.SETTINGS -> SettingsScreen(controller, theme)
            }
        }
    }
}
