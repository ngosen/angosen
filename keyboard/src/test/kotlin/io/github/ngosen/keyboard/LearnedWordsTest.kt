package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnedWordsTest {
    private class FakeStore(var forgets: Boolean = true, override val broken: Boolean = false) : WordStore {
        val learning = mutableListOf<Learning>()
        var forgot = 0
        var waited = 0

        override fun setLearning(mode: Learning) {
            learning += mode
        }

        override fun saveAndWait(): Boolean {
            waited++
            return true
        }

        /** Runs inside [forget], as something the main thread does meanwhile. */
        var during: (() -> Unit)? = null

        override fun forget(): Boolean {
            forgot++
            during?.invoke()
            return forgets
        }
    }

    /** Values as the process sees them, and as last written, which a restart would read. */
    private class FakeDisk(var removes: Boolean = true) : LearnedDisk {
        var writes = true
        override var writtenAsked = 0
        override var writtenDone = 0
        override var forgetsAsked = 0
            set(value) {
                field = value
                flush()
            }
        override var forgetsDone = 0
            set(value) {
                field = value
                flush()
            }
        override var broken = false
        val forgetPending get() = forgetsDone < forgetsAsked
        var removed = 0

        override fun removeFiles(): Boolean {
            removed++
            return removes
        }

        override fun flush(): Boolean {
            if (!writes) return false
            writtenAsked = forgetsAsked
            writtenDone = forgetsDone
            return true
        }
    }

    // The two threads as queues the test runs by hand, in the order it chooses.
    private val workerQueue = ArrayDeque<Runnable>()
    private val mainQueue = ArrayDeque<Runnable>()
    private val disk = FakeDisk()
    private val words = LearnedWords<FakeStore>(disk, { workerQueue.addLast(it) }, { mainQueue.addLast(it) })

    private fun runWorker() {
        while (workerQueue.isNotEmpty()) workerQueue.removeFirst().run()
    }

    private fun runMain() {
        while (mainQueue.isNotEmpty()) mainQueue.removeFirst().run()
    }

    private fun runAll() {
        while (workerQueue.isNotEmpty() || mainQueue.isNotEmpty()) {
            runWorker()
            runMain()
        }
    }

    private fun open(store: FakeStore?, may: Boolean = true): MutableList<FakeStore> {
        val got = mutableListOf<FakeStore>()
        words.open({ may }, { store }, { got += it })
        return got
    }

    @Test
    fun opensOnceAndHandsTheStoreToEveryoneWaiting() {
        val store = FakeStore()
        val first = open(store)
        var opens = 0
        val second = mutableListOf<FakeStore>()
        words.open({ true }, { opens++; FakeStore() }, { second += it })
        runAll()
        assertEquals(0, opens)
        assertEquals(listOf(store), first)
        assertEquals(listOf(store), second)
        // Once open, at once.
        val third = open(FakeStore())
        assertEquals(listOf(store), third)
    }

    @Test
    fun aStoreThatDoesNotOpenIsNotTriedAgain() {
        val got = open(null)
        runAll()
        assertTrue(got.isEmpty())
        assertNull(words.store)
        open(FakeStore())
        assertTrue(workerQueue.isEmpty())
    }

    @Test
    fun anOpenRefusedForNowIsTriedAgainLater() {
        open(FakeStore(), may = false)
        runAll()
        assertFalse(words.opening)
        val store = FakeStore()
        val got = open(store)
        runAll()
        assertEquals(listOf(store), got)
    }

    @Test
    fun learningIsToldOnlyWhenItChanges() {
        val store = FakeStore()
        open(store)
        runAll()
        words.learnHere(Learning.LEARN)
        words.learnHere(Learning.LEARN)
        words.learnHere(Learning.FROZEN)
        words.learnHere(Learning.FROZEN)
        words.learnHere(Learning.LEARN)
        assertEquals(listOf(Learning.LEARN, Learning.FROZEN, Learning.LEARN), store.learning)
    }

    @Test
    fun aStoreOpeningWithLearningSwitchedOffIsToldOff() {
        val store = FakeStore()
        open(store)
        words.learnHere(Learning.OFF)
        runAll()
        // The core starts off but keeps the counts it read; OFF drops them.
        assertEquals(listOf(Learning.OFF), store.learning)
    }

    @Test
    fun aStoreOpeningBeforeAnyFieldIsToldNothing() {
        val store = FakeStore()
        open(store)
        runAll()
        assertTrue(store.learning.isEmpty())
    }

    @Test
    fun aStoreOpeningWhileInAPrivateFieldIsFrozen() {
        val store = FakeStore()
        open(store)
        words.learnHere(Learning.FROZEN)
        runAll()
        assertEquals(listOf(Learning.FROZEN), store.learning)
    }

    @Test
    fun onlyTheUsersSwitchTurnsLearningOff() {
        assertEquals(Learning.LEARN, Learning.of(on = true, here = true))
        assertEquals(Learning.FROZEN, Learning.of(on = true, here = false))
        assertEquals(Learning.OFF, Learning.of(on = false, here = true))
        assertEquals(Learning.OFF, Learning.of(on = false, here = false))
    }

    @Test
    fun aStoreOpeningInAnOrdinaryFieldStartsLearning() {
        val store = FakeStore()
        open(store)
        words.learnHere(Learning.LEARN)
        runAll()
        assertEquals(listOf(Learning.LEARN), store.learning)
    }

    @Test
    fun forgettingWithNoStoreRemovesTheFiles() {
        var result: Boolean? = null
        words.forget { result = it }
        runAll()
        assertEquals(true, result)
        assertEquals(1, disk.removed)
        assertFalse(disk.forgetPending)
    }

    @Test
    fun forgettingWhileTheStoreOpensWaitsForIt() {
        val store = FakeStore()
        open(store)
        var result: Boolean? = null
        words.forget { result = it }
        runAll()
        assertEquals(true, result)
        // Recorded before the store opened, the forget is done as it opens; its own turn then
        // finds nothing left to do.
        assertEquals(1, store.forgot)
        // The store has the files open: they are not removed under it.
        assertEquals(0, disk.removed)
    }

    @Test
    fun forgettingAnOpenStoreUsesIt() {
        val store = FakeStore()
        open(store)
        runAll()
        var result: Boolean? = null
        words.forget { result = it }
        runAll()
        assertEquals(true, result)
        assertEquals(1, store.forgot)
        assertEquals(0, disk.removed)
    }

    @Test
    fun forgettingAfterTheStoreFailedToOpenRemovesTheFiles() {
        open(null)
        runAll()
        var result: Boolean? = null
        words.forget { result = it }
        runAll()
        assertEquals(true, result)
        assertEquals(1, disk.removed)
    }

    @Test
    fun aFailedForgetSaysSoAndStaysAsked() {
        val store = FakeStore(forgets = false)
        open(store)
        runAll()
        var result: Boolean? = null
        words.forget { result = it }
        runAll()
        assertEquals(false, result)
        assertTrue(disk.forgetPending)
    }

    @Test
    fun aForgetLeftFromBeforeIsDoneAsTheStoreOpens() {
        disk.forgetsAsked = 1
        val store = FakeStore()
        val got = open(store)
        runAll()
        assertEquals(1, store.forgot)
        assertFalse(disk.forgetPending)
        assertSame(store, got.single())
    }

    @Test
    fun aBrokenFileIsRecordedAndForgettingClearsIt() {
        open(FakeStore(broken = true))
        runAll()
        assertTrue(words.broken)
        words.forget { }
        runAll()
        assertFalse(words.broken)
    }

    @Test
    fun savesWaitOnTheWorker() {
        words.save()
        runAll()
        val store = FakeStore()
        open(store)
        runAll()
        words.save()
        assertEquals(0, store.waited)
        runAll()
        assertEquals(1, store.waited)
    }

    @Test
    fun aForgetIsRecordedBeforeTheWorkerGetsToIt() {
        open(FakeStore())
        words.forget { }
        // The worker is still opening the store; the process may die now.
        assertTrue(disk.forgetPending)
    }

    @Test
    fun aForgetLeftFromBeforeRemovesTheFilesWhenTheStoreDoesNotOpen() {
        disk.forgetsAsked = 1
        open(null)
        runAll()
        assertEquals(1, disk.removed)
        assertFalse(disk.forgetPending)
    }

    @Test
    fun aForgetLeftFromBeforeRemovesTheFilesWhenOpeningIsRefused() {
        disk.forgetsAsked = 1
        open(FakeStore(), may = false)
        runAll()
        assertEquals(1, disk.removed)
        assertFalse(disk.forgetPending)
    }

    @Test
    fun theKeyboardHearsOfEveryForget() {
        val store = FakeStore(forgets = false)
        open(store)
        runAll()
        var heard = 0
        words.onForgotten = { heard++ }
        words.forget { }
        runAll()
        store.forgets = true
        words.forget { }
        runAll()
        assertEquals(2, heard)
    }

    @Test
    fun anEarlierForgetDoesNotClearALaterOne() {
        val store = FakeStore()
        open(store)
        runAll()
        words.forget { }
        // Asked again before the first ran: the first covers both, since it runs after both asks.
        words.forget { }
        runWorker()
        assertFalse(disk.forgetPending)
        // Asked once more after the worker took the first: still pending until its own turn.
        words.forget { }
        assertTrue(disk.forgetPending)
        runAll()
        assertFalse(disk.forgetPending)
    }

    @Test
    fun aForgetAskedWhileOneRunsStaysAsked() {
        val store = FakeStore()
        open(store)
        runAll()
        store.during = { words.forget { } }
        words.forget { }
        workerQueue.removeFirst().run()
        store.during = null
        // The first covered only what was asked before it began.
        assertTrue(disk.forgetPending)
        runAll()
        assertFalse(disk.forgetPending)
    }

    @Test
    fun aRefusedOpenKeepsNoCallers() {
        // Each keyboard service made while the guard refuses asks again; the ones gone since
        // must not be kept, or called once a later open succeeds.
        val first = open(FakeStore(), may = false)
        runAll()
        val store = FakeStore()
        val second = open(store)
        runAll()
        assertTrue(first.isEmpty())
        assertEquals(listOf(store), second)
    }

    @Test
    fun theKeyboardHearsOfAForgetLeftFromBefore() {
        disk.forgetsAsked = 1
        var heard = 0
        words.onForgotten = { heard++ }
        open(FakeStore())
        runAll()
        assertEquals(1, heard)
    }

    @Test
    fun theKeyboardHearsOfAForgetLeftFromBeforeWhenOpeningIsRefused() {
        disk.forgetsAsked = 1
        var heard = 0
        words.onForgotten = { heard++ }
        open(FakeStore(), may = false)
        runAll()
        assertEquals(1, heard)
    }

    @Test
    fun openingWithNothingToForgetTellsNoOne() {
        var heard = 0
        words.onForgotten = { heard++ }
        open(FakeStore(), may = false)
        runAll()
        open(FakeStore())
        runAll()
        assertEquals(0, heard)
    }

    @Test
    fun aForgetDoneWhileWritesFailIsWrittenAtTheNextSave() {
        open(FakeStore())
        runAll()
        disk.writes = false
        words.forget { }
        runAll()
        disk.writes = true
        words.save()
        runAll()
        // Left unwritten, a restart would forget again, and with it words learned since.
        assertEquals(1, disk.writtenAsked)
        assertEquals(1, disk.writtenDone)
    }

    @Test
    fun aSaveWaitsWhileTheDoneCountIsNotWritten() {
        val store = FakeStore()
        open(store)
        runAll()
        words.forget { }
        // The ask is on the disk; only the done count fails.
        disk.writes = false
        runAll()
        assertEquals(1, disk.writtenAsked)
        assertEquals(0, disk.writtenDone)
        // Words saved now would be lost to the forget a restart repeats.
        words.save()
        runAll()
        assertEquals(0, store.waited)
        disk.writes = true
        words.save()
        runAll()
        assertEquals(1, store.waited)
    }

    @Test
    fun aSaveGoesAheadWhenNeitherCountWasWritten() {
        val store = FakeStore()
        open(store)
        runAll()
        disk.writes = false
        words.forget { }
        runAll()
        // A restart finds no forget asked, so it takes nothing saved now.
        words.save()
        runAll()
        assertEquals(1, store.waited)
    }

    @Test
    fun aFailingWriteWithNothingToForgetStillSaves() {
        val store = FakeStore()
        open(store)
        runAll()
        disk.writes = false
        words.save()
        runAll()
        assertEquals(1, store.waited)
    }

    @Test
    fun aForgetAskedWhileWritesFailIsWrittenBeforeItRuns() {
        val store = FakeStore()
        open(store)
        runAll()
        disk.writes = false
        words.forget { }
        disk.writes = true
        var writtenWhenForgetting = -1
        store.during = { writtenWhenForgetting = disk.writtenAsked }
        runAll()
        assertEquals(1, writtenWhenForgetting)
    }

    @Test
    fun aStoreThatDidNotOpenKeepsNoCallers() {
        open(null)
        runAll()
        var called = false
        words.open({ true }, { FakeStore() }, { called = true })
        runAll()
        assertFalse(called)
        assertTrue(workerQueue.isEmpty())
    }

    @Test
    fun theSettingsPageWorksOnTheOpenStoreOnTheWorker() {
        val store = FakeStore()
        open(store)
        runAll()
        var got: Int? = -1
        var forgotten = 0
        words.onForgotten = { forgotten++ }
        words.withStore(forgets = true, task = { s -> s.forgot }) { got = it }
        assertEquals("not before the worker runs", -1, got)
        runAll()
        assertEquals(0, got)
        assertEquals("the keyboard drops suggestions from what went", 1, forgotten)
    }

    @Test
    fun theSettingsPageGetsNothingWithoutAStore() {
        var got: Int? = -1
        words.withStore(task = { 1 }) { got = it }
        runAll()
        assertNull(got)
        open(null)
        runAll()
        words.withStore(task = { 1 }) { got = it }
        runAll()
        assertNull("a store that did not open", got)
    }

    @Test
    fun theSettingsPageWaitsOutAForgetStillOwed() {
        val store = FakeStore(forgets = false)
        open(store)
        runAll()
        words.forget { }
        runAll()
        assertTrue(disk.forgetPending)
        var ran = false
        var got: Int? = -1
        words.withStore(task = { ran = true; 1 }) { got = it }
        runAll()
        assertFalse("would list or change words about to go", ran)
        assertNull(got)
        store.forgets = true
        words.forget { }
        runAll()
        words.withStore(task = { 2 }) { got = it }
        runAll()
        assertEquals(2, got)
    }
}
