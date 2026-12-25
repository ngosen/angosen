package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiSizeTest {
    // As GridView fits columns without spacing, between the grid's 4 dp paddings.
    private fun columns(widthDp: Int) = EmojiSize.entries.map { (widthDp - 8) / it.cellDp }

    @Test
    fun phonesShowFewerLargerEmojiInARow() {
        assertEquals(listOf(8, 6, 5), columns(411))
        assertEquals(listOf(8, 6, 5), columns(393))
        assertEquals(listOf(7, 6, 5), columns(384))
        assertEquals(listOf(7, 5, 4), columns(360))
    }

    @Test
    fun anEmojiFitsItsCell() {
        // The system font draws an emoji about 1.2 times as wide as its size.
        for (size in EmojiSize.entries) assertTrue(size.name, size.glyphDp * 1.25f <= minOf(size.cellDp, size.heightDp))
    }

    @Test
    fun anUnknownIdIsTheDefault() {
        assertEquals(EmojiSize.NORMAL, EmojiSize.fromId(null))
        assertEquals(EmojiSize.NORMAL, EmojiSize.fromId("huge"))
        for (size in EmojiSize.entries) assertEquals(size, EmojiSize.fromId(size.id))
    }
}
