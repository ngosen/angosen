package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class MethodTest {
    @Test
    fun storedIdsRoundTrip() {
        for (m in Method.entries) assertEquals(m, Method.fromId(m.id))
    }

    @Test
    fun missingOrUnknownSettingsFallBackToTelex() {
        assertEquals(Method.TELEX, Method.fromId(null))
        assertEquals(Method.TELEX, Method.fromId("VNI ")) // ids are exact
        assertEquals(Method.TELEX, Method.fromId("dvorak"))
    }

    @Test
    fun vniLettersHaveADigitRowOnTop() {
        assertSame(Layouts.LETTERS, Method.TELEX.letters())
        val vni = Method.VNI.letters()
        assertEquals(Layouts.LETTERS.rows.size + 1, vni.rows.size)
        assertEquals("1234567890", vni.rows[0].keys.joinToString("") { it.text })
        assertEquals(Layouts.LETTERS.rows, vni.rows.drop(1))
    }

    @Test
    fun telexLettersGrowTheDigitRowWhenAsked() {
        assertSame(Layouts.LETTERS_WITH_DIGITS, Method.TELEX.letters(digitRow = true))
        assertSame(Layouts.LETTERS, Method.TELEX.letters(digitRow = false))
        // VNI types marks with digits: its row stays either way.
        assertSame(Layouts.LETTERS_WITH_DIGITS, Method.VNI.letters(digitRow = false))
    }

    @Test
    fun bianHasItsOwnBottomRowOnlyWhereItTypesVietnamese() {
        assertSame(Layouts.BIAN, Method.BIAN.letters())
        assertSame(Layouts.BIAN_WITH_DIGITS, Method.BIAN.letters(digitRow = true))
        assertSame(Layouts.LETTERS, Method.BIAN.letters(vietnamese = false))
        assertSame(Layouts.LETTERS_WITH_DIGITS, Method.BIAN.letters(digitRow = true, vietnamese = false))
    }
}
