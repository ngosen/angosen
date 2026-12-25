package io.github.ngosen.keyboard

/**
 * Follows the words typed in English mode, to offer [words] for them. Every key stays as typed:
 * the text a [Composer] writes is the same with it as without.
 */
class EnglishEngine : WordEngine {
    /** Null until the list is read; words are followed all the same. */
    var words: EnglishWords? = null

    private var typed = ""

    /** The word before, "" where a sentence starts or it is not known. */
    private var before = ""

    /** What [before] was for the word ended last, should that one be opened again. */
    private var beforeLast = ""

    /** In a run that is no word, as "3rd", "a@b" or "site.com", up to the next space. */
    private var inOther = false

    /** A space came right before the word, or the caret with none begun: a next word fits there. */
    private var spaced = false

    private var commit = ""

    override fun newField() = reset()

    override fun reset() {
        typed = ""
        before = ""
        beforeLast = ""
        inOther = false
        spaced = false
        commit = ""
    }

    override fun key(codePoint: Int): Boolean {
        commit = ""
        val space = Character.isWhitespace(codePoint)
        if (inOther && !space) return false
        if (Character.isLetter(codePoint) || typed.isNotEmpty() && codePoint in APOSTROPHES) {
            typed += String(Character.toChars(codePoint))
            return true
        }
        endWord()
        spaced = space
        when (codePoint.toChar()) {
            '\n', '!', '?', '…' -> before = ""
            in WITHIN -> Unit
            else -> if (!space) {
                before = ""
                inOther = true
            }
        }
        if (space) inOther = false
        return false
    }

    /** The word goes on in [commit]; a Space or a comma after no word leaves [before] alone. */
    private fun endWord() {
        commit = typed
        typed = ""
        if (commit.isEmpty()) return
        beforeLast = before
        before = commit.trimEnd('\'', '’')
    }

    override fun backspace(): Boolean {
        commit = ""
        if (typed.isEmpty()) return false
        typed = typed.substring(0, typed.offsetByCodePoints(typed.length, -1))
        return true
    }

    override fun enter(): Boolean = false

    override fun preedit(): String = typed

    override fun takeCommit(): String = commit.also { commit = "" }

    override fun takeDroppedWord(): String = ""

    override fun commitWord() = endWord()

    override fun rebuild(before: String): String {
        reset()
        before.codePoints().forEach { key(it) }
        commit = ""
        return typed
    }

    override fun reopen(word: String) {
        typed = word
        before = beforeLast
        inOther = false
        commit = ""
    }

    override fun suggestions(): List<String> =
        if (inOther || typed.isEmpty() && !spaced) emptyList() else words?.offers(before, typed).orEmpty()

    override fun pick(i: Int): Boolean {
        val word = suggestions().getOrNull(i) ?: return false
        typed = word
        endWord()
        commit = "$word "
        spaced = true
        return true
    }

    /** The mark takes the place of the pick's Space, which then follows it. */
    override fun closePick(codePoint: Int): Boolean {
        key(codePoint)
        key(' '.code)
        commit = ""
        return true
    }

    private companion object {
        val APOSTROPHES = setOf('\''.code, '’'.code)

        /** Marks a sentence goes on after, as tools/english-words.py counts pairs of words. */
        const val WITHIN = ",;:\"()-'’"
    }
}
