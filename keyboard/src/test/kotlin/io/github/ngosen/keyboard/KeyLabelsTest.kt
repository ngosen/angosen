package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyLabelsTest {
    private val start = KeyLabels.parse("d\tđ\ny\t∅\ni\tnh\n\n")
    private val inside = KeyLabels.parse("c\tc\ng\tng\n\nj\tvịa\ns\tvía\n \tvia\n").copy(open = true)

    @Test
    fun everyKeyLeadsSomewhereBeforeAWord() {
        assertTrue(start.leads('x'))
        assertTrue(start.leads(' '))
        assertEquals("a e o", start.sound('y'))
        assertNull(start.sound('x'))
    }

    @Test
    fun insideAWordOtherKeysRest() {
        assertTrue(inside.leads('c'))
        assertTrue(inside.leads('s'))
        assertFalse(inside.leads('x'))
        // Its own letter: nothing to say.
        assertNull(inside.sound('c'))
        assertTrue(KeyLabels(emptyMap(), emptyMap(), open = true).leads('x'))
    }

    @Test
    fun soundsFollowShift() {
        assertEquals("nh", start.sound('i'))
        assertEquals("Nh", start.sound('i', Shift.Mode.ONCE))
        assertEquals("NH", start.sound('i', Shift.Mode.LOCKED))
    }

    @Test
    fun wordsComeInTheOrderOfTheTones() =
        assertEquals(listOf(' ' to "via", 's' to "vía", 'j' to "vịa"), inside.words)
}
