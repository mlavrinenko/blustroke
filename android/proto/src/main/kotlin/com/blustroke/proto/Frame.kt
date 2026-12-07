package com.blustroke.proto

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/** Maximum number of bytes a frame may carry after the length field. */
const val MAX_FRAME_LEN: Int = 1024

/** Largest text payload a single frame can carry. */
const val MAX_TEXT_LEN: Int = MAX_FRAME_LEN - 1

/** The protocol version this build speaks; mirrors Rust `proto::PROTOCOL_VERSION`. */
const val PROTOCOL_VERSION: Int = 5

private const val OPCODE_TEXT: Int = 0x01
private const val OPCODE_RELEASE_ALL: Int = 0x02
private const val OPCODE_PING: Int = 0x03
private const val OPCODE_RESET: Int = 0x04
private const val OPCODE_KEY: Int = 0x05
private const val OPCODE_VERSION: Int = 0x06
private const val OPCODE_CLEAR_BOND: Int = 0x07

/**
 * A decoded protocol frame.
 *
 * A frame is a two-byte little-endian length, a one-byte opcode and an
 * opcode-specific payload. The length counts the opcode and payload but not the
 * length field itself and never exceeds [MAX_FRAME_LEN]. Length framing lets one
 * logical frame span several GATT writes: accumulate bytes and retry [decode]
 * until it stops throwing [DecodeException.Incomplete].
 */
sealed class Frame {
    /** A snapshot of the full text the phone wants typed, as UTF-8. */
    data class Text(
        val text: String,
    ) : Frame()

    /** Release every key the dongle is holding. */
    data object ReleaseAll : Frame()

    /** A liveness no-op. */
    data object Ping : Frame()

    /** Forget the shadow so the next text snapshot types from scratch. */
    data object Reset : Frame()

    /**
     * Press [scancode] while holding [mods], or hold [mods] alone when
     * [scancode] is 0: the boot report's "no key" slot, for a modifier-only
     * hotkey such as Alt+Shift.
     */
    data class Key(
        val mods: Mods,
        val scancode: Int,
    ) : Frame()

    /** The dongle's protocol version, one byte. */
    data class Version(
        val version: Int,
    ) : Frame()

    /** Forget the stored bond, exactly as the dongle's SW1 long press does. */
    data object ClearBond : Frame()

    /** Returns the number of bytes [encode] writes. */
    fun encodedLength(): Int =
        when (this) {
            is Text -> 3 + text.toByteArray(Charsets.UTF_8).size
            is Key -> 5
            is Version -> 4
            ReleaseAll, Ping, Reset, ClearBond -> 3
        }

    /**
     * Encodes the frame into [out].
     *
     * @throws EncodeException.TooLarge if the text payload exceeds [MAX_TEXT_LEN].
     * @throws EncodeException.BufferTooSmall if [out] is shorter than [encodedLength].
     */
    fun encode(out: ByteArray): Int {
        val payload: ByteArray =
            when (this) {
                is Text -> text.toByteArray(Charsets.UTF_8)
                is Key -> byteArrayOf(mods.bits.toByte(), scancode.toByte())
                is Version -> byteArrayOf(version.toByte())
                ReleaseAll, Ping, Reset, ClearBond -> EMPTY
            }
        if (this is Text && payload.size > MAX_TEXT_LEN) {
            throw EncodeException.TooLarge
        }

        val length = 3 + payload.size
        if (out.size < length) {
            throw EncodeException.BufferTooSmall(needed = length, got = out.size)
        }

        val payloadLength = length - 2
        out[0] = (payloadLength and 0xff).toByte()
        out[1] = ((payloadLength ushr 8) and 0xff).toByte()
        out[2] = opcode().toByte()
        payload.copyInto(out, destinationOffset = 3)
        return length
    }

    private fun opcode(): Int =
        when (this) {
            is Text -> OPCODE_TEXT
            is Key -> OPCODE_KEY
            is Version -> OPCODE_VERSION
            ReleaseAll -> OPCODE_RELEASE_ALL
            Ping -> OPCODE_PING
            Reset -> OPCODE_RESET
            ClearBond -> OPCODE_CLEAR_BOND
        }

    companion object {
        private val EMPTY = ByteArray(0)

        /**
         * Decodes one frame from the start of [buf], returning it and the number
         * of bytes consumed, so a stream can be drained by advancing by that much.
         *
         * @throws DecodeException.Incomplete when [buf] holds only part of a frame.
         * @throws DecodeException on any structural error; the stream has lost its
         * framing and the caller must not skip it.
         */
        fun decode(buf: ByteArray): Pair<Frame, Int> {
            if (buf.size < 2) {
                throw DecodeException.Incomplete
            }
            val payloadLength = (buf[0].toInt() and 0xff) or ((buf[1].toInt() and 0xff) shl 8)
            if (payloadLength > MAX_FRAME_LEN) {
                throw DecodeException.TooLarge(payloadLength)
            }

            val frameEnd = 2 + payloadLength
            if (buf.size < frameEnd) {
                throw DecodeException.Incomplete
            }
            if (payloadLength == 0) {
                throw DecodeException.Empty
            }

            val opcode = buf[2].toInt() and 0xff
            val body = buf.copyOfRange(3, frameEnd)
            val frame =
                when (opcode) {
                    OPCODE_TEXT -> Text(decodeUtf8(body))
                    OPCODE_RELEASE_ALL -> unit(body, ReleaseAll)
                    OPCODE_PING -> unit(body, Ping)
                    OPCODE_RESET -> unit(body, Reset)
                    OPCODE_CLEAR_BOND -> unit(body, ClearBond)
                    OPCODE_KEY -> key(body)
                    OPCODE_VERSION -> version(body)
                    else -> throw DecodeException.UnknownOpcode(opcode)
                }
            return frame to frameEnd
        }

        private fun version(body: ByteArray): Frame {
            if (body.size != 1) {
                throw DecodeException.UnexpectedPayload
            }
            return Version(body[0].toInt() and 0xff)
        }

        private fun key(body: ByteArray): Frame {
            if (body.size != 2) {
                throw DecodeException.UnexpectedPayload
            }
            val bits = body[0].toInt() and 0xff
            val mods = Mods.fromBits(bits)
            val scancode = body[1].toInt() and 0xff
            if (!isChordScancode(scancode)) {
                throw DecodeException.DisallowedKey(scancode)
            }
            return Key(mods, scancode)
        }

        private fun unit(
            body: ByteArray,
            frame: Frame,
        ): Frame {
            if (body.isEmpty()) {
                return frame
            }
            throw DecodeException.UnexpectedPayload
        }

        private fun decodeUtf8(body: ByteArray): String {
            val decoder =
                Charsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
            return try {
                decoder.decode(ByteBuffer.wrap(body)).toString()
            } catch (_: CharacterCodingException) {
                throw DecodeException.InvalidUtf8
            }
        }
    }
}

/** Errors from [Frame.decode]. */
sealed class DecodeException(
    message: String,
) : Exception(message) {
    /** [Frame.decode] ends before the whole frame is present; read more and retry. */
    data object Incomplete : DecodeException("frame is incomplete")

    /** The length field is zero, so the frame has no opcode. */
    data object Empty : DecodeException("frame has no opcode")

    /** The length field exceeds [MAX_FRAME_LEN]. */
    data class TooLarge(
        val length: Int,
    ) : DecodeException("frame length $length exceeds $MAX_FRAME_LEN")

    /** The opcode is not one this protocol version defines. */
    data class UnknownOpcode(
        val opcode: Int,
    ) : DecodeException("unknown opcode 0x${opcode.toString(16).padStart(2, '0')}")

    /** A text payload is not valid UTF-8. */
    data object InvalidUtf8 : DecodeException("text payload is not valid UTF-8")

    /** A payload-less frame arrived with a payload. */
    data object UnexpectedPayload : DecodeException("frame carries an unexpected payload")

    /** A chord names a modifier usage, which is a held bit rather than a key. */
    data class DisallowedKey(
        val scancode: Int,
    ) : DecodeException("key scancode 0x${scancode.toString(16).padStart(2, '0')} is not allowed")
}

/** Errors from [Frame.encode]. */
sealed class EncodeException(
    message: String,
) : Exception(message) {
    /** The text payload is longer than [MAX_TEXT_LEN]. */
    data object TooLarge : EncodeException("text payload is too large")

    /** [Frame.encode]'s output buffer is shorter than the encoded frame. */
    data class BufferTooSmall(
        val needed: Int,
        val got: Int,
    ) : EncodeException("output buffer holds $got bytes, frame needs $needed")
}
