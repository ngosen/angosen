package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class SoundPaceTest {
    private fun started(vararg at: Long) = SoundPace().let { pace -> at.filter { pace.starts(it) } }

    @Test
    fun tapsArrivingTogetherSoundOnce() {
        assertEquals(listOf(1000L), started(1000, 1000, 1003, 1010, 1029))
    }

    @Test
    fun fastTypingKeepsEverySound() {
        assertEquals(listOf(0L, 60L, 120L, 180L), started(0, 60, 120, 180))
    }

    @Test
    fun aSoundLeftOutDoesNotHoldUpTheNext() {
        assertEquals(listOf(0L, 30L, 60L), started(0, 20, 30, 50, 60))
    }
}
