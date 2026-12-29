package io.github.ngosen.keyboard

/** What a key does. Only [CHAR] keys carry text; the rest are drawn as icons or labels by the view. */
enum class KeyKind { CHAR, SHIFT, BACKSPACE, ENTER, SPACE, SYMBOLS, LETTERS, MORE_SYMBOLS, PHONE_SYMBOLS, PHONE, TAB, CAPS_LOCK, EMOJI, CTRL }

/**
 * One key. [width] is in key units: every row of a layout spans the same number of units,
 * so a 1-unit key is the same size on every row. A [side] key types like any other but is
 * drawn as a function key, as the number pads' right column is.
 */
data class Key(val kind: KeyKind, val text: String = "", val width: Float = 1f, val side: Boolean = false) {
    init {
        require(width > 0f) { "key width must be positive" }
        require((kind == KeyKind.CHAR) == text.isNotEmpty()) { "only CHAR keys carry text" }
    }
}

/** A row of keys with [indent] units of empty space at each end (the home row's half-key offset). */
data class Row(val keys: List<Key>, val indent: Float = 0f) {
    val units: Float get() = keys.sumOf { it.width.toDouble() }.toFloat() + 2 * indent
}

/** [standsFor] is the page a tablet's larger page is another arrangement of; see [page]. */
data class Layout(val rows: List<Row>, private val standsFor: Layout? = null) {
    init {
        require(rows.isNotEmpty()) { "a layout needs at least one row" }
        val first = rows.first().units
        require(rows.all { kotlin.math.abs(it.units - first) < 1e-3f }) { "every row must span the same units" }
    }

    val units: Float get() = rows.first().units

    /** The page these keys are, however they are arranged: what to compare with those of [Layouts]. */
    val page: Layout get() = standsFor ?: this
}
