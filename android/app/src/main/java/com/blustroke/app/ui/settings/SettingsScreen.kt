package com.blustroke.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.DictationController
import com.blustroke.app.LinkState
import com.blustroke.app.LogBus
import com.blustroke.app.PairingStatus
import com.blustroke.app.R
import com.blustroke.app.ui.BlustrokeType
import com.blustroke.app.ui.GroupCard
import com.blustroke.app.ui.LocalBlustrokeColors
import com.blustroke.app.ui.ScreenHeader
import com.blustroke.app.ui.SectionTitle
import com.blustroke.app.ui.ThemeController
import com.blustroke.app.ui.dictate.chipLabel
import com.blustroke.app.ui.dictate.pairingNoun
import com.blustroke.app.ui.dictate.pairingProgress
import com.blustroke.app.ui.logs.LogsScreen
import com.blustroke.app.ui.text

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
        SettingsSection.DEVICES -> {
            SectionScaffold(section, { nav = nav.back() }) {
                DevicesSection(controller)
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

        SettingsSection.LANGUAGE -> {
            SectionScaffold(section, { nav = nav.back() }) {
                LanguageSection()
            }
        }

        SettingsSection.DECODING -> {
            SectionScaffold(section, { nav = nav.back() }) {
                DecodingSection(controller)
            }
        }

        SettingsSection.DIARIZATION -> {
            SectionScaffold(section, { nav = nav.back() }) {
                DiarizationSection(controller)
            }
        }

        SettingsSection.SESSIONS -> {
            SectionScaffold(section, { nav = nav.back() }) {
                SessionsSection(controller)
            }
        }

        SettingsSection.HOTWORDS -> {
            SectionScaffold(section, { nav = nav.back() }) {
                HotwordsSection(controller)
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
    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.settings_title))
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
        ) {
            for (group in SettingsGroup.entries) {
                SectionTitle(stringResource(group.titleRes))
                GroupCard {
                    val rows = SettingsSection.entries.filter { it.group == group }
                    for ((index, section) in rows.withIndex()) {
                        SettingsRow(section, onClick = { onOpen(section) })
                        if (index != rows.lastIndex) {
                            HorizontalDivider()
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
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
            Text(stringResource(section.titleRes), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = stringResource(section.summaryRes),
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
        SectionHeader(stringResource(section.titleRes), onBack)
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
        modifier =
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                ).padding(start = 4.dp, end = 20.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.action_back),
                tint = LocalBlustrokeColors.current.onSurface,
            )
        }
        Text(
            text = title,
            style = BlustrokeType.title,
            color = LocalBlustrokeColors.current.onSurface,
            modifier = Modifier.weight(1f).padding(start = 8.dp),
        )
    }
}

/** The bond half of the pairing row, from the dongle's own state byte. */
private fun describeBond(link: LinkState): Int =
    when (link) {
        is LinkState.Linked -> {
            R.string.bond_bonded
        }

        is LinkState.NeedsPairing -> {
            when (link.status) {
                PairingStatus.FOREIGN -> R.string.bond_foreign
                PairingStatus.PAIRED_NO_BOND -> R.string.bond_paired_no_bond
                PairingStatus.RESUME -> R.string.bond_needed
                else -> R.string.bond_not_bonded
            }
        }

        LinkState.Idle -> {
            // The app holds no link, so the dongle's bond is unknowable until
            // it connects; say that instead of "not checked".
            R.string.bond_check
        }

        LinkState.Scanning, LinkState.Connecting -> {
            R.string.bond_checking
        }

        LinkState.AwaitingWindow, is LinkState.Pairing -> {
            R.string.bond_needed
        }

        else -> {
            R.string.bond_unknown
        }
    }

/**
 * Settings -> Pairing: the dongle's own bond state, the Pair flow with its
 * window countdown, the failure and its next step, then Forget behind a
 * confirmation.
 */
@Composable
private fun PairingSection(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    val link = controller.dictation.link
    val linked = link is LinkState.Linked
    val reachable = linked || link is LinkState.NeedsPairing
    val linkNoun = if (link is LinkState.Idle) R.string.link_state_offline else chipLabel(pairingNoun(link))
    val progress = pairingProgress(link)
    // "Pair" is only honest once the dongle itself said it is unbonded; with
    // no live link the app knows nothing, so the action is merely to connect.
    val primaryAction =
        when {
            linked -> R.string.action_reconnect
            link is LinkState.NeedsPairing -> R.string.action_pair
            link is LinkState.Failed -> R.string.action_try_again
            else -> R.string.action_connect
        }
    var confirmForget by rememberSaveable { mutableStateOf(false) }

    GroupCard {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(stringResource(linkNoun), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = stringResource(describeBond(link)),
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (link is LinkState.Failed) {
                Text(
                    text = link.error.text(),
                    color = colors.error,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
                link.hint?.let { hint ->
                    Text(
                        text = hint.text(),
                        color = colors.onSurfaceVariant,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                if (link.action == LinkState.FailedAction.BLUETOOTH_SETTINGS) {
                    TextButton(
                        onClick = { controller.openBluetoothSettings() },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.pairing_open_settings))
                    }
                }
            }
            if (progress != null) {
                PairingProgressRow(
                    progress = progress,
                    link = link,
                    onCancel = { controller.cancelPairing() },
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 12.dp),
            ) {
                Button(
                    onClick = { if (linked) controller.reconnect() else controller.pair() },
                    enabled = progress == null && !controller.pairingInFlight,
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = colors.primaryContainer,
                            contentColor = colors.onPrimaryContainer,
                        ),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(primaryAction))
                }
                if (reachable) {
                    TextButton(
                        onClick = { confirmForget = true },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.action_forget), color = colors.error)
                    }
                }
            }
            if (progress == null) {
                PairingSteps(Modifier.padding(top = 8.dp))
            }
            OldFirmwareWarning(link, Modifier.padding(top = 12.dp))
        }
    }

    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text(stringResource(R.string.forget_confirm_title)) },
            text = { Text(stringResource(R.string.forget_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmForget = false
                        controller.forget()
                    },
                ) {
                    Text(stringResource(R.string.forget_confirm_action), color = colors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmForget = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

/**
 * Settings -> Debug: the measurement tools, kept out of normal use. The WAV
 * probe runs the active model over the pushed sample.
 */
@Composable
private fun DebugSection(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    GroupCard {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                stringResource(R.string.debug_tools_note),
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
                Text(stringResource(R.string.debug_run_wav))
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
            }.getOrNull() ?: context.getString(R.string.common_unknown)
        }
    val active = controller.active

    GroupCard {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AboutLine(stringResource(R.string.about_version), version)
            AboutLine(stringResource(R.string.about_engine), DictationController.ENGINE)
            AboutLine(
                stringResource(R.string.about_device),
                controller.devices.active?.name ?: context.getString(R.string.common_none),
            )
            AboutLine(
                stringResource(R.string.about_active_model),
                active?.name ?: context.getString(R.string.common_none),
            )
            AboutLine(
                label = stringResource(R.string.about_host_layouts),
                value =
                    controller.devices.active
                        ?.layoutIds
                        ?.takeIf { it.isNotEmpty() }
                        ?.joinToString(" → ") { controller.layouts.name(it) }
                        ?: controller.layouts.name(null),
            )
        }
    }
    Text(
        text = stringResource(R.string.about_logs_privacy),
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
