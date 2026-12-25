package io.github.ngosen.android

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import kotlin.math.roundToInt

/** Letters standing for an icon, as big as the drawn ones and tinted like them. */
internal class GlyphDrawable(private val text: String, density: Float) : Drawable() {
    private val height = (SIZE_DP * density).roundToInt()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TEXT_DP * density
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val width = maxOf(height, paint.measureText(text).roundToInt())
    private var tint: ColorStateList? = null

    override fun draw(canvas: Canvas) {
        val middle = (paint.ascent() + paint.descent()) / 2
        canvas.drawText(text, bounds.exactCenterX(), bounds.exactCenterY() - middle, paint)
    }

    override fun getIntrinsicWidth() = width

    override fun getIntrinsicHeight() = height

    override fun setTintList(tint: ColorStateList?) {
        this.tint = tint
        colour(state)
    }

    override fun isStateful() = tint?.isStateful == true

    override fun onStateChange(state: IntArray) = colour(state)

    private fun colour(state: IntArray): Boolean {
        val color = tint?.let { it.getColorForState(state, it.defaultColor) } ?: Color.BLACK
        if (color == paint.color) return false
        paint.color = color
        invalidateSelf()
        return true
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(filter: ColorFilter?) {
        paint.colorFilter = filter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        const val SIZE_DP = 24
        const val TEXT_DP = 17f
    }
}
