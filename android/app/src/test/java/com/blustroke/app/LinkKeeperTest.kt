package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Pins the one-link ownership decisions [DongleKeeper] delegates to. */
class LinkKeeperTest {
    /** A link handle that records how often it was opened and closed. */
    private class FakeLink {
        var open = false
        var opens = 0
        var closes = 0

        fun connect(): Boolean {
            opens++
            open = true
            return true
        }

        fun close() {
            closes++
            open = false
        }
    }

    private fun keeper(link: () -> FakeLink): LinkKeeper<FakeLink> =
        LinkKeeper(
            create = link,
            isOpen = { it.open },
            open = { it.connect() },
            close = { it.close() },
        )

    @Test
    fun `one link is built and then reused`() {
        var built = 0
        val keeper = keeper { FakeLink().also { built++ } }

        val first = keeper.link()
        val second = keeper.link()

        assertEquals(1, built)
        assertSame(first, second)
    }

    @Test
    fun `connect builds the link and opens it once`() {
        val link = FakeLink()
        val keeper = keeper { link }

        assertTrue(keeper.connect())
        assertTrue(keeper.connect())

        assertEquals(1, link.opens)
    }

    @Test
    fun `a disconnect closes the link and forgets it`() {
        val link = FakeLink()
        val keeper = keeper { link }
        keeper.connect()

        keeper.disconnect()
        keeper.disconnect()

        assertEquals(1, link.closes)
        assertNull(keeper.current())
        assertFalse(link.open)
    }

    @Test
    fun `the next link after a disconnect is a fresh one`() {
        var built = 0
        val keeper = keeper { FakeLink().also { built++ } }

        val first = keeper.link()
        keeper.disconnect()
        val second = keeper.link()

        assertEquals(2, built)
        assertNotSame(first, second)
    }

    @Test
    fun `a failed connect leaves the link for a retry`() {
        val link = FakeLink()
        var attempts = 0
        val keeper =
            LinkKeeper<FakeLink>(
                create = { link },
                isOpen = { it.open },
                open = {
                    attempts++
                    attempts > 1
                },
                close = { it.close() },
            )

        assertFalse(keeper.connect())
        assertTrue(keeper.connect())

        assertEquals(2, attempts)
    }

    @Test
    fun `disconnect before any link does nothing`() {
        val keeper = keeper { FakeLink() }

        keeper.disconnect()

        assertNull(keeper.current())
    }
}
