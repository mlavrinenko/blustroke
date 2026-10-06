package com.blustroke.app.ui.models

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RadioButton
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
import com.blustroke.app.ModelMeasurement
import com.blustroke.app.ModelMode
import com.blustroke.app.R
import com.blustroke.app.ui.LocalBlustrokeColors
import com.blustroke.app.ui.text

/**
 * The second-pass pick's refusal, or null when the entry may be turned on:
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
 * One dense row: a leading radio (the live pick, or the second-pass pick)
 * followed by the name and coverage (plus where it is in use), always
 * visible, folding out the full name, size, RTF, RAM, coverage note, the
 * error and Delete. The RTF and RAM are this phone's own measurement when
 * [measured] has one, else the catalog's reference; the pace line names which.
 * The whole row is the expand target, so the touch area is never smaller than
 * the 48dp minimum.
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
    measured: ModelMeasurement?,
    onToggle: () -> Unit,
    onDownload: () -> Unit,
    onActivate: () -> Unit,
    onActivateFirst: () -> Unit,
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
    val missing =
        activeMissing
            .takeIf { row.active && it.isNotEmpty() }
            ?.let { stringResource(R.string.models_missing_coverage, languages.label(it)) }
    val selected = if (entry.mode == ModelMode.TWO_PASS) secondPassChecked else row.active
    val selectionProblem = secondPassProblem?.takeIf { !secondPassChecked }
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
                        .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SelectionRadio(
                    selected = selected,
                    ready = row.selectable,
                    problem = selectionProblem,
                    onSelect = {
                        if (entry.mode == ModelMode.TWO_PASS) onSecondPass(!secondPassChecked) else onActivate()
                    },
                    onLongSelect = onActivateFirst.takeIf { entry.mode == ModelMode.STREAMING },
                    onProblem = onProblem,
                )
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
                    modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = entry.name,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val numbers = modelNumbers(entry, measured)
                    Text(
                        text = stringResource(R.string.models_meta, entry.sizeMb, numbers.rtf, numbers.rssMb),
                        color = colors.onSurfaceVariant,
                        fontSize = 12.sp,
                    )
                    Text(
                        text =
                            stringResource(
                                if (numbers.measured) R.string.models_rtf_measured else R.string.models_rtf_reference,
                                numbers.rtf * 10,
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
 * a tap hands the choice to [onSelect]; a refusal ([problem]) is not inert:
 * the radio is dimmed but still announces why, so the user learns instead of
 * tapping nothing. A long-press runs [onLongSelect] when one is set — the
 * streaming rows use it to activate on the first device without the picker.
 */
@Composable
private fun SelectionRadio(
    selected: Boolean,
    ready: Boolean,
    problem: String?,
    onSelect: () -> Unit,
    onLongSelect: (() -> Unit)? = null,
    onProblem: (String) -> Unit,
) {
    val blocked = problem != null
    Box(
        modifier =
            Modifier
                .size(48.dp)
                .combinedClickable(
                    enabled = blocked || ready,
                    role = Role.RadioButton,
                    onLongClickLabel = onLongSelect?.let { stringResource(R.string.models_quick_pick) },
                    onLongClick = onLongSelect,
                    onClick = { if (blocked) problem?.let(onProblem) else onSelect() },
                ),
        contentAlignment = Alignment.Center,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = ready && !blocked)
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
