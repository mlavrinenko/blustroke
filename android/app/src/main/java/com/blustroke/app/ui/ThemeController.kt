package com.blustroke.app.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * The observable theme selection the activity builds once and the shell reads.
 *
 * The constructor reads [ThemePrefs] synchronously, so the first composition is
 * already in the chosen scheme. Every setter writes through to the store.
 */
class ThemeController(
    context: Context,
) {
    private val prefs = ThemePrefs(context)

    var mode by mutableStateOf(prefs.mode())
        private set

    var customBase by mutableStateOf(prefs.customBase())
        private set

    private var stored by mutableStateOf(prefs.customOverrides())

    /** Parsed overrides; a token with a malformed value is simply absent. */
    val customOverrides: Map<String, Color>
        get() = stored.mapNotNull { (key, hex) -> parseHexColor(hex)?.let { key to it } }.toMap()

    /** Raw hex values, for the custom editor's text fields. */
    val customHex: Map<String, String> get() = stored

    fun selectMode(next: ThemeMode) {
        mode = next
        prefs.setMode(next)
    }

    fun selectCustomBase(base: ThemeMode) {
        customBase = base
        prefs.setCustomBase(base)
    }

    fun setCustomOverride(
        key: String,
        hex: String,
    ) {
        if (parseHexColor(hex) == null) return
        stored = stored + (key to hex)
        prefs.setCustomOverride(key, hex)
    }

    fun clearCustom() {
        stored = emptyMap()
        prefs.clearCustom()
    }
}
