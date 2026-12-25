package io.github.ngosen.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import io.github.ngosen.keyboard.OwnTheme
import io.github.ngosen.keyboard.PhotoFit
import kotlin.math.roundToInt

/** A theme's tile: a small keyboard over the photo as the theme places it. [context] is in the theme's colours. */
internal class ThemePicture(context: Context, theme: OwnTheme) : Drawable() {
    var photo: Bitmap? = null
        set(value) {
            field = value
            invalidateSelf()
        }
    var theme = theme
        set(value) {
            field = value
            invalidateSelf()
        }
    private val density = context.resources.displayMetrics.density
    private val board = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.keyboard_bg) }
    private val cover = Paint().apply {
        color = context.getColor(R.color.keyboard_bg)
        alpha = COVER
    }
    private val key = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.key_glass) }
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.key_action) }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.sample_edge)
        style = Paint.Style.STROKE
        strokeWidth = density
    }
    private val picture = Paint(Paint.FILTER_BITMAP_FLAG)
    private val round = Path()
    private val from = Rect()
    private val part = RectF()

    override fun getIntrinsicWidth() = (WIDE_DP * density).roundToInt()

    override fun getIntrinsicHeight() = (HIGH_DP * density).roundToInt()

    override fun draw(canvas: Canvas) {
        val b = bounds
        part.set(b)
        part.inset(density / 2, density / 2)
        val radius = CORNER_DP * density
        round.rewind()
        round.addRoundRect(part, radius, radius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(round)
        canvas.drawRect(b, board)
        photo?.let { photo ->
            val c = PhotoFit.crop(photo.width, photo.height, b.width(), b.height(), theme.x, theme.y, theme.zoom)
            from.set(c.left.roundToInt(), c.top.roundToInt(), (c.left + c.width).roundToInt(), (c.top + c.height).roundToInt())
            canvas.drawBitmap(photo, from, b, picture)
            canvas.drawRect(b, cover)
        }
        canvas.restore()
        val gap = GAP_DP * density
        val wide = (b.width() - gap * (COLUMNS + 3)) / COLUMNS
        val high = (b.height() - gap * (ROWS + 3)) / ROWS
        for (row in 0 until ROWS) for (column in 0 until COLUMNS) {
            val left = b.left + gap * (column + 2) + wide * column
            val top = b.top + gap * (row + 2) + high * row
            val last = row == ROWS - 1 && column == COLUMNS - 1
            canvas.drawRoundRect(left, top, left + wide, top + high, gap / 2, gap / 2, if (last) mark else key)
        }
        canvas.drawPath(round, edge)
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("No longer read by Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        const val WIDE_DP = 64
        const val HIGH_DP = 48
        const val CORNER_DP = 8
        const val GAP_DP = 3
        const val COLUMNS = 4
        const val ROWS = 3

        // Thinner than behind the real keys: the tile is there to tell the photos apart.
        const val COVER = 50
    }
}
