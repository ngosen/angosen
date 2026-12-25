package io.github.ngosen.keyboard

import io.github.ngosen.keyboard.Toolbar.Tool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolGridTest {
    private val all = Toolbar.CHOICES.toSet()

    @Test
    fun untouchedItHoldsEveryToolInTheUsualOrder() {
        assertEquals(Toolbar.CHOICES, ToolGrid.decode(null).shown(all))
        assertEquals(ToolGrid(), ToolGrid.decode(ToolGrid().encode()))
    }

    @Test
    fun aToolMovesAmongThoseInSight() {
        val g = ToolGrid().move(Tool.SETTINGS, 0, all)
        assertEquals(listOf(Tool.SETTINGS, Tool.CLIPS), g.shown(all).take(2))
        val last = ToolGrid().move(Tool.CLIPS, 99, all)
        assertEquals(Tool.CLIPS, last.shown(all).last())
    }

    @Test
    fun oneOutOfSightKeepsItsPlaceWhenOthersMove() {
        // As in a password field, without the clipboard and voice.
        val seen = all - Tool.CLIPS - Tool.VOICE
        val g = ToolGrid().move(Tool.SETTINGS, 1, seen)
        assertEquals(listOf(Tool.EDIT, Tool.SETTINGS, Tool.UNDO), g.shown(seen).take(3))
        assertEquals(listOf(Tool.CLIPS, Tool.VOICE, Tool.EDIT, Tool.SETTINGS), g.shown(all).take(4))
    }

    @Test
    fun aHiddenToolGoesAndComesBackToItsPlace() {
        val g = ToolGrid().hide(Tool.UNDO)
        assertFalse(Tool.UNDO in g.shown(all))
        assertEquals(g, ToolGrid.decode(g.encode()))
        assertEquals(ToolGrid(), g.show(Tool.UNDO))
    }

    @Test
    fun droppedWhereItWasItLeavesHiddenToolsInPlace() {
        val g = ToolGrid().hide(Tool.VOICE)
        assertEquals(g, g.move(Tool.CLIPS, 0, g.shown(all).toSet()))
    }

    @Test
    fun theSettingsCannotBeHidden() {
        assertTrue(Tool.SETTINGS in ToolGrid().hide(Tool.SETTINGS).shown(all))
        assertTrue(ToolGrid.decode("-settings,clips").hidden.isEmpty())
    }

    @Test
    fun aStoredGridTakesNewToolsLastAndDropsWhatItCannotRead() {
        val g = ToolGrid.decode("redo,-clips,gone,redo,,grid")
        assertEquals(listOf(Tool.REDO, Tool.CLIPS), g.order.take(2))
        assertEquals(setOf(Tool.CLIPS), g.hidden)
        assertEquals(all, g.order.toSet())
        assertEquals(Toolbar.CHOICES.size, g.order.size)
    }
}
