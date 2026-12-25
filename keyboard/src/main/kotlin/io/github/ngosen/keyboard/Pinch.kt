package io.github.ngosen.keyboard

import kotlin.math.hypot

/**
 * Two fingers that landed almost together, from ([x1], [y1]) and ([x2], [y2]): typing, or a pinch.
 * Fingers that type hardly travel, and never both away from or toward each other.
 */
class Pinch(
    private var x1: Float,
    private var y1: Float,
    private var x2: Float,
    private var y2: Float,
    keyWidth: Float,
    private val dp: Float,
) {
    private var nowX1 = x1
    private var nowY1 = y1
    private var nowX2 = x2
    private var nowY2 = y2

    // Small on a floating board, whose keys are small; on a tablet's not a stretch of the hand.
    private val enough = (keyWidth * KEYS).coerceIn(LEAST_DP * dp, MOST_DP * dp)

    fun first(x: Float, y: Float) {
        nowX1 = x
        nowY1 = y
    }

    fun second(x: Float, y: Float) {
        nowX2 = x
        nowY2 = y
    }

    /** The keys' coordinates moved on the screen by ([dx], [dy]). */
    fun shift(dx: Float, dy: Float) {
        x1 += dx
        y1 += dy
        x2 += dx
        y2 += dy
        nowX1 += dx
        nowY1 += dy
        nowX2 += dx
        nowY2 += dy
    }

    /** True once the fingers spread far enough, false once they closed that far, null before. */
    fun spread(): Boolean? = turn(EACH_DP * dp, enough)

    /** Whether they have begun to spread or close, so it is worth waiting for more. */
    val begun: Boolean get() = turn(BEGUN_EACH_DP * dp, BEGUN_DP * dp) != null

    /** Whether a pair lifted now was a pinch given up half way rather than two keys. */
    val halfway: Boolean get() = turn(HALFWAY_EACH_DP * dp, enough / 2) != null

    private fun turn(each: Float, both: Float): Boolean? {
        val span = hypot(x2 - x1, y2 - y1)
        if (span == 0f) return null
        val ux = (x2 - x1) / span
        val uy = (y2 - y1) / span
        // How far each finger went away from the other.
        val a = -((nowX1 - x1) * ux + (nowY1 - y1) * uy)
        val b = (nowX2 - x2) * ux + (nowY2 - y2) * uy
        return when {
            a >= each && b >= each && a + b >= both -> true
            a <= -each && b <= -each && a + b <= -both -> false
            else -> null
        }
    }

    /** What a pinch does to the keyboard. */
    enum class Step { FLOAT, DOCK, SPLIT, JOIN, WIDEN }

    companion object {
        /** The most time between two landings that may be a pinch. */
        const val TOGETHER_MS = 100L

        /** How long two fingers may rest before they are typing. */
        const val REST_MS = 120L

        /** The longest a pinch takes: fingers that stop half way are let go. */
        const val LONGEST_MS = 1200L

        private const val KEYS = 1.5f
        private const val LEAST_DP = 40f
        private const val MOST_DP = 72f
        private const val EACH_DP = 12f
        private const val BEGUN_DP = 4f
        private const val BEGUN_EACH_DP = 1f
        private const val HALFWAY_EACH_DP = 8f

        /**
         * One step along floating, whole, split: apart when [spread], else together. Null at
         * either end, as where the keys cannot split. A keyboard kept to one hand widens first.
         */
        fun step(spread: Boolean, floating: Boolean, split: Boolean, canSplit: Boolean, oneHand: Boolean): Step? = when {
            floating -> if (spread) Step.DOCK else null
            split -> if (spread) null else Step.JOIN
            !spread -> Step.FLOAT
            oneHand -> Step.WIDEN
            canSplit -> Step.SPLIT
            else -> null
        }
    }
}
