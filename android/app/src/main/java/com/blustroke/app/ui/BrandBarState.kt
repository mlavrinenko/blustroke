package com.blustroke.app.ui

// The pure brand-bar model-line state: what the single visible line carries,
// what a tap reveals and whether the second-pass badge shows. No Compose or
// Android types, so the JVM tests pin the rules without Robolectric.

/** One render of the brand bar's model line. */
data class BrandBarState(
    /** The one-line summary under the mark: the live model, then the second pass. */
    val line: String,
    /** The full names a tap reveals, one per line; null when nothing is set. */
    val tooltip: String?,
    /** Whether the `x2` badge fills the gutter under the mark. */
    val secondPassBadge: Boolean,
)

/**
 * Maps the two resolved model names to what the bar draws. The line joins them
 * with `&` on one ellipsized line; the tooltip carries the same names
 * unclipped, one per line, so a second pass the ellipsis hides stays
 * reachable. The badge is driven by the second pass alone, so the mode is
 * legible even when its name is not.
 */
fun brandBarState(
    active: String?,
    secondPass: String?,
): BrandBarState {
    val names = listOfNotNull(active, secondPass)
    return BrandBarState(
        line = names.joinToString(" & "),
        tooltip = names.takeIf { it.isNotEmpty() }?.joinToString("\n"),
        secondPassBadge = secondPass != null,
    )
}
