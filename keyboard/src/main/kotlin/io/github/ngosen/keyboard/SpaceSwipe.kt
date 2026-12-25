package io.github.ngosen.keyboard

import kotlin.math.abs

/**
 * Tells a swipe along the space bar from a tap: the finger must travel [threshold] sideways,
 * either way, and more sideways than up or down, so leaving the bar for the letters above is
 * not a switch. One press switches once, however far it then goes back and forth.
 */
class SpaceSwipe(private val threshold: Float) {
    private var startX = Float.NaN
    private var startY = Float.NaN

    /** Whether this press has switched already; its space is then not typed. */
    var switched = false
        private set

    fun down(x: Float, y: Float) {
        startX = x
        startY = y
        switched = false
    }

    /** True once, when the finger first gets [threshold] from where it landed. */
    fun move(x: Float, y: Float): Boolean {
        val dx = abs(x - startX)
        if (switched || startX.isNaN() || dx < threshold || abs(y - startY) >= dx) return false
        switched = true
        return true
    }
}
