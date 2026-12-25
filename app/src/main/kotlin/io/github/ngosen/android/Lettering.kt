package io.github.ngosen.android

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import io.github.ngosen.keyboard.KeyFont
import kotlin.math.roundToInt

/** A [KeyFont] ready to draw with. One that cannot be read is the phone's font. */
internal class Lettering private constructor(val font: KeyFont, private val typeface: Typeface?) {

    fun dress(paint: Paint) {
        paint.typeface = typeface
    }

    /** How far below the middle of its place [paint]'s text stands. */
    fun baseline(paint: Paint): Float =
        if (typeface == null) -(paint.ascent() + paint.descent()) / 2 else font.baseline(paint.textSize)

    /** The height of [paint]'s figures, to hang them from the top of a key. */
    fun figures(paint: Paint): Float =
        if (typeface == null) -paint.ascent() * ASCENT_TRIM else font.capital * paint.textSize

    companion object {
        // The phone's font does not say how tall its figures are: about this much of its ascent.
        private const val ASCENT_TRIM = 0.75f

        val PHONE = Lettering(KeyFont.PHONE, null)

        private val read = HashMap<KeyFont, Lettering>()

        /** Main thread only; each font is read once. */
        fun of(context: Context, font: KeyFont): Lettering {
            val file = font.file ?: return PHONE
            return read.getOrPut(font) {
                val typeface = try {
                    Typeface.Builder(context.assets, "fonts/$file")
                        .setFontVariationSettings("'wght' ${font.weight}").build()
                } catch (_: RuntimeException) {
                    null
                }
                if (typeface == null) PHONE else Lettering(font, typeface)
            }
        }
    }
}

/** A few letters in [lettering], placed as on a key, for the settings to choose by. */
internal class LetteringSample(private val lettering: Lettering, color: Int, private val density: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        lettering.dress(this)
        textAlign = Paint.Align.CENTER
        textSize = SIZE_DP * density * lettering.font.scale
        this.color = color
    }

    override fun draw(canvas: Canvas) =
        canvas.drawText(TEXT, bounds.exactCenterX(), bounds.exactCenterY() + lettering.baseline(paint), paint)

    override fun getIntrinsicWidth() = (WIDTH_DP * density).roundToInt()

    override fun getIntrinsicHeight() = (HEIGHT_DP * density).roundToInt()

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(filter: ColorFilter?) {
        paint.colorFilter = filter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        // A mark above, one below and a tail: what tells a font for Vietnamese.
        const val TEXT = "ậg"
        const val SIZE_DP = 28f
        const val WIDTH_DP = 44
        const val HEIGHT_DP = 42
    }
}
