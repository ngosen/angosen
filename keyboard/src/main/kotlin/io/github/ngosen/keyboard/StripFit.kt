package io.github.ngosen.keyboard

/**
 * How the suggestion strip makes every word fit, whole: a cell whose word is too long for its
 * share of the row takes room from the others, and a word still too wide shrinks, then narrows.
 * Cutting a word with an ellipsis is left for words no phone row could hold.
 */
object StripFit {
    /** The least of a row a cell among [count] keeps, so a short word stays easy to tap: a fifth of a phone's. */
    fun leastShare(count: Int) = 0.6f / count

    /** How far a word may be narrowed before it is cut; Android's own keyboard stops at 0.7. */
    const val MIN_SCALE = 0.7f

    /**
     * Widths for cells whose words are [needs] wide at full size, inside padding [pads], in a row
     * [room] wide, each cell no narrower than its [mins]: equal shares while every word fits its
     * share. Otherwise every word gets the same part of its width, as large as the row allows,
     * with its padding whole, so the words shrink alike and one that fits at the smallest size is
     * not cut for another's sake. Room left once every word has all it needs is spread evenly.
     */
    fun widths(needs: FloatArray, pads: FloatArray, mins: FloatArray, room: Float): FloatArray {
        val n = needs.size
        if (n == 0) return FloatArray(0)
        val share = room / n
        if ((0 until n).all { needs[it] + pads[it] <= share }) return FloatArray(n) { share }
        val floors = FloatArray(n) { maxOf(mins[it], 0f) }
        val floorSum = floors.sum()
        if (floorSum >= room) {
            return if (floorSum > 0f) FloatArray(n) { room * floors[it] / floorSum } else FloatArray(n) { share }
        }
        fun at(part: Float) = FloatArray(n) { maxOf(floors[it], pads[it] + part * needs[it]) }
        var low = 0f
        var high = 1f
        if (at(high).sum() > room) {
            repeat(40) {
                val mid = (low + high) / 2
                if (at(mid).sum() > room) high = mid else low = mid
            }
        } else {
            low = high
        }
        val widths = at(low)
        val slack = (room - widths.sum()) / n
        for (i in 0 until n) widths[i] += slack
        return widths
    }

    /**
     * The text size for a word [full] wide at size [max] in [room]: [max] when it fits, else
     * smaller in step with the width, but not below [min]. The caller narrows what is still too
     * wide at that size, down to [MIN_SCALE].
     */
    fun size(full: Float, room: Float, max: Float, min: Float): Float =
        if (full <= room || full <= 0f) max else maxOf(min, max * room / full)

    /** How much to narrow a word [width] wide to fit [room]: 1 when it fits. */
    fun scale(width: Float, room: Float): Float =
        if (width <= room || width <= 0f) 1f else maxOf(MIN_SCALE, room / width)
}
