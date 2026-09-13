package com.blustroke.app

/**
 * How the BLE link to the dongle currently stands.
 *
 * The dongle accepts a GATT write only from a bonded, encrypted peer, and its
 * pairing window opens only while SW1 is held, so a refusal is a user action,
 * not a fault: [Pairing] tells the screen to ask for the button.
 */
sealed class LinkState {
    /** Nothing tried yet. */
    data object Idle : LinkState()

    /** Scanning for the dongle's service UUID. */
    data object Scanning : LinkState()

    /** Found the dongle; connecting and discovering its GATT table. */
    data object Connecting : LinkState()

    /** Connected and ready to write. [bonded] mirrors the OS bond state. */
    data class Linked(
        val bonded: Boolean,
        val protocolVersion: Int = 0,
    ) : LinkState()

    /** A write was refused; the pairing window is closed. */
    data class Pairing(
        val detail: String,
    ) : LinkState()

    /** The link could not be established or write failed. */
    data class Failed(
        val message: String,
    ) : LinkState()
}
