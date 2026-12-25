package io.github.ngosen.keyboard

import kotlin.math.pow

/** How the user's photo lies under the keys, and how much of the board's colour must cover it. */
object PhotoFit {
    data class Crop(val left: Float, val top: Float, val width: Float, val height: Float)

    /** [ink] is read on [key] over the board, or on the board itself; [key] may be translucent. */
    data class Pair(val ink: Int, val key: Int?, val ratio: Double)

    const val DEFAULT_PERCENT = 20
    const val MOST_ZOOM = 3f

    // Under more than this the photo might as well not be there.
    private const val MOST = 0.94
    private const val STEPS = 8

    /**
     * The part of a [width] × [height] photo to show in the shape of [outWidth] × [outHeight]: the
     * largest there is, or one [zoom] times smaller. [x] and [y], 0 to 1, say where it sits in the
     * room left over.
     */
    fun crop(width: Int, height: Int, outWidth: Int, outHeight: Int, x: Float, y: Float, zoom: Float = 1f): Crop {
        val scale = minOf(width.toFloat() / outWidth, height.toFloat() / outHeight) / zoom.coerceIn(1f, MOST_ZOOM)
        val w = outWidth * scale
        val h = outHeight * scale
        return Crop((width - w).coerceAtLeast(0f) * x.coerceIn(0f, 1f), (height - h).coerceAtLeast(0f) * y.coerceIn(0f, 1f), w, h)
    }

    /** Where a part of [size] sits in [whole], 0 to 1, for its middle to come nearest to [middle]. */
    fun place(middle: Float, size: Float, whole: Float): Float =
        if (whole - size < 1f) 0.5f else ((middle - size / 2) / (whole - size)).coerceIn(0f, 1f)

    /** The thinnest cover of [board] over all of [photo] under which every one of [pairs] can be read. */
    fun leastCover(photo: List<Int>, board: Int, pairs: List<Pair>): Double {
        fun reads(spot: Int, cover: Double): Boolean {
            val under = over(board, cover, spot)
            return pairs.all { p -> contrast(p.ink, p.key?.let { over(it, (it ushr 24) / 255.0, under) } ?: under) >= p.ratio }
        }
        var least = 0.0
        for (spot in photo.toSet()) {
            if (reads(spot, least)) continue
            var low = least
            var high = MOST
            repeat(STEPS) {
                val middle = (low + high) / 2
                if (reads(spot, middle)) high = middle else low = middle
            }
            least = high
        }
        return least
    }

    /** The cover at [percent] of the way from [least] to the thickest. */
    fun cover(least: Double, percent: Int): Double = least + (MOST - least).coerceAtLeast(0.0) * percent.coerceIn(0, 100) / 100

    fun contrast(a: Int, b: Int): Double {
        val x = luminance(a)
        val y = luminance(b)
        return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
    }

    /** [top] at [alpha] over the opaque [under]; the alpha in [top] itself is not read. */
    fun over(top: Int, alpha: Double, under: Int): Int {
        fun mix(shift: Int) = ((top ushr shift and 0xff) * alpha + (under ushr shift and 0xff) * (1 - alpha) + 0.5).toInt() shl shift
        return (0xff shl 24) or mix(16) or mix(8) or mix(0)
    }

    // Asked for each of a photo's many spots: the power is worked out once per level.
    private val LINEAR = DoubleArray(256) {
        val v = it / 255.0
        if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    fun luminance(colour: Int): Double =
        0.2126 * LINEAR[colour ushr 16 and 0xff] + 0.7152 * LINEAR[colour ushr 8 and 0xff] + 0.0722 * LINEAR[colour and 0xff]
}
