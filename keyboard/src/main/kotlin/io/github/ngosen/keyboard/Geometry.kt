package io.github.ngosen.keyboard

/** A key placed on screen, in pixels. */
data class PlacedKey(val key: Key, val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val centerX: Float get() = (left + right) / 2
    val centerY: Float get() = (top + bottom) / 2

    fun contains(x: Float, y: Float) = x >= left && x < right && y >= top && y < bottom

    /** Squared distance from (x, y) to the nearest point of this key; 0 inside. */
    fun distanceSquared(x: Float, y: Float): Float {
        val dx = maxOf(left - x, 0f, x - right)
        val dy = maxOf(top - y, 0f, y - bottom)
        return dx * dx + dy * dy
    }
}

/**
 * Where every key of [layout] sits in a [width] × [height] area starting [left] px from the
 * view's edge, and which key a touch lands on. With [half], the keys stand in two halves that many
 * px wide, one at each end, for two thumbs on a wide screen; only the space bar spans the gap.
 */
class Geometry(
    val layout: Layout,
    val width: Float,
    val height: Float,
    val left: Float = 0f,
    val half: Float = 0f,
) {
    private val rowHeight = height / layout.rows.size
    private val rows: List<List<PlacedKey>>
    val keys: List<PlacedKey>

    init {
        require(width > 0f && height > 0f) { "keyboard area must be non-empty" }
        require(2 * half < width) { "the halves must leave a gap" }
        val unit = width / layout.units
        rows = layout.rows.mapIndexed { r, row ->
            val top = r * rowHeight
            if (half > 0f) splitRow(row, top) else place(row.keys, left + row.indent * unit, top, unit)
        }
        keys = rows.flatten()
    }

    private fun place(keys: List<Key>, from: Float, top: Float, unit: Float): List<PlacedKey> {
        var x = from
        return keys.map { key ->
            val right = x + key.width * unit
            PlacedKey(key, x, top, right, top + rowHeight).also { x = right }
        }
    }

    /**
     * [row] in two halves. A middle key goes in both, as either thumb may reach for it; the
     * keys beside the space bar keep the size of the row above.
     */
    private fun splitRow(row: Row, top: Float): List<PlacedKey> {
        val end = left + width
        val space = row.keys.indexOfFirst { it.kind == KeyKind.SPACE }
        if (space >= 0) {
            val unit = half / SPACE_ROW_UNITS
            val before = place(row.keys.take(space), left, top, unit)
            val rest = row.keys.drop(space + 1)
            val after = place(rest, end - rest.units() * unit, top, unit)
            val bar = PlacedKey(
                row.keys[space], before.lastOrNull()?.right ?: left, top, after.firstOrNull()?.left ?: end, top + rowHeight,
            )
            return before + bar + after
        }
        val first = row.keys.take((row.keys.size + 1) / 2)
        val second = row.keys.drop(row.keys.size / 2)
        return place(first, left + row.indent * half / (first.units() + row.indent), top, half / (first.units() + row.indent)) +
            place(second, end - half, top, half / (second.units() + row.indent))
    }

    private fun List<Key>.units() = sumOf { it.width.toDouble() }.toFloat()

    /** Whether [old] holds the same keys in the same order, so one can be followed to the other. */
    fun sameKeys(old: Geometry) = old.layout === layout && old.keys.size == keys.size

    /**
     * [k], a key of [old], as laid out here: the same key of the same page, or [k] itself when
     * [old] is another page or does not hold it. Whoever keeps a key across a relayout (a held
     * finger, the bubble) follows it this way, so they still name the same object.
     */
    fun follow(k: PlacedKey, old: Geometry): PlacedKey {
        if (!sameKeys(old)) return k
        val at = old.keys.indexOfFirst { it === k }
        return if (at < 0) k else keys[at]
    }

    /**
     * The keys on their way from here, whole, to [halves]: [t] of it, 0 to 1. A middle key, in
     * both halves, comes apart into two.
     */
    fun parting(halves: Geometry, t: Float): List<PlacedKey> = halves.keys.map { to ->
        val from = keys.firstOrNull { it.key === to.key } ?: return@map to
        fun mix(a: Float, b: Float) = a + (b - a) * t
        PlacedKey(to.key, mix(from.left, to.left), mix(from.top, to.top), mix(from.right, to.right), mix(from.bottom, to.bottom))
    }

    /**
     * The key a touch at (x, y) selects: the key under it, or else the nearest key of the row
     * at that height, so the gaps beside the home row, touches just outside the edge and the
     * blank sides of a sideways keyboard still type something. Beside A the nearest key could
     * be Q, a row up, when the blank is wider than the half key A is indented by.
     * Context-aware choice between neighbouring keys is not done here.
     */
    fun keyAt(x: Float, y: Float): PlacedKey =
        keys.firstOrNull { it.contains(x, y) }
            ?: spaceUnder(x, y)
            ?: rows[(y / rowHeight).toInt().coerceIn(0, rows.size - 1)].minBy { it.distanceSquared(x, y) }

    /**
     * Whether (x, y) is in the gap between the halves, further than [slack] px from either: a
     * hand resting there means no key. Around the space bar it still means the bar.
     */
    fun inGap(x: Float, y: Float, slack: Float): Boolean =
        between(x, slack) && y < rows.last().first().top && spaceUnder(x, y) == null

    private fun between(x: Float, slack: Float) = half > 0f && x > left + half + slack && x < left + width - half - slack

    // A thumb aiming for the bar often lands a little high, and in the gap no letter is there to meet it.
    private fun spaceUnder(x: Float, y: Float): PlacedKey? {
        if (!between(x, 0f)) return null
        val bar = rows.last().firstOrNull { it.key.kind == KeyKind.SPACE } ?: return null
        return bar.takeIf { y < it.top && y >= it.top - rowHeight / 2 }
    }

    private companion object {
        /** Units of a half's bottom row, as the row above it: its wide key and four letters. */
        const val SPACE_ROW_UNITS = 5.5f
    }
}
