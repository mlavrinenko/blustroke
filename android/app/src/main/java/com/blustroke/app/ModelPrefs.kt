package com.blustroke.app

import android.content.Context

/**
 * Persists the global model choices across app restarts: which catalog entry
 * is the live recognizer and which offline entry re-recognizes each finished
 * segment. Neither belongs to a device — the Models screen binds the active
 * model to a device at activation time, and the second pass is a mode the user
 * turns on and off there.
 */
interface ModelChoice {
    fun activeId(): String?

    fun setActiveId(id: String?)

    fun secondPassId(): String?

    fun setSecondPassId(id: String?)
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

    override fun secondPassId(): String? = prefs.getString(KEY_SECOND_PASS, null)

    override fun setSecondPassId(id: String?) {
        prefs.edit().putString(KEY_SECOND_PASS, id).apply()
    }

    private companion object {
        const val KEY_ACTIVE = "active_model"
        const val KEY_SECOND_PASS = "second_pass_model"
    }
}
