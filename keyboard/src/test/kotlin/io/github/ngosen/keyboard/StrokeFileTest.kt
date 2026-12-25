package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StrokeFileTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val a = Geometry(Layouts.LETTERS, 1000f, 400f)
    private val b = Geometry(Layouts.LETTERS, 900f, 400f)
    private val stroke = "{\"kind\":\"stroke\"}"
    private val tap = "{\"kind\":\"tap\"}"
    private val store by lazy { StrokeFile(folder.root.resolve("strokes")) }

    private fun kinds() = store.file.readLines().map { Regex("\"kind\":\"(\\w+)\"").find(it)!!.groupValues[1] }

    @Test
    fun theKeysAreWrittenOnceForTheStrokesOverThem() {
        for (page in listOf(a, a, b)) store.add(stroke, page, 2f)
        assertEquals(listOf("page", "stroke", "stroke", "page", "stroke"), kinds())
        assertEquals(StrokeFile.Kept(3, true), store.kept())
    }

    @Test
    fun aFileOfTapsOnlyIsStillSomethingToDelete() {
        assertEquals(StrokeFile.Kept(0, false), store.kept())
        store.add(tap, a, 2f)
        assertEquals(StrokeFile.Kept(0, true), store.kept())
        assertTrue(store.clear())
        assertEquals(StrokeFile.Kept(0, false), store.kept())
        store.add(stroke, a, 2f)
        assertEquals(listOf("page", "stroke"), kinds())
    }

    @Test
    fun aLineCutShortSpoilsNoLineAfterIt() {
        store.add(stroke, a, 2f)
        store.file.appendText("{\"kind\":\"stro")
        store.add(stroke, a, 2f)
        val lines = store.file.readLines()
        assertEquals("{\"kind\":\"stro", lines[2])
        assertEquals(SwipeLog.page(a, 2f), lines[3])
        assertEquals(stroke, lines[4])
    }
}
