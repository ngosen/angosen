package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A field whose caret is always at the end of [text], before [after]. */
private class EndField(var text: String = "") : Field {
    /** Text after the caret, which edits leave alone. */
    var after = ""

    override fun textAfterCursor(length: Int): CharSequence = after.take(length)
    override fun beforeCaret(length: Int) = BeforeCaret(text.length, text.takeLast(length))
    override fun textBeforeCursor(length: Int): CharSequence = text.takeLast(length)
    override fun replace(delete: Int, text: String) {
        this.text = this.text.dropLast(delete) + text
    }

    override fun sendBackspace() {
        text = text.dropLast(1)
    }
}

/**
 * The engine's side of a swipe, as the core does it: a swiped word is open like a typed one, a
 * tapped `s` tones it, Space commits it, and only the first Backspace after it drops it whole.
 */
private class SwipeEngine(var swipes: List<String>) : WordEngine {
    private var word = ""
    private var commit = ""
    private var swiped = false
    val picked = mutableListOf<String>()

    /** What came before each swipe was decoded, to check the Space came first. */
    val decodedAfter = mutableListOf<String>()
    var field: EndField? = null

    override fun newField() {
        word = ""
        swiped = false
    }

    override fun key(codePoint: Int): Boolean {
        val c = String(Character.toChars(codePoint))
        swiped = false
        when {
            c == " " || c in ".,?!" -> {
                commit = word + c
                word = ""
            }
            c == "s" && word == "tôi" -> word = "tối"
            Character.isLetter(codePoint) -> word += c
            else -> return false
        }
        return true
    }

    override fun backspace(): Boolean {
        swiped = false
        if (word.isEmpty()) return false
        word = word.dropLast(1)
        return true
    }

    override fun enter() = false
    override fun preedit() = word
    override fun takeCommit() = commit.also { commit = "" }
    override fun takeDroppedWord() = ""
    override fun commitWord() {
        commit = word
        word = ""
    }

    override fun reset() {
        word = ""
        swiped = false
    }

    override fun rebuild(before: String): String {
        word = before.takeLastWhile { it.isLetter() }
        return word
    }

    override fun reopen(word: String) {
        this.word = word
    }

    override fun swipeWords(keys: FloatArray, path: FloatArray, learned: Boolean): List<String> {
        decodedAfter += field?.text.orEmpty()
        return swipes
    }

    /** Words the engine will not hold as written. */
    val refused = mutableSetOf<String>()

    override fun putSwiped(word: String, chosen: Boolean): Boolean {
        if (this.word.isNotEmpty() || commit.isNotEmpty() || word in refused) return false
        this.word = word
        swiped = true
        if (chosen) picked += word
        return true
    }

    override fun takeBackSwipe(): String? {
        if (!swiped) return null
        swiped = false
        return word.also { word = "" }
    }
}

class ComposerSwipeTest {
    private val page = Geometry(Layouts.LETTERS, 1000f, 400f)

    private fun swipe(shift: Shift.Mode = Shift.Mode.OFF) = Swipe(page, shift, SwipePoint(0f, 0f, 0))

    private fun setup(vararg swipes: String): Triple<Composer, EndField, SwipeEngine> {
        val f = EndField()
        val e = SwipeEngine(swipes.toList()).also { it.field = f }
        val c = Composer(e, f)
        c.suggesting = true
        c.start(0, true)
        return Triple(c, f, e)
    }

    @Test
    fun aSwipeWritesItsBestWordOpenAndOffersTheOthers() {
        val (c, f, _) = setup("tôi", "tối", "tơi")
        assertTrue(c.swipe(swipe()))
        assertEquals("tôi", f.text)
        assertEquals(listOf("tối", "tơi"), c.suggestions)
    }

    @Test
    fun aSearchIsSwipedInAnAddressBar() {
        val (c, f, e) = setup("tôi")
        c.address = true
        assertTrue(c.swipe(swipe()))
        c.text("s")
        e.swipes = listOf("ăn")
        assertTrue(c.swipe(swipe()))
        assertEquals("tối ăn", f.text)
        c.backspace()
        assertEquals("tối ", f.text)
    }

    @Test
    fun aSwipeLeavesAnAddressAlone() {
        val (c, f, _) = setup("tôi")
        c.address = true
        f.text = "ngosen.org/"
        c.start(f.text.length, true)
        assertFalse(c.swipe(swipe()))
        assertEquals("ngosen.org/", f.text)
        c.text(" ")
        assertTrue(c.swipe(swipe()))
        assertEquals("ngosen.org/ tôi", f.text)
    }

    @Test
    fun aSwipeInsideAnAddressLeavesItAlone() {
        val (c, f, _) = setup("tôi")
        c.address = true
        f.text = "ngo"
        f.after = "sen.org"
        c.start(f.text.length, true)
        assertFalse(c.swipe(swipe()))
        assertEquals("ngo", f.text)
    }

    @Test
    fun aSwipeSeesACaretMovedIntoAnAddressBeforeItIsReported() {
        val (c, f, _) = setup("tôi")
        c.address = true
        f.text = "ngosen.org"
        c.start(f.text.length, true)
        c.text(" ")
        f.text = "ngosen.o"
        f.after = "rg "
        assertFalse(c.swipe(swipe()))
        assertEquals("ngosen.o", f.text)
    }

    @Test
    fun anAddressMarkAfterASwipeLeavesTheWord() {
        val (c, f, e) = setup("tôi")
        c.address = true
        c.text("a")
        c.text(" ")
        c.swipe(swipe())
        c.text(".")
        c.text("v")
        assertEquals("a tôi.v", f.text)
        assertEquals("", e.preedit())
        assertFalse(c.swipe(swipe()))
    }

    @Test
    fun aToneKeyTappedAfterASwipeChangesTheWord() {
        val (c, f, _) = setup("tôi")
        c.swipe(swipe())
        c.text("s")
        assertEquals("tối", f.text)
        c.text(" ")
        assertEquals("tối ", f.text)
    }

    @Test
    fun theNextSwipeAddsTheSpaceBeforeItIsWeighed() {
        val (c, f, e) = setup("tôi")
        c.swipe(swipe())
        e.swipes = listOf("ăn")
        c.swipe(swipe())
        assertEquals("tôi ăn", f.text)
        assertEquals(listOf("", "tôi "), e.decodedAfter)
    }

    @Test
    fun aSwipeAfterAMarkGetsASpaceAndAfterASpaceNone() {
        val (c, f, _) = setup("ăn")
        f.text = "tôi."
        c.start(f.text.length, true)
        c.swipe(swipe())
        assertEquals("tôi. ăn", f.text)
        c.text(" ")
        c.swipe(swipe())
        assertEquals("tôi. ăn ăn", f.text)
    }

    @Test
    fun theFirstBackspaceAfterASwipeTakesTheWholeWord() {
        val (c, f, _) = setup("tôi")
        f.text = "ừ "
        c.start(f.text.length, true)
        c.swipe(swipe())
        c.backspace()
        assertEquals("ừ ", f.text)
        // The next one is an ordinary Backspace.
        c.backspace()
        assertEquals("ừ", f.text)
    }

    @Test
    fun aBackspaceAfterATappedLetterTakesOneLetter() {
        val (c, f, _) = setup("tôi")
        c.swipe(swipe())
        c.text("s")
        c.backspace()
        assertEquals("tố", f.text)
    }

    @Test
    fun anotherWordFromTheStripReplacesTheSwipeAndCountsAsAPick() {
        val (c, f, e) = setup("tôi", "tối")
        c.swipe(swipe())
        assertTrue(c.pick("tối"))
        assertEquals("tối", f.text)
        assertEquals(listOf("tối"), e.picked)
        // The word swiped first is offered back.
        assertEquals(listOf("tôi"), c.suggestions)
        assertTrue(c.pick("tôi"))
        assertEquals("tôi", f.text)
    }

    @Test
    fun aWordTheEngineRefusesLeavesTheSwipedWordInPlace() {
        val (c, f, e) = setup("xoá", "xóa")
        e.refused += "xóa"
        c.swipe(swipe())
        assertFalse(c.pick("xóa"))
        assertEquals("xoá", f.text)
        // Still open: a tone key changes it, Backspace drops it.
        assertTrue(c.suggestions.none { it == "xóa" })
        c.backspace()
        assertEquals("", f.text)
    }

    @Test
    fun twoSpacesAfterASwipeMakeAPeriod() {
        val (c, f, _) = setup("tôi")
        c.doubleSpacePeriod = true
        c.swipe(swipe())
        c.text(" ")
        c.text(" ")
        assertEquals("tôi. ", f.text)
    }

    @Test
    fun aSwipeAfterAFullStopStartsTheSentenceWithACapital() {
        val (c, f, _) = setup("ăn")
        f.text = "tôi."
        c.start(f.text.length, true)
        c.capitalHere = { f.text.endsWith(". ") }
        c.swipe(swipe())
        assertEquals("tôi. Ăn", f.text)
    }

    @Test
    fun shiftAtTheStartCapitalisesTheSwipedWord() {
        val (c, f, _) = setup("tôi")
        c.swipe(swipe(Shift.Mode.ONCE))
        assertEquals("Tôi", f.text)
    }

    @Test
    fun aSwipeMeaningNothingWritesNothing() {
        val (c, f, _) = setup()
        assertFalse(c.swipe(swipe()))
        assertEquals("", f.text)
    }

    @Test
    fun noSwipeInEnglish() {
        val (c, f, _) = setup("tôi")
        c.switchTo(false)
        assertFalse(c.swipe(swipe()))
        assertEquals("", f.text)
    }

    @Test
    fun aSwipeOffersTheOthersWithSuggestedWordsOff() {
        val (c, _, _) = setup("tôi", "tối", "tơi")
        c.offersWords = false
        assertTrue(c.swipe(swipe()))
        assertEquals(listOf("tối", "tơi"), c.suggestions)
    }
}
