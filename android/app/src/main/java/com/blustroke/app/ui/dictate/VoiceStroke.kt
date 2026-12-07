package com.blustroke.app.ui.dictate

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.blustroke.app.VoiceMeter
import kotlin.math.sin

/**
 * The stroke: the app's mark, alive.
 *
 * One continuous line of ink across the top of the Dictate screen. It is the
 * waveform in the launcher icon at full width, and it is the only thing on the
 * screen that moves on its own. Idle it is a hairline that breathes; listening
 * it swells with the microphone and fades behind itself as the voice ages, so
 * the right-hand end is always *now* and the left is what you have already
 * said. The pen tip sits at the live end.
 *
 * It is not decoration: the ink is only at full strength while the microphone
 * is open, so the stroke answers "is it listening" from across the room.
 */
@Composable
fun VoiceStroke(
    active: Boolean,
    ink: Color,
    resting: Color,
    modifier: Modifier = Modifier,
    height: Dp = 104.dp,
) {
    val history = remember { FloatArray(SLOTS) }
    var frame by remember { mutableIntStateOf(0) }

    LaunchedEffect(active) {
        var lastSample = 0L
        var startedAt = 0L
        while (true) {
            withFrameNanos { now ->
                if (startedAt == 0L) startedAt = now
                if (now - lastSample >= SAMPLE_NANOS) {
                    lastSample = now
                    val target = if (active) VoiceMeter.level else 0f
                    push(history, target)
                    frame++
                }
            }
        }
    }

    Canvas(modifier = modifier.fillMaxWidth().height(height)) {
        // Reading the frame counter in the draw phase invalidates the draw and
        // nothing else: the stroke animates without recomposing the screen.
        @Suppress("UNUSED_EXPRESSION")
        frame
        drawInk(history, if (active) ink else resting, active, frame)
    }
}

/** One slot per 25 ms, so the stroke holds the last 2.4 s of voice. */
private const val SLOTS = 96
private const val SAMPLE_NANOS = 25_000_000L

/** How fast the envelope falls; the rise is immediate. */
private const val RELEASE = 0.86f

/** Pushes [target] onto the end of [history], decaying what is already there. */
private fun push(
    history: FloatArray,
    target: Float,
) {
    for (i in 0 until history.size - 1) {
        history[i] = history[i + 1]
    }
    val previous = history[history.size - 2]
    history[history.size - 1] = maxOf(target, previous * RELEASE)
}

/**
 * Draws the ribbon: the top edge is the voice, the bottom edge is a damped
 * mirror of it, which is what makes the shape read as a brush stroke lying on
 * the page rather than a seismograph.
 *
 * At rest the ribbon is not flat. A flat line at this width reads as a divider,
 * so the resting stroke carries a slow travelling swell — the pen is on the
 * paper, not lifted off it — and the swell is small enough that it never
 * suggests the microphone is open.
 */
private fun DrawScope.drawInk(
    history: FloatArray,
    color: Color,
    active: Boolean,
    frame: Int,
) {
    val width = size.width
    val baseline = size.height * 0.56f
    val hairline = 1.8.dp.toPx()
    val step = width / (history.size - 1)
    val phase = frame * 0.055f

    // The idle swell and the live envelope are sized independently. The swell
    // is a fixed few dp, so the resting line never thins back into a divider;
    // the envelope is capped, so a loud voice cannot turn the ribbon into a
    // blob. The drop is a third of the rise: the pen presses up, not down.
    val swellReach = 26.dp.toPx()
    val voiceReach = 16.dp.toPx()
    val voiceDrop = 6.dp.toPx()

    val top = ArrayList<Offset>(history.size)
    val bottom = ArrayList<Offset>(history.size)
    for (i in history.indices) {
        val x = i * step
        val up: Float
        val down: Float
        if (active) {
            val level = history[i].coerceIn(0f, 1f)
            up = hairline + level * voiceReach
            down = hairline * 0.7f + level * voiceDrop
        } else {
            // Two slow sines at different rates, so the swell never looks like
            // a repeating animation.
            val swell =
                0.02f + 0.06f * (0.5f + 0.5f * sin(i * 0.19f - phase)) +
                    0.02f * (0.5f + 0.5f * sin(i * 0.07f + phase * 0.6f))
            up = hairline + swell * swellReach
            down = hairline * 0.7f + swell * swellReach * 0.5f
        }
        top += Offset(x, baseline - up)
        bottom += Offset(x, baseline + down)
    }

    val path = Path()
    path.smoothThrough(top)
    path.lineTo(bottom.last().x, bottom.last().y)
    for (i in bottom.indices.reversed()) {
        path.lineTo(bottom[i].x, bottom[i].y)
    }
    path.close()

    // The ink fades behind the pen: what you said a second ago is already
    // drying, and the live end is the only fully saturated part.
    drawPath(
        path = path,
        brush =
            Brush.horizontalGradient(
                0f to color.copy(alpha = 0.10f),
                0.55f to color.copy(alpha = 0.55f),
                1f to color,
            ),
    )

    // The pen tip.
    val tip = if (active) history.last().coerceIn(0f, 1f) else 0f
    drawCircle(
        color = color,
        radius = 2.6.dp.toPx() + tip * 2.4.dp.toPx(),
        center = Offset(width - 3.dp.toPx(), baseline),
    )
}

/** Appends a midpoint-smoothed polyline, so the ribbon has no visible facets. */
private fun Path.smoothThrough(points: List<Offset>) {
    if (points.isEmpty()) {
        return
    }
    moveTo(points[0].x, points[0].y)
    if (points.size == 1) {
        return
    }
    for (i in 1 until points.size - 1) {
        val mid = Offset((points[i].x + points[i + 1].x) / 2f, (points[i].y + points[i + 1].y) / 2f)
        quadraticTo(points[i].x, points[i].y, mid.x, mid.y)
    }
    lineTo(points.last().x, points.last().y)
}
