package com.blustroke.app.ui.models

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.blustroke.app.ModelMode
import com.blustroke.app.R
import com.blustroke.app.ui.InfoHint
import com.blustroke.app.ui.LocalBlustrokeColors
import com.blustroke.app.ui.text

/**
 * The second-pass switch's refusal, or null when the entry may be turned on:
 * an offline entry needs its files and must cover the languages dictation
 * currently uses.
 */
@Composable
fun secondPassProblem(
    entry: ModelEntry,
    installed: Boolean,
    inUse: List<Language>,
    languages: LanguageCatalog,
): String? =
    when {
        entry.mode != ModelMode.TWO_PASS -> {
            null
        }

        !installed -> {
            stringResource(R.string.models_second_pass_download)
        }

        else -> {
            inUse
                .filterNot { entry.languages.supports(it) }
                .takeIf { it.isNotEmpty() }
                ?.let { stringResource(R.string.models_second_pass_missing, languages.label(it)) }
        }
    }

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
 * One dense row: name and coverage (plus where it is in use) always visible,
 * folding out size, mode, RTF, RAM, coverage note, the error, the second-pass
 * switch and Delete. The whole row is the expand target, so the touch area is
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
    secondPassChecked: Boolean,
    secondPassProblem: String?,
    onToggle: () -> Unit,
    onDownload: () -> Unit,
    onActivate: () -> Unit,
    onSecondPass: (Boolean) -> Unit,
    onProblem: (String) -> Unit,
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
    val passState =
        if (entry.mode == ModelMode.TWO_PASS && row.state == ModelRowState.READY) {
            stringResource(
                if (secondPassChecked) R.string.models_second_pass_state_on else R.string.models_second_pass_state_off,
            )
        } else {
            null
        }
    val missing =
        activeMissing
            .takeIf { row.active && it.isNotEmpty() }
            ?.let { stringResource(R.string.models_missing_coverage, languages.label(it)) }
    val summary =
        buildAnnotatedString {
            append(coverage)
            activeLabel?.let {
                append(" · ")
                append(it)
            }
            missing?.let {
                append(" · ")
                withStyle(SpanStyle(color = colors.warning)) { append(it) }
            }
            passState?.let {
                append(" · ")
                append(it)
            }
        }
    Card(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        border = if (row.active) BorderStroke(1.dp, colors.primary) else null,
    ) {
        Column {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(onClickLabel = expandLabel, onClick = onToggle)
                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.name,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = summary,
                        color = if (row.active) colors.primary else colors.onSurfaceVariant,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TrailingControl(row, onDownload, onActivate)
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
                    modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text =
                            stringResource(
                                R.string.models_meta,
                                entry.sizeMb,
                                stringResource(modeLabel(entry.mode)),
                                entry.rtf,
                                entry.memoryMb,
                            ),
                        color = colors.onSurfaceVariant,
                        fontSize = 12.sp,
                    )
                    Text(
                        text = languageNote(entry.languages, languages),
                        color = colors.onSurfaceVariant,
                        fontSize = 12.sp,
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
                                fontSize = 12.sp,
                            )
                        }
                    }
                    if (error != null) {
                        Text(
                            text = stringResource(R.string.model_download_failed, error),
                            color = colors.error,
                            fontSize = 12.sp,
                        )
                    }
                    if (entry.mode == ModelMode.TWO_PASS) {
                        SecondPassRow(
                            checked = secondPassChecked,
                            problem = secondPassProblem,
                            onToggle = onSecondPass,
                            onProblem = onProblem,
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
 * The one compact action a row offers, or its live progress word. The buttons
 * keep a narrow horizontal padding so a long model name keeps the room it
 * needs; the two-pass state lives on the summary line instead.
 */
@Composable
private fun TrailingControl(
    row: ModelRowUi,
    onDownload: () -> Unit,
    onActivate: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    val action = row.actions.firstOrNull { it != ModelAction.DELETE }
    val compact = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    when (action) {
        ModelAction.DOWNLOAD, ModelAction.RETRY -> {
            Button(
                onClick = onDownload,
                contentPadding = compact,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    stringResource(
                        if (action == ModelAction.RETRY) R.string.model_retry else R.string.model_download_short,
                    ),
                )
            }
        }

        ModelAction.ACTIVATE -> {
            Button(
                onClick = onActivate,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = colors.primaryContainer,
                        contentColor = colors.onPrimaryContainer,
                    ),
                contentPadding = compact,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.model_activate))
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
 * The second-pass toggle. A blocked switch is not inert: it is a button that
 * announces the refusal, so the user learns why instead of tapping nothing.
 */
@Composable
private fun SecondPassRow(
    checked: Boolean,
    problem: String?,
    onToggle: (Boolean) -> Unit,
    onProblem: (String) -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    val blocked = problem != null && !checked
    val selectable =
        if (blocked) {
            Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = problem) { problem?.let(onProblem) }
        } else {
            Modifier
                .fillMaxWidth()
                .toggleable(value = checked, role = Role.Switch, onValueChange = onToggle)
        }
    Row(modifier = selectable, verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.models_second_pass), fontSize = 14.sp, modifier = Modifier.weight(1f))
        InfoHint(
            title = stringResource(R.string.models_second_pass),
            body = stringResource(R.string.models_second_pass_note),
        )
        Switch(checked = checked, onCheckedChange = null, enabled = !blocked)
        if (problem != null && !blocked) {
            Text(problem, color = colors.error, fontSize = 12.sp)
        }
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
