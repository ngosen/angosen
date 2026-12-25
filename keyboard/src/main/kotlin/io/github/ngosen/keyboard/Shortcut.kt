package io.github.ngosen.keyboard

import java.util.Locale

/** One of the user's own shortcuts: [key] typed gives [text] ("vn" for "Việt Nam"). */
data class Shortcut(val key: String, val text: String) {
    /** A list after another was added: [added] came in, [kept] were held already with another text. */
    data class Merged(val list: List<Shortcut>, val added: Int, val kept: Int)

    companion object {
        const val MAX_KEY = 20
        const val MAX_TEXT = 500
        private val vi = Locale.forLanguageTag("vi")

        /**
         * The key as stored: small letters, as a key typed with capitals sets the case of the text.
         * Null unless it is one word of letters and digits, as the keyboard sees a typed word.
         */
        fun key(raw: String): String? {
            val key = raw.trim().lowercase(vi)
            return key.takeIf { it.isNotEmpty() && it.length <= MAX_KEY && it.all(Char::isLetterOrDigit) }
        }

        /** The text as stored: one line, since the file keeps one shortcut a line. Null when empty. */
        fun text(raw: String): String? =
            raw.replace(Regex("[\\t\\r\\n]+"), " ").trim().take(MAX_TEXT).takeIf { it.isNotEmpty() }

        /** [theirs] added after [mine]; a key held already keeps its text. */
        fun merged(mine: List<Shortcut>, theirs: List<Shortcut>): Merged {
            val held = mine.associate { it.key to it.text }
            val new = theirs.filter { it.key !in held }
            return Merged(mine + new, new.size, theirs.count { it.key in held && held[it.key] != it.text })
        }
    }
}
