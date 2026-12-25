package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StripShapeTest {
    private fun place(shape: StripShape, needs: FloatArray, row: Float, before: Float = 48f, after: Float = 52f) =
        shape.place(needs, FloatArray(needs.size) { 12f }, FloatArray(needs.size) { 20f }, row, before, after, 275f, 160f, 1f)

    @Test
    fun theShapeFollowsTheKeysAndTheScreen() {
        assertEquals(StripShape.THREE, StripShape.of(412f, halves = false, wide = false))
        // A phone sideways, at the widest keys and split.
        assertEquals(StripShape.THREE, StripShape.of(786f, halves = false, wide = false))
        assertEquals(StripShape.HALVES, StripShape.of(904f, halves = true, wide = false))
        // A tablet upright, sideways, and one-handed; a phone unfolded.
        assertEquals(StripShape.HALVES, StripShape.of(790f, halves = true, wide = true))
        assertEquals(StripShape.FIVE, StripShape.of(1280f, halves = false, wide = true))
        assertEquals(StripShape.THREE, StripShape.of(560f, halves = false, wide = true))
        assertEquals(StripShape.THREE, StripShape.of(664f, halves = true, wide = true))
    }

    @Test
    fun theBestWordStandsInTheMiddleAndInBothHalves() {
        assertEquals(0, StripShape.THREE.words(false)[1])
        assertEquals(0, StripShape.FIVE.words(false)[2])
        assertEquals(listOf(1, 0, 0, 2), StripShape.HALVES.words(false))
        for (shape in StripShape.entries) {
            val words = shape.words(true)
            assertEquals(1, words.count { it == TAKE_BACK })
            // Its place is just before the best word's, and the next words close up.
            assertEquals(0, words[words.indexOf(TAKE_BACK) + 1])
            assertEquals(shape.words(false).size, words.size)
        }
    }

    @Test
    fun fiveWordsStandTogetherInTheMiddleOfTheBar() {
        val at = place(StripShape.FIVE, FloatArray(5) { 40f }, 1180f)
        assertEquals(160f, at[0].width, 0.01f)
        // The bar is 1280 wide, 48 of it before the row.
        assertEquals(640f - 48f, at[2].left + at[2].width / 2, 0.01f)
    }

    @Test
    fun fiveWordsFillANarrowerBarAndNeverLeaveIt() {
        val at = place(StripShape.FIVE, FloatArray(5) { 40f }, 571f, after = 101f)
        assertEquals(0f, at.first().left, 0.01f)
        assertEquals(571f, at.last().let { it.left + it.width }, 0.05f)
    }

    @Test
    fun aLongWordAmongFiveTakesRoomFromTheOthers() {
        val at = place(StripShape.FIVE, floatArrayOf(40f, 40f, 250f, 40f, 40f), 620f)
        assertTrue("${at[2]}", at[2].width >= 262f)
    }

    @Test
    fun theWordsStandOverTheHalvesAndNotBetween() {
        val at = place(StripShape.HALVES, FloatArray(4) { 40f }, 690f)
        assertEquals(0f, at[0].left, 0.01f)
        assertEquals(275f - 48f, at[1].left + at[1].width, 0.05f)
        assertEquals(690f - (275f - 52f), at[2].left, 0.05f)
        assertEquals(690f, at[3].left + at[3].width, 0.05f)
        assertEquals(false, StripShape.HALVES.joined(1))
        assertEquals(true, StripShape.HALVES.joined(0))
    }

    @Test
    fun threeWordsStandAsBefore() {
        val at = place(StripShape.THREE, FloatArray(3) { 40f }, 302f)
        for (span in at) assertEquals(100f, span.width, 0.01f)
        assertEquals(listOf(0f, 101f, 202f), at.map { it.left })
    }
}
