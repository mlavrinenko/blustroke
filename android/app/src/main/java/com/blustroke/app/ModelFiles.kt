package com.blustroke.app

import java.io.File

/**
 * Resolves a catalog [entry]'s file roles to their on-device absolute paths.
 * The role map is built once; every lookup requires the catalog to name the
 * role and the file to exist. Both session builders — streaming
 * [SherpaSession] and offline [OfflineSession] — resolve through it, so the
 * catalog stays the single source of file names.
 */
internal class ModelFiles(
    private val modelDir: File,
    entry: ModelEntry,
) {
    private val byRole = entry.files.associateBy { it.role }

    /** The absolute path of the file the catalog gives [role]. */
    operator fun get(role: String): String {
        val file = byRole[role] ?: error("model catalog has no $role entry")
        val onDevice = File(modelDir, file.name)
        require(onDevice.isFile) { "missing model file: ${file.name}" }
        return onDevice.absolutePath
    }
}
