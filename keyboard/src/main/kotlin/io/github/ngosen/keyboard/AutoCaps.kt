package io.github.ngosen.keyboard

/**
 * Whether the next letter is a capital, decided from the text before the caret and the capital
 * flags the field asks for, as `android.text.TextUtils.getCapsMode` decides it. The editor's own
 * answer (`getCursorCapsMode`) is not used: some apps' fields answer "capital" everywhere, which
 * turned Shift on after every letter (the search field of Xiaomi's launcher). Laban and AOSP
 * LatinIME decide from the text too.
 */
object AutoCaps {
    private const val CAP_CHARACTERS = 0x1000
    private const val CAP_WORDS = 0x2000
    private const val CAP_SENTENCES = 0x4000

    /**
     * [before] is the text before the caret, or null when the editor gave none; [caret] is where
     * the caret is, or -1 when not known. An editor may answer with less than it has: text that
     * ends short of the field's start says nothing about what lies before it. Without [starts], only
     * a field that wants every letter a capital gets one: the starts are left to the user's Shift.
     */
    fun here(inputType: Int, before: CharSequence?, caret: Int = -1, starts: Boolean = true): Boolean {
        val wanted = inputType and (CAP_CHARACTERS or CAP_WORDS or CAP_SENTENCES)
        if (wanted == 0) return false
        if (wanted and CAP_CHARACTERS != 0) return true
        if (!starts) return false
        val text = before ?: return caret == 0
        // With the caret not known, the answer is taken as all there is, as before.
        val whole = caret < 0 || text.length >= caret
        // Quotes and opening brackets before the caret belong to what comes next.
        var i = text.length
        while (i > 0 && opening(text[i - 1])) i--
        var j = i
        while (j > 0 && (text[j - 1] == ' ' || text[j - 1] == '\t')) j--
        if (j == 0) return whole
        if (text[j - 1] == '\n') return true
        if (wanted and CAP_SENTENCES == 0) return i != j
        // A sentence starts after its end mark and a space, not right after the mark.
        if (i == j) return false
        while (j > 0 && closing(text[j - 1])) j--
        if (j == 0) return false
        return when (text[j - 1]) {
            '?', '!' -> true
            // "a.b. " is no sentence end: a period after a run of letters that follows one is.
            '.' -> !abbreviation(text, j - 1, whole)
            else -> false
        }
    }

    /** Letters back to the text's start may be part of an abbreviation the answer cut off. */
    private fun abbreviation(text: CharSequence, period: Int, whole: Boolean): Boolean {
        var k = period - 1
        while (k >= 0) {
            val c = text[k]
            if (c == '.') return true
            if (!Character.isLetter(c)) return false
            k--
        }
        return !whole
    }

    private fun opening(c: Char) = c == '"' || c == '\'' || Character.getType(c) == Character.START_PUNCTUATION.toInt()

    private fun closing(c: Char) = c == '"' || c == '\'' || Character.getType(c) == Character.END_PUNCTUATION.toInt()
}
