package com.blustroke.app.ui.models

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.Device
import com.blustroke.app.DeviceFit
import com.blustroke.app.DeviceMatch
import com.blustroke.app.DictationController
import com.blustroke.app.ModelEntry
import com.blustroke.app.R
import com.blustroke.app.activationSeed
import com.blustroke.app.autoDeviceLayout
import com.blustroke.app.deviceDraft
import com.blustroke.app.deviceLanguages
import com.blustroke.app.deviceMatches
import com.blustroke.app.firstDeviceMatch
import com.blustroke.app.languagesInUse
import com.blustroke.app.missingLanguages
import com.blustroke.app.ui.InfoHint
import com.blustroke.app.ui.LocalBlustrokeColors
import com.blustroke.app.ui.devices.DeviceEditorSheet

/**
 * Models: the streaming catalog rows first, then the 2-pass entries under
 * their own sub-header. Each row leads with a radio — the live pick or the
 * second-pass pick — and expands on tap for the full name, size, RTF, RAM
 * and delete. Picking a live model asks which device should use it; a
 * single-language model with no device creates the matching one on the
 * spot, a multilingual model opens the device editor prefilled. A long-press
 * on a live radio skips the picker for its first row — the best fit — and
 * warns there when that device misses a language.
 */
@Composable
fun ModelsScreen(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    val languages = controller.languages
    val layouts = controller.layouts
    val device = controller.devices.active
    val derived = deviceLanguages(device, layouts)
    val inUse = languagesInUse(derived, controller.active)
    val activeMissing = missingLanguages(device, controller.active, layouts)
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    var pendingDelete by remember { mutableStateOf<ModelEntry?>(null) }
    var picking by remember { mutableStateOf<ModelEntry?>(null) }
    var firstPick by remember { mutableStateOf<Pair<ModelEntry, DeviceMatch>?>(null) }
    var editorFor by remember { mutableStateOf<ModelEntry?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 18.dp, bottom = 8.dp),
        ) {
            Text(
                text = stringResource(R.string.models_title).uppercase(),
                color = colors.onSurfaceVariant,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.9.sp,
                modifier = Modifier.weight(1f),
            )
            InfoHint(
                title = stringResource(R.string.models_title),
                body =
                    listOf(
                        stringResource(R.string.models_info_use),
                        stringResource(modelsNote(controller.installed.values.any { it })),
                    ).joinToString("\n\n"),
            )
        }
        if (controller.catalog.isEmpty()) {
            Text(
                text = stringResource(R.string.model_catalog_error),
                color = colors.error,
                fontSize = 14.sp,
            )
            return@Column
        }

        val (streaming, offline) = modelGroups(controller.catalog)
        val renderEntry: @Composable (ModelEntry) -> Unit = { entry ->
            val download = controller.downloadState?.takeIf { it.entryId == entry.id }
            val error = controller.downloadFailure?.takeIf { it.entryId == entry.id }?.message
            val row =
                modelRow(
                    entry = entry,
                    installed = controller.installed[entry.id] == true,
                    active = controller.active?.id == entry.id,
                    download = download,
                    error = error,
                )
            val isExpanded = entry.id in expanded
            // The tap flow: the picker when devices exist, otherwise the
            // single-language prefill or the editor. A long-press reuses it
            // when there is no device to quick-pick.
            val activate: () -> Unit = {
                when {
                    controller.devices.book.devices
                        .isNotEmpty() -> {
                        picking = entry
                    }

                    else -> {
                        val auto = autoDeviceLayout(entry, layouts)
                        val refusal =
                            auto?.let {
                                controller.activateOn(
                                    entry,
                                    deviceDraft(name = languages.label(entry.languages), layoutIds = listOf(auto)),
                                )
                            }
                        if (auto == null || refusal != null) editorFor = entry
                    }
                }
            }
            ModelRow(
                entry = entry,
                row = row,
                error = error,
                expanded = isExpanded,
                deviceName = device?.name,
                languages = languages,
                activeMissing = activeMissing,
                secondPassChecked = controller.secondPass?.id == entry.id,
                secondPassProblem =
                    secondPassProblem(entry, controller.installed[entry.id] == true, inUse, languages),
                measured = controller.measured[entry.id],
                onToggle = {
                    expanded = if (isExpanded) expanded - entry.id else expanded + entry.id
                },
                onDownload = { controller.startDownload(entry) },
                onActivate = activate,
                onActivateFirst = {
                    val match = firstDeviceMatch(entry, controller.devices.book.devices, layouts)
                    when {
                        match == null -> activate()
                        match.fit == DeviceFit.FULL -> controller.activateOn(entry, match.device)
                        else -> firstPick = entry to match
                    }
                },
                onSecondPass = { on -> controller.chooseSecondPass(if (on) entry else null) },
                onProblem = { problem = it },
                onDelete = { pendingDelete = entry },
            )
        }
        Column(modifier = Modifier.selectableGroup()) {
            for (entry in streaming) renderEntry(entry)
        }
        if (offline.isNotEmpty()) {
            SectionHeader(
                text = stringResource(R.string.model_mode_two_pass),
                hint =
                    stringResource(R.string.models_second_pass) to
                        stringResource(R.string.models_second_pass_note),
            )
        }
        Column(modifier = Modifier.selectableGroup()) {
            for (entry in offline) renderEntry(entry)
        }
    }

    picking?.let { entry ->
        DevicePickerSheet(
            entry = entry,
            matches = deviceMatches(entry, controller.devices.book.devices, layouts),
            languages = languages,
            layouts = layouts,
            onPick = { target ->
                controller.activateOn(entry, target)
                picking = null
            },
            onNewDevice = {
                picking = null
                editorFor = entry
            },
            onDismiss = { picking = null },
        )
    }

    firstPick?.let { (entry, match) ->
        UseAnywayDialog(
            entry = entry,
            missing = match.missing,
            languages = languages,
            onConfirm = {
                controller.activateOn(entry, match.device)
                firstPick = null
            },
            onDismiss = { firstPick = null },
        )
    }

    editorFor?.let { entry ->
        DeviceEditorSheet(
            initial = null,
            seed = activationSeed(entry, layouts, languages),
            layouts = layouts,
            onDismiss = { editorFor = null },
            onSave = { name, layoutIds, os, switchChord ->
                controller.activateOn(entry, Device("", name, layoutIds, switchChord, os))
            },
        )
    }

    problem?.let { message ->
        AlertDialog(
            onDismissRequest = { problem = null },
            title = { Text(stringResource(R.string.models_second_pass)) },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { problem = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.action_done))
                }
            },
        )
    }

    pendingDelete?.let { entry ->
        DeleteDialog(
            entry = entry,
            onDismiss = { pendingDelete = null },
            onConfirm = {
                controller.delete(entry)
                pendingDelete = null
            },
        )
    }
}

/** A quiet uppercase label that opens a group of catalog rows, with an
 * optional (i) hint beside it. */
@Composable
private fun SectionHeader(
    text: String,
    hint: Pair<String, String>? = null,
) {
    val colors = LocalBlustrokeColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 14.dp, bottom = 6.dp),
    ) {
        Text(
            text = text.uppercase(),
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.9.sp,
            modifier = Modifier.weight(1f),
        )
        hint?.let { (title, body) -> InfoHint(title = title, body = body) }
    }
}
