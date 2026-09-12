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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import com.blustroke.app.DictationController
import com.blustroke.app.LogBus
import com.blustroke.app.ui.dictate.DictateScreen
import com.blustroke.app.ui.logs.LogsScreen
import com.blustroke.app.ui.models.ModelsScreen
import com.blustroke.app.ui.settings.PairingOverlay
import com.blustroke.app.ui.settings.SettingsScreen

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
 * [DictationController] and [ThemeController], the full-screen Logs page and
 * the once-per-install pairing overlay.
 */
@Composable
fun BlustrokeApp(controller: DictationController, theme: ThemeController) {
    var destination by rememberSaveable { mutableStateOf(Destination.DICTATE) }
    var logsOpen by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val pairingPrefs = remember { PairingPrefs(context) }
    var showPairing by rememberSaveable { mutableStateOf(!pairingPrefs.shown()) }
    val entries = LogBus.entries
    val link = controller.dictation.link

    Box(modifier = Modifier.fillMaxSize()) {
        if (logsOpen) {
            LogsScreen(
                entries = entries,
                onBack = { logsOpen = false },
                onClear = { LogBus.clear() },
            )
        } else {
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
                        Destination.SETTINGS -> SettingsScreen(
                            controller = controller,
                            theme = theme,
                            onOpenLogs = { logsOpen = true },
                        )
                    }
                }
            }
        }

        if (showPairing) {
            PairingOverlay(
                link = link,
                onPair = {
                    pairingPrefs.markShown()
                    showPairing = false
                    controller.pair()
                },
                onSkip = {
                    pairingPrefs.markShown()
                    showPairing = false
                },
            )
        }
    }
}
