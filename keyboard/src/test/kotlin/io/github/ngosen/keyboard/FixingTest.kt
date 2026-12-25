package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class FixingTest {
    @Test
    fun aLevelNotStoredYetIsStrong() {
        assertEquals(Fixing.STRONG, Fixing.fromId(null))
        assertEquals(Fixing.STRONG, Fixing.fromId("bold"))
        assertEquals(Fixing.CAUTIOUS, Fixing.fromId("cautious"))
    }

    @Test
    fun theEngineGetsTheLevelOnlyWhileFixingIsOn() {
        // The numbers core-jni's FIXING_* constants give the core's levels.
        assertEquals(1, Fixing.core(true, Fixing.CAUTIOUS))
        assertEquals(2, Fixing.core(true, Fixing.MEDIUM))
        assertEquals(3, Fixing.core(true, Fixing.STRONG))
        assertEquals(0, Fixing.core(false, Fixing.STRONG))
    }
}
