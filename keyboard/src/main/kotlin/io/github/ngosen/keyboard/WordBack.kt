package io.github.ngosen.keyboard

/** What a held Backspace deletes before the caret once it takes whole words. */
object WordBack {
    /**
     * How many UTF-16 units of [before] go: the spaces before the caret and the word before
     * them, or a run of punctuation or emoji; a line break goes alone, so lines never merge.
     * Text that is not empty always loses something, so a held Backspace never stalls.
     */
    fun length(before: CharSequence): Int {
        val n = before.length
        if (n == 0) return 0
        if (n >= 2 && before[n - 2] == '\r' && before[n - 1] == '\n') return 2
        if (isBreak(before[n - 1])) return 1
        var i = n
        // Every kind of space: a narrow no-break space in a number, an ideographic space.
        while (i > 0 && isSpace(before[i - 1])) i--
        if (i == 0 || isBreak(before[i - 1])) return n - i
        // Character by character with the marks and joiners after it, so "❤️" goes whole and
        // an accent written apart stays on a letter that stays.
        var word: Boolean? = null
        while (i > 0) {
            var base = i
            while (base > 0 && joins(before[base - 1])) base--
            if (base == 0) {
                i = 0
                break
            }
            val c = before[base - 1]
            if (isSpace(c) || isBreak(c)) {
                // Marks after a space, alone at the caret, go on their own.
                if (word == null) i = base
                break
            }
            val isWord = c.isLetterOrDigit()
            if (word == null) word = isWord else if (word != isWord) break
            i = base - 1
        }
        return if (i < n) n - i else Character.charCount(Character.codePointBefore(before, n))
    }

    private fun isBreak(c: Char) = c == '\n' || c == '\r' || c == '\u2028' || c == '\u2029'

    private fun isSpace(c: Char) = (c.isWhitespace() || c == ZERO_WIDTH_SPACE) && !isBreak(c)

    // Vietnamese may come as a letter plus combining marks; emoji carry selectors and joiners.
    private fun joins(c: Char) = c != ZERO_WIDTH_SPACE && Character.getType(c).let {
        it == Character.NON_SPACING_MARK.toInt() || it == Character.COMBINING_SPACING_MARK.toInt() ||
            it == Character.ENCLOSING_MARK.toInt() || it == Character.FORMAT.toInt()
    }

    private const val ZERO_WIDTH_SPACE = '\u200B'
}
