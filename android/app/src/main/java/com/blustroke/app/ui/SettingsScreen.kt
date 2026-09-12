package com.blustroke.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.DictationController
import com.blustroke.app.LinkState
import com.blustroke.app.R
import com.blustroke.app.chordSupported
import com.blustroke.app.describeBond
import com.blustroke.app.describeLink

/** The preset accents offered in the custom editor, all light enough for the
 * dark scheme's `onPrimary`. */
private val presetAccents = listOf(
    Color(0xFF5BD8C7),
    Color(0xFF7FB8FF),
    Color(0xFFD3B8E8),
    Color(0xFFFFD166),
    Color(0xFFFFB4AB),
)

/** Settings: theme mode and custom palette, pairing status and diagnostics. */
@Composable
fun SettingsScreen(controller: DictationController, theme: ThemeController) {
    val colors = LocalBlustrokeColors.current
    val link = controller.dictation.link

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        SectionTitle("Pairing")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = describeLink(link),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = describeBond(link),
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Text(
                    text = stringResource(R.string.instructions),
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 10.dp),
                )
                if (link is LinkState.Linked && !chordSupported(link.protocolVersion)) {
                    StatusBadge(
                        glyph = "!",
                        text = stringResource(R.string.step_firmware_old),
                        color = colors.warning,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
            }
        }

        SectionTitle("Theme")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text("Appearance", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "Dark is the default.",
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (mode in ThemeMode.entries) {
                        FilterChip(
                            selected = theme.mode == mode,
                            onClick = { theme.selectMode(mode) },
                            label = { Text(mode.label) },
                        )
                    }
                }
                if (theme.mode == ThemeMode.CUSTOM) {
                    CustomEditor(theme)
                }
            }
        }

        SectionTitle("Language")
        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Dictation language",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                StatusBadge("i", "English", colors.info)
            }
        }

        SectionTitle("Diagnostics")
        Card(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = controller.logs.ifEmpty { "No events yet." },
                color = colors.onSurfaceVariant,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier.padding(14.dp),
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** The base choice, the editable token list and the presets. */
@Composable
private fun CustomEditor(theme: ThemeController) {
    val colors = LocalBlustrokeColors.current
    Column(modifier = Modifier.padding(top = 12.dp)) {
        Text(
            "Custom inherits from",
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 6.dp, bottom = 12.dp),
        ) {
            for (base in listOf(ThemeMode.DARK, ThemeMode.LIGHT)) {
                FilterChip(
                    selected = theme.customBase == base,
                    onClick = { theme.selectCustomBase(base) },
                    label = { Text(base.label) },
                )
            }
        }
        for (key in BlustrokeColors.customKeys) {
            TokenRow(theme, key, BlustrokeColors.customLabels[key] ?: key)
        }
        Text(
            "Accent presets",
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 12.dp, bottom = 6.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (accent in presetAccents) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .background(accent, CircleShape)
                        .border(1.dp, colors.outline, CircleShape)
                        .clickable { theme.setCustomOverride("primary", accent.toHexString()) },
                )
            }
        }
        TextButton(
            onClick = { theme.clearCustom() },
            modifier = Modifier.padding(top = 8.dp),
        ) {
            Text("Reset custom to base")
        }
    }
}

/** One editable token: a swatch, its label and a `#RRGGBB` field. */
@Composable
private fun TokenRow(theme: ThemeController, key: String, label: String) {
    val colors = LocalBlustrokeColors.current
    val current = colors.get(key) ?: Color.Black
    var text by remember(key, theme.customBase) {
        mutableStateOf(theme.customHex[key] ?: current.toHexString())
    }
    val parsed = parseHexColor(text)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .background(parsed ?: current, RoundedCornerShape(8.dp))
                .border(1.dp, colors.outline, RoundedCornerShape(8.dp)),
        )
        Text(label, fontSize = 14.sp, modifier = Modifier.weight(1f))
        OutlinedTextField(
            value = text,
            onValueChange = {
                text = it
                parseHexColor(it)?.let { color -> theme.setCustomOverride(key, color.toHexString()) }
            },
            singleLine = true,
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
            modifier = Modifier.width(124.dp),
        )
    }
}
