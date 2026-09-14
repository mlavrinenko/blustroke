package com.blustroke.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.Command
import com.blustroke.app.CommandController
import com.blustroke.app.CommandError
import com.blustroke.app.CommandStep
import com.blustroke.app.R
import com.blustroke.app.descriptionRes
import com.blustroke.app.ui.LocalBlustrokeColors
import com.blustroke.app.ui.keys.KeyRegistry
import com.blustroke.app.ui.keys.KeyRegistryController
import com.blustroke.app.ui.keys.RegistryKey
import com.blustroke.app.ui.keys.modifierPrefix
import com.blustroke.proto.Mods

/**
 * Settings -> Commands: the trigger list with its enable switches and the
 * pick-a-key step editor.
 *
 * Matching, validation and the plan live in the pure `Commands` model; this
 * file only renders the stored list, forwards edits and shows the
 * plain-language refusal, so a refused edit changes nothing.
 */
@Composable
fun CommandsSection(
    commands: CommandController,
    registry: KeyRegistryController,
) {
    val colors = LocalBlustrokeColors.current
    val store = commands.store
    val keys = registry.registry
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Command?>(null) }
    var preWord by remember { mutableStateOf(store.preWord) }
    var postWord by remember { mutableStateOf(store.postWord) }
    var preRefusal by remember { mutableStateOf<CommandError?>(null) }
    var postRefusal by remember { mutableStateOf<CommandError?>(null) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.commands_title), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(R.string.commands_intro),
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
            )

            Text(
                stringResource(R.string.commands_wrappers),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(
                stringResource(R.string.commands_wrappers_note),
                color = colors.onSurfaceVariant,
                fontSize = 12.sp,
            )
            OutlinedTextField(
                value = preWord,
                onValueChange = {
                    preWord = it
                    preRefusal = commands.setPreWord(it)
                },
                label = { Text(stringResource(R.string.commands_pre_word)) },
                singleLine = true,
                isError = preRefusal != null,
                modifier = Modifier.fillMaxWidth(),
            )
            preRefusal?.let { Text(stringResource(it.descriptionRes), color = colors.error, fontSize = 12.sp) }
            OutlinedTextField(
                value = postWord,
                onValueChange = {
                    postWord = it
                    postRefusal = commands.setPostWord(it)
                },
                label = { Text(stringResource(R.string.commands_post_word)) },
                singleLine = true,
                isError = postRefusal != null,
                modifier = Modifier.fillMaxWidth(),
            )
            postRefusal?.let { Text(stringResource(it.descriptionRes), color = colors.error, fontSize = 12.sp) }

            if (store.commands.isEmpty() && !adding && editing == null) {
                Text(
                    stringResource(R.string.commands_none),
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            for (command in store.commands) {
                CommandRow(
                    command = command,
                    summary = commandSummary(command, keys),
                    onEnabled = { commands.setEnabled(command.id, it) },
                    onEdit = {
                        adding = false
                        editing = command
                    },
                    onDelete = {
                        if (editing?.id == command.id) editing = null
                        commands.remove(command.id)
                    },
                )
            }

            if (adding || editing != null) {
                CommandEditor(
                    initial = editing,
                    registry = keys,
                    onCancel = {
                        adding = false
                        editing = null
                    },
                    preWord = store.preWord,
                    postWord = store.postWord,
                    onSave = { trigger, steps, usePreWord, usePostWord ->
                        val refusal =
                            editing
                                ?.let { commands.update(it.id, trigger, steps, usePreWord, usePostWord) }
                                ?: commands.add(trigger, steps, usePreWord, usePostWord)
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
                    Text(stringResource(R.string.commands_add))
                }
            }
        }
    }
}

/** One command: its enable switch, trigger and step summary, then Edit/Delete. */
@Composable
private fun CommandRow(
    command: Command,
    summary: String,
    onEnabled: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Switch(checked = command.enabled, onCheckedChange = onEnabled)
        Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
            Text(command.trigger, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(summary, color = colors.onSurfaceVariant, fontSize = 12.sp)
        }
        TextButton(onClick = onEdit, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.action_edit))
        }
        TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.action_delete), color = colors.error)
        }
    }
}

/** `Ctrl+Enter +100 ms · Enter` for the row's second line. */
@Composable
private fun commandSummary(
    command: Command,
    registry: KeyRegistry,
): String {
    if (command.steps.isEmpty()) return stringResource(R.string.commands_no_steps)
    val missingKey = stringResource(R.string.commands_missing_key)
    val parts = mutableListOf<String>()
    for (step in command.steps) {
        val label = registry.entries.firstOrNull { it.id == step.keyId }?.label ?: missingKey
        val pause = if (step.pauseMs > 0) stringResource(R.string.commands_pause_suffix, step.pauseMs) else ""
        parts.add(modifierPrefix(step.modifiers) + label + pause)
    }
    return parts.joinToString(" · ")
}

/** A draft step whose pause is edited as text, converted on save. */
private data class StepDraft(
    val keyId: String,
    val modifiers: Int,
    val pauseText: String,
)

/** The inline add/edit form; [onSave] returns a refusal or null when saved. */
@Composable
private fun CommandEditor(
    initial: Command?,
    registry: KeyRegistry,
    preWord: String,
    postWord: String,
    onCancel: () -> Unit,
    onSave: (String, List<CommandStep>, Boolean, Boolean) -> CommandError?,
) {
    val colors = LocalBlustrokeColors.current
    var trigger by remember(initial) { mutableStateOf(initial?.trigger.orEmpty()) }
    var drafts by remember(initial) {
        mutableStateOf(
            initial
                ?.steps
                ?.map {
                    StepDraft(it.keyId, it.modifiers, if (it.pauseMs == 0L) "" else it.pauseMs.toString())
                }.orEmpty(),
        )
    }
    var usePreWord by remember(initial) { mutableStateOf(initial?.usePreWord ?: true) }
    var usePostWord by remember(initial) { mutableStateOf(initial?.usePostWord ?: true) }
    var refusal by remember(initial) { mutableStateOf<CommandError?>(null) }

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = trigger,
            onValueChange = {
                trigger = it
                refusal = null
            },
            label = { Text(stringResource(R.string.commands_trigger)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (preWord.isNotBlank() || postWord.isNotBlank()) {
            Text(
                stringResource(R.string.commands_use_wrappers),
                color = colors.onSurfaceVariant,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
            if (preWord.isNotBlank()) {
                WrapperSwitch(stringResource(R.string.commands_require_before, preWord), usePreWord) { usePreWord = it }
            }
            if (postWord.isNotBlank()) {
                WrapperSwitch(stringResource(R.string.commands_require_after, postWord), usePostWord) { usePostWord = it }
            }
        }
        Text(
            stringResource(R.string.commands_steps),
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
        drafts.forEachIndexed { index, draft ->
            StepEditor(
                index = index,
                draft = draft,
                registry = registry,
                onChange = { next -> drafts = drafts.toMutableList().also { it[index] = next } },
                onRemove = { drafts = drafts.filterIndexed { at, _ -> at != index } },
            )
        }
        TextButton(
            onClick = { drafts = drafts + defaultDraft(registry) },
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text(stringResource(R.string.commands_add_step))
        }
        refusal?.let { Text(stringResource(it.descriptionRes), color = colors.error, fontSize = 12.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    val steps =
                        drafts.map {
                            CommandStep(it.keyId, it.modifiers, it.pauseText.toLongOrNull() ?: 0L)
                        }
                    refusal =
                        if (drafts.any { it.keyId.isEmpty() }) {
                            CommandError.UNKNOWN_KEY
                        } else {
                            onSave(trigger, steps, usePreWord, usePostWord)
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
            stringResource(R.string.commands_pause_note),
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
        )
    }
}

/** One opt-out row for a global wrapper word. */
@Composable
private fun WrapperSwitch(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Switch(checked = checked, onCheckedChange = onChange)
        Text(label, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp))
    }
}

/** One step: the registry key picker, its modifier toggles and its pause. */
@Composable
private fun StepEditor(
    index: Int,
    draft: StepDraft,
    registry: KeyRegistry,
    onChange: (StepDraft) -> Unit,
    onRemove: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    var picking by remember { mutableStateOf(false) }
    val selected = registry.entries.firstOrNull { it.id == draft.keyId }

    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.commands_step, index + 1),
                color = colors.onSurfaceVariant,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRemove, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_remove), color = colors.error)
            }
        }
        Box {
            OutlinedButton(
                onClick = { picking = true },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(selected?.let { modifierPrefix(it.modifiers) + it.label } ?: stringResource(R.string.commands_pick_key))
            }
            DropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                for (entry in registry.entries) {
                    DropdownMenuItem(
                        text = { Text(entry.menuLabel()) },
                        onClick = {
                            picking = false
                            onChange(draft.copy(keyId = entry.id, modifiers = entry.modifiers))
                        },
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToggleChip("Ctrl", Mods.CTRL.bits, draft.modifiers) {
                onChange(draft.copy(modifiers = it))
            }
            ToggleChip("Shift", Mods.SHIFT.bits, draft.modifiers) {
                onChange(draft.copy(modifiers = it))
            }
            ToggleChip("Alt", Mods.ALT.bits, draft.modifiers) {
                onChange(draft.copy(modifiers = it))
            }
        }
        OutlinedTextField(
            value = draft.pauseText,
            onValueChange = { raw ->
                onChange(draft.copy(pauseText = raw.filter { it.isDigit() }.take(5)))
            },
            label = { Text(stringResource(R.string.commands_pause_after)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Toggles one left-hand modifier bit. */
@Composable
private fun ToggleChip(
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

/** The default new step: the first registry key with its own modifiers. */
private fun defaultDraft(registry: KeyRegistry): StepDraft {
    val first = registry.entries.firstOrNull()
    return StepDraft(first?.id.orEmpty(), first?.modifiers ?: 0, "")
}

/** `Ctrl+F5` for the picker menu. */
private fun RegistryKey.menuLabel(): String = modifierPrefix(modifiers) + label
