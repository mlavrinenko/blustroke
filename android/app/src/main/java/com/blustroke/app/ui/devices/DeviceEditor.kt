package com.blustroke.app.ui.devices

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import com.blustroke.app.HostOs
import com.blustroke.app.LayoutCatalog
import com.blustroke.app.R
import com.blustroke.app.ui.InfoHint
import com.blustroke.app.ui.LocalBlustrokeColors
import com.blustroke.proto.Mods
import com.blustroke.proto.SwitchChord
import com.blustroke.proto.isChordKey

/**
 * The device add/edit sheet: name, the host OS, the ordered host-layout cycle
 * and the chord that cycles it, and nothing else. Field guidance lives behind
 * its (i), so the sheet stays compact; [onSave] returns a refusal or null, and
 * a saved edit closes the sheet.
 *
 * The Models screen opens the same sheet with a prefill seed when a model
 * needs a device, so the activation flow and the Devices section cannot drift.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceEditorSheet(
    initial: Device?,
    seed: Device,
    layouts: LayoutCatalog,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        layoutIds: List<String>,
        os: HostOs,
        switchChord: SwitchChord?,
    ) -> DeviceError?,
) {
    val colors = LocalBlustrokeColors.current
    var name by remember(initial) { mutableStateOf(initial?.name ?: seed.name) }
    var os by remember(initial) { mutableStateOf(initial?.os ?: seed.os) }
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

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surfaceContainer,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(if (initial == null) R.string.devices_new_title else R.string.devices_edit_title),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 4.dp),
            )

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

            FieldLabel(
                label = stringResource(R.string.devices_host_os),
                hint = stringResource(R.string.devices_host_os_note),
            )
            ChipRow {
                for (choice in HostOs.entries) {
                    FilterChip(
                        selected = os == choice,
                        onClick = {
                            os = choice
                            refusal = null
                        },
                        label = { Text(choice.label) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }

            FieldLabel(
                label = stringResource(R.string.devices_host_layouts),
                hint = stringResource(R.string.devices_host_layouts_note),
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

            FieldLabel(
                label = stringResource(R.string.devices_switch_hotkey),
                hint = stringResource(R.string.devices_chord_note),
            )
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
                        val error = onSave(name, chosenLayouts, os, switchChordFrom(chordMods, chordKey))
                        if (error == null) onDismiss() else refusal = error
                    },
                    enabled = chosenLayouts.size <= 1 || switchChordFrom(chordMods, chordKey) != null,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(if (initial == null) R.string.action_add else R.string.action_save))
                }
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }
    }
}

/** A field label with the guidance it needs behind an (i). */
@Composable
private fun FieldLabel(
    label: String,
    hint: String,
) {
    val colors = LocalBlustrokeColors.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = colors.onSurfaceVariant, fontSize = 12.sp)
        InfoHint(title = label, body = hint)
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

/**
 * The eight HID modifier bits a switch chord may hold. The labels are key
 * legends keyed to USB HID, deliberately not translated: a host hotkey is
 * configured as Ctrl/Shift/Alt/Super and those names are what a keyboard
 * prints on its caps in every locale.
 */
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
@Composable
private fun switchChordLabel(
    mods: Int,
    scancode: Int,
): String {
    val held = LAYOUT_CHORD_MODIFIERS.filter { mods and it.second != 0 }.joinToString("+") { it.first }
    val key = scancode.toString(16).uppercase().padStart(2, '0')
    return if (held.isEmpty()) {
        stringResource(R.string.devices_chord_usage, key)
    } else {
        stringResource(R.string.devices_chord_label, held, key)
    }
}

private fun Char.isHexDigit(): Boolean = isDigit() || this in 'a'..'f' || this in 'A'..'F'
