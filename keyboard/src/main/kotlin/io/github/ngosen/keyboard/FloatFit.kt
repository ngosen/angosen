package io.github.ngosen.keyboard

/**
 * The floating keyboard: a board of one size that is only ever moved. A size of its own per user
 * is what leaves people with keys too small to type on, and one size is one the fingers learn.
 */
object FloatFit {
    /**
     * Of the screen's short side: one thumb gets from edge to edge without the hand moving. At
     * 84% it had to stretch. Keys are under 5 mm wide then, which swiping makes up for.
     */
    const val SHARE = 0.72f

    /** Gboard lets its own go down to 285 dp; wider, a tablet's board is no longer one thumb's. */
    const val LEAST_DP = 280f
    const val MOST_DP = 320f

    /** A row's height for the board's width: 39 dp on a 296 dp board. */
    const val ROW_SHAPE = 46f / 346f

    /** The board's width on a screen [shortSide] dp across, the same whichever way it is held. */
    fun widthDp(shortSide: Float): Float = (shortSide * SHARE).coerceIn(LEAST_DP, MOST_DP)

    /** The row height of a board [width] wide whose [rows] have [room] to stand in. */
    fun rowHeight(width: Float, rows: Int, room: Float, minRow: Float): Float =
        minOf(width * ROW_SHAPE, room / rows).coerceAtLeast(minRow)

    /**
     * Where the board stands, as shares of the free area: [x] of its middle and [bottom] of its
     * lower edge, so a page with another row count grows upwards and the keys stay put.
     */
    data class Spot(val x: Float, val bottom: Float) {
        fun encode() = "$x,$bottom"

        companion object {
            /** Upright above where chats have their text field; sideways to the right, off the text. */
            fun default(landscape: Boolean) = if (landscape) Spot(1f, 0.86f) else Spot(0.5f, 0.88f)

            fun decode(text: String?, landscape: Boolean): Spot {
                val parts = text?.split(',')?.map { it.toFloatOrNull()?.takeIf(Float::isFinite) }
                val x = parts?.getOrNull(0)
                val bottom = parts?.getOrNull(1)
                return if (x == null || bottom == null) default(landscape) else Spot(x, bottom)
            }
        }
    }

    /** The free area of the window, clear of the system's bars and of cutouts, in px. */
    data class Area(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left
        val height get() = bottom - top
    }

    /** The left edge of a board [width] wide put at [spot]: always wholly inside [area]. */
    fun left(spot: Spot, area: Area, width: Int): Int =
        inside(area.left + (spot.x * area.width - width / 2f).toInt(), area.left, area.right - width)

    /** The top edge of a board [height] tall put at [spot]. */
    fun top(spot: Spot, area: Area, height: Int): Int =
        inside(area.top + (spot.bottom * area.height).toInt() - height, area.top, area.bottom - height)

    /** The spot of a board standing at [left] and [top]. */
    fun spot(left: Int, top: Int, area: Area, width: Int, height: Int): Spot {
        if (area.width <= 0 || area.height <= 0) return Spot(0.5f, 1f)
        return Spot((left - area.left + width / 2f) / area.width, (top - area.top + height).toFloat() / area.height)
    }

    // In an area too small for the board the top left wins, so it never starts outside the window.
    private fun inside(at: Int, least: Int, most: Int) = maxOf(least, minOf(at, most))
}
