package io.github.ngosen.keyboard

/**
 * How the suggested words stand in the bar: where the hands are, not wherever there is room.
 * [plain] names the word in each place, left to right, 0 the best; [taking] the same with the
 * take-back button, [TAKE_BACK], in one of them. The first [together] places are one group.
 */
enum class StripShape(private val plain: List<Int>, private val taking: List<Int>, private val together: Int) {
    /** Across a phone's bar, the best in the middle. */
    THREE(listOf(1, 0, 2), listOf(TAKE_BACK, 0, 1), 3),

    /** On a wide screen: together in the middle, so a hand typing there need not travel for one. */
    FIVE(listOf(3, 1, 0, 2, 4), listOf(2, TAKE_BACK, 0, 1, 3), 5),

    /** Over keys in halves: the best on both sides, as the middle keys are, for either thumb. */
    HALVES(listOf(1, 0, 0, 2), listOf(TAKE_BACK, 0, 0, 1), 2),
    ;

    fun words(takingBack: Boolean): List<Int> = if (takingBack) taking else plain

    /** Whether a line may part place [n] from the one after it: not across the gap. */
    fun joined(n: Int) = n + 1 != together

    /** A place in the bar, in px from where the words may start. */
    data class Span(val left: Float, val width: Float)

    /**
     * Where each place goes in a [row] px wide between [before] px of buttons and [after] px of
     * them: words [needs] wide in [pads] of padding, no narrower than [mins], a [line] between two.
     * [half] is how far a half of the keys reaches in from the bar's end; [most] the widest a
     * place in the middle group is while the words fit.
     */
    fun place(
        needs: FloatArray, pads: FloatArray, mins: FloatArray,
        row: Float, before: Float, after: Float, half: Float, most: Float, line: Float,
    ): List<Span> {
        fun group(from: Int, to: Int, left: Float, width: Float): List<Span> {
            val count = to - from
            val room = (width - (count - 1) * line).coerceAtLeast(0f)
            val least = FloatArray(count) { maxOf(mins[from + it], room * StripFit.leastShare(count)) }
            var x = left
            return StripFit.widths(needs.copyOfRange(from, to), pads.copyOfRange(from, to), least, room)
                .map { w -> Span(x, w).also { x += w + line } }
        }
        val count = plain.size
        return when (this) {
            THREE -> group(0, count, 0f, row)
            FIVE -> {
                val lines = (count - 1) * line
                val wanted = maxOf(count * most, needs.sum() + pads.sum())
                val width = minOf(row, wanted + lines)
                val left = (before + row + after - width) / 2 - before
                group(0, count, left.coerceIn(0f, row - width), width)
            }
            HALVES -> {
                val right = (half - after).coerceIn(0f, row)
                group(0, together, 0f, (half - before).coerceIn(0f, row)) + group(together, count, row - right, right)
            }
        }
    }

    companion object {
        /** A bar narrower than this keeps three words over split keys: the middle is in reach, and four would be small. */
        const val HALVES_MIN_DP = 690f

        /** The narrowest bar for five words no smaller than a phone's three. */
        const val FIVE_MIN_DP = 720f

        /** The shape for a bar [barDp] wide over keys in [halves] or whole, on a [wide] screen or a phone. */
        fun of(barDp: Float, halves: Boolean, wide: Boolean): StripShape = when {
            halves -> if (barDp >= HALVES_MIN_DP) HALVES else THREE
            wide && barDp >= FIVE_MIN_DP -> FIVE
            else -> THREE
        }
    }
}

/** The place of the take-back button among [StripShape.words]. */
const val TAKE_BACK = -1
