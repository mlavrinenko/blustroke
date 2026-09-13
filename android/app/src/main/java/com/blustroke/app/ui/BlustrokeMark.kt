package com.blustroke.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The blustroke mark: a rounded tablet outline with a pulse line, traced from
 * the prototype's `LOGO`. One geometry, 48-unit viewBox and 3-unit round
 * stroke, shared by the in-app [Icon] and the launcher vectors in
 * `res/drawable/ic_launcher_foreground.xml` and `…_monochrome.xml`; those two
 * repeat the same path data because a vector drawable cannot import Compose.
 *
 * The stroke is black on purpose: callers tint it, so the mark takes the
 * active `LocalBlustrokeColors.primary`.
 */
val BlustrokeMark: ImageVector =
    ImageVector
        .Builder(
            name = "BlustrokeMark",
            defaultWidth = 48.dp,
            defaultHeight = 48.dp,
            viewportWidth = 48f,
            viewportHeight = 48f,
        ).addPath(
            pathData =
                addPathNodes(
                    "M14,8 H34 A8,8 0 0 1 42,16 V32 A8,8 0 0 1 34,40 " +
                        "H14 A8,8 0 0 1 6,32 V16 A8,8 0 0 1 14,8 Z",
                ),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 3f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).addPath(
            pathData = addPathNodes("M12,26 L17,26 L20.5,17 L27,34 L30.5,25 L36,25"),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 3f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()
