package io.github.ngosen.android

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.roundToInt

/** The board's colour over a blurred app. */
internal object GlassTint {
    /** In the colours of [context], as dense as [percent], or as the design has it. */
    fun over(context: Context, percent: Int?): Int {
        val tint = context.getColor(R.color.keyboard_bg_glass)
        if (percent == null) return tint
        return Color.argb((percent * 2.55f).roundToInt().coerceIn(0, 255), Color.red(tint), Color.green(tint), Color.blue(tint))
    }

    /** The design's own density, light or dark as [context] is. */
    fun usual(context: Context): Int = (Color.alpha(context.getColor(R.color.keyboard_bg_glass)) / 2.55f).roundToInt()
}

/**
 * A made-up blurred app under the settings' docked keys, light or dark as the phone is: there the
 * keyboard has no app behind it to show through. [keys] is in the keyboard's colours.
 */
internal class GlassSample(keys: Context, phoneDark: Boolean, percent: Int?) {
    private val app = Paint().apply { color = if (phoneDark) 0xFF0E1110.toInt() else 0xFFFAFBFA.toInt() }
    private val tint = Paint().apply { color = GlassTint.over(keys, percent) }
    private val spots = if (phoneDark) DARK_SPOTS else LIGHT_SPOTS
    private val spot = Paint(Paint.ANTI_ALIAS_FLAG)

    fun draw(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float) {
        val width = right - left
        canvas.save()
        canvas.clipRect(left, top, right, bottom)
        canvas.drawRect(left, top, right, bottom, app)
        PLACES.forEachIndexed { n, (x, y, size) ->
            val cx = left + width * x
            val cy = top + (bottom - top) * y
            spot.shader = RadialGradient(cx, cy, width * size, spots[n], spots[n] and 0xFFFFFF, Shader.TileMode.CLAMP)
            canvas.drawCircle(cx, cy, width * size, spot)
        }
        canvas.drawRect(left, top, right, bottom, tint)
        canvas.restore()
    }

    private companion object {
        /** Across, down and how large, as shares of the board. */
        val PLACES = listOf(Triple(0.2f, 0.15f, 0.34f), Triple(0.85f, 0.4f, 0.38f), Triple(0.35f, 0.9f, 0.36f))
        val LIGHT_SPOTS = intArrayOf(0xFF6FA8DC.toInt(), 0xFFE58F7B.toInt(), 0xFF7CC4A4.toInt())
        val DARK_SPOTS = intArrayOf(0xFF2C5F93.toInt(), 0xFF8C4636.toInt(), 0xFF2F6E56.toInt())
    }
}
