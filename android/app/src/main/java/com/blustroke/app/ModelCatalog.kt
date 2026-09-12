package com.blustroke.app

import android.content.res.AssetManager

/**
 * One recognized file from the bundled model catalog.
 *
 * [role] is the recognizer's name for the slot (encoder, decoder, joiner,
 * tokens); sherpa-onnx needs to know which file plays which part. [name] is the
 * on-device file name, [sha256] the pinned digest and [url] the HTTPS source.
 */
data class ModelFile(
    val role: String,
    val name: String,
    val sha256: String,
    val url: String,
)

/**
 * Parses the tracked catalog asset that both the app and `just android-models`
 * read, so the file names, URLs and hashes live in exactly one place.
 *
 * The format is one entry per line, whitespace-separated: `role name sha256
 * url`. Blank lines and lines starting with `#` are ignored, so the catalog can
 * carry its own explanatory header.
 */
object ModelCatalog {
    const val ASSET: String = "model-catalog.txt"

    /** Parses [text] into entries; throws if a non-comment line is malformed. */
    fun parse(text: String): List<ModelFile> = text.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .map { line ->
            val parts = line.split(Regex("\\s+"))
            require(parts.size == 4) { "malformed model catalog line: $line" }
            ModelFile(role = parts[0], name = parts[1], sha256 = parts[2], url = parts[3])
        }
        .toList()

    /** Loads [ASSET] and parses it. */
    fun load(assets: AssetManager): List<ModelFile> =
        assets.open(ASSET).bufferedReader().use { parse(it.readText()) }
}
