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
        val chuan = book.habits
        book.use(lift = true)
        book.habits.learn("d", 0.1f, 0f)
        book.changed()
        book.forget()
        book.save()
        assertTrue(chuan.isEmpty())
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
    fun forgettingReachesEveryKeyHabitsAreKeptUnder() {
        assertEquals(
            listOf(
                "habits", "habits-left", "habits-right", "habits-float", "habits-split",
                "habits-lift", "habits-lift-left", "habits-lift-right", "habits-lift-float", "habits-lift-split",
            ),
            HabitBook.ALL_KEYS,
        )
    }
}
