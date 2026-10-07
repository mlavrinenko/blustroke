package com.blustroke.app

import java.io.File

/**
 * Resolves a catalog [entry]'s file roles to their on-device absolute paths.
 * The role map is built once; every lookup requires the catalog to name the
 * role and every file it gives that role to exist. A role with several files
 * resolves to the directory they land in — Qwen3's tokenizer is a directory of
 * vocab, merges and config — so the builder receives the path sherpa wants.
 * Both session builders — streaming [SherpaSession] and offline
 * [OfflineSession] — resolve through it, so the catalog stays the single
 * source of file names.
 */
internal class ModelFiles(
    private val modelDir: File,
    entry: ModelEntry,
) {
    private val byRole = entry.files.groupBy { it.role }

    /**
     * The absolute path of the file the catalog gives [role], or of their
     * common directory when it gives several. The file name may carry the
     * role's subdirectory (`tokenizer/vocab.json`).
     */
    operator fun get(role: String): String {
        val files = byRole[role] ?: error("model catalog has no $role entry")
        val onDevice = files.map { File(modelDir, it.name) }
        for ((index, file) in onDevice.withIndex()) {
            require(file.isFile) { "missing model file: ${files[index].name}" }
        }
        if (onDevice.size == 1) {
            return onDevice.single().absolutePath
        }
        val parent = onDevice.first().parentFile
        require(parent != null && onDevice.all { it.parentFile == parent }) {
            "the catalog's $role files do not share a directory"
        }
        return parent.absolutePath
    }
}
