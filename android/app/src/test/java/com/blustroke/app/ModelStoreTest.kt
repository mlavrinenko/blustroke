package com.blustroke.app

import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModelStoreTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun digest(bytes: ByteArray): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private fun digest(text: String): String = digest(text.toByteArray())

    /** A [Fetcher] that serves canned bytes and records the URLs it was asked for. */
    private class FakeFetcher(
        private val body: (String) -> ByteArray,
    ) : Fetcher {
        val fetched = mutableListOf<String>()

        override fun fetch(
            url: String,
            sink: OutputStream,
            onProgress: (Long, Long) -> Unit,
        ) {
            fetched.add(url)
            val data = body(url)
            sink.write(data)
            onProgress(data.size.toLong(), data.size.toLong())
        }
    }

    private fun write(
        dir: File,
        name: String,
        text: String,
    ): File = File(dir, name).also { it.writeText(text) }

    // --- detection --------------------------------------------------------

    @Test
    fun missing_flags_absent_and_corrupt_files() {
        val dir = temp.newFolder()
        val good = write(dir, "good.onnx", "good bytes")
        write(dir, "bad.onnx", "tampered")
        val catalog =
            listOf(
                ModelFile("encoder", "good.onnx", digest("good bytes"), "u1"),
                ModelFile("decoder", "bad.onnx", digest("expected bytes"), "u2"),
                ModelFile("tokens", "absent.txt", digest("x"), "u3"),
            )

        val missing = ModelStore.missing(dir, catalog)

        assertEquals(listOf("bad.onnx", "absent.txt"), missing.map { it.name })
        assertTrue(ModelStore.matches(good, digest("good bytes")))
        assertFalse(ModelStore.matches(good, digest("other")))
    }

    @Test
    fun absent_reports_only_beyond_the_file_system() {
        val dir = temp.newFolder()
        write(dir, "present.onnx", "anything")
        val catalog =
            listOf(
                ModelFile("encoder", "present.onnx", digest("unrelated"), "u1"),
                ModelFile("tokens", "missing.txt", digest("x"), "u2"),
            )

        assertEquals(listOf("missing.txt"), ModelStore.absent(dir, catalog))
    }

    // --- download ---------------------------------------------------------

    @Test
    fun download_fetches_missing_files_and_renames_after_verifying() {
        val dir = temp.newFolder()
        val catalog = listOf(ModelFile("encoder", "enc.onnx", digest("model bytes"), "https://example.test/enc"))
        val fetcher = FakeFetcher { "model bytes".toByteArray() }
        val progress = mutableListOf<Pair<Long, Long>>()

        ModelDownloader.download(dir, catalog, fetcher) { _, done, total ->
            progress.add(done to total)
        }

        assertEquals("model bytes", File(dir, "enc.onnx").readText())
        assertFalse(File(dir, "enc.onnx.part").exists())
        assertEquals(listOf("https://example.test/enc"), fetcher.fetched)
        assertEquals(listOf(11L to 11L), progress)
    }

    @Test
    fun download_reports_verifying_after_the_transfer_before_the_rename() {
        val dir = temp.newFolder()
        val catalog = listOf(ModelFile("encoder", "enc.onnx", digest("model bytes"), "https://example.test/enc"))
        val fetcher = FakeFetcher { "model bytes".toByteArray() }
        val events = mutableListOf<String>()

        ModelDownloader.download(
            dir,
            catalog,
            fetcher,
            onVerifying = { events.add("verify ${it.name} renamed=${File(dir, it.name).exists()}") },
            onProgress = { _, _, _ -> events.add("progress") },
        )

        assertEquals(listOf("progress", "verify enc.onnx renamed=false"), events)
        assertTrue(File(dir, "enc.onnx").isFile)
    }

    @Test
    fun download_writes_a_nested_name_into_its_subdirectory() {
        val dir = temp.newFolder()
        val catalog =
            listOf(
                ModelFile("tokenizer", "tokenizer/vocab.json", digest("vocab"), "https://example.test/vocab"),
            )
        val fetcher = FakeFetcher { "vocab".toByteArray() }

        ModelDownloader.download(dir, catalog, fetcher) { _, _, _ -> }

        assertEquals("vocab", File(dir, "tokenizer/vocab.json").readText())
        assertFalse(File(dir, "tokenizer/vocab.json.part").exists())
    }

    @Test
    fun download_rejects_a_wrong_hash_and_leaves_no_file() {
        val dir = temp.newFolder()
        val catalog = listOf(ModelFile("encoder", "enc.onnx", digest("expected"), "https://example.test/enc"))
        val fetcher = FakeFetcher { "tampered".toByteArray() }

        assertFailsWith<ModelHashMismatch> {
            ModelDownloader.download(dir, catalog, fetcher) { _, _, _ -> }
        }

        assertFalse(File(dir, "enc.onnx").exists())
        assertFalse(File(dir, "enc.onnx.part").exists())
    }

    @Test
    fun download_keeps_valid_files_and_refetches_only_the_rest() {
        val dir = temp.newFolder()
        write(dir, "keep.onnx", "already here")
        val catalog =
            listOf(
                ModelFile("encoder", "keep.onnx", digest("already here"), "https://example.test/keep"),
                ModelFile("tokens", "fetch.txt", digest("fresh"), "https://example.test/fetch"),
            )
        val fetcher = FakeFetcher { "fresh".toByteArray() }

        ModelDownloader.download(dir, catalog, fetcher) { _, _, _ -> }

        assertEquals("already here", File(dir, "keep.onnx").readText())
        assertEquals("fresh", File(dir, "fetch.txt").readText())
        assertEquals(listOf("https://example.test/fetch"), fetcher.fetched)
    }
}
