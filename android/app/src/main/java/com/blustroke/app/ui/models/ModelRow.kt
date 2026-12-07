package com.blustroke.app.ui.models

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.Language
import com.blustroke.app.LanguageCatalog
import com.blustroke.app.LanguageCoverage
import com.blustroke.app.ModelEntry
import com.blustroke.app.ModelMeasurements
import com.blustroke.app.R
import com.blustroke.app.ui.BlustrokeType
import com.blustroke.app.ui.LocalBlustrokeColors
import com.blustroke.app.ui.text

/** One sentence on what a model's coverage mixes, in the active locale. */
@Composable
fun languageNote(
    coverage: LanguageCoverage,
    languages: LanguageCatalog,
): String {
    val labels = languages.label(coverage)
    return when {
        coverage.languages.size == 1 -> stringResource(R.string.languages_note_single, labels)
        coverage.mixing -> stringResource(R.string.languages_note_mixed, labels)
        else -> stringResource(R.string.languages_note_separate, labels)
    }
}

/**
 * One dense row: a leading radio for the live pick (an offline entry has none
 * until the offline engine lands) followed by the name and coverage (plus
 * where it is in use), always visible, folding out the full name, size, RAM,
 * the RTF lines, the coverage note, the error and Delete. Each RTF line names
 * its source: a live session on this phone, a WAV probe on this phone, or the
 * catalog reference. The whole row is the expand target, so the touch area is
 * never smaller than the 48dp minimum.
 */
@Composable
fun ModelRow(
    entry: ModelEntry,
    row: ModelRowUi,
    error: String?,
    expanded: Boolean,
    deviceName: String?,
    languages: LanguageCatalog,
    activeMissing: List<Language>,
    measured: ModelMeasurements?,
    onToggle: () -> Unit,
    onDownload: () -> Unit,
    onActivate: () -> Unit,
    onActivateFirst: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    val activeLabel =
        if (row.active) {
            deviceName?.let { stringResource(R.string.models_in_use_on, it) }
                ?: stringResource(R.string.model_active_badge)
        } else {
            null
        }
    val expandLabel = stringResource(if (expanded) R.string.models_collapse else R.string.models_expand)
    val coverage = languages.label(entry.languages)
    val missing =
        activeMissing
            .takeIf { row.active && it.isNotEmpty() }
            ?.let { stringResource(R.string.models_missing_coverage, languages.label(it)) }
    Card(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        colors =
            CardDefaults.cardColors(
                containerColor = if (row.active) colors.primaryContainer.copy(alpha = 0.55f) else colors.surfaceContainerLow,
            ),
    ) {
        Column {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(onClickLabel = expandLabel, onClick = onToggle)
                        .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SelectionRadio(
                    selected = row.active,
                    ready = row.selectable,
                    onSelect = onActivate,
                    onLongSelect = onActivateFirst,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.name,
                        style = BlustrokeType.rowTitle,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = coverage,
                        style = BlustrokeType.caption,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // The two facts that change what the row means, each on its
                    // own line: which computer it types into, and the language
                    // it cannot hear. A single joined sentence made them read
                    // as one contradictory claim.
                    activeLabel?.let {
                        Text(
                            text = it,
                            style = BlustrokeType.micro,
                            color = colors.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier =
                                Modifier
                                    .padding(top = 3.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(colors.primaryContainer)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    missing?.let {
                        Text(
                            text = it,
                            style = BlustrokeType.micro,
                            color = colors.warning,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                TrailingControl(row, onDownload)
                Icon(
                    imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = expandLabel,
                    tint = colors.onSurfaceVariant,
                )
            }
            if (row.state == ModelRowState.DOWNLOADING) {
                val percent = row.progressPercent
                if (percent == null) {
                    LinearProgressIndicator(
                        color = colors.info,
                        trackColor = colors.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                    )
                } else {
                    LinearProgressIndicator(
                        progress = { percent / 100f },
                        color = colors.info,
                        trackColor = colors.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                    )
                }
            }
            if (expanded) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    val lines = rtfLines(entry, measured)
                    Text(
                        text = stringResource(R.string.models_meta, entry.sizeMb, ramMb(entry, measured)),
                        style = BlustrokeType.caption,
                        color = colors.onSurfaceVariant,
                    )
                    for (line in lines) {
                        Text(
                            text = stringResource(line.source.label, line.rtf * 10),
                            style = BlustrokeType.caption,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = languageNote(entry.languages, languages),
                        style = BlustrokeType.caption,
                        color = colors.onSurfaceVariant,
                    )
                    if (row.state == ModelRowState.DOWNLOADING) {
                        row.bytes?.let {
                            Text(
                                text =
                                    listOfNotNull(
                                        row.progressPercent?.let { percent -> stringResource(R.string.model_percent, percent) },
                                        it,
                                    ).joinToString(" · "),
                                color = colors.info,
                                style = BlustrokeType.caption,
                            )
                        }
                    }
                    if (error != null) {
                        Text(
                            text = stringResource(R.string.model_download_failed, error),
                            color = colors.error,
                            style = BlustrokeType.caption,
                        )
                    }
                    if (ModelAction.DELETE in row.actions) {
                        TextButton(
                            onClick = onDelete,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.model_delete), color = colors.error)
                        }
                    }
                }
            }
        }
    }
}

/**
 * The one compact trailing action a row offers, or its live progress word.
 * The buttons keep a narrow horizontal padding so a long model name keeps the
 * room it needs.
 */
@Composable
private fun TrailingControl(
    row: ModelRowUi,
    onDownload: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    val action = row.actions.firstOrNull { it != ModelAction.DELETE }
    val compact = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    when (action) {
        ModelAction.DOWNLOAD, ModelAction.RETRY -> {
            // A text button, not a filled one: eleven filled primary buttons
            // down one list spend the accent on every row and leave nothing
            // for the row that matters.
            TextButton(
                onClick = onDownload,
                contentPadding = compact,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    text =
                        stringResource(
                            if (action == ModelAction.RETRY) R.string.model_retry else R.string.model_download_short,
                        ),
                    style = BlustrokeType.label,
                )
            }
        }

        null -> {
            when (row.state) {
                ModelRowState.DOWNLOADING -> {
                    Text(
                        text =
                            row.progressPercent
                                ?.let { stringResource(R.string.model_percent, it) }
                                ?: "…",
                        color = colors.info,
                        fontSize = 12.sp,
                    )
                }

                ModelRowState.VERIFYING -> {
                    Text(
                        text = stringResource(R.string.model_state_verifying),
                        color = colors.info,
                        fontSize = 12.sp,
                    )
                }

                else -> {
                    Unit
                }
            }
        }

        ModelAction.DELETE -> {
            Unit
        }
    }
}

/**
 * The row's leading radio. It is checked while the entry holds the pick, and
 * a tap hands the choice to [onSelect]; a long-press runs [onLongSelect] to
 * activate on the first device without the picker.
 */
@Composable
private fun SelectionRadio(
    selected: Boolean,
    ready: Boolean,
    onSelect: () -> Unit,
    onLongSelect: (() -> Unit)? = null,
) {
    Box(
        modifier =
            Modifier
                .size(48.dp)
                .combinedClickable(
                    enabled = ready,
                    role = Role.RadioButton,
                    onLongClickLabel = onLongSelect?.let { stringResource(R.string.models_quick_pick) },
                    onLongClick = onLongSelect,
                    onClick = onSelect,
                ),
        contentAlignment = Alignment.Center,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = ready)
    }
}

/** The confirmed Delete dialog; only non-default entries reach it. */
@Composable
fun DeleteDialog(
    entry: ModelEntry,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(DELETE_TITLE)) },
        text = { Text(deleteMessage(entry.name).text()) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.model_delete), color = colors.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
