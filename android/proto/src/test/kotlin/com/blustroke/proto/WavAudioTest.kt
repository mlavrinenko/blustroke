package com.blustroke.proto

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals

/** The shared WAV sampler both Android apps' measurement paths call. */
class WavAudioTest {
    private fun wav(
        shorts: ShortArray,
        sampleRate: Int = 8000,
        channels: Int = 1,
    ): ByteArray {
        val frameBytes = 2 * channels
        val dataBytes = ByteArray(shorts.size * 2)
        for (i in shorts.indices) {
            val v = shorts[i].toInt()
            dataBytes[2 * i] = (v and 0xFF).toByte()
            dataBytes[2 * i + 1] = (v shr 8).toByte()
        }
        val bb = ByteBuffer.allocate(44 + dataBytes.size).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII))
        bb.putInt(36 + dataBytes.size)
        bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII))
        bb.putInt(16)
        bb.putShort(1) // PCM
        bb.putShort(channels.toShort())
        bb.putInt(sampleRate)
        bb.putInt(sampleRate * frameBytes)
        bb.putShort(frameBytes.toShort())
        bb.putShort(16) // bits per sample
        bb.put("data".toByteArray(Charsets.US_ASCII))
        bb.putInt(dataBytes.size)
        bb.put(dataBytes)
        return bb.array()
    }

    private fun tmpWav(
        samples: ShortArray,
        sampleRate: Int = 8000,
        channels: Int = 1,
    ): File {
        val file = File.createTempFile("wav-audio-test", ".wav")
        file.deleteOnExit()
        file.writeBytes(wav(samples, sampleRate, channels))
        return file
    }

    private fun assertEqualsFloat(
        expected: Float,
        actual: Float,
        message: String? = null,
    ) {
        assertEquals(expected.toDouble(), actual.toDouble(), 1e-6, message)
    }

    @Test
    fun readsMonoRateAndSamples() {
        val samples = shortArrayOf(0, 16384, -16384, 32767, -32768)
        val (pcm, rate) = WavAudio.read(tmpWav(samples, sampleRate = 8000))
        assertEquals(8000, rate)
        assertEquals(samples.size, pcm.size)
        assertEqualsFloat(0f, pcm[0])
        assertEqualsFloat(0.5f, pcm[1])
        assertEqualsFloat(-0.5f, pcm[2])
        assertEqualsFloat(0.9999695f, pcm[3])
        assertEqualsFloat(-1f, pcm[4])
    }

    @Test
    fun averagesStereoChannelsPerFrame() {
        val samples = shortArrayOf(0, 32767, -32768, 16384)
        val (pcm, rate) = WavAudio.read(tmpWav(samples, sampleRate = 16000, channels = 2))
        assertEquals(16000, rate)
        assertEquals(2, pcm.size)
        assertEqualsFloat(0.49998474f, pcm[0]) // (0 + 32767/32768) / 2
        assertEqualsFloat(-0.25f, pcm[1]) // (-1 + 0.5) / 2
    }

    @Test
    fun resamplesUpLinearly() {
        val input = floatArrayOf(0f, 1f, 0.5f)
        val up = WavAudio.resample(input, 8000, 16000)
        assertEquals(input.size * 2, up.size)
        assertEqualsFloat(0f, up[0])
        assertEqualsFloat(0.5f, up[1])
        assertEqualsFloat(1f, up[2])
        assertEqualsFloat(0.75f, up[3])
        assertEqualsFloat(0.5f, up[4])
        assertEqualsFloat(0.5f, up[5])
    }

    @Test
    fun resamplesDownByIntegerFactor() {
        val input = floatArrayOf(0.1f, 0.2f, 0.3f, 0.4f)
        val down = WavAudio.resample(input, 16000, 8000)
        assertEquals(2, down.size)
        assertEqualsFloat(0.1f, down[0])
        assertEqualsFloat(0.3f, down[1])
    }

    @Test
    fun resampleIdentityAndEmptyAreNoOps() {
        val input = floatArrayOf(0.1f, 0.2f, 0.3f)
        assertEquals(input, WavAudio.resample(input, 8000, 8000))
        assertEquals(0, WavAudio.resample(FloatArray(0), 8000, 16000).size)
    }
}
