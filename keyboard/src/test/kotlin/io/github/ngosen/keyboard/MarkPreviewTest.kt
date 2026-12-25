package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MarkPreviewTest {
    @Test
    fun aKeyThatOnlyAddsItselfShowsItself() {
        assertNull(MarkPreview.change("viê", "viêt", "t"))
        assertNull(MarkPreview.change("", "a", "a"))
    }

    @Test
    fun aToneKeyShowsTheLetterItMarks() {
        assertEquals(MarkChange("ê", "ệ"), MarkPreview.change("viêt", "việt", "j"))
        assertEquals(MarkChange("a", "á"), MarkPreview.change("a", "á", "s"))
    }

    @Test
    fun keysThatReshapeLettersShowThem() {
        assertEquals(MarkChange("d", "đ"), MarkPreview.change("d", "đ", "d"))
        assertEquals(MarkChange("uo", "ươ"), MarkPreview.change("nguo", "ngươ", "w"))
        assertEquals(MarkChange("", "ư"), MarkPreview.change("", "ư", "w"))
    }

    @Test
    fun anUndoneMarkShowsTheLettersAsTyped() {
        assertEquals(MarkChange("á", "as"), MarkPreview.change("á", "as", "s"))
    }

    @Test
    fun aLongChangeShowsTheKey() {
        assertNull(MarkPreview.change("đườn", "dduwown", "w"))
    }

    @Test
    fun settingsReadBackAndDefaultToTheDrop() {
        for (m in MarkBubble.entries) assertEquals(m, MarkBubble.fromId(m.id))
        assertEquals(MarkBubble.DROP, MarkBubble.fromId(null))
    }
}
