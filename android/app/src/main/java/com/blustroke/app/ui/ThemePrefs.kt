package com.blustroke.app.ui

import android.content.Context
import com.blustroke.app.R

/**
 * The appearance choices: the two schemes, [SYSTEM] to follow the phone's own
 * night setting, and [CUSTOM], which inherits from one of the two bases.
 */
enum class ThemeMode(
    val key: String,
    val labelRes: Int,
) {
    LIGHT("light", R.string.theme_light),
    DARK("dark", R.string.theme_dark),
    SYSTEM("system", R.string.theme_system),
    CUSTOM("custom", R.string.theme_custom),
    ;

    companion object {
        /**
         * Unknown or absent values fall back to [SYSTEM]: a fresh install meets
         * the phone's own choice, and only an explicit pick overrides it.
         */
        fun fromKey(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: SYSTEM

        /**
         * The custom palette's base is one of the two schemes, never [SYSTEM]
         * or [CUSTOM]; an absent value falls back to light.
         */
        fun baseFromKey(key: String?): ThemeMode = if (key == DARK.key) DARK else LIGHT
    }
}

/**
 * Persists the theme mode, the custom palette's base and its token overrides.
 *
 * Reads are synchronous: the activity builds the store before its first
 * composition, so the first frame already carries the right colours and there
 * is no flash of the launch theme.
 */
class ThemePrefs(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("blustroke", Context.MODE_PRIVATE)

    fun mode(): ThemeMode = ThemeMode.fromKey(prefs.getString(KEY_MODE, null))

    fun setMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_MODE, mode.key).apply()
    }

    fun customBase(): ThemeMode =
        when (mode()) {
            ThemeMode.LIGHT -> ThemeMode.LIGHT
            else -> ThemeMode.baseFromKey(prefs.getString(KEY_CUSTOM_BASE, null))
        }

    fun setCustomBase(base: ThemeMode) {
        prefs.edit().putString(KEY_CUSTOM_BASE, base.key).apply()
    }

    /** The persisted overrides, as `token -> #RRGGBB`; malformed entries dropped. */
    fun customOverrides(): Map<String, String> =
        BlustrokeColors.customKeys
            .mapNotNull { key ->
                prefs
                    .getString(customKey(key), null)
                    ?.takeIf { parseHexColor(it) != null }
                    ?.let { key to it }
            }.toMap()

    fun setCustomOverride(
        key: String,
        hex: String,
    ) {
        prefs.edit().putString(customKey(key), hex).apply()
    }

    fun clearCustom() {
        val edit = prefs.edit()
        for (key in BlustrokeColors.customKeys) {
            edit.remove(customKey(key))
        }
        edit.apply()
    }

    private companion object {
        const val KEY_MODE = "theme_mode"
        const val KEY_CUSTOM_BASE = "theme_custom_base"

        fun customKey(token: String) = "theme_custom_$token"
    }
}
