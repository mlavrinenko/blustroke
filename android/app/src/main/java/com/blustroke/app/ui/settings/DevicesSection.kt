package com.blustroke.app.ui.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.Device
import com.blustroke.app.DeviceError
import com.blustroke.app.DictationController
import com.blustroke.app.LayoutCatalog
import com.blustroke.app.R
import com.blustroke.app.deviceDraft
import com.blustroke.app.ui.LocalBlustrokeColors
import com.blustroke.proto.Mods
import com.blustroke.proto.SwitchChord
import com.blustroke.proto.isChordKey

/**
 * Settings -> Devices: one row per remote computer and an inline add/edit
 * form.
 *
 * A device names the host keyboard layouts to type through and the chord that
 * cycles them; activating one reloads the typing plan, so the switch is a
 * deliberate tap and never happens on its own.
 */
@Composable
fun DevicesSection(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    val devices = controller.devices
    val book = devices.book
    val layouts = controller.layouts
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Device?>(null) }
    var refusal by remember { mutableStateOf<DeviceError?>(null) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.devices_title), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(R.string.devices_intro),
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
            )
            Text(
                stringResource(R.string.devices_dongle_note),
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
            )

            if (book.devices.isEmpty()) {
                Text(
                    stringResource(R.string.devices_empty),
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            for (device in book.devices) {
                DeviceRow(
                    device = device,
                    active = device.id == book.active?.id,
                    summary = deviceSummary(device, layouts),
                    lastDevice = book.devices.size <= 1,
                    onActivate = {
                        refusal = null
                        devices.activate(device.id)
                    },
                    onEdit = {
                        adding = false
                        refusal = null
                        editing = device
                    },
                    onDuplicate = { devices.duplicate(device.id) },
                    onDelete = { refusal = devices.remove(device.id) },
                )
            }
            refusal?.let { Text(stringResource(it.descriptionRes), color = colors.error, fontSize = 12.sp) }

            if (adding || editing != null) {
                DeviceEditor(
                    initial = editing,
                    seed = deviceDraft(),
                    layouts = layouts,
                    onCancel = {
                        adding = false
                        editing = null
                    },
                    onSave = { name, layoutIds, switchChord ->
                        val error =
                            editing
                                ?.let { devices.update(it.id, name, layoutIds, switchChord) }
                                ?: devices.add(name, layoutIds, switchChord)
                        if (error == null) {
                            adding = false
                            editing = null
                        }
                        error
                    },
                )
            } else {
                Button(
                    onClick = { adding = true },
                    modifier = Modifier.heightIn(min = 48.dp).padding(top = 6.dp),
                ) {
                    Text(stringResource(R.string.devices_add))
                }
            }
        }
    }
}

/** One device: name and summary, then use, edit, copy and delete. */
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
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(device.name, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(summary, color = colors.onSurfaceVariant, fontSize = 12.sp)
            }
            if (active) {
                Text(
                    stringResource(R.string.common_active),
                    color = colors.primary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!active) {
                TextButton(onClick = onActivate, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.action_use))
                }
            }
            TextButton(onClick = onEdit, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_edit))
            }
            TextButton(onClick = onDuplicate, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_copy))
            }
            if (!lastDevice) {
                TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.action_delete), color = colors.error)
                }
            }
        }
    }
}

/** One line for a row: the host layout cycle the device types through. */
@Composable
private fun deviceSummary(
    device: Device,
    layouts: LayoutCatalog,
): String =
    device.layoutIds
        .takeIf { it.isNotEmpty() }
        ?.joinToString(" → ") { layouts.name(it) }
        ?: layouts.name(null)

/** The inline add/edit form; [onSave] returns a refusal or null when saved. */
@Composable
private fun DeviceEditor(
    initial: Device?,
    seed: Device,
    layouts: LayoutCatalog,
    onCancel: () -> Unit,
    onSave: (
        name: String,
        layoutIds: List<String>,
        switchChord: SwitchChord?,
    ) -> DeviceError?,
) {
    val colors = LocalBlustrokeColors.current
    var name by remember(initial) { mutableStateOf(initial?.name.orEmpty()) }
    var chosenLayouts by remember(initial) { mutableStateOf(initial?.layoutIds ?: seed.layoutIds) }
    var chordMods by remember(initial) { mutableStateOf(initial?.switchChord?.mods?.bits ?: 0) }
    var chordKey by remember(initial) {
        mutableStateOf(
            initial
                ?.switchChord
                ?.scancode
                ?.let { "%02X".format(it) }
                .orEmpty(),
        )
    }
    var refusal by remember(initial) { mutableStateOf<DeviceError?>(null) }

    /** Moves one host layout one step in the cycle; the buttons disable at the ends. */
    fun moveLayout(
        index: Int,
        delta: Int,
    ) {
        val next = chosenLayouts.toMutableList()
        val moved = next.removeAt(index)
        next.add((index + delta).coerceIn(0, next.size), moved)
        chosenLayouts = next
        refusal = null
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = {
                name = it
                refusal = null
            },
            label = { Text(stringResource(R.string.devices_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Text(stringResource(R.string.devices_host_layouts), color = colors.onSurfaceVariant, fontSize = 12.sp)
        Text(
            stringResource(R.string.devices_host_layouts_note),
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
        )
        chosenLayouts.forEachIndexed { index, id ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(layouts.name(id), fontSize = 14.sp, modifier = Modifier.weight(1f))
                TextButton(
                    enabled = index > 0,
                    onClick = { moveLayout(index, -1) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.action_up))
                }
                TextButton(
                    enabled = index < chosenLayouts.lastIndex,
                    onClick = { moveLayout(index, 1) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.action_down))
                }
                if (chosenLayouts.size > 1) {
                    TextButton(
                        onClick = {
                            chosenLayouts = chosenLayouts.filterIndexed { i, _ -> i != index }
                            refusal = null
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.action_remove), color = colors.error)
                    }
                }
            }
        }
        val addableLayouts = layouts.all.filterNot { it.id in chosenLayouts }
        if (addableLayouts.isNotEmpty()) {
            ChipRow {
                for (choice in addableLayouts) {
                    FilterChip(
                        selected = false,
                        onClick = {
                            chosenLayouts = chosenLayouts + choice.id
                            refusal = null
                        },
                        label = { Text(choice.name) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }
        }
        Text(stringResource(R.string.devices_switch_hotkey), color = colors.onSurfaceVariant, fontSize = 12.sp)
        SwitchChordEditor(
            chordMods = chordMods,
            keyHex = chordKey,
            onMods = {
                chordMods = it
                refusal = null
            },
            onKey = {
                chordKey = it
                refusal = null
            },
        )
        if (chosenLayouts.size > 1 && switchChordFrom(chordMods, chordKey) == null) {
            Text(
                stringResource(R.string.devices_switch_required),
                color = colors.error,
                fontSize = 12.sp,
            )
        }

        refusal?.let { Text(stringResource(it.descriptionRes), color = colors.error, fontSize = 12.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    refusal = onSave(name, chosenLayouts, switchChordFrom(chordMods, chordKey))
                },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(if (initial == null) R.string.action_add else R.string.action_save))
            }
            TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_cancel))
            }
        }
        Text(
            stringResource(R.string.devices_switching_note),
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
        )
    }
}

/** A single scrollable line of chips, so a long list never wraps oddly. */
@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        content()
    }
}

/** The eight HID modifier bits a switch chord may hold, with their labels. */
private val LAYOUT_CHORD_MODIFIERS: List<Pair<String, Int>> =
    listOf(
        "Ctrl" to Mods.CTRL.bits,
        "Shift" to Mods.SHIFT.bits,
        "Alt" to Mods.ALT.bits,
        "Super" to Mods.GUI.bits,
        "RCtrl" to Mods.RCTRL.bits,
        "RShift" to Mods.RSHIFT.bits,
        "AltGr" to Mods.RALT.bits,
        "RSuper" to Mods.RGUI.bits,
    )

/**
 * The switch hotkey picker: every HID modifier bit and the final key, so the
 * chord is the user's host setting rather than a fixed constant. A modifier-only
 * host hotkey is not a key press and has no scancode here; the host must be
 * given a key-based cycle chord (e.g. Super+Space).
 */
@Composable
private fun SwitchChordEditor(
    chordMods: Int,
    keyHex: String,
    onMods: (Int) -> Unit,
    onKey: (String) -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    val scancode = keyHex.toIntOrNull(16)
    val description =
        if (scancode != null && isChordKey(scancode)) {
            switchChordLabel(chordMods, scancode)
        } else {
            stringResource(R.string.devices_key_usage_error)
        }
    Text(
        stringResource(R.string.devices_chord_note),
        color = colors.onSurfaceVariant,
        fontSize = 12.sp,
    )
    ChipRow {
        for ((label, bit) in LAYOUT_CHORD_MODIFIERS) {
            FilterChip(
                selected = chordMods and bit != 0,
                onClick = { onMods(chordMods xor bit) },
                label = { Text(label) },
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
    }
    OutlinedTextField(
        value = keyHex,
        onValueChange = { raw -> onKey(raw.filter { it.isHexDigit() }.uppercase()) },
        label = { Text(stringResource(R.string.devices_key_usage_label)) },
        singleLine = true,
        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
        modifier = Modifier.fillMaxWidth(),
    )
    Text(description, color = colors.onSurfaceVariant, fontSize = 12.sp)
}

/** The chord the editor would save: null when the key is not a valid chord key. */
private fun switchChordFrom(
    mods: Int,
    keyHex: String,
): SwitchChord? {
    val scancode = keyHex.toIntOrNull(16) ?: return null
    if (!isChordKey(scancode)) return null
    return SwitchChord(Mods.fromBits(mods), scancode)
}

/** `Ctrl+Shift+Super usage 0x2C` for the editor's preview. */
private fun switchChordLabel(
    mods: Int,
    scancode: Int,
): String {
    val held = LAYOUT_CHORD_MODIFIERS.filter { mods and it.second != 0 }.joinToString("+") { it.first }
    val key = scancode.toString(16).uppercase().padStart(2, '0')
    return if (held.isEmpty()) "usage 0x$key" else "$held+usage 0x$key"
}

private fun Char.isHexDigit(): Boolean = isDigit() || this in 'a'..'f' || this in 'A'..'F'
