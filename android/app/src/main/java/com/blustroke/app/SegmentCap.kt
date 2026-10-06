package com.blustroke.app

/**
 * The longest one segment may run without a pause: the single value behind the
 * streaming recognizer's no-silence endpoint rule and the offline segment
 * buffer. The cap keeps a pause-free monologue inside one proto frame and
 * bounds the audio an offline pass holds; [UNTIL_PAUSE] removes the cap, so
 * only silence closes a segment.
 *
 * [token] is what the preference store persists, so an absent or unknown value
 * falls back to [TEN], the behaviour before the choice existed.
 */
enum class SegmentCap(
    val token: String,
    val seconds: Float?,
) {
    TEN("10", 10f),
    TWENTY("20", 20f),
    THIRTY("30", 30f),
    UNTIL_PAUSE("pause", null),
    ;

    companion object {
        /** The cap [token] names, or [TEN] when it names none. */
        fun parse(token: String?): SegmentCap = entries.firstOrNull { it.token == token } ?: TEN
    }
}
