package com.blustroke.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.DictationController
import com.blustroke.app.Hotword
import com.blustroke.app.HotwordError
import com.blustroke.app.R
import com.blustroke.app.descriptionRes
import com.blustroke.app.ui.LocalBlustrokeColors

/**
 * Settings -> Hotwords: the active device's phrase list, with the add field and
 * one delete per phrase. The store and its rules live in the pure `Hotwords`
 * model; this file only renders them and shows the plain-language refusal, so a
 * refused phrase changes nothing.
 *
 * The list belongs to the device, and it can only bias a transducer model: the
 * card names an active model that cannot use it, and says that a non-empty list
 * puts the session on beam search.
 */
@Composable
fun HotwordsSection(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    val device = controller.devices.active
    val entry = controller.active
    val phrases = controller.hotwords.phrases
    var draft by remember { mutableStateOf("") }
    var refusal by remember { mutableStateOf<HotwordError?>(null) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.hotwords_title), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(R.string.hotwords_intro),
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
            )
            if (device == null) {
                Text(
                    stringResource(R.string.hotwords_no_device),
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 6.dp),
                )
            } else {
                Text(
                    stringResource(R.string.hotwords_device, device.name),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 6.dp),
                )
                if (entry != null && !entry.canBias) {
                    Text(
                        stringResource(R.string.hotwords_unsupported, entry.name),
                        color = colors.error,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                }
                if (phrases.isNotEmpty() && entry?.canBias == true) {
                    Text(
                        stringResource(R.string.hotwords_beam_note),
                        color = colors.onSurfaceVariant,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                }
                if (phrases.isEmpty()) {
                    Text(
                        stringResource(R.string.hotwords_none),
                        color = colors.onSurfaceVariant,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                for (hotword in phrases) {
                    HotwordRow(hotword, onDelete = { controller.hotwords.remove(hotword) })
                }
                OutlinedTextField(
                    value = draft,
                    onValueChange = {
                        draft = it
                        refusal = null
                    },
                    label = { Text(stringResource(R.string.hotwords_phrase)) },
                    singleLine = true,
                    isError = refusal != null,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
                refusal?.let { Text(stringResource(it.descriptionRes), color = colors.error, fontSize = 12.sp) }
                Button(
                    onClick = {
                        val error = controller.hotwords.add(draft)
                        if (error == null) {
                            draft = ""
                            refusal = null
                        } else {
                            refusal = error
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.action_add))
                }
                Text(
                    stringResource(R.string.hotwords_note),
                    color = colors.onSurfaceVariant,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
            }
        }
    }
}

/** One phrase: its score, when it carries one, then Delete. */
@Composable
private fun HotwordRow(
    hotword: Hotword,
    onDelete: () -> Unit,
) {
    val colors = LocalBlustrokeColors.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(hotword.phrase, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            hotword.score?.let {
                Text(
                    stringResource(R.string.hotwords_score_line, it),
                    color = colors.onSurfaceVariant,
                    fontSize = 12.sp,
                )
            }
        }
        TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.action_delete), color = colors.error)
        }
    }
}
