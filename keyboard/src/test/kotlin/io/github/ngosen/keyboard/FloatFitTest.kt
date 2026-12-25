package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatFitTest {
    private val area = FloatFit.Area(10, 80, 1070, 2200)

    @Test
    fun widthFollowsTheShortSideWithinItsBounds() {
        assertEquals(295.92f, FloatFit.widthDp(411f), 0.01f)
        assertEquals(280f, FloatFit.widthDp(360f), 0f)
        assertEquals(320f, FloatFit.widthDp(800f), 0f)
    }

    @Test
    fun rowsKeepTheirShapeUntilTheScreenIsTooShort() {
        assertEquals(46f, FloatFit.rowHeight(346f, 4, 400f, 32f), 0.01f)
        assertEquals(40f, FloatFit.rowHeight(346f, 5, 200f, 32f), 0.01f)
        assertEquals(32f, FloatFit.rowHeight(346f, 5, 100f, 32f), 0f)
    }

    @Test
    fun aSpotLeadsBackToWhereTheBoardStood() {
        val spot = FloatFit.spot(100, 900, area, 700, 600)
        assertEquals(100f, FloatFit.left(spot, area, 700).toFloat(), 1f)
        assertEquals(900f, FloatFit.top(spot, area, 600).toFloat(), 1f)
    }

    @Test
    fun aTallerPageGrowsUpwards() {
        val spot = FloatFit.spot(100, 900, area, 700, 600)
        assertEquals(1500f, FloatFit.top(spot, area, 700) + 700f, 1f)
    }

    @Test
    fun theBoardStaysInsideWhateverWasStored() {
        for (spot in listOf(FloatFit.Spot(-9f, -9f), FloatFit.Spot(9f, 9f), FloatFit.Spot.default(true))) {
            val left = FloatFit.left(spot, area, 700)
            val top = FloatFit.top(spot, area, 600)
            assertTrue(left >= area.left && left + 700 <= area.right)
            assertTrue(top >= area.top && top + 600 <= area.bottom)
        }
        // Larger than the area: from its top left.
        assertEquals(area.left, FloatFit.left(FloatFit.Spot(1f, 1f), area, 5000))
        assertEquals(area.top, FloatFit.top(FloatFit.Spot(1f, 1f), area, 5000))
    }

    @Test
    fun aDamagedSpotIsTheDefault() {
        val spot = FloatFit.Spot(0.25f, 0.5f)
        assertEquals(spot, FloatFit.Spot.decode(spot.encode(), landscape = false))
        for (bad in listOf(null, "", "1", "a,b", "NaN,1")) {
            assertEquals(FloatFit.Spot.default(true), FloatFit.Spot.decode(bad, landscape = true))
        }
    }
}
