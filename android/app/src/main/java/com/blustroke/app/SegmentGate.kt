package com.blustroke.app

/**
 * Whether the current recognizer segment may be typed, fixed when the segment
 * begins.
 *
 * The link can come and go inside one utterance, so the decision must not move
 * with it: a segment that began while the link was down stays transcript-only
 * even if an explicit link-on lands inside it, and typing starts with the next
 * segment. A segment that began linked stays eligible, so a drop and return
 * heals it rather than stranding the phrase. Pure, so the JVM tests pin the
 * rule without a service.
 */
internal class SegmentGate {
    @Volatile
    private var open = false

    @Volatile
    private var eligible = false

    /** Fixes eligibility on the segment's first word; later calls do not move it. */
    fun observe(
        segment: String,
        linked: Boolean,
    ) {
        if (segment.isNotEmpty() && !open) {
            open = true
            eligible = linked
        }
    }

    /** Whether the segment in progress may be typed. */
    fun eligible(): Boolean = eligible

    /** Closes the segment, returning the eligibility fixed at its start. */
    fun close(): Boolean {
        val fixed = eligible
        open = false
        eligible = false
        return fixed
    }

    /** Forgets the segment without typing it (Clear, Undo, New, restart). */
    fun reset() {
        open = false
        eligible = false
    }
}
