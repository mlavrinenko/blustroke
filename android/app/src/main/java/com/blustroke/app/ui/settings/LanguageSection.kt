package com.blustroke.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.R
import com.blustroke.app.ui.LocalBlustrokeColors

/**
 * Settings -> Language: the app interface language, applied through the
 * platform's per-app locale on Android 13+ and the stored-tag fallback below.
 * Each chip's visible label is its accessible name; the section heading names
 * the group.
 */
@Composable
fun LanguageSection() {
    val colors = LocalBlustrokeColors.current
    val context = LocalContext.current
    var current by remember { mutableStateOf(AppLanguageSwitcher.current(context)) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.settings_language_title),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(R.string.language_note),
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
            )
            Text(
                stringResource(R.string.language_label),
                color = colors.onSurfaceVariant,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
            for (language in AppLanguage.entries) {
                FilterChip(
                    selected = current == language,
                    onClick = {
                        current = language
                        AppLanguageSwitcher.set(context, language)
                    },
                    label = { Text(stringResource(language.labelRes)) },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(vertical = 2.dp),
                )
            }
        }
    }
}
