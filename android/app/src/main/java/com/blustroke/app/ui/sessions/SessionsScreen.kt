@file:Suppress("DEPRECATION")

package com.blustroke.app.ui.sessions

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.DiarizationBundle
import com.blustroke.app.DictationController
import com.blustroke.app.ModelEntry
import com.blustroke.app.R
import com.blustroke.app.SessionMeta
import com.blustroke.app.ui.BlustrokeMark
import com.blustroke.app.ui.BlustrokeType
import com.blustroke.app.ui.InfoHint
import com.blustroke.app.ui.LocalBlustrokeColors
import com.blustroke.app.ui.OverflowMenu
import com.blustroke.app.ui.ScreenHeader
import com.blustroke.app.ui.dictate.audioLive
import kotlinx.coroutines.delay
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Sessions: the stored Listen sessions, newest first. Tapping a row opens it
 * into Dictate — its transcript becomes the base that Listen continues — the
 * row's menu renames or deletes it, New session drops the current binding so
 * the next Listen records a fresh session, and Delete all clears the store
 * behind a count-naming confirm. Every action is refused while a live session
 * is being recorded, because the service owns the transcript and the
 * recording then. A [pickedId] carried in from Dictate's session line scrolls
 * that row into view and lights it for [PICK_HIGHLIGHT_MILLIS]; a direct open
 * passes null and lights nothing.
 */
@Composable
fun SessionsScreen(
    controller: DictationController,
    pickedId: String?,
    onGoDictate: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    val state = controller.sessionState
    val locale = LocalConfiguration.current.locales[0]
    val zone = remember { ZoneId.systemDefault() }
    val live = audioLive(controller.dictation.phase)
    val transcribe = controller.dictation
    val models = transcribeModels(controller.catalog, controller.installed)
    var transcribePick by remember { mutableStateOf<SessionMeta?>(null) }
    var transcribeOpen by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<SessionMeta?>(null) }
    var deleting by remember { mutableStateOf<SessionMeta?>(null) }
    var deletingAll by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val pick = sessionPick(state.sessions, pickedId)
    var highlightId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { controller.refreshSessions() }

    // A pass that ended with nothing to show — cancelled or failed — closes
    // its dialog instead of leaving an empty result behind.
    LaunchedEffect(transcribe.transcribing, transcribe.transcribeSession, transcribe.transcribeText) {
        val open = transcribeOpen ?: return@LaunchedEffect
        if (transcribe.transcribeSession == open && !transcribe.transcribing && transcribe.transcribeText.isEmpty()) {
            controller.clearTranscribe()
            transcribeOpen = null
        }
    }

    // The pick is the effect's key, so a recomposition keeps the countdown
    // running instead of restarting it; a newer pick re-arms it, and the
    // caller clearing the pick (leaving the tab) lights nothing.
    LaunchedEffect(pickedId) {
        highlightId = pickedId
        if (pickedId != null) {
            delay(PICK_HIGHLIGHT_MILLIS)
            highlightId = null
        }
    }

    // A drag is the one interaction that neither leaves the tab nor opens a
    // dialog, so it is what fades a still-lit row early.
    val dragging by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragging) {
        if (dragging) highlightId = null
    }

    // Once the store loads and the picked row exists, bring it into view. An
    // instant jump, not an animated one: a pick near the end of a long store
    // would otherwise scroll through every row.
    LaunchedEffect(pick) {
        pick?.let { listState.scrollToItem(it.index) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = stringResource(R.string.settings_sessions_title),
            actions = {
                InfoHint(
                    title = stringResource(R.string.settings_sessions_title),
                    body = stringResource(R.string.sessions_note),
                )
                TextButton(onClick = {
                    controller.newSession()
                    onGoDictate()
                }) {
                    Text(stringResource(R.string.sessions_new))
                }
            },
        )
        if (state.sessions.isEmpty()) {
            EmptySessions(Modifier.fillMaxSize())
            return@Column
        }
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            items(state.sessions, key = { it.id }) { meta ->
                SessionRow(
                    meta = meta,
                    current = state.currentId == meta.id,
                    highlighted = highlightId == meta.id,
                    live = live,
                    transcribeEnabled = !live && models.isNotEmpty(),
                    locale = locale,
                    zone = zone,
                    engines = controller.diarizationBundles,
                    onOpen = {
                        controller.openSession(meta.id)
                        onGoDictate()
                    },
                    onTranscribe = { transcribePick = meta },
                    onRename = { renaming = meta },
                    onDelete = { deleting = meta },
                )
            }
            // The bulk action lives at the end of the list, not in the header:
            // it is destructive, rare, and has no business beside New session.
            item {
                TextButton(
                    onClick = { deletingAll = true },
                    enabled = !live,
                    modifier = Modifier.padding(start = 8.dp, top = 8.dp, bottom = 24.dp),
                ) {
                    Text(stringResource(R.string.sessions_delete_all), color = colors.error)
                }
            }
        }
    }

    renaming?.let { meta ->
        RenameSessionDialog(
            initial = meta.name.orEmpty(),
            onDismiss = { renaming = null },
            onConfirm = { name ->
                controller.renameSession(meta.id, name)
                renaming = null
            },
        )
    }

    deleting?.let { meta ->
        DeleteConfirmDialog(
            title = stringResource(R.string.sessions_delete_title),
            message = stringResource(R.string.sessions_delete_message, sessionTitle(meta, locale, zone)),
            onDismiss = { deleting = null },
            onConfirm = {
                controller.deleteSession(meta.id)
                deleting = null
            },
        )
    }

    if (deletingAll) {
        DeleteConfirmDialog(
            title = stringResource(R.string.sessions_delete_all_title),
            message =
                pluralStringResource(
                    R.plurals.sessions_delete_all_message,
                    state.sessions.size,
                    state.sessions.size,
                ),
            onDismiss = { deletingAll = false },
            onConfirm = {
                controller.deleteAllSessions()
                deletingAll = false
            },
        )
    }

    transcribePick?.let { meta ->
        TranscribeModelDialog(
            models = models,
            onDismiss = { transcribePick = null },
            onPick = { entry ->
                transcribePick = null
                transcribeOpen = meta.id
                controller.transcribeSession(meta.id, entry)
            },
        )
    }

    transcribeOpen?.let { id ->
        when {
            transcribe.transcribing && transcribe.transcribeSession == id -> {
                TranscribeProgressDialog(
                    progress = transcribe.transcribeProgress,
                    onCancel = controller::cancelTranscribe,
                )
            }

            transcribe.transcribeSession == id && transcribe.transcribeText.isNotEmpty() -> {
                TranscribeResultDialog(
                    text = transcribe.transcribeText,
                    onSend = { controller.sendBatchText(transcribe.transcribeText) },
                    onDismiss = {
                        controller.clearTranscribe()
                        transcribeOpen = null
                    },
                )
            }
        }
    }
}

/**
 * The empty store, said from the middle of the page.
 *
 * A list with nothing in it is a composition, not a paragraph stranded under
 * the header: the mark holds the centre, the title names the state, the body
 * says what would fill it. The header keeps the one action, so the middle
 * stays quiet.
 */
@Composable
private fun EmptySessions(modifier: Modifier = Modifier) {
    val colors = LocalBlustrokeColors.current
    Column(
        modifier = modifier.padding(horizontal = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = BlustrokeMark,
            contentDescription = null,
            tint = colors.outlineVariant,
            modifier = Modifier.size(44.dp),
        )
        Spacer(Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.sessions_empty_title),
            style = BlustrokeType.title,
            color = colors.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.sessions_empty),
            style = BlustrokeType.body,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** The picked row's fade between the primary container tint and its normal one. */
private const val HIGHLIGHT_FADE_MILLIS = 400

/**
 * One stored session: its title, its length and engine, and its row menu. A
 * [highlighted] row — the one Dictate's session line opened — takes the primary
 * container tint and fades back from it.
 */
@Composable
private fun SessionRow(
    meta: SessionMeta,
    current: Boolean,
    highlighted: Boolean,
    live: Boolean,
    transcribeEnabled: Boolean,
    locale: Locale,
    zone: ZoneId,
    engines: List<DiarizationBundle>,
    onOpen: () -> Unit,
    onTranscribe: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    val container by animateColorAsState(
        targetValue = if (highlighted) colors.primaryContainer else colors.surfaceContainerLow,
        animationSpec = tween(HIGHLIGHT_FADE_MILLIS),
        label = "session-highlight",
    )
    val engine = sessionEngine(meta.settings?.engine, engines) ?: stringResource(R.string.common_none)
    val date = sessionDate(meta.startedMillis, locale, zone)
    val duration = sessionDuration(meta.seconds)
    val subtitle =
        if (sessionNamed(meta)) {
            stringResource(R.string.sessions_meta, date, duration, engine)
        } else {
            stringResource(R.string.sessions_meta_short, duration, engine)
        }
    Card(
        onClick = onOpen,
        enabled = !live,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = container),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 2.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = sessionTitle(meta, locale, zone),
                        color = colors.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (current) {
                        Text(
                            text = stringResource(R.string.sessions_current),
                            color = colors.primary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Text(
                    text = subtitle,
                    color = colors.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OverflowMenu { dismiss ->
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_open)) },
                    enabled = !live,
                    onClick = {
                        dismiss()
                        onOpen()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.sessions_transcribe)) },
                    enabled = transcribeEnabled,
                    onClick = {
                        dismiss()
                        onTranscribe()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.sessions_rename)) },
                    enabled = !live,
                    onClick = {
                        dismiss()
                        onRename()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_delete)) },
                    enabled = !live,
                    onClick = {
                        dismiss()
                        onDelete()
                    },
                )
            }
        }
    }
}

/** Names a session; an empty field restores the date label. */
@Composable
private fun RenameSessionDialog(
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sessions_rename_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.sessions_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = stringResource(R.string.sessions_name_note),
                    color = colors.onSurfaceVariant,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

/**
 * Confirms a destructive session action: Delete is the error-coloured button
 * and Cancel the safe default. The caller names the session (or the count) in
 * [message].
 */
@Composable
private fun DeleteConfirmDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_delete), color = colors.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

/** Picks the installed offline model a batch transcription runs with. */
@Composable
private fun TranscribeModelDialog(
    models: List<ModelEntry>,
    onDismiss: () -> Unit,
    onPick: (ModelEntry) -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sessions_transcribe_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.sessions_transcribe_pick),
                    color = colors.onSurfaceVariant,
                    fontSize = 12.sp,
                )
                models.forEach { entry ->
                    TextButton(
                        onClick = { onPick(entry) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("${entry.name} (${entry.sizeMb} MB)")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

/** Shows the batch pass's progress; Cancel stops it at the next window. */
@Composable
private fun TranscribeProgressDialog(
    progress: Float,
    onCancel: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.sessions_transcribe_title)) },
        text = {
            Column {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    color = colors.primary,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "${(progress.coerceIn(0f, 1f) * 100).roundToInt()}%",
                    color = colors.onSurfaceVariant,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

/**
 * Shows the finished text: Copy puts it on the clipboard and Send types it to
 * the host through the link; both leave the dialog open so a failed send can
 * be retried, and Close drops the text from the bus.
 */
@Composable
private fun TranscribeResultDialog(
    text: String,
    onSend: () -> Unit,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sessions_transcribe_result)) },
        text = {
            Column(modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                Text(text = text, fontSize = 14.sp)
            }
        },
        confirmButton = {
            TextButton(
                onClick = { clipboard.setText(AnnotatedString(text)) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.action_copy))
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onSend, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.action_send))
                }
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.action_close))
                }
            }
        },
    )
}
