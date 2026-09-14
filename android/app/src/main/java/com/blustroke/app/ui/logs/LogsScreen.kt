@file:Suppress("DEPRECATION")

package com.blustroke.app.ui.logs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.LogBus
import com.blustroke.app.LogEntry
import com.blustroke.app.LogLevel
import com.blustroke.app.R
import com.blustroke.app.ui.LocalBlustrokeColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

/**
 * Logs: the full-screen, scrollable view of the [LogBus] ring with an
 * info/warn/error filter, Copy and Clear. Copy and Clear log themselves, so the
 * buffer records the action; the copy takes only what is visible.
 */
@Composable
fun LogsScreen(
    entries: List<LogEntry>,
    onBack: () -> Unit,
    onClear: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    val clipboard = LocalClipboardManager.current
    var showInfo by rememberSaveable { mutableStateOf(true) }
    var showWarn by rememberSaveable { mutableStateOf(true) }
    var showError by rememberSaveable { mutableStateOf(true) }

    fun enabled(level: LogLevel): Boolean =
        when (level) {
            LogLevel.INFO -> showInfo
            LogLevel.WARN -> showWarn
            LogLevel.ERROR -> showError
        }

    val visible = entries.filter { enabled(it.level) }

    // The Settings section stack hosts this inside the Scaffold, which already
    // applies the system-bar and bottom-bar insets.
    Column(modifier = Modifier.fillMaxSize().background(colors.surface)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = onBack,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.action_back))
            }
            Text(
                stringResource(R.string.logs_title),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f).padding(start = 4.dp),
            )
            TextButton(
                onClick = {
                    clipboard.setText(
                        AnnotatedString(
                            visible.joinToString("\n") {
                                "${timeFormat.format(timeOf(it.at))} ${it.level} ${it.message}"
                            },
                        ),
                    )
                    LogBus.log(LogLevel.INFO, "logs copied")
                },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.action_copy))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LevelChip(stringResource(R.string.log_level_info), showInfo) { showInfo = it }
            LevelChip(stringResource(R.string.log_level_warn), showWarn) { showWarn = it }
            LevelChip(stringResource(R.string.log_level_error), showError) { showError = it }
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = {
                    onClear()
                    LogBus.log(LogLevel.INFO, "logs cleared")
                },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.action_clear), color = colors.onSurfaceVariant)
            }
        }

        if (visible.isEmpty()) {
            Text(
                text = stringResource(R.string.logs_empty),
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
                modifier = Modifier.padding(16.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding =
                    androidx.compose.foundation.layout
                        .PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(visible) { entry -> LogRow(entry) }
            }
        }
    }
}

@Composable
private fun LevelChip(
    label: String,
    selected: Boolean,
    onSelect: (Boolean) -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = { onSelect(!selected) },
        label = { Text(label) },
        modifier = Modifier.heightIn(min = 48.dp),
    )
}

/** One log line: time, level tag and the privacy-safe message. */
@Composable
private fun LogRow(entry: LogEntry) {
    val colors = LocalBlustrokeColors.current
    val tone =
        when (entry.level) {
            LogLevel.INFO -> colors.info
            LogLevel.WARN -> colors.warning
            LogLevel.ERROR -> colors.error
        }
    val message =
        when (entry.level) {
            LogLevel.INFO -> colors.onSurface
            LogLevel.WARN -> colors.warning
            LogLevel.ERROR -> colors.error
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(colors.surfaceContainer, RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = timeFormat.format(timeOf(entry.at)),
            color = colors.onSurfaceVariant,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
        )
        Text(
            text = entry.level.name,
            color = tone,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
        )
        Text(
            text = entry.message,
            color = message,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun timeOf(at: Long) = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
