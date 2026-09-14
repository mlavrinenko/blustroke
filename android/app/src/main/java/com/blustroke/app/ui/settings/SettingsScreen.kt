package com.blustroke.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.DictationController
import com.blustroke.app.LinkState
import com.blustroke.app.LogBus
import com.blustroke.app.ui.LocalBlustrokeColors
import com.blustroke.app.ui.SectionTitle
import com.blustroke.app.ui.ThemeController
import com.blustroke.app.ui.dictate.chipLabel
import com.blustroke.app.ui.dictate.chipState
import com.blustroke.app.ui.logs.LogsScreen

/**
 * Settings: a list of sections. The list is short; tapping a row opens that
 * subject alone, and the back gesture or the header's Back returns to the list.
 * State that belongs to one subject (the colour editor, a key or command
 * draft) lives in that section, so leaving it discards only its draft.
 */
@Composable
fun SettingsScreen(
    controller: DictationController,
    theme: ThemeController,
) {
    var nav by rememberSaveable(stateSaver = SettingsNavSaver) { mutableStateOf(SettingsNav()) }
    val section =
        nav.section ?: run {
            SettingsList(onOpen = { nav = nav.open(it) })
            return
        }
    BackHandler { nav = nav.back() }
    when (section) {
        SettingsSection.PROFILES -> {
            SectionScaffold(section, { nav = nav.back() }) {
                ProfilesSection(controller)
            }
        }

        SettingsSection.KEYBOARD_LAYOUTS -> {
            SectionScaffold(section, { nav = nav.back() }) {
                KeyboardLayoutsSection(controller)
            }
        }

        SettingsSection.PAIRING -> {
            SectionScaffold(section, { nav = nav.back() }) {
                PairingSection(controller)
            }
        }

        SettingsSection.APPEARANCE -> {
            SectionScaffold(section, { nav = nav.back() }) {
                AppearanceSection(theme)
            }
        }

        SettingsSection.KEYS -> {
            SectionScaffold(section, { nav = nav.back() }) {
                KeysSection(controller.keyRegistry)
            }
        }

        SettingsSection.COMMANDS -> {
            SectionScaffold(section, { nav = nav.back() }) {
                CommandsSection(controller.commands, controller.keyRegistry)
            }
        }

        SettingsSection.LOGS -> {
            val entries by LogBus.entries.collectAsState()
            LogsScreen(
                entries = entries,
                onBack = { nav = nav.back() },
                onClear = { LogBus.clear() },
            )
        }

        SettingsSection.DEBUG -> {
            SectionScaffold(section, { nav = nav.back() }) {
                DebugSection(controller)
            }
        }

        SettingsSection.ABOUT -> {
            SectionScaffold(section, { nav = nav.back() }) {
                AboutSection(controller)
            }
        }
    }
}

/** The section list: one tappable row per [SettingsSection], in declaration order. */
@Composable
private fun SettingsList(onOpen: (SettingsSection) -> Unit) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        SectionTitle("Settings")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column {
                for ((index, section) in SettingsSection.entries.withIndex()) {
                    SettingsRow(section, onClick = { onOpen(section) })
                    if (index != SettingsSection.entries.lastIndex) {
                        HorizontalDivider()
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** One section row: its title, what lives there, and a chevron. */
@Composable
private fun SettingsRow(
    section: SettingsSection,
    onClick: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .heightIn(min = 56.dp)
                .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(vertical = 10.dp)) {
            Text(section.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = section.summary,
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Text("›", color = colors.onSurfaceVariant, fontSize = 22.sp)
    }
}

/** A section screen: its header, then its content in one scrollable column. */
@Composable
private fun SectionScaffold(
    section: SettingsSection,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        SectionHeader(section.title, onBack)
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
        ) {
            content()
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** The shared section header: Back, then the section title. */
@Composable
private fun SectionHeader(
    title: String,
    onBack: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("Back")
        }
        Text(
            title,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f).padding(start = 4.dp),
        )
    }
}

/** The bond half of the pairing row, without the service/notification noise. */
private fun describeBond(link: LinkState): String =
    when (link) {
        is LinkState.Linked -> if (link.bonded) "Bonded" else "Not bonded"
        is LinkState.Pairing -> "Bond needed"
        else -> "Not bonded"
    }

/**
 * Settings -> Pairing: the live bond state, Pair/Reconnect and Forget, then the
 * SW1 hold steps and the old-firmware warning.
 */
@Composable
private fun PairingSection(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    val link = controller.dictation.link
    val linkNoun = chipLabel(chipState(link, modelReady = true).noun)

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(linkNoun, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = describeBond(link),
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 12.dp),
            ) {
                Button(
                    onClick = { if (link is LinkState.Linked) controller.reconnect() else controller.pair() },
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = colors.primaryContainer,
                            contentColor = colors.onPrimaryContainer,
                        ),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(if (link is LinkState.Linked) "Reconnect" else "Pair")
                }
                if (link is LinkState.Linked && link.bonded) {
                    TextButton(
                        onClick = { controller.forget() },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Forget", color = colors.error)
                    }
                }
            }
            PairingSteps(Modifier.padding(top = 12.dp))
            OldFirmwareWarning(link, Modifier.padding(top = 12.dp))
        }
    }
}

/**
 * Settings -> Debug: the measurement tools, kept out of normal use. The WAV
 * probe runs the active model over the pushed sample.
 */
@Composable
private fun DebugSection(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                "Measurement tools. Not needed for normal use.",
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
                modifier = Modifier.padding(bottom = 6.dp),
            )
            Button(
                onClick = { controller.startWav() },
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = colors.surfaceContainerHigh,
                        contentColor = colors.onSurface,
                    ),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Run WAV probe")
            }
        }
    }
}

/**
 * Settings -> About: the version, the compiled engine and the active model's
 * language. The dictation language has no control of its own — it follows the
 * active model — so it is stated here rather than given a section.
 */
@Composable
private fun AboutSection(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    val context = LocalContext.current
    val version =
        remember(context) {
            runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
            }.getOrNull() ?: "unknown"
        }
    val active = controller.active

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AboutLine("Version", version)
            AboutLine("Engine", DictationController.ENGINE)
            AboutLine("Profile", controller.profiles.active?.name ?: "none")
            AboutLine("Active model", active?.name ?: "none")
            AboutLine(
                label = "Languages",
                value =
                    controller.profiles.active
                        ?.languages
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { controller.languages.label(it) }
                        ?: "Any",
            )
            AboutLine(
                label = "Host layouts",
                value =
                    controller.profiles.active
                        ?.layoutIds
                        ?.takeIf { it.isNotEmpty() }
                        ?.joinToString(" → ") { controller.layouts.name(it) }
                        ?: controller.layouts.name(null),
            )
        }
    }
    Text(
        text = "Logs never carry a bond, a device address or transcript text.",
        color = colors.onSurfaceVariant,
        fontSize = 12.sp,
        modifier = Modifier.padding(top = 12.dp),
    )
}

/** One label/value line in About. */
@Composable
private fun AboutLine(
    label: String,
    value: String,
) {
    val colors = LocalBlustrokeColors.current
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = colors.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}
