package com.blustroke.app

import com.blustroke.proto.BACKSPACE
import com.blustroke.proto.Frame
import com.blustroke.proto.Layout
import com.blustroke.proto.MAX_TEXT_LEN
import com.blustroke.proto.Mods
import com.blustroke.proto.Stroke
import com.blustroke.proto.SwitchChord
import com.blustroke.proto.UnknownChar
import com.blustroke.proto.UsEnglish
import com.blustroke.proto.planRuns

/**
 * One ATT write target.
 */
fun interface RawTransport {
    fun write(bytes: ByteArray)
}

fun interface FrameSender {
    /** Encodes and sends [frame]. */
    fun send(frame: Frame)
}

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

class LinkSession(
    private val sender: FrameSender,
    private val knownKey: (Int) -> Boolean,
    private val onError: (String) -> Unit = {},
    private val layouts: List<Layout> = listOf(UsEnglish),
    private val switchChord: SwitchChord? = null,
    private val protocolVersion: () -> Int = { 0 },
    // The layout whose table the firmware ships, so a snapshot frame can stand
    // in for a plan. The firmware ships the US table, so a lone UsEnglish is
    // that layout; any other list must say which index it is, or -1 for none.
    private val dongleIndex: Int = if (layouts.size == 1 && layouts[0] === UsEnglish) 0 else -1,
) {
    private var open = false
    private var shadow: String? = null

    private var committedHead = ""

    /** The layout index the host is believed to be in; survives segments. */
    private var currentIndex = 0

    /** Whether this segment was planned as key presses rather than a snapshot. */
    private var segmentPlanned = false

    private var unresolved = false

    /** Opens a session: clears the dongle's shadow and sends no text yet. */
    fun start() {
        if (open) {
            return
        }
        sender.send(Frame.Reset)
        open = true
        shadow = ""
        committedHead = ""
        segmentPlanned = false
        unresolved = false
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
        if (unresolved) {
            recover()
        }
        if (effective == shadow) {
            return
        }
        val active = layouts[currentIndex.coerceIn(0, layouts.lastIndex)]
        if (!segmentPlanned && currentIndex == dongleIndex && active.canTypeAll(effective)) {
            sendSnapshot(effective)
        } else {
            sendPlanRuns(effective)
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

    private fun sendPlanRuns(effective: String) {
        val previous = shadow ?: ""
        val result =
            planRuns(
                previous,
                effective,
                layouts,
                currentIndex,
                switchChord,
                onUnknown = { code -> onError("no listed layout can type U+${code.toString(16).uppercase()}; skipped") },
            ) { stroke ->
                when (stroke) {
                    is Stroke.Key -> sendStroke(stroke.mods, stroke.scancode)
                    is Stroke.SwitchLayout -> sendStroke(stroke.mods, stroke.scancode)
                }
            }
        currentIndex = result.endIndex
        shadow = result.typed
        segmentPlanned = true
    }

    /** Sends one press frame unless the dongle's version cannot decode it. */
    private fun sendStroke(
        mods: Mods,
        scancode: Int,
    ) {
        if (!maySendMods(mods)) return
        if (scancode == 0 && !maySendModifierOnly()) return
        sender.send(Frame.Key(mods, scancode))
    }

    private fun maySendModifierOnly(): Boolean {
        val version = protocolVersion()
        if (modifierOnlySupported(version)) return true
        onError(
            "dongle protocol v$version cannot press a modifier-only hotkey; " +
                "download the latest firmware image and flash it with nrfdfu",
        )
        return false
    }

    fun commit() {
        if (!open) {
            return
        }
        sender.send(Frame.Reset)
        shadow = ""
        committedHead = ""
        segmentPlanned = false
        unresolved = false
    }

    fun clear() {
        sender.send(Frame.ReleaseAll)
        sender.send(Frame.Reset)
        if (open) {
            shadow = ""
            committedHead = ""
            segmentPlanned = false
            unresolved = false
        }
    }

    fun deleteSegment() {
        if (!open) {
            return
        }
        try {
            if (segmentPlanned) {
                erasePlanned()
            } else {
                eraseSnapshot()
            }
            sender.send(Frame.Reset)
        } catch (t: Throwable) {
            shadow = null
            committedHead = ""
            segmentPlanned = false
            throw t
        }
        shadow = ""
        committedHead = ""
        segmentPlanned = false
        unresolved = false
    }

    private fun recover() {
        val believed = shadow ?: ""
        if (segmentPlanned && believed.isNotEmpty()) {
            erasePlanned()
        }
        shadow = ""
        segmentPlanned = false
        unresolved = false
    }

    /** Backspaces a segment planned here, undoing the strokes it pressed. */
    private fun erasePlanned() {
        val typed = shadow ?: ""
        val result =
            planRuns(typed, "", layouts, currentIndex, switchChord) { stroke ->
                when (stroke) {
                    is Stroke.Key -> sendStroke(stroke.mods, stroke.scancode)
                    is Stroke.SwitchLayout -> sendStroke(stroke.mods, stroke.scancode)
                }
            }
        currentIndex = result.endIndex
    }

    private fun eraseSnapshot() {
        sender.send(Frame.Text(""))
        repeat(committedHead.codePointCount(0, committedHead.length)) {
            sendStroke(Mods.NONE, BACKSPACE)
        }
    }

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

    private fun maySendMods(mods: Mods): Boolean {
        val version = protocolVersion()
        val unsupported = unsupportedModifierBits(mods, version)
        if (unsupported == 0) {
            return true
        }
        onError(
            "dongle protocol v$version cannot send modifier bits 0x${unsupported.toString(16)}; " +
                "download the latest firmware image and flash it with nrfdfu",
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
        segmentPlanned = false
        unresolved = false
    }

    fun invalidate() {
        if (segmentPlanned) {
            unresolved = true
        } else {
            shadow = null
        }
    }

    private fun Layout.canTypeAll(text: String): Boolean =
        text.codePoints().allMatch { point ->
            try {
                strokesFor(point)
                true
            } catch (_: UnknownChar) {
                false
            }
        }

    private companion object {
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
