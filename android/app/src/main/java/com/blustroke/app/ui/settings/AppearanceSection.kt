package com.blustroke.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.R
import com.blustroke.app.ui.BlustrokeColors
import com.blustroke.app.ui.ColorContrast
import com.blustroke.app.ui.GroupCard
import com.blustroke.app.ui.LocalBlustrokeColors
import com.blustroke.app.ui.StatusBadge
import com.blustroke.app.ui.ThemeController
import com.blustroke.app.ui.ThemeMode
import com.blustroke.app.ui.parseHexColor
import com.blustroke.app.ui.resolvePalette
import com.blustroke.app.ui.toHexString

/** The preset accents offered in the custom editor: the ink, then four inks
 * from the same shelf, each dark enough for a light `onPrimary`. */
private val presetAccents =
    listOf(
        Color(0xFF0B5C7A),
        Color(0xFF1F5F8A),
        Color(0xFF2F6E7E),
        Color(0xFF5B4B8A),
        Color(0xFF8A5A3C),
    )

/**
 * Settings -> Appearance: the mode picker and, for Custom, the token editor
 * with its contrast checks.
 */
@Composable
fun AppearanceSection(theme: ThemeController) {
    val colors = LocalBlustrokeColors.current
    GroupCard {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(stringResource(R.string.appearance_title), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(R.string.appearance_intro),
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (mode in ThemeMode.entries) {
                    FilterChip(
                        selected = theme.mode == mode,
                        onClick = { theme.selectMode(mode) },
                        label = { Text(stringResource(mode.labelRes)) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }
            if (theme.mode == ThemeMode.CUSTOM) {
                CustomEditor(theme)
            }
        }
    }
}

/** The base choice, the editable token list and the presets. */
@Composable
private fun CustomEditor(theme: ThemeController) {
    val colors = LocalBlustrokeColors.current
    Column(modifier = Modifier.padding(top = 12.dp)) {
        Text(
            stringResource(R.string.appearance_inherits),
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
                    label = { Text(stringResource(base.labelRes)) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
        Text(
            stringResource(R.string.appearance_contrast_note),
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
            modifier = Modifier.padding(bottom = 6.dp),
        )
        for (rule in TokenRules.all) {
            TokenRow(theme, rule)
        }
        Text(
            stringResource(R.string.appearance_presets),
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 12.dp, bottom = 6.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (accent in presetAccents) {
                Box(
                    modifier =
                        Modifier
                            .size(48.dp)
                            .clickable {
                                theme.setCustomOverride("primary", accent.toHexString())
                                deriveDependents(theme, "primary")
                            },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier =
                            Modifier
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
            Text(stringResource(R.string.appearance_reset))
        }
    }
}

/**
 * One editable token: swatch, label, live ratio and the `#RRGGBB` field. A text
 * value below 4.5:1 is refused and the previous colour kept; a boundary below
 * 3:1 is shown as a warning but allowed.
 */
@Composable
private fun TokenRow(
    theme: ThemeController,
    rule: TokenRule,
) {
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
                modifier =
                    Modifier
                        .size(36.dp)
                        .background(parsed, RoundedCornerShape(8.dp))
                        .border(1.dp, colors.outline, RoundedCornerShape(8.dp)),
            )
            Text(stringResource(rule.labelRes), fontSize = 14.sp, modifier = Modifier.weight(1f))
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
                    Text(stringResource(R.string.appearance_derive))
                }
            }
        }
        OutlinedTextField(
            value = text,
            onValueChange = { raw ->
                val candidate = parseHexColor(raw)
                val tooLow =
                    candidate != null && rule.role == TokenRole.TEXT && background != null &&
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
                text = stringResource(R.string.appearance_blocked, ratio),
                color = colors.error,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (rule.role == TokenRole.BOUNDARY && background != null) {
            val ratio = ColorContrast.contrastRatio(parsed, background)
            if (ColorContrast.warnsBoundary(ratio)) {
                Text(
                    text = stringResource(R.string.appearance_boundary_warn, ratio),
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
private fun RatioBadge(
    role: TokenRole,
    ratio: Double,
) {
    val colors = LocalBlustrokeColors.current
    val passing =
        if (role == TokenRole.BOUNDARY) {
            !ColorContrast.warnsBoundary(ratio)
        } else {
            ColorContrast.passesText(ratio)
        }
    val color =
        when {
            role == TokenRole.BOUNDARY && !passing -> colors.warning
            !passing -> colors.error
            else -> colors.success
        }
    StatusBadge(
        glyph = if (passing) "✓" else "!",
        text = stringResource(R.string.appearance_ratio, ratio),
        color = color,
    )
}

/**
 * After a fill changes, any on-colour that no longer clears 4.5:1 is clamped
 * to the best black/white, so the user's pair can never leave the transcript
 * unreadable.
 */
private fun deriveDependents(
    theme: ThemeController,
    backgroundKey: String,
) {
    val colors: BlustrokeColors =
        resolvePalette(theme.mode, theme.customBase, theme.customOverrides, systemDark = false).second
    val background = colors.get(backgroundKey) ?: return
    for (rule in TokenRules.all) {
        if (rule.role != TokenRole.TEXT || rule.against != backgroundKey) continue
        val on = colors.get(rule.key) ?: continue
        if (!ColorContrast.passesText(ColorContrast.contrastRatio(on, background))) {
            theme.setCustomOverride(rule.key, ColorContrast.bestOn(background).toHexString())
        }
    }
}
