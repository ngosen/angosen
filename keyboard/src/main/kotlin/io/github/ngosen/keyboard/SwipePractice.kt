package io.github.ngosen.keyboard

/** The practice screen's place in its sentences: which word comes next, and how often it was tried. */
class SwipePractice(val sentences: List<List<String>>, sentence: Int = 0) {
    var sentence = sentence.coerceIn(0, sentences.size)
        private set

    /** The next word's place in the sentence; its size once every word was swiped. */
    var index = 0
        private set

    // Tries at each word of this sentence, so a word taken back is told from a first swipe.
    private var tries = IntArray(wordCount())

    /** Every sentence was swiped. */
    val done: Boolean get() = sentence >= sentences.size

    val words: List<String> get() = sentences.getOrElse(sentence) { emptyList() }

    /** The word to swipe now, or null between sentences. */
    val word: String? get() = words.getOrNull(index)

    /** Which try at [word] the next swipe is, from 1. */
    val attempt: Int get() = tries.getOrElse(index) { 0 } + 1

    val sentenceDone: Boolean get() = !done && index >= words.size

    fun swiped() {
        if (word == null) return
        tries[index]++
        index++
    }

    /** The last word is to be swiped again. */
    fun back(): Boolean {
        if (index == 0) return false
        index--
        return true
    }

    fun next() = go(sentence + 1)

    fun restart() = go(0)

    private fun go(to: Int) {
        sentence = to.coerceIn(0, sentences.size)
        index = 0
        tries = IntArray(wordCount())
    }

    private fun wordCount() = words.size

    companion object {
        /** [text] as sentences, one a line, their words split at spaces. */
        fun parse(text: String): List<List<String>> =
            text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.map { it.split(Regex(" +")) }
    }
}
