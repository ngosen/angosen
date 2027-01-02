package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** A clock the test moves by hand; delayed actions run when it passes their time. */
private class HandClock : Timers {
    var ms = 0L
    private val due = mutableListOf<Pair<Long, Runnable>>()

    override fun now() = ms

    override fun post(action: Runnable, delayMs: Long) {
        due += ms + delayMs to action
    }

    override fun cancel(action: Runnable) {
        due.removeAll { it.second === action }
    }

    fun advance(by: Long) {
        val end = ms + by
        while (true) {
            val next = due.filter { it.first <= end }.minByOrNull { it.first } ?: break
            due.remove(next)
            ms = next.first
            next.second.run()
        }
        ms = end
    }
}

/** What the presses did, in order, as one line each. */
private class Recorder : Presses.Output {
    val done = mutableListOf<String>()
    var holdingEnterOpens = false

    /** The near letters each text came with. */
    val nears = mutableListOf<String>()

    /** Characters that began to wait, and whether the app says the caret is still where they were typed. */
    var waits = 0
    var there = true

    override fun waitStarted() {
        waits++
    }

    override fun stillThere() = there

    /** Whether the app fixes the next word a key ends, and the last text ended one. */
    var fixes = false

    override fun slipFixed() = fixes && done.last() in listOf("text  ", "text ,", "enter", "swipe")

    var before: Char? = null

    override fun letterBefore() = before

    override fun text(text: String, near: Touch) {
        done += "text $text"
        nears += near.letters
    }

    override fun swap(alt: String) {
        done += "swap $alt"
    }

    override fun backspace() {
        done += "backspace"
    }

    /** False for an editor that cannot say what is before the caret: only a character goes. */
    var wordsGo = true

    override fun deleteWord(): Boolean {
        done += "word"
        return wordsGo
    }

    override fun enter() {
        done += "enter"
    }

    override fun enterHeld(): Boolean {
        done += "enter held"
        return holdingEnterOpens
    }

    override fun tab() {
        done += "tab"
    }

    override fun emoji() {
        done += "emoji"
    }

    override fun ctrl() {
        done += "ctrl"
    }

    override fun trackpad(on: Boolean) {
        done += if (on) "trackpad" else "keys"
    }

    override fun moveCaret(columns: Int, lines: Int, select: Boolean) {
        done += "caret $columns $lines" + if (select) " select" else ""
    }

    override fun switchLanguage() {
        done += "switch"
    }

    override fun page(kind: KeyKind) {
        done += "page $kind"
    }

    override fun feel(long: Boolean) = Unit

    /** The keys that would have sounded. */
    val heard = mutableListOf<String>()

    override fun struck(k: PlacedKey) {
        heard += k.key.text.ifEmpty { k.key.kind.name }
    }

    /** The bubble's labels, when a test follows them. */
    val bubbles = mutableListOf<String>()

    /** The key the bubble shows over, as the view keeps it to know which lift fades it. */
    var bubbleKey: PlacedKey? = null

    override fun pressed(k: PlacedKey, label: String) {
        bubbles += label
        bubbleKey = k
    }

    /** Keys lifted, by label, when a test follows them. */
    val lifts = mutableListOf<String>()

    var liftedKey: PlacedKey? = null

    /** The last key lifted with no other finger on it: the one whose bubble the view fades. */
    var freedKey: PlacedKey? = null

    /** Every key so lifted, in order. */
    val freed = mutableListOf<PlacedKey>()

    override fun lifted(k: PlacedKey, held: Boolean) {
        lifts += k.key.text
        liftedKey = k
        if (!held) {
            freedKey = k
            freed += k
        }
    }

    override fun alternatesOpened() {
        done += "alternates"
    }

    override fun alternatesChanged() = Unit

    override fun learned() = Unit

    val swipes = mutableListOf<Swipe>()

    override fun swiped(swipe: Swipe) {
        done += "swipe"
        swipes += swipe
    }
}

class PressesTest {
    private val clock = HandClock()
    private val out = Recorder()
    private val presses = Presses(Shift(), clock, out, 20f).apply {
        letters = Layouts.LETTERS
        geometry = Geometry(Layouts.LETTERS, 1000f, 400f)
    }

    private fun key(kind: KeyKind, text: String = ""): PlacedKey =
        presses.geometry!!.keys.first { it.key.kind == kind && (text.isEmpty() || it.key.text == text) }

    private fun down(id: Int, k: PlacedKey) {
        presses.landing()
        presses.press(id, k.centerX, k.centerY)
    }

    private fun up(id: Int, k: PlacedKey) = presses.lift(id, k.centerX, k.centerY)

    private fun tap(k: PlacedKey) {
        down(0, k)
        up(0, k)
    }

    private val a get() = key(KeyKind.CHAR, "a")
    private val b get() = key(KeyKind.CHAR, "b")
    private val space get() = key(KeyKind.SPACE)

    @Test
    fun aLetterTypesWhenItLandsAndASpaceWhenItLifts() {
        down(0, a)
        assertEquals(listOf("text a"), out.done)
        up(0, a)
        down(0, space)
        assertEquals(listOf("text a"), out.done)
        up(0, space)
        assertEquals(listOf("text a", "text  "), out.done)
    }

    @Test
    fun aFingerLandingTypesTheSpaceStillHeldFirst() {
        down(0, space)
        down(1, a)
        assertEquals(listOf("text  ", "text a"), out.done)
        up(0, space)
        up(1, a)
        assertEquals(listOf("text  ", "text a"), out.done)
    }

    @Test
    fun overlappingLettersKeepTheOrderTheyLanded() {
        down(0, a)
        down(1, b)
        up(0, a)
        up(1, b)
        down(0, b)
        down(1, a)
        up(1, a)
        up(0, b)
        assertEquals(listOf("text a", "text b", "text b", "text a"), out.done)
    }

    @Test
    fun aShiftHeldWhileALetterLandsCapitalizesIt() {
        val shift = key(KeyKind.SHIFT)
        down(0, shift)
        down(1, a)
        up(0, shift)
        up(1, a)
        tap(a)
        assertEquals(listOf("text A", "text a"), out.done)
    }

    @Test
    fun twoQuickShiftTapsLockCapitals() {
        val shift = key(KeyKind.SHIFT)
        tap(shift)
        clock.advance(200)
        tap(shift)
        tap(a)
        tap(b)
        assertEquals(listOf("text A", "text B"), out.done)
    }

    @Test
    fun aHeldBackspaceRepeatsUntilItLifts() {
        val back = key(KeyKind.BACKSPACE)
        down(0, back)
        clock.advance(399)
        assertEquals(1, out.done.size)
        clock.advance(1 + 50 + 50)
        assertEquals(4, out.done.size)
        up(0, back)
        clock.advance(500)
        assertEquals(List(4) { "backspace" }, out.done)
    }

    @Test
    fun aBackspaceHeldAboutASecondTurnsToWords() {
        val back = key(KeyKind.BACKSPACE)
        down(0, back)
        clock.advance(400 + 11 * 50)
        assertEquals(List(13) { "backspace" }, out.done)
        clock.advance(50)
        assertEquals(List(13) { "backspace" } + "word", out.done)
        clock.advance(149)
        assertEquals("words come slower", 14, out.done.size)
        clock.advance(1 + 150)
        assertEquals(List(13) { "backspace" } + List(3) { "word" }, out.done)
        // Each word 15 ms sooner than the last (135, 120, 105, 90, 75, 60, 45), down to 40 ms.
        clock.advance(120 + 105 + 90 + 75 + 60 - 15)
        assertEquals(21, out.done.size)
        clock.advance(44)
        assertEquals(21, out.done.size)
        clock.advance(1)
        assertEquals(22, out.done.size)
        clock.advance(39)
        assertEquals(22, out.done.size)
        clock.advance(1)
        assertEquals("never faster than 40 ms", 23, out.done.size)
        clock.advance(40)
        assertEquals(24, out.done.size)
        up(0, back)
        clock.advance(1000)
        assertEquals(24, out.done.size)
        // A new press starts again with characters.
        down(0, back)
        clock.advance(400)
        assertEquals(List(13) { "backspace" } + List(11) { "word" } + List(2) { "backspace" }, out.done)
        up(0, back)
    }

    @Test
    fun aHeldBackspaceKeepsThePaceOfCharactersWhereNoWordGoes() {
        out.wordsGo = false
        val back = key(KeyKind.BACKSPACE)
        down(0, back)
        clock.advance(400 + 12 * 50 + 50 * 3)
        assertEquals(List(13) { "backspace" } + List(4) { "word" }, out.done)
        up(0, back)
    }

    @Test
    fun theFirstWordThatGoesAfterCharactersOnlyStartsSlow() {
        out.wordsGo = false
        val back = key(KeyKind.BACKSPACE)
        down(0, back)
        clock.advance(400 + 12 * 50 + 7 * 50)
        assertEquals(13 + 8, out.done.size)
        out.wordsGo = true
        clock.advance(50)
        assertEquals(22, out.done.size)
        clock.advance(149)
        assertEquals("150 ms before the next word", 22, out.done.size)
        clock.advance(1)
        assertEquals(23, out.done.size)
        up(0, back)
    }

    @Test
    fun aFingerSlidingOffBackspaceStillDeletesCharacters() {
        val back = key(KeyKind.BACKSPACE)
        down(0, back)
        presses.move(0, back.centerX - 100f, back.centerY)
        clock.advance(400)
        up(0, back)
        assertEquals(listOf("backspace", "backspace"), out.done)
    }

    @Test
    fun aHeldSpaceTurnsTheKeysIntoATrackpadAndTypesNoSpace() {
        down(0, space)
        clock.advance(349)
        assertEquals(false, presses.tracking)
        clock.advance(1)
        assertEquals(true, presses.tracking)
        up(0, space)
        assertEquals(listOf("trackpad", "keys"), out.done)
        assertEquals(false, presses.tracking)
        tap(space)
        assertEquals(listOf("trackpad", "keys", "text  "), out.done)
    }

    @Test
    fun theTrackpadFingerMovesTheCaretByWholeStepsKeepingWhatIsLeftOver() {
        val x = space.centerX
        val y = space.centerY
        down(0, space)
        clock.advance(500)
        // 4.6 across a character and 14.6 a line, at one pixel a dp, for a slow finger.
        slowly { presses.move(0, x + 4f, y) }
        slowly { presses.move(0, x + 10f, y) }
        slowly { presses.move(0, x + 15f, y) }
        slowly { presses.move(0, x + 15f, y - 30f) }
        slowly { presses.lift(0, x - 1f, y - 30f) }
        assertEquals(listOf("trackpad", "caret 2 0", "caret 1 0", "caret 0 -2", "caret -3 0", "keys"), out.done)
    }

    /** A finger moving at a placing pace: well under PadSpeed.SLOW. */
    private fun slowly(step: () -> Unit) {
        clock.advance(400)
        step()
    }

    private fun columnsMoved(): Int = out.done.filter { it.startsWith("caret") }.sumOf { it.split(" ")[1].toInt() }

    @Test
    fun aFastSweepCarriesTheCaretFurtherThanASlowOne() {
        val x = space.centerX
        val y = space.centerY
        down(0, space)
        clock.advance(500)
        // 300 dp in 30 steps of 10, 400 ms apart: a slow finger, one character for each 4.6.
        for (i in 1..30) slowly { presses.move(0, x - 10f * i, y) }
        presses.lift(0, x - 300f, y)
        val slow = columnsMoved()
        assertEquals(-65, slow)
        out.done.clear()
        down(0, space)
        clock.advance(500)
        // The same 300 dp swept in 100 ms.
        for (i in 1..10) {
            clock.advance(10)
            presses.move(0, x - 30f * i, y)
        }
        presses.lift(0, x - 300f, y)
        assertTrue("fast ${columnsMoved()} vs slow $slow", columnsMoved() < 2 * slow)
    }

    @Test
    fun aSecondFingerOnTheTrackpadSelectsAndTypesNothing() {
        val x = space.centerX
        val y = space.centerY
        down(0, space)
        clock.advance(500)
        presses.landing()
        assertEquals(null, presses.press(1, a.centerX, a.centerY))
        up(1, a)
        slowly { presses.move(0, x + 6f, y) }
        // Landing again ends the selection; the caret then moves on its own.
        presses.landing()
        presses.press(1, b.centerX, b.centerY)
        slowly { presses.move(0, x + 12f, y) }
        up(1, b)
        presses.lift(0, x + 12f, y)
        assertEquals(listOf("trackpad", "caret 1 0 select", "caret 1 0", "keys"), out.done)
        assertTrue(presses.held.isEmpty())
    }

    @Test
    fun aFingerSlidingOffTheSpaceBarIsNotHoldingIt() {
        down(0, space)
        presses.move(0, space.centerX, space.centerY - 11f)
        clock.advance(1000)
        presses.lift(0, space.centerX, space.centerY - 11f)
        assertEquals(listOf("text  "), out.done)
    }

    @Test
    fun aSwipeBeforeTheHoldSwitchesAndNoTrackpadFollows() {
        down(0, space)
        presses.move(0, space.centerX + 200f, space.centerY)
        clock.advance(1000)
        up(0, space)
        assertEquals(listOf("switch"), out.done)
    }

    @Test
    fun aSlowSwipeUnderWayBeforeTheHoldStillSwitches() {
        down(0, space)
        clock.advance(340)
        presses.move(0, space.centerX + 11f, space.centerY)
        clock.advance(1000)
        assertEquals(false, presses.tracking)
        presses.move(0, space.centerX + 200f, space.centerY)
        up(0, space)
        assertEquals(listOf("switch"), out.done)
    }

    @Test
    fun theSystemTakingTheGestureBackEndsTheTrackpad() {
        down(0, space)
        clock.advance(500)
        presses.cancel()
        assertEquals(listOf("trackpad", "keys"), out.done)
        tap(a)
        assertEquals(listOf("trackpad", "keys", "text a"), out.done)
    }

    @Test
    fun aSwipeAlongTheSpaceBarSwitchesAndTypesNoSpace() {
        val k = space
        down(0, k)
        presses.move(0, k.centerX + (k.right - k.left) / 4, k.centerY)
        presses.lift(0, k.centerX + (k.right - k.left) / 4, k.centerY)
        clock.advance(1000)
        assertEquals(listOf("switch"), out.done)
    }

    @Test
    fun aLongPressSwapsTheLetterForTheChosenAlternate() {
        val d = key(KeyKind.CHAR, "d")
        down(0, d)
        clock.advance(379)
        assertEquals(listOf("text d"), out.done)
        clock.advance(1)
        up(0, d)
        assertEquals(listOf("text d", "alternates", "swap \$"), out.done)
    }

    @Test
    fun aSecondFingerClosesTheAlternatesWithoutASwap() {
        val d = key(KeyKind.CHAR, "d")
        down(0, d)
        clock.advance(400)
        down(1, a)
        up(0, d)
        up(1, a)
        assertEquals(listOf("text d", "alternates", "text a"), out.done)
    }

    @Test
    fun thePhonePadsZeroTypesOnceWhenThePressEnds() {
        presses.geometry = Geometry(Layouts.PHONE, 1000f, 400f)
        val zero = key(KeyKind.CHAR, "0")
        val five = key(KeyKind.CHAR, "5")
        tap(zero)
        down(0, zero)
        clock.advance(400)
        up(0, zero)
        // A second finger types the waiting 0 before its own key.
        down(0, zero)
        down(1, five)
        up(0, zero)
        up(1, five)
        assertEquals(listOf("text 0", "alternates", "text +", "text 0", "text 5"), out.done)
    }

    @Test
    fun aHeldEnterThatOpensSomethingTypesNoNewLine() {
        val enter = key(KeyKind.ENTER)
        out.holdingEnterOpens = true
        down(0, enter)
        clock.advance(500)
        up(0, enter)
        out.holdingEnterOpens = false
        down(0, enter)
        clock.advance(500)
        up(0, enter)
        assertEquals(listOf("enter held", "enter held", "enter"), out.done)
    }

    @Test
    fun pageKeysActWhenTheyLift() {
        val symbols = key(KeyKind.SYMBOLS)
        down(0, symbols)
        assertTrue(out.done.isEmpty())
        up(0, symbols)
        assertEquals(listOf("page SYMBOLS"), out.done)
    }

    private fun onPage(layout: Layout) {
        presses.geometry = Geometry(layout, 1000f, 400f)
    }

    @Test
    fun spaceAfterASymbolGoesBackToTheLetters() {
        onPage(Layouts.SYMBOLS)
        tap(key(KeyKind.CHAR, "!"))
        tap(space)
        assertEquals(listOf("text !", "text  ", "page LETTERS"), out.done)
    }

    @Test
    fun spaceAfterASymbolOnTheSecondPageGoesBackToTheLetters() {
        onPage(Layouts.MORE_SYMBOLS)
        tap(key(KeyKind.CHAR, "©"))
        tap(space)
        assertEquals(listOf("text ©", "text  ", "page LETTERS"), out.done)
    }

    @Test
    fun spaceRightAfterOpeningTheSymbolsStaysOnThem() {
        onPage(Layouts.SYMBOLS)
        tap(space)
        assertEquals(listOf("text  "), out.done)
    }

    @Test
    fun aSymbolTypedBeforeThePageWasLeftDoesNotCount() {
        onPage(Layouts.SYMBOLS)
        tap(key(KeyKind.CHAR, "!"))
        onPage(Layouts.LETTERS)
        onPage(Layouts.SYMBOLS)
        tap(space)
        assertEquals(listOf("text !", "text  "), out.done)
    }

    @Test
    fun aSymbolWrittenOnLiftAlsoSendsSpaceBackToTheLetters() {
        lifting()
        onPage(Layouts.SYMBOLS)
        tap(key(KeyKind.CHAR, "!"))
        tap(space)
        assertEquals(listOf("text !", "text  ", "page LETTERS"), out.done)
    }

    @Test
    fun aCancelledGestureLeavesItsHeldKeysUnacted() {
        down(0, space)
        presses.cancel()
        up(0, space)
        clock.advance(1000)
        assertTrue(out.done.isEmpty())
        assertTrue(presses.held.isEmpty())
    }

    // "Kiểu iPhone": characters write when their finger lifts.

    private fun lifting() = presses.apply { onLift = true }

    private fun at(id: Int, k: PlacedKey, dx: Float = 0f, dy: Float = 0f) =
        presses.move(id, k.centerX + dx * (k.right - k.left), k.centerY + dy * (k.bottom - k.top))

    @Test
    fun aCharacterWaitsForItsFingerToLift() {
        lifting()
        down(0, a)
        assertTrue(out.done.isEmpty())
        assertTrue(presses.waiting)
        up(0, a)
        assertEquals(listOf("text a"), out.done)
        assertTrue(!presses.waiting)
    }

    @Test
    fun aFingerLandingOnTheKeysWritesTheWaitingCharacterFirst() {
        lifting()
        down(0, a)
        down(1, b)
        assertEquals(listOf("text a"), out.done)
        up(0, a)
        up(1, b)
        assertEquals(listOf("text a", "text b"), out.done)
    }

    @Test
    fun aThumbOnTheBandBelowTheKeysLeavesTheCharacterWaiting() {
        lifting()
        down(0, a)
        presses.landing(onKeys = false)
        assertTrue(out.done.isEmpty())
        up(0, a)
        assertEquals(listOf("text a"), out.done)
    }

    @Test
    fun aFingerLandingWhileBackspaceRepeatsStopsTheRepeat() {
        lifting()
        val back = key(KeyKind.BACKSPACE)
        down(0, back)
        clock.advance(450)
        val deleted = out.done.size
        down(1, a)
        clock.advance(500)
        up(1, a)
        up(0, back)
        assertEquals(List(deleted) { "backspace" } + listOf("alternates", "text @"), out.done)
    }

    @Test
    fun aHeldCharacterWritesTheAlternateSelectedWhenItLifts() {
        lifting()
        val d = key(KeyKind.CHAR, "d")
        down(0, d)
        clock.advance(380)
        up(0, d)
        assertEquals(listOf("alternates", "text \$"), out.done)
    }

    @Test
    fun theHoldTimeSetIsTheOneWaited() {
        lifting()
        val d = key(KeyKind.CHAR, "d")
        for (ms in listOf(200L, 800L)) {
            out.done.clear()
            presses.holdMs = ms
            down(0, d)
            clock.advance(ms - 1)
            assertEquals(emptyList<String>(), out.done)
            clock.advance(1)
            up(0, d)
            assertEquals(listOf("alternates", "text \$"), out.done)
        }
    }

    @Test
    fun aHeldPhoneZeroWritesPlusOnce() {
        lifting()
        presses.geometry = Geometry(Layouts.PHONE, 1000f, 400f)
        val zero = key(KeyKind.CHAR, "0")
        tap(zero)
        down(0, zero)
        clock.advance(400)
        up(0, zero)
        assertEquals(listOf("text 0", "alternates", "text +"), out.done)
    }

    @Test
    fun theAppCanWriteTheWaitingCharacterOnceBeforeItsOwnPath() {
        lifting()
        down(0, a)
        presses.resolve(commit = true)
        up(0, a)
        assertEquals(listOf("text a"), out.done)
    }

    @Test
    fun theAppCanDropTheWaitingCharacter() {
        lifting()
        val d = key(KeyKind.CHAR, "d")
        down(0, d)
        clock.advance(380)
        presses.resolve(commit = false)
        up(0, d)
        assertEquals(listOf("alternates"), out.done)
        assertTrue(!presses.altsShown)
    }

    @Test
    fun aSuggestionPickedKeepsTheCharacterUntilThePickSays() {
        lifting()
        down(0, a)
        // The pick reads the word with the character still unwritten, then settles it.
        assertTrue(presses.waiting && out.done.isEmpty())
        presses.resolve(commit = false)
        up(0, a)
        assertTrue(out.done.isEmpty())
    }

    @Test
    fun theSystemTakingTheGestureBackDropsTheCharacter() {
        lifting()
        down(0, a)
        presses.cancel()
        up(0, a)
        assertTrue(out.done.isEmpty())
    }

    @Test
    fun aPalmTakenBackDropsOnlyItsOwnCharacter() {
        lifting()
        val space = space
        down(0, space)
        down(1, a)
        presses.drop(1)
        up(1, a)
        up(0, space)
        assertEquals(listOf("text  "), out.done)
    }

    @Test
    fun aPalmTakenBackAfterTheNextFingerWroteItIsTooLate() {
        lifting()
        down(0, a)
        down(1, b)
        presses.drop(0)
        up(1, b)
        assertEquals(listOf("text a", "text b"), out.done)
    }

    @Test
    fun aShiftChangedWhileTheCharacterWaitsChangesItsBubbleAndAlternates() {
        lifting()
        val d = key(KeyKind.CHAR, "d")
        down(0, d)
        presses.shift.autoCapitalize(true)
        presses.shiftChanged()
        clock.advance(380)
        assertEquals(listOf("\$", "Đ"), presses.alts)
        presses.select(1)
        up(0, d)
        assertEquals(listOf("d", "D"), out.bubbles)
        assertEquals(listOf("alternates", "text Đ"), out.done)
    }

    @Test
    fun aCharacterTakesTheShiftAtTheTimeItIsWritten() {
        lifting()
        presses.shift.autoCapitalize(true)
        down(0, a)
        up(0, a)
        tap(b)
        assertEquals(listOf("text A", "text b"), out.done)
    }

    @Test
    fun aSmallSlideKeepsTheKey() {
        lifting()
        down(0, a)
        at(0, a, dx = 0.2f)
        up(0, a)
        assertEquals(listOf("text a"), out.done)
    }

    @Test
    fun aDeliberateSlideWritesTheKeyTheFingerLiftsOn() {
        lifting()
        val s = key(KeyKind.CHAR, "s")
        down(0, a)
        at(0, s)
        presses.lift(0, s.centerX, s.centerY)
        assertEquals(listOf("text s"), out.done)
        assertEquals(listOf("a", "s"), out.bubbles)
    }

    @Test
    fun aFingerThatPausedStillSlidesToTheKeyBeside() {
        lifting()
        val s = key(KeyKind.CHAR, "s")
        down(0, s)
        clock.advance(380)
        at(0, s, dx = 1f)
        up(0, key(KeyKind.CHAR, "d"))
        assertEquals(listOf("alternates", "text d"), out.done)
    }

    @Test
    fun aFingerThatPausedStillSlidesToTheRowBelow() {
        lifting()
        val d = key(KeyKind.CHAR, "d")
        down(0, d)
        clock.advance(380)
        val x = key(KeyKind.CHAR, "x")
        presses.move(0, x.centerX, x.centerY)
        up(0, x)
        assertEquals(listOf("alternates", "text x"), out.done)
    }

    @Test
    fun aFingerDriftingJustOffItsKeyKeepsTheAlternate() {
        lifting()
        down(0, a)
        clock.advance(380)
        at(0, a, dx = 0.8f)
        presses.lift(0, a.centerX + 0.8f * (a.right - a.left), a.centerY)
        assertEquals(listOf("alternates", "text @"), out.done)
    }

    @Test
    fun aFingerMovingUpOntoTheAlternateKeepsIt() {
        lifting()
        down(0, a)
        clock.advance(380)
        at(0, a, dy = -1f)
        presses.lift(0, a.centerX, a.centerY - (a.bottom - a.top))
        assertEquals(listOf("alternates", "text @"), out.done)
    }

    @Test
    fun aFingerMovingAlongSeveralAlternatesChoosesAmongThem() {
        lifting()
        val d = key(KeyKind.CHAR, "d")
        down(0, d)
        clock.advance(380)
        presses.select(1)
        at(0, d, dx = 1f)
        presses.lift(0, d.centerX + (d.right - d.left), d.centerY)
        assertEquals(listOf("alternates", "text đ"), out.done)
    }

    @Test
    fun aVowelHeldAfterItsHatOffersTheTones() {
        lifting()
        out.before = 'â'
        down(0, a)
        assertEquals("@àáảãạâă", presses.alts.joinToString(""))
        clock.advance(380)
        assertEquals("@ầấẩẫậ", presses.alts.joinToString(""))
        presses.select(2)
        up(0, a)
        assertEquals(listOf("alternates", "text ấ"), out.done)
    }

    @Test
    fun aVowelThatOffersItselfFirstIsTypedAsItsKey() {
        presses.letters = Layouts.LETTERS_WITH_DIGITS
        presses.geometry = Geometry(Layouts.LETTERS_WITH_DIGITS, 1000f, 400f)
        lifting()
        val e = key(KeyKind.CHAR, "e")
        down(0, e)
        clock.advance(380)
        up(0, e)
        assertEquals(listOf("alternates", "text e"), out.done)
    }

    @Test
    fun aFingerPassingOverTheSpaceBarKeepsTheAlternate() {
        lifting()
        down(0, b)
        clock.advance(380)
        presses.move(0, space.centerX, space.centerY)
        at(0, b)
        up(0, b)
        assertEquals(listOf("alternates", "text ;"), out.done)
    }

    @Test
    fun aWaitingMarkEndsTheWordThoughItsKeyIsALetter() {
        lifting()
        val d = key(KeyKind.CHAR, "d")
        down(0, d)
        assertEquals(false, presses.waitingEndsWord)
        clock.advance(380)
        assertEquals(true, presses.waitingEndsWord)
        presses.select(1)
        assertEquals(false, presses.waitingEndsWord)
    }

    @Test
    fun aSlideOntoTheSpaceBarKeepsTheLastCharacter() {
        lifting()
        val z = key(KeyKind.CHAR, "z")
        down(0, z)
        presses.lift(0, space.centerX, space.centerY)
        assertEquals(listOf("text z"), out.done)
    }

    @Test
    fun aFingerOnTheBorderDoesNotFlicker() {
        lifting()
        val s = key(KeyKind.CHAR, "s")
        down(0, a)
        // Just across the border, and lifted there: inside s, less than the edge slop out of a.
        val x = a.right + 0.05f * (a.right - a.left)
        presses.move(0, x, a.centerY)
        presses.lift(0, x, a.centerY)
        assertEquals(listOf("text a"), out.done)
        assertTrue(s.left == a.right)
    }

    @Test
    fun withoutABubbleTheCharacterDoesNotFollowTheFinger() {
        lifting().follow = false
        val s = key(KeyKind.CHAR, "s")
        down(0, a)
        presses.lift(0, s.centerX, s.centerY)
        assertEquals(listOf("text a"), out.done)
    }

    @Test
    fun onAPadTheLiftModeWritesOnLandingAsChuanDoes() {
        presses.geometry = Geometry(Layouts.PHONE, 1000f, 400f)
        lifting()
        val one = key(KeyKind.CHAR, "1")
        val two = key(KeyKind.CHAR, "2")
        down(0, one)
        assertEquals(listOf("text 1"), out.done)
        // A phone field reformats each digit, moving the caret: the next digit must still go in.
        out.there = false
        down(1, two)
        up(0, one)
        up(1, two)
        assertEquals(listOf("text 1", "text 2"), out.done)
        assertEquals(0, out.waits)
    }

    @Test
    fun onAPadTheCharacterDoesNotFollowTheFinger() {
        presses.geometry = Geometry(Layouts.PHONE, 1000f, 400f)
        lifting()
        val one = key(KeyKind.CHAR, "1")
        val two = key(KeyKind.CHAR, "2")
        down(0, one)
        presses.lift(0, two.centerX, two.centerY)
        assertEquals(listOf("text 1"), out.done)
    }

    @Test
    fun aSlidCharacterCarriesNoNearLetters() {
        lifting()
        presses.chooser = KeyChooser(TouchHabits())
        val s = key(KeyKind.CHAR, "s")
        // At a's edge the chooser lists its neighbours; sliding to s chooses by shape.
        presses.landing()
        presses.press(0, a.right - 1f, a.centerY)
        presses.lift(0, s.centerX, s.centerY)
        assertEquals(listOf("text s"), out.done)
        assertEquals(listOf(""), out.nears)
    }

    @Test
    fun theHabitIsLearnedWhereTheKeyWasChosen() {
        val habits = TouchHabits()
        lifting().learner = TouchLearner(habits)
        val s = key(KeyKind.CHAR, "s")
        down(0, a)
        presses.lift(0, s.centerX, s.centerY)
        tap(space)
        assertTrue(habits.encode().contains("s:"))
        assertTrue(!habits.encode().contains("a:"))
    }

    @Test
    fun aWordFixedAsASlipTeachesNothingHoweverItEnds() {
        for (end in listOf(space, key(KeyKind.CHAR, ","), key(KeyKind.ENTER))) {
            val habits = TouchHabits()
            lifting().learner = TouchLearner(habits)
            out.fixes = true
            tap(a)
            tap(end)
            assertTrue("ended by ${end.key.kind}", habits.isEmpty())
            // The next word is learned again.
            out.fixes = false
            tap(a)
            tap(end)
            assertTrue(!habits.isEmpty())
        }
    }

    @Test
    fun habitsForgottenWhileACharacterWaitsLearnNothingFromIt() {
        val habits = TouchHabits()
        lifting().learner = TouchLearner(habits)
        down(0, a)
        presses.unlearn()
        up(0, a)
        tap(space)
        assertEquals(listOf("text a", "text  "), out.done)
        assertTrue(habits.isEmpty())
    }

    @Test
    fun habitsForgottenWhileACharacterWaitsStayForgottenWhenItSlides() {
        val habits = TouchHabits()
        lifting().learner = TouchLearner(habits)
        val s = key(KeyKind.CHAR, "s")
        down(0, a)
        presses.unlearn()
        at(0, s)
        up(0, s)
        tap(space)
        assertEquals(listOf("text s", "text  "), out.done)
        assertTrue(habits.isEmpty())
    }

    @Test
    fun eachWaitingCharacterTellsTheAppOnce() {
        lifting()
        val s = key(KeyKind.CHAR, "s")
        down(0, a)
        at(0, s)
        up(0, s)
        tap(space)
        assertEquals(1, out.waits)
    }

    @Test
    fun aCharacterWhoseCaretMovedIsDroppedAndTeachesNothing() {
        val habits = TouchHabits()
        lifting().learner = TouchLearner(habits)
        presses.shift.tap(clock.now())
        down(0, a)
        out.there = false
        up(0, a)
        // The Shift it would have used is still there for the next letter.
        assertTrue(presses.shift.active)
        out.there = true
        tap(space)
        assertEquals(listOf("text  "), out.done)
        assertTrue(habits.isEmpty())
    }

    @Test
    fun noHabitIsLearnedWhenTheFingerLiftsOnAnotherKey() {
        val habits = TouchHabits()
        lifting().learner = TouchLearner(habits)
        val s = key(KeyKind.CHAR, "s")
        down(0, a)
        // Into s, not yet past a's slop: a stays, but the finger ended on s.
        presses.lift(0, a.right + 0.05f * (a.right - a.left), a.centerY)
        tap(space)
        assertEquals(listOf("text a", "text  "), out.done)
        assertTrue(habits.isEmpty())
        assertTrue(s.left == a.right)
    }

    @Test
    fun onLiftKeepsTheOrderOfOverlappingFingers() {
        lifting()
        down(0, a)
        down(1, b)
        up(0, a)
        down(0, space)
        up(1, b)
        up(0, space)
        assertEquals(listOf("text a", "text b", "text  "), out.done)
    }

    @Test
    fun aCharacterStillHeldIsDroppedWhenThePageChanges() {
        lifting()
        val d = key(KeyKind.CHAR, "d")
        down(0, d)
        presses.geometry = Geometry(Layouts.SYMBOLS, 1000f, 400f)
        clock.advance(400)
        presses.lift(0, d.centerX, d.centerY)
        assertTrue(out.done.isEmpty())
    }

    @Test
    fun aCharacterHeldWhileItsPageIsLaidOutAgainKeepsWaiting() {
        lifting()
        val d = key(KeyKind.CHAR, "d")
        down(0, d)
        // VNI's pages differ in rows: the keyboard's height follows the page a finger just opened.
        presses.geometry = Geometry(Layouts.LETTERS, 1000f, 300f)
        assertTrue(out.done.isEmpty())
        clock.advance(400)
        val d2 = key(KeyKind.CHAR, "d")
        presses.lift(0, d2.centerX, d2.centerY)
        assertEquals(listOf("alternates", "text \$"), out.done)
    }

    @Test
    fun theBubbleFollowsAHeldCharacterLaidOutAgainSoItsLiftClearsIt() {
        lifting()
        val d = key(KeyKind.CHAR, "d")
        down(0, d)
        presses.geometry = Geometry(Layouts.LETTERS, 1000f, 300f)
        val d2 = key(KeyKind.CHAR, "d")
        presses.lift(0, d2.centerX, d2.centerY)
        assertEquals(listOf("text d"), out.done)
        assertSame(out.liftedKey, out.bubbleKey)
    }

    @Test
    fun twoFingersOnOneKeyLaidOutAgainStillClearTheBubble() {
        lifting()
        val a = key(KeyKind.CHAR, "a")
        down(0, a)
        down(1, a)
        // The same keys in the same places, as when only the padding below them changed.
        presses.geometry = Geometry(Layouts.LETTERS, 1000f, 400f)
        up(1, a)
        up(0, a)
        assertSame(out.bubbleKey, out.freedKey)
    }

    @Test
    fun aKeyEqualToAnotherFingersStillClearsItsOwnBubble() {
        val a = key(KeyKind.CHAR, "a")
        down(0, a)
        // Another page whose key sits where this one did: equal, but not the same key.
        presses.geometry = Geometry(Layouts.LETTERS.copy(), 1000f, 400f)
        val a2 = key(KeyKind.CHAR, "a")
        down(1, a2)
        up(1, a2)
        up(0, a)
        val bubble = out.bubbleKey
        assertTrue(out.freed.any { it === bubble })
    }

    @Test
    fun aStillFingerDoesNotSlideWhenItsKeysAreLaidOutAgain() {
        lifting()
        val s = key(KeyKind.CHAR, "s")
        down(0, s)
        // The keyboard grows upward: the finger has not moved, but it is now a row lower in the view,
        // over z and clear of the border, where the slop would keep s anyway.
        presses.geometry = Geometry(Layouts.LETTERS, 1000f, 440f)
        val y = s.centerY + (s.bottom - s.top)
        presses.origin(0f, -(s.bottom - s.top))
        assertEquals("z", presses.geometry!!.keyAt(s.centerX, y).key.text)
        presses.move(0, s.centerX, y)
        presses.lift(0, s.centerX, y)
        assertEquals(listOf("text s"), out.done)
    }

    @Test
    fun aFingerThatMovedWithinItsKeyDoesNotSlideWhenTheKeysMoveUnderIt() {
        lifting()
        val s = key(KeyKind.CHAR, "s")
        down(0, s)
        // Past the slop, still on s.
        at(0, s, dx = 0.3f)
        val x = s.centerX + 0.3f * (s.right - s.left)
        presses.geometry = Geometry(Layouts.LETTERS, 1000f, 440f)
        // The keyboard grew upward under the finger, which stays where it was on the screen.
        val y = s.centerY + (s.bottom - s.top)
        presses.origin(0f, -(s.bottom - s.top))
        assertTrue(presses.geometry!!.keyAt(x, y).key.text != "s")
        presses.move(0, x, y)
        presses.lift(0, x, y)
        assertEquals(listOf("text s"), out.done)
    }

    @Test
    fun aCharacterHeldWhileItsPageIsLaidOutAgainStillSlides() {
        lifting()
        down(0, a)
        presses.geometry = Geometry(Layouts.LETTERS, 1000f, 300f)
        val s = key(KeyKind.CHAR, "s")
        // A fast slide: the first place reported after the keys were laid out again is already s.
        at(0, s)
        assertTrue(presses.held.single() === s)
        presses.lift(0, s.centerX, s.centerY)
        assertEquals(listOf("text s"), out.done)
    }

    @Test
    fun anAlternateAtAWordsStartTeachesNothingOfThatWord() {
        val habits = TouchHabits()
        lifting().learner = TouchLearner(habits)
        val d = key(KeyKind.CHAR, "d")
        down(0, d)
        clock.advance(400)
        presses.select(1)
        up(0, d)
        tap(a)
        tap(space)
        assertEquals(listOf("alternates", "text đ", "text a", "text  "), out.done)
        assertTrue(habits.isEmpty())
    }

    @Test
    fun aHeldMarkEndsItsWordWhichIsLearned() {
        val habits = TouchHabits()
        lifting().learner = TouchLearner(habits)
        tap(a)
        val m = key(KeyKind.CHAR, "m")
        down(0, m)
        clock.advance(380)
        up(0, m)
        assertEquals(listOf("text a", "alternates", "text ?"), out.done)
        assertTrue(habits.encode().contains("a:"))
        assertTrue(!habits.encode().contains("m:"))
    }

    @Test
    fun aSlidKeyIsTheOneHeldAndLifted() {
        lifting()
        val s = key(KeyKind.CHAR, "s")
        down(0, a)
        at(0, s)
        assertTrue(presses.held.single() === s)
        presses.lift(0, s.centerX, s.centerY)
        assertEquals(listOf("s"), out.lifts)
    }

    @Test
    fun turningTheModeOnDropsAPadKeyStillHeld() {
        presses.geometry = Geometry(Layouts.PHONE, 1000f, 400f)
        val zero = key(KeyKind.CHAR, "0")
        down(0, zero)
        presses.onLift = true
        clock.advance(400)
        up(0, zero)
        assertTrue(out.done.isEmpty())
    }

    @Test
    fun theAlternatesAreClosedBeforeTheirCharacterIsWritten() {
        val d = key(KeyKind.CHAR, "d")
        var openWhileWriting: Boolean? = null
        lateinit var p: Presses
        // What the app may do while the character is written (lift a finger, say) finds no alternates open.
        val writing = object : Presses.Output by out {
            override fun text(text: String, near: Touch) {
                openWhileWriting = p.altsShown || p.altPointer >= 0
                out.text(text, near)
            }
        }
        p = Presses(Shift(), clock, writing, 20f).apply {
            letters = Layouts.LETTERS
            geometry = presses.geometry
            onLift = true
        }
        p.landing()
        p.press(0, d.centerX, d.centerY)
        clock.advance(380)
        p.resolve(commit = true)
        assertEquals(listOf("alternates", "text \$"), out.done)
        assertEquals(false, openWhileWriting)
    }

    @Test
    fun aShiftChangedOverOpenAlternatesLeavesTheBubbleAlone() {
        lifting()
        val d = key(KeyKind.CHAR, "d")
        down(0, d)
        clock.advance(380)
        presses.shift.autoCapitalize(true)
        presses.shiftChanged()
        assertEquals(listOf("d"), out.bubbles)
        assertEquals(listOf("\$", "Đ"), presses.alts)
    }

    private fun swiping() = lifting().apply { swipes = true }

    /** Finger [id] goes from [from] to [to] in [ms], sampled eight times. */
    private fun drag(id: Int, from: PlacedKey, to: PlacedKey, ms: Long) {
        for (i in 1..8) {
            clock.advance(ms / 8)
            presses.move(id, from.centerX + (to.centerX - from.centerX) * i / 8, from.centerY + (to.centerY - from.centerY) * i / 8)
        }
    }

    private fun letter(c: String) = key(KeyKind.CHAR, c)

    @Test
    fun aFingerDrawnOverTheLettersIsOneSwipeAndWritesNoLetter() {
        swiping()
        down(0, letter("t"))
        drag(0, letter("t"), letter("o"), 160)
        assertEquals(emptyList<String>(), out.done)
        // The key it landed on is let go, so its bubble fades.
        assertEquals(listOf("t"), out.lifts)
        assertTrue(presses.held.isEmpty())
        drag(0, letter("o"), letter("i"), 80)
        up(0, letter("i"))
        assertEquals(listOf("swipe"), out.done)
        val s = out.swipes.single()
        assertEquals(letter("t").centerX, s.points.first().x, 0f)
        assertEquals(letter("i").centerX, s.points.last().x, 0.01f)
        assertEquals(240L, s.points.last().ms - s.points.first().ms)
        assertEquals(null, presses.swipe)
    }

    @Test
    fun aFingerDrawnOverSplitKeysIsNoSwipe() {
        swiping()
        presses.geometry = Geometry(Layouts.LETTERS, 1000f, 400f, half = 350f)
        down(0, letter("t"))
        drag(0, letter("t"), letter("q"), 160)
        up(0, letter("q"))
        assertEquals(listOf("text q"), out.done)
        assertTrue(out.swipes.isEmpty())
    }

    @Test
    fun aKeySoundsOnceAsItGoesDown() {
        lifting()
        tap(letter("t"))
        tap(key(KeyKind.SPACE))
        assertEquals(listOf("t", "SPACE"), out.heard)
    }

    @Test
    fun aSwipeSoundsOnlyAsItLands() {
        swiping()
        down(0, letter("t"))
        drag(0, letter("t"), letter("o"), 160)
        up(0, letter("o"))
        assertEquals(listOf("t"), out.heard)
    }

    @Test
    fun withoutSwipesTheSameFingerSlidesToTheLastLetter() {
        lifting()
        down(0, letter("t"))
        drag(0, letter("t"), letter("i"), 240)
        up(0, letter("i"))
        assertEquals(listOf("text i"), out.done)
    }

    @Test
    fun aShortSlideAlongTheRowStillTakesTheNextLetter() {
        swiping()
        val t = letter("t")
        down(0, t)
        clock.advance(80)
        // Seven tenths of a key: past the border, short of a swipe.
        val x = t.centerX + 0.7f * (t.right - t.left)
        presses.move(0, x, t.centerY)
        presses.lift(0, x, t.centerY)
        assertEquals(listOf("text y"), out.done)
    }

    @Test
    fun aShortSlideToAnotherRowKeepsTheLetter() {
        swiping()
        val t = letter("t")
        down(0, t)
        clock.advance(80)
        val y = t.centerY + 0.7f * (t.bottom - t.top)
        presses.move(0, t.centerX, y)
        presses.lift(0, t.centerX, y)
        assertEquals(listOf("text t"), out.done)
    }

    @Test
    fun aSlowFingerDoesNotSwipe() {
        presses.swipes = false
        val slow = Presses(Shift(), clock, out, 20f, dp = 10f).apply {
            letters = Layouts.LETTERS
            geometry = Geometry(Layouts.LETTERS, 1000f, 400f)
            onLift = true
            swipes = true
        }
        val t = letter("t")
        slow.landing()
        slow.press(0, t.centerX, t.centerY)
        // A key and a half in 300 ms: under 0.1 dp a millisecond with keys ten times as dense.
        for (i in 1..6) {
            clock.advance(50)
            slow.move(0, t.centerX + i * 25f, t.centerY)
        }
        slow.lift(0, t.centerX + 150f, t.centerY)
        assertTrue(out.swipes.isEmpty())
    }

    @Test
    fun rightAfterATappedLetterASwipeMustGoFurther() {
        swiping()
        tap(letter("t"))
        clock.advance(50)
        down(0, letter("a"))
        drag(0, letter("a"), letter("d"), 120)
        up(0, letter("d"))
        assertTrue(out.swipes.isEmpty())
        clock.advance(400)
        down(0, letter("a"))
        drag(0, letter("a"), letter("d"), 120)
        up(0, letter("d"))
        assertEquals(1, out.swipes.size)
    }

    @Test
    fun aMovingFingerOpensNoAlternatesAndARestingOneDoes() {
        swiping()
        val o = letter("o")
        down(0, o)
        // Creeping a fifth of a key every 100 ms, never far or fast enough to swipe.
        for (i in 1..4) {
            clock.advance(100)
            presses.move(0, o.centerX - i * 0.2f * (o.right - o.left) / 2, o.centerY + (if (i % 2 == 0) 0.2f else 0f) * (o.bottom - o.top))
        }
        assertTrue("alternates" !in out.done)
        clock.advance(400)
        assertEquals(listOf("alternates"), out.done)
        // From there the finger chooses among them.
        presses.move(0, o.centerX - 300f, o.centerY)
        assertEquals(null, presses.swipe)
    }

    @Test
    fun aTypedWordTheSwipeEndedWithAFixTeachesNothing() {
        for (fixed in listOf(true, false)) {
            val habits = TouchHabits()
            swiping()
            presses.learner = TouchLearner(habits)
            out.fixes = fixed
            tap(letter("a"))
            clock.advance(1000)
            down(0, letter("t"))
            drag(0, letter("t"), letter("i"), 240)
            up(0, letter("i"))
            assertEquals("swipe", out.done.last())
            assertEquals(fixed, habits.isEmpty())
        }
    }

    @Test
    fun aSecondFingerEndsTheSwipeAndThenActs() {
        swiping()
        down(0, letter("t"))
        drag(0, letter("t"), letter("o"), 160)
        down(1, letter("s"))
        assertEquals(listOf("swipe"), out.done)
        // The first finger, still down, does nothing more.
        presses.move(0, letter("i").centerX, letter("i").centerY)
        up(0, letter("i"))
        up(1, letter("s"))
        assertEquals(listOf("swipe", "text s"), out.done)
    }

    @Test
    fun aSecondFingerBeforeItIsASwipeWritesBothLetters() {
        swiping()
        down(0, letter("t"))
        clock.advance(40)
        down(1, letter("o"))
        drag(0, letter("t"), letter("p"), 160)
        up(0, letter("p"))
        up(1, letter("o"))
        assertEquals(listOf("text t", "text o"), out.done)
    }

    @Test
    fun onlyLettersOfTheLettersPageStartASwipe() {
        swiping().geometry = Geometry(Layouts.SYMBOLS, 1000f, 400f)
        val from = key(KeyKind.CHAR, "1")
        val to = key(KeyKind.CHAR, "7")
        down(0, from)
        drag(0, from, to, 160)
        up(0, to)
        assertTrue(out.swipes.isEmpty())
    }

    @Test
    fun aSwipeTakenBackOrOverNewKeysWritesNothing() {
        swiping()
        down(0, letter("t"))
        drag(0, letter("t"), letter("o"), 160)
        presses.cancel()
        down(0, letter("t"))
        drag(0, letter("t"), letter("o"), 160)
        presses.drop(0)
        down(0, letter("t"))
        drag(0, letter("t"), letter("o"), 160)
        presses.geometry = Geometry(Layouts.LETTERS, 900f, 400f)
        up(0, letter("o"))
        assertEquals(emptyList<String>(), out.done)
    }

    @Test
    fun aSwipeKeepsTheShiftItBeganWithAndUsesItUp() {
        swiping()
        presses.shift.autoCapitalize(true)
        down(0, letter("t"))
        drag(0, letter("t"), letter("o"), 160)
        up(0, letter("o"))
        assertEquals(Shift.Mode.ONCE, out.swipes.single().shift)
        assertEquals(Shift.Mode.OFF, presses.shift.mode)
    }

    @Test
    fun settlingASwipeFromOutsideWritesOrDropsIt() {
        swiping()
        for (commit in listOf(true, false)) {
            down(0, letter("t"))
            drag(0, letter("t"), letter("o"), 160)
            assertTrue(presses.waiting)
            presses.resolve(commit)
            up(0, letter("o"))
        }
        assertEquals(listOf("swipe"), out.done)
    }

    @Test
    fun keysWiderThanTallTakeASwipeBetweenRowsToo() {
        // Sideways: keys about one and a half times as wide as a row is high.
        swiping().geometry = Geometry(Layouts.LETTERS, 1520f, 400f)
        down(0, letter("d"))
        drag(0, letter("d"), letter("e"), 160)
        up(0, letter("e"))
        assertEquals(listOf("swipe"), out.done)
    }

    @Test
    fun withoutSymbolsAHeldLetterStaysAsTyped() {
        presses.holdSymbols = false
        val q = key(KeyKind.CHAR, "q")
        down(0, q)
        clock.advance(1000)
        up(0, q)
        assertEquals(listOf("text q"), out.done)
    }

    private fun tablet(page: Layout) {
        presses.geometry = Geometry(Layouts.onTablet(page), 1280f, 344f)
    }

    @Test
    fun aTabletsLettersTeachHabitsAndItsExtraKeysAct() {
        val habits = TouchHabits()
        presses.letters = Layouts.LETTERS
        presses.learner = TouchLearner(habits)
        tablet(Layouts.LETTERS)
        tap(key(KeyKind.CHAR, "a"))
        tap(key(KeyKind.TAB))
        assertTrue(habits.encode().contains("a:"))
        tap(key(KeyKind.EMOJI))
        tap(key(KeyKind.CAPS_LOCK))
        tap(key(KeyKind.CHAR, "b"))
        tap(key(KeyKind.CHAR, "c"))
        assertEquals(listOf("text a", "tab", "emoji", "text B", "text C"), out.done)
    }

    @Test
    fun aSpaceAfterASymbolGoesBackToTheLettersOnATablet() {
        tablet(Layouts.SYMBOLS)
        tap(key(KeyKind.CHAR, "%"))
        tap(key(KeyKind.SPACE))
        assertEquals(listOf("text %", "text  ", "page LETTERS"), out.done)
    }

    /** a at x=150, l at x=850 or so: two thumbs' width apart on this board. */
    private fun pair(first: PlacedKey, second: PlacedKey, after: Long = 40): Boolean {
        presses.onLift = true
        presses.pinches = true
        down(0, first)
        clock.advance(after)
        if (presses.pair(1, second.centerX, second.centerY)) return true
        down(1, second)
        return false
    }

    /** Both fingers go [each] px outward along the row, in [steps], [ms] apart. */
    private fun apart(first: PlacedKey, second: PlacedKey, each: Float, steps: Int = 8, ms: Long = 40) {
        for (i in 1..steps) {
            clock.advance(ms)
            presses.move(0, first.centerX - each * i / steps, first.centerY)
            presses.move(1, second.centerX + each * i / steps, second.centerY)
        }
    }

    private val s get() = key(KeyKind.CHAR, "s")
    private val l get() = key(KeyKind.CHAR, "l")

    @Test
    fun twoKeysLandingTogetherTypeInTheirOrderWhicheverLiftsFirst() {
        for (firstUp in 0..1) {
            out.done.clear()
            assertTrue(pair(a, b))
            clock.advance(30)
            up(firstUp, if (firstUp == 0) a else b)
            up(1 - firstUp, if (firstUp == 0) b else a)
            assertEquals(listOf("text a", "text b"), out.done)
        }
    }

    @Test
    fun theSecondLetterBeginsToWaitOnlyOnceTheFirstIsWritten() {
        pair(a, b)
        assertEquals(1, out.waits)
        up(0, a)
        assertEquals(listOf("text a"), out.done)
        assertEquals(2, out.waits)
    }

    @Test
    fun aKeyKeptBackSoundsOnceAsItLands() {
        out.heard.clear()
        pair(a, b)
        assertEquals(listOf("a", "b"), out.heard)
        up(0, a)
        up(1, b)
        assertEquals(listOf("a", "b"), out.heard)
    }

    @Test
    fun fingersThatRestAreTyping() {
        pair(a, b)
        clock.advance(Pinch.REST_MS - 1)
        assertEquals(emptyList<String>(), out.done)
        clock.advance(1)
        assertEquals(listOf("text a"), out.done)
        up(1, b)
        assertEquals(listOf("text a", "text b"), out.done)
    }

    @Test
    fun aThirdFingerWritesBothInOrder() {
        pair(a, b)
        down(2, l)
        assertEquals(listOf("text a", "text b"), out.done)
        up(2, l)
        assertEquals(listOf("text a", "text b", "text l"), out.done)
    }

    @Test
    fun landingLaterIsPlainTyping() {
        assertEquals(false, pair(a, b, after = Pinch.TOGETHER_MS + 1))
        assertEquals(listOf("text a"), out.done)
    }

    @Test
    fun aSlowPinchWritesNothingWhicheverWayItGoes() {
        presses.onLift = true
        presses.swipes = true
        for (each in listOf(60f, -60f)) {
            pair(s, l)
            apart(s, l, each)
            presses.lift(0, s.centerX - each, s.centerY)
            presses.lift(1, l.centerX + each, l.centerY)
            clock.advance(2000)
            assertEquals(emptyList<String>(), out.done)
            assertTrue(presses.held.isEmpty())
            assertEquals(false, presses.waiting)
        }
    }

    @Test
    fun aPairMayBeginOnSpaceOrShiftAndStillTypes() {
        presses.onLift = true
        presses.pinches = true
        for ((k, text) in listOf(space to listOf("text  ", "text a"), key(KeyKind.SHIFT) to listOf("text A"))) {
            out.done.clear()
            down(0, k)
            clock.advance(40)
            assertTrue(presses.pair(1, a.centerX, a.centerY))
            up(0, k)
            up(1, a)
            assertEquals(text, out.done)
        }
    }

    @Test
    fun aPairAtRestIsTypingFromThenOn() {
        pair(s, l)
        assertTrue(presses.pairing)
        clock.advance(400)
        assertEquals(false, presses.pairing)
    }

    @Test
    fun aPinchGivenUpHalfWayWritesNothingAndASmallDriftTypes() {
        pair(s, l)
        apart(s, l, 25f)
        presses.lift(0, s.centerX - 25f, s.centerY)
        presses.lift(1, l.centerX + 25f, l.centerY)
        assertEquals(emptyList<String>(), out.done)
        pair(s, l)
        apart(s, l, 3f, steps = 1)
        up(0, s)
        up(1, l)
        assertEquals(listOf("text s", "text l"), out.done)
    }

    @Test
    fun fingersGoingTheSameWayAreNoPinch() {
        pair(s, l)
        for (i in 1..2) {
            clock.advance(20)
            presses.move(0, s.centerX + 40f * i, s.centerY)
            presses.move(1, l.centerX + 40f * i, l.centerY)
        }
        clock.advance(Pinch.REST_MS)
        assertEquals("text s", out.done.first())
    }

    @Test
    fun theAppSettlesAPairAsItDoesALetter() {
        pair(a, b)
        assertTrue(presses.waiting)
        presses.resolve(commit = true)
        assertEquals(listOf("text a", "text b"), out.done)
        presses.cancel()
        out.done.clear()
        pair(a, b)
        presses.resolve(commit = false)
        up(0, a)
        up(1, b)
        clock.advance(2000)
        assertEquals(emptyList<String>(), out.done)
    }

    @Test
    fun aPalmTakenBackLeavesTheOtherFingerTyping() {
        for (palm in 0..1) {
            out.done.clear()
            pair(a, b)
            presses.drop(palm)
            up(1 - palm, if (palm == 0) b else a)
            assertEquals(listOf(if (palm == 0) "text b" else "text a"), out.done)
        }
    }

    @Test
    fun aPairWaitsOnlyWhereItMayPinch() {
        presses.onLift = true
        down(0, a)
        assertEquals("switched off", false, presses.pair(1, b.centerX, b.centerY))
        presses.cancel()
        presses.pinches = true
        down(0, key(KeyKind.BACKSPACE))
        assertEquals("after Backspace", false, presses.pair(1, b.centerX, b.centerY))
        presses.cancel()
        presses.geometry = Geometry(Layouts.PHONE, 1000f, 400f)
        val one = key(KeyKind.CHAR, "1")
        down(0, one)
        assertEquals("on a pad", false, presses.pair(1, one.centerX, one.centerY))
    }

    @Test
    fun aCaretMovedMeanwhileTakesNeitherLetter() {
        pair(a, b)
        out.there = false
        up(0, a)
        out.there = true
        up(1, b)
        assertEquals(emptyList<String>(), out.done)
    }

    @Test
    fun theLiftMayBeTheFirstPlaceFarEnough() {
        pair(s, l)
        // Quick enough that the pair has not been taken for typing by its rest.
        apart(s, l, 4f, steps = 2, ms = 20)
        presses.lift(1, l.centerX + 80f, l.centerY)
        assertEquals(emptyList<String>(), out.done)
    }

    @Test
    fun aFingerOffTheKeysDoesNotEndThePair() {
        pair(s, l)
        presses.lift(5, 0f, 0f)
        presses.drop(6)
        assertEquals(emptyList<String>(), out.done)
        apart(s, l, 60f)
        presses.lift(1, l.centerX + 60f, l.centerY)
        assertEquals(emptyList<String>(), out.done)
    }

    @Test
    fun aHoldKeptBackCountsFromItsLanding() {
        pair(a, space)
        clock.advance(349)
        assertEquals(listOf("text a"), out.done)
        clock.advance(1)
        assertEquals(listOf("text a", "trackpad"), out.done)
        presses.cancel()
        pair(a, b)
        clock.advance(presses.holdMs - 1)
        assertEquals(false, presses.altsShown)
        clock.advance(1)
        assertTrue(presses.altsShown)
    }

    @Test
    fun aThumbRestingBelowTheKeysDoesNotEndThePair() {
        pair(s, l)
        presses.landing(onKeys = false)
        apart(s, l, 60f)
        presses.lift(1, l.centerX + 60f, l.centerY)
        assertEquals(emptyList<String>(), out.done)
    }

    private val ctrl get() = key(KeyKind.CTRL)

    private fun bian() {
        presses.letters = Layouts.BIAN
        presses.geometry = Geometry(Layouts.BIAN, 1000f, 400f)
    }

    /** What the view does with a finger over open alternates. */
    private fun slideTo(x: Float, y: Float) {
        presses.move(0, x, y)
        if (!presses.altsShown) return
        val grid = AltGrid(ctrl.centerX, presses.alts.size, 1000f, 1f, oneRow = presses.onCtrl)
        presses.select(grid.indexAt(x - presses.altX!!, y - presses.altY!!, presses.altX!!))
    }

    @Test
    fun ctrlActsWhenItLiftsOrTheNextKeyLands() {
        bian()
        tap(ctrl)
        assertEquals(listOf("ctrl"), out.done)
        down(0, ctrl)
        assertEquals(listOf("ctrl"), out.done)
        down(1, a)
        up(0, ctrl)
        assertEquals(listOf("ctrl", "ctrl", "text a"), out.done)
    }

    @Test
    fun ctrlHeldStillWritesACommaAndFurtherRightTheOthers() {
        for (lifting in listOf(false, true)) for ((right, mark) in listOf(0f to ",", 32f to ".", 64f to "?", 96f to "!")) {
            out.done.clear()
            presses.onLift = lifting
            bian()
            down(0, ctrl)
            clock.advance(presses.holdMs)
            slideTo(ctrl.centerX + right, ctrl.centerY)
            assertEquals(listOf("alternates"), out.done)
            presses.lift(0, ctrl.centerX + right, ctrl.centerY)
            assertEquals(listOf("alternates", "text $mark"), out.done)
            assertTrue(!presses.altsShown)
        }
    }

    @Test
    fun slidingOffCtrlWritesAMarkWithoutWaiting() {
        bian()
        for ((dx, dy, does) in listOf(
            Triple(0f, -20f, "text ,"), Triple(20f, 0f, "text ."), Triple(18f, -30f, "text ."), Triple(8f, 5f, "ctrl"), Triple(-20f, 0f, "ctrl"),
        )) {
            out.done.clear()
            down(0, ctrl)
            slideTo(ctrl.centerX + dx, ctrl.centerY + dy)
            presses.lift(0, ctrl.centerX + dx, ctrl.centerY + dy)
            assertEquals(does, out.done.last())
            clock.advance(1000)
            assertEquals(listOf(does), out.done - "alternates")
        }
    }

    @Test
    fun theNextKeyWritesTheMarkChosenBeforeIt() {
        bian()
        down(0, ctrl)
        slideTo(ctrl.centerX + 20f, ctrl.centerY)
        down(1, a)
        up(0, ctrl)
        assertEquals(listOf("alternates", "text .", "text a"), out.done)
    }

    @Test
    fun aGestureTakenBackLeavesCtrlAlone() {
        bian()
        down(0, ctrl)
        presses.cancel()
        clock.advance(1000)
        assertEquals(emptyList<String>(), out.done)
    }

    @Test
    fun ctrlHeldIntoAnotherFieldWritesNothingThere() {
        bian()
        for (hold in listOf(10L, 1000L)) {
            out.done.clear()
            down(0, ctrl)
            clock.advance(hold)
            presses.fieldChanged()
            clock.advance(1000)
            up(0, ctrl)
            assertEquals(emptyList<String>(), out.done - "alternates")
            down(0, ctrl)
            presses.fieldChanged(same = true)
            up(0, ctrl)
            assertEquals("ctrl", out.done.last())
        }
    }
}
