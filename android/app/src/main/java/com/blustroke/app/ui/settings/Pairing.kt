package com.blustroke.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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

/**
 * The SW1 hold steps, shared by the Settings pairing row and the first-run
 * overlay so the two cannot drift.
 */
val PAIRING_STEPS: List<String> =
    listOf(
        "Plug the dongle into the PC and run `just flash`.",
        "Put the dongle near the phone and power it.",
        "Hold the dongle's button (SW1) until it pairs.",
        "The phone scans for the blustroke service UUID and bonds.",
        "Once linked, your dictation keys reach the host.",
    )

/** The numbered steps, rendered identically in the row and the overlay. */
@Composable
fun PairingSteps(modifier: Modifier = Modifier) {
    val colors = LocalBlustrokeColors.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((index, step) in PAIRING_STEPS.withIndex()) {
            Text(
                text = "${index + 1}. $step",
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
            text = "Pair your dongle",
            color = colors.onSurface,
            fontSize = 26.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "blustroke turns a tiny USB dongle into a wireless keycap bridge for your phone.",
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
            Text("Pair now")
        }
        TextButton(
            onClick = onSkip,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 4.dp),
        ) {
            Text("Skip for now", color = colors.onSurfaceVariant)
        }
    }
}
