package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class PinchTest {
    @Test
    fun theDistanceFollowsTheKeysWithinBounds() {
        // Both fingers go the same way out: a 20 px key needs 40, a 40 px one 60, a 100 px one 72.
        for ((key, need) in listOf(20f to 40f, 40f to 60f, 100f to 72f)) {
            val p = Pinch(100f, 0f, 200f, 0f, key, 1f)
            p.first(100f - (need - 2) / 2, 0f)
            p.second(200f + (need - 2) / 2, 0f)
            assertEquals(null, p.spread())
            p.second(200f + (need + 2) / 2, 0f)
            assertEquals(true, p.spread())
        }
    }

    @Test
    fun oneFingerAloneIsNoPinch() {
        val p = Pinch(100f, 0f, 200f, 0f, 30f, 1f)
        p.second(400f, 0f)
        assertEquals(null, p.spread())
    }

    @Test
    fun eachPinchIsOneStep() {
        fun step(spread: Boolean, floating: Boolean = false, split: Boolean = false, canSplit: Boolean = false, oneHand: Boolean = false) =
            Pinch.step(spread, floating, split, canSplit, oneHand)
        assertEquals(Pinch.Step.FLOAT, step(false))
        assertEquals(null, step(true))
        assertEquals(Pinch.Step.SPLIT, step(true, canSplit = true))
        assertEquals(Pinch.Step.JOIN, step(false, split = true, canSplit = true))
        assertEquals(null, step(true, split = true, canSplit = true))
        assertEquals(Pinch.Step.DOCK, step(true, floating = true))
        assertEquals(null, step(false, floating = true))
        assertEquals(Pinch.Step.WIDEN, step(true, oneHand = true))
    }
}
