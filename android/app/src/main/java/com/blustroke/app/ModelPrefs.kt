package com.blustroke.app

import android.content.Context

/** Persists which catalog entry is active across app restarts. */
interface ModelChoice {
    fun activeId(): String?

    fun setActiveId(id: String?)
}

/** A [ModelChoice] over the app's default [android.content.SharedPreferences]. */
class ModelPrefs(
    context: Context,
) : ModelChoice {
    private val prefs = context.getSharedPreferences("blustroke", Context.MODE_PRIVATE)

    override fun activeId(): String? = prefs.getString(KEY_ACTIVE, null)

    override fun setActiveId(id: String?) {
        prefs.edit().putString(KEY_ACTIVE, id).apply()
    }

    private companion object {
        const val KEY_ACTIVE = "active_model"
    }
}
