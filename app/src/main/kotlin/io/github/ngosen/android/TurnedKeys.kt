package io.github.ngosen.android

import android.annotation.SuppressLint
import android.content.Context
import android.util.Size
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import kotlin.math.roundToInt

/**
 * A picture of [keys] as they come out with the phone turned the other way: laid out for that
 * screen, then shrunk to fit this one. Nothing on it can be pressed.
 */
@SuppressLint("ViewConstructor")
internal class TurnedKeys(context: Context, private val keys: KeyboardView) : ViewGroup(context) {
    private var scale = 1f

    init {
        keys.turned = resources.displayMetrics.let { Size(it.heightPixels, it.widthPixels) }
        keys.reservedAbove = resources.getDimension(R.dimen.keyboard_bar)
        keys.pivotX = 0f
        keys.pivotY = 0f
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(keys)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val across = checkNotNull(keys.turned).width
        keys.measure(
            MeasureSpec.makeMeasureSpec(across, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        // Upright keys on a screen lying down are as tall as most of it.
        val most = resources.displayMetrics.heightPixels * MOST_HEIGHT
        scale = minOf(1f, width.toFloat() / across, most / keys.measuredHeight)
        setMeasuredDimension(width, (keys.measuredHeight * scale).roundToInt())
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        keys.layout(0, 0, keys.measuredWidth, keys.measuredHeight)
        keys.scaleX = scale
        keys.scaleY = scale
        keys.translationX = (width - keys.measuredWidth * scale) / 2
    }

    // Of this screen's bars only one along the bottom, for gestures, is there the other way too.
    override fun dispatchApplyWindowInsets(insets: WindowInsets): WindowInsets {
        @Suppress("DEPRECATION")
        keys.standTurned(insets.systemWindowInsetBottom)
        return insets
    }

    override fun dispatchTouchEvent(event: MotionEvent) = false

    private companion object {
        const val MOST_HEIGHT = 0.4f
    }
}
