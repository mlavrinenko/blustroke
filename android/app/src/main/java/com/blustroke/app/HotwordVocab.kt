package com.blustroke.app

import android.content.Context
import android.util.Log
import java.io.File

/**
 * Materializes a committed hotword vocab asset into a real file, because
 * sherpa's native encoder takes a path, never an
 * [android.content.res.AssetManager]. Only bpe-style units need it: a cjkchar
 * model has no asset and its phrases go to the encoder as characters. The
 * asset is copied on every session build — it is a few kilobytes, and an app
 * upgrade that ships a new vocab must not leave the old copy in force.
 */
object HotwordVocab {
    private const val TAG = "BlustrokeHotwords"
    private const val DIR = "hotwords"

    /** The vocab file for [asset], or null when it cannot be read. */
    fun ensure(
        context: Context,
        asset: String,
    ): File? =
        runCatching {
            val target = File(context.filesDir, "$DIR/$asset")
            target.parentFile?.mkdirs()
            context.assets.open("$DIR/$asset").use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            target
        }.onFailure {
            Log.e(TAG, "cannot read the $asset hotword vocab", it)
            LogBus.log(LogLevel.ERROR, "hotwords: cannot read the $asset vocabulary")
        }.getOrNull()
}
