package com.blustroke.app

import android.os.SystemClock
import java.io.File

/**
 * The live-colour end-to-end probe: a WAV fixture is pushed through the same
 * [DiarizationPass] live layer a listening session uses, at the same cadence,
 * so the provisional labels a session would show are logged as they appear.
 *
 * At each endpoint the probe logs `live words:` with the speaker each word
 * carried *before* the accurate pass ran, then submits the endpoint to the
 * pass exactly as the service does, so the offline window relabels the segment
 * and the final timeline is logged as `live final:`. The fixture's `.turns`
 * table scores both lines. No microphone and no Android service, but the pass,
 * extractor, session book, worker and ledger are the production ones.
 */
internal object LiveProbe {
    /** How long to let the worker finish the last window before reading back. */
    private const val DRAIN_MS = 3000L

    /** Runs the fixture in real time, then releases the pass it built. */
    fun run(
        session: SherpaSession,
        samples: FloatArray,
        bundle: DiarizationBundle,
        dir: File,
        cap: Int,
        segmentCap: SegmentCap = SegmentCap.TEN,
        chunkSamples: Int,
        log: (String) -> Unit,
    ) {
        val pass =
            DiarizationPass.build(
                dir,
                bundle,
                cap,
                SystemClock::elapsedRealtime,
                log,
                { message, _ -> log(message) },
                live = true,
                segmentCap = segmentCap,
            ) ?: run {
                log("live: diarization engine failed to load")
                return
            }
        pass.setLiveSink(session::labelLive)
        try {
            var at = 0
            var segments = 0
            while (at < samples.size) {
                val count = minOf(chunkSamples, samples.size - at)
                val chunk = samples.copyOfRange(at, at + count)
                pass.append(chunk)
                val recognition = session.feed(chunk)
                if (recognition.endpoint && recognition.segmentWords.isNotEmpty()) {
                    segments++
                    log("live words: " + recognition.segmentWords.joinToString(" ", transform = ::word))
                    if (!pass.window { offset, runs -> session.relabelSession(runs.map { it.shifted(offset) }) }) {
                        pass.submit(recognition.segmentIndex) { index, runs -> session.labelSegment(index, runs) }
                    }
                }
                at += count
                sleepMillis(count)
            }
            session.finish()
            // The last endpoint's window runs on the worker; give it time to
            // relabel before the timeline is read.
            Thread.sleep(DRAIN_MS)
            val words = session.displayWords()
            log("live final: " + words.joinToString(" ", transform = ::word))
            log("live done: $segments segment(s), ${words.size} word(s)")
        } finally {
            pass.close()
        }
    }

    /** A word as `text:speaker@start-end`, the shape the probe script scores. */
    private fun word(word: RecognizedWord): String =
        "${word.text}:${word.speaker ?: "-"}@%.2f-%.2f".format(word.startSeconds, word.endSeconds)

    /** Sleeps the wall time [samples] of audio take at 16 kHz. */
    private fun sleepMillis(samples: Int) {
        val ms = samples * 1000L / SherpaSession.SAMPLE_RATE
        if (ms > 0) {
            Thread.sleep(ms)
        }
    }
}
