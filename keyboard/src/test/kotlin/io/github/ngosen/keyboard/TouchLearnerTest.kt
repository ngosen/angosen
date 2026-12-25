package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchLearnerTest {
    // 1000 x 400: o spans [800, 900) x [0, 100).
    private val g = Geometry(Layouts.LETTERS, 1000f, 400f)
    private fun key(text: String) = g.keys.first { it.key.text == text }

    private fun typeO(l: TouchLearner, times: Int) {
        repeat(times) { l.letter(key("o"), 880f, 50f) }
    }

    @Test
    fun aWordEndedWithoutACorrectionTeachesWhereItsKeysWereTouched() {
        val h = TouchHabits()
        val l = TouchLearner(h)
        repeat(8) {
            typeO(l, 25)
            assertTrue(l.wordEnded())
        }
        // Touched 0.3 of a key right of o's centre, 200 times.
        assertEquals(0.3f * 200 / 240, h.offset("o").dx, 1e-3f)
        assertEquals(0f, h.offset("o").dy, 1e-3f)
    }

    @Test
    fun aWordWithABackspaceTeachesNothing() {
        val h = TouchHabits()
        val l = TouchLearner(h)
        typeO(l, 20)
        l.corrected()
        typeO(l, 20)
        assertFalse(l.wordEnded())
        assertTrue(h.isEmpty())
        // The next word starts clean.
        typeO(l, 20)
        assertTrue(l.wordEnded())
        assertFalse(h.isEmpty())
    }

    @Test
    fun deletingEarlierTextDoesNotSpoilTheNextWord() {
        val h = TouchHabits()
        val l = TouchLearner(h)
        l.corrected()
        typeO(l, 20)
        assertTrue(l.wordEnded())
        assertFalse(h.isEmpty())
    }

    @Test
    fun aRunTooLongForAWordIsNotLearned() {
        val h = TouchHabits()
        val l = TouchLearner(h)
        typeO(l, 100)
        assertFalse(l.wordEnded())
        assertTrue(h.isEmpty())
    }

    @Test
    fun nothingIsLearnedWhileLearningIsOff() {
        val h = TouchHabits()
        val l = TouchLearner(h)
        l.enabled = false
        typeO(l, 20)
        assertFalse(l.wordEnded())
        assertTrue(h.isEmpty())
    }

    @Test
    fun aNewFieldDropsTheWordBeingTyped() {
        val h = TouchHabits()
        val l = TouchLearner(h)
        typeO(l, 20)
        l.reset()
        assertFalse(l.wordEnded())
        assertTrue(h.isEmpty())
    }

    @Test
    fun keysOtherThanLettersAreNotLearned() {
        val h = TouchHabits()
        val l = TouchLearner(h)
        val comma = g.keys.first { it.key.text == "," }
        repeat(20) { l.letter(comma, comma.centerX + 10f, comma.centerY) }
        val one = Geometry(Layouts.LETTERS_WITH_DIGITS, 1000f, 500f).keys.first { it.key.text == "1" }
        repeat(20) { l.letter(one, one.centerX + 10f, one.centerY) }
        assertFalse(l.wordEnded())
        assertTrue(h.isEmpty())
    }
}
