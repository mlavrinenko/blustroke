package com.blustroke.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.blustroke.app.DeviceError
import com.blustroke.app.DictationController
import com.blustroke.app.Language
import com.blustroke.app.R
import com.blustroke.app.deviceDraft
import com.blustroke.app.deviceLanguages
import com.blustroke.app.deviceSummary
import com.blustroke.app.ui.InfoHint
import com.blustroke.app.ui.LocalBlustrokeColors
import com.blustroke.app.ui.StatusBadge
import com.blustroke.app.ui.devices.DeviceEditorSheet

/**
 * Settings -> Devices: one compact row per remote computer and the add/edit
 * sheet. The guidance the old screen showed as paragraphs lives behind the
 * header's (i); tapping a row edits it, the trailing control activates it.
 */
@Composable
fun DevicesSection(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    val devices = controller.devices
    val book = devices.book
    val layouts = controller.layouts
    val languages = controller.languages
    val activeModel = controller.active
    var editing by remember { mutableStateOf<Device?>(null) }
    var switchWarn by remember { mutableStateOf<Device?>(null) }
    var adding by remember { mutableStateOf(false) }
    var refusal by remember { mutableStateOf<DeviceError?>(null) }

    /** The languages [device] types that the active model cannot recognize. */
    fun missingFor(device: Device): List<Language> =
        deviceLanguages(device, layouts).filterNot { controller.active?.languages?.supports(it) ?: true }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.devices_title),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                InfoHint(
                    title = stringResource(R.string.devices_title),
                    body =
                        listOf(
                            stringResource(R.string.devices_intro),
                            stringResource(R.string.devices_dongle_note),
                            stringResource(R.string.devices_switching_note),
                        ).joinToString("\n\n"),
                )
            }

            if (book.devices.isEmpty()) {
                Text(
                    stringResource(R.string.devices_empty),
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            val copyFormat = stringResource(R.string.common_copy_name)
            for (device in book.devices) {
                DeviceRow(
                    device = device,
                    active = device.id == book.active?.id,
                    summary = deviceSummary(device, layouts, languages),
                    lastDevice = book.devices.size <= 1,
                    onActivate = {
                        refusal = null
                        if (missingFor(device).isEmpty()) {
                            devices.activate(device.id)
                        } else {
                            switchWarn = device
                        }
                    },
                    onEdit = {
                        adding = false
                        refusal = null
                        editing = device
                    },
                    onDuplicate = { devices.duplicate(device.id, copyFormat) },
                    onDelete = { refusal = devices.remove(device.id) },
                )
            }
            refusal?.let { Text(stringResource(it.descriptionRes), color = colors.error, fontSize = 12.sp) }

            Button(
                onClick = { adding = true },
                modifier = Modifier.heightIn(min = 48.dp).padding(top = 6.dp),
            ) {
                Text(stringResource(R.string.devices_add))
            }
        }
    }

    switchWarn?.let { device ->
        val missing = missingFor(device)
        AlertDialog(
            onDismissRequest = { switchWarn = null },
            title = { Text(stringResource(R.string.devices_switch_warn_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.models_warn_body,
                        activeModel?.name.orEmpty(),
                        missing.joinToString(", ") { languages.name(it) },
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        switchWarn = null
                        devices.activate(device.id)
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.devices_switch_warn_confirm), color = colors.warning)
                }
            },
            dismissButton = {
                TextButton(onClick = { switchWarn = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (adding || editing != null) {
        DeviceEditorSheet(
            initial = editing,
            seed = deviceDraft(),
            layouts = layouts,
            onDismiss = {
                adding = false
                editing = null
            },
            onSave = { name, layoutIds, switchChord ->
                editing
                    ?.let { devices.update(it.id, name, layoutIds, switchChord) }
                    ?: devices.add(name, layoutIds, switchChord)
            },
        )
    }
}

/** One compact device row: name and summary edit, the trailing control uses. */
@Composable
private fun DeviceRow(
    device: Device,
    active: Boolean,
    summary: String,
    lastDevice: Boolean,
    onActivate: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .clickable(onClickLabel = stringResource(R.string.action_edit), onClick = onEdit)
                    .padding(vertical = 6.dp),
        ) {
            Text(device.name, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(summary, color = colors.onSurfaceVariant, fontSize = 12.sp)
        }
        if (active) {
            StatusBadge("✓", stringResource(R.string.common_active), colors.primary)
        } else {
            TextButton(onClick = onActivate, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_use))
            }
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(
                    imageVector = Icons.Filled.MoreVert,
                    contentDescription = stringResource(R.string.common_more),
                    tint = colors.onSurfaceVariant,
                )
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_copy)) },
                    onClick = {
                        menu = false
                        onDuplicate()
                    },
                )
                if (!lastDevice) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_delete), color = colors.error) },
                        onClick = {
                            menu = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}
