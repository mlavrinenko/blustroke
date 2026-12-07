package com.blustroke.app

import java.io.File

/** Resolves a catalog [entry]'s file roles to their on-device absolute paths. */
internal class ModelFiles(
    private val modelDir: File,
    entry: ModelEntry,
) {
    private val byRole = entry.files.groupBy { it.role }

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
