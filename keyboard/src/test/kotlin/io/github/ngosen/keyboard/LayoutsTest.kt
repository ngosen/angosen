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
}
