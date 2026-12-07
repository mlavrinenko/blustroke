package com.blustroke.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.DictationController
import com.blustroke.app.LayoutChoice
import com.blustroke.app.LayoutEntry
import com.blustroke.app.LayoutError
import com.blustroke.app.R
import com.blustroke.app.StoredLayout
import com.blustroke.app.ui.GroupCard
import com.blustroke.app.ui.LocalBlustrokeColors
import com.blustroke.proto.Mods

/**
 * Settings -> Keyboard layouts: the read-only built-ins plus the user's own
 * tables, and an inline editor built around a drawn keyboard.
 *
 * A built-in is never edited in place: Copy opens the editor prefilled with its
 * table, and saving appends a new user layout. A layout a device still names
 * cannot be deleted; the refusal names the reason and the device editor is
 * where the cycle is repointed.
 */
@Composable
fun KeyboardLayoutsSection(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    val store = controller.layoutStore
    val book = store.book
    val catalog = controller.layouts
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<StoredLayout?>(null) }
    var copying by remember { mutableStateOf<StoredLayout?>(null) }
    var refusal by remember { mutableStateOf<LayoutError?>(null) }

    GroupCard {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.keyboard_layouts_title),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(R.string.keyboard_layouts_intro),
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
            )

            Text(
                stringResource(R.string.keyboard_layouts_builtin),
                color = colors.onSurfaceVariant,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            for (choice in catalog.builtIn) {
                val copyName = stringResource(R.string.common_copy_name, choice.name)
                BuiltInLayoutRow(
                    choice = choice,
                    onCopy = {
                        adding = false
                        editing = null
                        refusal = null
                        copying =
                            StoredLayout(
                                id = "",
                                name = copyName,
                                defaultMods = Mods.NONE,
                                entries = choice.entries,
                            )
                    },
                )
            }

            Text(
                stringResource(R.string.keyboard_layouts_yours),
                color = colors.onSurfaceVariant,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            if (book.layouts.isEmpty()) {
                Text(
                    stringResource(R.string.keyboard_layouts_empty),
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp,
                )
            }
            val copyFormat = stringResource(R.string.common_copy_name)
            for (layout in book.layouts) {
                UserLayoutRow(
                    layout = layout,
                    onEdit = {
                        adding = false
                        copying = null
                        refusal = null
                        editing = layout
                    },
                    onDuplicate = {
                        refusal = null
                        store.duplicate(layout.id, copyFormat)
                    },
                    onDelete = {
                        refusal = store.remove(layout.id)
                    },
                )
            }
            refusal?.let { Text(stringResource(it.descriptionRes), color = colors.error, fontSize = 12.sp) }

            if (adding || editing != null || copying != null) {
                LayoutEditor(
                    initial = editing ?: copying,
                    onCancel = {
                        adding = false
                        editing = null
                        copying = null
                    },
                    onSave = { name, defaultMods, entries ->
                        val error =
                            editing
                                ?.let { store.update(it.id, name, defaultMods, entries) }
                                ?: store.add(name, defaultMods, entries)
                        if (error == null) {
                            adding = false
                            editing = null
                            copying = null
                        }
                        error
                    },
                )
            } else {
                Button(
                    onClick = { adding = true },
                    modifier = Modifier.heightIn(min = 48.dp).padding(top = 6.dp),
                ) {
                    Text(stringResource(R.string.keyboard_layouts_add))
                }
            }
        }
    }
}

/** One read-only built-in: its name, a badge, and Copy into the editor. */
@Composable
private fun BuiltInLayoutRow(
    choice: LayoutChoice,
    onCopy: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(choice.name, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(
            stringResource(R.string.keyboard_layouts_builtin),
            color = colors.onSurfaceVariant,
            fontSize = 11.sp,
        )
        TextButton(onClick = onCopy, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.keyboard_layouts_copy))
        }
    }
}

/** One user layout: its name and size, then edit, duplicate and delete. */
@Composable
private fun UserLayoutRow(
    layout: StoredLayout,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(layout.name, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text(
            pluralStringResource(
                R.plurals.keyboard_layouts_entries_count,
                layout.entries.size,
                layout.entries.size,
            ),
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = onEdit, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.keyboard_layouts_edit))
            }
            TextButton(onClick = onDuplicate, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.keyboard_layouts_duplicate))
            }
            TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.keyboard_layouts_delete), color = colors.error)
            }
        }
    }
}

/**
 * The inline add/edit form. The table is built by tapping a drawn physical key,
 * then entering the character that key should type at the selected level, so no
 * scancode is typed by hand. [onSave] returns a refusal or null when saved.
 */
@Composable
private fun LayoutEditor(
    initial: StoredLayout?,
    onCancel: () -> Unit,
    onSave: (
        name: String,
        defaultMods: Mods,
        entries: List<LayoutEntry>,
    ) -> LayoutError?,
) {
    val colors = LocalBlustrokeColors.current
    var name by remember(initial) { mutableStateOf(initial?.name.orEmpty()) }
    var level by remember(initial) { mutableStateOf(initial?.defaultMods?.bits ?: 0) }
    var entries by remember(initial) { mutableStateOf(initial?.entries.orEmpty()) }
    var selected by remember(initial) { mutableStateOf<Int?>(null) }
    var character by remember(initial) { mutableStateOf("") }
    var refusal by remember(initial) { mutableStateOf<LayoutError?>(null) }
    var showHint by remember(initial) { mutableStateOf(false) }

    val mods = Mods.fromBits(level)

    /** Binds one character to the selected key at the current level. */
    fun assign() {
        val codePoint = character.takeIf { it.isNotEmpty() }?.codePointAt(0)
        val scancode = selected
        when {
            scancode == null || codePoint == null -> {
                showHint = true
            }

            else -> {
                entries =
                    entries.filterNot {
                        it.character == codePoint || (it.scancode == scancode && it.mods == mods)
                    } + LayoutEntry(codePoint, scancode, mods)
                character = ""
                showHint = false
            }
        }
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
            label = { Text(stringResource(R.string.keyboard_layouts_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Text(
            stringResource(R.string.keyboard_layouts_default_mods),
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
        )
        Text(
            stringResource(R.string.keyboard_layouts_mods_help),
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.keyboard_layouts_none),
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
                modifier = Modifier.padding(end = 4.dp),
            )
            for ((label, bit) in LAYOUT_LEVEL_MODIFIERS) {
                FilterChip(
                    selected = level and bit != 0,
                    onClick = { level = level xor bit },
                    label = { Text(label) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }

        Text(
            stringResource(R.string.keyboard_layouts_keyboard_note),
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
        )
        DrawnKeyboard(
            selected = selected,
            onSelect = { selected = it },
        )
        Text(
            selected?.let { stringResource(R.string.keyboard_layouts_selected_key, keyLabel(it)) }
                ?: stringResource(R.string.keyboard_layouts_no_key),
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = character,
                onValueChange = {
                    character = it
                    showHint = false
                },
                label = { Text(stringResource(R.string.keyboard_layouts_character)) },
                singleLine = true,
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = { assign() },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.keyboard_layouts_assign))
            }
        }
        if (showHint) {
            Text(
                stringResource(R.string.keyboard_layouts_assign_note),
                color = colors.error,
                fontSize = 12.sp,
            )
        }

        Text(
            stringResource(R.string.keyboard_layouts_entries),
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
        )
        for (entry in entries) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${String(Character.toChars(entry.character))}  ·  ${keyLabel(entry.scancode)} " +
                        "(${modsLabel(entry.mods)})",
                    fontSize = 14.sp,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { entries = entries.filterNot { it == entry } },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.keyboard_layouts_remove), color = colors.error)
                }
            }
        }

        refusal?.let { Text(stringResource(it.descriptionRes), color = colors.error, fontSize = 12.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { refusal = onSave(name, mods, entries) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    stringResource(
                        if (initial != null) R.string.keyboard_layouts_save else R.string.keyboard_layouts_create,
                    ),
                )
            }
            TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.keyboard_layouts_cancel))
            }
        }
    }
}

/** The drawn physical keyboard: one scrollable row per [KEYBOARD_ROWS] row. */
@Composable
private fun DrawnKeyboard(
    selected: Int?,
    onSelect: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (keyRow in KEYBOARD_ROWS) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (key in keyRow) {
                    KeyCap(
                        key = key,
                        selected = key.scancode == selected,
                        onClick = { onSelect(key.scancode) },
                    )
                }
            }
        }
    }
}

/** One cap on the drawn keyboard; its label is its accessible name. */
@Composable
private fun KeyCap(
    key: DrawnKey,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    OutlinedButton(
        onClick = onClick,
        border = BorderStroke(1.dp, if (selected) colors.primary else colors.outline),
        colors =
            ButtonDefaults.outlinedButtonColors(
                containerColor = if (selected) colors.primaryContainer else colors.surface,
                contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
            ),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        modifier =
            Modifier
                .heightIn(min = 48.dp)
                .semantics { this.selected = selected },
    ) {
        Text(key.label, fontSize = 12.sp)
    }
}
