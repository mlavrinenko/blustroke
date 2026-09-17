package com.blustroke.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.R

/**
 * A status chip that always pairs its colour with a glyph, so success, warning
 * and info are never signalled by colour alone.
 */
@Composable
fun StatusBadge(
    glyph: String,
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .background(color.copy(alpha = 0.18f), RoundedCornerShape(999.dp))
                .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(glyph, color = color, fontWeight = FontWeight.Black, fontSize = 12.sp)
        Text(text, color = color, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
}

/** Resolves a [UiText] against the current configuration. */
@Suppress("SpreadOperator")
@Composable
fun UiText.text(): String = stringResource(id, *args.toTypedArray())

/** An uppercase section heading, as in the prototype. */
@Composable
fun SectionTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text.uppercase(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.9.sp,
        modifier = modifier.fillMaxWidth().padding(start = 4.dp, top = 18.dp, bottom = 8.dp),
    )
}

/**
 * The (i) that hides a paragraph of guidance: tapping it opens [body] in a
 * dialog titled [title]. Screens stay dense and prose stays one tap away.
 */
@Composable
fun InfoHint(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalBlustrokeColors.current
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }, modifier = modifier) {
        Icon(
            imageVector = Icons.Outlined.Info,
            contentDescription = title,
            tint = colors.onSurfaceVariant,
        )
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(title) },
            text = { Text(body) },
            confirmButton = {
                TextButton(onClick = { open = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.action_done))
                }
            },
        )
    }
}
