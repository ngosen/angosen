package io.github.ngosen.keyboard

/** Where the words a BiAn key would end stand in the bar: up to six, in the order of the tones. */
object EndStrip {
    /**
     * The places of words [needs] wide in [pads] of padding, for a [row] px wide between [before]
     * and [after] px of buttons, with a [line] between two. No place is wider than [most] unless
     * its word is, so on a wide screen they stay together in the middle. Over split keys, each
     * [half] px wide, the first words stand over the left half and the rest over the right.
     */
    fun place(
        needs: FloatArray, pads: FloatArray, row: Float, before: Float, after: Float,
        half: Float, most: Float, line: Float,
    ): List<StripShape.Span> {
        val n = needs.size
        if (n == 0) return emptyList()
        fun group(from: Int, to: Int, left: Float, room: Float): List<StripShape.Span> {
            val count = to - from
            if (count == 0) return emptyList()
            val width = (room - (count - 1) * line).coerceAtLeast(0f)
            val least = FloatArray(count) { width * StripFit.leastShare(count) }
            var x = left
            return StripFit.widths(needs.copyOfRange(from, to), pads.copyOfRange(from, to), least, width)
                .map { w -> StripShape.Span(x, w).also { x += w + line } }
        }
        val leftRoom = half - before
        val rightRoom = half - after
        if (n > 1 && leftRoom > 0f && rightRoom > 0f && leftRoom + rightRoom < row) {
            val first = (n + 1) / 2
            return group(0, first, 0f, leftRoom) + group(first, n, row - rightRoom, rightRoom)
        }
        val wanted = maxOf(n * most, needs.sum() + pads.sum()) + (n - 1) * line
        val width = minOf(row, wanted)
        val left = ((before + row + after - width) / 2 - before).coerceIn(0f, row - width)
        return group(0, n, left, width)
    }
}
