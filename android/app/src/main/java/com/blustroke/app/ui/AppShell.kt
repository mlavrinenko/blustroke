package com.blustroke.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.DictationController
import com.blustroke.app.ui.dictate.DictateScreen
import com.blustroke.app.ui.models.ModelsScreen
import com.blustroke.app.ui.settings.PairingOverlay
import com.blustroke.app.ui.settings.SettingsScreen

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

/**
 * The Compose shell: a three-destination bottom bar over the shared
 * [DictationController] and [ThemeController] and the once-per-install pairing
 * overlay. Settings owns its own section navigation, so the shell only picks a
 * destination.
 */
@Composable
fun BlustrokeApp(
    controller: DictationController,
    theme: ThemeController,
) {
    var destination by rememberSaveable { mutableStateOf(Destination.DICTATE) }
    val context = LocalContext.current
    val pairingPrefs = remember { PairingPrefs(context) }
    var showPairing by rememberSaveable { mutableStateOf(!pairingPrefs.shown()) }
    val link = controller.dictation.link

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = { BrandBar() },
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
                modifier =
                    Modifier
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
 * The slim brand row the prototype puts over every destination: the
 * primary-tinted mark and the app name. It shares the geometry in
 * [BlustrokeMark] with the launcher icon.
 */
@Composable
private fun BrandBar() {
    val colors = LocalBlustrokeColors.current
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = BlustrokeMark,
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(28.dp),
        )
        Text(
            text = "blustroke",
            color = colors.onSurface,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.2.sp,
        )
    }
}
