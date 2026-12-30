package io.github.ngosen.keyboard

import java.text.Normalizer
import java.util.Locale

/**
 * One text field's typing engine, as `core-jni` exposes it. After each key, [takeCommit] gives
 * the text the key finished, which takes the place of the word shown, and [preedit] the word
 * now being typed after it.
 */
interface WordEngine {
    /** Starts over for a new field: nothing typed before carries over. */
    fun newField()

    /** Types a character, Space and punctuation included. False: the engine left it to the caller. */
    fun key(codePoint: Int): Boolean

    fun backspace(): Boolean

    fun enter(): Boolean

    /** The word being typed, as it stands before the caret. */
    fun preedit(): String

    /** What [codePoint] would make of [preedit], typing nothing; null if it would not stay in it. */
    fun peek(codePoint: Int): String? = null

    /** [peek] for [word] instead, which the engine need not hold; null if it cannot read [word]. */
    fun peekIn(word: String, codePoint: Int): String? = null

    fun takeCommit(): String

    /**
     * The word as shown before the last Space dropped stray keys from it; "" otherwise. Space
     * may always do so here, since the keyboard can replace the word it wrote.
     */
    fun takeDroppedWord(): String

    /** Finishes the word being typed; [takeCommit] then gives its text. */
    fun commitWord()

    fun reset()

    /** As [reset], for a message the app sent: the last word was left alone, so it counts. */
    fun messageSent() = reset()

    /** Makes the trailing word of [before] the word being typed; returns that word, or "". */
    fun rebuild(before: String): String

    /** Takes back [word], which the last commit ended with, to type on. */
    fun reopen(word: String)

    /**
     * Up to six words for the word being typed, best first, or after a Space the words likely
     * to come next; empty with the box off. Ask after every key: [pick] refuses an older list.
     */
    fun suggestions(): List<String> = emptyList()

    /** Commits suggestion [i] and a Space in place of the word; [takeCommit] gives the text. */
    fun pick(i: Int): Boolean = false

    /** The words [resume] could take back are done with: another field started. */
    fun letGo() = Unit

    /** In BiAn, what the word just ended is in the other language ("ver" for "vẻ"); null for no doubt. */
    fun otherReading(): String? = null

    /** Changes that word to [otherReading], or back: what the field ends with, and what replaces it. */
    fun swapReading(): Pair<String, String>? = null

    /** [pick] in BiAn: the engine keeps the word as [text], what the field shows with Shift on. */
    fun pickAs(i: Int, text: String): Boolean = false

    /**
     * A closing mark right after a pick, in place of the Space it added; [takeCommit] then gives
     * the replacement, or nothing for the mark as typed. False on any other key.
     */
    fun closePick(codePoint: Int): Boolean = false

    /**
     * Backspace right after a pick: what the field shows from the picked word to the caret,
     * which [preedit] replaces. Null on any later key.
     */
    fun takeBackPick(): String? = null

    /**
     * For each letter of [keys], how likely it is next, by the words it would grow after the
     * words before; only scores of one call compare. [learned] false counts the shipped table
     * only. Null for no answer.
     */
    fun rankKeys(keys: String, learned: Boolean): DoubleArray? = null

    /**
     * [key] for a tap: [near] holds the other letters the finger may have meant and [odds] how
     * likely each is against this one (0 to 1), for Đoán dấu to fix a slip once the word ends.
     */
    fun keyTapped(codePoint: Int, near: String, odds: DoubleArray): Boolean = key(codePoint)

    /** Lets Đoán dấu change a word once it ends; read [takeChange] after each key then. */
    fun setChanging(on: Boolean) {}

    /**
     * The user's settings for what a change may do: add marks to words typed without them, and
     * fix mistyped syllables at level [fixing] ([Fixing.core]). They act only while
     * [setChanging] is on.
     */
    fun setGuessing(addsMarks: Boolean, fixing: Int) {}

    /** Fixing also takes Telex syllables up to three keys off; the engine keeps it across fields. */
    fun setWideFixing(on: Boolean) {}

    /** A common misspelling of hỏi and ngã (`chổ`) becomes the word meant as it ends; kept across fields. */
    fun setFixingMisspellings(on: Boolean) {}

    /** What the field shows before the word being typed or about to be, to tell a name inside a sentence. */
    fun noteTextBefore(text: String) {}

    /**
     * Fixing also takes a known word that a touch at the very edge of another key typed in place
     * of another (`đàn` for `đang` after `tôi`), when that word wins by [margin]; null for none.
     */
    fun setSlipFixing(margin: Double?) {}

    /**
     * The margin by which a word committed after one [setSlipFixing] left as typed offers to fix
     * it, now with words on both sides; null for no offer. The fix is only made if taken.
     */
    fun setSlipOffering(margin: Double?) {}

    /**
     * Right after the key that committed a word: the fix it offers for the word before, as what
     * the field shows from that word to the caret and what it would show instead. Null otherwise.
     */
    fun slipOffer(): Pair<String, String>? = null

    /** A tap on the offer: makes the fix and returns what [slipOffer] returned, or null. */
    fun takeSlipOffer(): Pair<String, String>? = null

    /** Whether a word fixing leaves as typed, too close to call, offers the words it may be. */
    fun setSlipChoosing(on: Boolean) {}

    /**
     * Whether a key typed on the wrong side of a Space moves back to its word once the next word
     * ends; [takeChange] then reaches before the Space.
     */
    fun setMovingSlippedKeys(on: Boolean) {}

    /** With [setMovingSlippedKeys], whether a tone key, `w` or a final consonant goes back at once. */
    fun setMovingKeysAtOnce(on: Boolean) {}

    /**
     * Right after the key that committed a word fixing left as typed, too close to call: the
     * words it may be, best first, each as what the field shows from that word to the caret and
     * what it would show instead. Empty otherwise.
     */
    fun slipChoices(): List<Pair<String, String>> = emptyList()

    /** A tap on choice [i] of [slipChoices]: makes it and returns that pair, or null. */
    fun takeSlipChoice(i: Int): Pair<String, String>? = null

    /**
     * What Đoán dấu changed since the last call: once the key's commit is in, the field ends
     * with the first text and should end with the second. Null for no change.
     */
    fun takeChange(): Pair<String, String>? = null

    /** The last change from [takeChange] was not applied: the engine must not count it as made. */
    fun editDropped() {}

    /**
     * Backspace right after a key typed on the wrong side of a Space was moved back to its word:
     * puts the words back as typed. Returns what the field shows and what to show instead, with
     * [preedit] after it. Null on any later key.
     */
    fun undoSpaceSlip(): Pair<String, String>? = null

    /**
     * Backspace right after the key that committed a word Đoán dấu changed: what the field shows
     * from that word to the caret, which [preedit], the word as typed, replaces. Null otherwise.
     */
    fun undoFix(): String? = null

    /**
     * The words a swipe may mean, best first, after the words before. [keys] holds x and y of the
     * letter keys a to z (NaN where there is none), then the key width; [path] x, y and ms of each
     * point. Empty when it means none.
     */
    fun swipeWords(keys: FloatArray, path: FloatArray, learned: Boolean): List<String> = emptyList()

    /** Makes [word], swiped, the word being typed, open to tone keys; false when it cannot. */
    fun putSwiped(word: String, chosen: Boolean): Boolean = false

    /** Right after a swipe: drops the swiped word and returns what it showed; null otherwise. */
    fun takeBackSwipe(): String? = null

    /**
     * Typing BiAn: a tone key ends its word and writes the Space after it, which the next key may
     * take back, and text in the field does not tell the keys that typed it.
     */
    val bian: Boolean get() = false

    /**
     * Right after a BiAn word and its Space or a mark: opens the word to type on and returns it,
     * for the caller to take that character out of the field; null when no word is there.
     */
    fun openLast(): String? = null

    /** Whether a Space now changes the BiAn word before the caret, rather than ends a sentence. */
    fun spaceChangesWord(): Boolean = false

    /** In BiAn, types the next word in Telex; the word being typed ends. */
    fun typeTelexWord() {}

    /**
     * Ctrl in BiAn: a foreign word before the caret goes back to its keys and goes on as
     * [preedit]; the pair is what the field ends with and what replaces it, the same
     * where the field shows its keys already. With no such word, null, and the next one is typed as its keys. A second call takes the first back.
     */
    fun tapAsTyped(): Pair<String, String>? = null

    /** Whether keys now stay as typed, until the word ends. */
    fun asTyped(): Boolean = false

    /** What the keys mean at this place in a BiAn word; null when they are plain letters. */
    fun keyLabels(): KeyLabels? = null

    /** A shorter way to type the BiAn word just ended; null once the next word starts. */
    fun shorterWay(): ShorterWay? = null

    /**
     * In BiAn, goes on from before the last [reset], with the words typed before; false when
     * something was typed since.
     */
    fun resume(): Boolean = false
}

/**
 * The caret's position in the field and the text just before it; with text [selected], where
 * the selection starts and no text.
 */
data class BeforeCaret(val caret: Int, val text: String, val selected: Boolean = false)

/** The text field, as the input method can change it. Lengths are UTF-16 units. */
interface Field {
    fun textBeforeCursor(length: Int): CharSequence?

    /**
     * Where the caret is and up to [length] units before it, asked of the editor itself in one
     * call; null with no answer. An answer may hold fewer units than asked for.
     */
    fun beforeCaret(length: Int): BeforeCaret?

    /** Up to [length] units after the caret; null with no answer. */
    fun textAfterCursor(length: Int): CharSequence? = null

    /** In one edit: delete [delete] units before the caret, then insert [text]. */
    fun replace(delete: Int, text: String)

    /**
     * In one edit: [text] in place of [delete] units before the caret and [after] in place of
     * [deleteAfter] units after it, the caret staying between them.
     */
    fun replaceAround(delete: Int, text: String, deleteAfter: Int, after: String) {}

    /** Sends a Backspace key, so the app deletes a selection or a whole emoji itself. */
    fun sendBackspace()

    /**
     * The editor's selection, first end then last, equal for a caret; null with no answer.
     * Asked only by keys that write later (the lift mode).
     */
    fun selection(): Pair<Int, Int>? = null

    /** Whether text is selected now, asked cheaply; false when the editor cannot say. */
    fun selected(): Boolean = false
}

/**
 * Turns keys into edits. The word before the caret is kept here rather than read from the
 * app on every key, because reading can block in some apps; it is read again only after the
 * caret moved in a way this class did not cause. Space and punctuation go through the engine,
 * which keeps typing from one word to the next.
 */
class Composer(
    private val marking: WordEngine,
    private val field: Field,
    /** Follows words in English mode, to offer others; it changes no key. Null: none are offered. */
    private val english: WordEngine? = null,
    /** Milliseconds, for how long a caret report of our own may be waited for. */
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    /** False in password, address and number fields: keys go in as typed. */
    var vietnamese = true
        private set

    /**
     * Whether words are followed in English mode. An address is left alone: a word picked there
     * brings a Space, and "google" and ".com" would come apart.
     */
    private val followsEnglish: Boolean
        get() = !vietnamese && plainChosen && english != null && suggesting && offersWords && !address

    /** Whether the word being typed is known, rather than keys written and forgotten. */
    private val follows: Boolean get() = vietnamese || followsEnglish

    private val engine: WordEngine get() = if (followsEnglish) english!! else marking

    private fun resetEngines() {
        marking.reset()
        english?.reset()
    }

    /** Runs [change], which may turn [follows] on or off: the word is then read again. */
    private fun mayFollow(change: () -> Unit) {
        val was = follows
        change()
        if (follows != was) dropWord() else refresh()
    }

    /**
     * The field takes web addresses, as a browser's address bar does, which also takes searches.
     * Words are typed as anywhere else until an address mark comes after them: the text since
     * the last space then goes back to the keys that typed it, and keys go in as typed up to a
     * space.
     */
    var address = false

    /**
     * Called when the text being typed turns out to be a web address, before the word before it
     * is finished or dropped: the keyboard stops learning there, as a finished word would count.
     */
    var onAddress: (() -> Unit)? = null

    /**
     * The field's text up to here was put there by an autofill service: a user name is no word,
     * so it is not read back to continue, correct or learn. 0 for none.
     */
    var filledTo = 0

    private fun inFilled(): Boolean {
        if (filledTo == 0) return false
        val text = field.textBeforeCursor(SYNC_LENGTH) ?: return true
        // Not known where: taken as inside, which only leaves the word as it is.
        return caret == UNKNOWN || caret - text.takeLastWhile { !it.isWhitespace() }.length < filledTo
    }

    /** Whether the text since the last space is an address; null when it must be read again. */
    private var inAddress: Boolean? = null

    /** The keys typed since the last space in an address field; null when not known. */
    private var tokenKeys: StringBuilder? = null

    /** What those keys wrote, as this class left it before the caret. */
    private var tokenText = ""

    /** Some of those keys were typed in English: typing them again in Vietnamese would differ. */
    private var tokenMixed = false

    /** ". " for two spaces after a word; off in fields where keys go in as typed. */
    var doubleSpacePeriod = true

    /** Whether the field wants a capital at the caret now, as Shift would show it. */
    var capitalHere: () -> Boolean = { false }

    /**
     * Whether the strip offers the engine's words. The engine is not told: it still fixes typos by
     * them. Without them it still offers what undoes or
     * corrects a change: a swipe's other words, and the word a pick replaced.
     */
    var offersWords = true
        set(value) {
            if (field == value) return
            mayFollow { field = value }
        }

    /** Whether to offer suggestions in this field; only where keys go through the engine. */
    var suggesting = false
        set(value) = mayFollow { field = value }

    /** Whether ranking keys may count the words learned from this user, as learning does here. */
    var learnedHere = false

    /** Whether Đoán dấu may change a word once it ends; Backspace right after takes it back. */
    var changing = false
        set(value) {
            field = value
            marking.setChanging(value)
        }

    /** Whether misspellings of hỏi and ngã are fixed here; Backspace right after takes the word back. */
    var fixesMisspellings = false
        set(value) {
            field = value
            marking.setFixingMisspellings(value)
        }

    /**
     * A word Đoán dấu changed as it ended: [typed] as the keys spelled it, [made] what it became.
     * The field ended with [old] before the change and ends with [new] after it, both with [key],
     * the key that ended the word.
     */
    class Fix(val typed: String, val made: String, internal val key: String, internal val old: String, internal val new: String)

    /**
     * Whether the last key, or the Space a swipe put, fixed letters typed before it: some were not
     * the ones meant. Marks added to the right letters are no such fix.
     */
    var slipFixed = false
        private set

    /** The change the last key made, while Backspace or [takeBack] may still undo it. */
    var fix: Fix? = null
        private set(value) {
            if (field === value) return
            field = value
            onFix?.invoke(value)
        }

    /** Called when [fix] changes: the strip offers the word as typed while there is one. */
    var onFix: ((Fix?) -> Unit)? = null

    /** Called with the word as typed once a change was taken back. */
    var onTakenBack: ((String) -> Unit)? = null

    /**
     * A fix the word just ended offers for the word before it, made only if the user takes it:
     * [was] becomes [made]. The field ends with [old], which becomes [new].
     */
    class Offer(val was: String, val made: String, internal val old: String, internal val new: String)

    /** The fix offered by the last key, while [takeOffer] may still make it. */
    var offer: Offer? = null
        private set(value) {
            if (field === value) return
            field = value
            onOffer?.invoke(value)
        }

    /** Called when [offer] changes: the strip shows the fix while there is one. */
    var onOffer: ((Offer?) -> Unit)? = null

    /** Text before the word shown that the last [type] replaced as well; "" mostly. */
    private var reachedBack = ""

    /** A word a slip left as typed may be: [word] in place of the word, the field's [old] as [new]. */
    private class Choice(val word: String, val old: String, val new: String)

    /** The words the word just ended may be, offered first in the strip until the next key. */
    private var choices: List<Choice> = emptyList()

    // Everything that ends the take-back only clears it, and the offer and choices with it.
    private var fixed: Boolean
        get() = fix != null
        set(value) {
            if (!value) {
                fix = null
                offer = null
                choices = emptyList()
            }
        }

    /**
     * Shift as the keyboard shows it. Words offered before a letter is typed take the capitals
     * it would type; once a word is begun, the engine follows the case it was typed in.
     */
    var shift = Shift.Mode.OFF
        set(value) {
            if (field == value) return
            field = value
            // Mid-word the list does not change, so the engine is not asked again.
            if (shown.isEmpty()) refresh()
        }

    // For each word shown, its place in the engine's list: casing may make two words one.
    private var offeredAt = IntArray(0)

    /** What the suggestion strip shows now, best first. */
    var suggestions: List<String> = emptyList()
        private set

    /** Called when [suggestions] changes. */
    var onSuggestions: ((List<String>) -> Unit)? = null

    /** Called after every key, pick, paste and caret report: what [emojiWord] says may have changed. */
    var onRefreshed: (() -> Unit)? = null

    /** The last edit was a pick, which Backspace or a closing mark may still act on. */
    private var picked = false

    /** The word an emoji just took the place of, and that emoji: Backspace right after gives it back. */
    private var swapped: Pair<String, String>? = null

    /** What the last pick wrote before the caret: the word and its Space. */
    private var pickWrote = ""

    /** The word as it showed when the last pick replaced it; empty for a next word. */
    private var pickedFrom = ""

    /** The other words offered with the last pick, best first. */
    private var pickedOver = emptyList<String>()

    /**
     * After Backspace opened a picked word: what was typed before the pick, offered first while
     * the word stays as the pick wrote it ([typedBackFor]), so a wrong pick is one tap from undone.
     */
    private var typedBack: String? = null
    private var typedBackFor = ""

    /** Offered beside [typedBack]: the words offered with the pick but not picked. */
    private var typedBackOthers = emptyList<String>()

    /**
     * What the last key did, so a long press can swap it for an alternate: the word before it,
     * the text that replaced that word, the key, and whether that key finished the word. Cleared
     * by anything that is not one of our own keys.
     */
    private class LastKey(
        val viaEngine: Boolean,
        val before: String,
        val after: String,
        val spaceAfterWord: Boolean,
        val key: String = "",
        val finished: Boolean = false,
        /**
         * A closing mark that moved a pick's Space after it, which an alternate that is not one
         * gives back, and which the next Space stands for.
         */
        val tookSpace: Boolean = false,
        /**
         * An address mark that turned [Restored.text] back into the keys that typed it, which an
         * alternate that is no address mark gives back.
         */
        val restored: Restored? = null,
        /** A word picked, which no key held since before may replace. */
        val picked: Boolean = false,
    )

    private class Restored(val text: String, val keys: String, val mixed: Boolean)

    private var last: LastKey? = null

    /** The word the engine holds, as the field shows it before the caret. */
    private var shown = ""

    /**
     * The text a Space just committed and the word it dropped keys from, for Backspace to undo,
     * and where the editor said its caret was after that edit.
     */
    private class Dropped(val committed: String, val word: String) {
        var caret: Int? = null
    }

    private var dropped: Dropped? = null

    /** Caret positions our own edits will produce, oldest first. */
    private val expected = CaretQueue(clock)
    private var caret = UNKNOWN
    private var needsSync = false

    /** The word shown was read where the caret moved to, and may go on after it. */
    private var maybeInside = false

    /** The word a swipe wrote, still open, and the other words the swipe may mean. */
    private class Swiped(val word: String, val others: List<String>)

    private var swiped: Swiped? = null

    /** The swipe's word, while it is the word shown and nothing has been typed into it. */
    private fun swipedShown(): Swiped? = swiped?.takeIf { vietnamese && !needsSync && it.word == shown }

    /**
     * Whether the field empties itself to send what it holds, as a chat does; a search box's
     * Clear button empties it too, but its words were thrown away, not sent.
     */
    var sendsMessages = true

    fun start(initialCaret: Int, vietnamese: Boolean, sameField: Boolean = false) {
        this.vietnamese = vietnamese
        if (!sameField || !vietnamese || !engine.bian) kept = null
        // The word goes on: half of it must not count as a word typed, and [resume] takes it back.
        if (keptHere() != null) marking.reset()
        bianEnded = null
        swapped = null
        swiped = null
        forgetAddress()
        marking.newField()
        english?.newField()
        shown = ""
        dropped = null
        fixed = false
        picked = false
        expected.clear()
        last = null
        wordGoneAt = UNKNOWN
        caret = if (initialCaret >= 0) initialCaret else UNKNOWN
        needsSync = follows
        ownReport = false
        if (resume()) offerReading()
        // Kept while a late report may still bring the word back.
        else if (kept == null) engine.letGo()
        refresh()
    }

    /**
     * What a BiAn key left: the text before the caret does not tell the keys behind it, and a
     * search field may start over after each letter, which would end the word there. [text] is
     * what the field ends with, [shown] the word being typed, empty after one a Space ended.
     */
    private class Kept(val text: String, val shown: String, val last: LastKey?, val caret: Int)

    private var kept: Kept? = null

    /** The word or words the last BiAn key ended, with their Space, as the field shows them. */
    private var bianEnded: String? = null

    /** After a key: keeps the word being typed, or the one just ended with its Space. */
    private fun keep() {
        val at = expected.lastOrNull() ?: caret
        val ended = bianEnded
        kept = when {
            !vietnamese || !engine.bian || needsSync -> null
            shown.isNotEmpty() -> Kept(shown, shown, last, at)
            ended != null -> Kept(ended, "", last, at)
            else -> null
        }
    }

    /** What is before the caret, where the editor still has the text kept as whole words there. */
    private fun keptHere(): BeforeCaret? {
        val k = kept ?: return null
        val here = beforeCaret(k.text.length + 1) ?: return null
        val whole = here.text.endsWith(k.text) && here.text.dropLast(k.text.length).none { it.isLetterOrDigit() }
        // The same word may stand elsewhere in the field, typed with other keys.
        val there = here.caret < 0 || k.caret == UNKNOWN || here.caret == k.caret
        return here.takeIf { !it.selected && whole && there }
    }

    /** Goes on with the word kept, the engine knowing the words before it too. */
    private fun resume(reported: Int? = null): Boolean {
        val k = kept ?: return false
        val here = keptHere() ?: return false
        // An old report: a newer one, or the next key, looks again.
        if (reported != null && here.caret >= 0 && here.caret != reported) return false
        if (!engine.resume()) return false
        if (engine.preedit() != k.shown) {
            engine.reset()
            kept = null
            return false
        }
        shown = k.shown
        last = k.last
        if (here.caret >= 0) caret = here.caret
        needsSync = false
        return true
    }

    /**
     * The keyboard hid: ends the engine's sentence, so what was typed is learned and saved now
     * rather than at the next field. [start] normally comes before any key; a key that comes
     * first reads the word back from the field.
     */
    fun leave() {
        // Some search fields finish and start again as their results change; [start] takes it back.
        if (kept != null) marking.reset()
        // The caret may move while the keyboard is hidden: the keys followed were typed before.
        forgetAddress()
        swiped = null
        marking.newField()
        english?.newField()
        shown = ""
        dropped = null
        fixed = false
        picked = false
        expected.clear()
        last = null
        swapped = null
        wordGoneAt = UNKNOWN
        needsSync = follows
    }

    /**
     * Plain typing chosen by the user in a field that takes marks, rather than a field (a
     * password) that keeps keys as typed: what a key wrote can then be read back and checked.
     */
    var plainChosen = false

    /**
     * The user switched between Vietnamese and plain typing. The word being typed stays as it
     * shows: nothing is written, as the caret may have moved without a report yet. Back in
     * Vietnamese, the next key reads the word before the caret, as after a move.
     */
    fun switchTo(vietnamese: Boolean) {
        if (vietnamese == this.vietnamese) return
        this.vietnamese = vietnamese
        plainChosen = !vietnamese
        dropWord()
    }

    /**
     * The user switched between Telex and VNI: the word being typed stays as it shows, and the
     * next key reads it back under the new method.
     */
    fun methodChanged() = dropWord()

    private fun dropWord() {
        kept = null
        // The keys since the last space stay known: the text does not change here, and keys typed
        // in English are followed too, so an address mark after switching back still restores them.
        inAddress = null
        last = null
        swapped = null
        dropped = null
        fixed = false
        picked = false
        resetEngines()
        shown = ""
        needsSync = follows
        refresh()
    }

    /**
     * Writes [text], pasted from the clipboard history, at the caret as it is: not through the
     * engine, so nothing in it is learned, corrected or offered to take back. The word being
     * typed is finished first, as it stands.
     */
    fun paste(text: String) {
        if (text.isEmpty()) return
        slipFixed = false
        forgetAddress()
        last = null
        swapped = null
        dropped = null
        fixed = false
        picked = false
        // The word is finished only where the editor says it still stands: after a move or under a
        // selection not reported yet, finishing it would write elsewhere or into the selection.
        val target = expected.lastOrNull() ?: caret
        val here = if (follows && !needsSync && (shown.isNotEmpty() || engine.bian)) beforeCaret(shown.length) else null
        val inPlace = here != null && !here.selected && (target == UNKNOWN || here.caret == target) &&
            (here.text == shown || here.text == shown.uppercase(Locale.ROOT))
        if (inPlace) finishWord() else engine.reset()
        shown = ""
        maybeInside = false
        field.replace(0, text)
        // Where the paste left the caret, from the editor when it can say: a guess from an older
        // place would take the paste's own report for a move and read the pasted text back in.
        val after = beforeCaret(0)
        if (after != null && !after.selected && after.caret >= 0) {
            caret = after.caret
            expected.addLast(caret)
        } else {
            moved(text.length)
        }
        // The next key starts a word of its own rather than reading the pasted text back in.
        needsSync = false
        refresh()
    }

    /**
     * Deletes the word before the caret and the spaces after it, as a held Backspace
     * asks. A word being typed is dropped as it shows, not finished: finishing could write a
     * late letter only to delete it, and nothing deleted this way is learned. A selection is left
     * to the app, as Backspace leaves it. False when the editor could not say what is before the
     * caret, so only an ordinary Backspace went.
     */
    fun deleteWord(): Boolean {
        forgetAddress()
        last = null
        swapped = null
        dropped = null
        fixed = false
        picked = false
        engine.reset()
        shown = ""
        val count = expected.lastOrNull() ?: caret
        // Right after a word of ours went, at the caret it left, only the text before it is read:
        // every editor bounds that, where Android 11 and older may copy the whole field to say
        // where the caret is. A hold deletes many words a second.
        // A selection made since, not reported yet, is asked for: the delete would miss it.
        val short = if (count != UNKNOWN && count == wordGoneAt && !field.selected()) {
            field.textBeforeCursor(MAX_WORD_BACK)?.toString()
        } else {
            null
        }
        // An editor answering the short read with nothing, the caret not at the start, is asked fully.
        val here = if (short != null && (short.isNotEmpty() || count == 0)) {
            BeforeCaret(count, plainSpaces(short))
        } else {
            beforeCaret(MAX_WORD_BACK)
        }
        wordGoneAt = UNKNOWN
        val length = if (here == null || here.selected) 0 else WordBack.length(here.text)
        // No text to go before a caret past the start: the editor withholds it, Backspace goes.
        val whole = here != null && !here.selected && (length > 0 || here.caret == 0)
        if (!whole) {
            field.sendBackspace()
            caret = UNKNOWN
            expected.clear()
        } else {
            if (length > 0) field.replace(length, "")
            if (here.caret >= 0) {
                caret = here.caret - length
                expected.addLast(caret)
                wordGoneAt = caret
            } else {
                moved(-length)
            }
        }
        // The next letter reads the word now before the caret, as after an ordinary Backspace.
        needsSync = follows
        refresh()
        return whole
    }

    // Where the caret was left by the word [deleteWord] deleted last; UNKNOWN once it moved.
    private var wordGoneAt = UNKNOWN

    /**
     * Writes the word [swipe] most likely means, open as if typed, so a tone key tapped next
     * changes it. A word still open before it, or text ending in a letter or a mark, gets a Space
     * first, as the user would have typed it: the words before then weigh the swipe. The other
     * words it may mean go to the strip. False when nothing was written.
     */
    fun swipe(swipe: Swipe): Boolean {
        slipFixed = false
        if (!vietnamese) return false
        // The Space a swipe adds would break an address; a search in the same field takes words.
        if (address && caretInAddress()) return false
        if (needsSync) sync()
        val before = beforeCaret(1)?.text ?: field.textBeforeCursor(1)?.toString() ?: ""
        var casing = swipe.shift
        if (shown.isNotEmpty() || before.lastOrNull()?.isWhitespace() == false) {
            textKey(" ", Touch.NONE)
            // Shift was read before this Space: after "đi." it starts a sentence now.
            if (casing == Shift.Mode.OFF && capitalHere()) casing = Shift.Mode.ONCE
            // The engine kept the word open (it was not a word it could end): leave it be.
            if (shown.isNotEmpty()) {
                refresh()
                return false
            }
        }
        swapped = null
        picked = false
        dropped = null
        fixed = false
        val words = engine.swipeWords(swipe.keys(), swipe.path(), learnedHere).map { cased(it, casing) }
        val first = words.firstOrNull { engine.putSwiped(it, false) }
        if (first == null) {
            refresh()
            return false
        }
        shown = engine.preedit()
        edit("", shown)
        // No keys typed this word, so an address mark after it has none to put back.
        tokenKeys = null
        swiped = Swiped(shown, words.filter { it != first })
        // Like a typed word: the first Space after it ends a word, so a second makes the period.
        last = LastKey(viaEngine = false, before = "", after = shown, spaceAfterWord = false)
        refresh()
        return true
    }

    /** Puts [word], another word the last swipe may mean, in place of the one it wrote. */
    private fun swapSwiped(word: String): Boolean {
        val sw = swipedShown() ?: return false
        if (!caretAfter(shown) || engine.takeBackSwipe() == null) return false
        val old = shown
        // Picked by the user: the engine counts it as a pick and learns it. A word the engine
        // will not hold as written (xóa, held as xoá) leaves the swiped word where it was.
        val put = engine.putSwiped(word, true)
        if (!put && !engine.putSwiped(old, false)) {
            edit(old, "")
            shown = ""
            swiped = null
            refresh()
            return false
        }
        val now = engine.preedit()
        edit(old, now)
        shown = now
        swiped = if (put) Swiped(now, listOf(sw.word) + sw.others.filter { it != word }) else Swiped(now, sw.others.filter { it != word })
        last = LastKey(viaEngine = false, before = "", after = now, spaceAfterWord = false)
        refresh()
        return put
    }

    /**
     * Puts [word], one of [suggestions], and a Space in place of the word being typed. Taken
     * by the word rather than its place, since the list may change under a finger. False,
     * changing nothing, when the word is not offered now.
     */
    fun pick(word: String): Boolean {
        swapped = null
        val shownAt = suggestions.indexOf(word)
        if (!follows || needsSync || shownAt < 0) return false
        val i = offeredAt[shownAt]
        if (i == SWIPED) return swapSwiped(word)
        if (i <= SLIP_CHOICE) return takeChoice(SLIP_CHOICE - i)
        if (i == TYPED_BACK) return putTypedBack(word)
        // Another word offered with the pick: back to the word typed, then pick it as then.
        if (i == OFFERED_BEFORE) {
            if (!putTypedBack(typedBack ?: return false)) return false
            pick(word)
            return true
        }
        val casing = casing()
        // A pick rewrites the whole word, so a caret moved but not yet reported must not get it.
        // Next words follow what was written last, which must still be there.
        val before = when {
            shown.isNotEmpty() -> shown
            picked -> pickWrote
            else -> last?.after ?: return false
        }
        if (!caretAfter(before)) return false
        if (!(if (engine.bian) engine.pickAs(i, word) else engine.pick(i))) {
            refresh()
            return false
        }
        val word = shown
        val raw = engine.takeCommit()
        val commit = cased(raw, casing)
        // The pick may give back the word before it, as "om" that became "ok" before "chặt". The
        // field must still show that word where it was written.
        val change = engine.takeChange()
        val reaches = change != null && !address && change.first.length > raw.length &&
            change.first.endsWith(raw) && change.second.endsWith(raw) &&
            caretAfter(change.first.removeSuffix(raw) + word)
        if (change != null && !reaches) engine.editDropped()
        shown = engine.preedit()
        if (reaches) {
            edit(change!!.first.removeSuffix(raw) + word, change.second.removeSuffix(raw) + commit + shown)
        } else {
            edit(word, commit + shown)
        }
        if (engine.bian) {
            // As a tone key leaves a word: Backspace, a mark or a Space after it is the engine's.
            last = LastKey(viaEngine = true, before = word, after = commit, spaceAfterWord = false, finished = true, picked = true)
            bianEnded = commit
            keep()
            refresh()
            return true
        }
        pickWrote = commit + shown
        pickedFrom = word
        pickedOver = suggestions.filter { it != suggestions[shownAt] }
        dropped = null
        fixed = false
        // A Space after the pick's own Space is the double-space period, as after a typed word.
        last = LastKey(viaEngine = false, before = "", after = " ", spaceAfterWord = true)
        picked = true
        refresh()
        return true
    }

    /**
     * The word an emoji may be offered for: the word being typed ([EmojiWord.typing]), or the
     * word a Space or a pick just ended. Null anywhere else, and where words are not followed.
     */
    fun emojiWord(): EmojiWord? {
        if (!vietnamese || needsSync || caret == UNKNOWN) return null
        // An emoji in place of a word would break a web address or an email.
        if (address || inAddress == true) return null
        // Half a BiAn code shows letters that are no word yet ("m" found Ⓜ️).
        if (shown.isNotEmpty()) return if (engine.bian) null else EmojiWord(shown, typing = true)
        val ended = when {
            picked -> pickWrote
            last?.let { it.viaEngine && (it.key == " " || engine.bian) } == true -> last!!.after
            else -> return null
        }
        if (!ended.endsWith(" ")) return null
        val word = ended.dropLast(1).takeLastWhile { !it.isWhitespace() }
        return if (word.isNotEmpty() && word.all { it.isLetter() }) EmojiWord(word, typing = false) else null
    }

    /**
     * Puts [emoji] in place of the word being typed, as an emoji suggestion tapped before Space
     * does; Backspace right after gives the word back. False, changing nothing, with no word
     * being typed or the caret not known to be right after it.
     */
    fun swapWord(emoji: String): Boolean {
        if (!vietnamese || needsSync || address || inAddress == true) return false
        if (shown.isEmpty() || emoji.isEmpty() || !caretAfter(shown)) return false
        val word = shown
        forgetAddress()
        last = null
        dropped = null
        fixed = false
        picked = false
        engine.reset()
        shown = ""
        val queued = expected.size
        val caretBefore = caret
        edit(word, emoji)
        val kept = keptOf(emoji)
        if (kept != emoji.length) {
            // The editor refused the emoji or kept only its start (a length limit, a filter):
            // that start goes and the word comes back, open again, rather than vanish.
            if (kept < 0) {
                // The caret is not where either would leave it: nothing is touched, and the next
                // key reads the field afresh.
                expected.clear()
                needsSync = true
            } else {
                field.replace(kept, word)
                // The caret is back where the word ended. The editor may report neither edit (the
                // selection did not change), so the places they passed are no longer waited for,
                // and a user moving there later reads as a move; reports still due for earlier
                // edits are waited for as before.
                while (expected.size > queued) expected.removeLast()
                caret = caretBefore
                reopenWord(word)
            }
            refresh()
            return false
        }
        swapped = word to emoji
        refresh()
        return true
    }

    /**
     * How much of [emoji], just written, the editor kept: all of it, or the units of its start
     * it took, with the caret right after them; -1 when the caret is elsewhere or selects text.
     * All of it when the editor cannot say, as edits elsewhere assume.
     */
    private fun keptOf(emoji: String): Int {
        val here = beforeCaret(emoji.length) ?: return emoji.length
        if (here.selected) return -1
        val target = expected.lastOrNull() ?: caret
        for (k in emoji.length downTo 0) {
            if (target != UNKNOWN && here.caret != target - (emoji.length - k)) continue
            if (here.text.endsWith(emoji.substring(0, k))) return k
        }
        return -1
    }

    private fun reopenWord(word: String) {
        engine.reopen(word)
        shown = if (engine.preedit() == word) word else "".also { engine.reset() }
    }

    /**
     * Writes [emoji] after [word], the word a Space just ended, as an emoji suggestion tapped
     * after Space does. False, writing nothing, when that is no longer what precedes the caret.
     */
    fun appendEmoji(word: String, emoji: String): Boolean {
        if (emojiWord() != EmojiWord(word, typing = false) || !caretAfter("$word ")) return false
        paste(emoji)
        return true
    }

    private fun takeBackEmoji(word: String, emoji: String): Boolean {
        if (!caretAfter(emoji)) return false
        edit(emoji, word)
        reopenWord(word)
        return true
    }

    /**
     * Whether the editor says its caret is where this class expects it, right after [text].
     * Reports come late, so a caret the user just moved may still look unmoved here.
     */
    /**
     * The editor's answer with no-break spaces read as spaces. Web editors in Firefox show a
     * space typed at the end of a line as one, so what this class wrote would not match.
     */
    private fun beforeCaret(length: Int): BeforeCaret? =
        field.beforeCaret(length)?.let { if (NO_BREAK in it.text) it.copy(text = plainSpaces(it.text)) else it }

    private fun plainSpaces(text: String) = text.replace(NO_BREAK, ' ')

    private fun caretAfter(text: String): Boolean {
        // Where our last edit leaves the caret; reports for earlier edits may still be on the way.
        val target = expected.lastOrNull() ?: caret
        if (target == UNKNOWN) return false
        val here = beforeCaret(text.length) ?: return false
        return here.caret == target && here.text == text
    }

    /**
     * Whether the editor says the caret is no longer just after [text], where our edits left it;
     * with the caret not known yet, whether [text] is not what precedes it. False when the
     * editor cannot answer: edits then go ahead as they did before this check.
     */
    private fun movedFrom(text: String): Boolean {
        val here = beforeCaret(text.length) ?: return false
        val target = expected.lastOrNull() ?: caret
        // An all-caps filter may have written the word in capitals.
        return here.selected || (target != UNKNOWN && here.caret != target) ||
            (here.text != text && here.text != text.uppercase(Locale.ROOT))
    }

    /**
     * Whether [text], written by our own keys, may still be edited. BiAn changes what it wrote
     * with nearly every word, so an editor that cannot answer is taken at its silence there.
     */
    private fun stands(text: String) = if (engine.bian) !movedFrom(text) else caretAfter(text)

    /**
     * [caretAfter] for edits that predate picks (the double-space period, long-press
     * alternates): an editor that cannot answer, or a caret not known yet, keeps them working as
     * before rather than turning them off.
     */
    private fun stillAfter(text: String): Boolean {
        val here = beforeCaret(text.length) ?: return true
        // A selection is an answer: the edit would delete outside it.
        if (here.selected) return false
        // Not known since a miss or the app's own Backspace: wait for the editor's report.
        val target = expected.lastOrNull() ?: caret
        if (target == UNKNOWN || here.caret != target) return false
        // All of it, unit for unit: the edit deletes by length. An all-caps filter may have
        // written it in capitals; a short answer proves nothing about the units it leaves out.
        return here.text == text || here.text == text.uppercase(Locale.ROOT)
    }

    /**
     * The editor showed other than what this class expects before the caret: forget the word and
     * the last key, so the next key starts a word of its own, and where the caret is, until the
     * editor reports it: positions counted from a wrong one would let a real move pass for our
     * own, or a check pass on other text. Nothing is read back, since a selection may follow.
     */
    private fun lost() {
        kept = null
        forgetAddress()
        engine.reset()
        shown = ""
        last = null
        dropped = null
        fixed = false
        picked = false
        expected.clear()
        caret = UNKNOWN
        needsSync = false
    }

    /** Asks the engine for suggestions again, as after the engine got its store. */
    fun refreshSuggestions() = refresh()

    /** The engine was made again (new lists): a pick it no longer knows cannot be taken back. */
    fun engineReplaced() {
        // The new engine knows nothing of the old one's change.
        fixed = false
        if (picked) {
            picked = false
            // The pick's Space is no longer checked: no double-space period or alternate on it.
            last = null
        }
        refresh()
    }

    private val shorterWays = ShorterWays()

    /** Whether to tell of shorter ways to type BiAn words. */
    var remindsShorterWay = false

    /** The shorter way the strip shows for the word just typed in BiAn. */
    var shorterWay: ShorterWay? = null
        private set

    /** Called when [shorterWay] changes. */
    var onShorterWay: ((ShorterWay?) -> Unit)? = null

    private fun remind() {
        if (shown.isNotEmpty()) shorterWays.next()
        val tells = remindsShorterWay && vietnamese && engine.bian && suggesting && !needsSync && shown.isEmpty()
        val now = if (tells) shorterWays.toShow(engine.shorterWay()) else null
        if (now == shorterWay) return
        shorterWay = now
        onShorterWay?.invoke(now)
    }

    /** Asks the engine for suggestions and tells the strip when they changed. */
    private fun refresh() {
        onRefreshed?.invoke()
        remind()
        // Without a known caret a pick is refused, so nothing is offered.
        // In English mode [maybeInside] is known: a pick there would leave the rest of the word.
        // A next word is picked after the last key, once that is known.
        val fits = vietnamese || !maybeInside && (shown.isNotEmpty() || picked || last != null)
        val offers = follows && suggesting && !needsSync && caret != UNKNOWN && fits
        val offered = if (offers && offersWords) engine.suggestions() else emptyList()
        val casing = casing()
        val now = mutableListOf<String>()
        val at = mutableListOf<Int>()
        if (offers && offersWords && shown.isEmpty()) {
            choices.forEachIndexed { k, choice ->
                if (choice.word !in now) {
                    now += choice.word
                    at += SLIP_CHOICE - k
                }
            }
        }
        val sw = swipedShown()
        if (offers && sw != null) {
            for (w in sw.others) {
                if (w !in now && w != shown) {
                    now += w
                    at += SWIPED
                }
            }
        }
        val back = typedBack?.takeIf { offers && shown == typedBackFor }
        typedBack = back
        if (back != null) {
            now += back
            at += TYPED_BACK
            for (w in typedBackOthers) {
                if (w !in now && w != shown) {
                    now += w
                    at += OFFERED_BEFORE
                }
            }
        }
        // A swipe's own words stand in for the engine's for the word it wrote.
        if (sw == null) offered.forEachIndexed { i, w ->
            val c = cased(w, casing)
            // The word already written is no choice while the typed word is offered.
            if (c !in now && (back == null || c != shown)) {
                now += c
                at += i
            }
        }
        offeredAt = at.toIntArray()
        if (now == suggestions) return
        suggestions = now
        onSuggestions?.invoke(now)
    }

    /**
     * The capitals Shift gives a word not yet begun; a word begun keeps its own. BiAn's first key
     * may be all there is of a word, which does not tell caps lock from a capital.
     */
    private fun casing(): Shift.Mode =
        if (shown.isEmpty() || engine.bian && shift == Shift.Mode.LOCKED) shift else Shift.Mode.OFF

    private fun cased(text: String, casing: Shift.Mode): String = when (casing) {
        Shift.Mode.OFF -> text
        Shift.Mode.LOCKED -> text.uppercase(Locale.ROOT)
        Shift.Mode.ONCE -> if (text.isEmpty()) text else
            text.substring(0, text.offsetByCodePoints(0, 1)).uppercase(Locale.ROOT) +
                text.substring(text.offsetByCodePoints(0, 1))
    }

    /** What the keys mean now in BiAn; null where they are plain letters, as in a word typed in Telex. */
    fun keyLabels(): KeyLabels? {
        if (!vietnamese || !engine.bian) return null
        // The caret moved: the next key starts a word, since BiAn reads none back from the field.
        if (needsSync) engine.reset()
        return engine.keyLabels()?.copy(open = shown.isNotEmpty() && !needsSync)
    }

    /**
     * What [s], a key held but not yet typed, would change in the word being typed: null when
     * it would only add itself, or would not reach the engine.
     */
    fun preview(s: String): MarkChange? {
        if (engine.bian) {
            val key = s.singleOrNull()?.lowercaseChar() ?: return null
            val labels = keyLabels() ?: return null
            return (labels.ends[key] ?: labels.sound(key, shift.takeIf { s[0].isUpperCase() } ?: Shift.Mode.OFF))
                ?.let { MarkChange("", it) }
        }
        // After a caret move the engine learns the word only as the key lands.
        if (!vietnamese || needsSync || address || s.length != 1 || !s[0].isLetterOrDigit()) return null
        // Its mark may land after the caret, which is known only once the key lands.
        if (maybeInside && s.lowercase(Locale.ROOT) in MARK_KEYS) return null
        val before = engine.preedit()
        val after = engine.peek(s.codePointAt(0)) ?: return null
        return MarkPreview.change(before, after, s)
    }

    /**
     * The letter just before the caret, for what a held key offers; null when there is none to
     * say. The next key may then be a tone for it ([toneHat]).
     */
    fun letterBefore(): Char? = hatBefore().also { offeredFor = it }

    // Only a held key's tone replaces a letter: the same letter from a physical keyboard is typed.
    private var offeredFor: Char? = null

    private fun hatBefore(): Char? {
        if (!vietnamese || address) return null
        // The editor's word for it: it may have changed the text without moving the caret.
        val here = beforeCaret(1) ?: return null
        val letter = here.text.lastOrNull()?.takeIf { !here.selected && it.isLetter() } ?: return null
        return letter.takeIf { needsSync || shown.isEmpty() || shown.last() == it }
    }

    /** Text from one key: a letter, digit, symbol or space, with the letters its touch was [near]. */
    fun text(s: String, near: Touch = Touch.NONE) {
        if (s.isEmpty()) return
        if (needsSync) resume()
        textKey(s, near)
        keep()
        offerReading()
        refresh()
    }

    private fun textKey(s: String, near: Touch) {
        slipFixed = false
        bianEnded = null
        swapped = null
        // A key typed into the swiped word makes it a typed word; Backspace then takes a letter.
        swiped = null
        val offered = offeredFor
        offeredFor = null
        val prev = last
        val wasPicked = picked
        picked = false
        dropped = null
        fixed = false
        if (address && vietnamese && addressKey(s, wasPicked)) return
        val spaceMoved = prev != null && prev.tookSpace && prev.after.endsWith(" ") &&
            caretAfter(prev.before + prev.after)
        // A Space typed out of habit after a mark that moved a pick's Space is that Space (Laban
        // does the same); the engine needs no Space here, it ended the word at the mark.
        if (spaceMoved && s == " ") {
            // Known still, so a word offered next can be picked after it.
            last = LastKey(viaEngine = false, before = "", after = " ", spaceAfterWord = false)
            return
        }
        // Marks typed together stay together, the moved Space after them all: "việt?! ", "việt... ".
        if (spaceMoved && s in CLOSING) {
            moved(-1)
            field.replace(1, "")
            last = null
            textKey(s, near)
            if (shown.isEmpty() && caretAfter(s)) {
                moved(1)
                field.replace(0, " ")
                val before = prev!!.before + prev.after.dropLast(1)
                last = LastKey(viaEngine = false, before = before, after = "$s ", spaceAfterWord = false, tookSpace = true)
            }
            return
        }
        // A Space typed out of habit after a pick is the pick's own. In Vietnamese it makes the
        // double-space period, which English mode does not have.
        if (wasPicked && followsEnglish && s == " " && caretAfter(pickWrote)) {
            last = LastKey(viaEngine = false, before = "", after = " ", spaceAfterWord = true)
            return
        }
        // Two spaces in an address field are what was meant: a search keeps them as typed.
        val period = s == " " && vietnamese && doubleSpacePeriod && !address && prev != null &&
            prev.spaceAfterWord && shown.isEmpty() && !engine.spaceChangesWord()
        // The caret may have moved since, unreported: the Space it deletes must be the one written.
        if (period) {
            if (if (wasPicked) caretAfter(pickWrote) else stillAfter(prev!!.after)) {
                moved(1)
                field.replace(1, ". ")
                last = null
                // A new sentence: the words likely after the last one no longer apply.
                engine.reset()
                return
            }
            // Not what was written: an ordinary Space, at a caret read again.
            lost()
        }
        val cp = s.codePointAt(0)
        // A closing mark right after a pick goes before the Space the pick added, if the caret is
        // still just after that Space, so the next word can follow at once, as in Laban. The
        // engine would take an opening mark too.
        if (wasPicked && follows && s in CLOSING && caretAfter(pickWrote) && engine.closePick(cp)) {
            val commit = engine.takeCommit()
            shown = engine.preedit()
            // An address field keeps the mark where the Space was: a URL has no spaces to spare.
            val mark = commit.ifEmpty { s } + if (address) "" else " "
            edit(" ", mark + shown)
            // [LastKey.before] holds the picked word, for an alternate to check before rewriting.
            val word = pickWrote.removeSuffix(" ")
            last = LastKey(viaEngine = false, before = word, after = mark, spaceAfterWord = false, tookSpace = true)
            return
        }
        if (follows && Character.charCount(cp) == s.length) {
            if (needsSync) sync()
            val toned = if (address || offered == null) null else toneHat(s)
            if (toned != null) {
                last = LastKey(viaEngine = false, before = "", after = toned, spaceAfterWord = false)
                return
            }
            if (vietnamese && maybeInside && !address && markInside(cp, s)) {
                last = null
                return
            }
            // The engine takes a Space for the one after its last word: not once the caret left it.
            if (engine.bian && s == " " && shown.isEmpty() && prev != null && movedFrom(prev.after)) engine.reset()
            val before = shown
            // BiAn's own Space goes for a comma in an address field too.
            val after = type(cp, s, near, reach = !address || engine.bian)
            val back = reachedBack
            if (address) keyTyped(s, back + before, after)
            edit(back + before, after)
            dropped?.caret = beforeCaret(0)?.caret
            // In English mode a mark leaves the rest of the word just after the caret.
            if (shown.isEmpty() && (vietnamese || s.isBlank())) maybeInside = false
            if (engine.bian && shown.isEmpty()) {
                // A Space that wrote nothing stands for the one there already.
                bianEnded = if (s == " " && after.isEmpty()) kept?.text else after.takeIf { it.length > 1 && it.endsWith(" ") }
            }
            val afterWord = s == " " && prev != null && prev.after.lastOrNull()?.isLetterOrDigit() == true
            val finished = shown.isEmpty() && !Character.isLetterOrDigit(cp)
            last = when {
                // The Space after a tone key is there already: this one stands for it.
                engine.bian && s == " " && before.isEmpty() && after.isEmpty() ->
                    LastKey(viaEngine = false, before = "", after = " ", spaceAfterWord = true)
                back.isEmpty() -> LastKey(viaEngine = true, before, after, afterWord, key = s, finished = finished)
                // The key rewrote words before it, so no alternate can retype it; a Space after a
                // Space is still the double-space period.
                s == " " -> LastKey(viaEngine = false, before = "", after = " ", spaceAfterWord = true)
                // A mark in place of BiAn's Space: only the mark is swapped.
                engine.bian && after == s && s in CLOSING ->
                    LastKey(viaEngine = false, before = "", after = s, spaceAfterWord = false)
                else -> null
            }
            return
        }
        if (follows) finishWord() else engine.reset()
        if (address && !vietnamese) plainTyped(s) else tokenKeys = null
        needsSync = false
        moved(s.length)
        field.replace(0, s)
        val afterWord = s == " " && prev != null && prev.after.lastOrNull()?.isLetterOrDigit() == true
        last = LastKey(viaEngine = false, before = "", after = s, spaceAfterWord = afterWord)
    }

    /**
     * A tone picked from a held key for the hat before the caret ("ấ" after "â") takes that
     * letter's place. Returns what it wrote, or null when [s] is a letter of its own: the engine
     * takes that like any other key.
     */
    private fun toneHat(s: String): String? {
        if (s[0].code <= ASCII_MAX) return null
        val before = hatBefore() ?: return null
        val toned = Alternates.inPlaceOf(before, s) ?: return null
        if (shown.isEmpty()) {
            // In a word the engine could not read: only the field changes.
            edit(before.toString(), toned)
            return toned
        }
        val word = shown.dropLast(1) + toned
        edit(shown, word)
        // As keys, not read back from the text: a word read back is judged by its plain letters,
        // and "nắ" with an m after it would show "năm".
        engine.backspace()
        engine.key(toned.codePointAt(0))
        engine.takeCommit()
        if (engine.preedit() != word) engine.rebuild(word)
        shown = if (engine.preedit() == word) word else ""
        if (shown.isEmpty()) engine.reset()
        return toned
    }

    /**
     * A mark key with the caret inside a word: the mark goes where the whole word wants it, as
     * at the word's end, not where the letters before the caret alone do ("mu|ốn" and f give
     * "mu|ồn"). True when the key was used here.
     */
    private fun markInside(cp: Int, s: String): Boolean {
        if (shown.isEmpty() || s.lowercase(Locale.ROOT) !in MARK_KEYS) return false
        val following = field.textAfterCursor(SYNC_LENGTH) ?: return false
        val tail = following.takeWhile(Char::isLetter).toString()
        if (tail.isEmpty()) {
            maybeInside = false
            return false
        }
        // The r of "tr" left out: "t|ên" becomes "trên".
        if (s.equals("r", true) && shown.equals("t", true) && !tail.startsWith("r", true)) return false
        if (tail.length == following.length && tail.length >= SYNC_LENGTH) return false
        // Text with its marks written apart: the word read here would end in the middle of a letter.
        if (following.drop(tail.length).firstOrNull()?.let(::isMark) == true || !caretAfter(shown)) return false
        val word = shown + tail
        val made = engine.peekIn(word, cp) ?: return false
        if (made != word && made.length == word.length && bare(made) == bare(word)) {
            val start = made.take(shown.length)
            val end = made.drop(shown.length)
            if (end == tail) edit(shown, start) else field.replaceAround(shown.length, start, tail.length, end)
            engine.rebuild(start)
            shown = if (engine.preedit() == start) start else ""
            if (shown.isEmpty()) engine.reset()
            return true
        }
        // The whole word refuses the mark, or has it already. Typed on the letters before the
        // caret alone it would give the word a second one.
        val refused = made.length == word.length + 1 && made.endsWith(s) &&
            made.dropLast(1) != word && bare(made.dropLast(1)) == bare(word)
        return refused && hasTone(tail)
    }

    private fun decomposed(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD)

    /** [text] without tones and other marks. */
    private fun bare(text: String) = decomposed(text).filterNot(::isMark)
        .replace('đ', 'd').replace('Đ', 'D')

    private fun isMark(c: Char) = c.category == CharCategory.NON_SPACING_MARK

    private fun hasTone(text: String) = decomposed(text).any { it in TONES }

    /** Address state is read again at the next key: the caret moved, or text went. */
    private fun forgetAddress() {
        inAddress = null
        tokenKeys = null
    }

    /**
     * A key in an address field. Whitespace ends an address. An address mark makes the text an
     * address: the text since the last space goes back to the keys that typed it, and the key,
     * like every key after it up to whitespace, goes in as typed. True when the key went in here.
     */
    private fun addressKey(s: String, afterPick: Boolean): Boolean {
        if (s.isBlank()) {
            // An address typed in English, or before input restarted, is found here, before the
            // Space finishes its last part as a word.
            if ((inAddress ?: readAddress()) == true) onAddress?.invoke()
            inAddress = false
            return false
        }
        // An editor that did not answer is asked again at the next key.
        val known = inAddress ?: readAddress()?.also { inAddress = it } ?: false
        if (!known && s.none { it in ADDRESS_MARKS }) return false
        onAddress?.invoke()
        // A mark right after a pick takes the place of the Space the pick added ("google.com").
        if (afterPick && !known && pickWrote.endsWith(" ") && caretAfter(pickWrote)) {
            moved(-1)
            field.replace(1, "")
        }
        val keys = tokenKeys?.toString()
        val text = tokenText
        var restored: Restored? = null
        // Only where the editor still shows what the keys wrote: a caret moved and not yet
        // reported would put the rewrite on other text.
        if (keys != null && text.isNotEmpty() && text != keys && caretAfter(text)) {
            engine.reset()
            shown = ""
            moved(keys.length - text.length)
            field.replace(text.length, keys)
            restored = Restored(text, keys, tokenMixed)
        } else if (keys != null && shown.isNotEmpty() && caretAfter(shown)) {
            // Left as shown, not finished: a finished word counts toward learning it, and this
            // one is part of an address.
            engine.reset()
            shown = ""
        } else if (shown.isNotEmpty() && caretAfter(shown)) {
            finishWord()
        } else {
            // The word is not where it was written: it stays as the editor shows it.
            engine.reset()
            shown = ""
        }
        inAddress = true
        tokenKeys = null
        needsSync = false
        moved(s.length)
        field.replace(0, s)
        last = LastKey(viaEngine = false, before = "", after = s, spaceAfterWord = false, restored = restored)
        return true
    }

    /** Follows the keys since the last space: key [s] turned [before], the word shown, into [after]. */
    private fun keyTyped(s: String, before: String, after: String) {
        val keys = tokenKeys
        // Not known from the last space: followed from where a word starts, which is all a
        // rewrite then touches.
        val fresh = keys == null && before.isEmpty()
        if (fresh || s.isBlank()) {
            tokenText = ""
            tokenMixed = false
        }
        tokenKeys = when {
            s.isBlank() -> StringBuilder()
            fresh -> StringBuilder(s)
            keys == null || !tokenText.endsWith(before) -> null
            else -> keys.append(s)
        }
        if (!s.isBlank()) tokenText = tokenText.dropLast(before.length) + after
    }

    /** Follows key [s], typed in English in an address field, which writes itself. */
    private fun plainTyped(s: String) {
        inAddress = null
        if (s.isBlank()) {
            tokenKeys = StringBuilder()
            tokenText = ""
            tokenMixed = false
            return
        }
        val keys = tokenKeys ?: return
        keys.append(s)
        tokenText += s
        tokenMixed = true
    }

    /**
     * Whether the text since the last space before the caret is an address, or null when the
     * editor did not answer. With nothing typed since that space, its keys are followed from here.
     */
    private fun readAddress(): Boolean? {
        val text = beforeCaret(ADDRESS_LOOKBACK)?.text ?: return null
        val token = text.takeLastWhile { !it.isWhitespace() }
        if (token.isEmpty() && shown.isEmpty()) {
            tokenKeys = StringBuilder()
            tokenText = ""
            tokenMixed = false
        }
        return token.any { it in ADDRESS_MARKS }
    }

    /** Whether the editor's caret is in or after an address now, wherever it was last reported. */
    private fun caretInAddress(): Boolean {
        val before = beforeCaret(ADDRESS_LOOKBACK)?.text ?: return inAddress != false
        val after = field.textAfterCursor(ADDRESS_LOOKBACK) ?: ""
        return (before.takeLastWhile { !it.isWhitespace() } + after.takeWhile { !it.isWhitespace() })
            .any { it in ADDRESS_MARKS }
    }

    /**
     * Before key [s] ends a word with a capital: the engine keeps a name inside a sentence as
     * typed, but forgets the sentence at every reset, so the field tells it. [sync] tells it
     * where a word begins; here a read too early would hide a sentence just ended.
     */
    private fun noteBeforeName(s: String) {
        if (!vietnamese || shown.firstOrNull()?.isUpperCase() != true || s[0].isLetterOrDigit()) return
        val text = field.textBeforeCursor(SYNC_LENGTH + shown.length)?.toString() ?: return
        if (text.endsWith(shown)) engine.noteTextBefore(text.dropLast(shown.length))
    }

    /**
     * Types [cp] and returns what replaces the word shown: the text it finished, the word now
     * being typed, and the key itself when the engine left it.
     */
    private fun type(cp: Int, s: String, near: Touch = Touch.NONE, reach: Boolean = false): String {
        reachedBack = ""
        // Touch evidence only where words may change: it serves nothing else.
        val tapped = changing && near.letters.isNotEmpty()
        val typed = shown
        noteBeforeName(s)
        val took = if (tapped) engine.keyTapped(cp, near.letters, near.odds) else engine.key(cp)
        var commit = engine.takeCommit()
        val change = engine.takeChange()
        // A commit that rewrites the word shown (a learned correction, a slip fixed, a stray key
        // dropped) deletes it by length. Where the editor says the caret has left it, the word
        // stays as typed and the key goes in after it.
        if (typed.isNotEmpty() && commit.isNotEmpty() && !commit.startsWith(typed) && movedFrom(typed)) {
            engine.takeDroppedWord()
            engine.reset()
            shown = ""
            // Positions queued from the old caret would pass a later tap off as our own edit.
            expected.clear()
            caret = beforeCaret(0)?.caret ?: UNKNOWN
            // The keys followed in an address field were typed at the old place.
            forgetAddress()
            return typed + s
        }
        // A change within what this key commits replaces it there. One reaching into text written
        // before is left as it stands: the field there is not checked. The edit rewrites more of
        // the word than a key does, so the editor must still show the word where this class put
        // it. With the caret not known, the same word elsewhere could pass: the word stays as typed.
        val applies = change != null && commit.endsWith(change.first) && stands(shown)
        if (applies) commit = commit.dropLast(change!!.first.length) + change.second
        // A key moved across a Space changes the words before this commit too. The field must
        // still show them where this class wrote them, right before the word shown.
        val back = change?.first?.takeIf { reach && !applies && it.length > commit.length && it.endsWith(commit) }
            ?.dropLast(commit.length)
        val reaches = back != null && stands(back + typed)
        if (reaches) {
            reachedBack = back!!
            commit = change!!.second
        }
        // Left as typed, the change must not count as made, or the next one starts from it.
        if (change != null && !applies && !reaches) engine.editDropped()
        val word = engine.takeDroppedWord()
        // BiAn's changes are its own spelling, no slip of the finger.
        slipFixed = !engine.bian && (reaches || word.isNotEmpty() ||
            applies && EmojiList.fold(change!!.first) != EmojiList.fold(change.second))
        val preedit = engine.preedit()
        shown = preedit
        // The words before changed too: putting back this word alone would leave them so.
        if (word.isNotEmpty() && preedit.isEmpty() && !reaches) dropped = Dropped(commit, word)
        val left = if (took) "" else s
        // Offered only when the word ended the field: Backspace and the strip work from there.
        if (applies && preedit.isEmpty()) {
            val (old, new) = change!!
            fix = Fix(old.removeSuffix(s).trim(), new.removeSuffix(s).trim(), s, old + left, new + left)
        }
        if (preedit.isEmpty()) {
            val word = { t: String -> t.takeWhile { it.isLetter() } }
            engine.slipOffer()?.takeIf { offersWords }?.let { (old, new) ->
                offer = Offer(word(old), word(new), old + left, new + left)
            }
            // The engine's choices already end with a key it forwarded, such as "…".
            choices = engine.slipChoices().map { (old, new) ->
                val tail = if (old.endsWith(left)) "" else left
                Choice(word(new), old + tail, new + tail)
            }
        }
        return commit + preedit + left
    }

    /**
     * Replaces what the last key typed with [alt], as if [alt] had been typed instead: a long
     * press on `r` after "ca" turns "cả" into "ca4", not "cả4". Does nothing, and returns false,
     * once anything else happened since that key.
     */
    fun swapLast(alt: String): Boolean {
        swapped = null
        val l = last ?: return false
        // A popup held since before a pick: its key is no longer the last thing typed.
        if (picked || l.picked) return false
        forgetAddress()
        last = null
        dropped = null
        fixed = false
        return swap(l, alt).also { refresh() }
    }

    /**
     * Types [keys] from an empty word and returns what they write, as typing them gives it ("kiss"
     * shows "kis" until the word ends). A word still open is left in the engine, shown.
     */
    private fun replay(keys: String): String {
        engine.reset()
        val out = StringBuilder()
        var i = 0
        while (i < keys.length) {
            val cp = keys.codePointAt(i)
            val took = engine.key(cp)
            out.append(engine.takeCommit())
            // No change and no dropped word: the word was typed before; this only writes it again.
            if (engine.takeChange() != null) engine.editDropped()
            engine.takeDroppedWord()
            if (!took) out.appendCodePoint(cp)
            i += Character.charCount(cp)
        }
        shown = engine.preedit()
        return out.toString() + shown
    }

    private fun swap(l: LastKey, alt: String): Boolean {
        // A swap rewrites what the key wrote, which must still be just before the caret. Where keys
        // go in as typed (passwords) the key is all there is and nothing is asked.
        // Giving a pick's Space back rewrites more than the key: the picked word must still be there.
        val there = if (l.tookSpace) caretAfter(l.before + l.after) else (!vietnamese && !plainChosen) || stillAfter(l.after)
        if (!there) {
            // The key stays as typed; what stands before the caret is read again.
            lost()
            return false
        }
        val r = l.restored
        // The keys and the mark must still be there, unit for unit, as the editor says: this edit
        // deletes more than the key. Unchecked, only the mark is swapped, as for any alternate.
        if (r != null && alt.none { it in ADDRESS_MARKS } && caretAfter(r.keys + l.after)) {
            // As if the alternate had been typed: no address mark, so the keys type the word again,
            // or, typed partly in English, the word comes back as it showed.
            val text = if (r.mixed) {
                engine.reset()
                shown = ""
                r.text + alt
            } else {
                replay(r.keys + alt)
            }
            moved(text.length - r.keys.length - l.after.length)
            field.replace(r.keys.length + l.after.length, text)
            inAddress = false
            tokenKeys = StringBuilder(r.keys + alt)
            tokenText = text
            tokenMixed = r.mixed
            // What the alternate wrote is no longer one key's doing.
            last = null
            return true
        }
        if (!l.viaEngine) {
            val closes = alt in CLOSING
            val spaced = l.tookSpace && l.after.endsWith(" ")
            val text = when {
                !l.tookSpace -> alt
                !closes -> " $alt"
                spaced -> "$alt "
                else -> alt
            }
            moved(text.length - l.after.length)
            field.replace(l.after.length, text)
            last = if (spaced && closes) {
                LastKey(viaEngine = false, before = l.before, after = text, spaceAfterWord = false, tookSpace = true)
            } else {
                LastKey(viaEngine = false, before = "", after = text, spaceAfterWord = false)
            }
            return true
        }
        val cp = alt.codePointAt(0)
        val single = Character.charCount(cp) == alt.length
        if (l.finished && single && !Character.isLetterOrDigit(cp) && l.after.endsWith(l.key)) {
            // The word is finished as the engine finished it, which retyping from what it showed
            // may not repeat ("kiss" shows "kis" until the word ends): only the key changes.
            val after = l.after.dropLast(l.key.length) + alt
            edit(l.after, after)
            last = LastKey(viaEngine = true, l.before, after, spaceAfterWord = false, key = alt, finished = true)
            return true
        }
        engine.rebuild(l.before)
        if (single && engine.preedit() == l.before) {
            val after = type(cp, alt)
            edit(l.after, after)
            dropped?.caret = beforeCaret(0)?.caret
            last = LastKey(viaEngine = true, before = l.before, after = after, spaceAfterWord = false)
        } else {
            // The engine cannot take the word back as it was: the word, then the alternate as typed.
            engine.reset()
            shown = ""
            edit(l.after, l.before + alt)
            last = LastKey(viaEngine = false, before = "", after = alt, spaceAfterWord = false)
        }
        return true
    }

    fun backspace() {
        bianEnded = null
        backspaceKey()
        keep()
        refresh()
    }

    private fun backspaceKey() {
        val s = swapped
        swapped = null
        if (s != null && vietnamese && takeBackEmoji(s.first, s.second)) return
        // Right after a swipe the first Backspace takes the whole word, as the swipe wrote it whole.
        val sw = swipedShown()
        swiped = null
        if (sw != null && caretAfter(shown) && engine.takeBackSwipe() != null) {
            edit(shown, "")
            shown = ""
            last = null
            return
        }
        forgetAddress()
        val l = last
        last = null
        val d = dropped
        dropped = null
        val wasPicked = picked
        picked = false
        if (wasPicked && follows && reopenAfterPick()) return
        val f = fix
        fixed = false
        // The engine alone knows whether the last key moved keys across a Space.
        if (vietnamese && !needsSync && putBackSpaceSlip()) return
        if (f != null && vietnamese && takeBackFix(f)) {
            onTakenBack?.invoke(f.typed)
            return
        }
        if (follows && needsSync) sync()
        // Right after Space dropped stray keys: put the word back as it was, open to type on.
        // Caret reports come late, merged or not at all, so the editor itself must say the caret
        // is still where the Space left it, with what the Space wrote before it.
        val here = if (vietnamese && d != null && shown.isEmpty() && d.caret != null) {
            beforeCaret(d.committed.length)
        } else {
            null
        }
        if (d != null && here != null && here.caret == d.caret && here.text == d.committed) {
            // Positions queued before this point may be ones the editor never reported.
            expected.clear()
            caret = here.caret
            edit(d.committed, d.word)
            engine.reopen(d.word)
            if (engine.preedit() == d.word) {
                shown = d.word
            } else {
                engine.reset()
            }
            return
        }
        if (vietnamese && engine.bian && !needsSync && shown.isEmpty()) {
            val word = engine.openLast()
            val after = word?.let { field.textBeforeCursor(1)?.firstOrNull() ?: ' ' }
            if (word != null && after != null && !after.isLetterOrDigit() && stands("$word$after")) {
                moved(-1)
                field.replace(1, "")
                shown = word
                return
            }
            engine.reset()
        }
        // A word Space changed is given back above; this is a word Space only ended.
        if (d == null && l != null && reopenAfterSpace(l)) return
        if (followsEnglish && shown.isNotEmpty() && engine.backspace()) {
            // Keys are never rewritten here, so the app deletes: a selection made since, not
            // reported yet, goes as the user meant.
            val gone = shown.length - engine.preedit().length
            shown = engine.preedit()
            moved(-gone)
            field.sendBackspace()
            // A next word can be picked again, if the Space before it is still there.
            if (shown.isEmpty()) last = LastKey(viaEngine = false, before = "", after = " ", spaceAfterWord = false)
            return
        }
        if (vietnamese && shown.isNotEmpty()) {
            if (applied(engine.backspace())) {
                // The words after the one before are offered again, to pick after its Space.
                if (engine.bian && shown.isEmpty() && caretAfter(" ")) {
                    last = LastKey(viaEngine = false, before = "", after = " ", spaceAfterWord = false)
                }
                return
            }
        }
        engine.reset()
        shown = ""
        field.sendBackspace()
        // The app decides what goes; read the word again before the next letter.
        caret = UNKNOWN
        expected.clear()
        needsSync = follows
    }

    /**
     * Right after a Space that ended a word, where words may change: deletes the Space and takes
     * the word back to type on, as the Linux keyboard does. The engine then counts what is typed
     * over it as a correction of that word. Only where the field still ends with what the Space
     * wrote; false otherwise, for an ordinary Backspace.
     */
    private fun reopenAfterSpace(l: LastKey): Boolean {
        if (!vietnamese || !changing || !l.viaEngine || l.key != " " || shown.isNotEmpty()) return false
        if (!l.after.endsWith(" ")) return false
        val before = l.after.dropLast(1)
        val word = before.takeLastWhile { it.isLetter() }
        if (word.isEmpty() || !caretAfter(l.after)) return false
        moved(-1)
        field.replace(1, "")
        engine.reopen(word)
        if (engine.preedit() == word) {
            shown = word
        } else {
            engine.reset()
            needsSync = true
        }
        return true
    }

    /**
     * Right after a pick: deletes only the Space it added and opens the picked word to type on,
     * as after a Space, if the field still ends with what the pick wrote. False otherwise, for
     * an ordinary Backspace.
     */
    private fun reopenAfterPick(): Boolean {
        // Only where the pick left the caret: the same text elsewhere, or a selection, is not it.
        if (shown.isNotEmpty() || !pickWrote.endsWith(" ") || !caretAfter(pickWrote)) return false
        moved(-1)
        field.replace(1, "")
        val word = pickWrote.dropLast(1).takeLastWhile { it.isLetter() || followsEnglish && it == '\'' }
        if (word.isEmpty()) return true
        engine.reopen(word)
        if (engine.preedit() == word) {
            shown = word
            if (pickedFrom.isNotEmpty() && pickedFrom != word) {
                typedBack = pickedFrom
                typedBackFor = word
                typedBackOthers = pickedOver
            }
        } else {
            engine.reset()
            needsSync = true
        }
        return true
    }

    /**
     * The word typed before a pick, tapped after Backspace opened the picked word: puts it back
     * in its place, open to type on, as it was before the pick.
     */
    private fun putTypedBack(typed: String): Boolean {
        val word = shown
        if (!caretAfter(word)) return false
        typedBack = null
        last = null
        dropped = null
        fixed = false
        picked = false
        edit(word, typed)
        engine.reset()
        shown = ""
        sync()
        refresh()
        return true
    }

    /**
     * Right after a word Đoán dấu changed: puts back the word as typed, open to type on, if the
     * field still ends with what the change wrote. Otherwise lets the engine go and returns false
     * for an ordinary Backspace.
     */
    private fun takeBackFix(f: Fix): Boolean {
        if (!caretAfter(f.new)) {
            engine.reset()
            shown = ""
            return false
        }
        if (engine.undoFix() == f.new) {
            shown = engine.preedit()
            edit(f.new, shown)
            return true
        }
        // The engine cannot take it back: put the text back as it was, and read the word again.
        engine.reset()
        shown = ""
        edit(f.new, f.old.removeSuffix(f.key))
        needsSync = true
        return true
    }

    /**
     * The strip's take-back of [made]: the word comes back as typed, followed again by the key
     * that ended it, in one edit. False, changing nothing, when that change can no longer be
     * taken back, as when another word changed while the button was held.
     */
    fun takeBack(made: Fix): Boolean {
        val f = fix ?: return false
        if (f !== made || !vietnamese) return false
        last = null
        dropped = null
        picked = false
        fixed = false
        if (!caretAfter(f.new)) {
            engine.reset()
            shown = ""
            refresh()
            return false
        }
        if (engine.undoFix() == f.new) {
            shown = engine.preedit()
            // The engine ends the word again with the same key, now left as typed.
            edit(f.new, type(f.key.codePointAt(0), f.key))
        } else {
            engine.reset()
            shown = ""
            edit(f.new, f.old)
        }
        endedBySpace(f.key)
        refresh()
        onTakenBack?.invoke(f.typed)
        return true
    }

    /**
     * The strip's tap on [made]: replaces the word before the last with the fix offered for it,
     * in one edit. False, changing nothing, once the offer is gone or the field no longer ends
     * with what it would replace.
     */
    fun takeOffer(made: Offer): Boolean {
        val o = offer ?: return false
        if (o !== made || !vietnamese) return false
        if (engine.bian) return swapReading()
        last = null
        dropped = null
        picked = false
        fixed = false
        if (!caretAfter(o.old) || engine.takeSlipOffer() == null) {
            refresh()
            return false
        }
        edit(o.old, o.new)
        endedBySpace(o.new)
        refresh()
        return true
    }

    /** After a BiAn key: offers the word it ended in the other language, where its keys leave a doubt. */
    private fun offerReading(was: String = lastWord()) {
        if (!vietnamese || !engine.bian || !suggesting || !offersWords || needsSync || shown.isNotEmpty()) return
        val other = engine.otherReading() ?: return
        offer = Offer(was, other, "", "")
    }

    private fun lastWord(): String {
        if (!engine.bian || engine.otherReading() == null) return ""
        val before = field.textBeforeCursor(SYNC_LENGTH)?.toString().orEmpty()
        return before.trimEnd { !it.isLetter() }.takeLastWhile { it.isLetter() }
    }

    /** The strip's tap on what [offerReading] offers; the word it replaces is then offered. */
    private fun swapReading(): Boolean {
        fixed = false
        val (old, new) = engine.swapReading() ?: return false
        if (!caretAfter(old)) {
            // Back as the field has it.
            engine.swapReading()
            refresh()
            return false
        }
        edit(old, new)
        // As a key that ended the word: Backspace, a mark or a Space after it is the engine's.
        last = LastKey(viaEngine = true, before = "", after = new, spaceAfterWord = false, finished = true, picked = true)
        bianEnded = new.takeIf { it.endsWith(" ") }
        keep()
        offerReading(was = new.trim { !it.isLetter() })
        refresh()
        return true
    }

    /**
     * Backspace right after keys moved across a Space: the words go back as typed, in one edit.
     * False, changing nothing, once the field no longer ends as the move left it.
     */
    private fun putBackSpaceSlip(): Boolean {
        val (old, new) = engine.undoSpaceSlip() ?: return false
        // The engine names the words from where they differ, before the word it shows.
        if (!caretAfter(old + shown)) {
            // The engine took the move back but the field cannot: start afresh from the field.
            engine.reset()
            shown = ""
            needsSync = true
            return false
        }
        val before = old + shown
        shown = engine.preedit()
        edit(before, new + shown)
        return true
    }

    /**
     * The strip's tap on choice [k]: puts that word in place of the one just ended, in one edit.
     * False, changing nothing, once the field no longer ends with what it would replace.
     */
    private fun takeChoice(k: Int): Boolean {
        val choice = choices.getOrNull(k) ?: return false
        last = null
        dropped = null
        picked = false
        fixed = false
        if (!caretAfter(choice.old) || engine.takeSlipChoice(k) == null) {
            refresh()
            return false
        }
        edit(choice.old, choice.new)
        endedBySpace(choice.new)
        refresh()
        return true
    }

    /**
     * After the strip wrote [text]: its Space counts as just typed, so a next word can be picked
     * and a second Space is the double-space period.
     */
    private fun endedBySpace(text: String) {
        if (text.endsWith(" ")) last = LastKey(viaEngine = false, before = "", after = " ", spaceAfterWord = true)
    }

    /**
     * Before the Enter key: lets the engine finish the word, which may change it (a tone typed
     * after the final consonant moves onto the vowel). Returns whether the caller still sends
     * Enter to the app.
     */
    fun enter(): Boolean {
        val spaced = last?.let { it.viaEngine && it.key != " " && it.after.endsWith(" ") } == true
        slipFixed = false
        forgetAddress()
        swiped = null
        last = null
        swapped = null
        dropped = null
        fixed = false
        picked = false
        if (vietnamese && !needsSync && engine.bian) return enterBian(spaced)
        if (!vietnamese || needsSync || shown.isEmpty()) {
            // The app starts a new line: the words likely after the last one no longer apply.
            engine.reset()
            if (!vietnamese) shown = ""
            refresh()
            return true
        }
        return !applied(engine.enter()).also { refresh() }
    }

    /**
     * Enter in BiAn: an English word typed goes back to its keys even here, as BiAn shows it
     * wrong rather than plain, and the Space a tone key wrote ([spaced]) goes, as nothing follows it.
     */
    private fun enterBian(spaced: Boolean): Boolean {
        endBian()
        if (spaced && stands(" ")) edit(" ", "")
        refresh()
        return true
    }

    /** Ends the BiAn word being typed, with the words before it when they were one in English. */
    private fun endBian() {
        kept = null
        val before = shown
        engine.enter()
        val commit = engine.takeCommit()
        val change = engine.takeChange()
        engine.reset()
        shown = ""
        val back = change?.first?.takeIf { it.endsWith(commit) }?.dropLast(commit.length)
        if (back != null && stands(back + before)) {
            edit(back + before, change.second)
        } else if (before.isNotEmpty() && !movedFrom(before)) {
            edit(before, commit)
        }
    }

    /**
     * In BiAn, types the next word in Telex, for a name its keys cannot type. A word being typed
     * ends where it is.
     */
    fun typeTelexWord() {
        if (!vietnamese || !engine.bian) return
        if (needsSync) sync()
        kept = null
        val before = shown
        engine.typeTelexWord()
        val commit = engine.takeCommit()
        shown = engine.preedit()
        last = null
        if (stands(before)) edit(before, commit + shown)
        refresh()
    }

    /** The Ctrl key: see [WordEngine.tapAsTyped]. */
    fun tapAsTyped() {
        if (!vietnamese || !engine.bian) return
        if (needsSync) sync()
        slipFixed = false
        swapped = null
        dropped = null
        fixed = false
        val change = engine.tapAsTyped()
        if (change != null) {
            val (old, new) = change
            picked = false
            if (stands(old)) {
                shown = engine.preedit()
                edit(old, new)
                // Taken back, the word is ended again, and Backspace or a Space after it is the engine's.
                val ended = shown.isEmpty()
                last = if (ended) LastKey(viaEngine = true, before = "", after = new, spaceAfterWord = false, finished = true, picked = true) else null
                bianEnded = new.takeIf { ended && it.endsWith(" ") }
                keep()
            } else {
                lost()
            }
        }
        refresh()
    }

    /** Whether Ctrl is on: the word is typed as its keys. */
    val asTyped: Boolean get() = vietnamese && engine.bian && !needsSync && engine.asTyped()

    /** Ends the word being typed, before a key the app handles itself, such as Tab. */
    fun endWord() {
        slipFixed = false
        forgetAddress()
        swiped = null
        last = null
        swapped = null
        dropped = null
        fixed = false
        picked = false
        if (vietnamese && !needsSync && (shown.isNotEmpty() || engine.bian) && caretAfter(shown)) finishWord() else engine.reset()
        shown = ""
        // The key may put text here or move to another field: read before the next letter.
        kept = null
        needsSync = true
        refresh()
    }

    /** Puts what the engine did to the word shown into the field; returns [took]. */
    private fun applied(took: Boolean): Boolean {
        val commit = engine.takeCommit()
        // Enter often sends the message at once, where a change could not be taken back: the
        // word stays as typed.
        if (engine.takeChange() != null) engine.editDropped()
        // A key the engine left without finishing a word changed nothing it showed.
        if (!took && commit.isEmpty()) return false
        val before = shown
        shown = engine.preedit()
        edit(before, commit + shown)
        return took
    }

    /**
     * For the key chooser: how well each of [keys] continues the word (" ", the space bar: how well
     * the word ends there), or null where keys go in
     * as typed or no word is being typed. After a caret move the word is read back now rather
     * than at the key, which would read it anyway.
     */
    fun rankKeys(keys: List<String>): DoubleArray? {
        if (!vietnamese || inAddress == true) return null
        if (needsSync) sync()
        // A word's first letter, weighed by the words after the ones before, was right about as
        // often as wrong on the tap bench: distance alone does better there.
        // The word as last shown, not read again: another read on the touch path could fail.
        if (shown.isEmpty()) return null
        // VNI digits that change nothing stay in the word as typed, and the core weighs words,
        // not numbers: "100" would rank a first letter, "ca0" would rank Space as "ca".
        if (shown.any { !it.isLetter() }) return null
        return engine.rankKeys(keys.joinToString(""), learnedHere)
    }

    /** The app reports where the selection is now. */
    /**
     * The keyboard itself moved the caret to [start]..[end] (the space-bar trackpad), -1 when
     * not known: never a late report of an edit of ours, so the word ends there.
     */
    fun caretMoved(start: Int, end: Int) {
        expected.clear()
        dropped = null
        selectionChanged(start, end)
    }

    fun selectionChanged(start: Int, end: Int) {
        ownReport = false
        if (start == end && expected.take(start, ::caretStillOurs)) {
            caret = start
            ownReport = true
            return
        }
        if (stillAfterSpace(start, end)) return
        wordGoneAt = UNKNOWN
        forgetAddress()
        swapped = null
        expected.clear()
        last = null
        picked = false
        fixed = false
        // The app sent the message with its own button and emptied the field: unlike a moved
        // caret, nothing can take the last word back now.
        val sent = sendsMessages && start == 0 && end == 0 && caret > 0 &&
            field.textAfterCursor(1)?.isEmpty() == true
        // A selection may run backwards; a key replaces it from its first end.
        caret = minOf(start, end)
        if (sent) engine.messageSent() else engine.reset()
        shown = ""
        // With text selected the next key replaces it, so there is no word to continue.
        needsSync = if (vietnamese) start == end else followsEnglish
        if (sent) kept = null
        if (needsSync) resume(caret)
        refresh()
    }

    /**
     * Where a key that writes later was typed: the editor's selection when it said, this class's
     * count of the caret then, and whether text was selected.
     */
    class Mark internal constructor(
        internal val start: Int,
        internal val end: Int,
        internal val fromEditor: Boolean,
        internal val count: Int,
        internal val selected: Boolean,
    ) {
        /** Whether it is a caret, not a selection the key would replace. */
        val caret: Boolean get() = !selected && start == end
    }

    // The editor's last report was the place our newest edit left the caret.
    private var ownReport = false

    /**
     * The character before the caret, known without asking the editor: the end of the word being
     * typed, once the editor reported the caret where our newest edit left it; null otherwise.
     */
    fun letterBeforeCaret(): Char? {
        if (!ownReport || expected.size > 0 || shown.isEmpty()) return null
        return shown.last().takeIf { it.isLetterOrDigit() }
    }

    /**
     * Where a key that writes later (the lift mode) is typed: the editor's own selection, as
     * this class's count can be wrong (an edit the editor refused, a Backspace it handled);
     * this class's count when the editor cannot say; null when neither knows.
     */
    fun mark(): Mark? {
        val count = expected.lastOrNull() ?: caret
        field.selection()?.let { (a, b) -> return Mark(a, b, fromEditor = true, count = count, selected = a != b) }
        if (count == UNKNOWN) return null
        // Some editors say text is selected without saying where.
        val selected = beforeCaret(0)?.selected == true
        return Mark(count, count, fromEditor = false, count = count, selected = selected)
    }

    /**
     * Whether the selection is still [mark], so the key typed there may be written: a selection
     * made since, or a move, may not be reported yet or may pass for one of our own edits. An
     * editor that cannot answer now is believed, as a key written at once would be, unless this
     * class saw the caret move.
     */
    fun stillAt(mark: Mark): Boolean {
        val count = expected.lastOrNull() ?: caret
        val counted = mark.count == UNKNOWN || count == mark.count
        if (mark.fromEditor) return field.selection()?.let { it.first == mark.start && it.second == mark.end } ?: counted
        if (!counted) return false
        val here = beforeCaret(0) ?: return true
        if (here.selected != mark.selected) return false
        return here.caret < 0 || here.caret == mark.start
    }

    /**
     * Whether the editor's caret is where our newest edit left it, for a report too late to be
     * trusted unasked. An editor that cannot say is believed, as before reports had an age.
     */
    private fun caretStillOurs(): Boolean {
        val here = beforeCaret(0) ?: return true
        return !here.selected && here.caret == expected.lastOrNull()
    }

    /**
     * With an undo of a Space pending, whether a caret report changes nothing: reports come late
     * or merged, so the editor is asked. Still where the Space left it, with what the Space wrote,
     * the report is an old one and the engine keeps the word it dropped. Anywhere else the undo
     * ends, as the engine's own reset ends it: a word back after the caret left is a new word.
     */
    private fun stillAfterSpace(start: Int, end: Int): Boolean {
        val d = dropped ?: return false
        val here = if (start == end && d.caret != null) beforeCaret(d.committed.length) else null
        if (here == null || here.selected || here.caret != d.caret || here.text != d.committed) {
            dropped = null
            fixed = false
            return false
        }
        // The editor said where its caret is. Our reports still due stay queued, as they come late,
        // unless the queue did not foresee this caret (the app edited the text itself).
        if ((expected.lastOrNull() ?: caret) != here.caret) expected.clear()
        caret = here.caret
        refresh()
        return true
    }

    /** Ends the word being typed as the engine says, before text it does not take. */
    private fun finishWord() {
        maybeInside = false
        if (engine.bian) return endBian()
        if (shown.isEmpty()) {
            engine.reset()
            return
        }
        val before = shown
        engine.commitWord()
        val commit = engine.takeCommit()
        engine.reset()
        shown = ""
        edit(before, commit)
    }

    private fun sync() {
        needsSync = false
        // Text selected since the move is replaced by the next key: no word to continue, and a
        // word read before it would have the engine delete outside the selection.
        val selected = beforeCaret(0)?.selected == true
        if (!vietnamese) maybeInside = insideWord(selected)
        if (selected || resume()) return
        if (inFilled()) {
            engine.reset()
            shown = ""
            maybeInside = false
            return
        }
        val before = field.textBeforeCursor(SYNC_LENGTH)?.toString()?.let(::plainSpaces) ?: ""
        val word = engine.rebuild(before)
        // A word the engine would hold differently ("café" as "cafe") stays as the field shows
        // it: typing on it would rewrite its marks.
        shown = if (engine.preedit() == word) word else ""
        if (shown.isEmpty() && word.isNotEmpty()) engine.reset()
        engine.noteTextBefore(before.removeSuffix(word))
        if (vietnamese) maybeInside = shown.isNotEmpty()
    }

    /** Whether a word goes on after the caret, or the next key would replace the rest of one. */
    private fun insideWord(selected: Boolean): Boolean {
        val after = field.textAfterCursor(2) ?: ""
        val first = after.firstOrNull()
        return first?.isLetterOrDigit() == true ||
            (first == '\'' || first == '’') && after.getOrNull(1)?.isLetter() == true ||
            selected && field.textBeforeCursor(1)?.lastOrNull()?.let { it.isLetterOrDigit() || it == '\'' || it == '’' } == true
    }

    private fun edit(old: String, new: String) {
        val (delete, insert) = suffixEdit(old, new)
        if (delete == 0 && insert.isEmpty()) return
        // Counted first: an editor in this process (the settings' try field) reports the caret
        // before replace returns, and that report must read as ours.
        moved(insert.length - delete)
        field.replace(delete, insert)
    }

    private fun moved(delta: Int) {
        if (caret == UNKNOWN) return
        // From where our newest edit left it: a late report sets [caret] back to an older place.
        caret = (expected.lastOrNull() ?: caret) + delta
        expected.addLast(caret)
    }

    companion object {
        private const val UNKNOWN = -1
        private const val ASCII_MAX = 127

        /** How far back a held Backspace reads for its word: longer than any word. */
        private const val MAX_WORD_BACK = 256

        /** In [offeredAt]: the word typed before a pick, which the engine does not offer. */
        private const val TYPED_BACK = -1

        /** In [offeredAt]: a word offered with the last pick, picked again from the word typed. */
        private const val OFFERED_BEFORE = -2

        /** In [offeredAt]: another word the last swipe may mean. */
        private const val SWIPED = -3

        /** In [offeredAt]: less the place of a word in [choices], the first being this. */
        private const val SLIP_CHOICE = -100
        private const val NO_BREAK = '\u00A0'

        /** Marks found in web addresses and seldom in a search typed in Vietnamese. */
        private const val ADDRESS_MARKS = ".:/?=&#@"

        /** How far back an address may begin, when this class did not see it typed. */
        private const val ADDRESS_LOOKBACK = 256

        /** Marks that end a word, which after a pick go where its Space was. */
        private val CLOSING = setOf(".", ",", ";", ":", "!", "?", ")", "]", "}", "…")

        /** The keys that only add a mark, in Telex or VNI: other Telex mark keys are letters too. */
        private val MARK_KEYS = setOf("f", "s", "r", "x", "j", "z", "w") + ('0'..'9').map(Char::toString)

        /** Grave, acute, hook above, tilde and dot below, as combining marks. */
        private const val TONES = "\u0300\u0301\u0309\u0303\u0323"

        /** Enough for the engine's longest word plus the character before it. */
        private const val SYNC_LENGTH = 40

        /**
         * The smallest edit turning [old] into [new]: how many UTF-16 units to delete from the
         * end of [old], and what to insert. The shared prefix stays, so the app redraws less.
         */
        fun suffixEdit(old: String, new: String): Pair<Int, String> {
            var i = 0
            while (i < old.length && i < new.length) {
                val a = old.codePointAt(i)
                if (a != new.codePointAt(i)) break
                i += Character.charCount(a)
            }
            return (old.length - i) to new.substring(i)
        }
    }
}

/**
 * The caret places our own edits will leave, oldest first, each with when it was queued. An
 * editor that never reports one (some coalesce or skip reports) would otherwise leave it here for
 * good, and a later move of the user's to that very place would read as our report: the next key
 * then edits a word that is not there.
 */
private class CaretQueue(private val clock: () -> Long) {
    private val places = ArrayDeque<Int>()
    private val times = ArrayDeque<Long>()
    private var vouchedAt = Long.MIN_VALUE
    private var backlogAt = Long.MIN_VALUE

    val size get() = places.size

    fun lastOrNull(): Int? = places.lastOrNull()

    fun addLast(place: Int) {
        places.addLast(place)
        times.addLast(clock())
    }

    fun removeLast() {
        places.removeLast()
        times.removeLast()
    }

    fun clear() {
        places.clear()
        times.clear()
    }

    /**
     * Whether a report of [place] is ours, dropping it and every older place. The newest place
     * always is: the caret is then where our edits left it, whoever moved it. An older one is
     * while a report of it could still be on its way; past that, only if [stillOurs] says the
     * caret is still where our edits left it, as it is when the app was just slow.
     */
    fun take(place: Int, stillOurs: () -> Boolean): Boolean {
        val i = places.indexOf(place)
        if (i < 0) return false
        // The oldest queueing is the one a report takes, so its age decides: a younger queueing
        // of the same place must not vouch for it. An answer that the caret was ours covers the
        // places queued before it while the stalled app's backlog arrives, so it is asked once,
        // not per report; a tap comes far later than that backlog and is asked about again.
        // The backlog keeps the answer good as long as it keeps coming: the keyboard's own work
        // after each report spaces it out.
        val vouched = times[i] <= vouchedAt && clock() - backlogAt <= BACKLOG_MS
        val late = clock() - times[i] > MAX_WAIT_MS
        if (place != places.last() && late) {
            if (!vouched) {
                if (!stillOurs()) return false
                vouchedAt = clock()
            }
            backlogAt = clock()
        }
        repeat(i + 1) {
            places.removeFirst()
            times.removeFirst()
        }
        return true
    }

    companion object {
        // Reports come within tens of milliseconds. Later than this the editor is asked where its
        // caret is, a read kept off the usual path because it can block in a busy app; taking a
        // slow report for a move would read the word back, pasted text and lost keys included.
        const val MAX_WAIT_MS = 1000L

        // Reports held up by a stall arrive together once it ends, spaced only by the keyboard's own
        // reads after each; a finger tapping a place comes later than that.
        const val BACKLOG_MS = 300L
    }
}
