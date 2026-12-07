package com.blustroke.app.ui.keys

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.blustroke.app.R
import com.blustroke.app.ui.BlustrokeColors
import com.blustroke.app.ui.BlustrokeType
import com.blustroke.app.ui.LocalBlustrokeColors

/**
 * The keycap toolbar: a horizontally scrollable row of keycaps with the `i`
 * button as its last item, a banner for the Caps Lock belief and edit mode, an
 * add/remove/reorder editor, and the modifier tooltip.
 *
 * The state is hoisted: [KeybarState] and its pure rules live in
 * [KeybarState.kt], so the screen owns the state and this file only renders it
 * and forwards taps.
 */
@Composable
fun KeycapToolbar(
    state: KeybarState,
    catalog: List<Keycap>,
    onState: (KeybarState) -> Unit,
    onSend: (KeyChord) -> Unit,
    onCaps: (Boolean) -> Unit,
    onCommand: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalBlustrokeColors.current
    var showHelp by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    BackHandler(enabled = state.editing) { onState(state.stopEditing()) }
    LaunchedEffect(state.editing) {
        if (state.editing) runCatching { focusRequester.requestFocus() }
    }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(if (state.editing) colors.surfaceContainer else colors.surfaceContainerLow)
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { event ->
                    if (state.editing && event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                        onState(state.stopEditing())
                        true
                    } else {
                        false
                    }
                },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(if (state.editing) colors.primary else colors.outlineVariant),
        )
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (state.capsOn || state.editing) {
                Banner(state, onState, onCaps)
            }
            KeyRow(state, onState, onSend, onCaps, onCommand, showHelp) { showHelp = it }
            if (state.editing) {
                AddRow(state, catalog, onState)
            }
        }
    }

    if (showHelp) {
        val density = LocalDensity.current
        Popup(
            alignment = Alignment.BottomEnd,
            offset = with(density) { IntOffset((-12).dp.roundToPx(), (-140).dp.roundToPx()) },
            onDismissRequest = { showHelp = false },
            properties = PopupProperties(focusable = true),
        ) {
            HelpCard()
        }
    }
}

/** The Caps badge with its send-off action, and the edit-mode note and Done. */
@Composable
private fun Banner(
    state: KeybarState,
    onState: (KeybarState) -> Unit,
    onCaps: (Boolean) -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    Row(
        modifier = Modifier.fillMaxWidth().height(32.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.capsOn) {
            Row(
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.warning)
                        .padding(start = 10.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.keybar_caps_on),
                    color = colors.onWarning,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    "✕",
                    color = colors.onWarning,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable {
                                onState(state.clearCaps())
                                onCaps(false)
                            }.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
        if (state.editing) {
            Text(stringResource(R.string.keybar_editing_keys), color = colors.primary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.weight(1f))
        if (state.editing) {
            TextButton(onClick = { onState(state.stopEditing()) }) { Text(stringResource(R.string.action_done)) }
        }
    }
}

/** The scrollable keycaps, with the `i` button last so it scrolls off a full bar. */
@Composable
private fun KeyRow(
    state: KeybarState,
    onState: (KeybarState) -> Unit,
    onSend: (KeyChord) -> Unit,
    onCaps: (Boolean) -> Unit,
    onCommand: (String) -> Unit,
    helpShown: Boolean,
    onHelp: (Boolean) -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.keys.forEachIndexed { index, key ->
            KeycapButton(key, state, index, onState, onSend, onCaps, onCommand)
        }
        Box(
            modifier =
                Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (helpShown) colors.primary else Color.Transparent)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { onHelp(!helpShown) },
                            onLongPress = {
                                onHelp(false)
                                onState(state.toggleEditing())
                            },
                        )
                    },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Info,
                contentDescription = stringResource(R.string.keybar_help_description),
                tint = if (helpShown) colors.onPrimary else colors.onSurfaceVariant,
            )
        }
    }
}

/** One keycap: sticky highlight, LOCKED tag, Caps warning and edit mini-controls. */
@Composable
private fun KeycapButton(
    key: Keycap,
    state: KeybarState,
    index: Int,
    onState: (KeybarState) -> Unit,
    onSend: (KeyChord) -> Unit,
    onCaps: (Boolean) -> Unit,
    onCommand: (String) -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    val mode = state.mods[key.id] ?: ModState.OFF
    val tint = keycapTint(key, mode, state.capsOn, colors)
    val command = key.kind == KeyKind.COMMAND
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .height(40.dp)
                    .widthIn(min = 48.dp, max = if (command) 160.dp else Dp.Unspecified)
                    .clip(RoundedCornerShape(10.dp))
                    .background(tint.background)
                    .border(1.dp, tint.border, RoundedCornerShape(10.dp))
                    .clickable(enabled = !state.editing) {
                        onKeycap(key, state, onState, onSend, onCaps, onCommand)
                    }.padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (command) "▶ ${key.label}" else key.label,
                color = tint.content,
                style = BlustrokeType.label,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (mode == ModState.LOCKED) {
                Text(
                    stringResource(R.string.keybar_locked),
                    color = tint.content,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp),
                )
            }
        }
        if (state.editing) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MiniButton("←", enabled = index > 0) { onState(state.moveKey(index, index - 1)) }
                MiniButton("→", enabled = index < state.keys.lastIndex) {
                    onState(state.moveKey(index, index + 1))
                }
                MiniButton("✕", enabled = true) { onState(state.removeKey(key.id)) }
            }
        }
    }
}

/** Routes a keycap tap to the modifier, Caps, chord or command rule. */
private fun onKeycap(
    key: Keycap,
    state: KeybarState,
    onState: (KeybarState) -> Unit,
    onSend: (KeyChord) -> Unit,
    onCaps: (Boolean) -> Unit,
    onCommand: (String) -> Unit,
) {
    when (key.kind) {
        KeyKind.MOD -> {
            onState(state.tapModifier(key.id, SystemClock.uptimeMillis()))
        }

        KeyKind.CAPS -> {
            val next = state.toggleCaps()
            onState(next)
            onCaps(next.capsOn)
        }

        KeyKind.SEND -> {
            val chord = state.chord(key) ?: return
            onState(chord.state)
            onSend(chord)
        }

        KeyKind.COMMAND -> {
            onCommand(key.commandId)
        }
    }
}

/** The keycap's background, content and border for its current role and mode. */
private data class KeycapTint(
    val background: Color,
    val content: Color,
    val border: Color,
)

private fun keycapTint(
    key: Keycap,
    mode: ModState,
    capsOn: Boolean,
    colors: BlustrokeColors,
): KeycapTint =
    when {
        key.kind == KeyKind.COMMAND -> {
            KeycapTint(colors.secondaryContainer, colors.onSecondaryContainer, colors.secondary)
        }

        key.kind == KeyKind.CAPS && capsOn -> {
            KeycapTint(colors.warning, colors.onWarning, colors.warning)
        }

        mode == ModState.LOCKED -> {
            KeycapTint(colors.primary, colors.onPrimary, colors.primary)
        }

        mode == ModState.ONCE -> {
            KeycapTint(colors.primaryContainer, colors.onPrimaryContainer, colors.primary)
        }

        else -> {
            KeycapTint(colors.surfaceContainerHighest, colors.onSurface, Color.Transparent)
        }
    }

/** A small reorder/remove control under a keycap in edit mode. */
@Composable
private fun MiniButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    Box(
        modifier =
            Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.surfaceContainerHighest)
                .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = colors.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.38f),
            fontSize = 14.sp,
        )
    }
}

/** The keycaps edit mode can still add, as one tap targets. */
@Composable
private fun AddRow(
    state: KeybarState,
    catalog: List<Keycap>,
    onState: (KeybarState) -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    val addable = state.addableKeys(catalog)
    if (addable.isEmpty()) return
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.keybar_add), color = colors.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        addable.forEach { key ->
            Box(
                modifier =
                    Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.surfaceContainerHigh)
                        .border(1.dp, colors.outlineVariant, RoundedCornerShape(8.dp))
                        .clickable { onState(state.addKey(key)) }
                        .padding(horizontal = 10.dp, vertical = 12.dp),
            ) {
                Text(
                    "+ ${if (key.kind == KeyKind.COMMAND) "▶ " else ""}${key.label}",
                    color = colors.onSurface,
                    fontSize = 13.sp,
                )
            }
        }
    }
}

/** The three-line modifier tooltip, in plain wording. */
@Composable
private fun HelpCard() {
    val colors = LocalBlustrokeColors.current
    Column(
        modifier =
            Modifier
                .width(240.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(colors.surfaceContainerHighest)
                .border(1.dp, colors.outlineVariant, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(stringResource(R.string.keybar_help_tap), color = colors.onSurface, fontSize = 13.sp)
        Text(stringResource(R.string.keybar_help_double), color = colors.onSurface, fontSize = 13.sp)
        Text(stringResource(R.string.keybar_help_hold), color = colors.onSurface, fontSize = 13.sp)
    }
}
