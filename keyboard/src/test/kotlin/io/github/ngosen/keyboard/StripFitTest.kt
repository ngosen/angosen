package io.github.ngosen.keyboard

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StripFitTest {
    private fun fifths(room: Float) = FloatArray(3) { room * 0.2f }

    private val NONE = FloatArray(3)

    @Test
    fun paddingStaysWholeWhenWordsShrink() {
        // The take-back button: 60 of padding around a 20-wide word must not shrink with the word.
        val w = StripFit.widths(floatArrayOf(18f, 185f, 49f), floatArrayOf(60f, 0f, 0f), FloatArray(3) { 48f }, 240f)
        assertTrue(w[0] >= 60f + 18f * 0.45f)
        assertEquals(240f, w.sum(), 0.05f)
    }

    @Test
    fun wordsShrinkAlikeSoAWordThatFitsSmallIsNotCut() {
        // A short word gives up room too: both fit at the smallest size, about half of full.
        val w = StripFit.widths(floatArrayOf(79f, 270f, 0f), NONE, FloatArray(3) { 48f }, 240f)
        assertArrayEquals(floatArrayOf(48f, 144f, 48f), w, 0.05f)
    }

    @Test
    fun aCellKeepsItsLeastWidth() {
        // The take-back button needs room for its arrow whatever the word beside it.
        val w = StripFit.widths(floatArrayOf(112f, 500f, 0f), NONE, floatArrayOf(60f, 40f, 40f), 300f)
        assertTrue(w[0] >= 60f)
        assertEquals(300f, w.sum(), 0.05f)
    }

    @Test
    fun cellsThatCannotAllHaveTheirLeastShareTheRowByIt() {
        val w = StripFit.widths(floatArrayOf(500f, 500f, 500f), NONE, floatArrayOf(100f, 100f, 200f), 200f)
        assertArrayEquals(floatArrayOf(50f, 50f, 100f), w, 0.05f)
    }

    @Test
    fun wordsThatFitTheirShareGetEqualCells() {
        assertArrayEquals(floatArrayOf(300f, 300f, 300f), StripFit.widths(floatArrayOf(100f, 290f, 0f), NONE, fifths(900f), 900f), 0.01f)
    }

    @Test
    fun aLongWordTakesRoomFromShortOnes() {
        // "Communication" between two short words: it gets all it needs, they keep the rest.
        val w = StripFit.widths(floatArrayOf(120f, 420f, 110f), NONE, fifths(900f), 900f)
        assertEquals(900f, w.sum(), 0.01f)
        assertTrue(w[1] >= 420f)
        assertTrue(w[0] >= 120f && w[2] >= 110f)
    }

    @Test
    fun aShortWordKeepsAFifthOfTheRow() {
        val w = StripFit.widths(floatArrayOf(10f, 800f, 10f), NONE, fifths(900f), 900f)
        assertEquals(180f, w[0], 0.05f)
        assertEquals(180f, w[2], 0.05f)
        assertEquals(540f, w[1], 0.05f)
    }

    @Test
    fun twoLongWordsShareWhatIsLeftByNeed() {
        val w = StripFit.widths(floatArrayOf(600f, 300f + 100f, 50f), NONE, fifths(900f), 900f)
        assertEquals(180f, w[2], 0.01f)
        assertEquals(720f * 600f / 1000f, w[0], 0.05f)
        assertEquals(720f * 400f / 1000f, w[1], 0.05f)
    }

    @Test
    fun aWordTooWideShrinksButNotBelowTheLeastSize() {
        assertEquals(17f, StripFit.size(200f, 250f, 17f, 12f), 0.001f)
        assertEquals(17f * 250f / 300f, StripFit.size(300f, 250f, 17f, 12f), 0.001f)
        assertEquals(12f, StripFit.size(600f, 250f, 17f, 12f), 0.001f)
    }

    @Test
    fun aWordStillTooWideNarrowsDownToAPoint() {
        assertEquals(1f, StripFit.scale(200f, 250f), 0.001f)
        assertEquals(0.8f, StripFit.scale(250f, 200f), 0.001f)
        assertEquals(StripFit.MIN_SCALE, StripFit.scale(1000f, 200f), 0.001f)
    }
}
