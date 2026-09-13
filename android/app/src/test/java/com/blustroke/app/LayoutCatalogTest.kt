package com.blustroke.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LayoutCatalogTest {

    @Test
    fun `an unknown or missing layout id falls back to the default`() {
        assertEquals("us", LayoutCatalog.resolve(null).id)
        assertEquals("us", LayoutCatalog.resolve("gone").id)
        assertEquals("ru", LayoutCatalog.resolve("ru").id)
    }

    @Test
    fun `every built-in has a unique id and a display name`() {
        val ids = LayoutCatalog.builtIn.map { it.id }
        assertEquals(ids.size, ids.distinct().size)
        assertTrue(LayoutCatalog.builtIn.all { it.name.isNotBlank() })
        assertTrue(LayoutCatalog.builtIn.any { it.id == LayoutCatalog.DEFAULT_ID })
    }
}
