package com.blustroke.app.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.DictationController
import com.blustroke.app.ModelEntry
import com.blustroke.app.R

/** Models: download, activate and delete the catalog entries. */
@Composable
fun ModelsScreen(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Text(
            text = stringResource(R.string.models_label),
            color = colors.onSurfaceVariant,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(12.dp))
        if (controller.catalog.isEmpty()) {
            Text(
                text = stringResource(R.string.model_catalog_error),
                color = colors.error,
                fontSize = 14.sp,
            )
        }
        for (entry in controller.catalog) {
            ModelRow(controller, entry)
        }
    }
}

@Composable
private fun ModelRow(controller: DictationController, entry: ModelEntry) {
    val colors = LocalBlustrokeColors.current
    val isActive = controller.active?.id == entry.id
    val isInstalled = controller.installed[entry.id] == true
    val isDownloading = controller.downloading?.id == entry.id

    Card(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(entry.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = stringResource(
                    R.string.model_row_meta,
                    entry.sizeMb,
                    entry.mode.label,
                    entry.language,
                    entry.rtf,
                    entry.memoryMb,
                ),
                color = colors.onSurfaceVariant,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                text = when {
                    isDownloading -> stringResource(R.string.model_row_downloading)
                    isActive && isInstalled -> stringResource(R.string.model_row_active)
                    isActive -> stringResource(R.string.model_row_active_missing)
                    isInstalled -> stringResource(R.string.model_row_installed)
                    else -> stringResource(R.string.model_row_available)
                },
                color = colors.warning,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 10.dp),
            ) {
                if (!isInstalled && !isDownloading) {
                    Button(onClick = { controller.startDownload(entry) }) {
                        Text(stringResource(R.string.model_download_short))
                    }
                }
                if (isInstalled && !isActive) {
                    Button(onClick = { controller.activate(entry) }) {
                        Text(stringResource(R.string.model_activate))
                    }
                }
                if (isInstalled && !entry.isDefault) {
                    TextButton(onClick = { controller.delete(entry) }) {
                        Text(
                            stringResource(R.string.model_delete),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}
