package com.blustroke.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class BlustrokeMarkTest {
    private val xml = DocumentBuilderFactory.newInstance().newDocumentBuilder()
    private val svg = xml.parse(File(requireNotNull(System.getProperty("blustroke.logo")))).documentElement

    private fun generated(folder: String): Element =
        requireNotNull(javaClass.getResourceAsStream("/$folder/blustroke_mark.xml")).use {
            xml.parse(it).documentElement
        }

    @Test
    fun `launcher paper and mark use the README colors`() {
        val paper = svg.getElementsByTagName("rect").item(0) as Element
        val ink = svg.getElementsByTagName("g").item(0) as Element
        val color = generated("values").getElementsByTagName("color").item(0)
        assertEquals(paper.getAttribute("fill"), color.textContent)
        val paths = generated("drawable").getElementsByTagName("path")
        for (i in 0 until paths.length) {
            assertEquals(ink.getAttribute("stroke"), (paths.item(i) as Element).getAttribute("android:strokeColor"))
        }
    }

    @Test
    fun `the 48 unit mark preserves every SVG path`() {
        val vector = generated("drawable")
        assertEquals("48", vector.getAttribute("android:viewportWidth"))
        assertEquals("48", vector.getAttribute("android:viewportHeight"))
        for (dimension in listOf("width", "height")) {
            assertEquals("48dp", vector.getAttribute("android:$dimension"))
        }
        val source = svg.getElementsByTagName("path")
        val paths = vector.getElementsByTagName("path")
        assertEquals(source.length, paths.length)
        for (i in 0 until paths.length) {
            val expected = (source.item(i) as Element).getAttribute("d")
            assertEquals(expected, (paths.item(i) as Element).getAttribute("android:pathData"))
        }
    }
}
