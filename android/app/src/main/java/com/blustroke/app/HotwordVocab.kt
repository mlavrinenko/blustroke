package com.blustroke.app

import android.content.Context
import android.util.Log
import java.io.File

/** Materializes a hotword vocab asset into a file: sherpa's encoder takes a path, not an AssetManager. */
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
