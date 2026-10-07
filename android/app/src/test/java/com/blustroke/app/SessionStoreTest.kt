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
    fun `a recorded session reads back in bounded windows`() {
        val writer = assertNotNull(store().create(startedMillis = 1_000L))
        val shorts = shortArrayOf(0, 16384, -16384, 32767, -32768)
        assertTrue(writer.append(shorts, shorts.size))
        writer.close()

        val windows = assertNotNull(store().windows(writer.meta.id, 2))
        val got = mutableListOf<FloatArray>()
        windows.use { reader ->
            while (true) {
                got.add(reader.next() ?: break)
            }
        }

        assertEquals(listOf(2, 2, 1), got.map { it.size })
        assertContentEquals(
            floatArrayOf(0f, 0.5f, -0.5f, 32767f / 32768f, -1f),
            got.reduce { all, window -> all + window },
        )
    }

    @Test
    fun `windows of a missing session are null`() {
        assertEquals(null, store().windows("gone", 2))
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
    fun `clear removes every session and damaged directory`() {
        store().create(startedMillis = 1_000L)?.close()
        store().create(startedMillis = 2_000L)?.close()
        assertTrue(File(root, "bogus").mkdirs())

        assertTrue(store().clear())

        assertTrue(store().list().isEmpty())
        assertTrue(root.listFiles().orEmpty().none { it.isDirectory })
    }

    @Test
    fun `clearing an empty store succeeds`() {
        assertTrue(store().clear())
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
                RecognizedWord("both", 0.6f, 0.94f, null, overlap = true),
                RecognizedWord("tail", 0.94f, 1.2f, null),
            )
        val settings = SessionSettings("zipformer-en-int8", "pyannote-campplus-int8", 8, "json")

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
        assertEquals(null, SessionJson.decode("{\"version\": 3, \"id\": \"x\", \"started\": 1}"))
        assertEquals(
            null,
            SessionJson.decode("{\"version\": 1, \"id\": \"x\", \"started\": 1, \"words\": [{\"text\": 3}]}"),
        )
        assertEquals(
            null,
            SessionJson.decode(
                "{\"version\": 2, \"id\": \"x\", \"started\": 1, \"sends\": [{\"at\": \"soon\"}]}",
            ),
        )

        assertTrue(File(root, "damaged").mkdirs())
        File(File(root, "damaged"), SessionStore.META).writeText("{\"version\": 1, \"id\": \"x\"")
        assertTrue(store().list().isEmpty())
    }

    @Test
    fun `a session round-trips its sends`() {
        val writer = assertNotNull(store().create(startedMillis = 1_000L))
        val sends =
            listOf(
                SendEvent(1.5f, "Enter", SendOutcome.SENT),
                SendEvent(1.5f, "Ctrl+Enter", SendOutcome.NO_LINK),
                SendEvent(3f, "Tab", SendOutcome.FAILED),
            )

        writer.record("", emptyList(), null, sends)
        writer.close()

        val meta = assertNotNull(store().meta(writer.meta.id))
        assertEquals(sends, meta.sends)
        assertEquals("", meta.text)
        assertEquals(0f, meta.seconds)
    }

    @Test
    fun `a version 1 sidecar opens with no sends`() {
        val v1 =
            "{\"version\": 1, \"id\": \"old\", \"started\": 5, \"sampleRate\": 16000, " +
                "\"samples\": 16000, \"text\": \"hello\", \"words\": [], \"settings\": null}"

        val meta = assertNotNull(SessionJson.decode(v1))

        assertEquals("old", meta.id)
        assertEquals("hello", meta.text)
        assertTrue(meta.sends.isEmpty())
    }

    @Test
    fun `a sidecar carrying the retired secondPass setting still opens`() {
        val old =
            "{\"version\": 2, \"id\": \"old\", \"started\": 5, \"sampleRate\": 16000, " +
                "\"samples\": 0, \"text\": \"\", \"words\": [], \"sends\": [], " +
                "\"settings\": {\"model\": \"zipformer-en-int8\", \"secondPass\": \"moonshine-base-en-v2\", " +
                "\"engine\": \"pyannote-campplus-int8\", \"cap\": 8, \"format\": \"json\"}}"

        val meta = assertNotNull(SessionJson.decode(old))

        assertEquals(
            SessionSettings("zipformer-en-int8", "pyannote-campplus-int8", 8, "json"),
            meta.settings,
        )
    }

    @Test
    fun `a version 2 sidecar decodes its sends`() {
        val v2 =
            "{\"version\": 2, \"id\": \"new\", \"started\": 5, \"sampleRate\": 16000, " +
                "\"samples\": 0, \"text\": \"\", \"words\": [], \"sends\": " +
                "[{\"at\": 1.500, \"label\": \"Enter\", \"outcome\": \"SENT\"}], \"settings\": null}"

        val meta = assertNotNull(SessionJson.decode(v2))

        assertEquals(listOf(SendEvent(1.5f, "Enter", SendOutcome.SENT)), meta.sends)
    }

    @Test
    fun `a sends-only session exists without audio`() {
        val writer = assertNotNull(store().create(startedMillis = 1_000L))
        writer.record("", emptyList(), null, listOf(SendEvent(0f, "Enter", SendOutcome.SENT)))
        writer.close()

        val meta = assertNotNull(store().meta(writer.meta.id))
        assertEquals(0L, meta.samples)
        assertEquals(listOf("Enter"), meta.sends.map { it.label })
        assertContentEquals(floatArrayOf(), assertNotNull(store().readAudio(writer.meta.id)))
        assertEquals(listOf(writer.meta.id), store().list().map { it.id })
    }

    @Test
    fun `reopening a session keeps its earlier sends`() {
        val first = assertNotNull(store().create(startedMillis = 1_000L))
        first.record("", emptyList(), null, listOf(SendEvent(0f, "Enter", SendOutcome.SENT)))
        first.close()

        val second = assertNotNull(store().open(first.meta.id))
        val sends = second.meta.sends + SendEvent(2f, "Tab", SendOutcome.SENT)
        second.record("", emptyList(), second.meta.settings, sends)
        second.close()

        val meta = assertNotNull(store().meta(first.meta.id))
        assertEquals(listOf("Enter", "Tab"), meta.sends.map { it.label })
    }

    @Test
    fun `a session round-trips its name`() {
        val writer = assertNotNull(store().create(startedMillis = 1_000L))
        writer.close()

        assertTrue(store().rename(writer.meta.id, "Standup"))

        assertEquals("Standup", assertNotNull(store().meta(writer.meta.id)).name)
    }

    @Test
    fun `a blank name restores the date label`() {
        val writer = assertNotNull(store().create(startedMillis = 1_000L))
        writer.close()
        store().rename(writer.meta.id, "Standup")

        assertTrue(store().rename(writer.meta.id, "   "))

        assertEquals(null, assertNotNull(store().meta(writer.meta.id)).name)
    }

    @Test
    fun `renaming a missing session is refused`() {
        assertFalse(store().rename("gone", "x"))
    }

    @Test
    fun `reopening a session appends its audio and keeps its transcript`() {
        val first = assertNotNull(store().create(startedMillis = 1_000L))
        assertTrue(first.append(shortArrayOf(1, 2), 2))
        first.record("one", emptyList(), null)
        first.close()

        val second = assertNotNull(store().open(first.meta.id))
        assertTrue(second.append(shortArrayOf(3), 1))
        second.record("one two", emptyList(), null)
        second.close()

        val meta = assertNotNull(store().meta(first.meta.id))
        assertEquals(3L, meta.samples)
        assertEquals("one two", meta.text)
        assertContentEquals(
            floatArrayOf(1f / 32768f, 2f / 32768f, 3f / 32768f),
            assertNotNull(store().readAudio(first.meta.id)),
        )
    }

    @Test
    fun `opening a missing session returns null`() {
        assertEquals(null, store().open("gone"))
    }
}
