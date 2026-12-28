package com.blustroke.app

internal fun ModelEntry.tinyAsrLanguage(hint: Language?): String = (hint?.takeIf(languages::supports) ?: languages.languages.first()).tag

internal data class TinyUpdate(
    val words: List<RecognizedWord>,
    val final: Boolean = false,
)

internal interface TinyStream {
    /** Null ends the input and forces a final full-context pass. */
    fun step(samples: FloatArray?): List<TinyUpdate>

    fun reset()

    fun release()
}

internal class TinyAsrSession(
    private val stream: TinyStream,
    cap: SegmentCap,
) : LedgerEngine() {
    private val limit = cap.seconds?.let { (it * SherpaSession.SAMPLE_RATE).toLong() }
    private var samples = 0L
    private var segmentStart = 0L
    private var origin = 0f
    private var base = 0f
    private var committed = ""
    private val frozen = mutableListOf<RecognizedWord>()
    private var partial = emptyList<RecognizedWord>()

    @Synchronized
    override fun sessionSeconds(): Float = origin + samples.toFloat() / SherpaSession.SAMPLE_RATE

    @Synchronized
    override fun feed(chunk: FloatArray): Recognition {
        samples += chunk.size
        apply(stream.step(chunk))
        if (limit != null && samples - segmentStart >= limit) {
            val result = flush()
            restart()
            return result
        }
        return snapshot(frozen.isNotEmpty() && partial.isEmpty())
    }

    // A single push can freeze a prefix and replace the tail. The sender takes
    // one segment per tick: retain that immutable prefix until the tail closes.
    private fun apply(updates: List<TinyUpdate>) {
        for (update in updates) {
            val words = update.words.map { it.shifted(origin) }
            if (update.final) {
                frozen.addAll(words)
                partial = emptyList()
            } else {
                partial = words
            }
        }
    }

    private fun snapshot(endpoint: Boolean): Recognition {
        val start = base
        val words = frozen + partial
        ledger.setPartial(words)
        val text = WordTimeline.reconstruct(words)
        val segment = if (committed.isNotEmpty() && text.isNotEmpty()) " $text" else text
        val display = committed + segment
        val closing =
            if (endpoint) {
                committed = display
                frozen.clear()
                partial = emptyList()
                segmentStart = samples
                base = sessionSeconds()
                ledger.commit(start)
            } else {
                words
            }
        return Recognition(display, segment, endpoint, ledger.display(), closing, ledger.lastIndex, start)
    }

    @Synchronized
    fun flush(): Recognition {
        apply(stream.step(null))
        return snapshot(endpoint = true)
    }

    override fun finish(): String = flush().display

    private fun restart() {
        origin = sessionSeconds()
        base = origin
        segmentStart = 0
        samples = 0
        frozen.clear()
        partial = emptyList()
        stream.reset()
    }

    @Synchronized
    override fun discardSegment() {
        ledger.discard()
        restart()
    }

    @Synchronized
    override fun reset() {
        seed("", emptyList())
    }

    @Synchronized
    override fun seed(
        transcript: String,
        words: List<RecognizedWord>,
    ) {
        committed = transcript.trim()
        origin = words.maxOfOrNull { it.endSeconds } ?: 0f
        samples = 0
        if (words.isEmpty()) ledger.reset() else ledger.seed(words)
        restart()
    }

    @Synchronized
    override fun release() = stream.release()
}
