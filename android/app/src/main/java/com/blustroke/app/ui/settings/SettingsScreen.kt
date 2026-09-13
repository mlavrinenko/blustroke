package com.blustroke.app.ui.settings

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.DictationController
import com.blustroke.app.LinkState
import com.blustroke.app.ui.BlustrokeColors
import com.blustroke.app.ui.ColorContrast
import com.blustroke.app.ui.LocalBlustrokeColors
import com.blustroke.app.ui.SectionTitle
import com.blustroke.app.ui.StatusBadge
import com.blustroke.app.ui.ThemeController
import com.blustroke.app.ui.ThemeMode
import com.blustroke.app.ui.dictate.chipLabel
import com.blustroke.app.ui.dictate.chipState
import com.blustroke.app.ui.parseHexColor
import com.blustroke.app.ui.resolvePalette
import com.blustroke.app.ui.toHexString

/** The preset accents offered in the custom editor, all light enough for the
 * dark scheme's `onPrimary`. */
private val presetAccents = listOf(
    Color(0xFF5BD8C7),
    Color(0xFF7FB8FF),
    Color(0xFFD3B8E8),
    Color(0xFFFFD166),
    Color(0xFFFFB4AB),
)

/**
 * Settings: the pairing row (pair, forget and the SW1 steps) that follows the
 * live link, the theme picker and its contrast-checked custom editor, the
 * language row that follows the active model, the Logs entry and the Debug
 * heading.
 */
@Composable
fun SettingsScreen(
    controller: DictationController,
    theme: ThemeController,
    onOpenLogs: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    val link = controller.dictation.link
    val linkNoun = chipLabel(chipState(link, modelReady = true).noun)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        SectionTitle("Pairing")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(linkNoun, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = describeBond(link),
                            color = colors.onSurfaceVariant,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Button(
                        onClick = { if (link is LinkState.Linked) controller.reconnect() else controller.pair() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primaryContainer,
                            contentColor = colors.onPrimaryContainer,
                        ),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(if (link is LinkState.Linked) "Reconnect" else "Pair")
                    }
                    if (link is LinkState.Linked && link.bonded) {
                        TextButton(
                            onClick = { controller.forget() },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("Forget", color = colors.error)
                        }
                    }
                }
                PairingSteps(Modifier.padding(top = 12.dp))
                OldFirmwareWarning(link, Modifier.padding(top = 12.dp))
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
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
                if (theme.mode == ThemeMode.CUSTOM) {
                    CustomEditor(theme)
                }
            }
        }

        SectionTitle("Keys")
        KeysSection(controller.keyRegistry)

        SectionTitle("Commands")
        CommandsSection(controller.commands, controller.keyRegistry)

        SectionTitle("Language")
        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(14.dp).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Dictation language", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Follows the active speech model",
                        color = colors.onSurfaceVariant,
                        fontSize = 12.sp,
                    )
                }
                StatusBadge(
                    "i",
                    controller.active?.let { controller.languages.label(it.languages) } ?: "\u2013",
                    colors.info,
                )
            }
        }

        SectionTitle("Diagnostics")
        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenLogs)
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Logs", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Link events, service state, frames, downloads.",
                        color = colors.onSurfaceVariant,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Text("›", color = colors.onSurfaceVariant, fontSize = 22.sp)
            }
        }

        SectionTitle("Debug")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    "Measurement tools. Not needed for normal use.",
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                Button(
                    onClick = { controller.startWav() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.surfaceContainerHigh,
                        contentColor = colors.onSurface,
                    ),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Run WAV probe")
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** The bond half of the pairing row, without the service/notification noise. */
private fun describeBond(link: LinkState): String = when (link) {
    is LinkState.Linked -> if (link.bonded) "Bonded" else "Not bonded"
    is LinkState.Pairing -> "Bond needed"
    else -> "Not bonded"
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
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
        Text(
            "Text tokens below 4.5:1 are rejected; boundaries below 3:1 warn.",
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
            modifier = Modifier.padding(bottom = 6.dp),
        )
        for (rule in TokenRules.all) {
            TokenRow(theme, rule)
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
                        .size(48.dp)
                        .clickable {
                            theme.setCustomOverride("primary", accent.toHexString())
                            deriveDependents(theme, "primary")
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(accent, CircleShape)
                            .border(1.dp, colors.outline, CircleShape),
                    )
                }
            }
        }
        TextButton(
            onClick = { theme.clearCustom() },
            modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp),
        ) {
            Text("Reset custom to base")
        }
    }
}

/**
 * One editable token: swatch, label, live ratio and the `#RRGGBB` field. A text
 * value below 4.5:1 is refused and the previous colour kept; a boundary below
 * 3:1 is shown as a warning but allowed.
 */
@Composable
private fun TokenRow(theme: ThemeController, rule: TokenRule) {
    val colors = LocalBlustrokeColors.current
    val current = colors.get(rule.key) ?: Color.Black
    val background = rule.against?.let { colors.get(it) }
    val storedHex = theme.customHex[rule.key]
    var text by remember(rule.key, theme.customBase, storedHex) {
        mutableStateOf(storedHex ?: current.toHexString())
    }
    var blockedAt by remember(rule.key) { mutableStateOf<Double?>(null) }
    val parsed = parseHexColor(text) ?: current

    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(parsed, RoundedCornerShape(8.dp))
                    .border(1.dp, colors.outline, RoundedCornerShape(8.dp)),
            )
            Text(rule.label, fontSize = 14.sp, modifier = Modifier.weight(1f))
            if (rule.role != TokenRole.BACKGROUND && background != null) {
                RatioBadge(rule.role, ColorContrast.contrastRatio(parsed, background))
            }
            if (rule.role == TokenRole.TEXT && background != null) {
                TextButton(
                    onClick = {
                        val on = ColorContrast.bestOn(background)
                        theme.setCustomOverride(rule.key, on.toHexString())
                        text = on.toHexString()
                        blockedAt = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Derive")
                }
            }
        }
        OutlinedTextField(
            value = text,
            onValueChange = { raw ->
                val candidate = parseHexColor(raw)
                val tooLow = candidate != null && rule.role == TokenRole.TEXT && background != null &&
                    !ColorContrast.passesText(ColorContrast.contrastRatio(candidate, background))
                if (tooLow) {
                    blockedAt = ColorContrast.contrastRatio(candidate!!, background!!)
                } else {
                    blockedAt = null
                    text = raw
                    candidate?.let {
                        theme.setCustomOverride(rule.key, it.toHexString())
                        if (rule.role == TokenRole.BACKGROUND) {
                            deriveDependents(theme, rule.key)
                        }
                    }
                }
            },
            singleLine = true,
            isError = blockedAt != null,
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        )
        blockedAt?.let { ratio ->
            Text(
                text = "Blocked: %.2f:1 is below 4.5:1; kept the previous colour.".format(ratio),
                color = colors.error,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (rule.role == TokenRole.BOUNDARY && background != null) {
            val ratio = ColorContrast.contrastRatio(parsed, background)
            if (ColorContrast.warnsBoundary(ratio)) {
                Text(
                    text = "%.2f:1 is below the 3:1 boundary advisory.".format(ratio),
                    color = colors.warning,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

/** A ratio with a pass/fail glyph, so the number is never colour alone. */
@Composable
private fun RatioBadge(role: TokenRole, ratio: Double) {
    val colors = LocalBlustrokeColors.current
    val passing = if (role == TokenRole.BOUNDARY) {
        !ColorContrast.warnsBoundary(ratio)
    } else {
        ColorContrast.passesText(ratio)
    }
    val color = when {
        role == TokenRole.BOUNDARY && !passing -> colors.warning
        !passing -> colors.error
        else -> colors.success
    }
    StatusBadge(
        glyph = if (passing) "✓" else "!",
        text = "%.2f:1".format(ratio),
        color = color,
    )
}

/**
 * After a fill changes, any on-colour that no longer clears 4.5:1 is clamped
 * to the best black/white, so the user's pair can never leave the transcript
 * unreadable.
 */
private fun deriveDependents(theme: ThemeController, backgroundKey: String) {
    val colors: BlustrokeColors =
        resolvePalette(theme.mode, theme.customBase, theme.customOverrides).second
    val background = colors.get(backgroundKey) ?: return
    for (rule in TokenRules.all) {
        if (rule.role != TokenRole.TEXT || rule.against != backgroundKey) continue
        val on = colors.get(rule.key) ?: continue
        if (!ColorContrast.passesText(ColorContrast.contrastRatio(on, background))) {
            theme.setCustomOverride(rule.key, ColorContrast.bestOn(background).toHexString())
        }
    }
}
