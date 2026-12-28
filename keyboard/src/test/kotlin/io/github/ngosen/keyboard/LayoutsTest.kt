package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutsTest {
    private val pads = listOf(Layouts.NUMBER, Layouts.PHONE, Layouts.PHONE_SYMBOLS, Layouts.DATETIME)

    @Test
    fun padsSpanTheSameWidthAndHeightAsTheLetters() {
        for (p in pads) {
            assertEquals(10f, p.units, 1e-3f)
            assertEquals(Layouts.LETTERS.rows.size, p.rows.size)
            assertTrue(Layouts.isPad(p))
        }
        for (l in listOf(Layouts.LETTERS, Layouts.LETTERS_WITH_DIGITS, Layouts.SYMBOLS, Layouts.MORE_SYMBOLS)) {
            assertTrue(!Layouts.isPad(l))
        }
    }

    @Test
    fun everyPadLeadsBackToTheLettersAndHasDeleteAndEnter() {
        for (p in pads) {
            val kinds = p.rows.flatMap { r -> r.keys.map { it.kind } }
            for (k in listOf(KeyKind.LETTERS, KeyKind.BACKSPACE, KeyKind.ENTER)) {
                assertEquals("$k on a pad", 1, kinds.count { it == k })
            }
            assertTrue(KeyKind.SPACE !in kinds)
        }
    }

    @Test
    fun padsTypeOnlyPlainAscii() {
        // Number fields filter what they take: a typographic minus or comma would be dropped.
        for (p in pads) for (r in p.rows) for (k in r.keys) {
            if (k.kind == KeyKind.CHAR) assertTrue(k.text, k.text.all { it.code in 0x20..0x7e })
        }
    }

    @Test
    fun thePhonePadAndItsSymbolsLeadToEachOther() {
        val phone = Layouts.PHONE.rows.flatMap { it.keys }.map { it.kind }
        val symbols = Layouts.PHONE_SYMBOLS.rows.flatMap { it.keys }.map { it.kind }
        assertTrue(KeyKind.PHONE_SYMBOLS in phone)
        assertTrue(KeyKind.PHONE in symbols)
    }

    private val pages = listOf(Layouts.LETTERS, Layouts.LETTERS_WITH_DIGITS, Layouts.SYMBOLS, Layouts.MORE_SYMBOLS)

    @Test
    fun aTabletPageIsThePhonesWithTheSameCharactersAndRows() {
        fun chars(l: Layout) = l.rows.flatMap { it.keys }.filter { it.kind == KeyKind.CHAR }.map { it.text }
        for (p in pages) {
            val t = Layouts.onTablet(p)
            assertTrue(t !== p && t.page === p && p.page === p)
            assertEquals(12.4f, t.units, 1e-3f)
            // A page with more rows would change the keyboard's height.
            assertEquals(p.rows.size, t.rows.size)
            assertTrue(chars(t).containsAll(chars(p)))
            assertEquals(chars(t).size, chars(t).toSet().size)
            val kinds = t.rows.flatMap { it.keys }.map { it.kind }
            for (k in listOf(KeyKind.BACKSPACE, KeyKind.ENTER, KeyKind.SPACE, KeyKind.TAB)) assertEquals(1, kinds.count { it == k })
        }
        for (p in pads) assertTrue(Layouts.onTablet(p) === p)
    }

    @Test
    fun bianHasASemicolonBeforeTheSpaceAndNoOtherMark() {
        for (digits in listOf(false, true)) {
            val plain = Method.TELEX.letters(digits)
            val bian = Method.BIAN.letters(digits)
            assertTrue(bian.page === plain)
            assertTrue(Method.BIAN.letters(digits, plain = true) === plain)
            assertEquals(plain.rows.dropLast(1), bian.rows.dropLast(1))
            val row = bian.rows.last().keys
            assertEquals(listOf(KeyKind.SYMBOLS, KeyKind.CHAR, KeyKind.SPACE, KeyKind.ENTER), row.map { it.kind })
            assertEquals(";", row[1].text)
            val tablet = Layouts.onTablet(bian)
            assertTrue(tablet.page === plain)
            assertEquals(12.4f, tablet.units, 1e-3f)
            val marks = tablet.rows.flatMap { it.keys }.map { it.text }
            assertTrue(marks.containsAll(listOf(";", ",", ".")))
            for (page in listOf(bian, tablet)) {
                assertEquals(listOf(",", "."), Alternates.of(row[1], page, ";", symbols = false, marks = false))
                assertEquals(",", Alternates.hint(row[1], page, symbols = false))
            }
        }
        assertEquals(emptyList<String>(), Alternates.of(Key(KeyKind.CHAR, ";"), Layouts.SYMBOLS, ";"))
    }

    @Test
    fun holdingALetterOffersTheSameOnATablet() {
        for (p in pages) for (k in p.rows.flatMap { it.keys }) {
            assertEquals(Alternates.of(k, p, k.text), Alternates.of(k, Layouts.onTablet(p), k.text))
        }
    }
}
