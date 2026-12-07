package com.blustroke.app.ui

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * The app's type: one sans for the instrument, one serif for the page.
 *
 * The sans is the platform face, which is the only honest choice for an app
 * that ships English, Russian, Chinese, German, French and Spanish — a bundled
 * Latin display face would fall back mid-sentence the first time someone
 * dictated in Russian. Character comes from the scale instead: a tight,
 * low-contrast ramp with real weight steps, and tracking that closes up as the
 * size grows.
 *
 * The serif is the transcript. The words the user spoke are the content, not
 * the chrome, and setting them as a page is what separates this app from a
 * text field with a microphone attached. It also renders Cyrillic and CJK
 * through the platform's own fallback.
 */
object BlustrokeType {
    /** The wordmark and a screen's own title. */
    val display =
        TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontSize = 28.sp,
            lineHeight = 32.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.5).sp,
        )

    /** A section's title inside a screen. */
    val title =
        TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontSize = 20.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.2).sp,
        )

    /** A row's own name. */
    val rowTitle =
        TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.sp,
        )

    /** Running text in the instrument. */
    val body =
        TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.Normal,
            letterSpacing = 0.sp,
        )

    /** A row's supporting line, and any secondary explanation. */
    val caption =
        TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Normal,
            letterSpacing = 0.1.sp,
        )

    /** Buttons, chips and the keycaps. */
    val label =
        TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.1.sp,
        )

    /** The smallest voice: units, counts, the meta line. */
    val micro =
        TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.2.sp,
        )

    /** The transcript: the page. */
    val page =
        TextStyle(
            fontFamily = FontFamily.Serif,
            fontSize = 21.sp,
            lineHeight = 33.sp,
            fontWeight = FontWeight.Normal,
            letterSpacing = 0.1.sp,
        )

    /** The empty page's invitation, one step larger than the page itself. */
    val pageInvite =
        TextStyle(
            fontFamily = FontFamily.Serif,
            fontSize = 24.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.Normal,
            letterSpacing = 0.sp,
        )
}

/** Maps [BlustrokeType] onto the Material 3 roles the components read. */
fun blustrokeTypography(): Typography {
    val base = Typography()
    return base.copy(
        displayLarge = BlustrokeType.display,
        displayMedium = BlustrokeType.display,
        displaySmall = BlustrokeType.title,
        headlineLarge = BlustrokeType.title,
        headlineMedium = BlustrokeType.title,
        headlineSmall = BlustrokeType.rowTitle,
        titleLarge = BlustrokeType.title,
        titleMedium = BlustrokeType.rowTitle,
        titleSmall = BlustrokeType.label,
        bodyLarge = BlustrokeType.body,
        bodyMedium = BlustrokeType.body,
        bodySmall = BlustrokeType.caption,
        labelLarge = BlustrokeType.label,
        labelMedium = BlustrokeType.label,
        labelSmall = BlustrokeType.micro,
    )
}
