package com.blustroke.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.DictationController
import com.blustroke.app.R
import com.blustroke.app.ui.dictate.DictateScreen
import com.blustroke.app.ui.models.ModelsScreen
import com.blustroke.app.ui.sessions.SessionsScreen
import com.blustroke.app.ui.settings.PairingOverlay
import com.blustroke.app.ui.settings.SettingsScreen
import kotlinx.coroutines.launch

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
            topBar = { BrandBar(controller) },
            bottomBar = {
                NavigationBar {
                    for (item in Destination.entries) {
                        NavigationBarItem(
                            selected = destination == item,
                            onClick = { open(item) },
                            icon = { Icon(item.icon, contentDescription = stringResource(item.labelRes)) },
                            label = { Text(stringResource(item.labelRes)) },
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
 * The brand row over every destination: the mark and the app name, the active
 * device after an `@`, and the model pair as a smaller second line, so the
 * machine dictation types into is visible wherever the user is. That line is
 * always one line high — the pair ellipsizes rather than wrapping, and the
 * bar keeps its height while the catalog is empty — and a tap opens a tooltip
 * with the full names. A configured second pass also puts its `x2` badge in
 * the gutter under the mark, so the mode stays visible when the ellipsis
 * hides its name.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrandBar(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    val device = controller.devices.active
    val ui = brandBarState(controller.active?.name, controller.secondPass?.name)
    val tooltipState = rememberTooltipState()
    val scope = rememberCoroutineScope()
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(colors.surface)
                // Edge-to-edge draws the bar under the status bar and any
                // display cutout; padding the content after the background
                // clears them while the black bar still reaches the screen
                // edge.
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                ).padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Row(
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
                text = stringResource(R.string.app_name),
                color = colors.onSurface,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.2.sp,
            )
            if (device != null) {
                Text(
                    text = stringResource(R.string.brand_at_device, device.name),
                    color = colors.onSurfaceVariant,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        TooltipBox(
            positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
            tooltip = { ui.tooltip?.let { PlainTooltip { Text(it) } } },
            state = tooltipState,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .then(
                            if (ui.tooltip != null) {
                                Modifier.clickable { scope.launch { tooltipState.show() } }
                            } else {
                                Modifier
                            },
                        ),
            ) {
                if (ui.secondPassBadge) {
                    Text(
                        text = stringResource(R.string.brand_second_pass_badge),
                        color = colors.primary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(28.dp),
                    )
                } else {
                    Spacer(Modifier.width(28.dp))
                }
                Text(
                    text = ui.line,
                    color = colors.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
