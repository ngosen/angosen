package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EndStripTest {
    private fun place(n: Int, row: Float, half: Float = 0f, need: Float = 20f) = EndStrip.place(
        FloatArray(n) { need }, FloatArray(n) { 12f }, row, before = 48f, after = 52f, half = half, most = 160f, line = 1f,
    )

    @Test
    fun aPhoneSharesTheBar() {
        val two = place(2, 260f)
        assertEquals(0f, two[0].left, 0.01f)
        assertEquals(260f, two[1].left + two[1].width, 0.01f)
        assertEquals(two[0].width, two[1].width, 0.01f)
        assertEquals(6, place(6, 260f).size)
        assertTrue(place(0, 260f).isEmpty())
    }

    @Test
    fun aLongWordTakesRoomFromTheOthersAndNoneLeavesTheRow() {
        val places = EndStrip.place(FloatArray(6) { if (it == 1) 70f else 12f }, FloatArray(6) { 12f }, 260f, 48f, 52f, 0f, 160f, 1f)
        assertTrue(places[1].width > places[0].width)
        assertTrue(places.last().let { it.left + it.width } <= 260.01f)
    }

    @Test
    fun aWideBarKeepsThemTogetherInTheMiddle() {
        val places = place(2, 900f)
        assertEquals(160f, places[0].width, 0.5f)
        // The middle of the whole bar, buttons counted.
        assertEquals(500f, 48f + places[0].left + 160.5f, 1f)
    }

    @Test
    fun splitKeysGetHalfTheWordsEach() {
        val places = place(3, 900f, half = 300f)
        assertTrue(places[1].let { it.left + it.width } <= 300f - 48f + 0.01f)
        assertTrue(places[2].left >= 900f - (300f - 52f) - 0.01f)
    }
}
