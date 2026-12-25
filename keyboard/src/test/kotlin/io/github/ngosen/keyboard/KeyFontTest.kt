package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyFontTest {
    @Test
    fun everyFontsLettersStandOnTheSameLine() {
        for (font in KeyFont.entries) assertEquals(font.name, 34.2f, font.baseline(100f * font.scale), 0.01f)
    }

    @Test
    fun capitalsAreAboutAsTallAsRobotos() {
        for (font in KeyFont.entries.filter { it.file != null }) {
            assertTrue(font.name, font.capital * font.scale in 0.68f..0.78f)
        }
    }

    @Test
    fun anUnknownIdIsThePhonesFont() {
        assertEquals(KeyFont.PHONE, KeyFont.fromId(null))
        assertEquals(KeyFont.PHONE, KeyFont.fromId("comic"))
        for (font in KeyFont.entries) assertEquals(font, KeyFont.fromId(font.id))
    }
}
