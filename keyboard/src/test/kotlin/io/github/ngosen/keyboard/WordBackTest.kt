package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class WordBackTest {
    private fun left(before: String) = before.dropLast(WordBack.length(before))

    @Test
    fun theWordBeforeTheCaretGoesWithTheSpacesAfterIt() {
        assertEquals("xin ", left("xin chào"))
        assertEquals("xin ", left("xin chào  "))
        assertEquals("", left("chào"))
    }

    @Test
    fun marksAndDigitsBelongToTheWord() {
        // "ư" written as u + combining horn: the mark stays with its letter.
        assertEquals("anh ", left("anh nu\u031Bo\u031Bc"))
        assertEquals("số ", left("số 123"))
        assertEquals("tôi ", left("tôi đi"))
    }

    @Test
    fun punctuationGoesAsARunOfItsOwn() {
        assertEquals("ok", left("ok..."))
        assertEquals("ok ", left("ok !?"))
        assertEquals("a", left("a😀😀"))
    }

    @Test
    fun aLineBreakIsAWordOfItsOwn() {
        assertEquals("dòng một", left("dòng một\n"))
        assertEquals("dòng một\n", left("dòng một\nhai"))
    }

    @Test
    fun everySpaceGoesWithTheWordBeforeIt() {
        // A narrow no-break space in a number, an ideographic space, a carriage return.
        assertEquals("100\u202F", left("100\u202F000"))
        assertEquals("", left("100\u202F"))
        assertEquals("a ", left("a b\u3000"))
        assertEquals("dòng", left("dòng\r\n"))
    }

    @Test
    fun anEmojiGoesWhole() {
        assertEquals("a ", left("a \u2764\uFE0F"))
        assertEquals("ok", left("ok\u2764\uFE0F"))
        assertEquals("a ", left("a 👍🏽"))
        assertEquals("a ", left("a 1\uFE0F\u20E3"))
    }

    @Test
    fun aMarkStaysWithTheLetterBeforeADeletedEmoji() {
        assertEquals("a\u0301", left("a\u0301👍"))
    }

    @Test
    fun aZeroWidthSpaceSeparatesWords() {
        assertEquals("xin\u200B", left("xin\u200Bchào"))
    }

    @Test
    fun aLoneCarriageReturnIsALineBreak() {
        assertEquals("one\rtwo", left("one\rtwo\r"))
    }

    @Test
    fun anyTextBeforeTheCaretLosesSomething() {
        for (s in listOf("\u202F", "\u3000", "\r", "\uFE0F", "\u200D", "\u2028", "x\u00AD")) {
            assertEquals(s, true, WordBack.length(s) > 0)
        }
    }

    @Test
    fun nothingBeforeTheCaretDeletesNothingAndABreakGoesAlone() {
        assertEquals(0, WordBack.length(""))
        assertEquals(1, WordBack.length("\n"))
    }
}
