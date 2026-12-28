package io.github.ngosen.keyboard

/**
 * What BiAn's keys mean at one place in a word: the sound each key in [next] goes on with, and the
 * word each key in [ends] ends it as, in the order of the tones. Any other key leads to no word.
 */
data class KeyLabels(val next: Map<Char, String>, val ends: Map<Char, String>) {
    /** Whether [key] leads to a word; all do where nothing is known, as in an English word. */
    fun leads(key: Char): Boolean = blank || key.lowercaseChar().let { it in next || it in ends }

    val blank get() = next.isEmpty() && ends.isEmpty()

    companion object {
        /** The core's lines: `key<TAB>sound`, an empty line, then `key<TAB>word`. */
        fun parse(text: String): KeyLabels {
            val (next, ends) = text.split("\n\n", limit = 2).let {
                // With no key to go on, the empty line comes first.
                if (text.startsWith("\n")) "" to text.drop(1) else it[0] to it.getOrElse(1) { "" }
            }
            return KeyLabels(pairs(next), pairs(ends))
        }

        private fun pairs(lines: String): Map<Char, String> = lines.lineSequence()
            .filter { it.length > 2 && it[1] == '\t' }
            .associate { it[0] to it.substring(2) }
    }
}
