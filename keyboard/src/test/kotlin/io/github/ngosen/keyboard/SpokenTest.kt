package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpokenTest {
    private val sentences = 0x4001
    private val plain = 0x1

    @Test
    fun `an empty field starts with a capital and no space`() {
        assertEquals("Ngày mai em đi", Spoken.fit("ngày mai em đi", "", sentences))
        assertEquals("Đi chợ", Spoken.fit("đi chợ", "", sentences))
    }

    @Test
    fun `after a word it goes on with a space`() {
        assertEquals(" canh chua", Spoken.fit("canh chua", "cho má nấu", sentences))
        assertEquals("canh chua", Spoken.fit("canh chua", "cho má nấu ", sentences))
    }

    @Test
    fun `after a full stop it starts a sentence`() {
        assertEquals(" Hôm nay", Spoken.fit("hôm nay", "Xong rồi.", sentences))
        assertEquals("Hôm nay", Spoken.fit("hôm nay", "Xong rồi\n", sentences))
        assertEquals(" hôm nay", Spoken.fit("hôm nay", "Xong rồi,", sentences))
    }

    @Test
    fun `sentences heard together each get a capital`() {
        assertEquals(
            "Trời đẹp quá, em đi không? Anh chờ. Nhé",
            Spoken.fit("trời đẹp quá, em đi không? anh chờ. nhé", "", sentences),
        )
    }

    @Test
    fun `a field that asks for no capitals gets none`() {
        assertEquals("trời đẹp. anh đi", Spoken.fit("trời đẹp. anh đi", "", plain))
    }

    @Test
    fun `words and all capitals as the field asks`() {
        assertEquals("Nguyễn Văn An", Spoken.fit("nguyễn văn an", "", 0x2001))
        assertEquals(" ĐI CHỢ", Spoken.fit("đi chợ", "MAI", 0x1001))
    }

    @Test
    fun `blanks around and between are tidied`() {
        assertEquals(" 6 7 8", Spoken.fit("  6 7\n8 ", "5", sentences))
        assertEquals("", Spoken.fit("  ", "5", sentences))
    }

    @Test
    fun `heard punctuation sits against the word before it`() {
        assertEquals("? em", Spoken.fit("? em", "đi không", plain))
    }

    @Test
    fun `an editor that gives no text gets the words as heard`() {
        assertEquals("ngày mai. Em đi", Spoken.fit("ngày mai. em đi", null, sentences))
    }

    @Test
    fun `no space after an opening mark`() {
        assertFalse(Spoken.spaceDue(""))
        assertFalse(Spoken.spaceDue("xem ("))
        assertFalse(Spoken.spaceDue("xem “"))
        assertTrue(Spoken.spaceDue("xem)"))
        assertTrue(Spoken.spaceDue("xem."))
    }
}
