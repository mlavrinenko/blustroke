package com.blustroke.app

/**
 * The offline separator: one mixture patch of 16 kHz mono floats in, the two
 * separated streams out. The native shim that runs it is a separate build
 * step (`just android separator-native`); when it is not packaged, [available]
 * is false and the overlapped-speech switch reports itself unavailable rather
 * than failing at the first overlap.
 */
interface Separator {
    /** The two streams of [samples], or null when the model cannot run. */
    fun separate(samples: FloatArray): List<FloatArray>?

    /** Releases the native model. */
    fun release()
}

/**
 * [Separator] over the JNI shim (android/app/src/main/cpp/separator_jni.c),
 * which links against the same `libonnxruntime.so` sherpa ships. The model is
 * the catalog's pinned SepFormer export; the shim handles both output shapes
 * the exports use, so a model swap stays a file change.
 */
internal class NativeSeparator private constructor(
    private var handle: Long,
) : Separator {
    override fun separate(samples: FloatArray): List<FloatArray>? = nativeSeparate(handle, samples)?.toList()

    override fun release() {
        val current = handle
        handle = 0
        if (current != 0L) {
            nativeRelease(current)
        }
    }

    companion object {
        /**
         * Four threads measured RTF 2.1 against two's 3.2 on the Honor; the
         * two big cores cap it, so more threads buy nothing.
         */
        const val THREADS: Int = 4

        /** True when the shim is packaged in this build. */
        val available: Boolean by lazy {
            runCatching { System.loadLibrary("blustroke-separator") }.isSuccess
        }

        /** Loads [modelPath]; null when the shim or the model cannot load. */
        fun build(
            modelPath: String,
            threads: Int = THREADS,
        ): NativeSeparator? {
            if (!available) {
                return null
            }
            val handle = nativeCreate(modelPath, threads)
            return if (handle == 0L) null else NativeSeparator(handle)
        }

        @JvmStatic
        private external fun nativeCreate(
            modelPath: String,
            threads: Int,
        ): Long

        @JvmStatic
        private external fun nativeSeparate(
            handle: Long,
            samples: FloatArray,
        ): Array<FloatArray>?

        @JvmStatic
        private external fun nativeRelease(handle: Long)
    }
}
