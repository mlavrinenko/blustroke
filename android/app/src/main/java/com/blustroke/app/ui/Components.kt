package com.blustroke.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.R

/**
 * A status chip that always pairs its colour with a glyph, so success, warning
 * and info are never signalled by colour alone.
 */
@Composable
fun StatusBadge(
    glyph: String,
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .background(color.copy(alpha = 0.18f), RoundedCornerShape(999.dp))
                .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(glyph, color = color, fontWeight = FontWeight.Black, fontSize = 12.sp)
        Text(text, color = color, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
}

/** Resolves a [UiText] against the current configuration. */
@Suppress("SpreadOperator")
@Composable
fun UiText.text(): String = stringResource(id, *args.toTypedArray())

/**
 * A destination's own header: its name at display size, with room for the one
 * or two actions that belong to the whole screen.
 *
 * It carries the status bar inset, so a screen that opens with it needs no
 * other top padding. The name is the screen's context; there is no eyebrow
 * above it and no brand bar over it.
 */
@Composable
fun ScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = LocalBlustrokeColors.current
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .background(colors.surface)
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                ).padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = BlustrokeType.display,
            color = colors.onSurface,
            modifier = Modifier.weight(1f),
        )
        actions()
    }
}

/** A quiet group heading inside a screen. */
@Composable
fun SectionTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = BlustrokeType.micro,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.fillMaxWidth().padding(start = 4.dp, top = 20.dp, bottom = 8.dp),
    )
}

/**
 * A settings group: a sheet laid on the page, lighter than it.
 *
 * The filled [Card] default is `surfaceContainerHighest`, which on this page
 * reads as a slab of blue rather than paper. Every settings section and the
 * Models rows use this one container, so a group is the same object everywhere.
 */
@Composable
fun GroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = LocalBlustrokeColors.current.surfaceContainerLow),
        content = content,
    )
}

/**
 * The bottom sheet the device screens open: a [spacing]-gapped scrollable
 * column with the app's sheet padding, so their chrome cannot drift.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SheetScaffold(
    onDismiss: () -> Unit,
    spacing: Dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalBlustrokeColors.current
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
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            content()
        }
    }
}

/**
 * The (i) that hides a paragraph of guidance: tapping it opens [body] in a
 * dialog titled [title]. Screens stay dense and prose stays one tap away.
 */
@Composable
fun InfoHint(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalBlustrokeColors.current
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }, modifier = modifier) {
        Icon(
            imageVector = Icons.Outlined.Info,
            contentDescription = title,
            tint = colors.onSurfaceVariant,
        )
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(title) },
            text = { Text(body) },
            confirmButton = {
                TextButton(onClick = { open = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.action_done))
                }
            },
        )
    }
}

/**
 * The trailing overflow menu: a more-vert icon opening [content], which
 * receives a `dismiss` to close the menu from an item's onClick.
 */
@Composable
fun OverflowMenu(
    tint: Color = LocalBlustrokeColors.current.onSurfaceVariant,
    content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(
                imageVector = Icons.Filled.MoreVert,
                contentDescription = stringResource(R.string.common_more),
                tint = tint,
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            content { open = false }
        }
    }
}

/** The Edit/Delete pair trailing a settings row; Delete is error-coloured. */
@Composable
fun EditDeleteButtons(
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    TextButton(onClick = onEdit, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(R.string.action_edit))
    }
    TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(R.string.action_delete), color = colors.error)
    }
}

/**
 * The Save/Cancel pair closing an inline editor: [saveLabel] carries the add
 * form's "Add" or the edit form's "Save", and [onSave] runs its validation.
 */
@Composable
fun EditorButtons(
    saveLabel: String,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onSave, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(saveLabel)
        }
        TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.action_cancel))
        }
    }
}

/** The section's Add button: opens its inline editor below the list. */
@Composable
fun AddButton(
    label: String,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 48.dp).padding(top = 6.dp),
    ) {
        Text(label)
    }
}

/** Toggles one left-hand modifier bit. */
@Composable
fun ModifierToggleChip(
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
