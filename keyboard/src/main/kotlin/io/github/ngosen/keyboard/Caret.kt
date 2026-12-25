package io.github.ngosen.keyboard

import java.text.BreakIterator
import kotlin.math.abs

/** Steps a caret through text by the characters a reader sees, for the space-bar trackpad. */
object Caret {
    /**
     * Where a caret at [at] in [text] lands [count] characters on (negative: back), stopping at
     * either end. A mark typed apart from its letter (e + ◌́) or an emoji made of two chars is
     * one step, so the caret never lands inside it.
     */
    fun step(text: CharSequence, at: Int, count: Int): Int {
        val s = text.toString()
        var i = at.coerceIn(0, s.length)
        if (count == 0 || s.isEmpty()) return i
        val chars = BreakIterator.getCharacterInstance()
        chars.setText(s)
        // A caret inside a character steps from the start of it.
        if (!chars.isBoundary(i)) i = chars.preceding(i)
        repeat(abs(count)) {
            val next = if (count > 0) chars.following(i) else chars.preceding(i)
            if (next == BreakIterator.DONE) return i
            i = next
        }
        return i
    }

    /**
     * The fixed end and the end that moves of the selection from [a] to [b], begun at [anchor]
     * when that is still one of its ends; an editor may report the ends in order whichever moves.
     */
    fun grip(a: Int, b: Int, anchor: Int): Pair<Int, Int> = if (anchor == b) b to a else a to b

    /**
     * Whether an arrow up that took a caret from [before] to [after] in [text] (read from
     * [offset]) only ran it to the start because it was on the first line, as editors do there.
     * With no line break before it, a caret that lands at 0 from further on was on that line:
     * coming from the line below, it would keep its place across.
     */
    fun upFromFirstLine(text: CharSequence, offset: Int, before: Int, after: Int): Boolean =
        after == 0 && before > 0 && offset == 0 && before <= text.length &&
            text.lastIndexOf('\n', before - 1) < 0
}
