package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class ShiftTest {
    @Test
    fun oneTapCapitalizesOneLetter() {
        val s = Shift()
        s.tap(0)
        assertEquals("A", s.apply("a"))
        s.consumed()
        assertEquals("a", s.apply("a"))
    }

    @Test
    fun aQuickSecondTapLocks() {
        val s = Shift()
        s.tap(0)
        s.tap(Shift.DOUBLE_TAP_MS)
        assertEquals(Shift.Mode.LOCKED, s.mode)
        s.consumed()
        assertEquals("Ă", s.apply("ă"))
        s.tap(5_000)
        assertEquals(Shift.Mode.OFF, s.mode)
    }

    @Test
    fun aSlowSecondTapReleases() {
        val s = Shift()
        s.tap(0)
        s.tap(Shift.DOUBLE_TAP_MS + 1)
        assertEquals(Shift.Mode.OFF, s.mode)
    }

    @Test
    fun autoCapitalizeNeverOverridesCapsLock() {
        val s = Shift()
        s.autoCapitalize(true)
        assertEquals(Shift.Mode.ONCE, s.mode)
        s.autoCapitalize(false)
        assertEquals(Shift.Mode.OFF, s.mode)
        s.tap(0)
        s.tap(1)
        s.autoCapitalize(false)
        assertEquals(Shift.Mode.LOCKED, s.mode)
    }

    @Test
    fun uppercaseIgnoresTheDeviceLocale() {
        val saved = java.util.Locale.getDefault()
        try {
            // Under a Turkish locale a locale-aware uppercase turns "i" into "İ".
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("tr"))
            val s = Shift()
            s.tap(0)
            assertEquals("I", s.apply("i"))
        } finally {
            java.util.Locale.setDefault(saved)
        }
    }

    @Test
    fun theCapsLockKeyLocksAtOnceAndReleases() {
        val s = Shift()
        s.tap(0)
        s.toggleLock()
        assertEquals(Shift.Mode.LOCKED, s.mode)
        s.toggleLock()
        assertEquals(Shift.Mode.OFF, s.mode)
    }

    @Test
    fun oneTapAfterTheCapsLockKeyIsNotADoubleTap() {
        val s = Shift()
        s.toggleLock()
        s.toggleLock()
        s.tap(5000)
        assertEquals(Shift.Mode.ONCE, s.mode)
        s.toggleLock()
        s.toggleLock()
        s.autoCapitalize(true)
        s.tap(6000)
        assertEquals(Shift.Mode.OFF, s.mode)
    }
}
