package io.github.ngosen.keyboard

/**
 * When the bar shows what an autofill service offers for a field, and whether the field's text
 * came from it: a user name filled in is no word to learn or to put marks on.
 */
class FillOffer {
    private var offered = false
    private var typed = false

    /**
     * How far from the field's start text reaches that was there with something offered and
     * nothing typed; 0 when there is none.
     */
    var filledTo = 0
        private set

    /** All of the filled text is selected: what is typed next takes its place. */
    var allSelected = false

    /** Input starts; [restarting] in the field it was already in. */
    fun field(restarting: Boolean) {
        allSelected = false
        if (restarting) return
        offered = false
        typed = false
        filledTo = 0
    }

    /** Suggestions came, with the caret at [caret] (-1 when not known). */
    fun offered(caret: Int) {
        offered = true
        caretAt(caret)
    }

    fun caretAt(caret: Int) {
        if (offered && !typed && caret > filledTo) filledTo = caret
    }

    /** The user wrote or deleted something: the bar goes back to words. */
    fun typed() {
        typed = true
        if (allSelected) filledTo = 0
        allSelected = false
    }

    /** The field holds nothing any more, as when it opened. */
    fun emptied() {
        typed = false
        filledTo = 0
    }

    /** Whether an empty field would change anything, so the editor is asked only then. */
    val asksEmpty: Boolean get() = offered && (typed || filledTo > 0)

    /** Whether suggestions may take the words' place in the bar. */
    val shows: Boolean get() = !typed
}
