package com.blustroke.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.DictationBus
import com.blustroke.app.DictationController
import com.blustroke.app.LinkState
import com.blustroke.app.ModelPhase
import com.blustroke.app.R
import com.blustroke.app.chordSupported
import com.blustroke.proto.ENTER
import com.blustroke.proto.Mods

/**
 * Dictate: the Listen toggle, the live transcript, the link/model status and
 * the chord path. Model readiness still gates Listen, an old dongle still
 * disables the chords, and the WAV probe stays reachable for measurements.
 */
@Composable
fun DictateScreen(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    val state = controller.dictation
    val link = state.link
    val chordsOk = (link as? LinkState.Linked)?.let { chordSupported(it.protocolVersion) } ?: true
    val listening = state.phase == DictationBus.Phase.LISTENING ||
        state.phase == DictationBus.Phase.STARTING

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            text = DictationController.ENGINE,
            color = colors.onSurfaceVariant,
            fontSize = 13.sp,
        )
        Text(
            text = controller.statusLine(),
            color = colors.onSurface,
            fontSize = 14.sp,
            modifier = Modifier.padding(top = 2.dp),
        )
        Spacer(Modifier.height(8.dp))

        if (link is LinkState.Linked && !chordSupported(link.protocolVersion)) {
            StatusBadge("!", stringResource(R.string.step_firmware_old), colors.warning)
            Spacer(Modifier.height(8.dp))
        }
        Text(
            text = controller.nextStep(),
            color = colors.onSurfaceVariant,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(12.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { controller.toggleListen() },
                enabled = controller.modelPhase == ModelPhase.READY,
            ) {
                Text(if (listening) "Stop listening" else "Listen")
            }
            OutlinedButton(
                onClick = { controller.sendChord("Enter", Mods.NONE, ENTER) },
                enabled = chordsOk,
            ) {
                Text("Send Enter")
            }
        }
        OutlinedButton(
            onClick = { controller.sendChord("Ctrl+Enter", Mods.CTRL, ENTER) },
            enabled = chordsOk,
            modifier = Modifier.padding(top = 8.dp),
        ) {
            Text("Ctrl+Enter (submit)")
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 16.dp),
        ) {
            Text(
                text = if (state.text.isEmpty()) "…" else state.text,
                color = colors.onSurface,
                fontSize = 24.sp,
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
            )
        }

        ModelGate(controller)

        TextButton(onClick = { controller.startWav() }) {
            Text("Run WAV probe")
        }
    }
}

/** The readiness, download and missing-model area, and its one action. */
@Composable
private fun ModelGate(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    when {
        controller.downloading != null -> {
            Text(
                controller.downloadMessage,
                color = colors.info,
                fontSize = 13.sp,
            )
        }

        controller.modelPhase == ModelPhase.CHECKING -> {
            Text(stringResource(R.string.model_checking), color = colors.onSurfaceVariant, fontSize = 13.sp)
        }

        controller.modelPhase == ModelPhase.READY -> Unit

        else -> {
            val entry = controller.active
            Text(
                text = stringResource(
                    R.string.model_missing,
                    entry?.name ?: "?",
                    controller.activeMissing.joinToString(),
                    controller.modelDir().absolutePath,
                ),
                color = colors.warning,
                fontSize = 13.sp,
            )
            if (controller.activeError.isNotEmpty()) {
                Text(controller.activeError, color = colors.error, fontSize = 13.sp)
            }
            Button(
                onClick = { entry?.let { controller.startDownload(it) } },
                modifier = Modifier.padding(top = 8.dp),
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
