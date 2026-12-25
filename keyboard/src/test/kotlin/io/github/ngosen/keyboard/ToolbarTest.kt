package io.github.ngosen.keyboard

import io.github.ngosen.keyboard.Toolbar.Tool.APPEARANCE
import io.github.ngosen.keyboard.Toolbar.Tool.CLIPS
import io.github.ngosen.keyboard.Toolbar.Tool.EDIT
import io.github.ngosen.keyboard.Toolbar.Tool.EMOJI
import io.github.ngosen.keyboard.Toolbar.Tool.GRID
import io.github.ngosen.keyboard.Toolbar.Tool.HIDE
import io.github.ngosen.keyboard.Toolbar.Tool.METHOD
import io.github.ngosen.keyboard.Toolbar.Tool.ONE_HAND
import io.github.ngosen.keyboard.Toolbar.Tool.SETTINGS
import io.github.ngosen.keyboard.Toolbar.Tool.VOICE
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolbarTest {
    private val every = Toolbar.Tool.entries.toSet()
    private val all = listOf(GRID) + Toolbar.DEFAULT + HIDE + EMOJI

    @Test
    fun aPhoneHeldUprightFitsEveryTool() {
        assertEquals(all.toSet(), Toolbar.fit(all, 360f, oneHanded = false))
    }

    @Test
    fun aNarrowScreenDropsTheLastOnesFirst() {
        assertEquals(all.toSet() - HIDE, Toolbar.fit(all, 320f, oneHanded = false))
        assertEquals(setOf(GRID, CLIPS, VOICE, EMOJI), Toolbar.fit(all, 200f, oneHanded = false))
    }

    @Test
    fun oneHandedKeysDropTheirOwnButtonFirst() {
        // The buttons beside the keys still expand them.
        assertEquals(all.toSet() - ONE_HAND, Toolbar.fit(all, 320f, oneHanded = true))
        assertEquals(all.toSet() - ONE_HAND - HIDE, Toolbar.fit(all, 260f, oneHanded = true))
    }

    @Test
    fun aToolTheFieldDoesNotAllowTakesNoRoom() {
        val field = all - CLIPS - VOICE
        assertEquals(field.toSet(), Toolbar.fit(field, 250f, oneHanded = false))
    }

    @Test
    fun theGridAndTheEmojiAreNeverDropped() {
        assertEquals(setOf(GRID, EMOJI), Toolbar.fit(all, 50f, oneHanded = false))
        assertEquals(setOf(GRID), Toolbar.fit(all - EMOJI, 0f, oneHanded = false))
    }

    @Test
    fun buttonsSpreadEvenlyBetweenBothEnds() {
        assertArrayEquals(intArrayOf(0, 70, 140, 210), Toolbar.spread(260, 50, 4))
        assertArrayEquals(intArrayOf(0, 210), Toolbar.spread(260, 50, 2))
        assertArrayEquals(intArrayOf(0), Toolbar.spread(260, 50, 1))
        assertArrayEquals(intArrayOf(), Toolbar.spread(260, 50, 0))
    }

    @Test
    fun theLastButtonReachesTheEndWhateverTheRounding() {
        assertEquals(1000 - 126, Toolbar.spread(1000, 126, 7).last())
    }

    @Test
    fun theSystemHidesTheKeyboardWithItsStripOrItsButtons() {
        assertTrue(Toolbar.systemHides(captionDp = 48f, navigationDp = 24f)) // gestures, strip drawn
        assertTrue(Toolbar.systemHides(captionDp = 0f, navigationDp = 48f)) // three buttons
        assertFalse(Toolbar.systemHides(captionDp = 0f, navigationDp = 24f)) // gestures alone
        assertFalse(Toolbar.systemHides(captionDp = 0f, navigationDp = 0f))
    }

    @Test
    fun theChoiceIsStoredByNameAndAnEmptyOneIsKept() {
        for (chosen in listOf(emptyList(), listOf(HIDE, EDIT), Toolbar.CHOICES)) {
            assertEquals(chosen, Toolbar.decode(Toolbar.encode(chosen)))
        }
        assertEquals(Toolbar.DEFAULT, Toolbar.decode(null))
        // A tool of another version, or one that is always there, is not a choice.
        assertEquals(listOf(CLIPS), Toolbar.decode("clips,translate,emoji,clips"))
    }

    @Test
    fun asManyChoicesAsTheScreenIsWide() {
        assertEquals(4, Toolbar.roomFor(320))
        assertEquals(5, Toolbar.roomFor(360))
        assertEquals(6, Toolbar.roomFor(411))
        assertEquals(Toolbar.CHOICES.size, Toolbar.roomFor(1280))
        // What the settings allow, the bar shows.
        val chosen = Toolbar.CHOICES.take(Toolbar.roomFor(360)) + GRID + EMOJI
        assertEquals(chosen.toSet(), Toolbar.fit(chosen, 356f, oneHanded = false))
    }

    @Test
    fun columnsBesideTheKeysKeepTheTextToolsLeft() {
        assertEquals(
            listOf(GRID, CLIPS, VOICE) to listOf(SETTINGS, EMOJI),
            Toolbar.beside(listOf(GRID, CLIPS, VOICE, SETTINGS, EMOJI), 3),
        )
    }

    @Test
    fun undoAndRedoStandWithTheTextTools() {
        assertEquals(
            listOf(GRID, Toolbar.Tool.UNDO, Toolbar.Tool.REDO) to listOf(SETTINGS, EMOJI),
            Toolbar.beside(listOf(GRID, Toolbar.Tool.UNDO, Toolbar.Tool.REDO, SETTINGS, EMOJI), 3),
        )
        assertEquals(listOf(Toolbar.Tool.UNDO, Toolbar.Tool.REDO), Toolbar.decode("undo,redo"))
    }

    @Test
    fun aFullColumnHandsItsButtonsToTheOther() {
        assertEquals(
            listOf(GRID, CLIPS, VOICE) to listOf(EDIT, SETTINGS, EMOJI),
            Toolbar.beside(listOf(GRID, CLIPS, VOICE, EDIT, SETTINGS, EMOJI), 3),
        )
        assertEquals(
            listOf(GRID, APPEARANCE, METHOD) to listOf(SETTINGS, HIDE, EMOJI),
            Toolbar.beside(listOf(GRID, APPEARANCE, METHOD, SETTINGS, HIDE, EMOJI), 3),
        )
        val (left, right) = Toolbar.beside(every.toList(), 3)
        assertEquals(listOf(GRID, CLIPS, VOICE), left)
        assertEquals(listOf(EDIT, Toolbar.Tool.UNDO, EMOJI), right)
    }

    @Test
    fun aHideButtonAddedForThePhoneNeverTakesTheChosenOnesPlace() {
        val chosen = Toolbar.DEFAULT + METHOD + GRID + EMOJI
        assertEquals(chosen.toSet(), Toolbar.fit(chosen + HIDE, 356f, oneHanded = false, spare = HIDE))
        assertEquals(chosen.toSet() + HIDE, Toolbar.fit(chosen + HIDE, 407f, oneHanded = false, spare = HIDE))
        val (left, right) = Toolbar.beside(listOf(GRID, CLIPS, VOICE, METHOD, SETTINGS, HIDE, EMOJI), 3, spare = HIDE)
        assertEquals(setOf(GRID, CLIPS, VOICE, METHOD, SETTINGS, EMOJI), (left + right).toSet())
    }

    private val shown = setOf(GRID, CLIPS, VOICE, SETTINGS, EMOJI)

    @Test
    fun aToolDraggedAlongTheBarTakesTheSlotItIsDroppedOn() {
        val chosen = listOf(CLIPS, VOICE, SETTINGS)
        assertEquals(listOf(VOICE, SETTINGS, CLIPS), Toolbar.move(chosen, CLIPS, 2, shown, 5))
        assertEquals(listOf(SETTINGS, CLIPS, VOICE), Toolbar.move(chosen, SETTINGS, 0, shown, 5))
        assertEquals(chosen, Toolbar.move(chosen, VOICE, 1, shown, 5))
        assertEquals(listOf(CLIPS, EDIT, VOICE, SETTINGS), Toolbar.move(chosen, EDIT, 1, shown, 5))
        assertEquals(listOf(EDIT), Toolbar.move(emptyList(), EDIT, 0, shown, 5))
    }

    @Test
    fun aFullBarGivesUpTheToolDroppedOn() {
        val chosen = listOf(CLIPS, VOICE, SETTINGS)
        assertEquals(listOf(CLIPS, EDIT, SETTINGS), Toolbar.move(chosen, EDIT, 1, shown, 3))
        assertEquals(listOf(CLIPS, VOICE, EDIT), Toolbar.move(chosen, EDIT, 9, shown, 3))
        // One already there only moves.
        assertEquals(listOf(VOICE, CLIPS, SETTINGS), Toolbar.move(chosen, VOICE, 0, shown, 3))
    }

    @Test
    fun aToolDroppedOnABarTooNarrowForAllTheChosenShows() {
        // One-handed on a 320 dp phone: five buttons, so settings is already left out.
        val chosen = listOf(CLIPS, VOICE, EDIT, SETTINGS)
        fun shown(tools: List<Toolbar.Tool>) = Toolbar.fit(listOf(GRID) + tools + EMOJI, 252f, oneHanded = true)
        val now = shown(chosen)
        assertEquals(setOf(GRID, CLIPS, VOICE, EDIT, EMOJI), now)
        for (slot in 0..3) {
            val dropped = Toolbar.move(chosen, METHOD, slot, now, 3)
            assertTrue(METHOD in shown(dropped))
            assertTrue(SETTINGS in dropped)
        }
        assertEquals(setOf(GRID, VOICE, EDIT, CLIPS, EMOJI), shown(Toolbar.move(chosen, CLIPS, 2, now, 3)))
    }

    @Test
    fun aToolThatDoesNotShowNowKeepsItsPlace() {
        // No microphone in this field: it is not a slot, nor lost.
        val chosen = listOf(CLIPS, VOICE, SETTINGS)
        val field = shown - VOICE
        assertEquals(listOf(VOICE, SETTINGS, CLIPS), Toolbar.move(chosen, CLIPS, 1, field, 5))
        assertEquals(listOf(CLIPS, VOICE, EDIT), Toolbar.move(chosen, EDIT, 1, field, 3))
    }

    @Test
    fun theSlotIsTheButtonNearestTheFinger() {
        // Five buttons 50 wide in 450: centres at 25, 125, 225, 325, 425.
        fun at(x: Float) = Toolbar.slotAt(x, 450, 50, inner = 3, total = 5)
        assertEquals(listOf(0, 0, 0, 1, 2, 2), listOf(0f, 125f, 170f, 180f, 325f, 450f).map(::at))
        assertEquals(0, Toolbar.slotAt(200f, 450, 50, inner = 1, total = 3))
    }

    @Test
    fun theButtonsStandInTheChosenOrder() {
        assertEquals(listOf(GRID, SETTINGS, CLIPS), Toolbar.order(listOf(SETTINGS, CLIPS)).take(3))
        assertEquals(EMOJI, Toolbar.order(emptyList()).last())
        assertEquals(every, Toolbar.order(listOf(SETTINGS)).toSet())
        val (left, right) = Toolbar.beside(listOf(GRID, SETTINGS, VOICE, CLIPS, EMOJI), 3)
        assertEquals(listOf(GRID, VOICE, CLIPS) to listOf(SETTINGS, EMOJI), left to right)
    }
}
