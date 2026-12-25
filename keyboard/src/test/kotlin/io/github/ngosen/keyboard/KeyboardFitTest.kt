package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardFitTest {
    // Sizes in dp, as density 1: the function works in any unit as long as all inputs agree.
    private val padTop = 6f
    private val nav = 20f

    @Test
    fun portraitKeepsTheChosenRowHeight() {
        // 892 dp tall phone, Tall rows, VNI's five rows: 6 + 350 + 20 = 376, well under 58%.
        assertEquals(70f, KeyboardFit.rowHeight(70f, 5, padTop + nav, 892f, landscape = false, minRow = 32f))
    }

    @Test
    fun landscapeCapsRowsAt60Percent() {
        // 412 dp tall sideways: 60% is 247.2, minus 6 dp padding leaves 241.2 for four rows.
        assertEquals(60.3f, KeyboardFit.rowHeight(62f, 4, padTop, 412f, landscape = true, minRow = 32f), 0.01f)
    }

    @Test
    fun smallPortraitScreenIsCappedAt58Percent() {
        // 560 dp tall: cap 324.8, minus 26 leaves 298.8 for five rows.
        assertEquals(59.76f, KeyboardFit.rowHeight(70f, 5, padTop + nav, 560f, landscape = false, minRow = 32f), 0.01f)
    }

    @Test
    fun raiseIsKeptWhenThereIsRoom() {
        val fit = KeyboardFit.fit(62f, 4, padTop + nav, wantedRaise = 26f, screenHeight = 892f, landscape = false, minRow = 32f)
        assertEquals(KeyboardFit.Fit(62f, 26f), fit)
    }

    @Test
    fun raiseGivesWayBeforeTheRows() {
        // 700 dp tall: cap 406; 5 tall rows and padding take 376, so only 30 of the 120 dp raise fit.
        val fit = KeyboardFit.fit(70f, 5, padTop + nav, wantedRaise = 120f, screenHeight = 700f, landscape = false, minRow = 32f)
        assertEquals(70f, fit.rowHeight)
        assertEquals(30f, fit.raise, 0.01f)
    }

    @Test
    fun rowsShrinkOnlyOnceTheRaiseIsGone() {
        val fit = KeyboardFit.fit(62f, 4, padTop, wantedRaise = 40f, screenHeight = 412f, landscape = true, minRow = 32f)
        assertEquals(60.3f, fit.rowHeight, 0.01f)
        assertEquals(0f, fit.raise)
    }

    // With gesture navigation the system draws the hide and switch buttons in a 48 dp strip at the
    // bottom of the keyboard window but reports only a 24 dp navigation bar; the other 24 dp is the
    // raise floor.
    @Test
    fun aRaiseThatCoversTheButtonStripIsUnchanged() {
        val fit = KeyboardFit.fit(62f, 4, padTop + 24f, wantedRaise = 26f, screenHeight = 892f, landscape = false, minRow = 32f, raiseFloor = 24f)
        assertEquals(KeyboardFit.Fit(62f, 26f), fit)
    }

    @Test
    fun withNoRaiseTheButtonStripStillGetsItsRoom() {
        val fit = KeyboardFit.fit(62f, 4, padTop + 24f, wantedRaise = 0f, screenHeight = 892f, landscape = false, minRow = 32f, raiseFloor = 24f)
        assertEquals(KeyboardFit.Fit(62f, 24f), fit)
    }

    @Test
    fun theButtonStripCountsAgainstTheCap() {
        // Sideways, 412 dp: 247.2 minus bar 44, padding 6, navigation 24 and the 24 dp floor
        // leaves 149.2 for four rows. The floor stays; the rows give way.
        val fit = KeyboardFit.fit(62f, 4, 44f + padTop + 24f, wantedRaise = 0f, screenHeight = 412f, landscape = true, minRow = 32f, raiseFloor = 24f)
        assertEquals(37.3f, fit.rowHeight, 0.01f)
        assertEquals(24f, fit.raise)
    }

    @Test
    fun rowsNeverShrinkBelowTheMinimum() {
        // A tiny window would give 20 dp rows; keys that small cannot be hit, so the cap gives way.
        assertEquals(32f, KeyboardFit.rowHeight(62f, 5, padTop, 212f, landscape = true, minRow = 32f))
    }

    @Test
    fun uprightKeysUseTheWholeWidth() {
        assertEquals(1080f, KeyboardFit.keyAreaWidth(1080f, 142f, landscape = false), 0.01f)
    }

    @Test
    fun sidewaysKeysTakeTheIphonesShapeCentred() {
        val d = 2.625f
        // 37 dp rows on a 914 dp wide screen: ten keys of about 56 dp, 62% of the width.
        val area = KeyboardFit.keyAreaWidth(914f * d, 37f * d, landscape = true)
        assertEquals(10 * 37f * 1.52f * d, area, 0.5f)
        // The iPhone's own numbers give back its 72%: 40 pt rows on an 852 pt screen.
        assertEquals(0.72f, KeyboardFit.keyAreaWidth(852f, 40f, landscape = true) / 852f, 0.01f)
    }

    @Test
    fun aNarrowSidewaysScreenStillUsesItsWholeWidth() {
        assertEquals(500f, KeyboardFit.keyAreaWidth(500f, 60f, landscape = true), 0.01f)
    }

    private fun assertSides(left: Float, right: Float, s: KeyboardFit.Sides) {
        assertEquals(left, s.left, 0.01f)
        assertEquals(right, s.right, 0.01f)
    }

    @Test
    fun sidewaysKeysStayCentredOnTheScreenAndOutOfTheCutout() {
        // 608 px of keys (40 px rows) on a 1000 px screen: 196 each side, more than a 100 px cutout.
        assertSides(196f, 196f, KeyboardFit.sides(1000f, 40f, true, cutLeft = 100f))
        // A cutout deeper than the centred blank pushes the keys over, keeping their width.
        assertSides(250f, 142f, KeyboardFit.sides(1000f, 40f, true, cutLeft = 250f))
        // Upright the keys fill what the cutout leaves.
        assertSides(80f, 0f, KeyboardFit.sides(1000f, 140f, false, cutLeft = 80f))
        assertSides(0f, 0f, KeyboardFit.sides(1000f, 140f, false))
    }

    @Test
    fun oneHandKeepsTheKeysAgainstItsSide() {
        // 820 px of keys on a 1000 px keyboard, the 180 px left over on the other side.
        assertSides(0f, 180f, KeyboardFit.sides(1000f, 140f, false, hand = KeyboardFit.Hand.LEFT))
        assertSides(180f, 0f, KeyboardFit.sides(1000f, 140f, false, hand = KeyboardFit.Hand.RIGHT))
    }

    @Test
    fun oneHandStaysOutOfACutoutOnItsSide() {
        assertSides(30f, 150f, KeyboardFit.sides(1000f, 140f, false, cutLeft = 30f, hand = KeyboardFit.Hand.LEFT))
        assertSides(150f, 30f, KeyboardFit.sides(1000f, 140f, false, cutRight = 30f, hand = KeyboardFit.Hand.RIGHT))
        // A cutout deeper than the blank narrows the keys rather than pushing them off the screen.
        assertSides(200f, 0f, KeyboardFit.sides(1000f, 140f, false, cutLeft = 200f, hand = KeyboardFit.Hand.RIGHT))
    }

    @Test
    fun oneHandAppliesOnlyToAnUprightPhone() {
        val right = KeyboardFit.Hand.RIGHT
        assertEquals(right, KeyboardFit.hand(right, landscape = false, widthDp = 411f))
        // Sideways the keys already sit centred.
        assertEquals(KeyboardFit.Hand.BOTH, KeyboardFit.hand(right, landscape = true, widthDp = 411f))
        // A tablet or an unfolded phone keeps its whole width.
        assertEquals(KeyboardFit.Hand.BOTH, KeyboardFit.hand(right, landscape = false, widthDp = 673f))
    }

    @Test
    fun anUnknownOneHandSettingIsTheWholeWidth() {
        assertEquals(KeyboardFit.Hand.BOTH, KeyboardFit.Hand.fromId(null))
        assertEquals(KeyboardFit.Hand.BOTH, KeyboardFit.Hand.fromId("middle"))
        assertEquals(KeyboardFit.Hand.LEFT, KeyboardFit.Hand.fromId("left"))
    }

    @Test
    fun theBlankBesideOneHandedKeysTypesNothing() {
        val right = KeyboardFit.sides(1000f, 140f, false, hand = KeyboardFit.Hand.RIGHT)
        // Keys from 180 px; 10 px of slack keeps a touch just past the edge key on it.
        assertTrue(KeyboardFit.beside(100f, 1000f, right, KeyboardFit.Hand.RIGHT, 10f))
        assertFalse(KeyboardFit.beside(175f, 1000f, right, KeyboardFit.Hand.RIGHT, 10f))
        assertFalse(KeyboardFit.beside(999f, 1000f, right, KeyboardFit.Hand.RIGHT, 10f))
        val left = KeyboardFit.sides(1000f, 140f, false, hand = KeyboardFit.Hand.LEFT)
        assertTrue(KeyboardFit.beside(900f, 1000f, left, KeyboardFit.Hand.LEFT, 10f))
        assertFalse(KeyboardFit.beside(825f, 1000f, left, KeyboardFit.Hand.LEFT, 10f))
        // Centred sideways keys keep catching their blank, as before.
        val sideways = KeyboardFit.sides(1000f, 40f, true)
        assertFalse(KeyboardFit.beside(10f, 1000f, sideways, KeyboardFit.Hand.BOTH, 10f))
    }

    @Test
    fun onlyATabletHeldSidewaysTakesTabletKeys() {
        assertTrue(KeyboardFit.tabletSideways(1280, 800, landscape = true))
        assertTrue(KeyboardFit.tabletSideways(1007, 601, landscape = true))
        assertFalse(KeyboardFit.tabletSideways(800, 800, landscape = false))
        // An unfolded phone, and a phone held sideways.
        assertFalse(KeyboardFit.tabletSideways(841, 701, landscape = true))
        assertFalse(KeyboardFit.tabletSideways(1000, 450, landscape = true))
    }

    @Test
    fun aTabletsKeysTakeTheWholeWidthUntilTheUserNarrowsThem() {
        val widest = SidewaysWidth.fromId(null, tablet = true)
        assertSides(0f, 0f, KeyboardFit.sides(1280f, 86f, true, tabletShare = widest.tabletShare))
        assertSides(128f, 128f, KeyboardFit.sides(1280f, 86f, true, tabletShare = SidewaysWidth.NARROW.tabletShare))
        assertEquals(SidewaysWidth.NARROW, SidewaysWidth.fromId(null))
    }

    @Test
    fun aTabletIsKnownUprightToo() {
        assertTrue(KeyboardFit.isTablet(800, 1280, 800, withoutBars = false))
        assertTrue(KeyboardFit.isTablet(601, 935, 601, withoutBars = true))
        // Just too narrow once turned sideways: the keyboard takes a phone's width there.
        assertFalse(KeyboardFit.isTablet(700, 930, 700, withoutBars = false))
        assertFalse(KeyboardFit.isTablet(701, 841, 701, withoutBars = true))
        assertFalse(KeyboardFit.isTablet(841, 701, 701, withoutBars = true))
        assertFalse(KeyboardFit.isTablet(411, 1000, 411, withoutBars = false))
    }
}
