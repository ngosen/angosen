package io.github.ngosen.android

import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.ColorDrawable
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout

/**
 * The appearance page's docked keyboard, its bar and the strip over them. It draws the pressed key's bubble over
 * them, as the input method's frame does over its bar: a top-row bubble rises over the strip and
 * past it, which its parent must not clip.
 */
internal class PreviewDock(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {
    private var popups: KeyPopups? = null

    var keys: KeyboardView? = null
        set(value) {
            field = value
            // In the keys' colours, which may not be the page's.
            popups = value?.let { KeyPopups(it.context) }
            value?.onPreviewChanged = { invalidate() }
        }

    /** The user's photo, behind the bar and the keys as one. */
    var photo: PhotoBoard? = null
        set(value) {
            field = value
            seeThrough()
        }

    /** Stands for the app behind a translucent keyboard, which has no photo. */
    var sample: GlassSample? = null
        set(value) {
            field = value
            seeThrough()
        }

    private fun seeThrough() {
        val through = photo != null || sample != null
        keys?.glass = through
        getChildAt(BAR).background = if (through) null else keys?.let { ColorDrawable(it.context.getColor(R.color.keyboard_bg)) }
        invalidate()
    }

    /** Told the width before the children are measured. */
    var onWidth: ((Int) -> Unit)? = null

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        onWidth?.invoke(MeasureSpec.getSize(widthMeasureSpec))
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun dispatchDraw(canvas: Canvas) {
        val bar = getChildAt(BAR)
        if (bar.visibility == VISIBLE) {
            val top = bar.top.toFloat()
            val bottom = getChildAt(KEYS).bottom.toFloat()
            photo?.draw(canvas, 0f, top, width.toFloat(), bottom) ?: sample?.draw(canvas, 0f, top, width.toFloat(), bottom)
        }
        super.dispatchDraw(canvas)
        val k = keys ?: return
        val frame = k.parent as? View ?: return
        if (frame.visibility != VISIBLE) return
        // The page above lets popups past the dock's top, as far as its own padding.
        val reach = ((parent as? View)?.paddingTop ?: 0) - top
        popups?.draw(canvas, k, (frame.left + k.left).toFloat(), (frame.top + k.top).toFloat(), width.toFloat(), reach.toFloat())
    }

    private companion object {
        // After the strip that hides them come the bar and the keys, then those of the turned phone.
        const val BAR = 1
        const val KEYS = 2
    }
}
