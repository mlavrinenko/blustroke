package com.blustroke.app

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Pins [SessionStore] without a device: the recording that survives the
 * process must round-trip its samples, list newest first and delete cleanly,
 * and a session must be readable while it is still being written.
 */
class SessionStoreTest {
    private val root = Files.createTempDirectory("sessions").toFile()

    private fun store() = SessionStore(root)

    @AfterTest
    fun cleanup() {
        root.deleteRecursively()
    }

    @Test
    fun `a recorded session round-trips its audio`() {
        val writer = assertNotNull(store().create(startedMillis = 1_000L))
        val shorts = shortArrayOf(0, 16384, -16384, 32767, -32768)
        assertTrue(writer.append(shorts, shorts.size))
        writer.close()

        val meta = assertNotNull(store().meta(writer.meta.id))
        assertEquals(5L, meta.samples)
        assertEquals(1_000L, meta.startedMillis)
        assertEquals(5f / SherpaSession.SAMPLE_RATE, meta.seconds)
        assertContentEquals(
            floatArrayOf(0f, 0.5f, -0.5f, 32767f / 32768f, -1f),
            assertNotNull(store().readAudio(writer.meta.id)),
        )
    }

    @Test
    fun `flush makes the audio readable before the session ends`() {
        val writer = assertNotNull(store().create(startedMillis = 1_000L))

        assertTrue(writer.append(shortArrayOf(10, 20), 2))
        writer.flush()

        assertContentEquals(
            floatArrayOf(10f / 32768f, 20f / 32768f),
            assertNotNull(store().readAudio(writer.meta.id)),
        )
        writer.close()
    }

    @Test
    fun `list returns the newest session first`() {
        store().create(startedMillis = 1_000L)?.close()
        store().create(startedMillis = 2_000L)?.close()

        assertEquals(listOf(2_000L, 1_000L), store().list().map { it.startedMillis })
    }

    @Test
    fun `delete removes the session and its audio`() {
        val writer = assertNotNull(store().create(startedMillis = 1_000L))
        writer.append(shortArrayOf(1, 2, 3), 3)
        writer.close()

        assertTrue(store().delete(writer.meta.id))
        assertTrue(store().list().isEmpty())
        assertFalse(store().audioFile(writer.meta.id).exists())
    }

    @Test
    fun `two sessions in the same millisecond get distinct ids`() {
        val first = assertNotNull(store().create(startedMillis = 1_000L))
        val second = assertNotNull(store().create(startedMillis = 1_000L))
        first.close()
        second.close()

        assertTrue(first.meta.id != second.meta.id)
        assertEquals(2, store().list().size)
    }

    @Test
    fun `a directory without a meta is skipped`() {
        assertTrue(File(root, "bogus").mkdirs())

        assertTrue(store().list().isEmpty())
    }

    @Test
    fun `a closed writer refuses more audio`() {
        val writer = assertNotNull(store().create(startedMillis = 1_000L))
        writer.close()

        assertFalse(writer.append(shortArrayOf(1), 1))
    }

    @Test
    fun `recording is on by default`() {
        assertTrue(DEFAULT_KEEP_RECORDINGS)
    }
}
