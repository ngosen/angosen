package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShortcutTest {
    @Test
    fun keysAreOneWordInSmallLetters() {
        assertEquals("vn", Shortcut.key(" VN "))
        assertEquals("đc", Shortcut.key("Đc"))
        assertEquals("k2", Shortcut.key("k2"))
        assertNull(Shortcut.key(""))
        assertNull(Shortcut.key("v n"))
        assertNull(Shortcut.key("v.n"))
        assertNull(Shortcut.key("a".repeat(Shortcut.MAX_KEY + 1)))
    }

    @Test
    fun textsKeepToOneLine() {
        // A tab or line break would break the file's one shortcut a line.
        assertEquals("Việt Nam ơi", Shortcut.text(" Việt\tNam\nơi "))
        assertNull(Shortcut.text(" \n "))
        assertEquals(Shortcut.MAX_TEXT, Shortcut.text("x".repeat(Shortcut.MAX_TEXT + 9))!!.length)
    }

    @Test
    fun theOnesHeldKeepTheirTextWhenOthersComeIn() {
        val mine = listOf(Shortcut("vn", "Việt Nam"), Shortcut("ko", "không"))
        val theirs = listOf(Shortcut("ko", "không có"), Shortcut("vn", "Việt Nam"), Shortcut("stk", "0123"))
        val got = Shortcut.merged(mine, theirs)
        assertEquals(Shortcut.Merged(mine + Shortcut("stk", "0123"), added = 1, kept = 1), got)
        assertEquals(Shortcut.Merged(got.list, added = 0, kept = 1), Shortcut.merged(got.list, theirs))
    }
}
