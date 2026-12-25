package io.github.ngosen.keyboard

import kotlin.math.hypot

/** Where a swiping finger was, in the page's coordinates, at [ms] on the presses' clock. */
data class SwipePoint(val x: Float, val y: Float, val ms: Long)

/**
 * A finger drawn over the letters of [page] from landing to lift, to be read as one word.
 * [shift] is what Shift was when it began.
 */
class Swipe(val page: Geometry, val shift: Shift.Mode, start: SwipePoint) {
    private val path = mutableListOf(start)

    val points: List<SwipePoint> get() = path

    /** For the decoder: x and y of each point, then its ms since the landing. */
    fun path(): FloatArray {
        val t0 = path.first().ms
        val out = FloatArray(path.size * 3)
        path.forEachIndexed { i, p ->
            out[3 * i] = p.x
            out[3 * i + 1] = p.y
            out[3 * i + 2] = (p.ms - t0).toFloat()
        }
        return out
    }

    /** For the decoder: x and y of the centres of the keys a to z (NaN where none), then the key width. */
    fun keys(): FloatArray {
        val out = FloatArray(LETTERS * 2 + 1) { Float.NaN }
        for (k in page.keys) {
            if (k.key.kind != KeyKind.CHAR || k.key.text.length != 1) continue
            val i = k.key.text[0].lowercaseChar() - 'a'
            if (i !in 0 until LETTERS) continue
            out[2 * i] = k.centerX
            out[2 * i + 1] = k.centerY
            if (out[LETTERS * 2].isNaN()) out[LETTERS * 2] = k.right - k.left
        }
        return out
    }

    /** Samples repeat a place while the finger rests, and the lift repeats the last one: kept once. */
    internal fun add(x: Float, y: Float, ms: Long) {
        val last = path.last()
        if (x != last.x || y != last.y) path += SwipePoint(x, y, ms)
    }
}

private const val LETTERS = 26

/**
 * Tells a swipe from a tap, for one finger at a time: a swipe has left its key, gone at least a
 * key's width from where it landed and kept up a pace. Just after a tapped letter it must go
 * further and faster, since quick typing drags fingers too, as in AOSP's LatinIME. The figures are
 * those VietTelex settled on. [dp] is the size of a density-independent pixel.
 */
internal class SwipeStart(private val dp: Float) {
    /** Whether the finger may still turn out to swipe; a finger slow for this long is holding or tapping. */
    var open = false
        private set

    private lateinit var key: PlacedKey
    private var x0 = 0f
    private var y0 = 0f
    private var t0 = 0L
    private var left = false
    private var distance = 0f
    private var speed = 0f

    /** The finger landed on [k]; [sinceLetter] ms after the last tapped letter. */
    fun down(k: PlacedKey, x: Float, y: Float, ms: Long, sinceLetter: Long) {
        open = true
        key = k
        x0 = x
        y0 = y
        t0 = ms
        left = false
        val recent = if (sinceLetter in 0 until TYPING_MS) 1f - sinceLetter.toFloat() / TYPING_MS else 0f
        val harder = 1f + (TYPING_FACTOR - 1f) * recent
        // Sideways the keys are wider than tall, and the next row is less than a width away.
        distance = minOf(k.right - k.left, k.bottom - k.top) * harder
        speed = MIN_SPEED_DP * dp * harder
    }

    /** The finger is at ([x], [y]): true once, when it became a swipe. */
    fun move(x: Float, y: Float, ms: Long): Boolean {
        if (!open) return false
        if (!key.contains(x, y)) left = true
        val took = ms - t0
        val gone = hypot(x - x0, y - y0)
        if (left && took > 0 && gone >= distance && gone / took >= speed) {
            open = false
            return true
        }
        if (took > GIVE_UP_MS) open = false
        return false
    }

    fun close() {
        open = false
    }

    private companion object {
        /** Average pace from the landing, in dp a millisecond. */
        const val MIN_SPEED_DP = 0.1f
        const val GIVE_UP_MS = 500L

        // How long a tapped letter makes the next swipe harder, and by how much at first.
        const val TYPING_MS = 350L
        const val TYPING_FACTOR = 3f
    }
}
