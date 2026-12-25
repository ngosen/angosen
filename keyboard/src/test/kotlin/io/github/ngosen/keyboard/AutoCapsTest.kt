package io.github.ngosen.keyboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoCapsTest {
    private val text = 0x1
    private val sentences = text or 0x4000
    private val words = text or 0x2000
    private val characters = text or 0x1000

    @Test
    fun aSentenceStartsWithACapital() {
        assertTrue(AutoCaps.here(sentences, ""))
        assertTrue(AutoCaps.here(sentences, "Xong. "))
        assertTrue(AutoCaps.here(sentences, "Thật sao? "))
        assertTrue(AutoCaps.here(sentences, "Ồ! (\""))
    }

    @Test
    fun midSentenceIsLowerCase() {
        // A search field that claims a capital everywhere: the text says otherwise.
        assertFalse(AutoCaps.here(sentences, "G"))
        assertFalse(AutoCaps.here(sentences, "Go "))
        assertFalse(AutoCaps.here(sentences, "Go Tieng"))
        assertFalse(AutoCaps.here(sentences, "a.b"))
    }

    @Test
    fun wordsStartWithACapitalWhereTheFieldAsks() {
        assertTrue(AutoCaps.here(words, "Go "))
        assertFalse(AutoCaps.here(words, "Go T"))
    }

    @Test
    fun capitalsEverywhereWhereTheFieldAsks() {
        assertTrue(AutoCaps.here(characters, "GO"))
    }

    @Test
    fun aShortAnswerIsNotTakenForTheStartOfTheField() {
        // "Use e.g. " answered only as "g. ": the period of "e.g." is out of sight.
        assertFalse(AutoCaps.here(sentences, "g. ", caret = 9))
        assertTrue(AutoCaps.here(sentences, "Xong. ", caret = 6))
    }

    @Test
    fun theStartOfTheFieldIsACapitalEvenWithNoAnswer() {
        assertTrue(AutoCaps.here(sentences, null, caret = 0))
        assertFalse(AutoCaps.here(sentences, null, caret = 5))
    }

    @Test
    fun noCapitalWithoutTheFieldAskingOrAnAnswer() {
        assertFalse(AutoCaps.here(text, ""))
        assertFalse(AutoCaps.here(sentences, null))
    }

    @Test
    fun turnedOffOnlyAFieldAllInCapitalsGetsThem() {
        assertFalse(AutoCaps.here(sentences, "", starts = false))
        assertFalse(AutoCaps.here(sentences, "Xong. ", starts = false))
        assertFalse(AutoCaps.here(sentences, null, caret = 0, starts = false))
        assertFalse(AutoCaps.here(words, "Go ", starts = false))
        assertTrue(AutoCaps.here(characters, "GO", starts = false))
    }
}
