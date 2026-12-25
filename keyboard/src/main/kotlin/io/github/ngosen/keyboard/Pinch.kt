package io.github.ngosen.keyboard

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Two fingers that landed almost together, from ([x1], [y1]) and ([x2], [y2]): typing, or a pinch.
 * Told by the distance between them, so a hand held at any slant pinches as well.
 */
class Pinch(
    private var x1: Float,
    private var y1: Float,
    private var x2: Float,
    private var y2: Float,
    private val dp: Float,
) {
    private var nowX1 = x1
    private var nowY1 = y1
    private var nowX2 = x2
    private var nowY2 = y2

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

    /** How far apart the fingers landed. */
    val span: Float get() = hypot(x2 - x1, y2 - y1)

    /** How much farther apart they are now; negative when nearer. */
    val change: Float get() = hypot(nowX2 - nowX1, nowY2 - nowY1) - span

    /** The middle between them now. */
    val middle: Float get() = (nowX1 + nowX2) / 2

    /** True once the fingers spread far enough to be no typing, false once they closed so, null before. */
    fun spread(): Boolean? = turn(EACH_DP * dp, START_DP * dp)

    /** Whether they have begun to spread or close, so it is worth waiting for more. */
    val begun: Boolean get() = turn(BEGUN_EACH_DP * dp, BEGUN_DP * dp) != null

    /** Whether a pair lifted now was a pinch given up rather than two keys. */
    val halfway: Boolean get() = turn(EACH_DP * dp, START_DP / 2 * dp) != null

    // A thumb hardly moves while the index finger does most of a one-handed pinch.
    private fun turn(each: Float, both: Float): Boolean? {
        val a = hypot(nowX1 - x1, nowY1 - y1)
        val b = hypot(nowX2 - x2, nowY2 - y2)
        val c = change
        // Two fingers going the same way travel far and stay as near.
        if (minOf(a, b) < each || abs(c) < both || abs(c) < SHARE * (a + b)) return null
        return c > 0
    }

    /**
     * How much of [step] the fingers have done, from 0 to 1. Closing, they can go no farther than
     * they stood apart; spreading, no farther than a hand.
     */
    fun progress(step: Step): Float {
        val closing = step == Step.FLOAT || step == Step.JOIN
        val reach = if (closing) (span * CLOSE_SHARE).coerceIn(CLOSE_LEAST_DP * dp, CLOSE_MOST_DP * dp) else SPREAD_DP * dp
        return (((if (closing) -change else change) - START_DP * dp) / reach).coerceIn(0f, 1f)
    }

    /** What a pinch does to the keyboard. */
    enum class Step { FLOAT, DOCK, SPLIT, JOIN, WIDEN }

    companion object {
        /** The most time between two landings that may be a pinch. */
        const val TOGETHER_MS = 150L

        /** How long two fingers may rest before they are typing. */
        const val REST_MS = 150L

        /** The longest a pinch takes: fingers that stop half way are let go. */
        const val LONGEST_MS = 1200L

        /** The share of a step past which lifting the fingers takes it. */
        const val TAKEN = 0.35f

        private const val START_DP = 20f
        private const val EACH_DP = 3f
        private const val BEGUN_DP = 4f
        private const val BEGUN_EACH_DP = 0.5f
        private const val SHARE = 0.4f
        private const val CLOSE_SHARE = 0.55f
        private const val CLOSE_LEAST_DP = 50f
        private const val CLOSE_MOST_DP = 150f
        private const val SPREAD_DP = 130f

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
