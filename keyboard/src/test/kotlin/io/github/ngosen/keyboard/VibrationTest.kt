package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VibrationTest {
    @Test
    fun eachLevelVibratesLongerThanTheOneBelow() {
        for (level in 2..Vibration.STRONGEST) {
            assertTrue(Vibration.durationMs(level) > Vibration.durationMs(level - 1))
        }
    }

    @Test
    fun aLongPressTakesTheLevelAboveUpToTheStrongest() {
        assertEquals(Vibration.durationMs(2), Vibration.durationMs(1, long = true))
        assertEquals(Vibration.durationMs(Vibration.STRONGEST), Vibration.durationMs(Vibration.STRONGEST, long = true))
    }

    @Test
    fun levelsOutOfRangeAreClamped() {
        assertEquals(Vibration.durationMs(1), Vibration.durationMs(-3))
        assertEquals(Vibration.durationMs(Vibration.STRONGEST), Vibration.durationMs(99))
    }

    @Test
    fun aPhonesKeyboardStrengthSpeaksForItsSwitch() {
        fun vibrates(enabled: Boolean, strength: Int?) = Vibration.phoneVibrates(allowed = true, own = true, enabled, strength)
        assertTrue(vibrates(enabled = true, strength = null))
        assertFalse(vibrates(enabled = false, strength = null))
        assertFalse(vibrates(enabled = true, strength = 0))
        assertTrue(vibrates(enabled = false, strength = 2))
    }

    @Test
    fun touchFeedbackNeedsBothItsSwitchAndAStrength() {
        fun vibrates(enabled: Boolean, strength: Int?) = Vibration.phoneVibrates(allowed = true, own = false, enabled, strength)
        assertTrue(vibrates(enabled = true, strength = null))
        assertTrue(vibrates(enabled = true, strength = 2))
        assertFalse(vibrates(enabled = false, strength = 2))
        assertFalse(vibrates(enabled = true, strength = 0))
    }

    @Test
    fun nothingVibratesWithAllVibrationOff() {
        for (own in listOf(true, false)) {
            assertFalse(Vibration.phoneVibrates(allowed = false, own = own, enabled = true, strength = 2))
        }
    }
}
