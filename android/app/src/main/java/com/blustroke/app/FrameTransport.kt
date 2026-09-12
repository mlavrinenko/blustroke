package com.blustroke.app

import com.blustroke.proto.Frame
import com.blustroke.proto.MAX_TEXT_LEN

/**
 * One ATT write target. [write] must block until the peer acknowledges the
 * payload (a GATT write with response) or the attempt fails, so successive
 * calls serialize and a frame's chunks stay in order.
 */
fun interface RawTransport {
    /**
     * Writes one ATT-sized payload, blocking until it is acknowledged.
     *
     * @throws java.io.IOException if the payload cannot be written.
     * @throws AuthRequiredException if the peer refuses for lack of a bond.
     */
    fun write(bytes: ByteArray)
}

/**
 * Sends whole encoded proto frames somewhere; the pairing-aware link implements
 * this so a session frames through one place.
 */
fun interface FrameSender {
    /** Encodes and sends [frame]. */
    fun send(frame: Frame)
}

/**
 * Splits encoded proto frames into ATT-sized payloads and writes them in order
 * through a [RawTransport].
 *
 * The dongle accumulates payloads across writes, so one logical frame may span
 * several. The size is the ATT default MTU (23) less the write-request header
 * (3); no MTU exchange is negotiated. This mirrors the Rust CLI's transport.
 */
class FrameTransport(private val raw: RawTransport) : FrameSender {
    /** Encodes [frame] and writes it as one or more payloads, in order. */
    override fun send(frame: Frame) {
        val encoded = ByteArray(frame.encodedLength())
        frame.encode(encoded)
        var offset = 0
        while (offset < encoded.size) {
            val end = minOf(offset + ATT_WRITE_PAYLOAD, encoded.size)
            raw.write(encoded.copyOfRange(offset, end))
            offset = end
        }
    }

    companion object {
        /** Largest payload a write request carries without an MTU exchange. */
        const val ATT_WRITE_PAYLOAD: Int = 20
    }
}

/**
 * The typing shadow for one dictation session.
 *
 * The dongle holds the full text and types the correction to each snapshot the
 * phone sends: [start] clears that shadow with one Reset, [update] sends a Text
 * frame whenever the displayed text changes, and [stop] releases every key.
 * Snapshots longer than [MAX_TEXT_LEN] are cut to their tail on a character
 * boundary, because the protocol carries one frame per shadow.
 */
class LinkSession(private val sender: FrameSender) {
    private var open = false
    private var shadow: String? = null

    /** Whether the last snapshot had to be cut to fit a frame. */
    var truncated: Boolean = false
        private set

    /** Opens a session: clears the dongle's shadow and sends no text yet. */
    fun start() {
        if (open) {
            return
        }
        sender.send(Frame.Reset)
        open = true
        shadow = ""
        truncated = false
    }

    /** Sends [text] as a snapshot when it differs from the last one sent. */
    fun update(text: String) {
        if (!open) {
            return
        }
        val snapshot = fit(text)
        if (snapshot == shadow) {
            return
        }
        sender.send(Frame.Text(snapshot))
        shadow = snapshot
    }

    /** Closes the session, releasing every key the dongle holds. */
    fun stop() {
        if (!open) {
            return
        }
        sender.send(Frame.ReleaseAll)
        open = false
        shadow = null
        truncated = false
    }

    /**
     * Forgets the last snapshot without touching the dongle, so the next
     * [update] resends the current text. Call when the link dropped: the
     * dongle's shadow survives in RAM, but the phone cannot know how much of
     * the last frame landed.
     */
    fun invalidate() {
        shadow = null
    }

    private fun fit(text: String): String {
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size <= MAX_TEXT_LEN) {
            truncated = false
            return text
        }
        val tail = bytes.copyOfRange(bytes.size - MAX_TEXT_LEN, bytes.size)
        var start = 0
        while (start < tail.size && (tail[start].toInt() and 0xC0) == 0x80) {
            start++
        }
        truncated = true
        return String(tail, start, tail.size - start, Charsets.UTF_8)
    }
}

/** The dongle refused a write because this peer is not bonded and encrypted. */
class AuthRequiredException : Exception("dongle requires a bonded, encrypted peer")
