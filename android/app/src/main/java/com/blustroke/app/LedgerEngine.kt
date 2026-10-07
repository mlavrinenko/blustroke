package com.blustroke.app

/**
 * The word-timeline seam both engines share: one [WordLedger] and the four
 * timeline methods the service and the diarization worker call, synchronized
 * so the audio thread, the sender and the pass worker never race the ledger.
 * The engine-specific parts — feeding, resetting, seeding — stay in each
 * subclass.
 *
 * [ledger] is internal, not protected, so a subclass can reach the whole
 * ledger API; the class is public only because its subclasses are.
 */
abstract class LedgerEngine : EngineSession {
    internal val ledger = WordLedger()

    @Synchronized
    override fun displayWords(): List<RecognizedWord> = ledger.display()

    @Synchronized
    override fun labelSegment(
        index: Long,
        runs: List<SpeakerRun>,
    ): List<RecognizedWord>? = if (ledger.label(index, runs)) ledger.display() else null

    @Synchronized
    override fun labelLive(run: SpeakerRun): List<RecognizedWord> {
        ledger.addLiveRun(run)
        return ledger.display()
    }

    @Synchronized
    override fun relabelSession(runs: List<SpeakerRun>): List<RecognizedWord>? = ledger.labelAll(runs)
}
