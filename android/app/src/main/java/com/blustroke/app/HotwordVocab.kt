package com.blustroke.app

import android.content.Context
import android.util.Log
import java.io.File

/**
 * Materializes a model's committed hotword vocab into a real file, because
 * sherpa's native encoder takes a path, never an [android.content.res.AssetManager].
 * The asset is copied on every session build — it is a few kilobytes, and an
 * app upgrade that ships a new vocab must not leave the old copy in force.
 */
object HotwordVocab {
    private const val TAG = "BlustrokeHotwords"
    private const val DIR = "hotwords"

    /** The vocab file for [vocabulary], or null when its asset cannot be read. */
    fun ensure(
        context: Context,
        vocabulary: HotwordVocabulary,
    ): File? =
        runCatching {
            val target = File(context.filesDir, "$DIR/${vocabulary.asset}")
            target.parentFile?.mkdirs()
            context.assets.open("$DIR/${vocabulary.asset}").use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            target
        }.onFailure {
            Log.e(TAG, "cannot read the ${vocabulary.asset} hotword vocab", it)
            LogBus.log(LogLevel.ERROR, "hotwords: cannot read the ${vocabulary.asset} vocabulary")
        }.getOrNull()
}
