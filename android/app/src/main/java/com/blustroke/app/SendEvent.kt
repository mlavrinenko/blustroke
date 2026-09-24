package com.blustroke.app

/** How a sent keystroke ended. */
enum class SendOutcome {
    /** The dongle accepted the frame. */
    SENT,

    /** A live link refused or dropped the write. */
    FAILED,

    /** There was no link, so nothing was attempted. */
    NO_LINK,
}

/**
 * One keystroke on the session timeline: [at] is the words' session clock
 * (frozen while paused), [label] is what the user pressed and [outcome] what
 * happened. Array order is the tiebreak when two events share [at].
 */
data class SendEvent(
    val at: Float,
    val label: String,
    val outcome: SendOutcome,
)

/**
 * The send ledger's pure core: stamps one event at the current clock and
 * appends it, keeping call order. The clock is the service's live session
 * seconds while listening and the frozen value while paused, so a send never
 * moves the timeline backwards.
 */
internal object SendTimeline {
    /** One send stamped at [clock]; the caller's order is the tiebreak. */
    fun event(
        clock: Float,
        label: String,
        outcome: SendOutcome,
    ): SendEvent = SendEvent(at = clock, label = label, outcome = outcome)

    /** [existing] with one send appended at [clock]. */
    fun append(
        existing: List<SendEvent>,
        clock: Float,
        label: String,
        outcome: SendOutcome,
    ): List<SendEvent> = existing + event(clock, label, outcome)
}
