package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelSizeTest {
    private val d = 2.75f

    @Test
    fun aHundredPercentIsTodaysSize() {
        // The size before the setting: 25.7 dp, or 54% of a short key's face.
        assertEquals(25.7f * d, LabelSize.px(100, d, 52 * d), 0.01f)
        assertEquals(0.54f * 40 * d, LabelSize.px(100, d, 40 * d), 0.01f)
    }

    @Test
    fun aLargerSettingGrowsTheLetters() {
        val face = 48 * d
        val normal = LabelSize.px(100, d, face)
        assertTrue(LabelSize.px(130, d, face) > normal * 1.25f)
        assertEquals(normal * 0.8f, LabelSize.px(80, d, face), 0.01f)
    }

    @Test
    fun lettersNeverOutgrowTheKey() {
        // Low keys at the largest setting: the face, not the setting, sets the limit.
        val face = 36 * d
        assertTrue(LabelSize.px(LabelSize.MAX_PERCENT, d, face) <= face * 0.72f + 0.01f)
    }

    @Test
    fun aStoredValueOutOfRangeIsClamped() {
        val face = 48 * d
        assertEquals(LabelSize.px(LabelSize.MAX_PERCENT, d, face), LabelSize.px(500, d, face), 0.01f)
        assertEquals(LabelSize.px(LabelSize.MIN_PERCENT, d, face), LabelSize.px(0, d, face), 0.01f)
        assertEquals(LabelSize.MAX_PERCENT, LabelSize.clamp(133))
        assertEquals(105, LabelSize.clamp(107))
    }

    @Test
    fun aWordWiderThanItsKeyShrinksToFit() {
        // "?123" at 130% on a narrow phone: 52 dp of text on a 42 dp key keeps its size no more.
        assertEquals(30f * 40f / 52f, LabelSize.fitWidth(30f, textWidth = 52f, room = 40f), 0.01f)
        assertEquals(30f, LabelSize.fitWidth(30f, textWidth = 30f, room = 40f), 0.01f)
        assertEquals(30f, LabelSize.fitWidth(30f, textWidth = 52f, room = 0f), 0.01f)
    }
}
