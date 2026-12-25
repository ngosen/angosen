package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyHeightTest {
    @Test
    fun storedIdsRoundTripAndUnknownMeansTheDefault() {
        for (h in KeyHeight.entries) assertEquals(h, KeyHeight.fromId(h.id))
        assertEquals(KeyHeight.NORMAL, KeyHeight.fromId(null))
        assertEquals(KeyHeight.NORMAL, KeyHeight.fromId("huge"))
    }

    @Test
    fun choicesGrowInRowsAndKeys() {
        val rows = KeyHeight.entries.map { it.rowDp }
        assertEquals(rows.sorted(), rows)
        val faces = KeyHeight.entries.map { it.rowDp - it.gapDp }
        assertEquals(faces.sorted(), faces)
    }

    @Test
    fun eachChoiceHasVisiblyTallerKeys() {
        val faces = KeyHeight.entries.map { it.rowDp - it.gapDp }
        for ((a, b) in faces.zipWithNext()) assertTrue("$faces", b - a >= 5)
    }

    @Test
    fun squeezedRowsShrinkTheirGapInProportion() {
        val d = 2.625f
        assertEquals(10f * d, KeyHeight.LOW.gapPx(50f * d, d), 0.01f)
        assertEquals(10f * d, KeyHeight.LOW.gapPx(60f * d, d), 0.01f)
        // The 32 dp row floor of landscape keeps about 25 dp of key.
        assertEquals(32f * 10f / 50f * d, KeyHeight.LOW.gapPx(32f * d, d), 0.01f)
    }

    @Test
    fun theDefaultKeysAreGboards() {
        // Gboard measured on a 420 dpi emulator: 59 dp rows, 47 dp keys.
        val h = KeyHeight.fromId(null)
        assertEquals(59, h.rowDp)
        assertEquals(47, h.rowDp - h.gapDp)
    }

    @Test
    fun theOldDefaultIsStillAChoice() {
        assertEquals(40, KeyHeight.fromId("low").let { it.rowDp - it.gapDp })
    }

    @Test
    fun aTabletsRowsAreTallerInTheSameSteps() {
        assertEquals(86f, KeyHeight.NORMAL.rowDp(tablet = true), 0.01f)
        assertEquals(59f, KeyHeight.NORMAL.rowDp(tablet = false), 0.01f)
        val rows = KeyHeight.entries.map { it.rowDp(tablet = true) }
        assertEquals(rows.sorted(), rows)
    }
}
