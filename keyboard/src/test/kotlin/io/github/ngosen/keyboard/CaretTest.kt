package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class CaretTest {
    @Test
    fun stepsByCharactersBothWays() {
        assertEquals(3, Caret.step("Việt Nam", 1, 2))
        assertEquals(0, Caret.step("Việt Nam", 3, -3))
    }

    @Test
    fun stopsAtEitherEnd() {
        assertEquals(4, Caret.step("Việt", 2, 10))
        assertEquals(0, Caret.step("Việt", 2, -10))
        assertEquals(0, Caret.step("", 0, 3))
    }

    @Test
    fun aMarkTypedApartFromItsLetterIsOneStep() {
        // "Viê" then a combining dot below: four chars, three characters.
        val text = "Việt"
        assertEquals(5, Caret.step(text, 2, 1))
        assertEquals(2, Caret.step(text, 5, -1))
    }

    @Test
    fun anEmojiOfTwoCharsIsOneStep() {
        val text = "a😀b"
        assertEquals(3, Caret.step(text, 1, 1))
        assertEquals(1, Caret.step(text, 3, -1))
    }

    @Test
    fun aCaretInsideACharacterStepsFromItsStart() {
        val text = "a😀b"
        assertEquals(3, Caret.step(text, 2, 1))
        assertEquals(0, Caret.step(text, 2, -1))
    }

    @Test
    fun aCaretPastTheTextStartsFromItsEnd() {
        assertEquals(2, Caret.step("abc", 9, -1))
    }

    @Test
    fun anArrowUpOnTheFirstLineIsTold() {
        // The editor ran a caret on the first line to the start.
        assertEquals(true, Caret.upFromFirstLine("Độ nhạy khi rê", 0, 7, 0))
        // From the second line: a line break stands before it, so 0 is a place on the line above.
        assertEquals(false, Caret.upFromFirstLine("ab\ncd", 0, 3, 0))
        assertEquals(false, Caret.upFromFirstLine("\ncd", 0, 2, 0))
        // Landing anywhere else, or reading from the middle of a long text, is not that.
        assertEquals(false, Caret.upFromFirstLine("abc def", 0, 5, 1))
        assertEquals(false, Caret.upFromFirstLine("abc def", 10, 5, 0))
        assertEquals(false, Caret.upFromFirstLine("abc", 0, 0, 0))
    }

    @Test
    fun aSelectionGoesOnFromTheEndThatMoved() {
        assertEquals(3 to 8, Caret.grip(3, 8, anchor = 3))
        // Begun at 8 and drawn back to 3: 3 is the end that moves.
        assertEquals(8 to 3, Caret.grip(3, 8, anchor = 8))
        // Selected in the app: the far end moves.
        assertEquals(3 to 8, Caret.grip(3, 8, anchor = -1))
        assertEquals(5 to 5, Caret.grip(5, 5, anchor = 5))
    }
}
