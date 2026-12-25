package io.github.ngosen.keyboard

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue

class HabitBookTest {
    /** A store that records which keys were read and written. */
    private class Kept(vararg entries: Pair<String, String>) : HabitBook.Store {
        val values = mutableMapOf(*entries)
        val reads = mutableListOf<String>()
        val writes = mutableListOf<String>()

        override fun read(key: String): String? {
            reads += key
            return values[key]
        }

        override fun write(key: String, value: String) {
            writes += key
            values[key] = value
        }
    }

    private fun learned(key: String) = TouchHabits().apply { repeat(50) { learn(key, 0.1f, 0f) } }

    @Test
    fun anUpgradeKeepsWhatChuanLearned() {
        // The key the habits were saved under before there were two modes, written out: renaming
        // HabitBook.CHUAN would lose every user's habits.
        val kept = Kept("habits" to learned("a").encode())
        val book = HabitBook(kept)
        assertFalse(book.habits.isEmpty())
        assertEquals(learned("a").offset("a"), book.habits.offset("a"))
    }

    @Test
    fun theLiftModesHabitsAreNeverTouchedWhileItStaysOff() {
        val kept = Kept()
        val book = HabitBook(kept)
        book.habits.learn("a", 0.1f, 0f)
        book.changed()
        book.save()
        book.use(lift = false)
        book.save()
        assertEquals(listOf(HabitBook.CHUAN), kept.reads)
        assertEquals(listOf(HabitBook.CHUAN), kept.writes)
    }

    @Test
    fun eachModeLearnsIntoItsOwnHabits() {
        val book = HabitBook(Kept())
        val chuan = book.habits
        assertTrue(book.use(lift = true))
        val lift = book.habits
        lift.learn("a", 0.2f, 0f)
        assertTrue(chuan.isEmpty())
        assertFalse(book.use(lift = true))
        assertTrue(book.use(lift = false))
        assertSame(chuan, book.habits)
    }

    @Test
    fun switchingSavesTheHabitsLeftAtOnce() {
        // A field restarted with the other mode skips onFinishInputView: nothing else would save them.
        val kept = Kept()
        val book = HabitBook(kept)
        book.habits.learn("a", 0.1f, 0f)
        book.changed()
        book.use(lift = true)
        assertEquals(listOf(HabitBook.CHUAN), kept.writes)
        assertFalse(TouchHabits.decode(kept.values.getValue(HabitBook.CHUAN)).isEmpty())
    }

    @Test
    fun onlyTheModeThatLearnedIsSaved() {
        val kept = Kept()
        val book = HabitBook(kept)
        book.use(lift = true)
        book.habits.learn("a", 0.1f, 0f)
        book.changed()
        book.save()
        assertEquals(listOf(HabitBook.LIFT), kept.writes)
    }

    @Test
    fun forgottenHabitsAreNotSavedBackWhenTheKeyboardHides() {
        val kept = Kept(HabitBook.CHUAN to learned("a").encode(), HabitBook.LIFT to learned("s").encode())
        val book = HabitBook(kept)
        book.use(lift = true)
        book.habits.learn("d", 0.1f, 0f)
        book.changed()
        for (key in HabitBook.ALL_KEYS) kept.values.remove(key)
        book.forgotten()
        book.save()
        assertTrue(book.habits.isEmpty())
        book.use(lift = false)
        assertTrue(book.habits.isEmpty())
        assertTrue(kept.writes.isEmpty())
    }

    @Test
    fun aDamagedValueStartsEmpty() {
        val book = HabitBook(Kept(HabitBook.CHUAN to "9;not:habits"))
        assertTrue(book.habits.isEmpty())
    }

    @Test
    fun eachSideOfOneHandLearnsIntoItsOwnHabits() {
        val kept = Kept()
        val book = HabitBook(kept)
        book.use(lift = true)
        val both = book.habits
        assertTrue(book.use(lift = true, hand = KeyboardFit.Hand.RIGHT))
        val right = book.habits
        right.learn("a", 0.2f, 0f)
        book.changed()
        assertTrue(both.isEmpty())
        assertTrue(book.use(lift = true, hand = KeyboardFit.Hand.LEFT))
        assertTrue(book.habits.isEmpty())
        // Saved under its own key as the side changed, apart from the two-handed habits.
        assertEquals(listOf("habits-lift-right"), kept.writes)
        assertTrue(book.use(lift = true))
        assertSame(both, book.habits)
    }

    @Test
    fun theFloatingBoardLearnsApart() {
        val kept = Kept()
        val book = HabitBook(kept)
        book.use(lift = true)
        assertTrue(book.use(lift = true, floating = true))
        book.habits.learn("a", 0.2f, 0f)
        book.changed()
        assertTrue(book.use(lift = true))
        assertTrue(book.habits.isEmpty())
        assertEquals(listOf("habits-lift-float"), kept.writes)
    }

    @Test
    fun splitKeysLearnApart() {
        val kept = Kept()
        val book = HabitBook(kept)
        assertTrue(book.use(lift = false, split = true))
        book.habits.learn("g", 0.2f, 0f)
        book.changed()
        assertTrue(book.use(lift = false))
        assertTrue(book.habits.isEmpty())
        assertEquals(listOf("habits-split"), kept.writes)
    }

    @Test
    fun eachScreenAndHoldKeepsItsOwnKey() {
        fun keys(split: Boolean) = listOf(false, true).flatMap { wide ->
            listOf(false, true).map { HabitBook.key(true, split = split, landscape = it, wide = wide) }
        }
        assertEquals(
            listOf("habits-lift", "habits-lift-land", "habits-lift-wide", "habits-lift-wide-land"),
            keys(split = false),
        )
        // The second is the key a phone's split habits always had.
        assertEquals(
            listOf("habits-lift-split", "habits-lift-split", "habits-lift-split-wide", "habits-lift-split-wide-land"),
            keys(split = true),
        )
    }

    @Test
    fun theFloatingBoardAndOneHandAreTheSameHoweverTheScreenIsHeld() {
        for (wide in listOf(false, true)) for (landscape in listOf(false, true)) {
            assertEquals("habits-lift-float", HabitBook.key(true, floating = true, landscape = landscape, wide = wide))
            assertEquals(
                "habits-lift-left",
                HabitBook.key(true, KeyboardFit.Hand.LEFT, landscape = landscape, wide = wide),
            )
        }
    }

    @Test
    fun turningThePhoneAndBackFindsTheUprightHabits() {
        val book = HabitBook(Kept())
        book.use(lift = true)
        val upright = book.habits
        upright.learn("a", 0.2f, 0f)
        assertTrue(book.use(lift = true, landscape = true))
        assertTrue(book.habits.isEmpty())
        assertTrue(book.use(lift = true))
        assertSame(upright, book.habits)
    }

    @Test
    fun aWideScreenStartsFromTheOldHabitsAsFewTouches() {
        val many = TouchHabits().apply { repeat(900) { learn("a", 0.2f, 0f) } }.encode()
        val kept = Kept("habits-lift" to many, "habits-lift-split" to many)
        HabitBook.settle(kept, wide = true)
        val book = HabitBook(kept)
        // The outer screen of a foldable may be where they were learned.
        book.use(lift = true)
        assertEquals(0.2f * 900 / 940, book.habits.offset("a").dx, 0.001f)
        for (split in listOf(false, true)) for (landscape in listOf(false, true)) {
            book.use(lift = true, split = split, landscape = landscape, wide = true)
            // Forty touches are half trusted.
            assertEquals(0.1f, book.habits.offset("a").dx, 0.001f)
        }
    }

    @Test
    fun oldHabitsAreSettledOnlyOnce() {
        // A foldable first used folded keeps its habits when it opens later.
        val kept = Kept("habits-lift" to learned("a").encode())
        HabitBook.settle(kept, wide = false)
        HabitBook.settle(kept, wide = true)
        val book = HabitBook(kept)
        book.use(lift = true)
        assertEquals(learned("a").offset("a"), book.habits.offset("a"))
        book.use(lift = true, wide = true)
        assertTrue(book.habits.isEmpty())
    }

    private fun habits(times: Int, dx: Float = 0.2f) =
        TouchHabits().apply { repeat(times) { learn("a", dx, 0f) } }.encode()

    @Test
    fun aBackupCarriesEveryLearnedSetAsFewTouches() {
        val kept = Kept("habits-lift" to habits(900), "habits-lift-land" to habits(3), "habits-lift-float" to "9;bad", "habits-lift-wide" to "1;")
        val saved = HabitBook.forBackup(kept)
        assertEquals(setOf("habits-lift", "habits-lift-land"), saved.keys)
        assertEquals(40, TouchHabits.decode(saved.getValue("habits-lift")).touches)
        assertEquals(3, TouchHabits.decode(saved.getValue("habits-lift-land")).touches)
    }

    @Test
    fun aRestoreFillsOnlyWhatThePhoneKnowsLess() {
        val kept = Kept("habits-lift" to habits(41, dx = 0.1f), "habits-lift-land" to habits(5, dx = 0.1f))
        val saved = mapOf("habits-lift" to habits(40), "habits-lift-land" to habits(40), "habits-lift-split" to habits(40), "other" to habits(40))
        assertTrue(HabitBook.restore(kept, saved))
        assertEquals(habits(41, dx = 0.1f), kept.values["habits-lift"])
        assertEquals(habits(40), kept.values["habits-lift-land"])
        assertEquals(habits(40), kept.values["habits-lift-split"])
        assertFalse("other" in kept.values)
        // The same file again finds nothing to do.
        assertFalse(HabitBook.restore(kept, saved))
    }

    @Test
    fun aKeyboardInUseTakesTheRestoredHabitsAndDoesNotWriteOverThem() {
        val kept = Kept()
        val book = HabitBook(kept)
        book.use(lift = true)
        book.habits.learn("a", -0.2f, 0f)
        book.changed()
        HabitBook.restore(kept, mapOf("habits-lift" to habits(40)))
        book.restored()
        book.save()
        assertEquals(0.1f, book.habits.offset("a").dx, 0.001f)
        assertEquals(habits(40), kept.values["habits-lift"])
    }

    @Test
    fun aRestoreKeepsWhatAKeyboardInUseLearnedButHasNotSaved() {
        val kept = Kept()
        val book = HabitBook(kept)
        book.use(lift = true)
        repeat(60) { book.habits.learn("a", -0.2f, 0f) }
        book.changed()
        // The store has none of the sixty yet, so the restore finds nothing to lose there.
        HabitBook.restore(kept, mapOf("habits-lift" to habits(40), "habits-lift-land" to habits(40)))
        book.restored()
        book.save()
        assertEquals(60, book.habits.touches)
        assertEquals(60, TouchHabits.decode(kept.values.getValue("habits-lift")).touches)
        book.use(lift = true, landscape = true)
        assertEquals(40, book.habits.touches)
    }

    @Test
    fun aRestoreThatWroteOverASaveIsPutRight() {
        val kept = Kept()
        val book = HabitBook(kept)
        repeat(60) { book.habits.learn("a", -0.2f, 0f) }
        book.changed()
        book.save()
        kept.values["habits"] = habits(40)
        book.restored()
        book.save()
        assertEquals(60, TouchHabits.decode(kept.values.getValue("habits")).touches)
    }

    @Test
    fun forgettingReachesEveryKeyHabitsAreKeptUnder() {
        val each = listOf("", "-left", "-right", "-float", "-land", "-wide", "-wide-land", "-split", "-split-wide", "-split-wide-land")
        assertEquals(
            listOf("habits", "habits-lift").flatMap { mode -> each.map { mode + it } }.toSet(),
            HabitBook.ALL_KEYS.toSet(),
        )
        assertEquals(HabitBook.ALL_KEYS.distinct(), HabitBook.ALL_KEYS)
    }
}
