package com.blustroke.app

import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModelSelectionTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun digest(text: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }

    private fun entry(
        id: String,
        default: Boolean,
        files: List<ModelFile>,
    ) = ModelEntry(
        id = id,
        name = id,
        sizeMb = 1,
        mode = ModelMode.STREAMING,
        family = ModelFamily.TRANSDUCER,
        languages = LanguageCoverage(listOf(Language.parse("en")), mixing = false),
        rtf = 0.1,
        memoryMb = 1,
        isDefault = default,
        files = files,
    )

    private fun file(
        role: String,
        name: String,
        text: String,
        url: String = "u",
    ) = ModelFile(role, name, digest(text), url)

    private val default =
        entry(
            "small",
            default = true,
            files = listOf(file("encoder", "enc.int8.onnx", "small encoder"), file("tokens", "tokens.txt", "tokens")),
        )
    private val options =
        listOf(
            default,
            entry("big", default = false, files = listOf(file("encoder", "enc.onnx", "big encoder"))),
        )

    @Test
    fun resolve_prefers_a_known_stored_id() {
        assertEquals("big", ModelSelection.resolve(options, "big").id)
    }

    @Test
    fun resolve_falls_back_to_the_default() {
        assertEquals("small", ModelSelection.resolve(options, null).id)
        assertEquals("small", ModelSelection.resolve(options, "gone").id)
    }

    @Test
    fun model_dir_is_namespaced_per_entry() {
        val base = temp.newFolder()
        assertEquals(File(base, "models/big"), ModelSelection.modelDir(base, "big"))
    }

    @Test
    fun installed_requires_every_file_to_hash() {
        val base = temp.newFolder()
        val dir = ModelSelection.modelDir(base, "small")
        dir.mkdirs()
        File(dir, "enc.int8.onnx").writeText("small encoder")
        File(dir, "tokens.txt").writeText("tokens")

        assertTrue(ModelSelection.installed(base, default))

        File(dir, "tokens.txt").writeText("tampered")
        assertFalse(ModelSelection.installed(base, default))
        assertEquals(listOf("tokens.txt"), ModelSelection.missing(base, default).map { it.name })
    }

    @Test
    fun migrate_moves_legacy_root_files_into_the_default_dir() {
        val base = temp.newFolder()
        File(base, "enc.int8.onnx").writeText("small encoder")
        File(base, "tokens.txt").writeText("tokens")

        val moved = ModelSelection.migrateLegacy(base, options)

        assertEquals(listOf("enc.int8.onnx", "tokens.txt"), moved.sorted())
        assertTrue(ModelSelection.installed(base, default))
        assertFalse(File(base, "enc.int8.onnx").exists())
    }

    @Test
    fun migrate_ignores_files_that_do_not_match_the_default() {
        val base = temp.newFolder()
        File(base, "enc.int8.onnx").writeText("stale or foreign")
        File(base, "keep.me").writeText("unrelated")

        val moved = ModelSelection.migrateLegacy(base, options)

        assertEquals(emptyList(), moved)
        assertTrue(File(base, "enc.int8.onnx").exists())
        assertTrue(File(base, "keep.me").exists())
        assertFalse(ModelSelection.installed(base, default))
    }

    @Test
    fun migrate_is_a_no_op_when_the_default_dir_is_complete() {
        val base = temp.newFolder()
        val dir = ModelSelection.modelDir(base, "small")
        dir.mkdirs()
        File(dir, "enc.int8.onnx").writeText("small encoder")
        File(dir, "tokens.txt").writeText("tokens")
        File(base, "enc.int8.onnx").writeText("small encoder")

        assertEquals(emptyList(), ModelSelection.migrateLegacy(base, options))
        assertTrue(File(base, "enc.int8.onnx").exists())
    }
}
