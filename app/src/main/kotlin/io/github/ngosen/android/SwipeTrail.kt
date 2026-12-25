package io.github.ngosen.android

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import io.github.ngosen.keyboard.SwipePoint
import kotlin.math.ceil
import kotlin.math.hypot

/**
 * The line behind a swiping finger: thin and faint where it began, wide and stronger at the
 * finger, never so strong that the letters under it cannot be read. It fades once the finger lifts.
 */
internal class SwipeTrail(private val color: Int, private val density: Float, private val redraw: () -> Unit) {
    private var points: List<SwipePoint> = emptyList()
    private var shown = 1f

    // Each piece replaces what it covers, so pieces that overlap do not add up to dark beads.
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC)
    }

    private val fade = ValueAnimator.ofFloat(1f, 0f).apply {
        duration = FADE_MS
        addUpdateListener {
            shown = it.animatedValue as Float
            if (it.animatedFraction >= 1f) points = emptyList()
            redraw()
        }
    }

    /** Follows [path], the swipe under way. */
    fun follow(path: List<SwipePoint>) {
        fade.cancel()
        shown = 1f
        points = path
        redraw()
    }

    /** The finger lifted: what is drawn fades. */
    fun end() {
        if (points.isNotEmpty()) fade.start()
    }

    fun clear() {
        fade.cancel()
        points = emptyList()
        redraw()
    }

    /** Draws the trail, its points moved down by [top]. */
    fun draw(canvas: Canvas, width: Float, height: Float, top: Float) {
        val path = points
        if (path.size < 2) return
        val layer = canvas.saveLayer(0f, 0f, width, height, null)
        paint.color = color
        var length = 0f
        for (i in 1 until path.size) length += hypot(path[i].x - path[i - 1].x, path[i].y - path[i - 1].y)
        var gone = 0f
        for (i in 1 until path.size) {
            val a = path[i - 1]
            val b = path[i]
            val far = hypot(b.x - a.x, b.y - a.y)
            // Short pieces: between samples far apart the width and strength would change in steps.
            val pieces = ceil(far / (PIECE_DP * density)).toInt().coerceAtLeast(1)
            for (n in 1..pieces) {
                val from = (n - 1f) / pieces
                val to = n.toFloat() / pieces
                val along = (gone + far * to) / length
                paint.strokeWidth = 2 * density * (TAIL_DP + (HEAD_DP - TAIL_DP) * along)
                paint.alpha = (ALPHA * shown * (TAIL_SHARE + (1 - TAIL_SHARE) * along)).toInt()
                canvas.drawLine(
                    a.x + (b.x - a.x) * from, a.y + (b.y - a.y) * from + top, a.x + (b.x - a.x) * to, a.y + (b.y - a.y) * to + top, paint,
                )
            }
            gone += far
        }
        canvas.restoreToCount(layer)
    }

    private companion object {
        const val FADE_MS = 180L

        // Half the line's width at its beginning and at the finger.
        const val TAIL_DP = 1.5f
        const val HEAD_DP = 5.7f

        const val PIECE_DP = 3f

        const val ALPHA = 150
        const val TAIL_SHARE = 0.35f
    }
}
