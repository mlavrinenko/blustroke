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

    @Test
    fun `a session round-trips its transcript, words and settings`() {
        val writer = assertNotNull(store().create(startedMillis = 1_000L))
        val words =
            listOf(
                RecognizedWord("Hello", 0.32f, 0.6f, 1),
                RecognizedWord("there", 0.6f, 0.94f, 2),
                RecognizedWord("tail", 0.94f, 1.2f, null),
            )
        val settings = SessionSettings("zipformer-en-int8", null, "pyannote-campplus-int8", 8, "json")

        writer.record("Hello there tail", words, settings)
        writer.close()

        val meta = assertNotNull(store().meta(writer.meta.id))
        assertEquals("Hello there tail", meta.text)
        assertEquals(words, meta.words)
        assertEquals(settings, meta.settings)
    }

    @Test
    fun `the transcript survives quotes, newlines and CJK`() {
        val writer = assertNotNull(store().create(startedMillis = 1_000L))
        val text = "say \"hi\"\nthen\t\\ done 你好，世界"

        writer.record(text, listOf(RecognizedWord(text, 0f, 1f, null)), null)
        writer.close()

        val meta = assertNotNull(store().meta(writer.meta.id))
        assertEquals(text, meta.text)
        assertEquals(text, meta.words.single().text)
        assertEquals(null, meta.settings)
    }

    @Test
    fun `a session is readable while it is still being written`() {
        val writer = assertNotNull(store().create(startedMillis = 1_000L))

        writer.append(shortArrayOf(1, 2, 3, 4), 4)
        writer.record("draft", listOf(RecognizedWord("draft", 0f, 0.1f, 1)), null)

        val meta = assertNotNull(store().meta(writer.meta.id))
        assertEquals(4L, meta.samples)
        assertEquals("draft", meta.text)
        writer.close()
    }

    @Test
    fun `a damaged sidecar is refused`() {
        assertEquals(null, SessionJson.decode("{not json"))
        assertEquals(null, SessionJson.decode("{\"version\": 2, \"id\": \"x\", \"started\": 1}"))
        assertEquals(
            null,
            SessionJson.decode("{\"version\": 1, \"id\": \"x\", \"started\": 1, \"words\": [{\"text\": 3}]}"),
        )

        assertTrue(File(root, "damaged").mkdirs())
        File(File(root, "damaged"), SessionStore.META).writeText("{\"version\": 1, \"id\": \"x\"")
        assertTrue(store().list().isEmpty())
    }
}
