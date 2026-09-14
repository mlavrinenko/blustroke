package com.blustroke.app.ui.settings

import com.blustroke.app.ui.BlustrokeColors

/** How the custom editor validates a token. */
enum class TokenRole {
    /** Read by a person; below [com.blustroke.app.ui.ColorContrast.TEXT_MIN_RATIO] is rejected. */
    TEXT,

    /** A non-text boundary such as the outline; below 3:1 is only warned. */
    BOUNDARY,

    /** A fill behind text or controls; its pair carries the contrast rule. */
    BACKGROUND,
}

/** One editable token: its key, label, role and the token it is read against. */
data class TokenRule(
    val key: String,
    val labelRes: Int,
    val role: TokenRole,
    val against: String? = null,
)

/**
 * The editor's token rules, keyed off [BlustrokeColors.customKeys] so the
 * editable set and its persistence keep one source of truth. Only the role and
 * the pairing are added here; a test asserts every custom key has a rule.
 */
object TokenRules {
    private val roles: Map<String, TokenRole> =
        mapOf(
            "surface" to TokenRole.BACKGROUND,
            "onSurface" to TokenRole.TEXT,
            "primary" to TokenRole.BACKGROUND,
            "onPrimary" to TokenRole.TEXT,
            "primaryContainer" to TokenRole.BACKGROUND,
            "onPrimaryContainer" to TokenRole.TEXT,
            "error" to TokenRole.BACKGROUND,
            "onError" to TokenRole.TEXT,
            "surfaceContainer" to TokenRole.BACKGROUND,
            "surfaceContainerHigh" to TokenRole.BACKGROUND,
            "onSurfaceVariant" to TokenRole.TEXT,
            "outline" to TokenRole.BOUNDARY,
        )

    private val against: Map<String, String> =
        mapOf(
            "onSurface" to "surface",
            "onPrimary" to "primary",
            "onPrimaryContainer" to "primaryContainer",
            "onError" to "error",
            "onSurfaceVariant" to "surfaceContainer",
            "outline" to "surface",
        )

    val all: List<TokenRule> =
        BlustrokeColors.customKeys.map { key ->
            TokenRule(
                key = key,
                labelRes = BlustrokeColors.customLabels.getValue(key),
                role = roles.getValue(key),
                against = against[key],
            )
        }

    /** The rule for [key], or null for a token the editor does not own. */
    fun forKey(key: String): TokenRule? = all.firstOrNull { it.key == key }
}
