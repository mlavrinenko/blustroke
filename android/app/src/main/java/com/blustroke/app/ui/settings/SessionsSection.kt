package com.blustroke.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.DictationController
import com.blustroke.app.R
import com.blustroke.app.ui.GroupCard
import com.blustroke.app.ui.LocalBlustrokeColors

/**
 * Settings -> Sessions: the recording switch.
 */
@Composable
fun SessionsSection(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    GroupCard {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.sessions_note),
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.sessions_keep),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = controller.sessionKeep,
                    onCheckedChange = { controller.chooseSessionKeep(it) },
                )
            }
        }
    }
}
