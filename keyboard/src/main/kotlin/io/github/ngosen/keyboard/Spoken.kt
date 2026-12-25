package io.github.ngosen.keyboard

import java.util.Locale

/**
 * Fits what a speech recognizer heard into the text before the caret. It hears words and, at best,
 * punctuation: the space before them and the capitals are added here.
 */
object Spoken {
    private const val CAP_CHARACTERS = 0x1000
    private val blanks = Regex("\\s+")

    /** [heard] as it goes after [before], the text before the caret, or null when the editor gave none. */
    fun fit(heard: String, before: CharSequence?, inputType: Int): String {
        val words = heard.trim().replace(blanks, " ")
        if (words.isEmpty()) return ""
        val lead = if (before != null && spaceDue(before) && !closes(words[0])) " " else ""
        if (inputType and CAP_CHARACTERS != 0) return lead + words.uppercase(Locale.ROOT)
        val all = StringBuilder(before ?: "").append(lead)
        val start = all.length - lead.length
        for ((i, c) in words.withIndex()) {
            val opens = Character.isLetter(c) && (i == 0 || !Character.isLetterOrDigit(words[i - 1]))
            // With no text to go by, only what was heard can start a sentence.
            val known = before != null || i > 0
            all.append(if (opens && known && AutoCaps.here(inputType, all)) Character.toTitleCase(c) else c)
        }
        return all.substring(start)
    }

    /** Whether a word after [before] needs a space first. */
    fun spaceDue(before: CharSequence): Boolean {
        val last = before.lastOrNull() ?: return false
        return !last.isWhitespace() && last != '"' && last != '\'' && last != '/' && last != '@' && last != '#' &&
            Character.getType(last) != Character.START_PUNCTUATION.toInt() &&
            Character.getType(last) != Character.INITIAL_QUOTE_PUNCTUATION.toInt()
    }

    private fun closes(c: Char) = c in ".,?!;:)…%"
}
