package io.github.ngosen.keyboard

import java.util.Locale

/**
 * The words offered in English mode, from `english-offers.txt` (tools/english-words.py): one a
 * line, the most used first, each with the words that most often follow it.
 */
class EnglishWords(lines: Sequence<String>) {
    /** As shown, the most used first; a word's place here is its rank. */
    private val words: Array<String>

    /** [words] without capitals and apostrophes, so "dont" finds "don't". */
    private val keys: Array<String>

    /** Ranks sorted by key, then by rank. */
    private val byKey: IntArray

    /** Per rank, the ranks of the words after it, the most common first. */
    private val next: Array<IntArray>

    init {
        val rows = lines.filter { it.isNotEmpty() }.map { it.split('\t') }.toList()
        words = Array(rows.size) { rows[it][0] }
        keys = Array(rows.size) { key(words[it]) }
        byKey = words.indices.sortedWith(compareBy<Int> { keys[it] }.thenBy { it }).toIntArray()
        val ranks = HashMap<String, Int>(rows.size * 2)
        words.forEachIndexed { rank, w -> ranks.putIfAbsent(w.lowercase(Locale.ROOT), rank) }
        next = Array(rows.size) { i ->
            rows[i].getOrElse(1) { "" }.split(' ').mapNotNull { ranks[it] }.toIntArray()
        }
    }

    /**
     * Up to [MOST] words for [typed], the letters of a word so far, after the word [before] ("" at
     * the start of a sentence): first those seen after [before], then the most used. With nothing
     * typed, only the former. They take the capitals of [typed], and [typed] itself is left out.
     */
    fun offers(before: String, typed: String): List<String> {
        val key = key(typed)
        if (typed.isNotEmpty() && key.isEmpty()) return emptyList()
        val found = ArrayList<String>(MOST)
        // An apostrophe may be left out, but one typed is meant: "we'l" is not "well".
        val exact = plain(typed).takeIf { '\'' in it }
        fun take(rank: Int) {
            if (exact != null && !words[rank].startsWith(exact, ignoreCase = true)) return
            val w = cased(words[rank], typed)
            if (w != typed && w !in found) found += w
        }
        val prev = if (before.isEmpty()) -1 else rank(before)
        if (prev >= 0) {
            for (rank in next[prev]) {
                if (found.size == MOST) return found
                if (keys[rank].startsWith(key)) take(rank)
            }
        }
        if (key.isEmpty() || found.size == MOST) return found
        val from = first(key)
        val to = first(key + Char.MAX_VALUE)
        if (to - from > MANY) {
            // A letter or two starts so many words that the most used are soon met.
            var rank = 0
            while (found.size < MOST && rank < words.size) {
                if (keys[rank].startsWith(key)) take(rank)
                rank++
            }
        } else {
            for (rank in byKey.copyOfRange(from, to).apply { sort() }) {
                if (found.size == MOST) break
                take(rank)
            }
        }
        return found
    }

    /** The place in [byKey] of the first key not before [key]. */
    private fun first(key: String): Int {
        var lo = 0
        var hi = byKey.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (keys[byKey[mid]] < key) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /** The rank of [word] however it is capitalised, or -1. */
    private fun rank(word: String): Int {
        val key = key(word)
        val plain = plain(word)
        var i = first(key)
        while (i < byKey.size && keys[byKey[i]] == key) {
            if (words[byKey[i]].equals(plain, ignoreCase = true)) return byKey[i]
            i++
        }
        return -1
    }

    private fun cased(word: String, typed: String): String = when {
        typed.isEmpty() || !typed[0].isUpperCase() -> word
        typed.length > 1 && typed.none { it.isLowerCase() } -> word.uppercase(Locale.ROOT)
        // A word with capitals of its own, as "iPhone", keeps them.
        word.any { it.isUpperCase() } -> word
        else -> word.replaceFirstChar { it.uppercase(Locale.ROOT) }
    }

    companion object {
        const val MOST = 5

        /** Words of one beginning, more than which are not sorted. */
        private const val MANY = 200

        /** What some apps and pasted text write for an apostrophe. */
        private fun plain(s: String) = s.replace('’', '\'')

        private fun key(s: String) = plain(s).replace("'", "").lowercase(Locale.ROOT)
    }
}
