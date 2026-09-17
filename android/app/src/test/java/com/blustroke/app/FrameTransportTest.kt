package com.blustroke.app

import com.blustroke.app.ui.keys.KeyRegistry
import com.blustroke.proto.BACKSPACE
import com.blustroke.proto.ENTER
import com.blustroke.proto.Frame
import com.blustroke.proto.Layout
import com.blustroke.proto.MAX_TEXT_LEN
import com.blustroke.proto.Mods
import com.blustroke.proto.Stroke
import com.blustroke.proto.Strokes
import com.blustroke.proto.SwitchChord
import com.blustroke.proto.UnknownChar
import com.blustroke.proto.UsEnglish
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A non-US fixture for the plan path: the Russian letters the tests type, on
 * the physical keys the generated `ru` map uses. The shipped table lives in
 * `layouts.txt`; this pins the transport without loading an asset.
 */
private object RussianFixture : Layout {
    private val keys =
        mapOf(
            'а'.code to 0x09,
            'в'.code to 0x07,
            'д'.code to 0x0f,
            'е'.code to 0x17,
            'и'.code to 0x05,
            'к'.code to 0x15,
            'п'.code to 0x0a,
            'р'.code to 0x0b,
            'т'.code to 0x11,
            ' '.code to 0x2c,
        )

    override fun strokesFor(character: Int): Strokes {
        val scancode = keys[character] ?: throw UnknownChar(character)
        return Strokes(listOf(Stroke.Key(scancode, Mods.NONE)))
    }
}

class FrameTransportTest {
    /** A raw transport that records each payload it is handed, in order. */
    private class Recording : RawTransport {
        val writes = mutableListOf<ByteArray>()

        override fun write(bytes: ByteArray) {
            writes.add(bytes.copyOf())
        }

        fun joined(): ByteArray {
            val total = writes.sumOf { it.size }
            val out = ByteArray(total)
            var offset = 0
            for (chunk in writes) {
                chunk.copyInto(out, offset)
                offset += chunk.size
            }
            return out
        }
    }

    /** A sender that records whole frames, without the ATT chunking. */
    private class FrameRecorder : FrameSender {
        val frames = mutableListOf<Frame>()

        override fun send(frame: Frame) {
            frames.add(frame)
        }
    }

    /** A sender that drops the link on the [failAt]-th frame it is handed. */
    private class FailingSender(
        private val failAt: Int,
    ) : FrameSender {
        private val sent = mutableListOf<Frame>()
        private var count = 0

        override fun send(frame: Frame) {
            count++
            if (count == failAt) {
                throw IOException("link dropped")
            }
            sent.add(frame)
        }

        fun lastSent(): Frame? = sent.lastOrNull()
    }

    private fun encode(frame: Frame): ByteArray {
        val out = ByteArray(frame.encodedLength())
        frame.encode(out)
        return out
    }

    @Test
    fun keeps_a_short_frame_in_one_payload() {
        val recording = Recording()
        FrameTransport(recording).send(Frame.ReleaseAll)

        assertEquals(1, recording.writes.size)
        assertEquals(3, recording.writes.single().size)
        assertTrue(encode(Frame.ReleaseAll).contentEquals(recording.writes.single()))
    }

    @Test
    fun splits_a_long_frame_into_att_sized_payloads_in_order() {
        val text = "a".repeat(100)
        val recording = Recording()
        FrameTransport(recording).send(Frame.Text(text))

        val frame = encode(Frame.Text(text))
        // 103 bytes: five full 20-byte payloads and a 3-byte remainder.
        assertEquals(6, recording.writes.size)
        assertEquals(List(5) { 20 } + 3, recording.writes.map { it.size })
        assertTrue(frame.contentEquals(recording.joined()))

        val (decoded, consumed) = Frame.decode(recording.joined())
        assertEquals(Frame.Text(text), decoded)
        assertEquals(frame.size, consumed)
    }

    @Test
    fun a_chord_is_encoded_as_an_opcode_05_frame() {
        val recording = Recording()
        FrameTransport(recording).send(Frame.Key(Mods.CTRL, ENTER))

        assertEquals(1, recording.writes.size)
        assertTrue(
            byteArrayOf(0x03, 0x00, 0x05, 0x01, 0x28).contentEquals(recording.writes.single()),
        )
    }

    @Test
    fun send_chord_sends_a_key_frame_and_leaves_the_shadow_alone() {
        val sender = FrameRecorder()
        val session = LinkSession(sender, KeyRegistry()::containsUsage)
        session.start()
        session.update("hello")
        assertTrue(session.sendChord(Mods.CTRL, ENTER))
        session.update("hello")

        assertEquals(
            listOf(Frame.Reset, Frame.Text("hello"), Frame.Key(Mods.CTRL, ENTER)),
            sender.frames,
        )
    }

    @Test
    fun send_chord_refuses_a_key_outside_the_registry() {
        val sender = FrameRecorder()
        val errors = mutableListOf<String>()
        val session = LinkSession(sender, KeyRegistry()::containsUsage, onError = { errors.add(it) })
        session.start()

        assertFalse(session.sendChord(Mods.NONE, 0x00))
        assertFalse(session.sendChord(Mods.NONE, 0xe0))
        assertFalse(session.sendChord(Mods.NONE, 0x3e))

        assertEquals(listOf<Frame>(Frame.Reset), sender.frames)
        assertEquals(3, errors.size)
    }

    @Test
    fun send_chord_accepts_a_registry_entry() {
        val sender = FrameRecorder()
        val registry = KeyRegistry().add("F5", 0x3e, Mods.CTRL.bits)
        val session = LinkSession(sender, registry::containsUsage)
        session.start()

        assertTrue(session.sendChord(Mods.CTRL, 0x3e))

        assertEquals(
            listOf(Frame.Reset, Frame.Key(Mods.CTRL, 0x3e)),
            sender.frames,
        )
    }

    @Test
    fun start_sends_one_reset() {
        val sender = FrameRecorder()
        LinkSession(sender, { true }).start()

        assertEquals(listOf<Frame>(Frame.Reset), sender.frames)
    }

    @Test
    fun update_sends_text_only_when_the_segment_changes() {
        val sender = FrameRecorder()
        val session = LinkSession(sender, { true })
        session.start()
        session.update("hello")
        session.update("hello")
        session.update("hello world")

        assertEquals(
            listOf(Frame.Reset, Frame.Text("hello"), Frame.Text("hello world")),
            sender.frames,
        )
    }

    @Test
    fun commit_sends_reset_and_clears_the_shadow() {
        val sender = FrameRecorder()
        val session = LinkSession(sender, { true })
        session.start()
        session.update("hello")
        session.commit()
        session.update("hello")

        assertEquals(
            listOf(Frame.Reset, Frame.Text("hello"), Frame.Reset, Frame.Text("hello")),
            sender.frames,
        )
    }

    @Test
    fun clear_releases_then_resets_and_keeps_the_session_open() {
        val sender = FrameRecorder()
        val session = LinkSession(sender, { true })
        session.start()
        session.update("abandoned utterance")
        sender.frames.clear()

        session.clear()
        session.update("fresh")

        assertEquals(
            listOf(Frame.ReleaseAll, Frame.Reset, Frame.Text("fresh")),
            sender.frames,
        )
    }

    @Test
    fun clear_before_start_still_releases_and_resets() {
        val sender = FrameRecorder()
        LinkSession(sender, { true }).clear()

        assertEquals(listOf(Frame.ReleaseAll, Frame.Reset), sender.frames)
    }

    @Test
    fun `a held draft is rewritten in place and closed`() {
        val sender = FrameRecorder()
        val session = LinkSession(sender, { true })
        session.start()
        session.update("hello wrold")
        session.holdRevision()
        assertTrue(session.revisionHeld())
        sender.frames.clear()

        assertTrue(session.revise("hello world"))

        assertEquals(listOf(Frame.Text("hello world"), Frame.Reset), sender.frames)
        assertFalse(session.revisionHeld())
    }

    @Test
    fun `an empty update while held keeps the draft`() {
        val sender = FrameRecorder()
        val session = LinkSession(sender, { true })
        session.start()
        session.update("hello")
        session.holdRevision()
        sender.frames.clear()

        session.update("")

        assertEquals(listOf<Frame>(), sender.frames)
        assertTrue(session.revisionHeld())
    }

    @Test
    fun `a new utterance commits the draft and drops the rewrite`() {
        val sender = FrameRecorder()
        val session = LinkSession(sender, { true })
        session.start()
        session.update("first")
        session.holdRevision()
        sender.frames.clear()

        session.update("second")

        assertEquals(listOf(Frame.Reset, Frame.Text("second")), sender.frames)
        assertFalse(session.revisionHeld())
        assertFalse(session.revise("first corrected"))
        assertEquals(listOf(Frame.Reset, Frame.Text("second")), sender.frames)
    }

    @Test
    fun `a revise with no hold sends nothing`() {
        val sender = FrameRecorder()
        val session = LinkSession(sender, { true })
        session.start()
        session.update("draft")
        sender.frames.clear()

        assertFalse(session.revise("better"))

        assertEquals(listOf<Frame>(), sender.frames)
    }

    @Test
    fun `commit and a dropped link both drop the hold`() {
        val sender = FrameRecorder()
        val session = LinkSession(sender, { true })
        session.start()
        session.update("draft")
        session.holdRevision()
        session.commit()
        sender.frames.clear()

        assertFalse(session.revisionHeld())
        assertFalse(session.revise("better"))
        assertEquals(listOf<Frame>(), sender.frames)

        session.update("second draft")
        session.holdRevision()
        sender.frames.clear()

        session.invalidate()

        assertFalse(session.revisionHeld())
        assertFalse(session.revise("second best"))
        assertEquals(listOf<Frame>(), sender.frames)
    }

    @Test
    fun `delete on the US snapshot path erases only the current segment`() {
        val sender = FrameRecorder()
        val session = LinkSession(sender, { true }, layouts = listOf(UsEnglish))
        session.start()
        session.update("earlier ")
        session.commit()
        session.update("world")

        session.deleteSegment()

        assertEquals(listOf<Frame>(Frame.Text(""), Frame.Reset), sender.frames.takeLast(2))
        assertEquals("earlier ", hostAfter(sender.frames))

        // The next utterance types from the boundary, not the deleted words.
        session.update("again")
        assertEquals("earlier again", hostAfter(sender.frames))
    }

    @Test
    fun `delete on the non-US path backspaces the planned strokes and resets`() {
        val sender = FrameRecorder()
        val session = LinkSession(sender, { true }, layouts = listOf(RussianFixture))
        session.start()
        session.update("привет")
        sender.frames.clear()

        session.deleteSegment()

        assertEquals(
            List(6) { Frame.Key(Mods.NONE, BACKSPACE) } + Frame.Reset,
            sender.frames,
        )

        // The next utterance plans from the boundary, with nothing retyped.
        session.update("да")
        assertEquals(
            listOf(Frame.Key(Mods.NONE, 0x0f), Frame.Key(Mods.NONE, 0x09)),
            sender.frames.takeLast(2),
        )
    }

    @Test
    fun `delete also backspaces an oversized segment's committed head`() {
        val sender = FrameRecorder()
        val session = LinkSession(sender, { true }, layouts = listOf(UsEnglish))
        session.start()
        val segment = "alpha ".repeat(200).trim()
        assertTrue(segment.length > MAX_TEXT_LEN)

        session.update(segment)
        session.deleteSegment()

        assertEquals("", hostAfter(sender.frames))
    }

    @Test
    fun `a failed delete forgets the shadow so the next snapshot heals`() {
        // The delete's empty snapshot lands; the Reset that closes it fails.
        val sender = FailingSender(failAt = 4)
        val session = LinkSession(sender, { true }, layouts = listOf(UsEnglish))
        session.start()
        session.update("hello")

        assertFailsWith<IOException> { session.deleteSegment() }

        // The stale shadow is forgotten, so the next update re-sends the whole
        // text instead of diffing against a shadow the dongle may not hold.
        session.update("hello")
        assertEquals(Frame.Text("hello"), sender.lastSent())
    }

    @Test
    fun ignores_updates_before_start_and_after_stop() {
        val sender = FrameRecorder()
        val session = LinkSession(sender, { true })
        session.update("before")
        session.start()
        session.stop()
        session.update("after")

        assertEquals(listOf(Frame.Reset, Frame.ReleaseAll), sender.frames)
    }

    @Test
    fun a_long_transcript_types_forward_without_dropping_a_sent_prefix() {
        val sender = FrameRecorder()
        val session = LinkSession(sender, { true })
        session.start()
        val segments = (1..40).map { "segment$it lorem ipsum dolor sit amet" }
        for ((i, segment) in segments.withIndex()) {
            // Grow the partial within the segment as the recognizer revises it,
            // with the space that separates it from the committed text.
            val typed = if (i == 0) segment else " $segment"
            for (end in 1..typed.length) {
                session.update(typed.substring(0, end))
            }
            session.commit()
        }
        session.stop()

        val transcript = segments.joinToString(" ")
        assertTrue(transcript.toByteArray(Charsets.UTF_8).size > MAX_TEXT_LEN)

        val texts = sender.frames.filterIsInstance<Frame.Text>()
        assertTrue(texts.isNotEmpty())
        assertTrue(texts.all { it.text.toByteArray(Charsets.UTF_8).size <= MAX_TEXT_LEN })
        // A Reset closes every segment and the only opening Reset; nothing else.
        assertEquals(segments.size + 1, sender.frames.count { it == Frame.Reset })
        assertEquals(Frame.ReleaseAll, sender.frames.last())
        // The dongle's shadow is never handed a tail window: replaying the diff
        // types exactly the transcript and never drops a committed prefix.
        assertEquals(transcript, simulate(sender.frames, transcript))
    }

    @Test
    fun an_oversized_segment_is_split_at_a_word_boundary_not_truncated() {
        val sender = FrameRecorder()
        val errors = mutableListOf<String>()
        val session = LinkSession(sender, { true }, onError = { errors.add(it) })
        session.start()
        val segment = "alpha ".repeat(200).trim()
        assertTrue(segment.toByteArray(Charsets.UTF_8).size > MAX_TEXT_LEN)

        session.update(segment)

        assertEquals(1, errors.size)
        val texts = sender.frames.filterIsInstance<Frame.Text>()
        assertEquals(2, texts.size)
        assertTrue(texts[0].text.toByteArray(Charsets.UTF_8).size <= MAX_TEXT_LEN)
        assertEquals(segment, texts.joinToString("") { it.text })
        // The two halves are separated by a Reset so neither overruns a frame.
        assertEquals(Frame.Reset, sender.frames[sender.frames.size - 2])
        assertEquals(segment, simulate(sender.frames, segment))
    }

    @Test
    fun an_oversized_segment_over_two_frames_still_fits_every_frame() {
        val sender = FrameRecorder()
        val session = LinkSession(sender, { true })
        session.start()
        val segment = "alpha ".repeat(700).trim()
        assertTrue(segment.toByteArray(Charsets.UTF_8).size > 2 * MAX_TEXT_LEN)

        session.update(segment)

        val texts = sender.frames.filterIsInstance<Frame.Text>()
        assertTrue(texts.size >= 3)
        assertTrue(texts.all { it.text.toByteArray(Charsets.UTF_8).size <= MAX_TEXT_LEN })
        assertEquals(segment, texts.joinToString("") { it.text })
        assertEquals(segment, simulate(sender.frames, segment))
    }

    @Test
    fun a_revised_oversized_segment_does_not_retype_its_committed_head() {
        val sender = FrameRecorder()
        val session = LinkSession(sender, { true })
        session.start()
        val segment = "alpha ".repeat(200).trim()
        session.update(segment)
        val revised = "$segment beta"
        session.update(revised)

        // The recognizer's revision only corrects the remainder; the head is
        // typed once and the host holds exactly the revised utterance.
        assertEquals(3, sender.frames.filterIsInstance<Frame.Text>().size)
        assertEquals(revised, simulate(sender.frames, revised))
    }

    @Test
    fun a_non_us_segment_is_planned_here_and_pressed_as_keys() {
        val sender = FrameRecorder()
        val errors = mutableListOf<String>()
        val session = LinkSession(sender, { true }, onError = { errors.add(it) }, layouts = listOf(RussianFixture))
        session.start()
        session.update("привет")

        assertEquals(
            listOf(
                Frame.Reset,
                Frame.Key(Mods.NONE, 0x0a),
                Frame.Key(Mods.NONE, 0x0b),
                Frame.Key(Mods.NONE, 0x05),
                Frame.Key(Mods.NONE, 0x07),
                Frame.Key(Mods.NONE, 0x17),
                Frame.Key(Mods.NONE, 0x11),
            ),
            sender.frames,
        )
        assertTrue(sender.frames.none { it is Frame.Text }, "no snapshot goes to the dongle")
        assertTrue(errors.isEmpty())
    }

    @Test
    fun a_non_us_revision_backspaces_the_typed_tail() {
        val sender = FrameRecorder()
        val session = LinkSession(sender, { true }, layouts = listOf(RussianFixture))
        session.start()
        session.update("привет")
        session.update("приветик")
        sender.frames.clear()
        session.update("приве")

        assertEquals(
            listOf<Frame>(
                Frame.Key(Mods.NONE, BACKSPACE),
                Frame.Key(Mods.NONE, BACKSPACE),
                Frame.Key(Mods.NONE, BACKSPACE),
            ),
            sender.frames,
        )
    }

    @Test
    fun `a dropped non-US plan is erased and retyped on the next update`() {
        val sender = FrameRecorder()
        val session = LinkSession(sender, { true }, layouts = listOf(RussianFixture))
        session.start()
        session.update("привет")
        session.invalidate()
        sender.frames.clear()

        session.update("привет")

        val backspaces: List<Frame> = List(6) { Frame.Key(Mods.NONE, BACKSPACE) }
        val retyped: List<Frame> =
            listOf(0x0a, 0x0b, 0x05, 0x07, 0x17, 0x11).map { Frame.Key(Mods.NONE, it) }
        assertEquals(backspaces + retyped, sender.frames)
    }

    @Test
    fun `a dropped non-US plan retypes the recognizer's revised target`() {
        val sender = FrameRecorder()
        val session = LinkSession(sender, { true }, layouts = listOf(RussianFixture))
        session.start()
        session.update("привет")
        session.invalidate()
        sender.frames.clear()

        session.update("приветик")

        assertEquals(6, sender.frames.count { it == Frame.Key(Mods.NONE, BACKSPACE) })
        assertEquals(8, sender.frames.count { it is Frame.Key } - 6)
    }

    @Test
    fun `a commit before the drop leaves the finished segment alone`() {
        val sender = FrameRecorder()
        val session = LinkSession(sender, { true }, layouts = listOf(RussianFixture))
        session.start()
        session.update("привет")
        session.commit()
        session.invalidate()
        sender.frames.clear()

        session.update("да")

        assertEquals(
            listOf<Frame>(Frame.Key(Mods.NONE, 0x0f), Frame.Key(Mods.NONE, 0x09)),
            sender.frames,
        )
    }

    @Test
    fun a_character_the_layout_cannot_type_is_reported_and_left_out() {
        val sender = FrameRecorder()
        val errors = mutableListOf<String>()
        val session = LinkSession(sender, { true }, onError = { errors.add(it) }, layouts = listOf(RussianFixture))
        session.start()
        session.update("да\u2014")

        assertEquals(
            listOf(Frame.Reset, Frame.Key(Mods.NONE, 0x0f), Frame.Key(Mods.NONE, 0x09)),
            sender.frames,
        )
        assertEquals(1, errors.size)
        assertTrue(errors.single().contains("U+2014"), errors.single())
    }

    /**
     * Replays [frames] the way the dongle does: a `Reset` forgets its shadow, a
     * `Text` keeps the common prefix, backspaces the rest of the shadow and
     * types the rest of the new text. Asserts the host never loses text it
     * already committed and never diverges from [transcript].
     */
    private fun simulate(
        frames: List<Frame>,
        transcript: String,
    ): String {
        var shadow = ""
        var host = ""
        var committed = ""
        for (frame in frames) {
            when (frame) {
                is Frame.Reset -> {
                    shadow = ""
                    committed = host
                }

                is Frame.Text -> {
                    val common = commonPrefixLength(shadow, frame.text)
                    host = host.dropLast(shadow.length - common) + frame.text.substring(common)
                    shadow = frame.text
                }

                else -> {}
            }
            assertTrue(host.startsWith(committed), "a frame dropped committed text: '$host'")
            assertTrue(transcript.startsWith(host), "a frame diverged from the transcript: '$host'")
        }
        return host
    }

    /**
     * Replays [frames] the way the dongle types, starting from [initialHost]:
     * a `Reset` forgets the shadow, a `Text` keeps the common prefix and
     * backspaces the rest of the shadow before typing the new tail, and a
     * Backspace key erases one host character. Returns the host text.
     */
    private fun hostAfter(
        frames: List<Frame>,
        initialHost: String = "",
    ): String {
        var shadow = ""
        var host = initialHost
        for (frame in frames) {
            when (frame) {
                is Frame.Reset -> {
                    shadow = ""
                }

                is Frame.Text -> {
                    val common = commonPrefixLength(shadow, frame.text)
                    host = host.dropLast(shadow.length - common) + frame.text.substring(common)
                    shadow = frame.text
                }

                is Frame.Key -> {
                    if (frame.scancode == BACKSPACE) host = host.dropLast(1)
                }

                else -> {}
            }
        }
        return host
    }

    private fun commonPrefixLength(
        a: String,
        b: String,
    ): Int {
        var i = 0
        while (i < a.length && i < b.length && a[i] == b[i]) {
            i++
        }
        return i
    }

    @Test
    fun `a new modifier bit is refused by an old dongle`() {
        val sender = FrameRecorder()
        val errors = mutableListOf<String>()
        val old =
            LinkSession(
                sender,
                { true },
                onError = { errors.add(it) },
                protocolVersion = { 1 },
            )
        old.start()
        assertFalse(old.sendChord(Mods.RALT, ENTER), "the chord must not leave")
        assertEquals(listOf<Frame>(Frame.Reset), sender.frames, "only the session start went out")
        assertTrue(errors.any { it.contains("0x40") }, "the refusal names the bits: $errors")

        val current =
            LinkSession(
                sender,
                { true },
                onError = { errors.add(it) },
                protocolVersion = { 2 },
            )
        current.start()
        assertTrue(current.sendChord(Mods.RALT, ENTER))
        assertEquals(Frame.Key(Mods.RALT, ENTER), sender.frames.last())
    }

    @Test
    fun `a mixed segment is planned across the layouts with one switch`() {
        val sender = FrameRecorder()
        val session =
            LinkSession(
                sender,
                { true },
                layouts = listOf(RussianFixture, UsEnglish),
                switchChord = SwitchChord(Mods.GUI, 0x2c),
                protocolVersion = { 2 },
            )
        session.start()
        session.update("привет Blustroke")

        val keys = sender.frames.filterIsInstance<Frame.Key>()
        assertTrue(sender.frames.none { it is Frame.Text }, "the mixed segment never snapshots")
        assertEquals(1, keys.count { it == Frame.Key(Mods.GUI, 0x2c) }, "exactly one switch")
        assertEquals(17, keys.size, "7 Cyrillic plus the switch plus 9 Latin")
    }

    @Test
    fun `the layout tracker crosses segments and switches back`() {
        val sender = FrameRecorder()
        val session =
            LinkSession(
                sender,
                { true },
                layouts = listOf(RussianFixture, UsEnglish),
                switchChord = SwitchChord(Mods.GUI, 0x2c),
                protocolVersion = { 2 },
            )
        session.start()
        session.update("привет Blustroke")
        assertEquals(1, sender.frames.count { it == Frame.Key(Mods.GUI, 0x2c) })
        session.commit()
        sender.frames.clear()

        session.update("ер")

        val keys = sender.frames.filterIsInstance<Frame.Key>()
        assertEquals(Frame.Key(Mods.GUI, 0x2c), keys.first(), "the host was left in US")
        assertEquals(3, keys.size, "the switch plus two Cyrillic keys")
    }

    @Test
    fun `the layout switch chord is the session's, not a constant`() {
        val sender = FrameRecorder()
        val session =
            LinkSession(
                sender,
                { true },
                layouts = listOf(RussianFixture, UsEnglish),
                switchChord = SwitchChord(Mods.ALT, 0x2c),
                protocolVersion = { 2 },
            )
        session.start()
        session.update("аB")

        assertEquals(Frame.Key(Mods.ALT, 0x2c), sender.frames.filterIsInstance<Frame.Key>()[1])
    }

    @Test
    fun `the US snapshot path and its self-heal are kept`() {
        val sender = FrameRecorder()
        val session = LinkSession(sender, { true }, layouts = listOf(UsEnglish))
        session.start()
        session.update("hello")
        assertEquals(
            listOf<Frame>(Frame.Reset, Frame.Text("hello")),
            sender.frames,
        )

        // A dropped link forgets the snapshot, so the next update resends it.
        session.invalidate()
        sender.frames.clear()
        session.update("hello")
        assertEquals(listOf<Frame>(Frame.Text("hello")), sender.frames)
    }
}
