package io.github.ngosen.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import io.github.ngosen.keyboard.PhotoFit
import kotlin.math.roundToInt

/** Which photo lies behind the keys, where it sits (0 to 1 of the room left) and how far it is enlarged and covered. */
internal data class PhotoLook(val version: Int, val x: Float, val y: Float, val zoom: Float, val percent: Int)

/**
 * Draws the photo behind the keys, under as much of the board's colour as [look] asks and never
 * less than the labels need. [context] is in the keyboard's colours; the top [barHeight] pixels
 * carry words right on the photo.
 */
internal class PhotoBoard(context: Context, val photo: Photo, val look: PhotoLook, private val barHeight: Int) {
    private val board = context.getColor(R.color.keyboard_bg)
    private val onBar = listOf(PhotoFit.Pair(context.getColor(R.color.key_text), null, TEXT))

    // Sideways and with one hand the bar's icons stand beside the keys.
    private val anywhere = context.getColor(R.color.key_glass).let { key ->
        listOf(
            PhotoFit.Pair(context.getColor(R.color.key_text), key, TEXT),
            PhotoFit.Pair(context.getColor(R.color.key_hint), key, TEXT),
            PhotoFit.Pair(context.getColor(R.color.key_mark), key, TEXT),
            PhotoFit.Pair(context.getColor(R.color.key_text), context.getColor(R.color.key_mod_glass), TEXT),
            PhotoFit.Pair(context.getColor(R.color.bar_icon), null, ICON),
        )
    }
    private val picture = Paint(Paint.FILTER_BITMAP_FLAG)
    private val cover = Paint().apply { color = board }
    private val plain = Paint().apply { color = board }
    private val from = Rect()
    private val to = RectF()

    fun draw(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float) {
        if (right <= left || bottom <= top) return
        if (to.width() != right - left || to.height() != bottom - top) fit((right - left).roundToInt(), (bottom - top).roundToInt())
        to.set(left, top, right, bottom)
        // Drawn without the graphics chip after all, the photo would crash the keyboard.
        if (!canvas.isHardwareAccelerated && photo.picture.config == Bitmap.Config.HARDWARE) {
            canvas.drawRect(to, plain)
            return
        }
        canvas.drawBitmap(photo.picture, from, to, picture)
        canvas.drawRect(to, cover)
    }

    private fun fit(width: Int, height: Int) {
        val c = PhotoFit.crop(photo.picture.width, photo.picture.height, width, height, look.x, look.y, look.zoom)
        from.set(c.left.roundToInt(), c.top.roundToInt(), (c.left + c.width).roundToInt(), (c.top + c.height).roundToInt())
        val least = maxOf(
            PhotoFit.leastCover(spots(c, barHeight.toFloat() / height), board, onBar),
            PhotoFit.leastCover(spots(c, 1f), board, anywhere),
        )
        cover.alpha = (PhotoFit.cover(least, look.percent) * 255).roundToInt()
    }

    /** The darkest and lightest colours under the top [part] of the crop. */
    private fun spots(c: PhotoFit.Crop, part: Float): List<Int> {
        val grid = photo.spots(look.zoom)
        val scaleX = grid.wide.toFloat() / photo.picture.width
        val scaleY = grid.high.toFloat() / photo.picture.height
        fun span(start: Float, end: Float, count: Int) =
            start.toInt().coerceIn(0, count - 1)..end.toInt().coerceIn(0, count - 1)
        val rows = span(c.top * scaleY, (c.top + c.height * part.coerceAtMost(1f)) * scaleY, grid.high)
        val columns = span(c.left * scaleX, (c.left + c.width) * scaleX, grid.wide)
        val cells = rows.flatMap { y -> columns.map { x -> y * grid.wide + x } }
        return cells.map { grid.darkest[it] } + cells.map { grid.lightest[it] }
    }

    private companion object {
        const val TEXT = 4.5
        const val ICON = 3.0
    }
}
