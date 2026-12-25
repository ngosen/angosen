package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class PinchTest {
    private fun pinch(dx: Float, dy: Float) = Pinch(200f, 200f, 200f + dx, 200f + dy, 1f)

    @Test
    fun aPinchCountsAtAnySlant() {
        for ((dx, dy) in listOf(100f to 0f, 0f to 100f, 70f to 70f, -70f to 70f)) {
            val p = pinch(dx, dy)
            p.first(200f - dx * 0.15f, 200f - dy * 0.15f)
            p.second(200f + dx * 1.15f, 200f + dy * 1.15f)
            assertEquals(true, p.spread())
            p.first(200f + dx * 0.15f, 200f + dy * 0.15f)
            p.second(200f + dx * 0.85f, 200f + dy * 0.85f)
            assertEquals(false, p.spread())
        }
    }

    @Test
    fun fingersSideBySideMayPartAcrossTheLineBetweenThem() {
        val p = pinch(60f, 0f)
        p.first(180f, 240f)
        p.second(280f, 160f)
        assertEquals(true, p.spread())
    }

    @Test
    fun aThumbMayBarelyMoveButNotRest() {
        val p = pinch(100f, 0f)
        p.second(340f, 0f + 200f)
        assertEquals(null, p.spread())
        p.first(196f, 200f)
        assertEquals(true, p.spread())
    }

    @Test
    fun fingersGoingTheSameWayAreNoPinch() {
        val p = pinch(100f, 0f)
        p.first(300f, 200f)
        p.second(425f, 200f)
        assertEquals(null, p.spread())
    }

    @Test
    fun theStepFollowsTheFingersAndBackAgain() {
        val p = pinch(200f, 0f)
        // Closing, a hand 200 apart does it all in 20 to begin and 110 to go.
        p.second(400f - 75f, 200f)
        assertEquals(0.5f, p.progress(Pinch.Step.FLOAT), 0.01f)
        p.second(400f - 160f, 200f)
        assertEquals(1f, p.progress(Pinch.Step.FLOAT), 0f)
        p.second(400f, 200f)
        assertEquals(0f, p.progress(Pinch.Step.FLOAT), 0f)
        p.second(400f + 85f, 200f)
        assertEquals(0.5f, p.progress(Pinch.Step.SPLIT), 0.01f)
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
