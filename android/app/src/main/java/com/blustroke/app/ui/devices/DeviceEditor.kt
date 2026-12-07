package com.blustroke.app.ui.devices

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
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
import com.blustroke.app.HostOs
import com.blustroke.app.LayoutCatalog
import com.blustroke.app.R
import com.blustroke.app.ui.InfoHint
import com.blustroke.app.ui.LocalBlustrokeColors
import com.blustroke.app.ui.SheetScaffold
import com.blustroke.proto.BACKSPACE
import com.blustroke.proto.CAPS_LOCK
import com.blustroke.proto.ENTER
import com.blustroke.proto.ESCAPE
import com.blustroke.proto.Mods
import com.blustroke.proto.SwitchChord
import com.blustroke.proto.TAB
import com.blustroke.proto.isChordScancode

/**
 * The device add/edit sheet: name, the host OS, the ordered host-layout cycle
 * and the chord that cycles it, and nothing else. Field guidance lives behind
 * its (i), so the sheet stays compact; [onSave] returns a refusal or null, and
 * a saved edit closes the sheet.
 *
 * The Models screen opens the same sheet with a prefill seed when a model
 * needs a device, so the activation flow and the Devices section cannot drift.
 */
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
                ?.takeIf { it != 0 }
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

    SheetScaffold(onDismiss = onDismiss, spacing = 8.dp) {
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
 * The switch hotkey picker: every HID modifier bit, then the final key as a
 * chip for the keys a host hotkey usually uses, with a hex field for the rest.
 * No key is a modifier-only hotkey such as Alt+Shift, which the host sees as
 * the modifiers going down and up.
 */
@Composable
private fun SwitchChordEditor(
    chordMods: Int,
    keyHex: String,
    onMods: (Int) -> Unit,
    onKey: (String) -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    val scancode = keyHex.toIntOrNull(16) ?: 0
    val description =
        when {
            scancode == 0 && chordMods == 0 -> stringResource(R.string.devices_chord_empty)
            !isChordScancode(scancode) -> stringResource(R.string.devices_key_usage_error)
            else -> switchChordLabel(chordMods, scancode)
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
    ChipRow {
        FilterChip(
            selected = scancode == 0,
            onClick = { onKey("") },
            label = { Text(stringResource(R.string.devices_chord_no_key)) },
            modifier = Modifier.heightIn(min = 48.dp),
        )
        for ((usage, label) in SWITCH_KEY_NAMES) {
            FilterChip(
                selected = scancode == usage,
                onClick = { onKey("%02X".format(usage)) },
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

/**
 * The chord the editor would save: null when the key is not a valid chord
 * scancode, or when neither a key nor a modifier is set.
 */
private fun switchChordFrom(
    mods: Int,
    keyHex: String,
): SwitchChord? {
    val scancode = if (keyHex.isEmpty()) 0 else keyHex.toIntOrNull(16) ?: return null
    if (!isChordScancode(scancode)) return null
    if (scancode == 0 && mods == 0) return null
    return SwitchChord(Mods.fromBits(mods), scancode)
}

/** `Ctrl+Shift+Space`, `Alt+Shift` or `Super+usage 0x3E` for the preview. */
@Composable
private fun switchChordLabel(
    mods: Int,
    scancode: Int,
): String {
    val held = LAYOUT_CHORD_MODIFIERS.filter { mods and it.second != 0 }.joinToString("+") { it.first }
    val name = SWITCH_KEY_NAMES[scancode]
    return when {
        scancode == 0 -> held
        name != null && held.isEmpty() -> name
        name != null -> "$held+$name"
        held.isEmpty() -> stringResource(R.string.devices_chord_usage, hex(scancode))
        else -> stringResource(R.string.devices_chord_label, held, hex(scancode))
    }
}

private fun hex(scancode: Int): String = scancode.toString(16).uppercase().padStart(2, '0')

/**
 * The keys a host layout switch usually uses, offered as chips above the hex
 * field. The labels are key legends, deliberately not translated, like the
 * modifier names above them.
 */
private val SWITCH_KEY_NAMES: Map<Int, String> =
    mapOf(
        0x2c to "Space",
        ENTER to "Enter",
        TAB to "Tab",
        ESCAPE to "Esc",
        CAPS_LOCK to "Caps",
        BACKSPACE to "Backspace",
    )

private fun Char.isHexDigit(): Boolean = isDigit() || this in 'a'..'f' || this in 'A'..'F'
