package com.blustroke.app

import java.io.File

/**
 * Resolves the active model and where each entry's files live on disk.
 *
 * Models are stored one directory per entry under `<base>/models/<id>`, so two
 * entries never collide on a shared file name (`decoder`, `tokens`). The
 * single-model layout that shipped first put the files directly in [base]; a
 * fresh app migrates those into the default entry's directory, so an upgrade
 * keeps working without a re-download.
 *
 * Everything here is pure file logic over the entries and the file system, so
 * it is exercised by JVM tests without an Android framework.
 */
object ModelSelection {
    const val MODELS_DIR: String = "models"

    /** The directory that holds every per-model subdirectory. */
    fun modelsRoot(base: File): File = File(base, MODELS_DIR)

    /** The directory holding [id]'s files. */
    fun modelDir(
        base: File,
        id: String,
    ): File = File(modelsRoot(base), id)

    /**
     * The entry named by [storedId], or the default entry when it is null or no
     * longer in the catalog. Throws on an empty catalog.
     */
    fun resolve(
        entries: List<ModelEntry>,
        storedId: String?,
    ): ModelEntry = entries.firstOrNull { it.id == storedId } ?: entries.first { it.isDefault }

    /** True when every file of [entry] exists in its directory and hashes true. */
    fun installed(
        base: File,
        entry: ModelEntry,
    ): Boolean = ModelStore.missing(modelDir(base, entry.id), entry.files).isEmpty()

    /** The catalog files still missing or corrupt for [entry]. */
    fun missing(
        base: File,
        entry: ModelEntry,
    ): List<ModelFile> = missing(base, entry.id, entry.files)

    /** The catalog files still missing or corrupt for [id]'s [files]. */
    fun missing(
        base: File,
        id: String,
        files: List<ModelFile>,
    ): List<ModelFile> = ModelStore.missing(modelDir(base, id), files)

    /** The catalog files still missing or corrupt for the diarization [bundle]. */
    fun missing(
        base: File,
        bundle: DiarizationBundle,
    ): List<ModelFile> = missing(base, bundle.id, bundle.files)

    /**
     * Moves a legacy flat install from [base]'s root into the default entry's
     * directory. Only files that already hash against the default entry's pins
     * are adopted, so an unrelated stray file is left alone. Returns the file
     * names moved; empty on a fresh install or when the default is complete.
     */
    fun migrateLegacy(
        base: File,
        entries: List<ModelEntry>,
    ): List<String> {
        val default = entries.first { it.isDefault }
        val dir = modelDir(base, default.id)
        val moved = mutableListOf<String>()
        for (file in default.files) {
            val target = File(dir, file.name)
            if (target.isFile) continue
            val legacy = File(base, file.name)
            if (!ModelStore.matches(legacy, file.sha256)) continue
            dir.mkdirs()
            if (!legacy.renameTo(target)) {
                legacy.copyTo(target, overwrite = true)
                legacy.delete()
            }
            moved.add(file.name)
        }
        return moved
    }
}
