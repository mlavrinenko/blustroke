package com.blustroke.app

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

    /** SW1 opened the window; waiting for the phone and dongle to finish. */
    data object Pairing : LinkState()

    /** The link could not be established or a pairing failed. */
    data class Failed(
        val message: String,
    ) : LinkState()
}
