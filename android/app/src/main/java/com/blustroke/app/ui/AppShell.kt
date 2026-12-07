package com.blustroke.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.blustroke.app.DictationController
import com.blustroke.app.R
import com.blustroke.app.ui.dictate.DictateScreen
import com.blustroke.app.ui.models.ModelsScreen
import com.blustroke.app.ui.sessions.SessionsScreen
import com.blustroke.app.ui.settings.PairingOverlay
import com.blustroke.app.ui.settings.SettingsScreen

/**
 * The Compose shell: four destinations over the shared [DictationController]
 * and [ThemeController], and the once-per-install pairing overlay.
 *
 * The shell owns the bar at the bottom and nothing at the top. Each
 * destination draws its own header, because each one's header says something
 * different: Dictate's is the stroke and the computer it types into, and the
 * others are their own name. A single brand bar over all four carried no
 * screen context and cost every screen a hundred dp of height.
 */
@Composable
fun BlustrokeApp(
    controller: DictationController,
    theme: ThemeController,
) {
    var destination by rememberSaveable { mutableStateOf(Destination.DICTATE) }
    // The session Dictate's line picked; only a Sessions open carries it, and
    // any other destination drops it so a later return cannot re-flash it.
    var pickedSession by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val pairingPrefs = remember { PairingPrefs(context) }
    var showPairing by rememberSaveable { mutableStateOf(!pairingPrefs.shown()) }
    val link = controller.dictation.link

    fun open(next: Destination) {
        if (next != Destination.SESSIONS) pickedSession = null
        destination = next
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            // Every screen carries its own top inset in its own header, so the
            // scaffold contributes only the bar at the bottom.
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = { DestinationBar(destination) { open(it) } },
        ) { padding ->
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(padding),
            ) {
                when (destination) {
                    Destination.DICTATE -> {
                        DictateScreen(
                            controller,
                            onOpenModels = { open(Destination.MODELS) },
                            onOpenSessions = { id ->
                                pickedSession = id
                                destination = Destination.SESSIONS
                            },
                        )
                    }

                    Destination.SESSIONS -> {
                        SessionsScreen(
                            controller,
                            pickedId = pickedSession,
                            onGoDictate = { open(Destination.DICTATE) },
                        )
                    }

                    Destination.MODELS -> {
                        ModelsScreen(controller)
                    }

                    Destination.SETTINGS -> {
                        SettingsScreen(controller, theme)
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

/**
 * The bottom bar. The selected pill is the ink's own tint, not a second hue:
 * one accent across the whole app, so "selected" reads the same in the bar as
 * it does in a list.
 */
@Composable
private fun DestinationBar(
    selected: Destination,
    onSelect: (Destination) -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    NavigationBar(containerColor = colors.surfaceContainerLow, tonalElevation = 0.dp) {
        for (item in Destination.entries) {
            NavigationBarItem(
                selected = selected == item,
                onClick = { onSelect(item) },
                icon = { Icon(item.icon, contentDescription = null) },
                label = { Text(stringResource(item.labelRes), style = BlustrokeType.micro) },
                colors =
                    NavigationBarItemDefaults.colors(
                        selectedIconColor = colors.onPrimaryContainer,
                        selectedTextColor = colors.onSurface,
                        indicatorColor = colors.primaryContainer,
                        unselectedIconColor = colors.onSurfaceVariant,
                        unselectedTextColor = colors.onSurfaceVariant,
                    ),
            )
        }
    }
}
