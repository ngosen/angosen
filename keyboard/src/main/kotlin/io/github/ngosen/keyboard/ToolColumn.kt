package io.github.ngosen.keyboard

/**
 * Where a column of tool buttons goes in the blank beside sideways keys, clear of a camera hole.
 * All lengths in px, vertical ones in the same coordinates.
 */
object ToolColumn {
    /** A camera hole reaching [depth] from the screen's edge, from [top] to [bottom]. */
    data class Hole(val depth: Float, val top: Float, val bottom: Float)

    /** A column [inset] from the screen's edge whose buttons are centred from [top] down. */
    data class Place(val inset: Float, val top: Float)

    /**
     * Places a column [room] wide whose buttons, [need] tall in all, are centred between [top]
     * and [bottom], in a blank [blank] wide from the edge; null when it does not fit, and the
     * buttons go back to the bar above. Beside a [hole] that would cover them it moves past the
     * hole if the blank is deep enough, else down below it if the buttons still fit there.
     */
    fun place(blank: Float, room: Float, top: Float, bottom: Float, need: Float, hole: Hole?): Place? {
        if (blank < room - EPSILON) return null
        val buttonsTop = top + ((bottom - top) - need).coerceAtLeast(0f) / 2
        val clear = hole == null || hole.depth <= 0f ||
            hole.bottom <= buttonsTop || hole.top >= buttonsTop + need
        if (clear) return Place(0f, top)
        if (blank - hole!!.depth >= room - EPSILON) return Place(hole.depth, top)
        if (bottom - hole.bottom >= need - EPSILON) return Place(0f, maxOf(top, hole.bottom))
        return null
    }

    // Px from float sums: a hair short of the room still fits.
    private const val EPSILON = 0.5f
}
