package com.blustroke.app

import com.blustroke.app.ui.UiText

/**
 * How the BLE link to the dongle currently stands.
 *
 * The dongle is the only authority on pairing. [Linked] means it reported
 * `Bonded` on its pairing characteristic and served a probe write, so this is
 * the only state that says the two sides agree. An unpaired dongle parks in
 * [NeedsPairing] with the dongle's own [PairingStatus]; the Pair flow then
 * moves through [AwaitingWindow] and [Pairing] while SW1 is pressed.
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

    /**
     * Connected and readable, but the dongle will not serve this phone's
     * writes: it holds no bond, another device's bond, or a pairing that
     * stored nothing.
     */
    data class NeedsPairing(
        val status: PairingStatus,
        val protocolVersion: Int = 0,
    ) : LinkState()

    /** The Pair flow is armed; waiting for SW1 to open the window. */
    data object AwaitingWindow : LinkState()

    /**
     * SW1 opened the window; the phone's confirmation finishes the pairing.
     * [windowOpenedAt] is `SystemClock.elapsedRealtime()` when the open state
     * was seen, so the screen can count the window down.
     */
    data class Pairing(
        val windowOpenedAt: Long = 0L,
    ) : LinkState()

    /**
     * The link could not be established or a pairing failed. [hint] is the
     * next action when there is one (hold SW1, remove the phone's record in
     * Bluetooth settings); the screen shows it under [error].
     */
    data class Failed(
        val error: UiText,
        val hint: UiText? = null,
        val action: FailedAction? = null,
    ) : LinkState()
}
