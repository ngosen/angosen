package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class GeometryTest {
    @Test
    fun keysCentredSidewaysTakeTouchesFromTheBlankSides() {
        val g = Geometry(Layouts.LETTERS, 600f, 400f, left = 200f)
        val q = g.keys.first { it.key.text == "q" }
        val p = g.keys.first { it.key.text == "p" }
        assertEquals(200f, q.left, 0.01f)
        assertEquals(800f, p.right, 0.01f)
        assertSame(q, g.keyAt(20f, 10f))
        assertSame(p, g.keyAt(990f, 10f))
        // Far beside A it is still A, not Q a row up.
        assertSame(g.keys.first { it.key.text == "a" }, g.keyAt(20f, 140f))
    }

    @Test
    fun aKeyFollowsToTheSameKeyOfItsPageLaidOutAgain() {
        val old = Geometry(Layouts.LETTERS, 1000f, 400f)
        val now = Geometry(Layouts.LETTERS, 1000f, 300f)
        val a = old.keys.first { it.key.text == "a" }
        assertSame(now.keys.first { it.key.text == "a" }, now.follow(a, old))
    }

    @Test
    fun aKeyOfAnotherPageOrUnknownStaysAsItIs() {
        val old = Geometry(Layouts.SYMBOLS, 1000f, 400f)
        val now = Geometry(Layouts.LETTERS, 1000f, 400f)
        val k = old.keys.first()
        assertSame(k, now.follow(k, old))
        val stray = Geometry(Layouts.LETTERS, 1000f, 400f).keys.first()
        assertSame(stray, now.follow(stray, Geometry(Layouts.LETTERS, 1000f, 400f)))
    }

    private val all = listOf(Layouts.LETTERS, Layouts.SYMBOLS, Layouts.MORE_SYMBOLS)

    @Test
    fun everyRowSpansTenUnits() {
        for (layout in all) assertEquals(10f, layout.units, 1e-3f)
    }

    @Test
    fun keysStayInsideTheAreaAndDoNotOverlap() {
        for (layout in all) {
            val g = Geometry(layout, 1080f, 640f)
            for (k in g.keys) {
                assertTrue(k.left >= 0f && k.right <= 1080f + 0.01f && k.top >= 0f && k.bottom <= 640f + 0.01f)
            }
            for (a in g.keys) for (b in g.keys) {
                if (a === b) continue
                val overlap = a.left < b.right - 0.01f && b.left < a.right - 0.01f &&
                    a.top < b.bottom - 0.01f && b.top < a.bottom - 0.01f
                assertTrue("${a.key} overlaps ${b.key}", !overlap)
            }
        }
    }

    @Test
    fun theCentreOfEveryKeySelectsThatKey() {
        for (layout in all) {
            val g = Geometry(layout, 1080f, 640f)
            for (k in g.keys) assertEquals(k, g.keyAt(k.centerX, k.centerY))
        }
    }

    @Test
    fun theGapLeftOfTheHomeRowTypesA() {
        val g = Geometry(Layouts.LETTERS, 1000f, 400f)
        // Home row is the second of four 100 px rows; 'a' starts half a key (50 px) in.
        assertEquals("a", g.keyAt(10f, 150f).key.text)
        assertEquals("l", g.keyAt(990f, 150f).key.text)
    }

    @Test
    fun aTouchOutsideTheAreaSelectsTheNearestKey() {
        val g = Geometry(Layouts.LETTERS, 1000f, 400f)
        assertEquals("q", g.keyAt(-20f, -20f).key.text)
        assertEquals(KeyKind.ENTER, g.keyAt(1020f, 420f).key.kind)
    }

    @Test
    fun aTouchOnABoundaryGoesToTheKeyOnTheRight() {
        val g = Geometry(Layouts.LETTERS, 1000f, 400f)
        // q spans [0, 100), w spans [100, 200).
        assertEquals("w", g.keyAt(100f, 50f).key.text)
    }
}
