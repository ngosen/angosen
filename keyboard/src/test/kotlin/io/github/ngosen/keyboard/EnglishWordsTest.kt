package io.github.ngosen.keyboard

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnglishWordsTest {
    private val words = EnglishWords(
        """
        the	same same's
        I	have am
        thank	you god
        you	are
        there	is
        well	
        don't	know
        then	
        have	
        we'll	
        Monday	morning
        iPhone	
        there's	
        am	
        know	
        """.trimIndent().lineSequence(),
    )

    @Test
    fun `the most used words that start so come first`() {
        assertEquals(listOf("the", "thank", "there", "then", "there's"), words.offers("", "th"))
        assertEquals(listOf("thank"), words.offers("", "tha"))
        assertEquals(emptyList<String>(), words.offers("", "xyz"))
    }

    @Test
    fun `words seen after the one before come first`() {
        assertEquals(listOf("have"), words.offers("I", "h"))
        assertEquals(listOf("am"), words.offers("i", "a"))
        assertEquals(listOf("you"), words.offers("THANK", "y"))
    }

    @Test
    fun `with nothing typed only words seen after the one before`() {
        assertEquals(listOf("have", "am"), words.offers("I", ""))
        assertEquals(emptyList<String>(), words.offers("", ""))
        assertEquals(emptyList<String>(), words.offers("unknown", ""))
    }

    @Test
    fun `the word typed is not offered back`() {
        assertEquals(listOf("there", "then", "there's"), words.offers("", "the"))
        assertEquals(listOf("I", "iPhone"), words.offers("", "i"))
    }

    @Test
    fun `an apostrophe need not be typed`() {
        assertEquals(listOf("don't"), words.offers("", "dont"))
        assertEquals(listOf("we'll"), words.offers("", "we’l"))
        assertEquals(listOf("know"), words.offers("don’t", ""))
        assertEquals(emptyList<String>(), words.offers("", "'"))
    }

    @Test
    fun `offers take the capitals typed`() {
        assertEquals(listOf("There", "Then", "There's"), words.offers("", "The"))
        assertEquals(listOf("THERE", "THEN", "THERE'S"), words.offers("", "THE"))
        assertEquals(listOf("Monday"), words.offers("", "mon"))
        assertEquals(listOf("iPhone"), words.offers("", "Ip"))
    }

    @Test
    fun `the shipped list reads as meant`() {
        val shipped = File("../app/src/main/assets/words/english-offers.txt").useLines { EnglishWords(it) }
        assertEquals("tomorrow", shipped.offers("", "tomor").first())
        assertEquals("you", shipped.offers("thank", "").first())
        assertTrue("I'm" in shipped.offers("", "im"))
        for (w in listOf("park", "march", "monday", "english", "colour")) {
            val shown = if (w == "monday" || w == "english") w.replaceFirstChar(Char::uppercase) else w
            assertTrue(w, shown in shipped.offers("", w.dropLast(1)))
        }
        for (w in listOf("fuc", "shi", "porn", "bitc")) {
            assertTrue(w, shipped.offers("", w).none { it.startsWith("fuck") || it.startsWith("shit") || it.startsWith("porn") || it.startsWith("bitch") })
        }
    }
}
