package com.blustroke.app

import com.blustroke.app.ui.UiText

/**
 * How the BLE link to the dongle currently stands.
 */
sealed class LinkState {
    /** A next action a failure can offer beyond retrying. */
    enum class FailedAction { BLUETOOTH_SETTINGS, }

    /** Nothing tried yet. */
    data object Idle : LinkState()

    /** Scanning for the dongle's service UUID. */
    data object Scanning : LinkState()

    /** Found the dongle; connecting and discovering its GATT table. */
    data object Connecting : LinkState()

    /** Connected, bonded and encrypted; writes are served. */
    data class Linked(
        val protocolVersion: Int = 0,
    ) : LinkState()

    data class NeedsPairing(
        val status: PairingStatus,
        val protocolVersion: Int = 0,
    ) : LinkState()

    /** The Pair flow is armed; waiting for SW1 to open the window. */
    data object AwaitingWindow : LinkState()

    data class Pairing(
        val windowOpenedAt: Long = 0L,
    ) : LinkState()

    data class Failed(
        val error: UiText,
        val hint: UiText? = null,
        val action: FailedAction? = null,
    ) : LinkState()
}
