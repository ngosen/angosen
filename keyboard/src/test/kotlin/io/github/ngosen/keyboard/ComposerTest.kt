package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A text field that records edits. [text] is what stands before the caret, so the caret is at
 * its end; a test moves the caret by changing it.
 */
private class FakeField(var text: String = "") : Field {
    var reads = 0
    val events = mutableListOf<String>()

    /** False for an editor that cannot say where its caret is. */
    var tellsCaret = true

    /** Text is selected after the caret: the editor says so, with no text. */
    var selected = false

    /** The most units the editor answers with, as Android allows it to answer short. */
    var answers = Int.MAX_VALUE

    /** A web editor in Firefox: a space at the end of the text reads as a no-break space. */
    var noBreakAtEnd = false

    private val shown: String
        get() = if (noBreakAtEnd && text.endsWith(" ")) text.dropLast(1) + "\u00A0" else text

    override fun beforeCaret(length: Int): BeforeCaret? = when {
        !tellsCaret -> null
        selected -> BeforeCaret(text.length, "", selected = true)
        else -> BeforeCaret(text.length, shown.takeLast(minOf(length, answers)))
    }

    /** An editor that answers a short read with no text. */
    var withholds = false

    override fun textBeforeCursor(length: Int): CharSequence {
        reads++
        return if (withholds) "" else shown.takeLast(length)
    }

    override fun selected(): Boolean = selected

    /** The text after the caret, for a read of it; null: the editor does not answer. */
    var after: String? = null

    override fun textAfterCursor(length: Int): CharSequence? = after?.take(length)

    /** A length limit: an insert keeps what fits, never half a surrogate pair, as Android's. */
    var maxLength = Int.MAX_VALUE

    /** Runs after each edit, as the user or the app acting before the next read. */
    var afterReplace: (() -> Unit)? = null

    /** An insert a filter drops whole. */
    var refuses: String? = null

    override fun replace(delete: Int, text: String) {
        val kept = this.text.dropLast(delete)
        var fits = if (text == refuses) 0 else minOf(text.length, (maxLength - kept.length).coerceAtLeast(0))
        if (fits in 1 until text.length && Character.isHighSurrogate(text[fits - 1])) fits--
        this.text = kept + text.take(fits)
        events += "replace($delete,$text)"
        afterReplace?.invoke()
    }

    override fun sendBackspace() {
        text = text.dropLast(1)
        events += "backspace"
    }
}

/** A field whose caret the test can move without telling the composer, as a late report. */
private class MovableField(var text: String) : Field {
    var caret = text.length

    /** False for an editor that stopped answering. */
    var answers = true

    /** How often the caret was asked for. */
    var reads = 0

    /** An editor (Compose) that says text is selected but not where, and gives no selection. */
    var noOffsets = false

    override fun beforeCaret(length: Int): BeforeCaret? {
        reads++
        if (noOffsets) return BeforeCaret(-1, "", selected = selectedTo != null)
        return if (answers) BeforeCaret(caret, text.substring(0, caret).takeLast(length)) else null
    }

    override fun textBeforeCursor(length: Int): CharSequence = text.substring(0, caret).takeLast(length)

    override fun replace(delete: Int, text: String) {
        this.text = this.text.substring(0, caret - delete) + text + this.text.substring(caret)
        caret += text.length - delete
    }

    override fun sendBackspace() = replace(1, "")

    /** Where a selection made by the test ends; null for a caret. */
    var selectedTo: Int? = null

    override fun selection(): Pair<Int, Int>? = if (answers && !noOffsets) caret to (selectedTo ?: caret) else null
}

/**
 * Enough of the engine for these tests. Telex: `aa` → â, `ee` → ê, `j` puts a dot below ê, `s`
 * an acute, `r` a hook above a final `a`. Space and `.,?!` finish the word through the engine;
 * digits stay in the word. A word ending in a stray `q` loses it at Space, and
 * Enter turns a final `s` after `e` into é, as the real engine's late tone does. Any other
 * character finishes the word and is left to the caller. The real engine is tested in core-jni.
 */
private class FakeEngine : WordEngine {
    private var word = ""
    private var keys = ""
    private var commit = ""
    private var dropped = ""
    val rebuilds = mutableListOf<String>()
    val reopens = mutableListOf<String>()
    val notes = mutableListOf<String>()

    override fun noteTextBefore(text: String) {
        notes += text
    }

    /** Words learned as typos, corrected at Space like the real engine's corrections. */
    val corrections = mutableMapOf<String, String>()

    /** Words [reopen] takes back with other marks, as the real engine may. */
    val reopensAs = mutableMapOf<String, String>()
    var resets = 0
    var newFields = 0

    override fun newField() {
        newFields++
        word = ""
    }

    override fun key(codePoint: Int): Boolean {
        val spaced = afterSpace
        keyed()
        val c = String(Character.toChars(codePoint))
        dropped = ""
        when {
            c == " " && word in corrections -> {
                dropped = word
                commit = corrections.getValue(word) + c
                word = ""
            }
            c == " " && word.endsWith("q") -> {
                dropped = word
                commit = word.dropLast(1) + c
                word = ""
            }
            c == " " || c in ".,?!" -> {
                // Like the real engine's "kiss", shown as "kis" until the word ends.
                commit = (if (keys == "kiss") keys else word) + c
                offerNow = slipOffers[before to word]?.let { "$before $word$c" to "$it $word$c" }
                val moved = spaceSlips[before to word]?.let { Triple(it.first, it.second, before) }
                choicesNow = slipChoiceWords[word].orEmpty().map { "$word$c" to "$it$c" }
                before = word
                val fix = fixes[word]
                // A word taken back stays as typed when it ends again, as in the real engine.
                if (changesOn && fix != null && word != undone) {
                    change = commit to "$fix$c"
                    if (undoes) fixed = word to "$fix$c"
                }
                val share = sharing
                sharing = ""
                if (share.isNotEmpty() && moved == null) {
                    // The key that went back starts this word too, once it reads better so.
                    change = commit to "$share$commit"
                    slipUndo = change!!.second to commit
                    slipPreedit = ""
                }
                if (moved != null) {
                    change = "${moved.third} $commit" to "${moved.first} ${moved.second}$c"
                    slipUndo = change!!.second to change!!.first
                    slipPreedit = ""
                }
                undone = null
                word = ""
                afterSpace = c == " "
            }
            spaced && word.isEmpty() && keysBack[before]?.first == c -> {
                // The key goes back to the word before the Space at once; it may start the next
                // word too, which shows once that word ends.
                val (_, made, shares) = keysBack.getValue(before)
                change = "$before " to "$made "
                slipUndo = "$made " to "$before "
                slipPreedit = c
                if (shares) sharing = c
                return true
            }
            Character.isLetterOrDigit(codePoint) -> word = when {
                c == "s" && word == "kis" -> word
                c == "a" && word.endsWith("a") -> word.dropLast(1) + "â"
                c == "e" && word.endsWith("e") -> word.dropLast(1) + "ê"
                c == "j" && word.contains("ê") -> word.replace("ê", "ệ")
                c == "s" && word.contains("ê") -> word.replace("ê", "ế")
                c == "r" && word.endsWith("a") -> word.dropLast(1) + "ả"
                else -> word + c
            }.also { keys += c }
            else -> {
                // The real engine forwards a key such as "…" and ends the word with its choices,
                // which end with that key.
                choicesNow = slipChoiceWords[word].orEmpty().map { "$word$c" to "$it$c" }
                commit = word
                word = ""
                return false
            }
        }
        if (word.isEmpty()) keys = ""
        return true
    }

    override fun backspace(): Boolean {
        keyed()
        dropped = ""
        if (word.isEmpty()) return false
        word = word.dropLast(1)
        return true
    }

    override fun enter(): Boolean {
        dropped = ""
        commit = if (word.endsWith("s") && word.contains("e")) word.dropLast(1).replace("e", "é") else word
        // As the real engine, Đoán dấu changes the word Enter ends.
        fixes[word]?.takeIf { changesOn }?.let { change = commit to it }
        word = ""
        return false
    }

    var preeditReads = 0

    override fun preedit() = word.also { preeditReads++ }

    override fun takeCommit(): String = commit.also { commit = "" }

    override fun takeDroppedWord(): String = dropped.also { dropped = "" }

    /** Words finished by [commitWord], which the real engine then counts toward learning. */
    val committed = mutableListOf<String>()

    override fun commitWord() {
        committed += word
        commit = finishes[word] ?: word
        word = ""
    }

    /** Words the engine finishes differently from how they show, as a late tone does. */
    val finishes = mutableMapOf<String, String>()

    var sent = 0

    override fun messageSent() {
        sent++
        reset()
    }

    override fun reset() {
        resets++
        word = ""
        keys = ""
        afterSpace = false
    }

    // Like the real engine, a rebuilt word may show differently: é comes back as e.
    override fun rebuild(before: String): String {
        rebuilds += before
        val taken = before.takeLastWhile { it.isLetter() }
        word = taken.replace("é", "e")
        keys = word
        return taken
    }

    override fun reopen(word: String) {
        reopens += word
        this.word = reopensAs[word] ?: word
        keys = this.word
    }

    /** What the box offers; like the real one, a pick needs a list asked for since the last key. */
    var offered = listOf<String>()

    /** What the box offers for some words in place of [offered], as nothing for a whole word. */
    var offeredFor = mapOf<String, List<String>>()

    /** Words likely after a Space, offered only right after one, as the real box does. */
    var next = listOf<String>()
    private var afterSpace = false
    private var asked = false
    private var shownList = listOf<String>()
    private var picked: Pair<String, String>? = null
    var asks = 0

    override fun suggestions(): List<String> {
        asks++
        asked = true
        shownList = if (next.isNotEmpty() && word.isEmpty()) {
            if (afterSpace) next else emptyList()
        } else {
            offeredFor[word] ?: offered
        }
        return shownList
    }

    override fun pick(i: Int): Boolean {
        if (!asked || i !in shownList.indices) return false
        picked = word to shownList[i] + " "
        commit = shownList[i] + " "
        change = pickChange
        word = ""
        keys = ""
        asked = false
        afterSpace = true
        return true
    }

    /** What the next pick changes, reaching the word before: "ok chặt " to "om chặt ". */
    var pickChange: Pair<String, String>? = null

    override fun closePick(codePoint: Int): Boolean {
        val p = picked ?: return false
        picked = null
        if (Character.isLetterOrDigit(codePoint) || codePoint == ' '.code) return false
        // The real engine gives the mark as typed by giving nothing.
        commit = ""
        return p.second.isNotEmpty()
    }

    override fun takeBackPick(): String? {
        val (typed, shown) = picked ?: return null
        picked = null
        word = typed
        keys = typed
        return shown
    }

    /** Each ranking asked for, as the letters and whether learned words count, with the word then. */
    val ranked = mutableListOf<Triple<String, Boolean, String>>()

    override fun rankKeys(keys: String, learned: Boolean): DoubleArray {
        ranked += Triple(keys, learned, word)
        return DoubleArray(keys.length) { 1.0 }
    }

    /** Touches passed with tapped keys: the key, the letters near it and their odds. */
    val tapped = mutableListOf<Triple<Char, String, List<Double>>>()

    override fun keyTapped(codePoint: Int, near: String, odds: DoubleArray): Boolean {
        tapped += Triple(codePoint.toChar(), near, odds.toList())
        return key(codePoint)
    }

    var changesOn = false

    override fun setChanging(on: Boolean) {
        changesOn = on
    }

    /** Words Space fixes with changes on, by the word as typed: "dfons" to "đón". */
    val fixes = mutableMapOf<String, String>()
    private var change: Pair<String, String>? = null

    /** The word as typed and what the field shows from its fix to the caret, until a key. */
    private var fixed: Pair<String, String>? = null

    override fun takeChange(): Pair<String, String>? = change.also { change = null }

    /** How often a change was not applied: the engine must then not count it as made. */
    var editsDropped = 0

    override fun editDropped() {
        editsDropped++
    }

    private var undone: String? = null

    /** False for words the real engine changes but cannot take back ("chat1 "). */
    var undoes = true

    override fun undoFix(): String? {
        val (typed, shown) = fixed ?: return null
        fixed = null
        undone = typed
        word = typed
        keys = typed
        return shown
    }

    /** Fixes the word after a word offers for it, by the two words: "dan" before "nghe" to "dang". */
    val slipOffers = mutableMapOf<Pair<String, String>, String>()
    private var before = ""
    private var offerNow: Pair<String, String>? = null
    var offersTaken = 0

    override fun slipOffer() = offerNow

    override fun takeSlipOffer(): Pair<String, String>? = offerNow?.also {
        offerNow = null
        offersTaken++
    }

    /** Any key ends the chance to take a pick back, as in the real engine. */
    /** The words a slip offers to be once it ends, best first: "nuwaz" may be "nữa" or "hứa". */
    val slipChoiceWords = mutableMapOf<String, List<String>>()
    private var choicesNow = emptyList<Pair<String, String>>()
    var choicesTaken = 0

    override fun slipChoices() = choicesNow

    override fun takeSlipChoice(i: Int): Pair<String, String>? = choicesNow.getOrNull(i)?.also {
        choicesNow = emptyList()
        choicesTaken++
    }

    /** Keys typed on the wrong side of a Space, by the two words: moved as the second ends. */
    val spaceSlips = mutableMapOf<Pair<String, String>, Pair<String, String>>()

    /** A key right after a Space that goes back to the word before at once, what that word
     * becomes, and whether the key also starts the next word. */
    val keysBack = mutableMapOf<String, Triple<String, String, Boolean>>()
    private var slipUndo: Pair<String, String>? = null
    private var sharing = ""
    private var slipPreedit = ""

    override fun undoSpaceSlip(): Pair<String, String>? = slipUndo?.also {
        slipUndo = null
        word = slipPreedit
        keys = slipPreedit
    }

    fun keyed() {
        slipUndo = null
        offerNow = null
        choicesNow = emptyList()
        fixed = null
        asked = false
        picked = null
        afterSpace = false
    }
}

class ComposerTest {
    private fun typeAll(c: Composer, keys: String) = keys.forEach { c.text(it.toString()) }

    private fun started(field: FakeField = FakeField(), engine: FakeEngine = FakeEngine(), vietnamese: Boolean = true) =
        Composer(engine, field).also { it.start(field.text.length, vietnamese) }

    private fun inAddressField(f: FakeField = FakeField(), engine: FakeEngine = FakeEngine()) =
        Composer(engine, f).also {
            it.address = true
            it.start(f.text.length, true)
        }

    @Test
    fun theWordBeforeAnAddressMarkIsNotFinishedForLearning() {
        val f = FakeField()
        val e = FakeEngine()
        val c = inAddressField(f, e)
        typeAll(c, "facebook.com")
        assertEquals("facebook.com", f.text)
        // Finished, the engine would count "facebook" toward learning it as a word.
        assertEquals(emptyList<String>(), e.committed)
    }

    @Test
    fun anAddressIsReportedBeforeTheWordBeforeItIsFinished() {
        val f = FakeField()
        val e = FakeEngine()
        val c = inAddressField(f, e)
        var finishedThen: List<String>? = null
        c.onAddress = { if (finishedThen == null) finishedThen = e.committed.toList() }
        // Backspace leaves the keys unknown, so the word is finished as shown at the mark.
        typeAll(c, "abcd")
        c.backspace()
        typeAll(c, ".com")
        assertEquals("abc.com", f.text)
        assertEquals(listOf("abc"), e.committed)
        // Reported first: the keyboard stops learning before the engine counts the word.
        assertEquals(emptyList<String>(), finishedThen)
    }

    @Test
    fun anAddressTypedInEnglishIsReportedAtTheSpaceAfterIt() {
        val f = FakeField()
        val c = inAddressField(f)
        var reported = false
        c.onAddress = { reported = true }
        c.switchTo(vietnamese = false)
        typeAll(c, "example.com")
        c.switchTo(vietnamese = true)
        assertEquals(false, reported)
        typeAll(c, " ")
        assertEquals(true, reported)
    }

    @Test
    fun anAddressBeforeTheCaretWhenTypingStartsIsReportedAtTheSpace() {
        // As after input restarts in the same address bar.
        val f = FakeField("example.com")
        val c = inAddressField(f)
        var reported = false
        c.onAddress = { reported = true }
        typeAll(c, " ")
        assertEquals(true, reported)
    }

    @Test
    fun aSearchIsNotReportedAsAnAddress() {
        val f = FakeField()
        val c = inAddressField(f)
        var reported = false
        c.onAddress = { reported = true }
        typeAll(c, "cach nau pho ")
        assertEquals(false, reported)
    }

    @Test
    fun switchingTheMethodKeepsTheWordAndDropsItsSuggestions() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("google") }
        val c = inAddressField(f, e).also { it.suggesting = true }
        typeAll(c, "go")
        assertEquals(listOf("google"), c.suggestions)
        var told: List<String>? = null
        c.onSuggestions = { told = it }
        c.methodChanged()
        assertEquals("go", f.text)
        assertEquals(emptyList<String>(), told)
        // The next key goes on with the word under the caret.
        typeAll(c, "o")
        assertEquals("goo", f.text)
        assertEquals("go", e.rebuilds.last())
    }

    @Test
    fun anAddressMarkAfterAPickTakesThePlaceOfItsSpace() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("google") }
        val c = inAddressField(f, e).also { it.suggesting = true }
        typeAll(c, "go")
        assertEquals(true, c.pick("google"))
        assertEquals("google ", f.text)
        typeAll(c, ".com")
        assertEquals("google.com", f.text)
    }

    @Test
    fun anAddressTypedInAnAddressFieldStaysAsTyped() {
        val f = FakeField()
        val c = inAddressField(f)
        // "seer" shows as "sêr" and "bar" as "bả" until the mark after them says it is an address.
        typeAll(c, "seer.vn/bar")
        assertEquals("seer.vn/bar", f.text)
    }

    @Test
    fun anAddressStaysAsTypedAfterSwitchingThereAndBack() {
        val f = FakeField()
        val c = inAddressField(f)
        typeAll(c, "vieejt")
        c.switchTo(vietnamese = false)
        c.switchTo(vietnamese = true)
        typeAll(c, ".vn")
        assertEquals("vieejt.vn", f.text)
    }

    @Test
    fun anAddressTypedPartlyInEnglishStaysAsTyped() {
        val f = FakeField()
        val c = inAddressField(f)
        typeAll(c, "vieejt")
        c.switchTo(vietnamese = false)
        typeAll(c, "ab")
        c.switchTo(vietnamese = true)
        typeAll(c, ".vn")
        assertEquals("vieejtab.vn", f.text)
    }

    @Test
    fun aSearchInAnAddressFieldTypesVietnameseAfterSwitchingThereAndBack() {
        val f = FakeField()
        val c = inAddressField(f)
        typeAll(c, "vieejt")
        c.switchTo(vietnamese = false)
        typeAll(c, " ab")
        c.switchTo(vietnamese = true)
        typeAll(c, " caar")
        assertEquals("việt ab câr", f.text)
    }

    @Test
    fun aCommaChosenForAnAddressMarkGivesTheWordBack() {
        val f = FakeField()
        val c = inAddressField(f)
        // The period turned "việt" back into its keys; a comma is no address mark.
        typeAll(c, "vieejt.")
        c.swapLast(",")
        assertEquals("việt,", f.text)
    }

    @Test
    fun aCommaChosenForAnAddressMarkGivesTheWordAsTypingTheCommaWould() {
        val f = FakeField()
        val c = inAddressField(f)
        // "kiss" shows as "kis" until the word ends; a comma typed after it gives "kiss,".
        typeAll(c, "kiss.")
        c.swapLast(",")
        assertEquals("kiss,", f.text)
    }

    @Test
    fun aCommaChosenAfterAnUnreportedMoveRewritesNoMoreThanTheMark() {
        val f = MovableField("untouched ")
        val c = Composer(FakeEngine(), f).also {
            it.address = true
            it.start(f.caret, true)
        }
        typeAll(c, "vieejt.")
        assertEquals("untouched vieejt.", f.text)
        // The caret moves after "untouched" and the editor stops answering: the word cannot be
        // checked, so only the mark is swapped, as for any alternate in an editor with no answer.
        f.caret = "untouched".length
        f.answers = false
        c.swapLast(",")
        assertEquals("untouche, vieejt.", f.text)
    }

    @Test
    fun aCommaChosenForAWordPartlyTypedInEnglishGivesItAsItShowed() {
        val f = FakeField()
        val c = inAddressField(f)
        typeAll(c, "viee")
        c.switchTo(vietnamese = false)
        // An English j: typed again in Vietnamese it would be the dot below.
        typeAll(c, "j")
        c.switchTo(vietnamese = true)
        typeAll(c, ".")
        assertEquals("vieej.", f.text)
        c.swapLast(",")
        assertEquals("viêj,", f.text)
    }

    @Test
    fun anAddressMarkChosenForAnAddressMarkKeepsTheKeys() {
        val f = FakeField()
        val c = inAddressField(f)
        typeAll(c, "vieejt.")
        c.swapLast("?")
        assertEquals("vieejt?", f.text)
    }

    @Test
    fun anAddressMarkAfterAnUnreportedMoveLeavesTheOtherWord() {
        val f = MovableField("việt-peks ")
        val c = Composer(FakeEngine(), f).also {
            it.address = true
            it.start(f.text.length, true)
        }
        typeAll(c, "vieejt-peks")
        assertEquals("việt-peks việt-peks", f.text)
        // The user moves the caret to the end of the first word; the editor has not said so yet.
        f.caret = "việt-peks".length
        typeAll(c, ",.")
        assertEquals("việt-peks,. việt-peks", f.text)
    }

    @Test
    fun aHeldKeyShowsWhatItWouldChangeOnlyWhereTheEngineTypes() {
        val f = MovableField("")
        val fake = FakeEngine()
        val engine = object : WordEngine by fake {
            override fun peek(codePoint: Int): String? = when (codePoint) {
                'j'.code -> fake.preedit().replace("ê", "ệ")
                else -> fake.preedit() + String(Character.toChars(codePoint))
            }
        }
        val c = Composer(engine, f).also { it.start(f.caret, true) }
        typeAll(c, "vieet")
        assertEquals(MarkChange("ê", "ệ"), c.preview("j"))
        assertNull(c.preview("a"))
        assertNull(c.preview(","))
        assertEquals("viêt", f.text)
        c.switchTo(false)
        assertNull(c.preview("j"))
    }

    @Test
    fun aHeldKeyBeforeTheWordIsReadBackShowsItself() {
        val f = MovableField("viêt")
        val fake = FakeEngine()
        val engine = object : WordEngine by fake {
            override fun peek(codePoint: Int): String? = "việt"
        }
        val c = Composer(engine, f).also { it.start(f.caret, true) }
        // The engine learns "viêt" from the field only as the next key lands.
        assertNull(c.preview("j"))
    }

    @Test
    fun anAddressMarkAfterAMoveFoundByALateToneLeavesTheOtherWord() {
        val f = MovableField("việt-peks ")
        val fake = FakeEngine()
        val engine = object : WordEngine by fake {
            // The core shows "peks" until the comma applies a late tone, which rewrites the word.
            override fun takeCommit(): String = fake.takeCommit().let { if (it == "peks,") "pék," else it }
        }
        val c = Composer(engine, f).also {
            it.address = true
            it.start(f.caret, true)
        }
        typeAll(c, "vieejt-peks")
        // The caret moves to the end of the first word; the editor has not said so yet. The
        // comma's rewrite finds the move and leaves the word there as it stands.
        f.caret = "việt-peks".length
        c.text(",")
        assertEquals("việt-peks, việt-peks", f.text)
        // The keys of the word typed second must not be put on the first.
        c.text(".")
        assertEquals("việt-peks,. việt-peks", f.text)
    }

    @Test
    fun aSearchInAnAddressFieldTypesVietnamese() {
        val f = FakeField()
        val c = inAddressField(f)
        typeAll(c, "vieejt caar")
        assertEquals("việt câr", f.text)
    }

    @Test
    fun aSpaceEndsAnAddressInAnAddressField() {
        val f = FakeField()
        val c = inAddressField(f)
        typeAll(c, "a.b vieejt")
        assertEquals("a.b việt", f.text)
    }

    @Test
    fun keysTypedOnAfterAnAddressAlreadyInTheFieldStayAsTyped() {
        val f = FakeField("x.com/")
        val c = inAddressField(f)
        typeAll(c, "bar")
        assertEquals("x.com/bar", f.text)
    }

    @Test
    fun anAddressAfterASearchAlreadyInTheFieldStaysAsTyped() {
        val f = FakeField("tim ")
        val c = inAddressField(f)
        typeAll(c, "seer.vn")
        assertEquals("tim seer.vn", f.text)
    }

    @Test
    fun wordsTypeVietnameseAgainOnceTheCaretLeavesAnAddress() {
        val f = FakeField()
        val c = inAddressField(f)
        typeAll(c, "x.com")
        // The user cleared the field by hand: the caret now stands where no address is.
        f.text = ""
        c.selectionChanged(0, 0)
        typeAll(c, "vieejt")
        assertEquals("việt", f.text)
    }

    @Test
    fun aDigitFromALongPressStaysWhenAnAddressMarkFollows() {
        val f = FakeField()
        val c = inAddressField(f)
        c.text("q")
        assertTrue(c.swapLast("1"))
        typeAll(c, ".2")
        assertEquals("1.2", f.text)
    }

    @Test
    fun aHyphenatedAddressStaysAsTyped() {
        val f = FakeField()
        val c = inAddressField(f)
        typeAll(c, "seer-vn.com")
        assertEquals("seer-vn.com", f.text)
    }

    @Test
    fun aMarkAfterAnUnreportedCaretMoveRewritesNothing() {
        val f = FakeField()
        val c = inAddressField(f)
        typeAll(c, "alpha seer")
        // The caret went after "alpha" and the editor has not said so yet.
        f.text = "alpha"
        c.text(".")
        assertEquals("alpha.", f.text)
    }

    @Test
    fun anAddressIsReadAgainAfterTheEditorFailedToAnswer() {
        val f = FakeField("x.com/")
        val c = inAddressField(f)
        f.tellsCaret = false
        c.text("s")
        f.tellsCaret = true
        typeAll(c, "eer")
        assertEquals("x.com/seer", f.text)
    }

    @Test
    fun keysAreFollowedFromTheWordAfterABackspaceInAnAddress() {
        val f = FakeField()
        val c = inAddressField(f)
        typeAll(c, "ab-x")
        c.backspace()
        typeAll(c, "seer.com")
        assertEquals("ab-seer.com", f.text)
    }

    @Test
    fun twoSpacesInAnAddressFieldStaySpaces() {
        val f = FakeField()
        val c = inAddressField(f)
        typeAll(c, "x.com  ")
        assertEquals("x.com  ", f.text)
    }

    @Test
    fun typesAVietnameseWordWithMinimalEdits() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "vieejt")
        assertEquals("việt", f.text)
        // "ee" replaces one letter, "j" one letter; nothing before them is rewritten.
        assertEquals("replace(1,ê)", f.events[3])
        assertEquals("replace(1,ệ)", f.events[4])
    }

    @Test
    fun spaceGoesThroughTheEngineWhichKeepsTyping() {
        val f = FakeField()
        val e = FakeEngine()
        val c = started(f, e)
        typeAll(c, "vieej aa")
        assertEquals("việ â", f.text)
        // The engine is not reset between words, so it keeps what came before.
        assertEquals(0, e.resets)
        // The space is one insertion after the word, not a rewrite of it.
        assertEquals("replace(0, )", f.events[5])
    }

    @Test
    fun punctuationFinishesTheWordThroughTheEngine() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "xin, chaof.")
        assertEquals("xin, chaof.", f.text)
        assertEquals("replace(0,.)", f.events.last())
    }

    @Test
    fun aKeyTheEngineLeavesGoesInAsTypedAfterTheWord() {
        val f = FakeField()
        val e = FakeEngine()
        val c = started(f, e)
        typeAll(c, "vie@")
        assertEquals("vie@", f.text)
        // The next letter starts a new word without reading the field.
        c.text("a")
        assertEquals("vie@a", f.text)
        assertEquals(listOf(""), e.rebuilds)
    }

    @Test
    fun textOfSeveralCharactersFinishesTheWordFirst() {
        val f = FakeField()
        val e = FakeEngine()
        val c = started(f, e)
        typeAll(c, "vie")
        c.text("👍🏽")
        assertEquals("vie👍🏽", f.text)
        c.text("e")
        assertEquals("vie👍🏽e", f.text)
    }

    @Test
    fun rankingReadsTheWordBackFirstAndCountsLearnedWordsAsTheFieldDoes() {
        val f = FakeField("xin cha")
        val e = FakeEngine()
        val c = started(f, e)
        c.learnedHere = true
        assertEquals(3, c.rankKeys(listOf("o", "i", "p"))?.size)
        assertEquals(listOf(Triple("oip", true, "cha")), e.ranked)
        // The key after it does not read the field again.
        c.text("o")
        assertEquals(1, e.rebuilds.size)
        assertEquals("xin chao", f.text)
        c.learnedHere = false
        c.rankKeys(listOf("i"))
        assertEquals(Triple("i", false, "chao"), e.ranked.last())
    }

    @Test
    fun aWordsFirstLetterIsNotRanked() {
        val f = FakeField("xin")
        val e = FakeEngine()
        val c = started(f, e)
        c.text(" ")
        assertEquals(null, c.rankKeys(listOf("c", "v")))
        assertEquals(0, e.ranked.size)
        c.text("c")
        assertEquals(2, c.rankKeys(listOf("h", "j"))?.size)
        assertEquals(Triple("hj", false, "c"), e.ranked.single())
    }

    @Test
    fun rankingReadsNoTextFromTheEngineWhenTheWordIsKnown() {
        val e = FakeEngine()
        val c = started(FakeField("xin "), e)
        c.text("c")
        // Each text read through the bridge is one more allocation that could fail on the touch.
        val reads = e.preeditReads
        c.rankKeys(listOf("h", "j"))
        assertEquals(reads, e.preeditReads)
        assertEquals(1, e.ranked.size)
    }

    @Test
    fun aWordWithADigitInItIsNotRanked() {
        // VNI digits that change nothing stay in the word: the core weighs words, not numbers.
        for (typed in listOf("100", "ca0")) {
            val e = FakeEngine()
            val c = started(FakeField("x "), e)
            typed.forEach { c.text(it.toString()) }
            assertEquals(typed, null, c.rankKeys(listOf("n", " ")))
            assertEquals(0, e.ranked.size)
        }
    }

    @Test
    fun keysThatGoInAsTypedAreNotRanked() {
        val e = FakeEngine()
        val c = started(FakeField(), e, vietnamese = false)
        // An engine still holding a word must not be asked either: the mode alone decides.
        e.key('v'.code)
        assertEquals("v", e.preedit())
        assertEquals(null, c.rankKeys(listOf("a", "s")))
        assertEquals(0, e.ranked.size)
    }

    @Test
    fun spaceDropsAStrayKeyAndBackspaceBringsItBack() {
        val f = FakeField()
        val e = FakeEngine()
        val c = started(f, e)
        typeAll(c, "vieeq ")
        assertEquals("viê ", f.text)
        c.backspace()
        assertEquals("viêq", f.text)
        // The word is open again: the next key types on it.
        c.text("a")
        assertEquals("viêqa", f.text)
    }

    @Test
    fun aStrayKeyIsBroughtBackOnlyRightAfterTheSpace() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "vieeq a")
        c.backspace()
        c.backspace()
        // The second Backspace deletes the space as a key; the dropped word is gone.
        assertEquals("viê", f.text)
        assertEquals("backspace", f.events.last())
    }

    @Test
    fun aStrayKeyIsNotBroughtBackOnceTheCaretMoved() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "vieeq ")
        c.selectionChanged(0, 0)
        f.text = ""
        c.backspace()
        assertEquals("backspace", f.events.last())
    }

    @Test
    fun aLateCaretReportDoesNotStopBringingBackAStrayKey() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "vieeq ")
        // A report for one of our own earlier edits, arriving after the Space.
        c.selectionChanged(3, 3)
        c.backspace()
        assertEquals("viêq", f.text)
    }

    @Test
    fun aCaretTheKeyboardMovedEndsTheWordBeforeTheEditorReportsIt() {
        val f = MovableField("")
        val c = Composer(FakeEngine(), f).also { it.start(0, true) }
        typeAll(c, "ca")
        // The trackpad puts the caret between c and a; the editor's reports have not come.
        f.caret = 1
        c.caretMoved(1, 1)
        typeAll(c, "a")
        assertEquals("caa", f.text)
    }

    @Test
    fun aCaretTheKeyboardMovedToAnUnknownPlaceEndsTheWordToo() {
        val f = MovableField("")
        val c = Composer(FakeEngine(), f).also { it.start(0, true) }
        typeAll(c, "ca")
        f.caret = 1
        c.caretMoved(-1, -1)
        typeAll(c, "a")
        assertEquals("caa", f.text)
    }

    @Test
    fun aKeyWrittenLaterKnowsWhenTheCaretMovedUnreported() {
        val f = MovableField("")
        val c = Composer(FakeEngine(), f).also { it.start(0, true) }
        typeAll(c, "ab")
        val mark = c.mark()!!
        assertTrue(c.stillAt(mark))
        // The user taps before the word; the editor has not reported it yet.
        f.caret = 0
        assertFalse(c.stillAt(mark))
    }

    @Test
    fun aKeyWrittenLaterDoesNotReplaceTextSelectedSinceItLanded() {
        val f = MovableField("abcd")
        val c = Composer(FakeEngine(), f).also { it.start(2, true) }
        f.caret = 2
        val mark = c.mark()!!
        f.selectedTo = 4
        assertFalse(c.stillAt(mark))
    }

    @Test
    fun aKeyWrittenLaterReplacesTheSelectionItLandedOn() {
        val f = MovableField("abcd").apply { caret = 1; selectedTo = 3 }
        val c = Composer(FakeEngine(), f).also { it.start(1, true) }
        assertTrue(c.stillAt(c.mark()!!))
    }

    @Test
    fun aKeyWrittenLaterTrustsTheEditorOverAnEditItRefused() {
        // The editor holds "ab" with the caret after it; this class counted from 0.
        val f = MovableField("ab")
        val c = Composer(FakeEngine(), f).also { it.start(0, true) }
        assertTrue(c.stillAt(c.mark()!!))
    }

    @Test
    fun aKeyWrittenLaterDoesNotReplaceASelectionTheEditorCannotPlace() {
        val f = MovableField("")
        val c = Composer(FakeEngine(), f).also { it.start(0, true) }
        typeAll(c, "ab")
        f.noOffsets = true
        val mark = c.mark()!!
        assertTrue(mark.caret)
        f.selectedTo = 0
        assertFalse(c.stillAt(mark))
    }

    @Test
    fun aKeyWrittenLaterReplacesASelectionTheEditorCannotPlaceWhenItLandedOnIt() {
        val f = MovableField("")
        val c = Composer(FakeEngine(), f).also { it.start(0, true) }
        typeAll(c, "ab")
        f.noOffsets = true
        f.selectedTo = 0
        assertTrue(c.stillAt(c.mark()!!))
    }

    @Test
    fun anEditorThatStopsAnsweringCannotHideAReportedMove() {
        val f = MovableField("")
        val c = Composer(FakeEngine(), f).also { it.start(0, true) }
        typeAll(c, "ab")
        val mark = c.mark()!!
        f.answers = false
        f.caret = 0
        c.selectionChanged(0, 0)
        assertFalse(c.stillAt(mark))
    }

    @Test
    fun withAnEditorThatCannotSayTheCountStillSeesAReportedMove() {
        val f = MovableField("")
        val c = Composer(FakeEngine(), f).also { it.start(0, true) }
        typeAll(c, "ab")
        f.answers = false
        val mark = c.mark()!!
        f.caret = 0
        c.selectionChanged(0, 0)
        assertFalse(c.stillAt(mark))
    }

    @Test
    fun aLateCaretReportKeepsTheEngineForTheTakeBack() {
        val f = FakeField()
        val e = FakeEngine()
        val c = started(f, e)
        typeAll(c, "vieeq ")
        val resets = e.resets
        // A report none of our edits produced, while the editor is still where the Space left
        // it: the engine keeps what it knows of the dropped word, such as a forget before it.
        c.selectionChanged(7, 7)
        assertEquals(resets, e.resets)
    }

    @Test
    fun aFieldTheAppEmptiedAfterSendingTellsTheEngineTheMessageWasSent() {
        val f = FakeField()
        val e = FakeEngine()
        val c = started(f, e)
        typeAll(c, "vieeq ")
        typeAll(c, "vscode")
        // The app's own Send button: the field empties, the caret goes to 0.
        f.text = ""
        f.after = ""
        c.selectionChanged(0, 0)
        assertEquals(1, e.sent)
    }

    @Test
    fun theLetterBeforeTheCaretIsKnownOnceTheEditorReportedOurEdit() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "vie")
        // Not yet reported: the editor may not have written it.
        assertEquals(null, c.letterBeforeCaret())
        c.selectionChanged(f.text.length, f.text.length)
        assertEquals('e', c.letterBeforeCaret())
        // A place the keyboard did not leave: the letter is not known.
        c.selectionChanged(1, 1)
        assertEquals(null, c.letterBeforeCaret())
    }

    @Test
    fun noLetterIsKnownAfterASpace() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "vie ")
        c.selectionChanged(f.text.length, f.text.length)
        assertEquals(null, c.letterBeforeCaret())
    }

    @Test
    fun aSearchBoxItsClearButtonEmptiedSendsNothing() {
        val f = FakeField()
        val e = FakeEngine()
        val c = started(f, e)
        c.sendsMessages = false
        typeAll(c, "vieeq vscode")
        f.text = ""
        f.after = ""
        c.selectionChanged(0, 0)
        assertEquals(0, e.sent)
    }

    @Test
    fun aCaretMovedToTheStartOfTheTextSendsNothing() {
        val f = FakeField()
        val e = FakeEngine()
        val c = started(f, e)
        typeAll(c, "vieeq vscode")
        f.after = f.text
        c.selectionChanged(0, 0)
        assertEquals(0, e.sent)
    }

    @Test
    fun anOldCaretReportAfterTheSpaceStillTellsWhereTheCaretIs() {
        val f = FakeField()
        val e = FakeEngine()
        // An editor that gave no caret at the start.
        val c = Composer(e, f).also { it.start(-1, vietnamese = true) }
        typeAll(c, "vieeq ")
        c.selectionChanged(7, 7)
        val resets = e.resets
        // Known from the editor now: the next letter's report is ours and resets nothing.
        c.text("a")
        c.selectionChanged(5, 5)
        assertEquals(resets, e.resets)
    }

    @Test
    fun ourReportsStillDueAfterAnOldReportAreStillOurs() {
        val f = FakeField()
        val e = FakeEngine()
        val c = started(f, e)
        typeAll(c, "vieeq ")
        c.selectionChanged(7, 7)
        val resets = e.resets
        c.text("a")
        // The Space's own report arrives only now, then the letter's.
        c.selectionChanged(4, 4)
        c.selectionChanged(5, 5)
        assertEquals(resets, e.resets)
        assertEquals("viê a", f.text)
    }

    @Test
    fun aCaretTheQueueDidNotForeseeReplacesTheQueue() {
        val f = FakeField()
        val e = FakeEngine()
        val c = started(f, e)
        typeAll(c, "vieeq")
        // The app puts two characters before the word, which our queue knows nothing of.
        f.text = "xy" + f.text
        c.text(" ")
        c.selectionChanged(6, 6)
        val resets = e.resets
        c.text("a")
        c.selectionChanged(7, 7)
        assertEquals(resets, e.resets)
    }

    @Test
    fun aStrayKeyIsNotBroughtBackAfterTheCaretLeftAndCameBack() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "vieeq ")
        // A tap at the start, then a tap back where the Space left the caret. (A tap at a place
        // one of our edits is still due to report passes for that report and resets nothing.)
        f.text = ""
        c.selectionChanged(0, 0)
        f.text = "viê "
        c.selectionChanged(4, 4)
        c.backspace()
        assertEquals("viê", f.text)
        assertEquals("backspace", f.events.last())
    }

    @Test
    fun aLateCaretReportBeforeTheSpaceDoesNotLetAnotherCaretUndoIt() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "viee vieeq")
        c.selectionChanged(4, 4)
        c.text(" ")
        assertEquals("viê viê ", f.text)
        // A tap after the first word, which has the same text before it.
        f.text = "viê "
        c.selectionChanged(4, 4)
        c.backspace()
        assertEquals("viê", f.text)
        assertEquals("backspace", f.events.last())
    }

    @Test
    fun aStrayKeyIsBroughtBackAfterAForeignCaretReportAtTheSamePlace() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "vieeq ")
        // A report no edit of ours produced, for where the caret already is.
        c.selectionChanged(7, 7)
        c.backspace()
        assertEquals("viêq", f.text)
        c.text("a")
        assertEquals("viêqa", f.text)
    }

    @Test
    fun aStrayKeyIsNotBroughtBackWhenOtherTextStandsAtTheSameCaret() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "vieeq ")
        f.text = "abc "
        c.backspace()
        assertEquals("abc", f.text)
        assertEquals("backspace", f.events.last())
    }

    @Test
    fun aStrayKeyIsNotBroughtBackWhenTheCaretBecomesUnknownAtBackspace() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "vieeq ")
        f.tellsCaret = false
        c.backspace()
        assertEquals("viê", f.text)
    }

    @Test
    fun afterBringingBackAWordOldCaretPositionsNoLongerPassForOurOwn() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "viee vieeq")
        c.selectionChanged(4, 4)
        c.text(" ")
        c.backspace()
        assertEquals("viê viêq", f.text)
        // A tap after the first word, at a position an old edit of ours also produced.
        c.selectionChanged(4, 4)
        f.text = "viê "
        c.text("j")
        assertEquals("viê j", f.text)
    }

    @Test
    fun aStrayKeyIsNotBroughtBackWhenTheEditorCannotSayWhereItsCaretIs() {
        val f = FakeField()
        f.tellsCaret = false
        val c = started(f)
        typeAll(c, "vieeq ")
        c.backspace()
        assertEquals("viê", f.text)
        assertEquals("backspace", f.events.last())
    }

    @Test
    fun spaceMayDropKeysOnlyInVietnameseFields() {
        val f = FakeField()
        val c = started(f, vietnamese = false)
        typeAll(c, "abq ")
        assertEquals("abq ", f.text)
    }

    @Test
    fun enterFinishesTheWordAsTheEngineSaysAndLeavesTheKeyToTheCaller() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "peks")
        assertEquals(true, c.enter())
        assertEquals("pék", f.text)
    }

    @Test
    fun enterWithNoWordOrInPlainFieldsChangesNothing() {
        val f = FakeField("peks")
        val plain = started(f, vietnamese = false)
        assertEquals(true, plain.enter())
        val c = started(f)
        assertEquals(true, c.enter())
        assertEquals("peks", f.text)
        assertEquals(0, f.events.size)
    }

    @Test
    fun eachFieldGetsAFreshEngine() {
        val f = FakeField()
        val e = FakeEngine()
        val c = started(f, e)
        typeAll(c, "vie")
        c.start(0, vietnamese = true)
        assertEquals(2, e.newFields)
    }

    @Test
    fun leavingEndsTheEnginesSentenceAndAKeyAfterReadsTheWordBack() {
        val f = FakeField()
        val e = FakeEngine()
        val c = started(f, e)
        typeAll(c, "vie")
        c.leave()
        assertEquals(2, e.newFields)
        c.text("e")
        assertEquals("viê", f.text)
        assertEquals("vie", e.rebuilds.last())
    }

    @Test
    fun aRestartedFieldRereadsTheWordBeforeTheCaret() {
        // Turning the phone restarts the input; the word typed so far is read again.
        val f = FakeField()
        val e = FakeEngine()
        val c = started(f, e)
        typeAll(c, "vie")
        c.start(3, vietnamese = true)
        c.text("e")
        assertEquals("viê", f.text)
        assertEquals("vie", e.rebuilds.last())
    }

    @Test
    fun aWordTheEngineTakesBackDifferentlyStaysAsTheFieldShowsIt() {
        val f = FakeField("café")
        val c = started(f)
        // The engine would hold it as "cafe": the next letter starts a word of its own.
        c.text("s")
        assertEquals("cafés", f.text)
    }

    @Test
    fun backspaceAfterAWordTheEngineTakesBackDifferentlyKeepsItsMarks() {
        val f = FakeField("caféx")
        val c = started(f)
        c.backspace()
        assertEquals("café", f.text)
        assertEquals("backspace", f.events.last())
    }

    @Test
    fun aStrayKeyIsNotBroughtBackWhenTheFieldNoLongerEndsWithTheWord() {
        // A late caret report can be mistaken for one of our own edits; the field tells.
        val f = FakeField()
        val c = started(f)
        typeAll(c, "vieeq ")
        f.text = "xin viê"
        c.backspace()
        assertEquals("xin vi", f.text)
        assertEquals("backspace", f.events.last())
    }

    @Test
    fun aStrayKeyIsNotBroughtBackAtAnotherCaretWithTheSameTextBeforeIt() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "viee vieeq ")
        assertEquals("viê viê ", f.text)
        // A tap after the first word, at a caret our own earlier edits also produced.
        c.selectionChanged(4, 4)
        f.text = "viê "
        c.backspace()
        assertEquals("viê", f.text)
        assertEquals("backspace", f.events.last())
    }

    @Test
    fun aBroughtBackWordTheEngineHoldsDifferentlyIsNotRewritten() {
        val f = FakeField()
        val e = FakeEngine()
        e.reopensAs["viêq"] = "vieq"
        val c = started(f, e)
        typeAll(c, "vieeq ")
        c.backspace()
        assertEquals("viêq", f.text)
        c.text("a")
        assertEquals("viêqa", f.text)
    }

    @Test
    fun longPressedPunctuationKeepsTheWordAsTheEngineFinishedIt() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "kiss.")
        assertEquals("kiss.", f.text)
        c.swapLast("?")
        assertEquals("kiss?", f.text)
    }

    @Test
    fun plainFieldsGetKeysAsTyped() {
        val f = FakeField()
        val c = started(f, vietnamese = false)
        typeAll(c, "aa")
        assertEquals("aa", f.text)
        assertEquals(0, f.reads)
    }

    @Test
    fun backspaceInsideAWordGoesThroughTheEngine() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "viee")
        c.backspace()
        assertEquals("vi", f.text)
        assertEquals("replace(1,)", f.events.last())
    }

    @Test
    fun backspaceWithNoWordIsAKeyAndTheNextLetterRereadsTheField() {
        val f = FakeField("xin viê ")
        val e = FakeEngine()
        val c = started(f, e)
        c.backspace()
        assertEquals("backspace", f.events.last())
        // The letter after the deleted space continues the previous word.
        c.text("j")
        assertEquals("xin việ", f.text)
        assertEquals(listOf("xin viê ", "xin viê"), e.rebuilds)
    }

    @Test
    fun ownEditsDoNotTriggerARead() {
        val f = FakeField()
        val c = started(f)
        c.text("v")
        c.selectionChanged(1, 1)
        c.text("i")
        c.selectionChanged(2, 2)
        c.text(" ")
        c.selectionChanged(3, 3)
        c.text("a")
        // An empty field is read once, at the first letter.
        assertEquals(1, f.reads)
    }

    @Test
    fun lateSelectionReportsForOwnEditsAreAccepted() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "vie")
        // Reports for the first two edits arrive after the third edit was sent.
        c.selectionChanged(1, 1)
        c.selectionChanged(2, 2)
        c.text("e")
        c.selectionChanged(3, 3)
        assertEquals("viê", f.text)
        assertEquals(1, f.reads)
    }

    @Test
    fun aCaretMoveTheKeyboardDidNotCauseRereadsTheWord() {
        val f = FakeField()
        val e = FakeEngine()
        val c = started(f, e)
        typeAll(c, "abc")
        f.text = "xin vie"
        c.selectionChanged(7, 7)
        c.text("e")
        assertEquals("xin viê", f.text)
        assertEquals("xin vie", e.rebuilds.last())
    }

    @Test
    fun aSelectionStartsAFreshWordWithoutReading() {
        val f = FakeField("hello")
        val e = FakeEngine()
        val c = started(f, e)
        c.selectionChanged(0, 5)
        c.text("a")
        assertEquals(0, f.reads)
        assertEquals("", e.rebuilds.joinToString())
    }

    @Test
    fun swappingAToneKeyRetypesTheWordWithoutIt() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "car")
        assertEquals("cả", f.text)
        assertEquals(true, c.swapLast("4"))
        assertEquals("ca4", f.text)
        // One edit, so the app redraws once.
        assertEquals("replace(1,a4)", f.events.last())
    }

    @Test
    fun aSwappedLetterContinuesTheWord() {
        val f = FakeField()
        val c = started(f)
        c.text("d")
        c.swapLast("đ")
        c.text("i")
        assertEquals("đi", f.text)
    }

    @Test
    fun swappingTheSecondOfADoubledVowelKeepsTheFirst() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "vie")
        c.text("e")
        assertEquals("viê", f.text)
        c.swapLast("3")
        assertEquals("vie3", f.text)
    }

    @Test
    fun passwordFieldsSwapTheKeyAsTyped() {
        val f = FakeField()
        val c = started(f, vietnamese = false)
        typeAll(c, "ab")
        c.swapLast("1")
        assertEquals("a1", f.text)
    }

    @Test
    fun punctuationSwapsForPunctuation() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "vie.")
        c.swapLast("?")
        assertEquals("vie?", f.text)
    }

    @Test
    fun nothingIsSwappedOnceTheCaretMoved() {
        val f = FakeField("xin chao")
        val c = started(f)
        c.text("a")
        c.selectionChanged(2, 2)
        assertEquals(false, c.swapLast("1"))
        assertEquals("xin chaoa", f.text)
    }

    @Test
    fun nothingIsSwappedAfterABackspace() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "ab")
        c.backspace()
        assertEquals(false, c.swapLast("1"))
        assertEquals("a", f.text)
    }

    @Test
    fun twoSpacesAfterAWordMakeAPeriod() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "xin  ")
        assertEquals("xin. ", f.text)
        c.text(" ")
        assertEquals("xin.  ", f.text)
    }

    @Test
    fun twoSpacesAfterADigitMakeAPeriod() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "lop 3  ")
        assertEquals("lop 3. ", f.text)
    }

    @Test
    fun twoSpacesAfterPunctuationStayTwoSpaces() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "xin?  ")
        assertEquals("xin?  ", f.text)
    }

    @Test
    fun twoSpacesStayInPasswordAndAddressFields() {
        val f = FakeField()
        val c = started(f, vietnamese = false)
        typeAll(c, "ab  ")
        assertEquals("ab  ", f.text)
    }

    @Test
    fun twoSpacesStayWhenTheSettingIsOff() {
        val f = FakeField()
        val c = Composer(FakeEngine(), f)
        c.doubleSpacePeriod = false
        c.start(0, vietnamese = true)
        typeAll(c, "xin  ")
        assertEquals("xin  ", f.text)
    }

    @Test
    fun aBackspaceBetweenSpacesCancelsThePeriod() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "xin ")
        c.backspace()
        typeAll(c, "  ")
        assertEquals("xin  ", f.text)
    }

    @Test
    fun suffixEditKeepsTheSharedPrefix() {
        assertEquals(1 to "ê", Composer.suffixEdit("vie", "viê"))
        assertEquals(0 to "t", Composer.suffixEdit("việ", "việt"))
        assertEquals(1 to "", Composer.suffixEdit("việt", "việ"))
        assertEquals(0 to "", Composer.suffixEdit("a", "a"))
        // Surrogate pairs are never split.
        assertEquals(2 to "b", Composer.suffixEdit("a😀", "ab"))
    }

    @Test
    fun aDoubleSpaceAfterTheCaretMovedIsAnOrdinarySpace() {
        val f = FakeField("abc ")
        val c = started(f)
        typeAll(c, "toi ")
        // The caret went back after "abc"; the editor has not reported it yet.
        f.text = "abc"
        c.text(" ")
        assertEquals("abc ", f.text)
    }

    @Test
    fun aDoubleSpaceAfterTheAppChangedTheWordIsAnOrdinarySpace() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "toi ")
        // The app rewrote the word, keeping the caret where it was.
        f.text = "hoa "
        c.text(" ")
        assertEquals("hoa  ", f.text)
    }

    @Test
    fun aDoubleSpaceWhereTheEditorCannotSayStillGivesAPeriod() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "toi ")
        f.tellsCaret = false
        c.text(" ")
        assertEquals("toi. ", f.text)
    }

    @Test
    fun anAlternateAfterTheCaretMovedIsRefused() {
        val f = FakeField("abc ")
        val c = started(f)
        c.text("d")
        f.text = "abc"
        assertEquals(false, c.swapLast("đ"))
        assertEquals("abc", f.text)
    }

    @Test
    fun aDoubleSpaceWithTextSelectedIsAnOrdinarySpace() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "toi ")
        // Text got selected; the editor has not reported it yet.
        f.selected = true
        c.text(" ")
        assertEquals(false, "replace(1,. )" in f.events)
    }

    @Test
    fun anAlternateWithTextSelectedIsRefused() {
        val f = FakeField()
        val c = started(f)
        c.text("d")
        f.selected = true
        assertEquals(false, c.swapLast("đ"))
    }

    @Test
    fun aRefusedAlternateLetsBackspaceAskTheApp() {
        val f = FakeField("a😀 ")
        val c = started(f)
        c.text("d")
        // The caret went back after the emoji, unreported.
        f.text = "a😀"
        assertEquals(false, c.swapLast("đ"))
        // The word is no longer known to be before the caret: the app deletes what is there,
        // a whole emoji, rather than the keyboard taking one unit off the word it thought it saw.
        c.backspace()
        assertEquals("backspace", f.events.last())
    }

    @Test
    fun aBackwardSelectionThenAKeyKeepsItsAlternate() {
        val f = FakeField("abc ")
        val c = started(f)
        // "bc" selected from right to left; a key replaces it, leaving "a" before the caret.
        c.selectionChanged(3, 1)
        f.text = "a"
        c.text("d")
        assertEquals(true, c.swapLast("đ"))
        assertEquals("ađ", f.text)
    }

    @Test
    fun aDoubleSpaceInAnAllCapsEditorStillGivesAPeriod() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "toi ")
        // The editor's filter wrote the word in capitals.
        f.text = "TOI "
        c.text(" ")
        assertEquals("TOI. ", f.text)
    }

    @Test
    fun aDoubleSpaceWhereTheEditorAnswersShortIsAnOrdinarySpace() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "toi ")
        // A short answer does not show the units the period would delete.
        f.answers = 1
        c.text(" ")
        assertEquals("toi  ", f.text)
    }

    @Test
    fun aRefusedPeriodBeforeASelectionDeletesNothing() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "toi ")
        // The caret went after "aq" with text selected after it, not reported yet.
        f.text = "aq"
        f.selected = true
        val before = f.events.size
        c.text(" ")
        val deleting = f.events.drop(before).filter { it.startsWith("replace(") && !it.startsWith("replace(0,") }
        assertEquals(emptyList<String>(), deleting)
    }

    @Test
    fun aBackspaceAfterARefusedAlternateBeforeASelectionGoesToTheApp() {
        val f = FakeField()
        val c = started(f)
        c.text("d")
        f.text = "abc"
        f.selected = true
        assertEquals(false, c.swapLast("đ"))
        c.backspace()
        // The app deletes the selection; the keyboard deletes nothing itself.
        assertEquals("backspace", f.events.last())
    }

    @Test
    fun aShortAnswerDoesNotGiveAPeriod() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "toi ")
        // Another word with the same last unit, and an editor answering with that unit only.
        f.text = "hoa "
        f.answers = 1
        c.text(" ")
        assertEquals(false, "replace(1,. )" in f.events)
    }

    @Test
    fun aDotlessIIsNotTheIWritten() {
        val f = FakeField()
        val c = started(f)
        c.text("i")
        f.text = "ı"
        assertEquals(false, c.swapLast("8"))
    }

    @Test
    fun typingAfterARefusedAlternateReadsTheFieldOnce() {
        fun typeOn(f: FakeField, c: Composer) {
            typeAll(c, "kis")
            // The report of the keyboard's own edit comes in before the last key.
            c.selectionChanged(f.text.length, f.text.length)
            typeAll(c, "s ")
        }
        val e = FakeEngine()
        val f = FakeField()
        val c = started(f, e)
        c.text("d")
        // The caret went back to the start, unreported.
        f.text = ""
        assertEquals(false, c.swapLast("đ"))
        val before = e.rebuilds.size
        typeOn(f, c)
        // After a miss the caret is not known, so the first report, even of the keyboard's own
        // edit, reads the field once; tracking goes on from there, and the letters stay.
        assertEquals(1, e.rebuilds.size - before)
        assertEquals("kiss ", f.text)
    }

    @Test
    fun aRealMoveToTheRecoveredPositionIsNotSwallowed() {
        val f = FakeField("x ")
        val c = started(f)
        c.text("d")
        // Back after the Space, unreported.
        f.text = "x "
        assertEquals(false, c.swapLast("đ"))
        c.text("a")
        // Back after the Space again, and this time reported.
        f.text = "x "
        c.selectionChanged(2, 2)
        c.text("a")
        assertEquals(true, f.text.startsWith("x "))
    }

    @Test
    fun aSelectionAfterARefusalIsNotReadBack() {
        val f = FakeField("a")
        val c = started(f)
        c.text("d")
        // Back between the letters, unreported.
        f.text = "a"
        assertEquals(false, c.swapLast("đ"))
        // Then "d" selected, also unreported: the next key replaces it.
        f.selected = true
        val before = f.events.size
        c.text("a")
        val deleting = f.events.drop(before).filter { it.startsWith("replace(") && !it.startsWith("replace(0,") }
        assertEquals(emptyList<String>(), deleting)
    }

    private fun deletions(f: FakeField, from: Int) =
        f.events.drop(from).filter { it.startsWith("replace(") && !it.startsWith("replace(0,") }

    @Test
    fun aRealMoveAfterARefusalIsNotSwallowed() {
        val f = FakeField("abc ")
        val c = started(f)
        c.text("d")
        // To the start, unreported; the alternate is refused there.
        f.text = ""
        assertEquals(false, c.swapLast("đ"))
        c.text("a")
        // Then after the old Space, now at 5: the position typing "d" had queued. Reported.
        f.text = "aabc "
        c.selectionChanged(5, 5)
        val before = f.events.size
        c.text("a")
        assertEquals(emptyList<String>(), deletions(f, before))
    }

    @Test
    fun anAlternateAfterARefusalWaitsForAReport() {
        val f = FakeField()
        val c = started(f)
        c.text("d")
        f.text = ""
        assertEquals(false, c.swapLast("đ"))
        c.text("a")
        // Moved after another "a" where the stale caret would be, unreported.
        f.text = "za"
        assertEquals(false, c.swapLast("â"))
        assertEquals("za", f.text)
    }

    @Test
    fun aMoveThenASelectionIsNotReadBack() {
        val f = FakeField("ab ")
        val c = started(f)
        c.text("d")
        f.text = ""
        assertEquals(false, c.swapLast("đ"))
        c.text("x")
        c.selectionChanged(1, 1)
        // "b" selected after "xa", unreported: the next key replaces it.
        f.text = "xa"
        f.selected = true
        val before = f.events.size
        c.text("a")
        assertEquals(emptyList<String>(), deletions(f, before))
    }

    @Test
    fun typingOnAfterARefusalJoinsTheWordAsAFreshFieldDoes() {
        // A field opened after "bê": the first key reads the word back and joins it.
        val control = FakeField("bê")
        val cc = started(control)
        cc.text("n")
        cc.selectionChanged(3, 3)
        cc.text("j")

        val f = FakeField("bê")
        val c = started(f)
        c.text("n")
        f.answers = 0
        assertEquals(false, c.swapLast("1"))
        f.answers = Int.MAX_VALUE
        c.selectionChanged(3, 3)
        c.text("j")
        assertEquals(control.text, f.text)
        assertEquals(control.events, f.events)
    }

    private fun suggesting(f: FakeField = FakeField(), e: FakeEngine = FakeEngine()) =
        started(f, e).also { it.suggesting = true }

    @Test
    fun aPickWorksWhereTheEditorReportsTheCaretDuringTheEdit() {
        val f = FakeField("anh ")
        val e = FakeEngine().apply { offered = listOf("việt", "viết") }
        val c = suggesting(f, e)
        f.afterReplace = { c.selectionChanged(f.text.length, f.text.length) }
        typeAll(c, "vie")
        assertTrue(c.pick("viết"))
        assertEquals("anh viết ", f.text)
    }

    @Test
    fun asksForSuggestionsAfterEveryKeyOnlyWhenSuggesting() {
        val e = FakeEngine().apply { offered = listOf("việt", "viết", "viên") }
        val off = started(FakeField(), e)
        typeAll(off, "vie")
        assertEquals(0, e.asks)
        assertEquals(emptyList<String>(), off.suggestions)

        val seen = mutableListOf<List<String>>()
        val on = suggesting(FakeField(), e).also { c -> c.onSuggestions = { seen += it } }
        typeAll(on, "vie")
        assertEquals(3, e.asks)
        assertEquals(listOf("việt", "viết", "viên"), on.suggestions)
        // Told once, when the list changed, not after every key.
        assertEquals(listOf(listOf("việt", "viết", "viên")), seen)
    }

    @Test
    fun noSuggestionsWhereKeysGoInAsTyped() {
        val e = FakeEngine().apply { offered = listOf("abc") }
        val c = started(FakeField(), e, vietnamese = false).also { it.suggesting = true }
        typeAll(c, "ab")
        assertEquals(emptyList<String>(), c.suggestions)
        assertEquals(0, e.asks)
    }

    @Test
    fun aPickReplacesTheWordWithTheWordAndASpace() {
        val f = FakeField("xin ")
        val e = FakeEngine().apply { offered = listOf("việt", "viết") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        assertEquals(true, c.pick("viết"))
        assertEquals("xin viết ", f.text)
        // One edit, keeping the shared "vi".
        assertEquals("replace(1,ết )", f.events.last())
    }

    @Test
    fun aPickGivesBackTheWordBefore() {
        val f = FakeField("ok ")
        val e = FakeEngine().apply { offered = listOf("chặt") }
        e.pickChange = "ok chặt " to "om chặt "
        val c = suggesting(f, e)
        typeAll(c, "cha")
        assertTrue(c.pick("chặt"))
        assertEquals("om chặt ", f.text)
        assertEquals(0, e.editsDropped)
        // Backspace still opens the picked word alone.
        c.backspace()
        assertEquals("om chặt", f.text)
    }

    @Test
    fun aPickLeavesAWordBeforeThatIsNoLongerThere() {
        val f = FakeField("ok ")
        val e = FakeEngine().apply { offered = listOf("chặt") }
        e.pickChange = "ok chặt " to "om chặt "
        val c = suggesting(f, e)
        typeAll(c, "cha")
        // The app rewrote the word before behind the keyboard's back.
        f.text = "oh cha"
        assertTrue(c.pick("chặt"))
        assertEquals("oh chặt ", f.text)
        assertEquals(1, e.editsDropped)
    }

    @Test
    fun aPickWaitsForTheCaretToBeWhereTheWordIs() {
        val f = FakeField("abc ")
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        // The caret went back after "abc"; the editor has not reported it yet.
        f.text = "abc"
        assertEquals(false, c.pick("việt"))
        assertEquals("abc", f.text)
    }

    @Test
    fun aPickRefusesTheSameWordElsewhere() {
        val f = FakeField("vie ")
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        // The caret went back after the first "vie", which reads the same.
        f.text = "vie"
        assertEquals(false, c.pick("việt"))
        assertEquals("vie", f.text)
    }

    @Test
    fun aPickNeedsTheEditorToSayWhereItsCaretIs() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        f.tellsCaret = false
        assertEquals(false, c.pick("việt"))
        assertEquals("vie", f.text)
    }

    @Test
    fun aClosingMarkAfterTheCaretMovedIsTypedAsItIs() {
        val f = FakeField("abc ")
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        f.text = "abc"
        c.text(",")
        assertEquals("abc,", f.text)
    }

    @Test
    fun anOpeningMarkAfterAPickKeepsTheSpace() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        c.text("(")
        assertEquals("việt (", f.text)
    }

    @Test
    fun aLongPressAlternateCannotReplaceThePicksSpace() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        // The popup of a key held before the pick is released after it.
        assertEquals(false, c.swapLast("ẽ"))
        assertEquals("việt ", f.text)
    }

    @Test
    fun backspaceAfterAPickElsewhereIsAnOrdinaryBackspace() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        // The caret is now after another "việt ", further on; the report has not come yet.
        f.text = "x việt "
        c.backspace()
        assertEquals("x việt", f.text)
        assertEquals("backspace", f.events.last())
    }

    @Test
    fun backspaceAfterAPickWithTextSelectedLeavesItToTheApp() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        f.tellsCaret = false
        c.backspace()
        assertEquals("backspace", f.events.last())
    }

    @Test
    fun nextWordsTakeTheCapitalsShiftWillType() {
        val f = FakeField()
        val e = FakeEngine().apply { next = listOf("việt", "Anh") }
        val c = suggesting(f, e)
        typeAll(c, "tieng ")
        c.shift = Shift.Mode.ONCE
        assertEquals(listOf("Việt", "Anh"), c.suggestions)
        c.shift = Shift.Mode.LOCKED
        assertEquals(listOf("VIỆT", "ANH"), c.suggestions)
        c.shift = Shift.Mode.OFF
        assertEquals(listOf("việt", "Anh"), c.suggestions)
    }

    @Test
    fun aNextWordPickedUnderShiftIsWrittenWithItsCapital() {
        val f = FakeField()
        val e = FakeEngine().apply { next = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "tieng ")
        c.shift = Shift.Mode.ONCE
        assertEquals(true, c.pick("Việt"))
        assertEquals("tieng Việt ", f.text)
        // Backspace right after deletes only the pick's Space.
        c.backspace()
        assertEquals("tieng Việt", f.text)
    }

    @Test
    fun nextWordsThatMeetUnderShiftAreOfferedOnce() {
        val f = FakeField()
        val e = FakeEngine().apply { next = listOf("anh", "Anh", "em") }
        val c = suggesting(f, e)
        typeAll(c, "toi ")
        c.shift = Shift.Mode.ONCE
        assertEquals(listOf("Anh", "Em"), c.suggestions)
        assertEquals(true, c.pick("Em"))
        assertEquals("toi Em ", f.text)
    }

    @Test
    fun aWordBegunKeepsTheCaseItWasTypedIn() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vi")
        c.shift = Shift.Mode.ONCE
        assertEquals(listOf("việt"), c.suggestions)
    }

    @Test
    fun aNextWordIsPickedWhereTheEditorShowsTheSpaceAsNoBreak() {
        val f = FakeField().apply { noBreakAtEnd = true }
        val e = FakeEngine().apply { next = listOf("đi") }
        val c = suggesting(f, e)
        typeAll(c, "toi ")
        assertEquals(true, c.pick("đi"))
        assertEquals("toi đi ", f.text)
    }

    @Test
    fun theDoubleSpacePeriodWorksWhereTheEditorShowsNoBreakSpaces() {
        val f = FakeField().apply { noBreakAtEnd = true }
        val c = started(f)
        typeAll(c, "toi  ")
        assertEquals("toi. ", f.text)
    }

    @Test
    fun nextWordsEndAtASentenceBreak() {
        val f = FakeField()
        val e = FakeEngine().apply { next = listOf("đi") }
        val c = suggesting(f, e)
        typeAll(c, "toi ")
        assertEquals(listOf("đi"), c.suggestions)
        c.text(" ")
        assertEquals("toi. ", f.text)
        assertEquals(emptyList<String>(), c.suggestions)
    }

    @Test
    fun nextWordsEndAtEnter() {
        val f = FakeField()
        val e = FakeEngine().apply { next = listOf("đi") }
        val c = suggesting(f, e)
        typeAll(c, "toi ")
        assertEquals(true, c.enter())
        assertEquals(emptyList<String>(), c.suggestions)
    }

    @Test
    fun aPickTakesTheWordTappedWhereverTheListMovedIt() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt", "viết") }
        val c = suggesting(f, e)
        typeAll(c, "viee")
        // A key typed with another finger reorders the list while "việt" is being tapped.
        e.offered = listOf("viết", "việt")
        c.text("s")
        assertEquals(true, c.pick("việt"))
        assertEquals("việt ", f.text)
    }

    @Test
    fun aPickNeedsToKnowWhereTheCaretIs() {
        val f = FakeField("vie ")
        val e = FakeEngine().apply { offered = listOf("việt") }
        // An editor that did not say where the caret starts.
        val c = Composer(e, f).also { it.start(-1, true); it.suggesting = true }
        typeAll(c, "vie")
        assertEquals(false, c.pick("việt"))
        assertEquals("vie vie", f.text)
    }

    @Test
    fun aSpaceAfterAPickWhereTheCaretMovedIsAnOrdinarySpace() {
        val f = FakeField("abc ")
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        f.text = "abc"
        c.text(" ")
        assertEquals("abc ", f.text)
    }

    @Test
    fun aLateCaretReportDoesNotStopAPick() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        // The report for "vi" arrives after "e" was typed.
        c.selectionChanged(2, 2)
        assertEquals(true, c.pick("việt"))
        assertEquals("việt ", f.text)
    }

    @Test
    fun aLateCaretReportDoesNotStopATakeBack() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        // The report for "vie" arrives after the pick.
        c.selectionChanged(3, 3)
        c.backspace()
        assertEquals("việt", f.text)
        assertEquals(listOf("việt"), e.reopens)
    }

    @Test
    fun aClosingMarkAfterTheAppChangedThePickedWord() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        // The app replaced the word, keeping the caret where it was.
        f.text = "khác "
        c.text(",")
        assertEquals("khác ,", f.text)
    }

    @Test
    fun aNextWordPickAfterTheAppChangedTheSpace() {
        val f = FakeField()
        val e = FakeEngine().apply { next = listOf("đi") }
        val c = suggesting(f, e)
        typeAll(c, "toi ")
        f.text = "toi!"
        assertEquals(false, c.pick("đi"))
        assertEquals("toi!", f.text)
    }

    @Test
    fun aLongPressAlternateOfAClosingMarkPutsTheSpaceBack() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        c.text(".")
        assertEquals("việt. ", f.text)
        // A quote opens: typed on its own it keeps the Space, so as an alternate it does too.
        assertEquals(true, c.swapLast("\""))
        assertEquals("việt \"", f.text)
    }

    @Test
    fun aLongPressAlternateThatClosesKeepsTheSpaceAfterIt() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        c.text(".")
        assertEquals(true, c.swapLast("?"))
        assertEquals("việt? ", f.text)
        c.text(" ")
        assertEquals("việt? ", f.text)
    }

    @Test
    fun aLateReportDoesNotShiftWhereTheNextEditIsExpected() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie vi")
        // The report for "vi" comes now, after five more keys.
        c.selectionChanged(2, 2)
        c.text("e")
        // The caret goes back after the first "vie" and its report has not come yet.
        f.text = "vie"
        assertEquals(false, c.pick("việt"))
        assertEquals("vie", f.text)
    }

    @Test
    fun aLateReportBeforeAPickKeepsItsTakeBack() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.selectionChanged(2, 2)
        assertEquals(true, c.pick("việt"))
        c.backspace()
        assertEquals("việt", f.text)
        assertEquals(listOf("việt"), e.reopens)
    }

    @Test
    fun aNextWordPickAfterTheAppReplacedTheWord() {
        val f = FakeField()
        val e = FakeEngine().apply { next = listOf("đi") }
        val c = suggesting(f, e)
        typeAll(c, "toi ")
        f.text = "hoa "
        assertEquals(false, c.pick("đi"))
        assertEquals("hoa ", f.text)
    }

    @Test
    fun aLongPressAlternateAfterTheCaretMovedLeavesTheText() {
        val f = FakeField("abc ")
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        c.text(".")
        f.text = "abc"
        assertEquals(false, c.swapLast("\""))
        assertEquals("abc", f.text)
    }

    @Test
    fun aListReloadAfterAPickEndsTheDoubleSpacePeriod() {
        val f = FakeField("abc ")
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        c.engineReplaced()
        f.text = "abc"
        c.text(" ")
        assertEquals("abc ", f.text)
    }

    @Test
    fun aLongPressAlternateAfterTheAppRewroteThePickedWord() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        c.text(".")
        // Same length, same mark, other word.
        f.text = "ngôn."
        assertEquals(false, c.swapLast("\""))
        assertEquals("ngôn.", f.text)
    }

    @Test
    fun aListReloadKeepsALongPressThatIsNotAPicks() {
        val f = FakeField()
        val c = suggesting(f, FakeEngine())
        c.text("d")
        // The lists finish loading while "d" is held for its alternate.
        c.engineReplaced()
        assertEquals(true, c.swapLast("đ"))
        assertEquals("đ", f.text)
    }

    @Test
    fun aPickOutsideTheListDoesNothing() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        assertEquals(false, c.pick("viêm"))
        assertEquals("vie", f.text)
    }

    @Test
    fun backspaceRightAfterAPickDeletesOnlyItsSpace() {
        val f = FakeField("xin ")
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        c.backspace()
        assertEquals("xin việt", f.text)
        // The picked word is open again, to type on.
        assertEquals(listOf("việt"), e.reopens)
        typeAll(c, "s")
        assertEquals("xin việts", f.text)
    }

    @Test
    fun backspaceAfterAPickOffersTheWordTypedBeforeIt() {
        val f = FakeField("xin ")
        val e = FakeEngine().apply { offered = listOf("việt", "viết") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        c.backspace()
        assertEquals("xin việt", f.text)
        // A wrong pick is one tap from undone, as in Gboard. The word already written is not
        // offered again.
        assertEquals(listOf("vie", "viết"), c.suggestions)
    }

    @Test
    fun theWordTypedBeforeAPickedPhraseTakesThePlaceOfTheWholePhrase() {
        val f = FakeField("ở ")
        val e = FakeEngine().apply { offered = listOf("công", "công ty") }
        val c = suggesting(f, e)
        typeAll(c, "cong")
        assertTrue(c.pick("công ty"))
        c.backspace()
        assertEquals("ở công ty", f.text)
        assertTrue(c.pick("cong"))
        assertEquals("ở cong", f.text)
    }

    @Test
    fun aPhraseThatEndsWithTheWordTypedStillGivesItBack() {
        val f = FakeField("")
        val c = suggesting(f, FakeEngine().apply { offered = listOf("hè he") })
        typeAll(c, "he")
        assertTrue(c.pick("hè he"))
        c.backspace()
        assertEquals("he", c.suggestions.first())
        assertTrue(c.pick("he"))
        assertEquals("he", f.text)
    }

    @Test
    fun backspaceAfterAPickOffersTheOtherWordsOfferedWithIt() {
        val f = FakeField("xin ")
        // As the real engine, which offers nothing for a whole word opened again.
        val e = FakeEngine().apply {
            offered = listOf("việt", "viết", "viên")
            offeredFor = mapOf("việt" to emptyList())
        }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        c.backspace()
        assertEquals(listOf("vie", "viết", "viên"), c.suggestions)
    }

    @Test
    fun pickingAnotherWordAfterBackspacePicksItInPlaceOfTheFirstPick() {
        val f = FakeField("xin ")
        val e = FakeEngine().apply {
            offered = listOf("việt", "viết")
            offeredFor = mapOf("việt" to emptyList())
        }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        c.backspace()
        assertEquals(true, c.pick("viết"))
        assertEquals("xin viết ", f.text)
    }

    @Test
    fun pickingTheWordTypedBeforeAPickPutsItBackToTypeOn() {
        val f = FakeField("xin ")
        val e = FakeEngine().apply { offered = listOf("việt", "viết") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        c.backspace()
        assertEquals(true, c.pick("vie"))
        assertEquals("xin vie", f.text)
        assertEquals(listOf("việt", "viết"), c.suggestions)
        typeAll(c, "ej")
        assertEquals("xin việ", f.text)
    }

    @Test
    fun theWordTypedBeforeAPickGoesAfterAnotherKey() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        c.backspace()
        assertEquals("vie", c.suggestions.first())
        typeAll(c, "s")
        assertFalse("vie" in c.suggestions)
        c.backspace()
        assertFalse("vie" in c.suggestions)
    }

    @Test
    fun backspaceAfterANextWordPickOffersNothingTyped() {
        val f = FakeField()
        val e = FakeEngine().apply { next = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "tieng ")
        c.pick("việt")
        c.backspace()
        assertEquals("tieng việt", f.text)
        assertFalse("" in c.suggestions)
    }

    @Test
    fun backspaceAfterAPickAndAnotherKeyIsAnOrdinaryBackspace() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        typeAll(c, "a")
        c.backspace()
        assertEquals("việt ", f.text)
    }

    @Test
    fun backspaceAfterAPickLeavesAFieldThatChangedMeanwhileAlone() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        // The app rewrote the text without moving the caret report the keyboard expects.
        f.text = "việt!"
        c.backspace()
        assertEquals("việt", f.text)
    }

    @Test
    fun aClosingMarkRightAfterAPickMovesItsSpaceAfterIt() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        c.text(",")
        assertEquals("việt, ", f.text)
        // The Space typed out of habit is the one already there, as in Laban.
        typeAll(c, " aa")
        assertEquals("việt, â", f.text)
    }

    @Test
    fun theNextWordFollowsAMovedSpaceDirectly() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        c.text("?")
        typeAll(c, "aa")
        assertEquals("việt? â", f.text)
    }

    @Test
    fun onlyOneSpaceAfterAMovedSpaceIsTakenAsIt() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        c.text("!")
        c.text(" ")
        c.text(" ")
        assertEquals("việt!  ", f.text)
    }

    @Test
    fun marksTypedTogetherAfterAPickKeepTheSpaceAfterThemAll() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        typeAll(c, "?!")
        assertEquals("việt?! ", f.text)
        typeAll(c, " aa")
        assertEquals("việt?! â", f.text)
    }

    @Test
    fun anEllipsisTypedAfterAPickKeepsItsDotsTogether() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        typeAll(c, "...")
        assertEquals("việt... ", f.text)
    }

    @Test
    fun aClosingMarkAfterAPickInAnAddressFieldTakesThePlaceOfItsSpace() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = inAddressField(f, e).also { it.suggesting = true }
        typeAll(c, "vie")
        c.pick("việt")
        c.text(",")
        assertEquals("việt,", f.text)
        c.text(" ")
        assertEquals("việt, ", f.text)
    }

    @Test
    fun aSpaceAfterTheAppChangedAMovedSpaceIsTyped() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        c.text(",")
        // The app took the Space away, keeping the caret at the end.
        f.text = "việt,"
        c.text(" ")
        assertEquals("việt, ", f.text)
    }

    @Test
    fun aSpaceRightAfterAPickIsTheDoubleSpacePeriod() {
        val f = FakeField()
        val e = FakeEngine().apply { offered = listOf("việt") }
        val c = suggesting(f, e)
        typeAll(c, "vie")
        c.pick("việt")
        c.text(" ")
        assertEquals("việt. ", f.text)
    }

    @Test
    fun aTapPassesTheLettersNearItToTheEngine() {
        val e = FakeEngine()
        val c = started(FakeField("anh "), e)
        c.changing = true
        c.text("d")
        c.text("f", Touch("d", doubleArrayOf(0.6)))
        assertEquals(listOf(Triple('f', "d", listOf(0.6))), e.tapped)
    }

    @Test
    fun aBackspaceRightAfterSpaceReopensTheWordWhereWordsMayChange() {
        // The engine learns a word typed over from a word it was told the user took back.
        val f = FakeField("anh ")
        val e = FakeEngine()
        val c = started(f, e)
        c.changing = true
        "toi ".forEach { c.text(it.toString()) }
        c.backspace()
        assertEquals("anh toi", f.text)
        assertEquals(listOf("toi"), e.reopens)
        c.text("a")
        assertEquals("anh toia", f.text)
    }

    @Test
    fun aBackspaceAfterACorrectionGivesTheTypedWordBack() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        e.corrections["ohim"] = "phím"
        val c = started(f, e)
        c.changing = true
        "ohim ".forEach { c.text(it.toString()) }
        assertEquals("anh phím ", f.text)
        c.backspace()
        assertEquals("anh ohim", f.text)
        // The engine forgets a correction taken back from the word it corrected.
        assertEquals(listOf("ohim"), e.reopens)
    }

    @Test
    fun aCorrectionAfterAnUnreportedCaretMoveRewritesNothing() {
        val f = FakeField("draft ")
        val e = FakeEngine()
        e.corrections["ohim"] = "phím"
        val c = started(f, e)
        c.changing = true
        "ohim".forEach { c.text(it.toString()) }
        // The caret went back after "draft", unreported.
        f.text = "draft"
        c.text(" ")
        assertEquals("draft ", f.text)
    }

    @Test
    fun aTapAfterARefusedCorrectionIsNotTakenForOurOwnEdit() {
        val f = FakeField()
        val e = FakeEngine()
        e.corrections["ohim"] = "phím"
        val c = started(f, e)
        c.changing = true
        "ohim".forEach { c.text(it.toString()) }
        // Back after "o", unreported, so the correction is refused.
        f.text = "o"
        c.text(" ")
        c.text("a")
        assertEquals("o a", f.text)
        // A tap after the "h" that followed; its position is one our stale edits would report.
        f.text = "o ah"
        c.selectionChanged(4, 4)
        c.text("a")
        assertEquals("o aha", f.text)
    }

    @Test
    fun aCorrectionAtACaretNotYetKnownStillChecksTheWord() {
        val f = FakeField("draft ")
        val e = FakeEngine()
        e.corrections["ohim"] = "phím"
        // An editor that gave no caret at the start.
        val c = Composer(e, f).also { it.start(-1, vietnamese = true) }
        c.changing = true
        "ohim".forEach { c.text(it.toString()) }
        // Back after "draft", unreported.
        f.text = "draft"
        c.text(" ")
        assertEquals("draft ", f.text)
    }

    @Test
    fun aSwipedWordGoesWithTheSpacesAfterIt() {
        val f = FakeField("xin chào ")
        val c = started(f)
        c.deleteWord()
        assertEquals("xin ", f.text)
        assertEquals("replace(5,)", f.events.last())
    }

    @Test
    fun aSwipedWordBeingTypedIsDroppedNotFinished() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        e.finishes["kis"] = "kiss"
        val c = started(f, e)
        typeAll(c, "kis")
        f.events.clear()
        c.deleteWord()
        // Finishing it first would write the engine's last letter only to delete it.
        assertEquals(listOf("replace(3,)"), f.events)
        // The next letter starts a word of its own.
        c.text("s")
        assertEquals("anh s", f.text)
    }

    @Test
    fun aSwipeOverASelectionLeavesItToTheApp() {
        val f = FakeField("anh em")
        val c = started(f)
        f.selected = true
        f.events.clear()
        c.deleteWord()
        assertEquals(listOf("backspace"), f.events)
    }

    @Test
    fun heldWordsAfterTheFirstReadOnlyTheTextBeforeTheCaret() {
        val f = FakeField("anh đi học")
        val c = started(f)
        assertTrue(c.deleteWord())
        assertEquals(0, f.reads)
        assertTrue(c.deleteWord())
        assertEquals("the editor's full answer is asked once", 1, f.reads)
        assertEquals("anh ", f.text)
    }

    @Test
    fun aSelectionAfterAHeldWordIsLeftToTheApp() {
        val f = FakeField("anh em")
        val c = started(f)
        c.deleteWord()
        f.selected = true
        // Starting where the word left the caret, as a selection made forward from there.
        c.selectionChanged(4, 6)
        f.events.clear()
        c.deleteWord()
        assertEquals(listOf("backspace"), f.events)
    }

    @Test
    fun aSelectionNotYetReportedDuringAHoldIsLeftToTheApp() {
        val f = FakeField("anh em")
        val c = started(f)
        c.deleteWord()
        f.selected = true
        f.events.clear()
        c.deleteWord()
        assertEquals(listOf("backspace"), f.events)
    }

    @Test
    fun aHeldWordInAnEditorWithholdingTheShortReadStillGoes() {
        val f = FakeField("anh đi học")
        val c = started(f)
        c.deleteWord()
        f.withholds = true
        assertTrue(c.deleteWord())
        assertEquals("anh ", f.text)
    }

    @Test
    fun aHeldWordInAnEditorThatCannotSaySendsOnlyABackspace() {
        val f = FakeField("anh em")
        f.tellsCaret = false
        val c = started(f)
        f.events.clear()
        assertFalse(c.deleteWord())
        assertEquals(listOf("backspace"), f.events)
    }

    @Test
    fun aPasteGoesInAsCopiedWithoutTheEngine() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        e.corrections["ohim"] = "phím"
        val c = started(f, e)
        c.changing = true
        c.paste("ohim ")
        // Not corrected, so not learned either: the engine never saw it.
        assertEquals("anh ohim ", f.text)
        assertEquals("replace(0,ohim )", f.events.last())
    }

    @Test
    fun aPasteFinishesTheWordBeingTypedFirst() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        val c = started(f, e)
        typeAll(c, "vie")
        c.paste("12")
        // A fresh word: "e" does not reach back into "vie" across the pasted text.
        c.text("e")
        assertEquals("anh vie12e", f.text)
    }

    @Test
    fun aPasteInAFreshFieldStartsAFreshWordAfterIt() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        val c = started(f, e)
        c.paste("ca")
        // The pasted text is not read back as a word to continue: "r" does not make it "cả".
        c.text("r")
        assertEquals("anh car", f.text)
    }

    @Test
    fun aPasteOverASelectionWritesOnlyTheClip() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        e.finishes["kis"] = "kiss"
        val c = started(f, e)
        typeAll(c, "kis")
        // Text selected before the editor told the keyboard: finishing the word would write
        // its last letter into the selection.
        f.selected = true
        f.events.clear()
        c.paste("x")
        assertEquals(listOf("replace(0,x)"), f.events)
    }

    @Test
    fun aPasteAtAnUnknownCaretTakesItsOwnReport() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        val c = Composer(e, f).also { it.start(-1, true) }
        c.paste("ca")
        // The editor reports where the paste left the caret: not a move to read the text back from.
        c.selectionChanged(6, 6)
        c.text("r")
        assertEquals("anh car", f.text)
    }

    @Test
    fun aPasteAfterAnUnreportedCaretMoveFinishesNothingThere() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        e.finishes["kis"] = "kiss"
        val c = started(f, e)
        typeAll(c, "kis")
        // The caret moved back a letter and the editor has not said so yet.
        f.text = "anh ki"
        f.events.clear()
        c.paste("X")
        assertEquals(listOf("replace(0,X)"), f.events)
    }

    @Test
    fun aPasteWhereTheEditorCannotAnswerFinishesNothing() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        e.finishes["kis"] = "kiss"
        val c = started(f, e)
        typeAll(c, "kis")
        f.tellsCaret = false
        f.events.clear()
        c.paste("X")
        assertEquals(listOf("replace(0,X)"), f.events)
    }

    @Test
    fun aBackspaceAfterAPasteIsAnOrdinaryOne() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        val c = started(f, e)
        c.changing = true
        typeAll(c, "toi ")
        c.paste("abc")
        c.backspace()
        assertEquals("backspace", f.events.last())
        assertTrue(e.reopens.isEmpty())
    }

    @Test
    fun aPasteEndsTheTakeBack() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        fixedAtSpace(f, e).also { assertTrue(it.fix != null) }.paste("x")
        assertEquals("anh đón x", f.text)
    }

    @Test
    fun withChangesOffABackspaceAfterSpaceOnlyReadsTheWordBack() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        val c = started(f, e)
        "toi ".forEach { c.text(it.toString()) }
        c.backspace()
        c.text("a")
        assertEquals("anh toia", f.text)
        assertTrue(e.reopens.isEmpty())
    }

    /** "anh " and then "dfons " typed with changes on, which Space fixes to "đón". */
    private fun fixedAtSpace(f: FakeField, e: FakeEngine): Composer {
        e.fixes["dfons"] = "đón"
        val c = started(f, e)
        c.changing = true
        "dfons ".forEach { c.text(it.toString()) }
        return c
    }

    @Test
    fun aWordTheEngineFixesAtSpaceIsFixedInTheField() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        fixedAtSpace(f, e)
        assertTrue(e.changesOn)
        assertEquals("anh đón ", f.text)
    }

    @Test
    fun aWordIsFixedWhereTheEditorReportsTheCaretDuringTheEdit() {
        // An editor in the keyboard's own process (its settings' try field) reports the new
        // caret before the edit returns.
        val f = FakeField("anh ")
        val e = FakeEngine()
        e.fixes["dfons"] = "đón"
        val c = started(f, e)
        c.changing = true
        f.afterReplace = { c.selectionChanged(f.text.length, f.text.length) }
        "dfons ".forEach { c.text(it.toString()) }
        assertEquals("anh đón ", f.text)
    }

    @Test
    fun aChangeTheFieldCannotTakeIsReportedDropped() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        e.fixes["dfons"] = "đón"
        val c = started(f, e)
        c.changing = true
        typeAll(c, "dfons")
        // The editor stops saying where its caret is: the word cannot be checked.
        f.tellsCaret = false
        c.text(" ")
        assertEquals("anh dfons ", f.text)
        assertEquals(1, e.editsDropped)
    }

    @Test
    fun aChangeAtEnterIsReportedDropped() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        e.fixes["dfons"] = "đón"
        val c = started(f, e)
        c.changing = true
        typeAll(c, "dfons")
        assertTrue(c.enter())
        assertEquals("anh dfons", f.text)
        assertEquals(1, e.editsDropped)
    }

    @Test
    fun aKeyTypedAfterTheSpaceMovesBackAsTheNextWordEnds() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        e.spaceSlips["nguoif" to "wddi"] = "người" to "đi"
        val c = started(f, e)
        typeAll(c, "nguoif wddi ")
        assertEquals("anh người đi ", f.text)
        assertEquals(0, e.editsDropped)
        c.text("x")
        assertEquals("anh người đi x", f.text)
    }

    @Test
    fun aKeyMovedBackAtOnceIsShownAtOnce() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        e.keysBack["truowc"] = Triple("s", "trước", false)
        val c = started(f, e)
        typeAll(c, "truowc s")
        assertEquals("anh trước ", f.text)
        typeAll(c, "ddi ")
        assertEquals("anh trước ddi ", f.text)
    }

    @Test
    fun aKeyMovedBackAtOnceMayStartTheNextWordToo() {
        val f = FakeField()
        val e = FakeEngine()
        // The fake shows "hieeu" as "hiêu".
        e.keysBack["hiêu"] = Triple("r", "hiểu", true)
        val c = started(f, e)
        typeAll(c, "hieeu r")
        assertEquals("hiểu ", f.text)
        typeAll(c, "ooif ")
        assertEquals("hiểu rooif ", f.text)
        // Backspace leaves the key with the word before. The fake writes words as keyed; the
        // core gives "hiểu rồi " and then "hiểu ồi ", and this class only applies its texts.
        c.backspace()
        assertEquals("hiểu ooif ", f.text)
    }

    @Test
    fun aMoveIsDroppedWhereTheWordBeforeIsNoLongerThere() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        e.spaceSlips["nguoif" to "wddi"] = "người" to "đi"
        val c = started(f, e)
        typeAll(c, "nguoif w")
        // The app rewrote the word before behind the keyboard's back.
        f.text = "anh nguoi w"
        typeAll(c, "ddi ")
        assertEquals("anh nguoi wddi ", f.text)
        assertEquals(1, e.editsDropped)
    }

    @Test
    fun backspaceRightAfterAMovePutsTheWordsBack() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        e.spaceSlips["nguoif" to "wddi"] = "người" to "đi"
        val c = started(f, e)
        typeAll(c, "nguoif wddi ")
        c.backspace()
        assertEquals("anh nguoif wddi ", f.text)
        // Put back once, a second Backspace deletes as usual.
        c.backspace()
        assertEquals("anh nguoif wddi", f.text)
    }

    @Test
    fun backspaceRightAfterAKeyMovedAtOnceGivesItBack() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        e.keysBack["truowc"] = Triple("s", "trước", false)
        val c = started(f, e)
        typeAll(c, "truowc s")
        c.backspace()
        assertEquals("anh truowc s", f.text)
        assertEquals("s", e.preedit())
        typeAll(c, "ddi ")
        assertEquals("anh truowc sddi ", f.text)
    }

    @Test
    fun backspaceAfterAMoveTheFieldNoLongerShowsTakesNothingBack() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        e.spaceSlips["nguoif" to "wddi"] = "người" to "đi"
        val c = started(f, e)
        typeAll(c, "nguoif wddi ")
        f.text = "anh người đi"
        c.backspace()
        assertEquals("anh người đ", f.text)
    }

    @Test
    fun backspaceLaterDeletesAsUsual() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        e.spaceSlips["nguoif" to "wddi"] = "người" to "đi"
        val c = started(f, e)
        typeAll(c, "nguoif wddi x")
        c.backspace()
        assertEquals("anh người đi ", f.text)
    }

    @Test
    fun anAppliedChangeIsNotReportedDropped() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        fixedAtSpace(f, e)
        assertEquals("anh đón ", f.text)
        assertEquals(0, e.editsDropped)
    }

    @Test
    fun backspaceRightAfterAFixBringsTheWordAsTypedBack() {
        val f = FakeField("anh ")
        val c = fixedAtSpace(f, FakeEngine())
        c.backspace()
        assertEquals("anh dfons", f.text)
        // Open to type on, as the word it was.
        c.text("x")
        assertEquals("anh dfonsx", f.text)
    }

    @Test
    fun backspaceAfterAnotherKeyIsAnOrdinaryBackspace() {
        val f = FakeField("anh ")
        val c = fixedAtSpace(f, FakeEngine())
        c.text("e")
        c.backspace()
        assertEquals("anh đón ", f.text)
    }

    @Test
    fun aFixIsNotTakenBackOnceTheFieldChangedUnderIt() {
        val f = FakeField("anh ")
        val c = fixedAtSpace(f, FakeEngine())
        // The app put text after the fix that this class did not write.
        f.text += "!"
        c.backspace()
        assertEquals("anh đón ", f.text)
    }

    @Test
    fun aFixIsOfferedAsTheWordAsTyped() {
        val e = FakeEngine()
        e.fixes["dfons"] = "đón"
        val c = started(FakeField("anh "), e)
        c.changing = true
        val seen = mutableListOf<String?>()
        c.onFix = { seen += it?.let { f -> "${f.typed}>${f.made}" } }
        "dfons ".forEach { c.text(it.toString()) }
        assertEquals("dfons>đón", seen.last())
        c.text("e")
        assertNull(c.fix)
        assertEquals(null, seen.last())
    }

    private fun offeredAfterNghe(f: FakeField, e: FakeEngine): Composer {
        e.slipOffers["dan" to "nghe"] = "dang"
        val c = started(f, e)
        c.changing = true
        "dan nghe ".forEach { c.text(it.toString()) }
        return c
    }

    @Test
    fun theWordAfterASlipOffersItsFixAndTakingItMakesIt() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        val seen = mutableListOf<String?>()
        val c = started(f, e)
        c.onOffer = { seen += it?.let { o -> "${o.was}>${o.made}" } }
        e.slipOffers["dan" to "nghe"] = "dang"
        c.changing = true
        "dan nghe ".forEach { c.text(it.toString()) }
        assertEquals("offered, not made", "anh dan nghe ", f.text)
        assertEquals("dan>dang", seen.last())
        assertTrue(c.takeOffer(c.offer!!))
        assertEquals("anh dang nghe ", f.text)
        assertNull(c.offer)
        assertEquals(1, e.offersTaken)
        c.text("e")
        assertEquals("anh dang nghe e", f.text)
    }

    @Test
    fun anOfferEndsWithTheNextKey() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        val c = offeredAfterNghe(f, e)
        val made = c.offer!!
        c.text("e")
        assertNull(c.offer)
        assertFalse(c.takeOffer(made))
        assertEquals("anh dan nghe e", f.text)
        assertEquals(0, e.offersTaken)
    }

    @Test
    fun anOfferIsNotTakenWhereTheFieldChanged() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        val c = offeredAfterNghe(f, e)
        // The app put text after the words that this class did not write.
        f.text += "!"
        assertFalse(c.takeOffer(c.offer!!))
        assertEquals("anh dan nghe !", f.text)
        assertEquals(0, e.offersTaken)
        assertNull(c.offer)
    }

    @Test
    fun anOfferIsNoLongerOfferedOnceTheCaretMoved() {
        val f = FakeField("anh ")
        val c = offeredAfterNghe(f, FakeEngine())
        val made = c.offer!!
        c.selectionChanged(2, 2)
        assertNull(c.offer)
        assertFalse(c.takeOffer(made))
    }

    private fun choicesAfterNuwaz(f: FakeField, e: FakeEngine): Composer {
        e.slipChoiceWords["nuwaz"] = listOf("nữa", "hứa")
        val c = started(f, e)
        c.changing = true
        c.suggesting = true
        "nuwaz ".forEach { c.text(it.toString()) }
        return c
    }

    @Test
    fun aSlipTooCloseToCallOffersItsWordsAndAPickMakesOne() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        val c = choicesAfterNuwaz(f, e)
        assertEquals("offered, not made", "anh nuwaz ", f.text)
        assertEquals(listOf("nữa", "hứa"), c.suggestions.take(2))
        assertTrue(c.pick("hứa"))
        assertEquals("anh hứa ", f.text)
        assertEquals(1, e.choicesTaken)
        assertFalse("taken, the words are offered no more", "nữa" in c.suggestions)
        c.text("e")
        assertEquals("anh hứa e", f.text)
    }

    @Test
    fun aNextWordCanBePickedAfterASlipChoice() {
        val f = FakeField("anh ")
        val e = FakeEngine().apply { next = listOf("đi") }
        val c = choicesAfterNuwaz(f, e)
        assertTrue(c.pick("nữa"))
        assertEquals(listOf("đi"), c.suggestions)
        assertTrue(c.pick("đi"))
        assertEquals("anh nữa đi ", f.text)
    }

    @Test
    fun aSpaceAfterASlipChoiceMakesAPeriod() {
        val f = FakeField("anh ")
        val c = choicesAfterNuwaz(f, FakeEngine())
        assertTrue(c.pick("nữa"))
        c.text(" ")
        assertEquals("anh nữa. ", f.text)
    }

    @Test
    fun aNextWordCanBePickedAfterATakenOffer() {
        val f = FakeField("anh ")
        val e = FakeEngine().apply { next = listOf("đi") }
        val c = offeredAfterNghe(f, e)
        c.suggesting = true
        assertTrue(c.takeOffer(c.offer!!))
        assertEquals(listOf("đi"), c.suggestions)
        assertTrue(c.pick("đi"))
        assertEquals("anh dang nghe đi ", f.text)
    }

    @Test
    fun slipChoicesEndWithTheNextKey() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        val c = choicesAfterNuwaz(f, e)
        c.text("e")
        assertFalse("nữa" in c.suggestions)
        assertFalse(c.pick("nữa"))
        assertEquals("anh nuwaz e", f.text)
        assertEquals(0, e.choicesTaken)
    }

    @Test
    fun aSlipChoiceEndedByAForwardedKeyIsTaken() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        e.slipChoiceWords["nuwaz"] = listOf("nữa", "hứa")
        val c = started(f, e)
        c.changing = true
        c.suggesting = true
        "nuwaz…".forEach { c.text(it.toString()) }
        assertEquals("anh nuwaz…", f.text)
        assertTrue(c.pick("nữa"))
        assertEquals("anh nữa…", f.text)
        assertEquals(1, e.choicesTaken)
    }

    @Test
    fun aSlipChoiceIsNotTakenWhereTheFieldChanged() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        val c = choicesAfterNuwaz(f, e)
        // The app put text after the word that this class did not write.
        f.text += "!"
        assertFalse(c.pick("nữa"))
        assertEquals("anh nuwaz !", f.text)
        assertEquals(0, e.choicesTaken)
    }

    @Test
    fun theStripTakesAFixBackAndEndsTheWordAgain() {
        val f = FakeField("anh ")
        val c = fixedAtSpace(f, FakeEngine())
        val back = mutableListOf<String>()
        c.onTakenBack = { back += it }
        val made = c.fix!!
        assertTrue(c.takeBack(made))
        assertEquals("anh dfons ", f.text)
        assertNull(c.fix)
        assertEquals(listOf("dfons"), back)
        // Done: a second tap or a Backspace does not undo anything more.
        assertFalse(c.takeBack(made))
        c.text("e")
        assertEquals("anh dfons e", f.text)
    }

    @Test
    fun backspaceTakingAFixBackSaysSo() {
        val f = FakeField("anh ")
        val c = fixedAtSpace(f, FakeEngine())
        val back = mutableListOf<String>()
        c.onTakenBack = { back += it }
        c.backspace()
        assertEquals(listOf("dfons"), back)
        assertNull(c.fix)
    }

    @Test
    fun aFixIsNoLongerOfferedOnceTheCaretMoved() {
        val f = FakeField("anh ")
        val c = fixedAtSpace(f, FakeEngine())
        val made = c.fix!!
        c.selectionChanged(2, 2)
        assertNull(c.fix)
        assertFalse(c.takeBack(made))
        assertEquals("anh đón ", f.text)
    }

    @Test
    fun aFixIsNoLongerOfferedInTheNextField() {
        val f = FakeField("anh ")
        val c = fixedAtSpace(f, FakeEngine())
        val made = c.fix!!
        c.leave()
        assertNull(c.fix)
        assertFalse(c.takeBack(made))
    }

    @Test
    fun aFixOfTheLettersIsASlipUntilTheNextKey() {
        val e = FakeEngine()
        val c = fixedAtSpace(FakeField("anh "), e)
        assertTrue(c.slipFixed)
        c.text("e")
        assertFalse(c.slipFixed)
    }

    @Test
    fun marksAddedToTheRightLettersAreNoSlip() {
        val e = FakeEngine()
        e.fixes["di"] = "đi"
        val c = started(FakeField(), e)
        c.changing = true
        typeAll(c, "di ")
        assertEquals("đi", c.fix?.made)
        assertFalse(c.slipFixed)
    }

    @Test
    fun aStrayKeyDroppedAndAKeyMovedAcrossASpaceAreSlips() {
        val c = started(FakeField())
        typeAll(c, "vieeq ")
        assertTrue(c.slipFixed)
        val e = FakeEngine()
        e.spaceSlips["nguoif" to "wddi"] = "người" to "đi"
        val moved = started(FakeField("anh "), e)
        typeAll(moved, "nguoif wddi ")
        assertTrue(moved.slipFixed)
    }

    @Test
    fun aWordEndedByAMarkComesBackWithTheMark() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        e.fixes["dfons"] = "đón"
        val c = started(f, e)
        c.changing = true
        "dfons.".forEach { c.text(it.toString()) }
        assertEquals("anh đón.", f.text)
        assertEquals("dfons", c.fix?.typed)
        assertTrue(c.takeBack(c.fix!!))
        assertEquals("anh dfons.", f.text)
    }

    @Test
    fun aChangeTheEngineCannotTakeBackIsStillTakenBack() {
        val f = FakeField("anh ")
        val e = FakeEngine().apply { undoes = false }
        val c = fixedAtSpace(f, e)
        assertTrue(c.takeBack(c.fix!!))
        assertEquals("anh dfons ", f.text)
    }

    @Test
    fun backspaceTakesBackAChangeTheEngineCannot() {
        val f = FakeField("anh ")
        val e = FakeEngine().apply { undoes = false }
        val c = fixedAtSpace(f, e)
        c.backspace()
        assertEquals("anh dfons", f.text)
    }

    @Test
    fun aChangeIsNotWrittenWhereTheCaretNoLongerIs() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        e.fixes["dfons"] = "đón"
        val c = started(f, e)
        c.changing = true
        "dfons".forEach { c.text(it.toString()) }
        // The app put text in before the word; its caret report has not come yet.
        f.text = "xin " + f.text
        c.text(" ")
        assertNull(c.fix)
        assertFalse(f.text.contains("đón"))
    }

    @Test
    fun aHeldButtonDoesNotTakeBackALaterChange() {
        val f = FakeField("anh ")
        val c = fixedAtSpace(f, FakeEngine())
        val held = c.fix!!
        // The same word typed and changed again while the button is held.
        "dfons ".forEach { c.text(it.toString()) }
        assertFalse(c.takeBack(held))
        assertEquals("anh đón đón ", f.text)
    }

    @Test
    fun aChangeIsNotWrittenWhileTheCaretIsNotKnown() {
        val f = FakeField("anh ")
        val e = FakeEngine()
        e.fixes["dfons"] = "đón"
        val c = Composer(e, f)
        // The editor gave no caret at the start: the same word elsewhere could pass for this one.
        c.start(-1, vietnamese = true)
        c.changing = true
        "dfons ".forEach { c.text(it.toString()) }
        assertEquals("anh dfons ", f.text)
        assertNull(c.fix)
    }

    @Test
    fun aNewEngineEndsTheOffer() {
        val f = FakeField("anh ")
        val c = fixedAtSpace(f, FakeEngine())
        c.engineReplaced()
        assertNull(c.fix)
    }

    @Test
    fun aSpaceAfterATakenBackSpaceIsTheDoubleSpacePeriod() {
        val f = FakeField("anh ")
        val c = fixedAtSpace(f, FakeEngine())
        assertTrue(c.takeBack(c.fix!!))
        c.text(" ")
        assertEquals("anh dfons. ", f.text)
    }

    @Test
    fun touchesAreNotPassedOnWhereWordsDoNotChange() {
        val e = FakeEngine()
        val c = started(FakeField("anh "), e)
        c.text("f", Touch("d", doubleArrayOf(0.6)))
        assertTrue(e.tapped.isEmpty())
    }

    @Test
    fun switchingToEnglishTypesPlainAfterTheWord() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "vieejt")
        c.switchTo(vietnamese = false)
        typeAll(c, " aas dd")
        assertEquals("việt aas dd", f.text)
    }

    @Test
    fun switchingToEnglishMidWordKeepsWhatShows() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "viee")
        c.switchTo(vietnamese = false)
        // In Telex j is the dot below; after the switch it is a letter.
        typeAll(c, "j")
        assertEquals("viêj", f.text)
    }

    @Test
    fun switchingToVietnameseTypesMarksAgain() {
        val f = FakeField()
        val c = started(f, vietnamese = false)
        typeAll(c, "aas ")
        c.switchTo(vietnamese = true)
        typeAll(c, "vieejt")
        assertEquals("aas việt", f.text)
    }

    @Test
    fun switchingFinishesTheWordWithoutRewritingIt() {
        // The caret may have moved unreported: finishing through the engine could write elsewhere.
        val f = FakeField()
        val e = FakeEngine().apply { finishes["ban"] = "bán" }
        val c = started(f, e)
        typeAll(c, "ban")
        c.switchTo(vietnamese = false)
        assertEquals("ban", f.text)
    }

    @Test
    fun anAlternateInEnglishChecksTheKeyIsStillThere() {
        val f = FakeField()
        val c = started(f)
        c.switchTo(vietnamese = false)
        typeAll(c, "abc d")
        // The editor changed the text before the long press chose its alternate.
        f.text = "abc x"
        c.swapLast("đ")
        assertEquals("abc x", f.text)
    }

    @Test
    fun anEmojiIsOfferedForTheWordTypedOrJustEnded() {
        val f = FakeField("Hôm nay ")
        val c = started(f)
        var refreshed = 0
        c.onRefreshed = { refreshed++ }
        typeAll(c, "vui")
        assertEquals(EmojiWord("vui", typing = true), c.emojiWord())
        c.text(" ")
        assertEquals(EmojiWord("vui", typing = false), c.emojiWord())
        assertTrue(refreshed >= 4)
        c.text("a")
        assertEquals(EmojiWord("a", typing = true), c.emojiWord())
        typeAll(c, ". ")
        // A mark ends the word: the Space after it ends no word.
        assertNull(c.emojiWord())
    }

    @Test
    fun anEmojiTakesThePlaceOfTheWordAndBackspaceGivesItBack() {
        val f = FakeField("Hôm nay ")
        val c = started(f)
        typeAll(c, "vui")
        assertTrue(c.swapWord("😄"))
        assertEquals("Hôm nay 😄", f.text)
        assertNull(c.emojiWord())
        c.backspace()
        assertEquals("Hôm nay vui", f.text)
        assertEquals(EmojiWord("vui", typing = true), c.emojiWord())
        // The word is open again: typing goes on with it.
        c.text("a")
        assertEquals("Hôm nay vuia", f.text)
    }

    @Test
    fun aKeyAfterTheEmojiKeepsIt() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "vui")
        assertTrue(c.swapWord("😄"))
        c.text(" ")
        c.backspace()
        assertEquals("😄", f.text)
        c.backspace()
        // An ordinary Backspace now: the app deletes the emoji.
        assertEquals("backspace", f.events.last())
    }

    @Test
    fun anEmojiTheFieldRefusesLeavesTheWord() {
        val f = FakeField()
        f.maxLength = 1
        val c = started(f)
        c.text("a")
        assertFalse(c.swapWord("🅰️"))
        assertEquals("a", f.text)
        // The word is open again, the caret where it was.
        assertEquals(EmojiWord("a", typing = true), c.emojiWord())
        c.backspace()
        assertEquals("", f.text)
    }

    @Test
    fun anEmojiTheFieldKeepsOnlyTheStartOfLeavesTheWord() {
        val f = FakeField()
        f.maxLength = 1
        val c = started(f)
        c.text("x")
        // ✖️ is ✖ and a variation selector: the limit keeps ✖ alone.
        assertFalse(c.swapWord("✖️"))
        assertEquals("x", f.text)
        assertEquals(EmojiWord("x", typing = true), c.emojiWord())
        // The caret moved to where the whole emoji would have left it: a move by the user, not
        // a late report of the swap, so the word is not typed on there.
        f.maxLength = Int.MAX_VALUE
        f.text = "x "
        c.selectionChanged(2, 2)
        assertNull(c.emojiWord())
    }

    @Test
    fun aRefusedEmojiKeepsWaitingForEarlierReports() {
        val f = FakeField()
        val c = started(f)
        c.paste("A ")
        typeAll(c, "vui")
        f.refuses = "😄"
        assertFalse(c.swapWord("😄"))
        assertEquals("A vui", f.text)
        // The paste's report, late: still one of ours, not the user moving the caret.
        c.selectionChanged(2, 2)
        assertEquals(EmojiWord("vui", typing = true), c.emojiWord())
    }

    @Test
    fun aSwapTheFieldCannotReportOrMovedOnIsNotUndone() {
        val silent = FakeField()
        val c = started(silent)
        typeAll(c, "vui")
        silent.afterReplace = { silent.tellsCaret = false }
        assertTrue(c.swapWord("😄"))
        assertEquals("😄", silent.text)
        val moved = FakeField()
        val d = started(moved)
        typeAll(d, "vui")
        // Text selected before the check: nothing is written over it.
        moved.afterReplace = { moved.selected = true }
        assertFalse(d.swapWord("😄"))
        assertEquals("😄", moved.text)
        assertNull(d.emojiWord())
    }

    @Test
    fun anEmojiAfterTheWordOnlyWhereTheWordStillEnds() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "vui ")
        assertTrue(c.appendEmoji("vui", "😄"))
        assertEquals("vui 😄", f.text)
        typeAll(c, " buồn ")
        // The caret moved on, unreported yet: nothing is written there.
        f.text += "x"
        assertFalse(c.appendEmoji("buồn", "😢"))
        assertFalse(c.appendEmoji("vui", "😢"))
        assertEquals("vui 😄 buồn x", f.text)
    }

    @Test
    fun noEmojiInAnAddress() {
        val f = FakeField()
        val c = inAddressField(f)
        typeAll(c, "vui")
        assertNull(c.emojiWord())
        assertFalse(c.swapWord("😄"))
        assertEquals("vui", f.text)
    }

    @Test
    fun hidingTheKeyboardEndsTheTakeBack() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "vui")
        assertTrue(c.swapWord("😄"))
        c.leave()
        c.backspace()
        assertTrue(f.text != "vui")
    }

    @Test
    fun noWordNoSwap() {
        val f = FakeField()
        val c = started(f)
        typeAll(c, "vui ")
        assertFalse(c.swapWord("😄"))
        assertEquals("vui ", f.text)
        val plain = started(FakeField(), vietnamese = false)
        typeAll(plain, "vui")
        assertFalse(plain.swapWord("😄"))
        assertNull(plain.emojiWord())
    }

    @Test
    fun aCaretPlaceNeverReportedDoesNotHideALaterMove() {
        var now = 0L
        val f = MovableField("")
        val c = Composer(FakeEngine(), f) { now }.also { it.start(0, true) }
        c.paste("ABC ")
        c.text("a")
        // The editor sent no report for either edit. Later the user taps between the space and
        // "a": a report for a place the paste once passed, but not the paste's.
        now += 1500
        f.caret = 4
        c.selectionChanged(4, 4)
        c.text("a")
        assertEquals("ABC aa", f.text)
    }

    @Test
    fun aLateReportOfOurOwnIsStillOurs() {
        var now = 0L
        val f = MovableField("")
        val c = Composer(FakeEngine(), f) { now }.also { it.start(0, true) }
        c.paste("ABC ")
        c.text("a")
        // The paste's report arrives after the key, as it does in a busy app.
        now += 40
        c.selectionChanged(4, 4)
        c.text("a")
        assertEquals("ABC â", f.text)
    }

    @Test
    fun reportsLateBySecondsKeepThePaste() {
        var now = 0L
        val f = MovableField("")
        val c = Composer(FakeEngine(), f) { now }.also { it.start(0, true) }
        typeAll(c, "a ")
        c.paste("ca")
        // A stalled app: every report comes in order, long after.
        now += 1500
        for (at in listOf(1, 2, 4)) c.selectionChanged(at, at)
        c.text("r")
        assertEquals("a car", f.text)
    }

    @Test
    fun aPlaceQueuedAgainDoesNotHideAMoveToItsOldQueueing() {
        var now = 0L
        val f = MovableField("")
        val c = Composer(FakeEngine(), f) { now }.also { it.start(0, true) }
        c.paste("ABC ")
        c.text("a")
        now += 1500
        // Typed again with no report: 4 and 5 are queued twice, the first time long ago.
        c.backspace()
        c.text("a")
        f.caret = 4
        c.selectionChanged(4, 4)
        c.text("a")
        assertEquals("ABC aa", f.text)
    }

    @Test
    fun aStalledAppIsAskedOnceForItsLateReports() {
        var now = 0L
        val f = MovableField("")
        val c = Composer(FakeEngine(), f) { now }.also { it.start(0, true) }
        typeAll(c, "abcd")
        now += 1500
        val before = f.reads
        for (at in 1..4) c.selectionChanged(at, at)
        // One answer that the caret is where the keys left it covers the reports queued before it.
        assertEquals(1, f.reads - before)
        c.text("e")
        assertEquals("abcde", f.text)
    }

    @Test
    fun aBacklogSpreadByTheKeyboardsOwnWorkIsAskedAboutOnce() {
        var now = 0L
        val f = MovableField("")
        val c = Composer(FakeEngine(), f) { now }.also { it.start(0, true) }
        typeAll(c, "abc")
        now += 1500
        val before = f.reads
        c.selectionChanged(1, 1)
        // The keyboard's own work after each report (the capitals read) spaces the backlog out.
        now += 150
        c.selectionChanged(2, 2)
        now += 150
        c.selectionChanged(3, 3)
        assertEquals(1, f.reads - before)
    }

    @Test
    fun anAnswerVouchesOnlyForTheReportsThatCameWithIt() {
        var now = 0L
        val f = MovableField("")
        val c = Composer(FakeEngine(), f) { now }.also { it.start(0, true) }
        c.paste("ABC")
        typeAll(c, " a")
        now += 1500
        // A late report, and the editor says the caret is where the keys left it.
        c.selectionChanged(3, 3)
        // Later, a tap on a place a skipped report would have named.
        now += 400
        f.caret = 4
        c.selectionChanged(4, 4)
        c.text("a")
        assertEquals("ABC aa", f.text)
    }

    @Test
    fun reportsLateBySecondsKeepTheKeysTyped() {
        var now = 0L
        val g = MovableField("")
        val d = Composer(FakeEngine(), g) { now }.also { it.start(0, true) }
        typeAll(d, "kiss")
        now += 1500
        for (at in listOf(1, 2, 3)) d.selectionChanged(at, at)
        d.text(" ")
        assertEquals("kiss ", g.text)
    }

    @Test
    fun aKeyBetweenLateReportsKeepsItsAlternate() {
        var now = 0L
        val h = MovableField("")
        val e = Composer(FakeEngine(), h) { now }.also { it.start(0, true) }
        typeAll(e, "ca")
        now += 1500
        e.selectionChanged(1, 1)
        e.text("r")
        assertTrue(e.swapLast("4"))
        assertEquals("ca4", h.text)
    }

    @Test
    fun aReportOfWhereOurEditsLeftTheCaretIsOursHoweverLate() {
        var now = 0L
        val f = MovableField("")
        val c = Composer(FakeEngine(), f) { now }.also { it.start(0, true) }
        c.paste("ABC ")
        c.text("a")
        // An app stalled for seconds: the caret is where the key left it all the same.
        now += 5000
        c.selectionChanged(5, 5)
        c.text("a")
        assertEquals("ABC â", f.text)
    }

    @Test
    fun aSpaceAfterAFilledNameNeitherCorrectsNorFinishesIt() {
        val f = FakeField()
        val e = FakeEngine()
        e.corrections["minhanh"] = "minh anh"
        val c = started(f, e)
        f.text = "minhanh"
        c.filledTo = 7
        c.selectionChanged(7, 7)
        c.text(" ")
        assertEquals("minhanh ", f.text)
        assertEquals(emptyList<String>(), e.rebuilds)
    }

    @Test
    fun aKeyAfterAFilledNamePutsNoMarkOnIt() {
        val f = FakeField()
        val c = started(f)
        f.text = "minhca"
        c.filledTo = 6
        c.selectionChanged(6, 6)
        c.text("r")
        assertEquals("minhcar", f.text)
    }

    @Test
    fun aWordTypedAfterAFilledNameTakesMarksAgain() {
        val f = MovableField("minhanh viê xin")
        val c = Composer(FakeEngine(), f)
        c.start(f.caret, vietnamese = true)
        c.filledTo = 7
        f.caret = 11
        c.selectionChanged(11, 11)
        c.text("j")
        assertEquals("minhanh việ xin", f.text)
    }

    @Test
    fun withoutWordsTheStripStaysEmptyAndTheEngineIsNotAsked() {
        val e = FakeEngine().apply { offered = listOf("việt", "viết") }
        val c = suggesting(FakeField(), e)
        typeAll(c, "vie")
        c.offersWords = false
        assertEquals(emptyList<String>(), c.suggestions)
        val asked = e.asks
        typeAll(c, "t")
        assertEquals(asked, e.asks)
        c.offersWords = true
        assertEquals(listOf("việt", "viết"), c.suggestions)
    }

    @Test
    fun withoutWordsASlipsFixIsNotOffered() {
        val e = FakeEngine()
        e.slipOffers["dan" to "nghe"] = "dang"
        val c = started(FakeField(), e)
        c.offersWords = false
        c.changing = true
        "dan nghe ".forEach { c.text(it.toString()) }
        assertNull(c.offer)
    }

    @Test
    fun theEngineIsToldWhatStandsBeforeAWordAfterAMoveAndAtACapitalisedWordsEnd() {
        val field = FakeField("anh ")
        val engine = FakeEngine()
        val c = started(field, engine)
        typeAll(c, "Vu, vu ")
        assertEquals("at the first key in the field, then at the comma", listOf("anh ", "anh "), engine.notes)
        typeAll(c, "Vu")
        assertEquals("not where a word begins", 2, engine.notes.size)
    }

    @Test
    fun endingTheWordLeavesItAsShownAndTheNextLetterStartsAfresh() {
        val f = FakeField("anh ")
        val c = started(f)
        typeAll(c, "vie")
        c.endWord()
        assertEquals("anh vie", f.text)
        assertFalse(c.slipFixed)
        f.text += "\t"
        c.text("a")
        assertEquals("anh vie\ta", f.text)
    }
}
