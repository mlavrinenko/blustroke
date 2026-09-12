package com.blustroke.app

import com.blustroke.proto.Frame
import com.blustroke.proto.MAX_TEXT_LEN
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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
    fun only_sends_text_when_the_snapshot_changes() {
        val recording = Recording()
        val session = LinkSession(FrameTransport(recording))
        session.start()
        session.update("hello")
        session.update("hello")
        session.update("hello world")
        session.stop()

        val decoded = recording.writes.map { Frame.decode(it).first }
        assertEquals(
            listOf(Frame.Reset, Frame.Text("hello"), Frame.Text("hello world"), Frame.ReleaseAll),
            decoded,
        )
    }

    @Test
    fun ignores_updates_before_start_and_after_stop() {
        val recording = Recording()
        val session = LinkSession(FrameTransport(recording))
        session.update("before")
        session.start()
        session.stop()
        session.update("after")

        assertEquals(listOf(Frame.Reset, Frame.ReleaseAll), recording.writes.map { Frame.decode(it).first })
    }

    @Test
    fun truncates_an_oversized_snapshot_to_a_character_boundary() {
        val text = "é".repeat(600)
        val recording = Recording()
        val session = LinkSession(FrameTransport(recording))
        session.start()
        session.update(text)

        assertTrue(session.truncated)
        assertEquals(Frame.Reset, Frame.decode(recording.writes.first()).first)
        val textFrame = recording.writes.drop(1).fold(ByteArray(0)) { acc, chunk -> acc + chunk }
        assertTrue(textFrame.size <= 3 + MAX_TEXT_LEN)
        val decoded = Frame.decode(textFrame).first as Frame.Text
        assertTrue(decoded.text.isNotEmpty())
        assertTrue(text.endsWith(decoded.text))
        assertTrue(decoded.text.toByteArray(Charsets.UTF_8).size <= MAX_TEXT_LEN)
    }
}
