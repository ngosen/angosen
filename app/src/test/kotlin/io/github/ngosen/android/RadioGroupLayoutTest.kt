package io.github.ngosen.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Settings rows holding a radio button must sit alone in their group: `radioRows` checks it
 * when the screen opens and stops the app otherwise, which no other test reaches.
 */
class RadioGroupLayoutTest {
    private fun Element.children(): List<Element> =
        (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<Element>()

    // A choice is a row holding one radio button, or a radio button drawn as a cell of its own.
    private fun Element.isChoice(): Boolean =
        tagName == "RadioButton" || tagName == "LinearLayout" && children().count { it.tagName == "RadioButton" } == 1

    @Test
    fun radioRowsSitAloneInTheirGroups() {
        val layouts = File("src/main/res/layout").listFiles { f -> f.extension == "xml" }.orEmpty()
        assertTrue("no layouts found from ${File(".").absolutePath}", layouts.isNotEmpty())
        var groups = 0
        for (file in layouts) {
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val all = doc.getElementsByTagName("*")
            for (i in 0 until all.length) {
                val group = all.item(i) as Element
                val rows = group.children()
                // A choice needs company: a lone radio button is the control inside its row.
                if (rows.count { it.isChoice() } < 2) continue
                groups++
                val strays = rows.filterNot { it.isChoice() }.map { it.getAttribute("android:id").ifEmpty { it.tagName } }
                assertEquals("${file.name}: ${group.getAttribute("android:id")} holds", emptyList<String>(), strays)
            }
        }
        assertTrue("no radio groups found", groups > 0)
    }
}
