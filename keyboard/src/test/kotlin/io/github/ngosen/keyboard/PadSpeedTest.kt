package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PadSpeedTest {
    @Test
    fun aSlowFingerTravelsAsItMoves() {
        val p = PadSpeed().apply { start(0f, 0f, 0) }
        var ms = 0L
        repeat(20) {
            ms += 100
            // 0.1 dp a ms, under SLOW.
            val (across, down) = p.travel(10f * (it + 1), 0f, ms)
            assertEquals(10f, across, 0.001f)
            assertEquals(0f, down, 0.001f)
        }
    }

    @Test
    fun aFastFingerTravelsFurtherAcrossThanDown() {
        val p = PadSpeed().apply { start(0f, 0f, 0) }
        var last = 0f to 0f
        // 3 dp a ms, past FAST, held long enough for the estimate to catch up.
        for (i in 1..30) last = p.travel(30f * i, 30f * i, 10L * i)
        assertEquals(30f * PadSpeed.MAX_ACROSS, last.first, 0.5f)
        assertEquals(30f * PadSpeed.MAX_DOWN, last.second, 0.5f)
    }

    @Test
    fun oneJumpyReportDoesNotSetOffTheFullSpeed() {
        val p = PadSpeed().apply { start(0f, 0f, 0) }
        p.travel(1f, 0f, 100)
        // 12 dp within one frame: as fast as a sweep, but alone.
        val (across, _) = p.travel(13f, 0f, 101)
        assertTrue("$across", across < 12f * 2)
    }

    private fun sweep(p: PadSpeed, everyMs: Long, forMs: Long, dpPerMs: Float): Pair<Float, Float> {
        var last = 0f to 0f
        var ms = 0L
        while (ms < forMs) {
            ms += everyMs
            last = p.travel(dpPerMs * ms, 0f, ms)
        }
        return last
    }

    @Test
    fun theGainDoesNotDependOnHowOftenTheFingerIsSampled() {
        // 1,500 dp a second for 200 ms, sampled every 4 ms and every 16 ms.
        val fine = sweep(PadSpeed().apply { start(0f, 0f, 0) }, 4, 200, 1.5f)
        val coarse = sweep(PadSpeed().apply { start(0f, 0f, 0) }, 16, 200, 1.5f)
        val gainFine = fine.first / (1.5f * 4)
        val gainCoarse = coarse.first / (1.5f * 16)
        assertEquals(gainCoarse, gainFine, 0.2f)
        assertTrue("$gainFine", gainFine > 4f)
    }

    @Test
    fun anUnhurriedSweepCrossesAFewLines() {
        // 300 dp, about the keyboard's width, at 700 dp a second: an unhurried sweep, not a flick.
        val p = PadSpeed().apply { start(0f, 0f, 0) }
        var total = 0f
        var ms = 0L
        while (ms < 430) {
            ms += 8
            total += p.travel(0.7f * ms, 0f, ms).first
        }
        // About five lines of a phone's text, at 45 characters of 4.6 dp a line.
        assertTrue("$total", total in 180 * 4.6f..270 * 4.6f)
    }

    @Test
    fun anUnhurriedSweepDownCrossesAboutAScreen() {
        // 150 dp, about the keyboard's height, at 700 dp a second.
        val p = PadSpeed().apply { start(0f, 0f, 0) }
        var total = 0f
        var ms = 0L
        while (ms < 215) {
            ms += 8
            total += p.travel(0f, 0.7f * ms, ms).second
        }
        // Lines of 14.6 dp each; a screen above the keyboard holds about 20.
        assertTrue("$total", total in 15 * 14.6f..27 * 14.6f)
    }

    @Test
    fun turningBackAfterASweepStartsSlow() {
        val p = PadSpeed().apply { start(0f, 0f, 0) }
        sweep(p, 10, 100, 2f)
        // Back 9 dp over 45 ms, a correction: one character, not several.
        val (across, _) = p.travel(200f - 9f, 0f, 145)
        assertEquals(-9f, across, 1f)
    }

    @Test
    fun twoSamplesAtOneTimeStillCountTheirTravel() {
        val p = PadSpeed().apply { start(0f, 0f, 0) }
        p.travel(5f, 0f, 100)
        val (across, _) = p.travel(10f, 0f, 100)
        assertEquals(5f, across, 0.001f)
    }

    @Test
    fun aStepInPixelsIsAStepInDp() {
        // Density 3: 27 px are 9 dp, wherever the finger is.
        val p = PadSpeed(3f).apply { start(358f, 0f, 0) }
        val (across, _) = p.travel(385f, 0f, 400)
        assertTrue("$across", across >= 9f)
    }
}
