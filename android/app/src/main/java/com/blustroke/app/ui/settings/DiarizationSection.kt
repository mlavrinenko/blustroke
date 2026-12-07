package com.blustroke.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.DiarizationBundle
import com.blustroke.app.DiarizationFormat
import com.blustroke.app.DictationController
import com.blustroke.app.DownloadState
import com.blustroke.app.MAX_SPEAKERS
import com.blustroke.app.MIN_SPEAKERS
import com.blustroke.app.NativeSeparator
import com.blustroke.app.R
import com.blustroke.app.diarizationFits
import com.blustroke.app.estimatedDiarizationRssMb
import com.blustroke.app.ui.ColorContrast
import com.blustroke.app.ui.GroupCard
import com.blustroke.app.ui.LocalBlustrokeColors
import com.blustroke.app.ui.SpeakerPalette
import com.blustroke.app.ui.models.progressPercent
import com.blustroke.app.ui.parseHexColor
import com.blustroke.app.ui.toHexString

/**
 * Settings -> Diarization: the opt-in switch with its RAM refusal, the engine
 * list, the speaker cap, the live-colour layer, the optional overlapped-speech
 * separator, the eight theme-checked colours and the export format.
 *
 * The switch is the only gate: off is the default, and a device whose
 * available memory cannot carry the estimated stack is told why instead of
 * being enabled. Turning it on offers the chosen engine's download
 * immediately; the models live beside the recognizers and are verified by
 * hash like every other payload.
 */
@Composable
fun DiarizationSection(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    val context = LocalContext.current
    val bundle = controller.diarizationBundle
    val installed = bundle != null && controller.installed[bundle.id] == true
    val estimate = estimatedDiarizationRssMb(controller.active, bundle)
    val available = controller.availableMemoryMb()
    val unfit = bundle != null && !diarizationFits(estimate, available)
    var refusal by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf<String?>(null) }
    val refusalText =
        refusal
            ?: if (unfit && !controller.diarizationEnabled) {
                context.getString(R.string.diarization_ram_refusal, estimate, available)
            } else {
                null
            }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.diarization_note),
            color = colors.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        )
        GroupCard {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.diarization_enable),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = controller.diarizationEnabled,
                        onCheckedChange = { want ->
                            if (!want) {
                                refusal = null
                                controller.chooseDiarization(false)
                            } else if (bundle == null) {
                                refusal = context.getString(R.string.diarization_catalog_error)
                            } else {
                                val fresh = controller.availableMemoryMb()
                                val need = estimatedDiarizationRssMb(controller.active, bundle)
                                if (diarizationFits(need, fresh)) {
                                    refusal = null
                                    controller.chooseDiarization(true)
                                    if (!installed) controller.startDiarizationDownload(bundle)
                                } else {
                                    refusal = context.getString(R.string.diarization_ram_refusal, need, fresh)
                                }
                            }
                        },
                    )
                }
                refusalText?.let {
                    Text(it, color = colors.error, fontSize = 12.sp, lineHeight = 17.sp)
                }
            }
        }
        if (controller.diarizationBundles.isEmpty()) {
            GroupCard {
                Text(
                    stringResource(R.string.diarization_catalog_error),
                    color = colors.error,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(14.dp),
                )
            }
        } else {
            GroupCard {
                Column(modifier = Modifier.padding(14.dp)) {
                    EngineList(controller) { confirmDelete = it }
                }
            }
            GroupCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SpeakerCapRow(controller)
                    LiveRow(controller)
                    SeparateRow(controller)
                }
            }
            GroupCard {
                Column(modifier = Modifier.padding(14.dp)) {
                    SpeakerColors(controller)
                }
            }
            GroupCard {
                Column(modifier = Modifier.padding(14.dp)) {
                    FormatPicker(controller)
                }
            }
        }
    }

    confirmDelete?.let { id ->
        val target = controller.diarizationBundles.firstOrNull { it.id == id }
        if (target != null) {
            AlertDialog(
                onDismissRequest = { confirmDelete = null },
                title = { Text(stringResource(R.string.diarization_delete)) },
                text = { Text(stringResource(R.string.diarization_delete_message)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirmDelete = null
                            controller.deleteDiarization(target)
                        },
                    ) {
                        Text(stringResource(R.string.diarization_delete), color = colors.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDelete = null }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                },
            )
        }
    }
}

/** The engine list: one radio row per bundle, with its install control. */
@Composable
private fun EngineList(
    controller: DictationController,
    onDelete: (String) -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    Text(
        stringResource(R.string.diarization_engines),
        fontSize = 14.sp,
        modifier = Modifier.padding(top = 6.dp),
    )
    for (bundle in controller.diarizationBundles) {
        BundleRow(
            controller = controller,
            bundle = bundle,
            selected = controller.diarizationBundle?.id == bundle.id,
            onDelete = onDelete,
        )
    }
    Text(
        stringResource(R.string.diarization_engines_note),
        color = colors.onSurfaceVariant,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    )
}

/**
 * One engine: the radio that chooses it, its name, cost and coverage, and the
 * download, progress, installed or delete control for its files.
 */
@Composable
private fun BundleRow(
    controller: DictationController,
    bundle: DiarizationBundle,
    selected: Boolean,
    onDelete: (String) -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    val installed = controller.installed[bundle.id] == true
    val download = controller.downloadState?.takeIf { it.entryId == bundle.id }
    val error = controller.downloadFailure?.takeIf { it.entryId == bundle.id }?.message

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    ) {
        RadioButton(
            selected = selected,
            onClick = { controller.chooseDiarizationBundle(bundle.id) },
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(bundle.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            // Cost and coverage on one line: the languages used to take a line
            // of their own, which made every row three lines tall and left the
            // radio floating against the middle of the block.
            Text(
                text =
                    buildString {
                        append(stringResource(R.string.diarization_meta, bundle.sizeMb, bundle.memoryMb))
                        if (bundle.languages.isNotEmpty()) {
                            append(" · ")
                            append(bundle.languages.joinToString(", "))
                        }
                    },
                color = colors.onSurfaceVariant,
                fontSize = 12.sp,
            )
            error?.let {
                Text(
                    text = stringResource(R.string.model_download_failed, it),
                    color = colors.error,
                    fontSize = 12.sp,
                )
            }
        }
        when {
            download != null -> {
                DownloadProgressLabel(download)
            }

            installed -> {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = stringResource(R.string.diarization_installed),
                        color = colors.success,
                        fontSize = 12.sp,
                    )
                    IconButton(onClick = { onDelete(bundle.id) }) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.diarization_delete),
                            tint = colors.error,
                        )
                    }
                }
            }

            else -> {
                TextButton(
                    onClick = { controller.startDiarizationDownload(bundle) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        stringResource(
                            if (error == null) R.string.model_download_short else R.string.model_retry,
                        ),
                    )
                }
            }
        }
    }
}

/**
 * The label a row shows while a download runs: the verifying state, else its
 * percent. The engine rows and the separator row share it.
 */
@Composable
private fun DownloadProgressLabel(download: DownloadState) {
    val colors = LocalBlustrokeColors.current
    Text(
        text =
            if (download.verifying) {
                stringResource(R.string.model_state_verifying)
            } else {
                progressPercent(download.done, download.total)
                    ?.let { stringResource(R.string.model_percent, it) }
                    ?: "…"
            },
        color = colors.info,
        fontSize = 12.sp,
    )
}

/** The 2..8 speaker cap stepper; the engine never names more than the cap. */
@Composable
private fun SpeakerCapRow(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    val cap = controller.diarizationCap

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.diarization_speakers), fontSize = 14.sp, modifier = Modifier.weight(1f))
        TextButton(
            onClick = { controller.chooseDiarizationCap(cap - 1) },
            enabled = cap > MIN_SPEAKERS,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text("−", fontSize = 20.sp, color = if (cap > MIN_SPEAKERS) colors.onSurface else colors.outline)
        }
        Text("$cap", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        TextButton(
            onClick = { controller.chooseDiarizationCap(cap + 1) },
            enabled = cap < MAX_SPEAKERS,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text("+", fontSize = 20.sp, color = if (cap < MAX_SPEAKERS) colors.onSurface else colors.outline)
        }
    }
}

/**
 * The live provisional layer: words in the in-progress segment get a speaker
 * within a couple of seconds. Off restores colours one segment late.
 */
@Composable
private fun LiveRow(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.diarization_live), fontSize = 14.sp)
            Text(
                stringResource(R.string.diarization_live_note),
                color = colors.onSurfaceVariant,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
        }
        Switch(
            checked = controller.diarizationLive,
            onCheckedChange = { controller.chooseDiarizationLive(it) },
        )
    }
}

/**
 * The overlapped-speech separator: an offline SepFormer pass on a short patch
 * around each overlap, off by default. Turning the switch on downloads the
 * model; the note names the download, the memory and the latency, so the cost
 * is visible before it is paid.
 */
@Composable
private fun SeparateRow(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    val entry = controller.separatorEntry
    val installed = entry != null && controller.installed[entry.id] == true
    val download = controller.downloadState?.takeIf { it.entryId == entry?.id }
    val error = controller.downloadFailure?.takeIf { it.entryId == entry?.id }?.message
    val available = NativeSeparator.available && entry != null

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.diarization_separate), fontSize = 14.sp)
            Text(
                text =
                    if (entry == null || !NativeSeparator.available) {
                        stringResource(R.string.diarization_separate_unavailable)
                    } else {
                        stringResource(R.string.diarization_separate_note, entry.sizeMb, entry.memoryMb)
                    },
                color = colors.onSurfaceVariant,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
            error?.let {
                Text(
                    text = stringResource(R.string.model_download_failed, it),
                    color = colors.error,
                    fontSize = 12.sp,
                )
            }
        }
        when {
            !available -> {
                Unit
            }

            download != null -> {
                DownloadProgressLabel(download)
            }

            controller.diarizationSeparate && !installed -> {
                TextButton(
                    onClick = { controller.startSeparatorDownload() },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(if (error == null) R.string.model_download_short else R.string.model_retry))
                }
            }

            else -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = controller.diarizationSeparate,
                        onCheckedChange = { want ->
                            controller.chooseDiarizationSeparate(want)
                            if (want && !installed) controller.startSeparatorDownload()
                        },
                    )
                    if (installed) {
                        IconButton(onClick = { controller.deleteSeparator() }) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.diarization_delete),
                                tint = colors.error,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The eight colour rows and the reset. */
@Composable
private fun SpeakerColors(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    val palette = SpeakerPalette.resolve(colors, controller.diarizationColors)

    Text(
        stringResource(R.string.diarization_colors_note),
        color = colors.onSurfaceVariant,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        modifier = Modifier.padding(top = 6.dp),
    )
    for (slot in 0 until MAX_SPEAKERS) {
        SpeakerColorRow(controller, slot, palette[slot])
    }
    TextButton(
        onClick = {
            for (slot in 0 until MAX_SPEAKERS) {
                controller.chooseDiarizationColor(slot, null)
            }
        },
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Text(stringResource(R.string.diarization_colors_reset))
    }
}

/**
 * One speaker colour: swatch, slot, live ratio against the transcript
 * background and the `#RRGGBB` field. A value below 4.5:1 is refused and the
 * stored colour kept, exactly like the appearance editor.
 */
@Composable
private fun SpeakerColorRow(
    controller: DictationController,
    slot: Int,
    color: Color,
) {
    val colors = LocalBlustrokeColors.current
    val background = SpeakerPalette.background(colors)
    val storedHex = controller.diarizationColors[slot]
    var text by remember(slot, storedHex, background) { mutableStateOf(storedHex ?: color.toHexString()) }
    var blockedAt by remember(slot) { mutableStateOf<Double?>(null) }
    val ratio = ColorContrast.contrastRatio(color, background)

    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(24.dp)
                        .background(color, RoundedCornerShape(6.dp))
                        .border(1.dp, colors.outline, RoundedCornerShape(6.dp)),
            )
            Text(
                text = stringResource(R.string.diarization_speaker, slot + 1),
                fontSize = 14.sp,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(R.string.appearance_ratio, ratio),
                color = colors.onSurfaceVariant,
                fontSize = 12.sp,
            )
        }
        OutlinedTextField(
            value = text,
            onValueChange = { raw ->
                val candidate = parseHexColor(raw)
                val tooLow =
                    candidate != null &&
                        !ColorContrast.passesText(ColorContrast.contrastRatio(candidate, background))
                if (tooLow) {
                    blockedAt = ColorContrast.contrastRatio(candidate!!, background)
                } else {
                    blockedAt = null
                    text = raw
                    candidate?.let { controller.chooseDiarizationColor(slot, it.toHexString()) }
                }
            },
            singleLine = true,
            isError = blockedAt != null,
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )
        blockedAt?.let { blocked ->
            Text(
                text = stringResource(R.string.appearance_blocked, blocked),
                color = colors.error,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** The export format chips; the export registry grows behind the tokens. */
@Composable
private fun FormatPicker(controller: DictationController) {
    Text(
        stringResource(R.string.diarization_format),
        fontSize = 14.sp,
        modifier = Modifier.padding(top = 6.dp),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (format in DiarizationFormat.entries) {
            FilterChip(
                selected = controller.diarizationFormat == format,
                onClick = { controller.chooseDiarizationFormat(format) },
                label = { Text(stringResource(formatLabel(format))) },
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
    }
}

/** The visible label of one export format. */
private fun formatLabel(format: DiarizationFormat): Int =
    when (format) {
        DiarizationFormat.TEXT -> R.string.diarization_format_text
        DiarizationFormat.JSON -> R.string.diarization_format_json
    }
