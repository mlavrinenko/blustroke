package com.blustroke.app.ui.models

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.Device
import com.blustroke.app.DeviceFit
import com.blustroke.app.DeviceMatch
import com.blustroke.app.Language
import com.blustroke.app.LanguageCatalog
import com.blustroke.app.LayoutCatalog
import com.blustroke.app.ModelEntry
import com.blustroke.app.R
import com.blustroke.app.deviceSummary
import com.blustroke.app.ui.InfoHint
import com.blustroke.app.ui.LocalBlustrokeColors

/**
 * Activating a model asks which device it runs for: full fits first, the rest
 * dimmed with the languages they miss, and a New device row that opens the
 * editor prefilled. Choosing a dimmed device asks again, so a partial model is
 * never used silently.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicePickerSheet(
    entry: ModelEntry,
    matches: List<DeviceMatch>,
    languages: LanguageCatalog,
    layouts: LayoutCatalog,
    onPick: (Device) -> Unit,
    onNewDevice: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    var warn by remember { mutableStateOf<DeviceMatch?>(null) }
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
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.models_use_with, entry.name),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                InfoHint(
                    title = stringResource(R.string.models_use_with, entry.name),
                    body = stringResource(R.string.models_use_with_note),
                )
            }
            for (match in matches) {
                DevicePickRow(
                    match = match,
                    languages = languages,
                    layouts = layouts,
                    onClick = {
                        if (match.fit == DeviceFit.FULL) onPick(match.device) else warn = match
                    },
                )
            }
            TextButton(
                onClick = onNewDevice,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.models_device_new))
            }
        }
    }

    warn?.let { match ->
        UseAnywayDialog(
            entry = entry,
            missing = match.missing,
            languages = languages,
            onConfirm = {
                warn = null
                onPick(match.device)
            },
            onDismiss = { warn = null },
        )
    }
}

/**
 * Confirms activating [entry] on a device that does not recognize [missing].
 * The picker raises it from a dimmed row, and the model radio's long-press
 * raises it when the device it auto-picked is not a full fit.
 */
@Composable
fun UseAnywayDialog(
    entry: ModelEntry,
    missing: List<Language>,
    languages: LanguageCatalog,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.models_warn_title)) },
        text = {
            Text(
                stringResource(
                    R.string.models_warn_body,
                    entry.name,
                    missing.joinToString(", ") { languages.name(it) },
                ),
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.models_warn_confirm), color = colors.warning)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

/** One device row: name, its layout cycle, and what it misses this model. */
@Composable
private fun DevicePickRow(
    match: DeviceMatch,
    languages: LanguageCatalog,
    layouts: LayoutCatalog,
    onClick: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    val full = match.fit == DeviceFit.FULL
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .alpha(if (full) 1f else 0.6f)
                .clickable(
                    onClickLabel = stringResource(R.string.models_pick_device),
                    onClick = onClick,
                ).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(match.device.name, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(
                text = deviceSummary(match.device, layouts, languages),
                color = LocalBlustrokeColors.current.onSurfaceVariant,
                fontSize = 12.sp,
            )
        }
        Text(
            text =
                if (full) {
                    "✓"
                } else {
                    stringResource(R.string.models_device_missing, match.missing.joinToString(", ") { languages.name(it) })
                },
            color = if (full) colors.success else colors.warning,
            fontSize = 12.sp,
        )
    }
}
