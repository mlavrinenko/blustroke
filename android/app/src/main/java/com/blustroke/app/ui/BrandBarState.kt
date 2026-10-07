package com.blustroke.app.ui

// The pure brand-bar model-line state: what the single visible line carries
// and what a tap reveals. No Compose or Android types, so the JVM tests pin
// the rules without Robolectric.

/** One render of the brand bar's model line. */
data class BrandBarState(
    /** The one-line summary under the mark: the live model. */
    val line: String,
    /** The full name a tap reveals; null when nothing is set. */
    val tooltip: String?,
)

/**
 * Maps the resolved model name to what the bar draws. The line ellipsizes;
 * the tooltip carries the same name unclipped, so one the ellipsis hides
 * stays reachable.
 */
fun brandBarState(active: String?): BrandBarState {
    val names = listOfNotNull(active)
    return BrandBarState(
        line = names.joinToString(" & "),
        tooltip = names.takeIf { it.isNotEmpty() }?.joinToString("\n"),
    )
}
