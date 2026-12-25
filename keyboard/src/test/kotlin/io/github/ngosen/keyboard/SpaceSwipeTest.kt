package io.github.ngosen.keyboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpaceSwipeTest {
    @Test
    fun aDriftUnderTheThresholdIsATap() {
        val swipe = SpaceSwipe(100f)
        swipe.down(500f, 0f)
        assertFalse(swipe.move(560f, 0f))
        assertFalse(swipe.move(420f, 0f))
        assertFalse(swipe.switched)
    }

    @Test
    fun aSwipeEitherWaySwitches() {
        val right = SpaceSwipe(100f)
        right.down(500f, 0f)
        assertTrue(right.move(600f, 0f))
        val left = SpaceSwipe(100f)
        left.down(500f, 0f)
        assertTrue(left.move(399f, 0f))
        assertTrue(left.switched)
    }

    @Test
    fun oneSwipeSwitchesOnce() {
        val swipe = SpaceSwipe(100f)
        swipe.down(500f, 0f)
        assertTrue(swipe.move(650f, 0f))
        // Back and forth on the same press switches nothing more.
        assertFalse(swipe.move(300f, 0f))
        assertFalse(swipe.move(700f, 0f))
        swipe.down(500f, 0f)
        assertTrue(swipe.move(380f, 0f))
    }

    @Test
    fun aMostlyUpwardDragIsNotASwipe() {
        // Leaving the bar for the letters above is not a switch, even with some sideways drift.
        val swipe = SpaceSwipe(100f)
        swipe.down(500f, 900f)
        assertFalse(swipe.move(655f, 600f))
        assertFalse(swipe.switched)
        // A swipe that wanders a little is still one.
        swipe.down(500f, 900f)
        assertTrue(swipe.move(640f, 860f))
    }
}
