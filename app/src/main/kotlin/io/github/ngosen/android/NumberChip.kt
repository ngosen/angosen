package io.github.ngosen.android

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView
import kotlin.math.roundToInt

/** A button that pastes one number of a copied message. */
internal object NumberChip {
    fun of(context: Context, number: String): TextView = TextView(context).apply {
        val density = resources.displayMetrics.density
        fun pill(color: Int) = GradientDrawable().apply {
            cornerRadius = 20 * density
            setColor(context.getColor(color))
        }
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pill(R.color.take_back_pressed))
            addState(intArrayOf(), pill(R.color.take_back))
        }
        text = number
        contentDescription = context.getString(R.string.clips_offer, number)
        setTextColor(context.getColor(R.color.on_take_back))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER
        // Never cut short: a part of a number looks like another number.
        isSingleLine = true
        ellipsize = null
        val side = (12 * density).roundToInt()
        setPaddingRelative(side, 0, side, 0)
    }
}
