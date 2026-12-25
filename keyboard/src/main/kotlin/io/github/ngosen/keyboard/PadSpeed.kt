package io.github.ngosen.keyboard

import kotlin.math.exp
import kotlin.math.hypot

/**
 * How far the space-bar trackpad carries the caret for a finger's travel, by how fast it moves,
 * as a laptop's touchpad does: slow travel counts as it is, for a precise place; fast travel
 * counts several times over, so one sweep crosses a long text. Places are in pixels of [dp]
 * each, travel in dp, times in ms.
 */
class PadSpeed(private val dp: Float = 1f) {
    // The finger's speed in dp per ms, smoothed so a trembling finger does not set it off.
    private var speed = 0f
    private var lastX = Float.NaN
    private var lastY = Float.NaN
    private var lastMs = 0L
    private var lastDx = 0f
    private var lastDy = 0f

    /** The finger rests at ([x], [y]) at [ms], where tracking starts. */
    fun start(x: Float, y: Float, ms: Long) {
        lastX = x
        lastY = y
        lastMs = ms
        lastDx = 0f
        lastDy = 0f
        speed = 0f
    }

    /**
     * The finger is at ([x], [y]) at [ms]: the travel since the last place, in dp across and
     * down, multiplied for its speed. Across up to [MAX_ACROSS] times; down up to [MAX_DOWN],
     * as a line is a big step.
     */
    fun travel(x: Float, y: Float, ms: Long): Pair<Float, Float> {
        // Pixels subtracted before scaling, so a whole step in pixels stays one in dp.
        val dx = (x - lastX) / dp
        val dy = (y - lastY) / dp
        val dt = (ms - lastMs).toFloat()
        lastX = x
        lastY = y
        lastMs = ms
        // Turning back is a correction after a sweep: it starts slow, however fast the sweep was.
        if (dx * lastDx + dy * lastDy < 0) speed = 0f
        if (dx != 0f || dy != 0f) {
            lastDx = dx
            lastDy = dy
        }
        // Two samples at one time say nothing of speed; the travel still counts at the speed known.
        if (dt > 0) {
            // Weighs the newest sample by how long it covers, so the estimate follows the last
            // few tens of ms whatever the sample rate.
            val k = 1 - exp(-dt / SMOOTH_MS)
            speed += (hypot(dx, dy) / dt - speed) * k
        }
        return dx * gain(MAX_ACROSS) to dy * gain(MAX_DOWN)
    }

    /** 1 up to [SLOW], [max] from [FAST], and a smooth rise between, so no speed jumps. */
    private fun gain(max: Float): Float {
        val t = ((speed - SLOW) / (FAST - SLOW)).coerceIn(0f, 1f)
        val eased = t * t * (3 - 2 * t)
        return 1 + (max - 1) * eased
    }

    companion object {
        // Below this a finger is placing the caret: 300 dp a second.
        const val SLOW = 0.3f

        // From this it is sweeping: 1,000 dp a second.
        const val FAST = 1f

        // One unhurried sweep across the keyboard crosses about five lines, and one down its height
        // about a screen. On a phone 12 across and 8 down, reached from 900 dp a second, ran away
        // from the finger in daily use. Down is less, as a line is a big step, but not so much
        // less that it feels slower than across.
        const val MAX_ACROSS = 6f
        const val MAX_DOWN = 4.5f

        const val SMOOTH_MS = 40f
    }
}
