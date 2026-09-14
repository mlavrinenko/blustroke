package com.blustroke.app.ui.models

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.DictationController
import com.blustroke.app.ModelEntry
import com.blustroke.app.R
import com.blustroke.app.ui.BlustrokeColors
import com.blustroke.app.ui.LocalBlustrokeColors
import com.blustroke.app.ui.SectionTitle
import com.blustroke.app.ui.StatusBadge
import com.blustroke.app.ui.text

/**
 * Models: the catalog rows with their live download state, the download /
 * activate / delete actions and the delete confirmation. All mapping lives in
 * [modelRow]; this file only paints it.
 */
@Composable
fun ModelsScreen(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    var pendingDelete by remember { mutableStateOf<ModelEntry?>(null) }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        SectionTitle(stringResource(R.string.models_title))
        if (controller.catalog.isEmpty()) {
            Text(
                text = stringResource(R.string.model_catalog_error),
                color = colors.error,
                fontSize = 14.sp,
            )
            return@Column
        }

        for (entry in controller.catalog) {
            val download = controller.downloadState?.takeIf { it.entryId == entry.id }
            val error = controller.downloadFailure?.takeIf { it.entryId == entry.id }?.message
            val row =
                modelRow(
                    entry = entry,
                    installed = controller.installed[entry.id] == true,
                    active = controller.active?.id == entry.id,
                    download = download,
                    error = error,
                )
            ModelRow(entry, row, error, controller, onDelete = { pendingDelete = entry })
        }

        Text(
            text = stringResource(modelsNote(controller.installed.values.any { it })),
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 4.dp, bottom = 24.dp),
        )
    }

    pendingDelete?.let { entry ->
        DeleteDialog(
            entry = entry,
            onDismiss = { pendingDelete = null },
            onConfirm = {
                controller.delete(entry)
                pendingDelete = null
            },
        )
    }
}

@Composable
private fun ModelRow(
    entry: ModelEntry,
    row: ModelRowUi,
    error: String?,
    controller: DictationController,
    onDelete: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    Card(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        border = if (row.active) BorderStroke(1.dp, colors.primary) else null,
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = entry.name,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (row.active) {
                    StatusBadge("i", stringResource(R.string.model_active_badge), colors.info)
                }
                Box(modifier = Modifier.padding(start = 6.dp)) {
                    StateBadge(row, colors)
                }
            }
            Text(
                text = modelMeta(entry, controller.languages).text(),
                color = colors.onSurfaceVariant,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(
                text = controller.languages.note(entry.languages),
                color = colors.onSurfaceVariant,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (row.state == ModelRowState.DOWNLOADING) {
                DownloadProgress(row)
            }
            if (row.state == ModelRowState.VERIFYING) {
                VerifyingSkeleton()
            }
            if (error != null) {
                Text(
                    text = stringResource(R.string.model_download_failed, error),
                    color = colors.error,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 12.dp),
            ) {
                for (action in row.actions) {
                    Action(action, entry, controller, onDelete)
                }
            }
        }
    }
}

/** The determinate (or unknown-length) bar plus its percent and byte line. */
@Composable
private fun DownloadProgress(row: ModelRowUi) {
    val colors = LocalBlustrokeColors.current
    Box(modifier = Modifier.padding(top = 10.dp)) {
        if (row.progressPercent != null) {
            LinearProgressIndicator(
                progress = { row.progressPercent / 100f },
                color = colors.primary,
                trackColor = colors.surfaceContainerHighest,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            LinearProgressIndicator(
                color = colors.primary,
                trackColor = colors.surfaceContainerHighest,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    val line =
        listOfNotNull(
            if (row.progressPercent != null) stringResource(R.string.model_percent, row.progressPercent) else null,
            row.bytes,
        ).joinToString(" · ")
    if (line.isNotEmpty()) {
        Text(
            text = line,
            color = colors.info,
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** The verification placeholder: two skeleton lines, as in the prototype. */
@Composable
private fun VerifyingSkeleton() {
    Column(modifier = Modifier.padding(top = 12.dp)) {
        SkeletonLine(0.7f)
        Spacer(Modifier.height(6.dp))
        SkeletonLine(0.45f)
    }
}

@Composable
private fun SkeletonLine(widthFraction: Float) {
    val colors = LocalBlustrokeColors.current
    Box(
        modifier =
            Modifier
                .fillMaxWidth(widthFraction)
                .height(10.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(colors.surfaceContainerHighest),
    )
}

@Composable
private fun StateBadge(
    row: ModelRowUi,
    colors: BlustrokeColors,
) {
    val color =
        when (row.tone) {
            ModelTone.NEUTRAL -> colors.onSurfaceVariant
            ModelTone.INFO -> colors.info
            ModelTone.SUCCESS -> colors.success
            ModelTone.ERROR -> colors.error
        }
    StatusBadge(row.glyph, stringResource(row.labelRes), color)
}

/** One row action, each a touch target of at least 48dp. */
@Composable
private fun Action(
    action: ModelAction,
    entry: ModelEntry,
    controller: DictationController,
    onDelete: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    val minTarget = Modifier.heightIn(min = 48.dp)
    when (action) {
        ModelAction.DOWNLOAD -> {
            Button(
                onClick = { controller.startDownload(entry) },
                modifier = minTarget,
            ) {
                Text(stringResource(R.string.model_download_short))
            }
        }

        ModelAction.RETRY -> {
            Button(
                onClick = { controller.startDownload(entry) },
                modifier = minTarget,
            ) {
                Text(stringResource(R.string.model_retry))
            }
        }

        ModelAction.ACTIVATE -> {
            Button(
                onClick = { controller.activate(entry) },
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = colors.primaryContainer,
                        contentColor = colors.onPrimaryContainer,
                    ),
                modifier = minTarget,
            ) {
                Text(stringResource(R.string.model_activate))
            }
        }

        ModelAction.DELETE -> {
            TextButton(
                onClick = onDelete,
                modifier = minTarget,
            ) {
                Text(stringResource(R.string.model_delete), color = colors.error)
            }
        }
    }
}

@Composable
private fun DeleteDialog(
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
