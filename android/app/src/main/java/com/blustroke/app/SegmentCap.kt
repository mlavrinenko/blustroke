package com.blustroke.app

/** The longest one segment may run without a pause; [UNTIL_PAUSE] removes the cap. */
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
