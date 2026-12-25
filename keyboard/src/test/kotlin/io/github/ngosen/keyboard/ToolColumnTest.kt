package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ToolColumnTest {
    // The emulator sideways: column 147 px wide from y 545 to 940, three 115 px buttons.
    private val room = 147f
    private val top = 545f
    private val bottom = 940f
    private val need = 3 * 115f

    @Test
    fun noHoleKeepsTheColumnAtTheEdge() {
        assertEquals(ToolColumn.Place(0f, top), ToolColumn.place(200f, room, top, bottom, need, null))
    }

    @Test
    fun aHoleAboveTheButtonsChangesNothing() {
        val hole = ToolColumn.Hole(136f, 455f, 560f)
        // Buttons centred: from 570 to 915.
        assertEquals(ToolColumn.Place(0f, top), ToolColumn.place(200f, room, top, bottom, need, hole))
    }

    @Test
    fun aHoleBesideTheButtonsSendsThemPastItWhenTheBlankIsDeep() {
        val hole = ToolColumn.Hole(120f, 455f, 600f)
        assertEquals(ToolColumn.Place(120f, top), ToolColumn.place(300f, room, top, bottom, need, hole))
    }

    @Test
    fun otherwiseTheButtonsMoveBelowTheHole() {
        // Two 150 px buttons centred from 592: the hole reaches 600; below it 340 px hold them.
        val hole = ToolColumn.Hole(136f, 455f, 600f)
        assertEquals(ToolColumn.Place(0f, 600f), ToolColumn.place(174f, room, top, bottom, 2 * 150f, hole))
        // Two 115 px buttons centred from 627 already clear it.
        assertEquals(ToolColumn.Place(0f, top), ToolColumn.place(174f, room, top, bottom, 2 * 115f, hole))
    }

    @Test
    fun noRoomBelowOrBesideSendsThemBackToTheBar() {
        val hole = ToolColumn.Hole(136f, 455f, 700f)
        assertNull(ToolColumn.place(174f, room, top, bottom, need, hole))
    }

    @Test
    fun aNarrowBlankNeverHoldsTheColumn() {
        assertNull(ToolColumn.place(100f, room, top, bottom, need, null))
    }

    @Test
    fun aCornerHoleLowDownIsAvoidedToo() {
        // A corner hole turned to the bottom of the edge, beside the lowest button.
        val hole = ToolColumn.Hole(90f, 850f, 1000f)
        assertEquals(ToolColumn.Place(90f, top), ToolColumn.place(250f, room, top, bottom, need, hole))
        assertNull(ToolColumn.place(200f, room, top, bottom, need, hole))
    }
}
