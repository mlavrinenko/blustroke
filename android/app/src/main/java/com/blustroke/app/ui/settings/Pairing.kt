package com.blustroke.app.ui.settings

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.LinkState
import com.blustroke.app.R
import com.blustroke.app.chordSupported
import com.blustroke.app.ui.BlustrokeMark
import com.blustroke.app.ui.LocalBlustrokeColors
import com.blustroke.app.ui.StatusBadge
import com.blustroke.app.ui.dictate.PairingProgress
import com.blustroke.app.ui.dictate.pairingWindowRemainingMs
import kotlinx.coroutines.delay

/**
 * The SW1 hold steps, shared by the Settings pairing row and the first-run
 * overlay so the two cannot drift.
 */
val PAIRING_STEPS: List<Int> =
    listOf(
        R.string.pairing_step_plug,
        R.string.pairing_step_near,
        R.string.pairing_step_hold,
        R.string.pairing_step_scan,
        R.string.pairing_step_linked,
    )

/** The numbered steps, rendered identically in the row and the overlay. */
@Composable
fun PairingSteps(modifier: Modifier = Modifier) {
    val colors = LocalBlustrokeColors.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((index, step) in PAIRING_STEPS.withIndex()) {
            Text(
                text = "${index + 1}. ${stringResource(step)}",
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            )
        }
    }
}

/** The old-firmware warning, shown wherever the link reports version 0. */
@Composable
fun OldFirmwareWarning(
    link: LinkState,
    modifier: Modifier = Modifier,
) {
    val colors = LocalBlustrokeColors.current
    if (link is LinkState.Linked && !chordSupported(link.protocolVersion)) {
        StatusBadge(
            glyph = "!",
            text = stringResource(R.string.step_firmware_old),
            color = colors.warning,
            modifier = modifier,
        )
    }
}

/**
 * The first-run overlay: the same steps as the pairing row, shown once per
 * install. Pair now starts the scan; Skip for now just dismisses, and either
 * choice persists the flag so it never returns.
 */
@Composable
fun PairingOverlay(
    link: LinkState,
    onPair: () -> Unit,
    onSkip: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(colors.surface)
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
    ) {
        Icon(
            imageVector = BlustrokeMark,
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.padding(bottom = 16.dp).size(64.dp),
        )
        Text(
            text = stringResource(R.string.pairing_title),
            color = colors.onSurface,
            fontSize = 26.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = stringResource(R.string.pairing_blurb),
            color = colors.onSurfaceVariant,
            fontSize = 15.sp,
            lineHeight = 21.sp,
            modifier = Modifier.padding(top = 6.dp, bottom = 18.dp),
        )
        PairingSteps()
        OldFirmwareWarning(link, Modifier.padding(top = 14.dp))
        Spacer(Modifier.height(28.dp))
        Button(
            onClick = onPair,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text(stringResource(R.string.pairing_pair_now))
        }
        TextButton(
            onClick = onSkip,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 4.dp),
        ) {
            Text(stringResource(R.string.pairing_skip), color = colors.onSurfaceVariant)
        }
    }
}

/**
 * The Pair flow's live progress: a spinner, one imperative instruction, and —
 * while the dongle's window is open — the window countdown. Cancel drops the
 * dongle's arm instead of leaving the user to sit out the clock.
 */
@Composable
fun PairingProgressRow(
    progress: PairingProgress,
    link: LinkState,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalBlustrokeColors.current
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = colors.primary,
            )
            Text(
                text = stringResource(progress.title),
                color = colors.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Text(
            text = stringResource(progress.instruction),
            color = colors.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            modifier = Modifier.padding(top = 6.dp),
        )
        val window = progress.windowMs
        if (window != null) {
            var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
            LaunchedEffect(link) {
                while (true) {
                    now = SystemClock.elapsedRealtime()
                    delay(250L)
                }
            }
            val remaining = pairingWindowRemainingMs(link, now) ?: 0L
            val seconds = ((remaining + 999L) / 1000L).toInt()
            Text(
                text = stringResource(R.string.pairing_window_left, seconds),
                color = colors.onSurfaceVariant,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
            LinearProgressIndicator(
                progress = { remaining.toFloat() / window.toFloat() },
                color = colors.primary,
                trackColor = colors.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
        }
        TextButton(
            onClick = onCancel,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text(stringResource(R.string.action_cancel), color = colors.onSurfaceVariant)
        }
    }
}
