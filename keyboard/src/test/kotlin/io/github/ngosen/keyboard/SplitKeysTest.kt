package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitKeysTest {
    private val g = Geometry(Layouts.LETTERS, 800f, 400f, left = 10f, half = 275f)

    private fun texts(row: Int) = g.keys.filter { it.top == row * 100f && it.key.kind == KeyKind.CHAR }.joinToString("") { it.key.text }

    @Test
    fun theMiddleKeyOfAnOddRowIsInBothHalves() {
        assertEquals("qwertyuiop", texts(0))
        assertEquals("asdfgghjkl", texts(1))
        assertEquals("zxcvvbnm", texts(2))
    }

    @Test
    fun theHalvesFillBothEndsAndOnlySpaceSpansTheGap() {
        for (k in g.keys) {
            assertTrue(k.left >= 9.99f && k.right <= 810.01f)
            val crosses = k.left < 285.01f && k.right > 534.99f
            assertEquals(k.key.toString(), k.key.kind == KeyKind.SPACE, crosses)
        }
        assertEquals(55f, g.keys.first().let { it.right - it.left }, 0.01f)
        // The bottom row's ends line up with the row above.
        val shift = g.keys.first { it.key.kind == KeyKind.SHIFT }
        assertEquals(shift.right, g.keys.first { it.key.kind == KeyKind.SYMBOLS }.right, 0.01f)
        val back = g.keys.first { it.key.kind == KeyKind.BACKSPACE }
        assertEquals(back.left, g.keys.first { it.key.kind == KeyKind.ENTER }.left, 0.01f)
    }

    @Test
    fun aHandRestingInTheGapMeansNoKeyButOneJustAboveSpaceMeansSpace() {
        assertTrue(g.inGap(410f, 50f, 24f))
        assertTrue(g.inGap(410f, 240f, 24f))
        assertFalse(g.inGap(300f, 50f, 24f))
        assertEquals("t", g.keyAt(300f, 50f).key.text)
        assertFalse(g.inGap(410f, 260f, 24f))
        assertEquals(KeyKind.SPACE, g.keyAt(410f, 260f).key.kind)
        assertFalse(g.inGap(410f, 350f, 24f))
        // A little below the bar too, as its slack reaches there.
        assertFalse(g.inGap(410f, 402f, 24f))
        assertEquals(KeyKind.SPACE, g.keyAt(410f, 402f).key.kind)
        assertFalse(Geometry(Layouts.LETTERS, 800f, 400f).inGap(400f, 50f, 0f))
        val c = KeyChooser(TouchHabits()).choose(g, 410f, 260f) { near -> DoubleArray(near.size) { 1.0 } }
        assertEquals(KeyKind.SPACE, c.key.key.kind)
    }

    @Test
    fun aKeyIsNotFollowedAcrossSplitting() {
        val whole = Geometry(Layouts.LETTERS, 800f, 400f)
        val n = whole.keys.first { it.key.text == "n" }
        assertSame(n, g.follow(n, whole))
        val taller = Geometry(Layouts.LETTERS, 800f, 500f, left = 10f, half = 275f)
        val right = g.keys.last { it.key.text == "g" }
        assertNotSame(right, taller.follow(right, g))
        assertEquals(right.left, taller.follow(right, g).left, 0.01f)
    }

    @Test
    fun aPhoneSplitsOnlySidewaysAndOnlyWhenAsked() {
        assertTrue(KeyboardFit.splitFits(800f))
        assertTrue(KeyboardFit.splitFits(914f))
        assertFalse(KeyboardFit.splitFits(411f))
        assertTrue(KeyboardFit.splitAtFirst(600))
        assertFalse(KeyboardFit.splitAtFirst(411))
    }

    @Test
    fun aHalfKeepsItsSizeOnceThereIsRoomForTheGap() {
        assertEquals(550f, KeyboardFit.splitHalf(1600f, 2f), 0.01f)
        assertEquals(550f, KeyboardFit.splitHalf(2560f, 2f), 0.01f)
        val half = KeyboardFit.splitHalf(590f, 1f)
        assertTrue(half < 275f)
        assertTrue(590f - 2 * half >= 1.49f * half / 5)
    }
}
