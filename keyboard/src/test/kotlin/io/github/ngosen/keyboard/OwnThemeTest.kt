package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class OwnThemeTest {
    private val night = OwnTheme(3, 0.25f, 1f, 1.7f, 40, KeyTint.VIOLET, KeyColours.DARK)

    @Test
    fun `themes come back as they were stored, in order`() {
        val themes = listOf(night, OwnTheme(1))
        assertEquals(themes, OwnTheme.decode(OwnTheme.encode(themes)))
    }

    @Test
    fun `nothing stored is no theme`() {
        assertEquals(emptyList<OwnTheme>(), OwnTheme.decode(null))
        assertEquals(emptyList<OwnTheme>(), OwnTheme.decode(OwnTheme.encode(emptyList())))
    }

    @Test
    fun `a broken line loses only itself, and values out of range are brought back`() {
        val text = "x,0,0,1,20,jade,phone\n5,NaN,0,1,20,jade,phone\n" + OwnTheme.encode(listOf(night)) + "\n7,2,-1,9,300,none,none"
        assertEquals(listOf(night, OwnTheme(7, 1f, 0f, PhotoFit.MOST_ZOOM, 100)), OwnTheme.decode(text))
    }

    @Test
    fun themesFromABackupJoinTheOnesHere() {
        val mine = listOf(night, OwnTheme(5))
        // The first is mine under another number, the second only looks like mine: its photo is another.
        val theirs = listOf(night.copy(photo = 1), OwnTheme(2), OwnTheme(3, percent = 9))
        val got = OwnTheme.merged(mine, theirs, worn = 3) { a, b -> a.photo == 3 && b.photo == 1 }
        assertEquals(OwnTheme.Merged(theirs.drop(1), mapOf(1 to 3), left = 0), got)
    }

    @Test
    fun theThemeWornComesInFirstWhenRoomIsShort() {
        val mine = (1..OwnTheme.MOST - 2).map { OwnTheme(it) }
        val theirs = (1..4).map { OwnTheme(it) }
        assertEquals(OwnTheme.Merged(listOf(OwnTheme(1), OwnTheme(4)), emptyMap(), left = 2), OwnTheme.merged(mine, theirs, worn = 4) { _, _ -> false })
        assertEquals(4, OwnTheme.merged(mine + mine.take(2), theirs, worn = 4) { _, _ -> false }.left)
    }
}
