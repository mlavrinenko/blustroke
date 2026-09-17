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
 * [layouts] is the profile's ordered host-layout cycle and [switchChord] the
 * hotkey that moves along it. A segment the layout at [dongleIndex] — the table
 * the firmware ships, US — can type keeps the dongle-side snapshot and its
 * heal-after-drop; anything else is planned here, across the cycle, and sent as
 * key presses with `SwitchLayout` between runs. The tracker survives segments:
 * [currentIndex] is passed into the planner and the index it returns is kept.
 *
 * [protocolVersion] reports the linked dongle's version; a chord whose
 * modifier byte it cannot decode is refused and reported instead of sent.
 */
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

    /**
     * The already-typed prefix of the current recognizer utterance, non-empty
     * only after an oversized segment was split. Later [update]s of the same
     * utterance strip it, so the head is typed once and only the remainder is
     * revised.
     */
    private var committedHead = ""

    /** The layout index the host is believed to be in; survives segments. */
    private var currentIndex = 0

    /** Whether this segment was planned as key presses rather than a snapshot. */
    private var segmentPlanned = false

    /**
     * Set when the link dropped with a planned segment still open. The planned
     * shadow is the phone's only record of what it pressed and cannot prove how
     * much landed, so the next update erases it and retypes the segment instead
     * of trusting it and typing only the correction.
     */
    private var unresolved = false

    /**
     * True while the last typed segment is still open for a second-pass
     * rewrite: its draft is the shadow, so a later [update] diffs the better
     * text against it and the dongle backspaces and retypes only the change.
     * A new non-empty segment supersedes the hold by committing first, so a
     * rewrite can never cross into the next utterance; an empty update is
     * ignored so trailing silence cannot erase the held draft.
     */
    private var awaitingRevision = false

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
        awaitingRevision = false
    }

    /** Sends [segment] as the current shadow when it differs from the last one. */
    fun update(segment: String) {
        if (!open) {
            return
        }
        if (awaitingRevision) {
            if (segment.isEmpty()) {
                // Silence after the endpoint: keep the draft held for its pass.
                return
            }
            // A new utterance has started; close the held segment, dropping
            // the rewrite, before typing from the boundary.
            commit()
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
            // The link dropped mid-segment: the host may hold any prefix of the
            // plan and the phone cannot know how much. Erase what it believes
            // landed and retype the segment, so a dropped link costs one phrase
            // rather than leaving a silent hole.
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
     * Keeps the segment [update] just typed open so a second pass may rewrite
     * it through the dongle's own diff. Nothing is sent; the draft stays the
     * shadow until [revise] replaces it or the next non-empty [update]
     * supersedes it.
     */
    fun holdRevision() {
        if (open) {
            awaitingRevision = true
        }
    }

    /** True while the last typed segment is still open for a rewrite. */
    fun revisionHeld(): Boolean = open && awaitingRevision

    /**
     * Replaces the held draft with [revised] through the existing snapshot
     * path and closes the segment with a `Reset`. Returns false, sending
     * nothing, when no rewrite is held: a newer utterance already took the
     * shadow, so the draft is the final text.
     */
    fun revise(revised: String): Boolean {
        if (!open || !awaitingRevision) {
            return false
        }
        // Clear the hold before updating, so the update diffs the rewrite
        // against the held draft instead of committing it away.
        awaitingRevision = false
        update(revised)
        commit()
        return true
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
     * Types [effective] by planning the correction from the last shadow across
     * the layout cycle and pressing the strokes, pressing [switchChord] between
     * runs. A character no listed layout can type is left out of the plan and
     * reported by code point, never mistyped; the shadow still advances so one
     * bad character does not stall the stream. The returned index is kept so
     * the next segment knows where the host was left.
     */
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

    /** Sends one press frame unless the dongle's version cannot decode its mods. */
    private fun sendStroke(
        mods: Mods,
        scancode: Int,
    ) {
        if (maySendMods(mods)) {
            sender.send(Frame.Key(mods, scancode))
        }
    }

    /**
     * Closes the current segment: clears the dongle's shadow so the next
     * [update] types from scratch, while the host keeps what was typed.
     */
    fun commit() {
        if (!open) {
            return
        }
        sender.send(Frame.Reset)
        shadow = ""
        committedHead = ""
        segmentPlanned = false
        unresolved = false
        awaitingRevision = false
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
            segmentPlanned = false
            unresolved = false
            awaitingRevision = false
        }
    }

    /**
     * Deletes the current segment on the host, leaving earlier committed text
     * alone, and forgets the shadow so the next [update] types from the
     * boundary rather than the deleted words.
     *
     * A snapshot the dongle holds is erased by an empty snapshot, so the
     * dongle's own diff backspaces exactly what it typed; a segment planned
     * here as key presses has no dongle-side shadow, so its backspaces are
     * planned and pressed explicitly. Either way a `Reset` closes the segment.
     * When a write fails part-way the shadow is forgotten, never left claiming
     * text the dongle may no longer hold, so the next [update] re-sends the
     * whole segment and heals; the failure is rethrown for the caller to report.
     */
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
            awaitingRevision = false
            throw t
        }
        shadow = ""
        committedHead = ""
        segmentPlanned = false
        unresolved = false
        awaitingRevision = false
    }

    /**
     * Recovers a planned segment after a dropped link: backs out the strokes the
     * phone believes landed and forgets the shadow, so the same [update] types
     * the segment again from the boundary. Leaves earlier committed text alone
     * and does not touch a snapshot, which heals by resending itself. The
     * unresolved flag stays set if a write fails, so the next reconnect retries.
     */
    private fun recover() {
        val believed = shadow ?: ""
        if (segmentPlanned && believed.isNotEmpty()) {
            erasePlanned()
        }
        shadow = ""
        segmentPlanned = false
        unresolved = false
        awaitingRevision = false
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

    /**
     * Erases a snapshot segment: the dongle backspaces its own shadow on an
     * empty snapshot, and the committed head it already Reset away is
     * backspaced from the host directly.
     */
    private fun eraseSnapshot() {
        sender.send(Frame.Text(""))
        repeat(committedHead.codePointCount(0, committedHead.length)) {
            sendStroke(Mods.NONE, BACKSPACE)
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
        awaitingRevision = false
    }

    /**
     * Marks the last segment for recovery after the link dropped, without
     * touching the dongle. A snapshot is a full statement of the text, so
     * forgetting it forces the resend the dongle needs to heal. A planned
     * segment has no such snapshot, so its shadow is kept but flagged: the next
     * [update] backs the believed strokes out and retypes the segment instead of
     * trusting the plan landed and typing only the correction.
     */
    fun invalidate() {
        // A held draft is dropped with the link: after a reconnect the dongle's
        // own shadow is unproven, so retyping a rewrite there could duplicate
        // text rather than correct it.
        awaitingRevision = false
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
