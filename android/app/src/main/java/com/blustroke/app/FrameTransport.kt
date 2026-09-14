package com.blustroke.app

import com.blustroke.proto.Frame
import com.blustroke.proto.Layout
import com.blustroke.proto.MAX_TEXT_LEN
import com.blustroke.proto.Mods
import com.blustroke.proto.Stroke
import com.blustroke.proto.UnknownChar
import com.blustroke.proto.UsEnglish
import com.blustroke.proto.plan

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
class FrameTransport(
    private val raw: RawTransport,
) : FrameSender {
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
 * Segments, not whole transcripts, flow through here. The dongle holds one
 * segment and types the correction to each [update]; [start] and [commit] clear
 * that shadow with a `Reset` without touching text already on the host, so a
 * later segment is typed forward instead of replacing an earlier one. [stop]
 * releases every key.
 *
 * A segment is one recognizer utterance, kept well under [MAX_TEXT_LEN] by the
 * endpoint config. If a pathological one still overruns a frame, [update]
 * commits the longest fitting word-aligned prefix and keeps revising only the
 * remainder — never truncates — and reports it through [onError].
 *
 * The active [layout] decides where the correction is computed. When
 * [dongleKnowsLayout] — US, the one table the firmware ships — the dongle keeps
 * its own shadow and heals a snapshot after a dropped link; any other layout is
 * planned here, on the phone, and sent as key presses.
 *
 * [protocolVersion] reports the linked dongle's version; a chord whose
 * modifier byte it cannot decode is refused and reported instead of sent.
 */
class LinkSession(
    private val sender: FrameSender,
    private val knownKey: (Int) -> Boolean,
    private val onError: (String) -> Unit = {},
    private val layout: Layout = UsEnglish,
    private val protocolVersion: () -> Int = { 0 },
    // Whether the dongle's own table covers `layout`, so a snapshot frame can
    // stand in for a plan. The firmware ships the US table, so that is the
    // default; the app passes what its generated catalog resolved.
    private val dongleKnowsLayout: Boolean = layout === UsEnglish,
) {
    private var open = false
    private var shadow: String? = null

    /**
     * The already-typed prefix of the current recognizer utterance, non-empty
     * only after an oversized segment was split. Later [update]s of the same
     * utterance strip it, so the head is typed once and only the remainder is
     * revised.
     */
    private var committedHead = ""

    /** Opens a session: clears the dongle's shadow and sends no text yet. */
    fun start() {
        if (open) {
            return
        }
        sender.send(Frame.Reset)
        open = true
        shadow = ""
        committedHead = ""
    }

    /** Sends [segment] as the current shadow when it differs from the last one. */
    fun update(segment: String) {
        if (!open) {
            return
        }
        val effective =
            if (committedHead.isNotEmpty() && segment.startsWith(committedHead)) {
                segment.substring(committedHead.length)
            } else {
                // The recognizer rewrote text already committed; start a fresh
                // shadow rather than diffing an unrelated one.
                if (committedHead.isNotEmpty()) {
                    onError("segment no longer starts with the committed prefix; resending it")
                    committedHead = ""
                }
                segment
            }
        if (effective == shadow) {
            return
        }
        if (dongleKnowsLayout) {
            sendSnapshot(effective)
        } else {
            sendPlan(effective)
        }
    }

    /**
     * Sends a whole snapshot; the dongle diffs it against its own shadow.
     */
    private fun sendSnapshot(effective: String) {
        val bytes = effective.toByteArray(Charsets.UTF_8).size
        if (bytes <= MAX_TEXT_LEN) {
            sender.send(Frame.Text(effective))
            shadow = effective
            return
        }
        onError("segment of $bytes bytes exceeds $MAX_TEXT_LEN; splitting at word boundaries")
        var remaining = effective
        while (remaining.toByteArray(Charsets.UTF_8).size > MAX_TEXT_LEN) {
            val head = headWithinLimit(remaining)
            sender.send(Frame.Text(head))
            sender.send(Frame.Reset)
            committedHead += head
            remaining = remaining.substring(head.length)
        }
        if (remaining.isNotEmpty()) {
            sender.send(Frame.Text(remaining))
        }
        shadow = remaining
    }

    /**
     * Types [effective] by planning the correction from the last shadow on the
     * phone and pressing the strokes. A character the layout cannot type is
     * left out of the plan and reported by code point, never mistyped; the
     * shadow still advances so one bad character does not stall the stream.
     */
    private fun sendPlan(effective: String) {
        val previous = shadow ?: ""
        val typed = StringBuilder(effective.length)
        effective.codePoints().forEach { code ->
            try {
                layout.strokesFor(code)
                typed.appendCodePoint(code)
            } catch (_: UnknownChar) {
                onError("no stroke mapping for U+${code.toString(16).uppercase()}; skipped")
            }
        }
        val target = typed.toString()
        plan(previous, target, layout) { stroke ->
            when (stroke) {
                is Stroke.Key -> {
                    if (maySendMods(stroke.mods)) {
                        sender.send(Frame.Key(stroke.mods, stroke.scancode))
                    }
                }

                is Stroke.SwitchLayout -> {
                    onError("layout switch key 0x${stroke.scancode.toString(16)} is not supported")
                }
            }
        }
        shadow = target
    }

    /**
     * Closes the current segment: clears the dongle's shadow so the next
     * [update] types from scratch, while the host keeps what was typed.
     */
    fun commit() {
        if (!open) {
            return
        }
        if (dongleKnowsLayout) {
            sender.send(Frame.Reset)
        }
        shadow = ""
        committedHead = ""
    }

    /**
     * Abandons the current segment for the Clear control: releases every held
     * key and then resets the shadow, so a half-typed utterance is dropped
     * without stopping dictation. Keeps the session open when it was, so later
     * [update]s type from scratch. Works before [start] too, for the screen's
     * own transient session while the service is idle.
     */
    fun clear() {
        sender.send(Frame.ReleaseAll)
        sender.send(Frame.Reset)
        if (open) {
            shadow = ""
            committedHead = ""
        }
    }

    /**
     * Sends one key chord: `mods` held while `scancode` is pressed. The dongle
     * presses and releases it without changing its typing shadow, so this never
     * disturbs the current segment. Returns false, without sending, when no
     * session is open or [knownKey] refuses the usage.
     */
    fun sendChord(
        mods: Mods,
        scancode: Int,
    ): Boolean {
        if (!open) {
            return false
        }
        if (!knownKey(scancode)) {
            onError("refusing key 0x${scancode.toString(16)}: not in the key registry")
            return false
        }
        if (!maySendMods(mods)) {
            return false
        }
        sender.send(Frame.Key(mods, scancode))
        return true
    }

    /**
     * Whether the dongle can decode [mods]' byte. Refuses and reports the bits
     * it cannot, so a chord never leaves for firmware that would lose framing
     * on it.
     */
    private fun maySendMods(mods: Mods): Boolean {
        val version = protocolVersion()
        val unsupported = unsupportedModifierBits(mods, version)
        if (unsupported == 0) {
            return true
        }
        onError(
            "dongle protocol v$version cannot send modifier bits 0x${unsupported.toString(16)}; " +
                "flash the dongle",
        )
        return false
    }

    /** Closes the session, releasing every key the dongle holds. */
    fun stop() {
        if (!open) {
            return
        }
        sender.send(Frame.ReleaseAll)
        open = false
        shadow = null
        committedHead = ""
    }

    /**
     * Forgets the last segment without touching the dongle, so the next
     * [update] resends the current text. Call when the link dropped: the
     * dongle's shadow survives in RAM, but the phone cannot know how much of
     * the last frame landed.
     */
    fun invalidate() {
        // A snapshot is a full statement of the text, so forgetting it forces
        // the resend the dongle needs to heal. A plan has no such snapshot:
        // the shadow is the only record of what was pressed, so it stays and
        // the next plan corrects from there instead of duplicating the tail.
        if (dongleKnowsLayout) {
            shadow = null
        }
    }

    private companion object {
        /**
         * The longest prefix of [segment] that fits one frame, cut back to the
         * last space so a word is not split. Falls back to the last whole
         * character boundary when there is no space.
         */
        fun headWithinLimit(segment: String): String {
            var used = 0
            var end = 0
            for (ch in segment) {
                val n = utf8Length(ch)
                if (used + n > MAX_TEXT_LEN) {
                    break
                }
                used += n
                end++
            }
            if (end in 1 until segment.length && Character.isHighSurrogate(segment[end - 1])) {
                end--
            }
            val prefix = segment.substring(0, end)
            val space = prefix.lastIndexOf(' ')
            return if (space > 0) prefix.substring(0, space + 1) else prefix
        }

        /** UTF-8 length of [ch], over-counting a surrogate pair at worst. */
        fun utf8Length(ch: Char): Int =
            when {
                ch.code < 0x80 -> 1
                ch.code < 0x800 -> 2
                else -> 3
            }
    }
}

/** The dongle refused a write because this peer is not bonded and encrypted. */
class AuthRequiredException : Exception("dongle requires a bonded, encrypted peer")
