package com.blustroke.app

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Pins the catalog role resolution the two session builders share. */
class ModelFilesTest {
    private val root = Files.createTempDirectory("model-files").toFile()

    private fun entry(vararg files: ModelFile) =
        ModelEntry(
            id = "probe",
            name = "probe",
            sizeMb = 1,
            mode = ModelMode.STREAMING,
            family = ModelFamily.TRANSDUCER,
            languages = LanguageCoverage(listOf(Language.parse("en")), mixing = false),
            rtf = 0.0,
            memoryMb = 0,
            isDefault = false,
            files = files.toList(),
        )

    private fun file(
        role: String,
        name: String,
    ) = ModelFile(role, name, "sha", "https://example.invalid/$name")

    @Test
    fun `resolves a role under the model dir`() {
        File(root, "encoder.onnx").writeText("weights")
        val files = ModelFiles(root, entry(file("encoder", "encoder.onnx")))

        assertEquals(File(root, "encoder.onnx").absolutePath, files["encoder"])
    }

    @Test
    fun `a multi-file role resolves to the directory its files land in`() {
        File(root, "tokenizer").mkdirs()
        File(root, "tokenizer/vocab.json").writeText("v")
        File(root, "tokenizer/merges.txt").writeText("m")
        val files =
            ModelFiles(
                root,
                entry(
                    file("tokenizer", "tokenizer/vocab.json"),
                    file("tokenizer", "tokenizer/merges.txt"),
                ),
            )

        assertEquals(File(root, "tokenizer").absolutePath, files["tokenizer"])
    }

    @Test
    fun `a directory role fails naming the member that is missing`() {
        File(root, "tokenizer").mkdirs()
        File(root, "tokenizer/vocab.json").writeText("v")
        val files =
            ModelFiles(
                root,
                entry(
                    file("tokenizer", "tokenizer/vocab.json"),
                    file("tokenizer", "tokenizer/merges.txt"),
                ),
            )

        val error = assertFailsWith<IllegalArgumentException> { files["tokenizer"] }

        assertEquals("missing model file: tokenizer/merges.txt", error.message)
    }

    @Test
    fun `an unknown role fails naming it`() {
        val files = ModelFiles(root, entry())

        val error = assertFailsWith<IllegalStateException> { files["joiner"] }

        assertEquals("model catalog has no joiner entry", error.message)
    }

    @Test
    fun `a missing file fails naming it`() {
        val files = ModelFiles(root, entry(file("encoder", "encoder.onnx")))

        val error = assertFailsWith<IllegalArgumentException> { files["encoder"] }

        assertEquals("missing model file: encoder.onnx", error.message)
    }
}
