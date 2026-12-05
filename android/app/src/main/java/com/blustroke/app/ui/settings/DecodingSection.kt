package com.blustroke.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blustroke.app.DecodingMode
import com.blustroke.app.DictationController
import com.blustroke.app.R
import com.blustroke.app.SegmentCap
import com.blustroke.app.ui.LocalBlustrokeColors

/**
 * Settings -> Decoding: the global greedy/beam choice for the recognizer, live
 * or offline. Beam weighs several hypotheses and needs a transducer decoder,
 * so when the active model is CTC the option is refused and the card names the
 * blocking model. A change restarts a listening session, which rebuilds the
 * recognizer; an idle session reads the choice on its next start.
 */
@Composable
fun DecodingSection(controller: DictationController) {
    val colors = LocalBlustrokeColors.current
    val entry = controller.active
    val beamAvailable = entry?.family?.canBeam == true

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.decoding_note),
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
            )
            for (mode in DecodingMode.entries) {
                val enabled = mode != DecodingMode.BEAM || beamAvailable
                FilterChip(
                    selected = controller.decoding == mode,
                    onClick = { if (enabled) controller.chooseDecoding(mode) },
                    enabled = enabled,
                    label = { Text(stringResource(label(mode))) },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(vertical = 2.dp),
                )
                if (!enabled) {
                    Text(
                        text =
                            stringResource(
                                R.string.decoding_unavailable,
                                entry?.name ?: stringResource(R.string.common_none),
                            ),
                        color = colors.onSurfaceVariant,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
            Text(
                stringResource(R.string.segment_cap_note),
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
            )
            for (cap in SegmentCap.entries) {
                FilterChip(
                    selected = controller.segmentCap == cap,
                    onClick = { controller.chooseSegmentCap(cap) },
                    label = { Text(stringResource(capLabel(cap))) },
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

/** The visible label of one segment cap. */
private fun capLabel(cap: SegmentCap): Int =
    when (cap) {
        SegmentCap.TEN -> R.string.segment_cap_10
        SegmentCap.TWENTY -> R.string.segment_cap_20
        SegmentCap.THIRTY -> R.string.segment_cap_30
        SegmentCap.UNTIL_PAUSE -> R.string.segment_cap_pause
    }

/** The visible label of one decoding mode. */
private fun label(mode: DecodingMode): Int =
    when (mode) {
        DecodingMode.GREEDY -> R.string.decoding_greedy
        DecodingMode.BEAM -> R.string.decoding_beam
    }
