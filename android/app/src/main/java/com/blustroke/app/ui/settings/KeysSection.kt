package com.blustroke.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import com.blustroke.app.R
import com.blustroke.app.ui.LocalBlustrokeColors
import com.blustroke.app.ui.keys.DEFAULT_REGISTRY_KEYS
import com.blustroke.app.ui.keys.KeyRegistryController
import com.blustroke.app.ui.keys.KeyRegistryError
import com.blustroke.app.ui.keys.RegistryKey
import com.blustroke.app.ui.keys.descriptionRes
import com.blustroke.app.ui.keys.modifierPrefix
import com.blustroke.proto.Mods

/**
 * Settings -> Keys: the registry grouped into the fixed defaults and the user's
 * entries, with an inline add/edit form. Validation lives in `KeyRegistry`;
 * this file only renders it and forwards the result, so a refused edit changes
 * nothing and shows the plain-language reason.
 */
@Composable
fun KeysSection(controller: KeyRegistryController) {
    val colors = LocalBlustrokeColors.current
    val registry = controller.registry
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<RegistryKey?>(null) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.keys_title), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(R.string.keys_intro),
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
            )

            Text(
                stringResource(R.string.keys_defaults),
                color = colors.onSurfaceVariant,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(
                DEFAULT_REGISTRY_KEYS.joinToString(" · ") { it.label },
                color = colors.onSurface,
                fontSize = 13.sp,
            )

            Text(
                stringResource(R.string.keys_yours),
                color = colors.onSurfaceVariant,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 6.dp),
            )
            if (registry.custom.isEmpty() && editing == null) {
                Text(stringResource(R.string.keys_none), color = colors.onSurfaceVariant, fontSize = 13.sp)
            }
            for (entry in registry.custom) {
                CustomKeyRow(
                    entry = entry,
                    onEdit = {
                        adding = false
                        editing = entry
                    },
                    onDelete = {
                        if (editing?.id == entry.id) editing = null
                        controller.remove(entry.id)
                    },
                )
            }

            if (adding || editing != null) {
                KeyEditor(
                    initial = editing,
                    onCancel = {
                        adding = false
                        editing = null
                    },
                    onSave = { label, usageId, modifiers ->
                        val refusal =
                            editing
                                ?.let { controller.update(it.id, label, usageId, modifiers) }
                                ?: controller.add(label, usageId, modifiers)
                        if (refusal == null) {
                            adding = false
                            editing = null
                        }
                        refusal
                    },
                )
            } else {
                Button(
                    onClick = { adding = true },
                    modifier = Modifier.heightIn(min = 48.dp).padding(top = 6.dp),
                ) {
                    Text(stringResource(R.string.keys_add))
                }
            }
        }
    }
}

/** One custom entry: its label and chord, then Edit and Delete. */
@Composable
private fun CustomKeyRow(
    entry: RegistryKey,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(entry.label, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(entry.chordDescription(), color = colors.onSurfaceVariant, fontSize = 12.sp)
        }
        TextButton(onClick = onEdit, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.action_edit))
        }
        TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.action_delete), color = colors.error)
        }
    }
}

/** The inline add/edit form; [onSave] returns a refusal or null when saved. */
@Composable
private fun KeyEditor(
    initial: RegistryKey?,
    onCancel: () -> Unit,
    onSave: (label: String, usageId: Int, modifiers: Int) -> KeyRegistryError?,
) {
    val colors = LocalBlustrokeColors.current
    var label by remember(initial) { mutableStateOf(initial?.label.orEmpty()) }
    var usage by remember(initial) {
        mutableStateOf(initial?.usageId?.let { "%02X".format(it) }.orEmpty())
    }
    var modifiers by remember(initial) { mutableStateOf(initial?.modifiers ?: 0) }
    var refusal by remember(initial) { mutableStateOf<KeyRegistryError?>(null) }

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = label,
            onValueChange = {
                label = it
                refusal = null
            },
            label = { Text(stringResource(R.string.keys_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = usage,
            onValueChange = { raw ->
                usage = raw.filter { it.isHexDigit() }
                refusal = null
            },
            label = { Text(stringResource(R.string.keys_usage)) },
            singleLine = true,
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringResource(R.string.keys_modifiers), color = colors.onSurfaceVariant, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModifierChip("Ctrl", Mods.CTRL.bits, modifiers) { modifiers = it }
            ModifierChip("Shift", Mods.SHIFT.bits, modifiers) { modifiers = it }
            ModifierChip("Alt", Mods.ALT.bits, modifiers) { modifiers = it }
        }
        refusal?.let { Text(stringResource(it.descriptionRes), color = colors.error, fontSize = 12.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    val parsed = usage.toIntOrNull(16)
                    refusal =
                        if (parsed == null) {
                            KeyRegistryError.USAGE_OUT_OF_RANGE
                        } else {
                            onSave(label, parsed, modifiers)
                        }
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
            stringResource(R.string.keys_usage_note),
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
        )
    }
}

/** One toggle for a left-hand modifier bit. */
@Composable
private fun ModifierChip(
    label: String,
    bit: Int,
    current: Int,
    onChange: (Int) -> Unit,
) {
    FilterChip(
        selected = current and bit != 0,
        onClick = { onChange(current xor bit) },
        label = { Text(label) },
        modifier = Modifier.heightIn(min = 48.dp),
    )
}

private fun Char.isHexDigit(): Boolean = isDigit() || this in 'a'..'f' || this in 'A'..'F'

/** `Ctrl+Alt+ usage 0x0D` for the row's second line. */
private fun RegistryKey.chordDescription(): String {
    val hex = usageId.toString(16).uppercase().padStart(2, '0')
    return "${modifierPrefix(modifiers)} usage 0x$hex"
}
