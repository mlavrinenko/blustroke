package com.blustroke.app

/**
 * The dongle's pairing state, mirroring Rust `proto::PairingState`.
 *
 * This is the app's only bond source. Android's `BluetoothDevice.bondState`
 * says only that the phone holds keys; a pairing the dongle was not bondable
 * for still leaves Android reporting "bonded" with no keys anywhere. The
 * dongle's own byte is derived from the same checks that gate its writes, so
 * it cannot disagree with what the link will accept.
 */
enum class PairingStatus(
    val byte: Int,
) {
    /** No stored bond and no attempt in progress. */
    UNBONDED(0x00),

    /** No stored bond; SW1 opened the fresh-pair window, so the central may
     * start pairing now. */
    WINDOW_OPEN(0x01),

    /** This phone is the stored bond, and the link is encrypted. */
    BONDED(0x02),

    /** This phone is the stored bond, but the link is not encrypted yet. */
    RESUME(0x03),

    /** A bond is stored, but for another device. */
    FOREIGN(0x04),

    /** A pairing completed with `bond: None`: the phone paired and the dongle
     * stored nothing. Android still reports this phone as bonded. */
    PAIRED_NO_BOND(0x05),

    /** A byte this build does not know; never treated as bonded. */
    UNKNOWN(-1),
    ;

    companion object {
        /** Parses a wire byte; unknown values become [UNKNOWN]. */
        fun fromByte(value: Int): PairingStatus = entries.firstOrNull { it.byte == value } ?: UNKNOWN
    }
}

/** The commands the app writes to the dongle's pairing-control characteristic. */
enum class PairingCommand(
    val byte: Int,
) {
    /** Refuse the next fresh-pair attempt. */
    DISARM(0x00),

    /** Ask the dongle to resume the stored bond on this link. */
    RESUME(0x01),

    /** Permit one fresh-pair attempt on the next SW1 press. */
    ARM(0x02),
    ;

    /** The wire byte. */
    val wire: Byte get() = byte.toByte()
}
