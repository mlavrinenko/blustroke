@file:Suppress("DEPRECATION")

package com.blustroke.app.ui.dictate

import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.DiarizationBundle
import com.blustroke.app.DiarizationExport
import com.blustroke.app.DictationBus
import com.blustroke.app.DictationController
import com.blustroke.app.Language
import com.blustroke.app.LanguageCatalog
import com.blustroke.app.LinkState
import com.blustroke.app.ModelPhase
import com.blustroke.app.R
import com.blustroke.app.RecognizedWord
import com.blustroke.app.SendEvent
import com.blustroke.app.SendOutcome
import com.blustroke.app.SessionRef
import com.blustroke.app.chordSupported
import com.blustroke.app.missingLanguages
import com.blustroke.app.ui.BlustrokeColors
import com.blustroke.app.ui.BlustrokeMark
import com.blustroke.app.ui.BlustrokeType
import com.blustroke.app.ui.LocalBlustrokeColors
import com.blustroke.app.ui.OverflowMenu
import com.blustroke.app.ui.SpeakerPalette
import com.blustroke.app.ui.StatusBadge
import com.blustroke.app.ui.keys.KeybarState
import com.blustroke.app.ui.keys.KeycapPrefs
import com.blustroke.app.ui.keys.KeycapToolbar
import com.blustroke.app.ui.keys.keybarCatalog
import com.blustroke.app.ui.keys.stopEditing
import com.blustroke.app.ui.settings.OldFirmwareWarning
import com.blustroke.app.ui.settings.PairingProgressRow
import com.blustroke.app.ui.settings.PairingSteps
import com.blustroke.app.ui.text
import com.blustroke.proto.CAPS_LOCK
import com.blustroke.proto.Mods
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * Dictate: one controls row (dongle pill, Listen, one overflow menu) over a
 * full-height transcript that sticks to the bottom while the user is there,
 * plus the model-readiness gate and the firmware warning. The pill taps to
 * connect or disconnect and long-presses for the live metrics sheet; an
 * unpaired dongle opens the Pair card. The keycap toolbar is a separate task.
 */
@Composable
fun DictateScreen(
    controller: DictationController,
    onOpenModels: () -> Unit,
    onOpenSessions: (String?) -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    val state = controller.dictation
    val linked = state.link is LinkState.Linked
    val modelReady = controller.modelPhase == ModelPhase.READY
    val pill = chipState(state.link)
    val verb = listenVerb(state.phase)
    val undoTappable = undoEnabled(state.phase, linked) && state.text.isNotEmpty()
    val undoVerb = undoLabel(state.phase)
    val unloadable = unloadEnabled(state.phase, state.modelHeld)
    val missing = missingLanguages(controller.devices.active, controller.active, controller.layouts)
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val diarization = controller.diarizationEnabled
    val speakerColors =
        remember(diarization, controller.diarizationColors, colors) {
            if (diarization) SpeakerPalette.resolve(colors, controller.diarizationColors) else emptyList()
        }
    val speakerLabels = hasSpeakerLabels(state.words)
    val diarizing = state.diarizing
    val installedBundles =
        remember(controller.diarizationBundles, controller.installed) {
            controller.diarizationBundles.filter { controller.installed[it.id] == true }
        }
    val saveLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            uri?.let { saveTranscript(context, it, controller) }
        }
    val saveDiarizationLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument(DiarizationExport.formatOf(controller.diarizationFormat).mimeType),
        ) { uri ->
            uri?.let { saveDiarization(context, it, controller) }
        }
    var showSheet by remember { mutableStateOf(false) }
    var showReDiarize by remember { mutableStateOf(false) }
    var showPair by remember { mutableStateOf(false) }
    var sessionConfirm by remember { mutableStateOf<SessionAction?>(null) }
    // The Pair card is done the moment the dongle reports a live bond.
    LaunchedEffect(state.link) {
        if (state.link is LinkState.Linked) showPair = false
    }
    val registry = controller.keyRegistry.registry
    val commands = controller.commands.store.commands
    val catalog = remember(registry, commands) { keybarCatalog(registry, commands) }
    val keybarPrefs = remember { KeycapPrefs(context) }
    var keybar by remember { mutableStateOf(KeybarState(keys = keybarPrefs.load(catalog))) }
    LaunchedEffect(keybar.keys) { keybarPrefs.save(keybar.keys) }

    Column(modifier = Modifier.fillMaxSize()) {
        DictateHeader(controller)
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            Transcript(
                text = state.text,
                words = state.words,
                sends = state.sends,
                palette = speakerColors,
                modifier = Modifier.fillMaxSize(),
            )
            if (keybar.editing) {
                Box(
                    modifier =
                        Modifier
                            .matchParentSize()
                            .background(Color.Black.copy(alpha = 0.28f))
                            .clickable { keybar = keybar.stopEditing() },
                )
            }
            // The gate rides the transcript's bottom edge instead of the
            // column below, so the controls row never moves when the message
            // appears or hides.
            ModelGate(
                controller,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            )
        }

        state.session?.takeIf { closeOffered(state) }?.let { ref ->
            SessionLine(
                ref = ref,
                phase = state.phase,
                onOpenSessions = { onOpenSessions(ref.id) },
                onNew = { sessionConfirm = SessionAction.NEW },
                onClose = { sessionConfirm = SessionAction.CLOSE },
            )
        }

        ControlsRow(
            pill = pill,
            backlog = state.backlogSeconds,
            verb = verb,
            modelReady = modelReady,
            starting = state.startingProgress,
            menu =
                TranscriptMenuModel(
                    transcriptNotEmpty = state.text.isNotEmpty(),
                    diarization = diarization,
                    diarizationLabels = speakerLabels,
                    reDiarizable = state.words.isNotEmpty() && !diarizing,
                    undoTappable = undoTappable,
                    undoLabel = undoVerb,
                    unloadable = unloadable,
                    onUndo = {
                        if (controller.undoTranscript()) {
                            val note = if (linked) R.string.undo_phrase_note else R.string.undo_phrase_no_link
                            Toast.makeText(context, note, Toast.LENGTH_SHORT).show()
                        }
                    },
                    onCopy = { copyTranscript(context, clipboard, controller) },
                    onSave = { saveLauncher.launch(transcriptFileName(System.currentTimeMillis())) },
                    onCopyDiarization = { copyDiarization(context, clipboard, controller) },
                    onSaveDiarization = {
                        saveDiarizationLauncher.launch(
                            diarizationFileName(System.currentTimeMillis(), controller.diarizationFormat),
                        )
                    },
                    onReDiarize = { showReDiarize = true },
                    onUnload = { controller.unloadModel() },
                ),
            onPillTap = {
                when (pillTap(state.link)) {
                    PillTap.CONNECT -> controller.connectDongle()
                    PillTap.DISCONNECT -> controller.disconnectDongle()
                    PillTap.PAIR -> showPair = true
                    PillTap.NONE -> Unit
                }
            },
            onPillLong = { showSheet = true },
            onListen = { controller.toggleListen() },
        )

        if (diarizing) {
            ReDiarizeProgress(
                progress = state.diarizeProgress,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
        }

        if (missing.isNotEmpty() && linked) {
            ModelMismatchWarning(
                model = controller.active?.name.orEmpty(),
                missing = missing,
                languageNames = controller.languages,
                onOpenModels = onOpenModels,
            )
        }

        FirmwareWarning(state.link)
        KeycapToolbar(
            state = keybar,
            catalog = catalog,
            onState = { keybar = it },
            onSend = { chord -> controller.sendChord(chord.label, chord.mods, chord.scancode) },
            onCaps = { on ->
                controller.sendChord(
                    if (on) "Caps Lock on" else "Caps Lock off",
                    Mods.NONE,
                    CAPS_LOCK,
                )
            },
            onCommand = { controller.sendCommand(it) },
        )
    }

    if (showSheet) {
        StatusSheet(
            controller = controller,
            onDismiss = { showSheet = false },
            onReconnect = {
                showSheet = false
                controller.reconnect()
            },
        )
    }

    if (showReDiarize) {
        ReDiarizeDialog(
            bundles = installedBundles,
            onChoose = { bundle ->
                showReDiarize = false
                controller.reDiarize(bundle)
            },
            onDismiss = { showReDiarize = false },
        )
    }

    if (showPair) {
        PairDialog(
            link = state.link,
            pairing = controller.pairingInFlight,
            onPair = { controller.pair() },
            onCancelPairing = { controller.cancelPairing() },
            onDismiss = { showPair = false },
        )
    }

    sessionConfirm?.let { action ->
        SessionConfirmDialog(
            action = action,
            onConfirm = {
                sessionConfirm = null
                when (action) {
                    SessionAction.NEW -> controller.newSession()
                    SessionAction.CLOSE -> controller.closeSession()
                }
            },
            onDismiss = { sessionConfirm = null },
        )
    }
}

/** The session line's actions; each asks before it discards. */
private enum class SessionAction { NEW, CLOSE }

/** The confirm both session-line actions share: nothing discards before it. */
@Composable
private fun SessionConfirmDialog(
    action: SessionAction,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val title = if (action == SessionAction.NEW) R.string.sessions_new else R.string.sessions_close
    val message = if (action == SessionAction.NEW) R.string.sessions_new_confirm else R.string.sessions_close_confirm
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(message)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(title))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

/**
 * The session line directly over the controls: a dot filled while the mic is
 * live and hollow while paused, the session's identity and advancing age, and
 * the two icon actions — New session and Close session, each with a content
 * description and a confirm. Tapping the identity opens Sessions. The icons
 * are [IconButton]s, so each keeps its 48 dp touch target.
 */
@Composable
private fun SessionLine(
    ref: SessionRef,
    phase: DictationBus.Phase,
    onOpenSessions: () -> Unit,
    onNew: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    val locale = LocalConfiguration.current.locales[0]
    val zone = remember { ZoneId.systemDefault() }
    val now = rememberSessionNow()
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onOpenSessions)
                    .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SessionDot(sessionDotFilled(phase), colors.primary)
            Text(
                text = "${sessionIdentity(ref, locale, zone)} · ${sessionAge(ref, now)}",
                color = colors.onSurfaceVariant,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        IconButton(onClick = onNew) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = stringResource(R.string.sessions_new),
                tint = colors.primary,
            )
        }
        IconButton(onClick = onClose) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = stringResource(R.string.sessions_close),
                tint = colors.primary,
            )
        }
    }
}

/** The session dot: solid while live, a ring while paused. */
@Composable
private fun SessionDot(
    filled: Boolean,
    color: Color,
) {
    Box(
        modifier =
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .then(
                    if (filled) {
                        Modifier.background(color, CircleShape)
                    } else {
                        Modifier.border(1.5.dp, color, CircleShape)
                    },
                ),
    )
}

/** Ticks once a second while the line is composed, so the age keeps advancing. */
@Composable
private fun rememberSessionNow(): Long {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    return now
}

/**
 * The Pair card, opened inline from a pill tap on an unpaired dongle: the same
 * SW1 steps as Settings and the first-run overlay, the dongle's live pair
 * progress with its window, and the one button that starts the flow. It closes
 * itself once the dongle reports a live bond.
 */
@Composable
private fun PairDialog(
    link: LinkState,
    pairing: Boolean,
    onPair: () -> Unit,
    onCancelPairing: () -> Unit,
    onDismiss: () -> Unit,
) {
    val progress = pairingProgress(link)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pairing_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.pairing_blurb),
                    color = LocalBlustrokeColors.current.onSurfaceVariant,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                )
                PairingSteps(modifier = Modifier.padding(top = 10.dp))
                OldFirmwareWarning(link, Modifier.padding(top = 10.dp))
                if (progress != null) {
                    PairingProgressRow(
                        progress = progress,
                        link = link,
                        onCancel = onCancelPairing,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onPair, enabled = progress == null && !pairing) {
                Text(stringResource(R.string.pairing_pair_now))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

/**
 * The bar under the controls while a whole-session pass runs: determinate for
 * the windowed form, which knows its step count, and indeterminate for the
 * one global pass. The copy names the action, because a long session can
 * take minutes.
 */
@Composable
private fun ReDiarizeProgress(
    progress: Float?,
    modifier: Modifier = Modifier,
) {
    val colors = LocalBlustrokeColors.current
    Column(modifier = modifier) {
        Text(
            text = stringResource(R.string.rediarize_running),
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
        )
        if (progress == null) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                color = colors.primary,
            )
        } else {
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                color = colors.primary,
            )
        }
    }
}

/**
 * Picks the engine for an on-demand re-diarization among the installed
 * bundles. Each row starts the pass immediately; the dialog has no confirm
 * because the choice is the action.
 */
@Composable
private fun ReDiarizeDialog(
    bundles: List<DiarizationBundle>,
    onChoose: (DiarizationBundle) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rediarize_title)) },
        text = {
            Column {
                Text(
                    text =
                        stringResource(
                            if (bundles.isEmpty()) R.string.rediarize_none else R.string.rediarize_note,
                        ),
                    fontSize = 13.sp,
                )
                for (bundle in bundles) {
                    TextButton(
                        onClick = { onChoose(bundle) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(bundle.name)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

/**
 * The tap-through warning under the controls: the active model cannot
 * recognize some language the active device types. The glyph carries the
 * meaning with the colour, and the whole row opens Models to fix it.
 */
@Composable
private fun ModelMismatchWarning(
    model: String,
    missing: List<Language>,
    languageNames: LanguageCatalog,
    onOpenModels: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = stringResource(R.string.models_title)) { onOpenModels() }
                .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("⚠", color = colors.warning, fontSize = 12.sp, fontWeight = FontWeight.Black)
        Text(
            text = stringResource(R.string.models_device_mismatch, model, languageNames.label(missing)),
            color = colors.warning,
            fontSize = 12.sp,
            modifier = Modifier.weight(1f),
        )
    }
}

/** The Listen control's shape: a soft rectangle, not a pill. */
private val LISTEN_SHAPE = RoundedCornerShape(16.dp)

/** How strongly the Starting wash tints its button; low enough to keep the word crisp. */
private const val STARTING_WASH_ALPHA = 0.22f

/** How long one Starting wash sweep takes before it restarts. */
private const val STARTING_WASH_PERIOD_MS = 1100

/** The service samples the startup fill at this pace; the wash chases each step. */
private const val STARTING_FILL_STEP_MS = 250

/**
 * The Dictate header: the mark and the app's name, the stroke, and one quiet
 * line naming what the recognizer hears and where the words land.
 *
 * The device sits at the top right because it answers the only question the
 * screen cannot answer by itself — which computer is being typed into. The
 * model and its languages sit under the stroke, small, because they are a
 * choice made once, not a thing to read every session.
 */
@Composable
private fun DictateHeader(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    val state = controller.dictation
    val device = controller.devices.active
    val entry = controller.active
    val languages =
        entry
            ?.languages
            ?.languages
            .orEmpty()
            .joinToString(", ") { controller.languages.name(it) }
    val meta = listOfNotNull(languages.takeIf { it.isNotEmpty() }, entry?.name).joinToString(" · ")
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = BlustrokeMark,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(9.dp))
            Text(
                text = stringResource(R.string.app_name),
                style = BlustrokeType.title,
                color = colors.onSurface,
            )
            Spacer(Modifier.weight(1f))
            if (device != null) {
                Text(
                    text = device.name,
                    style = BlustrokeType.caption,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
        }
        VoiceStroke(
            active = state.phase == DictationBus.Phase.LISTENING,
            ink = colors.primary,
            resting = colors.outline,
            height = 76.dp,
        )
        Text(
            text = meta,
            style = BlustrokeType.micro,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
        )
    }
}

/**
 * The controls row: the dongle pill takes the room the icon buttons used to
 * hold, Listen keeps a fixed width whatever its verb, and copy, save, clear and
 * undo live in one overflow menu instead of three invisible gestures. The pill
 * connects on a tap and opens its metrics on a long press; Listen is gated by
 * the model, the pill never is. With diarization on, the menu carries its
 * export beside the plain transcript's, enabled once a word has a speaker, and
 * the on-demand re-diarization, enabled once there are words to relabel.
 */

@Composable
private fun ControlsRow(
    pill: ChipState,
    backlog: Float,
    verb: ListenVerb,
    modelReady: Boolean,
    starting: Float?,
    menu: TranscriptMenuModel,
    onPillTap: () -> Unit,
    onPillLong: () -> Unit,
    onListen: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LinkLine(pill, backlog, onPillTap, onPillLong, Modifier.weight(1f))
            TranscriptMenu(menu)
        }
        ListenButton(
            verb = verb,
            enabled = listenEnabled(modelReady),
            starting = starting,
            onClick = onListen,
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        )
    }
}

/**
 * Everything the transcript menu needs: what it can act on, and what each item
 * does. One object instead of fourteen parameters, so the controls row can hand
 * the menu through without restating its whole surface.
 */
private class TranscriptMenuModel(
    val transcriptNotEmpty: Boolean,
    val diarization: Boolean,
    val diarizationLabels: Boolean,
    val reDiarizable: Boolean,
    val undoTappable: Boolean,
    val undoLabel: Int,
    val unloadable: Boolean,
    val onUndo: () -> Unit,
    val onCopy: () -> Unit,
    val onSave: () -> Unit,
    val onCopyDiarization: () -> Unit,
    val onSaveDiarization: () -> Unit,
    val onReDiarize: () -> Unit,
    val onUnload: () -> Unit,
)

/**
 * The transcript's actions behind one overflow: copy, save, the diarization
 * exports, Delete last phrase and Unload. Each item is disabled rather than
 * hidden when it cannot act, so the menu's shape does not change under the
 * user's thumb.
 */
@Composable
private fun TranscriptMenu(menu: TranscriptMenuModel) {
    val colors = LocalBlustrokeColors.current
    OverflowMenu(tint = colors.onSurfaceVariant) { dismiss ->
        DropdownMenuItem(
            text = { Text(stringResource(R.string.copy_transcript)) },
            enabled = menu.transcriptNotEmpty,
            onClick = {
                dismiss()
                menu.onCopy()
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.save_transcript)) },
            enabled = menu.transcriptNotEmpty,
            onClick = {
                dismiss()
                menu.onSave()
            },
        )
        if (menu.diarization) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.copy_diarization)) },
                enabled = menu.diarizationLabels,
                onClick = {
                    dismiss()
                    menu.onCopyDiarization()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.save_diarization)) },
                enabled = menu.diarizationLabels,
                onClick = {
                    dismiss()
                    menu.onSaveDiarization()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.rediarize)) },
                enabled = menu.reDiarizable,
                onClick = {
                    dismiss()
                    menu.onReDiarize()
                },
            )
        }
        DropdownMenuItem(
            text = { Text(stringResource(menu.undoLabel)) },
            enabled = menu.undoTappable,
            onClick = {
                dismiss()
                menu.onUndo()
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.unload_model)) },
            enabled = menu.unloadable,
            onClick = {
                dismiss()
                menu.onUnload()
            },
        )
    }
}

/**
 * The Listen control. While the recognizer loads, its verb wears a wash that
 * fills the button like a progress bar, driven by the process's measured RAM
 * climb against the catalog's peak. When no estimate is available the wash
 * sweeps instead; either way it says "working" and never claims a completion
 * the phase flip has not announced. The wash is the label's own colour, so it
 * tints the container but leaves the word untouched.
 */
@Composable
private fun ListenButton(
    verb: ListenVerb,
    enabled: Boolean,
    starting: Float?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalBlustrokeColors.current
    Box(modifier = modifier) {
        Button(
            onClick = onClick,
            enabled = enabled,
            shape = LISTEN_SHAPE,
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary,
                    disabledContainerColor = colors.surfaceContainerHigh,
                    disabledContentColor = colors.onSurfaceVariant,
                ),
            contentPadding = PaddingValues(vertical = 17.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = stringResource(listenLabel(verb)),
                style = BlustrokeType.label,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
        if (startingProgressVisible(verb)) {
            StartingWash(
                modifier = Modifier.matchParentSize(),
                color = colors.onPrimary,
                fraction = startingFill(verb, starting),
            )
        }
    }
}

/**
 * The Starting wash: the measured fill, or an indeterminate sweep when there
 * is no estimate. Clipped to the button's own shape and drawn over the label
 * in the label's colour, so the word stays crisp while the container charges.
 */
@Composable
private fun StartingWash(
    modifier: Modifier = Modifier,
    color: Color,
    fraction: Float?,
) {
    // The service samples the fill four times a second; chasing each step keeps
    // the wash moving instead of stepping.
    val fill =
        if (fraction != null) {
            animateFloatAsState(
                targetValue = fraction,
                animationSpec = tween(durationMillis = STARTING_FILL_STEP_MS, easing = LinearEasing),
                label = "listen-starting-fill",
            ).value
        } else {
            rememberStartingSweep()
        }
    Box(
        modifier =
            modifier
                .clip(LISTEN_SHAPE)
                .drawBehind {
                    drawRect(
                        color = color.copy(alpha = STARTING_WASH_ALPHA),
                        size = Size(size.width * fill, size.height),
                    )
                },
    )
}

/** The fallback for a missing estimate: one sweep per period, repeatedly. */
@Composable
private fun rememberStartingSweep(): Float {
    val transition = rememberInfiniteTransition(label = "listen-starting")
    val sweep by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(durationMillis = STARTING_WASH_PERIOD_MS, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
        label = "listen-starting-fill",
    )
    return sweep
}

/** Copies the transcript and confirms only where the platform does not. */
private fun copyTranscript(
    context: android.content.Context,
    clipboard: androidx.compose.ui.platform.ClipboardManager,
    controller: DictationController,
) {
    val text = controller.dictation.text
    if (text.isEmpty()) {
        return
    }
    clipboard.setText(AnnotatedString(text))
    controller.appendLog("transcript copied to clipboard")
    if (copyNeedsToast(Build.VERSION.SDK_INT)) {
        Toast.makeText(context, R.string.transcript_copied, Toast.LENGTH_SHORT).show()
    }
}

/**
 * Writes the transcript to the document the user picked. The picker granted a
 * write-only URI, so no storage permission is involved; either outcome is
 * logged and toasted, since the picker's own UI says nothing about the write.
 */
private fun saveTranscript(
    context: android.content.Context,
    uri: Uri,
    controller: DictationController,
) {
    val text = controller.dictation.text
    val saved =
        runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use {
                it.write(text.toByteArray(Charsets.UTF_8))
            } ?: error("no output stream for $uri")
        }.isSuccess
    controller.appendLog(if (saved) "transcript saved" else "transcript save failed")
    Toast
        .makeText(
            context,
            if (saved) R.string.transcript_saved else R.string.transcript_save_failed,
            Toast.LENGTH_SHORT,
        ).show()
}

/** Copies the diarized transcript in the chosen format; confirms where the platform does not. */
private fun copyDiarization(
    context: android.content.Context,
    clipboard: androidx.compose.ui.platform.ClipboardManager,
    controller: DictationController,
) {
    val state = controller.dictation
    val turns = DiarizationExport.turns(state.words, state.text)
    if (turns.isEmpty()) {
        return
    }
    clipboard.setText(AnnotatedString(DiarizationExport.serialize(controller.diarizationFormat, turns)))
    controller.appendLog("diarization copied to clipboard")
    if (copyNeedsToast(Build.VERSION.SDK_INT)) {
        Toast.makeText(context, R.string.diarization_copied, Toast.LENGTH_SHORT).show()
    }
}

/**
 * Writes the diarized transcript in the chosen format to the document the user
 * picked, exactly like [saveTranscript]; the picker granted a write-only URI,
 * so no storage permission is involved.
 */
private fun saveDiarization(
    context: android.content.Context,
    uri: Uri,
    controller: DictationController,
) {
    val state = controller.dictation
    val turns = DiarizationExport.turns(state.words, state.text)
    val body = DiarizationExport.serialize(controller.diarizationFormat, turns)
    val saved =
        runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use {
                it.write(body.toByteArray(Charsets.UTF_8))
            } ?: error("no output stream for $uri")
        }.isSuccess
    controller.appendLog(if (saved) "diarization saved" else "diarization save failed")
    Toast
        .makeText(
            context,
            if (saved) R.string.diarization_saved else R.string.diarization_save_failed,
            Toast.LENGTH_SHORT,
        ).show()
}

/**
 * The dongle pill: a pressable link noun with a dot that pulses while a scan
 * runs. A tap connects, disconnects or opens the Pair card; a long press opens
 * the metrics sheet. It is independent of the mic, so it never reads the
 * session phase.
 */
@Composable
private fun LinkLine(
    state: ChipState,
    backlog: Float,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalBlustrokeColors.current
    val color = toneColor(state.tone, colors)
    Row(
        modifier =
            modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StatusDot(state, color)
        Text(
            text = stringResource(chipLabel(state.noun)),
            style = BlustrokeType.caption,
            color = colors.onSurface,
            maxLines = 1,
        )
        if (backlog > 0f) {
            Text(
                text = stringResource(R.string.metric_backlog_value, backlog),
                style = BlustrokeType.micro,
                color = colors.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/** The pill's dot: a shape and a glyph, plus a pulse ring while a scan runs. */
@Composable
private fun StatusDot(
    state: ChipState,
    color: Color,
) {
    val colors = LocalBlustrokeColors.current
    Box(modifier = Modifier.size(18.dp), contentAlignment = Alignment.Center) {
        if (state.pulses) {
            PulseRing(color)
        }
        when (state.shape) {
            ChipShape.ROUND -> {
                Box(
                    Modifier.size(12.dp).background(color, CircleShape),
                )
            }

            ChipShape.SQUARE -> {
                Box(
                    Modifier.size(12.dp).background(color, RoundedCornerShape(3.dp)),
                )
            }

            ChipShape.TRIANGLE -> {
                Canvas(Modifier.size(12.dp)) {
                    val path =
                        Path().apply {
                            moveTo(size.width / 2f, 0f)
                            lineTo(size.width, size.height)
                            lineTo(0f, size.height)
                            close()
                        }
                    drawPath(path, color)
                }
            }
        }
        Text(
            text = state.glyph.symbol,
            color = colors.surface,
            fontSize = 8.sp,
            fontWeight = FontWeight.Black,
            // The dot box centres the glyph's line box, not its ink; Android's
            // font padding reserves descent space that drops a small glyph like
            // the check below the circle. Drop it so the ink sits on centre.
            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
            modifier = Modifier.offset(y = if (state.shape == ChipShape.TRIANGLE) 2.dp else 0.dp),
        )
    }
}

/** A single expanding ring, drawn while a scan runs. */
@Composable
private fun PulseRing(color: Color) {
    val transition = rememberInfiniteTransition(label = "chip-pulse")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(durationMillis = 2000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
        label = "chip-pulse-progress",
    )
    Box(
        modifier =
            Modifier
                .size(18.dp)
                .graphicsLayer {
                    val scale = 0.7f + progress * 0.8f
                    scaleX = scale
                    scaleY = scale
                    alpha = (1f - progress) * 0.8f
                }.border(2.dp, color, CircleShape),
    )
}

/**
 * The full-height transcript. It follows the bottom only while the user is
 * already within [FOLLOW_BUFFER_PX] of it; scrolling up stops the follow and
 * shows the jump pill, which reports the words added since unless none were.
 * A Clear resets the follow and the count through [onTranscriptText], so the
 * pill cannot linger over an empty transcript. Recognized words and sends are
 * interleaved for display only: each send is a badge at its clock position,
 * while the stored text and the diarization export stay word-only. With a
 * speaker palette each labelled word takes its speaker's colour.
 */
@Composable
private fun Transcript(
    text: String,
    words: List<RecognizedWord>,
    sends: List<SendEvent>,
    palette: List<Color>,
    modifier: Modifier = Modifier,
) {
    val colors = LocalBlustrokeColors.current
    val scroll = rememberScrollState()
    val bufferPx = with(LocalDensity.current) { FOLLOW_BUFFER_PX.dp.roundToPx() }
    val scope = rememberCoroutineScope()
    var follow by rememberSaveable { mutableStateOf(TranscriptFollow()) }
    val display = remember(text, words, sends) { interleaveTranscript(text, words, sends) }
    val annotated =
        remember(display, palette, colors) {
            annotatedTranscript(display, palette) { outcome -> badgeColors(outcome, colors) }
        }

    LaunchedEffect(scroll, bufferPx) {
        snapshotFlow { scroll.maxValue - scroll.value }
            .distinctUntilChanged()
            .collect { distance -> follow = onTranscriptScroll(follow, distance, bufferPx) }
    }

    LaunchedEffect(display.text, scroll.maxValue) {
        val next = onTranscriptText(follow, display.text)
        follow = next
        if (next.following) {
            scroll.scrollTo(scroll.maxValue)
        }
    }

    Box(modifier = modifier) {
        Text(
            text = annotated,
            style = BlustrokeType.page,
            color = colors.onSurface,
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(horizontal = 24.dp, vertical = 12.dp),
        )
        if (display.text.isEmpty()) {
            EmptyPage(Modifier.fillMaxSize())
        }
        if (jumpPillVisible(follow)) {
            JumpPill(
                count = follow.unseen,
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 12.dp),
            ) {
                scope.launch { scroll.animateScrollTo(scroll.maxValue) }
            }
        }
    }
}

/**
 * The empty page: what the screen says before the first word.
 *
 * It teaches the mechanism in two lines — speak, and the words land on the
 * computer — because the one thing a new user cannot see is the wire between
 * the phone and the machine. It is set in the page's own serif so the empty
 * state and the transcript are the same object, not a placeholder and a
 * result.
 */
@Composable
private fun EmptyPage(modifier: Modifier = Modifier) {
    val colors = LocalBlustrokeColors.current
    Column(
        modifier = modifier.padding(horizontal = 24.dp).padding(top = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.dictate_empty_title),
            style = BlustrokeType.pageInvite,
            color = colors.onSurface,
        )
        Text(
            text = stringResource(R.string.dictate_empty_body),
            style = BlustrokeType.body,
            color = colors.onSurfaceVariant,
        )
    }
}

/**
 * The send badge's fill and glyph tint: sent is calm, no-link is a soft stain,
 * failed is the alarm.
 *
 * No-link used to take the warning ochre, which put a brown block in the middle
 * of a blue page — the one place a second hue appeared, and the loudest thing
 * in the transcript. The alarm hue now carries both misses, at two intensities,
 * so the page stays one world.
 */
private fun badgeColors(
    outcome: SendOutcome,
    colors: BlustrokeColors,
): SendBadge =
    when (outcome) {
        SendOutcome.SENT -> SendBadge(colors.secondaryContainer, colors.onSecondaryContainer)
        SendOutcome.FAILED -> SendBadge(colors.error, colors.onError)
        SendOutcome.NO_LINK -> SendBadge(colors.errorContainer, colors.error)
    }

/**
 * The pill that resumes the follow and, when words arrived while reading,
 * reports how many were unseen. A zero count shows the label alone.
 */
@Composable
private fun JumpPill(
    count: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    Row(
        modifier =
            modifier
                .clip(RoundedCornerShape(999.dp))
                .background(colors.primary)
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(stringResource(R.string.jump_to_latest), color = colors.onPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        if (count > 0) {
            Text(
                stringResource(R.string.jump_to_latest_count, count),
                color = colors.onPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** The verbose status sheet, capped at half the screen and scrollable inside. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatusSheet(
    controller: DictationController,
    onDismiss: () -> Unit,
    onReconnect: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    val state = controller.dictation
    val link = state.link
    val metrics = state.metrics
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
        containerColor = colors.surfaceContainer,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxHeight(0.5f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
        ) {
            Text(
                text = stringResource(R.string.status_title),
                color = colors.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            MetricRow(stringResource(R.string.status_link), stringResource(linkWord(link)))
            MetricRow(stringResource(R.string.status_bond), stringResource(bondWord(link)))
            MetricRow(stringResource(R.string.status_engine), DictationController.ENGINE)
            MetricRow(
                stringResource(R.string.status_model),
                controller.active?.name ?: stringResource(R.string.common_none),
            )
            MetricRow(stringResource(R.string.status_firmware), firmwareWord(link).text())
            MetricRow(
                stringResource(R.string.status_rtf),
                if (metrics.rtf > 0) stringResource(R.string.metric_rtf_value, metrics.rtf) else "—",
            )
            MetricRow(
                stringResource(R.string.status_peak_rss),
                if (metrics.peakRssMb > 0) stringResource(R.string.metric_rss_value, metrics.peakRssMb) else "—",
            )
            MetricRow(
                stringResource(R.string.status_partial_latency),
                if (metrics.partialLatencyMs > 0) {
                    stringResource(R.string.metric_latency_value, metrics.partialLatencyMs)
                } else {
                    "—"
                },
            )
            MetricRow(
                stringResource(R.string.status_backlog),
                if (state.backlogSeconds > 0f) {
                    stringResource(R.string.metric_backlog_value, state.backlogSeconds)
                } else {
                    "—"
                },
            )
            Button(
                onClick = onReconnect,
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            ) {
                Text(stringResource(R.string.action_reconnect))
            }
        }
    }
}

/** One label/value line in the sheet. */
@Composable
private fun MetricRow(
    label: String,
    value: String,
) {
    val colors = LocalBlustrokeColors.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = colors.onSurfaceVariant, fontSize = 14.sp)
        Text(value, color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** The missing-model message and its download/retry action. */
@Composable
private fun ModelGate(
    controller: DictationController,
    modifier: Modifier = Modifier,
) {
    val colors = LocalBlustrokeColors.current
    when {
        controller.downloadingId != null -> {
            Text(
                controller.downloadMessage,
                style = BlustrokeType.caption,
                color = colors.info,
                modifier = modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        controller.modelPhase == ModelPhase.CHECKING -> {
            Text(
                stringResource(R.string.model_checking),
                style = BlustrokeType.caption,
                color = colors.onSurfaceVariant,
                modifier = modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        controller.modelPhase == ModelPhase.READY -> {
            Unit
        }

        else -> {
            val entry = controller.active
            Column(
                modifier =
                    modifier
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.surfaceContainerLow)
                        .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.model_missing, entry?.name ?: "?"),
                    style = BlustrokeType.rowTitle,
                    color = colors.onSurface,
                )
                Text(
                    text = stringResource(R.string.model_missing_hint),
                    style = BlustrokeType.caption,
                    color = colors.onSurfaceVariant,
                )
                if (controller.activeError.isNotEmpty()) {
                    Text(controller.activeError, style = BlustrokeType.caption, color = colors.error)
                }
                Button(
                    onClick = { entry?.let { controller.startDownload(it) } },
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    Text(
                        stringResource(
                            if (controller.modelPhase == ModelPhase.ERROR) {
                                R.string.model_retry
                            } else {
                                R.string.model_download
                            },
                        ),
                    )
                }
            }
        }
    }
}

/** The old-firmware line, kept from the earlier screen. */
@Composable
private fun FirmwareWarning(link: LinkState) {
    val colors = LocalBlustrokeColors.current
    if (link is LinkState.Linked && !chordSupported(link.protocolVersion)) {
        StatusBadge(
            glyph = "!",
            text = stringResource(R.string.step_firmware_old),
            color = colors.warning,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
}

/** Maps the chip tone to the active palette's semantic colour. */
private fun toneColor(
    tone: ChipTone,
    colors: com.blustroke.app.ui.BlustrokeColors,
): Color =
    when (tone) {
        ChipTone.SUCCESS -> colors.success
        ChipTone.INFO -> colors.info
        ChipTone.OUTLINE -> colors.outline
        ChipTone.ERROR -> colors.error
        ChipTone.WARNING -> colors.warning
    }
