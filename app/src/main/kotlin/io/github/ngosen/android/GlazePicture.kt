package io.github.ngosen.android

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import io.github.ngosen.keyboard.KeyKind
import kotlin.math.roundToInt

/** A ready-made look's tile: a corner of its keyboard, made smaller. [context] is in its colours. */
internal class GlazePicture(context: Context, private val glaze: KeyGlaze) : Drawable() {
    private val density = context.resources.displayMetrics.density
    private val board = Paint().apply { color = context.getColor(R.color.keyboard_bg) }
    private val round = Path()
    private val face = RectF()
    private val ink = RectF()

    override fun getIntrinsicWidth() = (WIDE_DP * density).roundToInt()

    override fun getIntrinsicHeight() = (HIGH_DP * density).roundToInt()

    override fun draw(canvas: Canvas) {
        round.rewind()
        round.addRoundRect(RectF(bounds), CORNER_DP * density, CORNER_DP * density, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(round)
        canvas.drawRect(bounds, board)
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(SCALE, SCALE)
        val gap = GAP_DP * density
        val high = (bounds.height() / SCALE - gap * (ROWS + 1)) / ROWS
        val wide = (bounds.width() / SCALE - gap * (COLUMNS + 1)) / COLUMNS
        for (row in 0 until ROWS) for (column in 0 until COLUMNS) {
            // The last row is a corner of the real one: a side key, the space bar, Enter.
            val span = if (row == ROWS - 1 && column == 1) COLUMNS - 2 else 1
            if (row == ROWS - 1 && column in 2 until COLUMNS - 1) continue
            val left = gap + column * (wide + gap)
            val top = gap + row * (high + gap)
            face.set(left, top, left + span * (wide + gap) - gap, top + high)
            val cap = when {
                row < ROWS - 1 || span > 1 -> KeyGlaze.Cap.LETTER
                column == 0 -> KeyGlaze.Cap.SIDE
                else -> KeyGlaze.Cap.ACTION
            }
            val kind = when {
                span > 1 -> KeyKind.SPACE
                cap == KeyGlaze.Cap.LETTER -> KeyKind.CHAR
                cap == KeyGlaze.Cap.SIDE -> KeyKind.SYMBOLS
                else -> KeyKind.ENTER
            }
            ink.set(face.centerX(), face.centerY(), face.centerX(), face.centerY())
            glaze.draw(canvas, face, ink, cap, kind, pressed = false, n = row * COLUMNS + column)
        }
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("No longer read by Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        const val WIDE_DP = 88
        const val HIGH_DP = 64
        const val CORNER_DP = 8
        const val GAP_DP = 6
        const val COLUMNS = 4
        const val ROWS = 3
        const val SCALE = 0.55f
    }
}
