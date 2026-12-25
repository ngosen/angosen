package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleShapeTest {
    private val density = 2.625f
    private val width = 1080f

    @Test
    fun aMiddleKeysTileFloatsCentredJustAboveIt() {
        val t = BubbleShape.tile(494f, 586f, 1792f, 1932f, width, density)
        assertEquals(540f, (t.left + t.right) / 2, 0.01f)
        assertEquals(92f * 1.5f, t.right - t.left, 0.01f)
        assertEquals(140f * 1.35f, t.bottom - t.top, 0.01f)
        assertEquals(1792f - 10f * density, t.bottom, 0.01f)
    }

    @Test
    fun aTileOverAnotherRowOfKeysRisesFurther() {
        val t = BubbleShape.tile(494f, 586f, 1792f, 1932f, width, density, overKeys = true)
        assertEquals(1792f - 18f * density, t.bottom, 0.01f)
        assertEquals(140f * 1.35f, t.bottom - t.top, 0.01f)
    }

    @Test
    fun anEdgeKeysTileLeansInwardsAndStaysOnScreen() {
        val left = BubbleShape.tile(8f, 100f, 1630f, 1770f, width, density)
        assertEquals(2f * density, left.left, 0.01f)
        assertTrue(left.right > 100f)
        val right = BubbleShape.tile(980f, 1072f, 1630f, 1770f, width, density)
        assertEquals(width - 2f * density, right.right, 0.01f)
        assertTrue(right.left < 980f)
    }

    @Test
    fun aNarrowKeyStillGetsATileTheLetterFits() {
        val t = BubbleShape.tile(500f, 520f, 1792f, 1932f, width, density)
        assertEquals(52f * density, t.right - t.left, 0.01f)
    }

    @Test
    fun aTileWithNoRoomAboveKeepsItsSize() {
        val t = BubbleShape.tile(494f, 586f, 100f, 240f, width, density)
        assertEquals(0f, t.top, 0.01f)
        assertEquals(140f * 1.35f, t.bottom - t.top, 0.01f)
    }
}
