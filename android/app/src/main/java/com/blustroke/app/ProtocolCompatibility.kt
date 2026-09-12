package com.blustroke.app

import com.blustroke.proto.Frame

/**
 * The dongle protocol version this app needs for its newest feature, the key
 * chord. Mirrors Rust `proto::PROTOCOL_VERSION`.
 */
const val REQUIRED_PROTOCOL_VERSION: Int = 1

/**
 * Whether a dongle reporting [version] supports the Send Enter / Ctrl+Enter
 * chord controls.
 *
 * Version 0 is the sentinel for firmware older than the version handshake: the
 * link, text and dictation still work, but the firmware drops the `0x06`-era
 * chord silently, so the controls are disabled and the screen names the fix.
 */
fun chordSupported(version: Int): Boolean = version >= REQUIRED_PROTOCOL_VERSION

/**
 * Reads the dongle's protocol version from the version characteristic's raw
 * bytes.
 *
 * A missing characteristic ([bytes] null), a short or undecodable value, or a
 * frame that is not a version all map to 0. This is the compatibility
 * decision's only input, so it never throws on a stale dongle.
 */
fun protocolVersionFrom(bytes: ByteArray?): Int {
    val decoded = runCatching { bytes?.let { Frame.decode(it) } }.getOrNull() ?: return 0
    return when (val frame = decoded.first) {
        is Frame.Version -> frame.version
        else -> 0
    }
}
