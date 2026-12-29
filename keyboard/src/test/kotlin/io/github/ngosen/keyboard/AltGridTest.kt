package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AltGridTest {
    /** The grid as read, top row first, "·" for an empty cell. */
    private fun shown(alternates: String): String {
        val grid = AltGrid(200f, alternates.length, 411f, 1f)
        val columns = alternates.indices.maxOf(grid::column) + 1
        return (grid.rows - 1 downTo 0).joinToString("/") { row ->
            (0 until columns).joinToString("") { column ->
                val at = alternates.indices.filter { grid.row(it) == row && grid.column(it) == column }
                assertTrue("$alternates $row $column", at.size <= 1)
                at.firstOrNull()?.let { alternates[it].toString() } ?: "·"
            }
        }
    }

    @Test
    fun theFirstIsInTheMiddleOfTheBottomRow() {
        assertEquals("·âă/ảãạ/à@á", shown("@àáảãạâă"))
        assertEquals("·ê·/ẻẽẹ/è3é", shown("3èéẻẽẹê"))
        assertEquals("ỉĩị/ì8í", shown("8ìíỉĩị"))
        assertEquals("$" + "đ", shown("$" + "đ"))
        assertEquals("1", shown("1"))
    }

    @Test
    fun aShortWayInItsDirectionChoosesEach() {
        for (count in listOf(1, 2, 6, 7, 8)) {
            val grid = AltGrid(200f, count, 411f, 2f)
            for (i in 0 until count) {
                val dx = (grid.column(i) - grid.column(0)) * 64f
                val dy = -grid.row(i) * 64f
                assertEquals("$count $i", i, grid.indexAt(dx, dy))
            }
        }
    }

    @Test
    fun aSingleRowGoesToTheRightOfTheFirst() {
        val grid = AltGrid(80f, 4, 411f, 1f, oneRow = true)
        assertEquals(1, grid.rows)
        assertEquals(listOf(0, 1, 2, 3), (0..3).map(grid::column))
        assertEquals(listOf(0, 0, 1, 2, 3, 3), listOf(-40f, 10f, 16f, 64f, 96f, 300f).map { grid.indexAt(it, -40f, 80f) })
    }

    @Test
    fun aDriftingFingerKeepsTheFirst() {
        val grid = AltGrid(41f, 8, 411f, 1f)
        for (dx in listOf(-14f, 0f, 14f)) for (dy in listOf(-14f, 0f, 14f)) assertEquals(0, grid.indexAt(dx, dy))
    }

    @Test
    fun pastTheGridOrOnAnEmptyCellTheNearestInThatRowIsChosen() {
        val a = AltGrid(200f, 8, 411f, 1f)
        assertEquals(1, a.indexAt(-300f, 0f))
        assertEquals(2, a.indexAt(300f, 200f))
        assertEquals(6, a.indexAt(-32f, -64f))
        assertEquals(7, a.indexAt(40f, -400f))
        assertEquals(6, AltGrid(200f, 7, 411f, 1f).indexAt(60f, -64f))
    }

    @Test
    fun aKeyAtTheScreensEdgeStillReachesItsSide() {
        val a = AltGrid(27f, 8, 360f, 1f)
        assertEquals(1, a.indexAt(-12f, 0f, fromX = 14.8f))
        assertEquals(3, a.indexAt(-12f, -32f, fromX = 14.8f))
        assertEquals(2, a.indexAt(32f, 0f, fromX = 14.8f))
        assertEquals(0, a.indexAt(-6f, 0f, fromX = 14.8f))
        assertEquals(2, AltGrid(333f, 8, 360f, 1f).indexAt(12f, 0f, fromX = 345.2f))
    }

    @Test
    fun theGridStaysOnScreen() {
        for (width in listOf(320f, 360f, 411f, 840f)) for (count in 1..8) for (tenth in 0..10) {
            val grid = AltGrid(tenth * width / 10, count, width, 1f)
            assertTrue(grid.left >= 4f && grid.left + grid.boxWidth <= width - 4f)
        }
    }
}
