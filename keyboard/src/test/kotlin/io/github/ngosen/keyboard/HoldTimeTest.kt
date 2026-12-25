package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class HoldTimeTest {
    @Test
    fun aStoredTimeIsPutBackOnTheSteps() {
        assertEquals(380, HoldTime.clamp(380))
        assertEquals(380, HoldTime.clamp(399))
        assertEquals(200, HoldTime.clamp(0))
        assertEquals(800, HoldTime.clamp(5000))
    }

    @Test
    fun theDefaultIsOneOfTheSteps() {
        assertEquals(HoldTime.DEFAULT_MS, HoldTime.clamp(HoldTime.DEFAULT_MS))
    }
}
