package com.blustroke.app

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Streams the bytes at [url] into [sink], reporting progress along the way. */
fun interface Fetcher {
    /**
     * Copies the whole response body into [sink] (which the caller owns and
     * closes), invoking [onProgress] with the bytes copied so far and the
     * expected total (or -1 when the server sends no length).
     */
    fun fetch(
        url: String,
        sink: OutputStream,
        onProgress: (Long, Long) -> Unit,
    )
}

/** Thrown when a downloaded file's sha256 does not match its catalog pin. */
class ModelHashMismatch(
    message: String,
) : IOException(message)

/**
 * Detects, verifies and downloads the STT model files.
 *
 * Detection hashes the on-device files, so a partial or corrupted file counts
 * as missing and is re-fetched. Downloads land in a `.part` sibling and are
 * renamed only after the hash verifies, so a failed or interrupted transfer
 * never leaves a file the recognizer could load.
 */
object ModelStore {
    /** Every catalog entry absent from [dir]. Does not hash; cheap. */
    fun absent(
        dir: File,
        catalog: List<ModelFile>,
    ): List<String> = catalog.filterNot { File(dir, it.name).isFile }.map { it.name }

    /** Catalog entries that are absent or whose content hash does not match. */
    fun missing(
        dir: File,
        catalog: List<ModelFile>,
    ): List<ModelFile> = catalog.filterNot { matches(File(dir, it.name), it.sha256) }

    /** True when [file] exists and hashes to [sha256]. */
    fun matches(
        file: File,
        sha256: String,
    ): Boolean = file.isFile && sha256(file) == sha256

    /** The lowercase hex sha256 of [file]'s bytes. */
    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/** Downloads the missing catalog files, verifying each before publishing it. */
object ModelDownloader {
    /**
     * Fetches every entry [ModelStore.missing] reports from [dir], writing each
     * to `<name>.part`, checking its sha256 against the pin, and only then
     * renaming it into place. A name may carry a subdirectory (Qwen3's
     * tokenizer files); its parent is created first. A wrong hash throws
     * [ModelHashMismatch]; the `.part` file is always removed, so no partial
     * transfer is ever used. Already-valid files are left untouched, so a
     * retry resumes at the first file that still needs fetching.
     * [onVerifying] fires between the transfer and the hash check, so a UI can
     * show the verifying state; the verification itself is unchanged.
     */
    fun download(
        dir: File,
        catalog: List<ModelFile>,
        fetcher: Fetcher,
        onVerifying: (ModelFile) -> Unit = {},
        onProgress: (ModelFile, Long, Long) -> Unit,
    ) {
        dir.mkdirs()
        for (entry in ModelStore.missing(dir, catalog)) {
            val part = File(dir, "${entry.name}.part")
            part.parentFile?.mkdirs()
            part.delete()
            try {
                part.outputStream().use { sink ->
                    fetcher.fetch(entry.url, sink) { done, total ->
                        onProgress(entry, done, total)
                    }
                }
                onVerifying(entry)
                if (ModelStore.sha256(part) != entry.sha256) {
                    throw ModelHashMismatch("${entry.name}: sha256 mismatch")
                }
                if (!part.renameTo(File(dir, entry.name))) {
                    throw IOException("cannot rename ${part.name}")
                }
            } finally {
                part.delete()
            }
        }
    }
}

/** A [Fetcher] over platform [HttpURLConnection]; HTTPS only in the catalog. */
object HttpFetcher : Fetcher {
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000

    override fun fetch(
        url: String,
        sink: OutputStream,
        onProgress: (Long, Long) -> Unit,
    ) {
        val connection =
            (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
            }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IOException("HTTP $code for $url")
            }
            val total = connection.contentLengthLong
            connection.inputStream.use { input ->
                val buffer = ByteArray(1 shl 16)
                var done = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    sink.write(buffer, 0, read)
                    done += read
                    onProgress(done, total)
                }
            }
        } finally {
            connection.disconnect()
        }
    }
}
