package io.github.ngosen.keyboard

/** Where a key bubble is drawn, in pixels. */
class Tile(val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * Where a key bubble goes, as on iOS 26: a tile of its own, larger than the key, floating just
 * above it over the row above, so the finger on the key leaves the letter in view.
 */
object BubbleShape {
    /** The tile is this much wider than the key (iOS 26: about 1.6). */
    const val WIDTH_RATIO = 1.5f

    /** And this much taller (iOS 26: about 1.4). */
    const val HEIGHT_RATIO = 1.35f

    /** Narrow keys still get a tile the letter fits in. */
    const val MIN_WIDTH_DP = 52f

    /** Kept clear between the tile and the edges of the space it may use. */
    const val GAP_DP = 2f

    /** Between the tile and the key: right on it, the tile read as sitting too low. */
    const val LIFT_DP = 10f

    /**
     * The same, for a key with keys above it. A tile laid over a row of keys lines up with them
     * and reads as lower than one over the empty bar, though both are lifted alike.
     */
    const val LIFT_OVER_KEYS_DP = 18f

    /**
     * The tile over a key whose face spans [keyLeft] to [keyRight] and [keyTop] to [keyBottom],
     * within a space [width] wide that starts at 0 on both axes; [overKeys] when another row of
     * keys lies above it. At an edge the tile leans inwards; with no room above, it keeps its
     * size and covers the key's top.
     */
    fun tile(
        keyLeft: Float,
        keyRight: Float,
        keyTop: Float,
        keyBottom: Float,
        width: Float,
        density: Float,
        overKeys: Boolean = false,
    ): Tile {
        val gap = GAP_DP * density
        val w = maxOf((keyRight - keyLeft) * WIDTH_RATIO, MIN_WIDTH_DP * density)
        val h = (keyBottom - keyTop) * HEIGHT_RATIO
        val left = ((keyLeft + keyRight - w) / 2).coerceIn(gap, maxOf(gap, width - w - gap))
        val lift = if (overKeys) LIFT_OVER_KEYS_DP else LIFT_DP
        val top = maxOf(keyTop - lift * density - h, 0f)
        return Tile(left, top, left + w, top + h)
    }
}
