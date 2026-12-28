package io.github.ngosen.keyboard

import java.util.Locale

/**
 * What BiAn's keys mean at one place in a word: the sound each key in [next] goes on with, and the
 * word each key in [ends] ends it as. Any other key leads to no word. [open] while a word is
 * being typed; before it, [next] holds only the keys that start a word with another letter.
 */
data class KeyLabels(val next: Map<Char, String>, val ends: Map<Char, String>, val open: Boolean = false) {
    /** Whether [key] leads to a word; all do where nothing is known, as in an English word. */
    fun leads(key: Char): Boolean = blank || !open || key.lowercaseChar().let { it in next || it in ends }

    /** The words the Space and the tone keys end, with their keys, in the order tones are learned. */
    val words: List<Pair<Char, String>> get() = TONES.mapNotNull { key -> ends[key]?.let { key to it } }

    /** What [key] stands for when that is not its own letter, as Shift [mode] would write it. */
    fun sound(key: Char, mode: Shift.Mode = Shift.Mode.OFF): String? =
        next[key]?.takeIf { it != key.toString() }?.let {
            when {
                it == NO_ONSET -> "a e o"
                mode == Shift.Mode.LOCKED -> it.uppercase(Locale.ROOT)
                mode == Shift.Mode.OFF -> it
                else -> it.replaceFirstChar { c -> c.uppercase(Locale.ROOT) }
            }
        }

    val blank get() = next.isEmpty() && ends.isEmpty()

    companion object {
        /** The key of the word without a tone, then the tone keys. */
        const val TONES = " sfrxj"

        /** The core's sound of the key that starts a word with its vowel. */
        private const val NO_ONSET = "∅"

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
