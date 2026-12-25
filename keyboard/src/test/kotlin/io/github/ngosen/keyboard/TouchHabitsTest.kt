package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchHabitsTest {
    @Test
    fun aFewTouchesBarelyMoveAKey() {
        val h = TouchHabits()
        h.learn("a", 0.5f, -0.5f)
        val o = h.offset("a")
        assertTrue(o.dx > 0f && o.dx < 0.02f)
        assertTrue(o.dy < 0f && o.dy > -0.02f)
    }

    @Test
    fun manyTouchesMoveAKeyNoFurtherThanAQuarter() {
        val h = TouchHabits()
        repeat(2000) { h.learn("a", 0.6f, 0.1f) }
        assertEquals(0.25f, h.offset("a").dx, 1e-4f)
        assertEquals(0.1f, h.offset("a").dy, 0.005f)
    }

    @Test
    fun touchesFarFromTheKeyAreNotLearned() {
        val h = TouchHabits()
        repeat(100) { h.learn("a", 0.9f, 0f) }
        repeat(100) { h.learn("a", 0f, -0.9f) }
        assertTrue(h.isEmpty())
        assertEquals(TouchHabits.Offset(0f, 0f), h.offset("a"))
    }

    @Test
    fun aKeyNeverTouchedHasNoOffset() {
        val h = TouchHabits()
        repeat(100) { h.learn("a", 0.3f, 0.3f) }
        assertEquals(TouchHabits.Offset(0f, 0f), h.offset("s"))
    }

    @Test
    fun habitsSurviveBeingSavedAndRead() {
        val h = TouchHabits()
        repeat(300) { h.learn("a", 0.2f, -0.1f) }
        repeat(50) { h.learn("đ", -0.1f, 0.05f) }
        val back = TouchHabits.decode(h.encode())
        assertEquals(h.offset("a").dx, back.offset("a").dx, 1e-3f)
        assertEquals(h.offset("a").dy, back.offset("a").dy, 1e-3f)
        assertEquals(h.offset("đ").dx, back.offset("đ").dx, 1e-3f)
        // And keep learning from where they were.
        back.learn("a", 0.2f, -0.1f)
        assertTrue(back.offset("a").dx > 0f)
    }

    @Test
    fun aDamagedSaveGivesNoHabitsInsteadOfFailing() {
        for (s in listOf("", "garbage", "1;broken", "1;:0,0,5", "1;o:0,0,10;o:0.2,0,5", "1;a:x,y,z", "1;a:0.1,0.1", "9;a:0.1,0.1,5", "1;a:NaN,0,5", "1;a:0.1,0.1,-3")) {
            assertTrue(s, TouchHabits.decode(s).isEmpty())
        }
    }

    @Test
    fun forgettingClearsEverything() {
        val h = TouchHabits()
        repeat(300) { h.learn("a", 0.2f, 0.2f) }
        h.forget()
        assertTrue(h.isEmpty())
        assertEquals("1;", h.encode())
    }
}
