package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class HardKeyTest {
    private fun of(
        keyCode: Int = 29,
        char: Int = 'a'.code,
        shortcut: Boolean = false,
    ) = HardKey.of(keyCode, char, shortcut)

    @Test
    fun aLetterOrSpaceIsTypedThroughTheEngine() {
        assertEquals(HardKey.Text("a"), of())
        assertEquals(HardKey.Text("A"), of(char = 'A'.code))
        assertEquals(HardKey.Text(" "), of(keyCode = 62, char = ' '.code))
        assertEquals(HardKey.Text("7"), of(keyCode = 14, char = '7'.code))
    }

    @Test
    fun backspaceAndEnterGoThroughTheComposer() {
        assertEquals(HardKey.Backspace, of(keyCode = HardKey.DEL, char = 0))
        assertEquals(HardKey.Enter, of(keyCode = HardKey.ENTER, char = '\n'.code))
        assertEquals(HardKey.Enter, of(keyCode = HardKey.NUMPAD_ENTER, char = '\n'.code))
    }

    @Test
    fun shortcutsAndKeysWithoutTextGoToTheApp() {
        // Ctrl+C, Alt+Tab, Meta: the app or the system handles them.
        assertEquals(HardKey.Pass, of(shortcut = true))
        assertEquals(HardKey.Pass, of(keyCode = HardKey.DEL, char = 0, shortcut = true))
        // Arrows, Tab, Escape, Delete forward, volume: nothing to type.
        assertEquals(HardKey.Pass, of(keyCode = 21, char = 0))
        assertEquals(HardKey.Pass, of(keyCode = 61, char = '\t'.code))
        assertEquals(HardKey.Pass, of(keyCode = 112, char = 0))
    }

    @Test
    fun aDeadKeyIsLeftToTheApp() {
        // A dead accent combines with the next key in the app's own way.
        assertEquals(HardKey.Pass, of(char = HardKey.COMBINING_ACCENT or 0x0301))
    }
}
