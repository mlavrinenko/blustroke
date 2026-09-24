package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Pins the send ledger's stamping rule without a service: a send is stamped at
 * the clock it is handed, and the list keeps call order when two share it.
 */
class SendTimelineTest {
    @Test
    fun `a send is stamped at the clock it is handed`() {
        val event = SendTimeline.event(1.25f, "Enter", SendOutcome.SENT)

        assertEquals(1.25f, event.at)
        assertEquals("Enter", event.label)
        assertEquals(SendOutcome.SENT, event.outcome)
    }

    @Test
    fun `two sends at the same frozen clock keep their order`() {
        var sends = SendTimeline.append(emptyList(), 2f, "Enter", SendOutcome.SENT)
        sends = SendTimeline.append(sends, 2f, "Ctrl+Enter", SendOutcome.NO_LINK)

        assertEquals(listOf("Enter", "Ctrl+Enter"), sends.map { it.label })
        assertEquals(listOf(2f, 2f), sends.map { it.at })
        assertEquals(listOf(SendOutcome.SENT, SendOutcome.NO_LINK), sends.map { it.outcome })
    }

    @Test
    fun `later sends append after earlier ones rather than sort`() {
        var sends = SendTimeline.append(emptyList(), 3f, "Tab", SendOutcome.FAILED)
        sends = SendTimeline.append(sends, 1f, "Esc", SendOutcome.SENT)

        assertEquals(listOf("Tab", "Esc"), sends.map { it.label })
    }

    @Test
    fun `appending leaves the input list untouched`() {
        val before = listOf(SendTimeline.event(0f, "Enter", SendOutcome.SENT))

        val after = SendTimeline.append(before, 1f, "Tab", SendOutcome.SENT)

        assertEquals(1, before.size)
        assertEquals(2, after.size)
    }
}
