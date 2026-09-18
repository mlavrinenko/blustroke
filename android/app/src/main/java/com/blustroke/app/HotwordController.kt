package com.blustroke.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The active device's hotword list: the Settings editor reads it and every
 * accepted edit persists it and notifies the host, so a live session rebuilds
 * its recognizer with the new bias. A device switch reloads the list through
 * [refresh]; while no device is active the list is empty, because the store is
 * keyed by device id.
 */
class HotwordController(
    private val prefs: HotwordPrefs,
    private val onChanged: () -> Unit,
) {
    private var deviceId: String? = null

    var phrases by mutableStateOf<List<Hotword>>(emptyList())
        private set

    /** Points the controller at [deviceId] and loads its stored list. */
    fun refresh(deviceId: String?) {
        this.deviceId = deviceId
        phrases = deviceId?.let { prefs.load(it) }.orEmpty()
    }

    /** Adds a validated phrase; returns the refusal, or null when saved. */
    fun add(raw: String): HotwordError? {
        val error = hotwordProblem(raw, phrases)
        if (error != null) return error
        val hotword = parseHotword(raw) ?: return HotwordError.EMPTY
        commit(phrases + hotword)
        return null
    }

    /** Removes one phrase. */
    fun remove(hotword: Hotword) {
        val next = phrases.filterNot { it == hotword }
        if (next.size != phrases.size) commit(next)
    }

    /** Drops a deleted device's stored list; the host refreshes the active one. */
    fun forget(deviceId: String) {
        prefs.remove(deviceId)
    }

    private fun commit(next: List<Hotword>) {
        phrases = next
        deviceId?.let { prefs.save(it, next) }
        onChanged()
    }
}
