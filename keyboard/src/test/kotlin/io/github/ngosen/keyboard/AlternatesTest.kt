package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class AlternatesTest {
    private fun alts(text: String, layout: Layout, typed: String = text) =
        Alternates.of(Key(KeyKind.CHAR, text), layout, typed)

    @Test
    fun topRowLettersGiveDigitsOnTheTelexLayout() {
        assertEquals(listOf("1"), alts("q", Layouts.LETTERS))
        assertEquals(listOf("0"), alts("p", Layouts.LETTERS))
    }

    @Test
    fun theVniLayoutHasADigitRowSoTheTopRowGivesNone() {
        assertEquals(emptyList<String>(), alts("q", Layouts.LETTERS_WITH_DIGITS))
    }

    @Test
    fun vowelsGoOnWithTheirMarkedForms() {
        assertEquals("@àáảãạâă".map(Char::toString), alts("a", Layouts.LETTERS))
        assertEquals("9ÒÓỎÕỌÔƠ".map(Char::toString), alts("o", Layouts.LETTERS, typed = "O"))
        for (vowel in "aeiouy") {
            val offered = alts(vowel.toString(), Layouts.LETTERS)
            assertEquals(Alternates.hint(Key(KeyKind.CHAR, vowel.toString()), Layouts.LETTERS), offered.first())
            assertEquals(true, offered.size <= 8)
        }
    }

    @Test
    fun aVowelWithNothingInItsCornerOffersItselfFirst() {
        assertEquals("eèéẻẽẹê".map(Char::toString), alts("e", Layouts.LETTERS_WITH_DIGITS))
        assertEquals("EÈÉẺẼẸÊ".map(Char::toString), alts("e", Layouts.LETTERS_WITH_DIGITS, typed = "E"))
    }

    @Test
    fun aHatAlreadyWrittenGetsItsTones() {
        fun after(before: Char, key: String) =
            Alternates.of(Key(KeyKind.CHAR, key), Layouts.LETTERS, key, before).joinToString("")
        assertEquals("@ầấẩẫậ", after('â', "a"))
        assertEquals("@ẦẤẨẪẬ", after('Â', "a"))
        assertEquals("@ằắẳẵặ", after('ặ', "a"))
        assertEquals("7ừứửữự", after('ư', "u"))
        // The o of "ươ" is a letter of its own, and so is one after a vowel with a tone only.
        assertEquals("9òóỏõọôơ", after('ư', "o"))
        assertEquals("@àáảãạâă", after('á', "a"))
        assertEquals("ấ", Alternates.inPlaceOf('â', "ấ"))
        assertEquals("Ấ", Alternates.inPlaceOf('Ầ', "ấ"))
        assertEquals(null, Alternates.inPlaceOf('â', "ắ"))
        assertEquals(null, Alternates.inPlaceOf('a', "ấ"))
        assertEquals(null, Alternates.inPlaceOf('ư', "ơ"))
    }

    @Test
    fun theOtherLettersGiveTheMarkInTheirPlaceOnTheSymbolsPage() {
        val marks = "asdfghjkl".zip("@#$%&-+()") + "zxcvbnm".zip("*\"':;!?")
        for (layout in listOf(Layouts.LETTERS, Layouts.LETTERS_WITH_DIGITS)) {
            for ((letter, mark) in marks) {
                assertEquals(mark.toString(), alts(letter.toString(), layout).first())
                assertEquals(mark.toString(), Alternates.hint(Key(KeyKind.CHAR, letter.toString()), layout))
            }
        }
    }

    @Test
    fun dGivesDStrokeAfterItsMarkInTheCaseTyped() {
        assertEquals(listOf("$", "đ"), alts("d", Layouts.LETTERS))
        assertEquals(listOf("$", "đ"), alts("d", Layouts.LETTERS_WITH_DIGITS))
        assertEquals(listOf("$", "Đ"), alts("d", Layouts.LETTERS, typed = "D"))
    }

    @Test
    fun periodGivesPunctuationOnEveryPage() {
        val punctuation = listOf(",", "?", "!", "'", "\"", "…")
        assertEquals(punctuation, alts(".", Layouts.LETTERS))
        assertEquals(punctuation, alts(".", Layouts.SYMBOLS))
    }

    @Test
    fun otherKeysHaveNone() {
        assertEquals(emptyList<String>(), alts("@", Layouts.SYMBOLS))
        assertEquals(emptyList<String>(), alts(",", Layouts.LETTERS))
    }

    @Test
    fun theTopRowShowsDigitsOnlyOnTheTelexLayout() {
        assertEquals("1", Alternates.hint(Key(KeyKind.CHAR, "q"), Layouts.LETTERS))
        assertEquals(null, Alternates.hint(Key(KeyKind.CHAR, "q"), Layouts.LETTERS_WITH_DIGITS))
    }

    @Test
    fun padsOfferOnlyThePhonesPlus() {
        assertEquals(listOf("+"), alts("0", Layouts.PHONE))
        assertEquals("+", Alternates.hint(Key(KeyKind.CHAR, "0"), Layouts.PHONE))
        assertEquals(emptyList<String>(), alts("0", Layouts.NUMBER))
        assertEquals(emptyList<String>(), alts("0", Layouts.PHONE_SYMBOLS))
        assertEquals(emptyList<String>(), alts(".", Layouts.NUMBER))
        assertEquals(emptyList<String>(), alts(".", Layouts.PHONE))
        assertEquals(null, Alternates.hint(Key(KeyKind.CHAR, "0"), Layouts.NUMBER))
        // Off the pads nothing changed.
        assertEquals(listOf(",", "?", "!", "'", "\"", "…"), alts(".", Layouts.SYMBOLS))
    }

    @Test
    fun withoutSymbolsALetterKeepsOnlyItsMarkedForms() {
        fun plain(text: String, layout: Layout = Layouts.LETTERS, typed: String = text) =
            Alternates.of(Key(KeyKind.CHAR, text), layout, typed, symbols = false)
        assertEquals(emptyList<String>(), plain("q"))
        assertEquals(emptyList<String>(), plain("s", Layouts.LETTERS_WITH_DIGITS))
        // Holding and letting go writes the letter itself, not a mark never asked for.
        assertEquals("aàáảãạâă".map(Char::toString), plain("a"))
        assertEquals(listOf("D", "Đ"), plain("d", typed = "D"))
        assertEquals(alts(".", Layouts.LETTERS), plain("."))
        assertEquals(listOf("+"), plain("0", Layouts.PHONE))
        assertEquals(null, Alternates.hint(Key(KeyKind.CHAR, "q"), Layouts.LETTERS, symbols = false))
    }

    @Test
    fun withoutMarksAHeldLetterGivesOnlyItsCorner() {
        fun held(text: String, symbols: Boolean = true) =
            Alternates.of(Key(KeyKind.CHAR, text), Layouts.LETTERS, text, symbols = symbols, marks = false)
        assertEquals(listOf("@"), held("a"))
        assertEquals(emptyList<String>(), held("a", symbols = false))
        assertEquals(alts(".", Layouts.LETTERS), held("."))
    }
}
