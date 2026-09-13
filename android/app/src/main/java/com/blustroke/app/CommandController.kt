package com.blustroke.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.blustroke.app.ui.keys.KeyRegistry

/**
 * The observable command list the activity builds once and the screens read.
 *
 * The constructor reads [CommandPrefs] synchronously, so the first composition
 * already has the stored commands. Every accepted edit writes through to the
 * store; a refused edit changes nothing. Validation resolves steps against
 * [registry], the one source of usage IDs.
 */
class CommandController(
    context: Context,
    private val registry: () -> KeyRegistry,
) {
    private val prefs = CommandPrefs(context)

    var store by mutableStateOf(prefs.load())
        private set

    /** Adds a validated command; returns the refusal, or null when saved. */
    fun add(
        trigger: String,
        steps: List<CommandStep>,
        usePreWord: Boolean = true,
        usePostWord: Boolean = true,
    ): CommandError? {
        val error = store.validate(registry(), trigger, steps, usePreWord, usePostWord)
        if (error != null) return error
        commit(store.add(registry(), trigger, steps, usePreWord, usePostWord))
        return null
    }

    /** Rewrites a validated command; returns the refusal, or null. */
    fun update(
        id: String,
        trigger: String,
        steps: List<CommandStep>,
        usePreWord: Boolean = true,
        usePostWord: Boolean = true,
    ): CommandError? {
        val error = store.validate(registry(), trigger, steps, usePreWord, usePostWord, exceptId = id)
        if (error != null) return error
        commit(store.update(registry(), id, trigger, steps, usePreWord, usePostWord))
        return null
    }

    /** Sets the global pre-word; returns the refusal, or null when saved. */
    fun setPreWord(value: String): CommandError? {
        if (!validCommandWord(value)) return CommandError.BAD_PRE_WORD
        commit(store.setPreWord(value))
        return null
    }

    /** Sets the global post-word; returns the refusal, or null when saved. */
    fun setPostWord(value: String): CommandError? {
        if (!validCommandWord(value)) return CommandError.BAD_POST_WORD
        commit(store.setPostWord(value))
        return null
    }

    /** Removes one command. */
    fun remove(id: String) {
        commit(store.remove(id))
    }

    /** Flips one command's enable flag. */
    fun setEnabled(
        id: String,
        enabled: Boolean,
    ) {
        commit(store.setEnabled(id, enabled))
    }

    private fun commit(next: CommandStore) {
        store = next
        prefs.save(next)
    }
}
