package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class BianField(var text: String = "") : Field {
    /** The caret, when not at the end. */
    var caret: Int? = null

    /** False for an editor that takes edits and tells nothing. */
    var answers = true

    override fun beforeCaret(length: Int): BeforeCaret? {
        val at = caret ?: text.length
        return if (answers) BeforeCaret(at, text.take(at).takeLast(length)) else null
    }
    override fun textBeforeCursor(length: Int): CharSequence = text.takeLast(length)
    override fun replace(delete: Int, text: String) {
        this.text = this.text.dropLast(delete) + text
    }
    override fun sendBackspace() {
        text = text.dropLast(1)
    }
}

/**
 * The bridge's answers for the few words typed here, as core-jni's tests show the real engine
 * gives them: a tone key commits the word and its Space, and a mark after it takes the Space back.
 */
private class BianEngine : WordEngine {
    override val bian = true
    private val words = mapOf("vvtj" to "việt", "nam" to "nam", "noks" to "noks", "yes" to "é", "k" to "không")
    private val shown = mapOf("v" to "v", "vv" to "via", "vvt" to "viêt", "k" to "kh", "ye" to "e")
    private var keys = ""
    private var commit = ""
    private var change: Pair<String, String>? = null

    /** The word just ended with a Space not settled yet, and its keys. */
    private var open: Pair<String, String>? = null

    /** The word before the one being typed, open again once its letters are gone. */
    private var under: Pair<String, String>? = null

    /** The keys and the word [reset] set aside. */
    private var aside: Pair<String, Pair<String, String>?>? = null

    override fun newField() = reset()
    override fun resume(): Boolean {
        val (keys, open) = aside ?: return false
        this.keys = keys
        this.open = open
        aside = null
        return true
    }
    override fun keyLabels() = KeyLabels(mapOf('g' to "ng", 'c' to "c"), emptyMap())
    override fun reset() {
        if (keys.isNotEmpty() || open != null) aside = keys to open
        keys = ""
        commit = ""
        change = null
        open = null
        under = null
        raw = false
    }

    override fun key(codePoint: Int): Boolean {
        val c = codePoint.toChar()
        aside = null
        commit = ""
        change = null
        if (raw) {
            if (c.isLetter()) {
                keys += c
            } else {
                commit = "$keys$c"
                keys = ""
                raw = false
            }
            return true
        }
        val was = open
        when {
            c == ' ' && keys.isEmpty() -> when {
                was == null -> return false
                was.first == "không" -> {
                    commit = " "
                    change = "không  " to "khỏi "
                    open = "khỏi" to "k"
                }
                !was.second.endsWith(" ") -> open = was.first to was.second + " "
                else -> {
                    commit = " "
                    open = null
                }
            }
            c == ' ' -> {
                commit = preedit() + " "
                open = preedit().let { (words[keys] ?: it) to "$keys " }
                commit = open!!.first + " "
                keys = ""
            }
            c == ',' && keys.isEmpty() && was != null -> {
                commit = ","
                change = " ," to ","
                open = null
            }
            c.isLetter() -> {
                under = open ?: under
                open = null
                keys += c
                if (c in "sj" && keys in words) {
                    open = words.getValue(keys) to keys
                    commit = open!!.first + " "
                    keys = ""
                }
            }
            else -> return false
        }
        return true
    }

    override fun backspace(): Boolean {
        if (keys.isEmpty()) return false
        keys = keys.dropLast(1)
        if (keys.isEmpty()) open = under
        return true
    }

    override fun enter(): Boolean {
        // As the real engine gives a code that is no word: its keys.
        commit = words[keys] ?: keys
        if (open?.first == "é") change = "é " to "yes "
        keys = ""
        open = null
        return false
    }

    private var raw = false
    override fun asTyped() = raw
    override fun tapAsTyped(): Pair<String, String>? {
        val (word, typed) = open ?: (preedit() to keys)
        val spaced = open != null
        // A Space typed after the word leaves nothing to give back.
        if (word.isEmpty() || typed.endsWith(" ")) {
            raw = !raw
            return null
        }
        raw = true
        keys = typed
        open = null
        return (if (spaced) "$word " else word) to typed
    }
    override fun preedit() = if (raw) keys else shown[keys] ?: keys
    override fun takeCommit() = commit.also { commit = "" }
    override fun takeChange() = change.also { change = null }
    override fun takeDroppedWord() = ""
    override fun commitWord() {
        enter()
        change = null
    }
    override fun rebuild(before: String) = "".also { reset() }
    override fun reopen(word: String) = reset()
    override fun openLast(): String? = open?.let { (word, typed) ->
        open = null
        keys = typed.trim()
        word
    }
    override fun spaceChangesWord() = open?.first == "không"
    override fun suggestions() = when {
        keys == "v" -> listOf("việc", "vẫn")
        open?.first == "việt" && keys.isEmpty() -> listOf("nam", "nữ")
        else -> emptyList()
    }
    private val others = mapOf("é" to "yes", "yes" to "é", "test" to "té t", "té t" to "test")
    var letGo = 0
    override fun letGo() {
        letGo++
        aside = null
    }
    override fun shorterWay() = open?.takeIf { it.second == "vvtj" }?.let { ShorterWay(it.first, "vb") }
    override fun otherReading() = open?.first?.let(others::get)
    override fun swapReading(): Pair<String, String>? {
        val (word, typed) = open ?: return null
        val other = others[word] ?: return null
        open = other to typed
        return "$word " to "$other "
    }
    override fun pickAs(i: Int, text: String): Boolean {
        if (!suggestions().getOrNull(i).equals(text, ignoreCase = true)) return false
        aside = null
        change = null
        keys = ""
        commit = "$text "
        open = text to "nam"
        return true
    }
}

class ComposerBianTest {
    private val field = BianField()
    private val engine = BianEngine()
    private val composer = Composer(engine, field).also { it.start(0, vietnamese = true) }

    private fun type(keys: String) = keys.forEach { composer.text(it.toString()) }

    @Test
    fun aToneKeyWritesTheSpaceToo() {
        type("vvtjnam ")
        assertEquals("việt nam ", field.text)
    }

    @Test
    fun aFieldThatStartsOverAfterEachKeyKeepsTheWord() {
        for (key in "vvtj") {
            type(key.toString())
            composer.start(field.text.length, vietnamese = true, sameField = true)
        }
        assertEquals("việt ", field.text)
        type(" ")
        assertEquals("việt ", field.text)
        type("nam ")
        assertEquals("việt nam ", field.text)
    }

    @Test
    fun aWordEndedBeforeTheFieldStartedOverIsStillKnown() {
        type("k ")
        assertEquals("không ", field.text)
        composer.start(field.text.length, vietnamese = true, sameField = true)
        type(" ")
        assertEquals("khỏi ", field.text)
        composer.start(field.text.length, vietnamese = true, sameField = true)
        type(",")
        assertEquals("khỏi,", field.text)
    }

    @Test
    fun aFieldThatFinishesAndStartsAgainKeepsTheWord() {
        for (key in "vvtj,") {
            type(key.toString())
            composer.leave()
            composer.start(field.text.length, vietnamese = true, sameField = true)
        }
        assertEquals("việt,", field.text)
    }

    @Test
    fun aShorterWayIsToldUntilTheNextWordStarts() {
        composer.remindsShorterWay = true
        composer.suggesting = true
        type("vvtj")
        assertEquals(ShorterWay("việt", "vb"), composer.shorterWay)
        type("n")
        assertNull(composer.shorterWay)
        type("am ")
        assertNull(composer.shorterWay)
    }

    @Test
    fun aShorterWayIsToldThreeTimesForEachWord() {
        composer.remindsShorterWay = true
        composer.suggesting = true
        val told = List(4) {
            type("vvtj")
            // Asked again for the same word, as when the bar is drawn anew.
            composer.refreshSuggestions()
            composer.shorterWay != null
        }
        assertEquals(listOf(true, true, true, false), told)
    }

    @Test
    fun noShorterWayIsToldWithTheSettingOffOrWhereNothingIsSuggested() {
        composer.suggesting = true
        type("vvtj")
        assertNull(composer.shorterWay)
        composer.remindsShorterWay = true
        composer.suggesting = false
        type("vvtj")
        assertNull(composer.shorterWay)
    }

    @Test
    fun ctrlKeepsTheNextWordAsTyped() {
        composer.tapAsTyped()
        assertTrue(composer.asTyped)
        type("vvtj ")
        assertEquals("vvtj ", field.text)
        assertFalse(composer.asTyped)
        type("vvtj")
        assertEquals("vvtj việt ", field.text)
    }

    @Test
    fun ctrlAgainBeforeAKeyTurnsItOff() {
        repeat(2) { composer.tapAsTyped() }
        assertFalse(composer.asTyped)
        type("vvtj")
        assertEquals("việt ", field.text)
    }

    @Test
    fun ctrlGivesAWordItsKeysBackAndItGoesOn() {
        type("nam vvtj")
        composer.tapAsTyped()
        assertEquals("nam vvtj", field.text)
        type("s ")
        assertEquals("nam vvtjs ", field.text)
        type("vv")
        composer.tapAsTyped()
        assertEquals("nam vvtjs vv", field.text)
    }

    @Test
    fun ctrlTakesUpAWordThatShowsItsKeysAlready() {
        type("noks")
        assertEquals("noks ", field.text)
        composer.tapAsTyped()
        type("t ")
        assertEquals("nokst ", field.text)
    }

    @Test
    fun ctrlLeavesAWordTheCaretHasLeft() {
        type("vvtj")
        field.text = "khác"
        composer.tapAsTyped()
        assertEquals("khác", field.text)
    }

    private fun afterPick(then: String): String {
        field.text = ""
        composer.start(0, vietnamese = true)
        composer.suggesting = true
        type("vvtj")
        assertEquals(listOf("nam", "nữ"), composer.suggestions)
        assertTrue(composer.pick("nam"))
        for (key in then) if (key == '<') composer.backspace() else type(key.toString())
        return field.text
    }

    @Test
    fun aWordPickedGoesOnAsOneTyped() {
        assertEquals("việt nam ", afterPick(""))
        assertEquals("việt nam", afterPick("<"))
        assertEquals("việt nam,", afterPick(","))
        assertEquals("việt nam ", afterPick(" "))
        assertEquals("việt nam việt ", afterPick("vvtj"))
        assertEquals("việt nam không ", afterPick("k "))
    }

    @Test
    fun aWordPickedIsStillKnownWhereTheFieldStartsOver() {
        afterPick("")
        composer.start(field.text.length, vietnamese = true, sameField = true)
        composer.backspace()
        assertEquals("việt nam", field.text)
    }

    @Test
    fun aWordPickedWithShiftGetsItsCapital() {
        composer.suggesting = true
        type("vvtj")
        composer.shift = Shift.Mode.ONCE
        assertTrue(composer.pick("Nam"))
        assertEquals("việt Nam ", field.text)
        composer.backspace()
        assertEquals("việt Nam", field.text)
        assertEquals("open to type on", true, composer.keyLabels()?.open)
    }

    @Test
    fun aWordInDoubtChangesToTheOtherLanguageAndBack() {
        composer.suggesting = true
        type("yes")
        assertEquals("é ", field.text)
        val offer = composer.offer!!
        assertEquals("é" to "yes", offer.was to offer.made)
        assertTrue(composer.takeOffer(offer))
        assertEquals("yes ", field.text)
        assertFalse("the old offer is gone", composer.takeOffer(offer))
        assertTrue(composer.takeOffer(composer.offer!!))
        assertEquals("é ", field.text)
        assertTrue(composer.takeOffer(composer.offer!!))
        composer.backspace()
        assertEquals("yes", field.text)
        assertNull(composer.offer)
    }

    @Test
    fun aWordInDoubtIsStillOfferedWhereTheFieldStartsOver() {
        composer.suggesting = true
        type("yes")
        composer.start(field.text.length, vietnamese = true, sameField = true)
        assertTrue(composer.takeOffer(composer.offer!!))
        assertEquals("yes ", field.text)
        type("vvtj")
        assertEquals("yes việt ", field.text)
        assertNull(composer.offer)
    }

    @Test
    fun aFieldThatWantsNoSuggestionsOffersNoOtherLanguage() {
        type("yes")
        assertNull(composer.offer)
    }

    @Test
    fun theWordsLeftInAnotherFieldAreLetGo() {
        type("yes")
        engine.letGo = 0
        composer.start(field.text.length, vietnamese = true, sameField = true)
        assertEquals(0, engine.letGo)
        field.text = ""
        composer.start(0, vietnamese = true)
        assertEquals(1, engine.letGo)
    }

    @Test
    fun theOfferNamesAllItReplaces() {
        composer.suggesting = true
        type("test ")
        assertTrue(composer.takeOffer(composer.offer!!))
        assertEquals("té t ", field.text)
        assertEquals("té t" to "test", composer.offer!!.let { it.was to it.made })
    }

    @Test
    fun aWordInDoubtStaysOnceTheCaretMoved() {
        composer.suggesting = true
        type("yes")
        field.caret = 0
        assertFalse(composer.takeOffer(composer.offer!!))
        assertEquals("é ", field.text)
    }

    @Test
    fun aWordOfferedWithCapsLockIsInCapitals() {
        composer.suggesting = true
        composer.shift = Shift.Mode.LOCKED
        type("v")
        assertEquals(listOf("VIỆC", "VẪN"), composer.suggestions)
        assertTrue(composer.pick("VẪN"))
        assertEquals("VẪN ", field.text)
    }

    @Test
    fun aWordPickedTakesThePlaceOfTheKeysTyped() {
        composer.suggesting = true
        type("vvtjv")
        assertEquals("việt v", field.text)
        assertEquals(listOf("việc", "vẫn"), composer.suggestions)
        assertTrue(composer.pick("vẫn"))
        assertEquals("việt vẫn ", field.text)
        composer.backspace()
        assertEquals("việt vẫn", field.text)
    }

    @Test
    fun aWordOfferedAgainOnceTheLettersAreGoneIsPicked() {
        composer.suggesting = true
        type("vvtjn")
        assertEquals(emptyList<String>(), composer.suggestions)
        composer.backspace()
        assertEquals(listOf("nam", "nữ"), composer.suggestions)
        assertTrue(composer.pick("nam"))
        assertEquals("việt nam ", field.text)
    }

    @Test
    fun aKeyHeldSinceBeforeAPickDoesNotReplaceTheWordPicked() {
        composer.suggesting = true
        type("vvtj")
        assertTrue(composer.pick("nam"))
        assertFalse(composer.swapLast("+"))
        assertEquals("việt nam ", field.text)
        composer.backspace()
        assertEquals("việt nam", field.text)
    }

    @Test
    fun noWordIsPickedOnceTheCaretMoved() {
        composer.suggesting = true
        type("vvtj")
        field.caret = 1
        assertFalse(composer.pick("nam"))
        assertEquals("việt ", field.text)
    }

    @Test
    fun anEmojiIsOfferedForAWordAndNotForHalfItsKeys() {
        for (key in "vvt") {
            type(key.toString())
            assertEquals(null, composer.emojiWord())
        }
        type("j")
        assertEquals(EmojiWord("việt", typing = false), composer.emojiWord())
    }

    @Test
    fun anotherFieldDoesNotGoOnWithTheWord() {
        type("k  ")
        composer.start(field.text.length, vietnamese = true, sameField = false)
        composer.backspace()
        assertEquals("khỏi", field.text)
    }

    @Test
    fun aCommaTakesThatSpaceInAFieldThatStartedOver() {
        type("vvtj")
        composer.start(field.text.length, vietnamese = true, sameField = true)
        type(",")
        assertEquals("việt,", field.text)
    }

    @Test
    fun aFieldThatSetsItsTextAgainKeepsTheWord() {
        for (key in "vvtj") {
            type(key.toString())
            composer.selectionChanged(0, 0)
            composer.selectionChanged(field.text.length, field.text.length)
        }
        assertEquals("việt ", field.text)
    }

    @Test
    fun aSpaceWhoseTouchWasRankedIsStillThatSpace() {
        type("vvtj")
        composer.start(field.text.length, vietnamese = true, sameField = true)
        composer.rankKeys(listOf(" ", "b"))
        type(" ")
        assertEquals("việt ", field.text)
    }

    @Test
    fun theSameWordElsewhereIsAnotherWord() {
        field.text = "via "
        composer.start(4, vietnamese = true)
        type("vv")
        assertEquals("via via", field.text)
        field.caret = 3
        composer.selectionChanged(3, 3)
        assertFalse(composer.keyLabels()!!.open)
        field.caret = null
        composer.selectionChanged(7, 7)
        type("t")
        assertEquals("via viêt", field.text)
    }

    @Test
    fun anotherFieldOrOtherTextStartsAWord() {
        type("vv")
        composer.start(field.text.length, vietnamese = true)
        type("t")
        assertEquals("viat", field.text)
        type(" vv")
        field.text = "xong"
        composer.start(4, vietnamese = true, sameField = true)
        type("t")
        assertEquals("xongt", field.text)
    }

    @Test
    fun aCommaTakesThePlaceOfThatSpace() {
        type("vvtj,")
        assertEquals("việt,", field.text)
        assertFalse(composer.slipFixed)
    }

    @Test
    fun aSpaceOutOfHabitIsThatSpaceAndOneMoreEndsTheSentence() {
        type("vvtj ")
        assertEquals("việt ", field.text)
        type(" ")
        assertEquals("việt. ", field.text)
    }

    @Test
    fun twoSpacesAfterAPlainWordEndTheSentence() {
        type("nam  ")
        assertEquals("nam. ", field.text)
    }

    @Test
    fun aSecondSpaceThatMeansAWordIsNoPeriod() {
        type("k ")
        assertEquals("không ", field.text)
        type(" ")
        assertEquals("khỏi ", field.text)
    }

    @Test
    fun backspaceOpensTheLastWord() {
        type("vvtj")
        composer.backspace()
        assertEquals("việt", field.text)
    }

    @Test
    fun backspaceLeavesTextTheAppChanged() {
        type("vvtj")
        field.text = "xong "
        composer.backspace()
        assertEquals("xong", field.text)
    }

    @Test
    fun enterDropsTheSpaceOfTheToneKey() {
        type("vvtj")
        assertTrue(composer.enter())
        assertEquals("việt", field.text)
    }

    @Test
    fun enterKeepsASpaceTyped() {
        type("nam ")
        composer.enter()
        assertEquals("nam ", field.text)
    }

    @Test
    fun enterGivesAnEnglishWordBack() {
        type("yes")
        assertEquals("é ", field.text)
        composer.enter()
        assertEquals("yes", field.text)
    }

    @Test
    fun aPasteFollowsTheSpace() {
        type("vvtj")
        composer.paste("Nam")
        assertEquals("việt Nam", field.text)
    }

    @Test
    fun aPasteGivesAnEnglishWordBackFirst() {
        type("yes")
        composer.paste("!")
        assertEquals("yes !", field.text)
    }

    @Test
    fun aHeldMarkIsSwappedWhereItStands() {
        type("vvtj,")
        assertTrue(composer.swapLast("?"))
        assertEquals("việt?", field.text)
    }

    @Test
    fun aSpaceTypedElsewhereIsWritten() {
        type("vvtj")
        // The app moved the caret and has not said so yet.
        field.text = "xong"
        type(" ")
        assertEquals("xong ", field.text)
    }

    @Test
    fun enterEndsTheWordWhereTheEditorTellsNothing() {
        field.answers = false
        type("vvt")
        composer.enter()
        assertEquals("vvt", field.text)
    }

    @Test
    fun aMarkTakesTheSpaceBackWhereTheEditorTellsNothing() {
        field.answers = false
        type("vvtj,")
        assertEquals("việt,", field.text)
    }

    @Test
    fun theKeysSayWhatTheyMeanOnlyInBian() {
        type("vv")
        assertTrue(composer.keyLabels()!!.open)
        assertEquals("ng", composer.preview("g")!!.to)
        assertEquals("Ng", composer.also { it.shift = Shift.Mode.ONCE }.preview("G")!!.to)
        assertNull(composer.preview("c"))
        composer.caretMoved(1, 1)
        assertFalse(composer.keyLabels()!!.open)
        composer.switchTo(false)
        assertNull(composer.keyLabels())
    }

    @Test
    fun anAddressGetsItsKeysBack() {
        composer.address = true
        type("yes.")
        assertEquals("yes.", field.text)
    }

    @Test
    fun labelsReadTheCoresLines() {
        val both = KeyLabels.parse("c\tc\ng\tng\n\ns\tvía\n").copy(open = true)
        assertEquals(mapOf('c' to "c", 'g' to "ng"), both.next)
        assertEquals(mapOf('s' to "vía"), both.ends)
        assertTrue(both.leads('G'))
        assertFalse(both.leads('q'))
        assertEquals(mapOf(' ' to "a"), KeyLabels.parse("\n \ta\n").ends)
        // Nothing known: no key is wrong.
        assertTrue(KeyLabels.parse("\n").leads('q'))
    }
}
