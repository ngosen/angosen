package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class SidewaysWidthTest {
    private val d = 2.625f

    // The phone the levels were drawn for: 914 x 411 dp sideways, 37 dp rows.
    private fun share(level: SidewaysWidth, room: Float = 0f) =
        KeyboardFit.keyAreaWidth(914f * d, 37f * d, landscape = true, level.stretch, room) / (914f * d)

    @Test
    fun theDefaultKeepsTheIphonesShape() {
        assertEquals(SidewaysWidth.NARROW, SidewaysWidth.DEFAULT)
        assertEquals(10 * 37f * 1.52f * d, KeyboardFit.keyAreaWidth(914f * d, 37f * d, true, SidewaysWidth.DEFAULT.stretch), 0.5f)
    }

    @Test
    fun theLevelsWidenFromAboutSixtyToEightyFivePercent() {
        val shares = SidewaysWidth.entries.map { share(it) }
        assertEquals(listOf(0.62f, 0.68f, 0.74f, 0.80f, 0.86f), shares.map { Math.round(it * 100) / 100f })
    }

    @Test
    fun widerKeysLeaveRoomForTheToolsBesideThem() {
        // On a 914 dp screen even the widest level leaves more than 56 dp a side.
        assertEquals(share(SidewaysWidth.WIDEST), share(SidewaysWidth.WIDEST, 56f * d), 0.001f)
        // On an 800 dp one it would leave 6 dp: the keys stop 56 dp short of each edge instead.
        val narrow = KeyboardFit.keyAreaWidth(800f * d, 37f * d, true, SidewaysWidth.WIDEST.stretch, 56f * d)
        assertEquals((800f - 112f) * d, narrow, 0.5f)
    }

    @Test
    fun aCutoutNoLongerNarrowsTheWiderLevels() {
        // The user's phone sideways: 2354 px, a 120 px cutout on the left, 37 dp rows.
        val spans = SidewaysWidth.entries.map {
            val s = KeyboardFit.sides(2354f, 37f * d, true, cutLeft = 120f, stretch = it.stretch, sideRoom = 56f * d)
            2354f - s.left - s.right
        }
        for (i in 1 until spans.size) assert(spans[i] > spans[i - 1] + 100f) { "level $i: $spans" }
        // Still centred.
        val widest = KeyboardFit.sides(2354f, 37f * d, true, cutLeft = 120f, stretch = 1.4f, sideRoom = 56f * d)
        assertEquals(widest.left, widest.right, 0.5f)
    }

    @Test
    fun withTallRowsTheLevelsShareTheRoomLeftEvenly() {
        // The user's phone sideways: 2354 px, 45 dp rows. The iPhone's shape takes 1794 px and
        // the tools beside the keys leave 2060: the levels split that, none stuck at the limit.
        val spans = SidewaysWidth.entries.map {
            KeyboardFit.keyAreaWidth(2354f, 45f * d, true, it.stretch, 56f * d)
        }
        val shape = 10 * 45f * 1.52f * d
        val top = 2354f - 2 * 56f * d
        for ((i, span) in spans.withIndex()) assertEquals(shape + (top - shape) * i / 4, span, 0.5f)
    }

    @Test
    fun keysStillStayOutOfADeepCutout() {
        // A cutout deeper than the blank: the keys move off centre rather than under it.
        val s = KeyboardFit.sides(2354f, 37f * d, true, cutLeft = 300f, stretch = 1.4f, sideRoom = 56f * d)
        assertEquals(300f, s.left, 0.5f)
    }

    @Test
    fun aCutoutDoesNotNarrowTheDefaultLevel() {
        val plain = KeyboardFit.sides(914f * d, 37f * d, true, cutLeft = 24f * d)
        val roomy = KeyboardFit.sides(914f * d, 37f * d, true, cutLeft = 24f * d, sideRoom = 56f * d)
        assertEquals(plain, roomy)
    }

    @Test
    fun keepingRoomNeverNarrowsTheKeysBelowTheDefault() {
        // 600 dp sideways: the iPhone's shape already takes 555 dp, more than 600 - 112.
        val base = KeyboardFit.keyAreaWidth(600f * d, 37f * d, true)
        assertEquals(base, KeyboardFit.keyAreaWidth(600f * d, 37f * d, true, SidewaysWidth.WIDEST.stretch, 56f * d), 0.5f)
    }

    @Test
    fun uprightTheLevelsChangeNothing() {
        assertEquals(1080f, KeyboardFit.keyAreaWidth(1080f, 142f, false, SidewaysWidth.WIDEST.stretch, 100f), 0.01f)
    }

    @Test
    fun storedIdsRoundTripAndUnknownMeansTheDefault() {
        for (w in SidewaysWidth.entries) assertEquals(w, SidewaysWidth.fromId(w.id))
        assertEquals(SidewaysWidth.DEFAULT, SidewaysWidth.fromId(null))
        assertEquals(SidewaysWidth.DEFAULT, SidewaysWidth.fromId("huge"))
    }
}
