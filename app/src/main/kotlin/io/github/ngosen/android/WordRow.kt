package io.github.ngosen.android

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.ngosen.keyboard.StripShape
import kotlin.math.roundToInt

/**
 * The suggested words between the bar's buttons, stood as [shape] says. [cells] are the places,
 * left to right, as many as the fullest shape has; [takeBack] covers one of them; [offer] is the
 * emoji at the right end. [fullWidth] tells how wide a cell's text is at full size.
 */
@SuppressLint("ViewConstructor")
class WordRow(
    context: Context,
    private val cells: List<TextView>,
    private val takeBack: TextView,
    private val offer: View,
    private val offerLine: View,
    line: () -> View,
    private val fullWidth: (TextView) -> Float,
) : ViewGroup(context) {
    private val density = resources.displayMetrics.density
    private val lines = List(cells.size - 1) { line() }

    var shape = StripShape.THREE
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    /** How far a half of the keys reaches in from the bar's end, in px. */
    var half = 0f
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    /** The bar's px outside this row, on its left and on its right. */
    var before = 0
    var after = 0

    /** The place [takeBack] covers, or -1. */
    var covered = -1
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    private var spans = emptyList<StripShape.Span>()
    private var spansFor: Any? = null

    /** A cell keeps the word it had when touched, so it must hear of the touch at once. */
    override fun shouldDelayChildPressedState() = false

    init {
        for (cell in cells) addView(cell)
        addView(takeBack)
        for (l in lines) addView(l)
        addView(offerLine)
        addView(offer)
    }

    private fun shown(n: Int) = if (n == covered) takeBack else cells[n]

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val count = shape.words(false).size
        val offered = if (offer.visibility == VISIBLE) px(OFFER_DP) + px(1) else 0
        val now = listOf(shape, w, offered, before, after, half)
        // Moving a cell under a finger would cancel its tap: the words are shared out again at the next one.
        if (spansFor != now || cells.none { it.isPressed } && !takeBack.isPressed) {
            spansFor = now
            val pads = FloatArray(count) { shown(it).run { totalPaddingLeft + totalPaddingRight }.toFloat() }
            spans = shape.place(
                needs = FloatArray(count) { (fullWidth(shown(it)) - pads[it]).coerceAtLeast(0f) },
                pads = pads,
                mins = FloatArray(count) { pads[it] + 8 * density },
                row = (w - offered).coerceAtLeast(0).toFloat(),
                before = before.toFloat(), after = (after + offered).toFloat(),
                half = half, most = MOST_DP * density, line = px(1).toFloat(),
            )
        }
        for ((n, cell) in cells.withIndex()) exactly(cell, spans.getOrNull(n)?.let { width(it) } ?: 0, h)
        exactly(takeBack, spans.getOrNull(covered)?.let { width(it) } ?: 0, h)
        for (l in lines + offerLine) exactly(l, px(1), px(LINE_DP))
        exactly(offer, px(OFFER_DP), h)
        setMeasuredDimension(w, h)
    }

    private fun exactly(v: View, w: Int, h: Int) =
        v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))

    private fun width(s: StripShape.Span) = (s.left + s.width).roundToInt() - s.left.roundToInt()

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val h = b - t
        fun put(v: View, x: Int) = ((h - v.measuredHeight) / 2).let { v.layout(x, it, x + v.measuredWidth, it + v.measuredHeight) }
        for ((n, cell) in cells.withIndex()) put(cell, spans.getOrNull(n)?.left?.roundToInt() ?: 0)
        put(takeBack, spans.getOrNull(covered)?.left?.roundToInt() ?: 0)
        for ((n, v) in lines.withIndex()) put(v, spans.getOrNull(n)?.let { (it.left + it.width).roundToInt() } ?: 0)
        put(offer, r - l - offer.measuredWidth)
        put(offerLine, r - l - offer.measuredWidth - offerLine.measuredWidth)
    }

    /** Shows the lines between places that hold something; three places keep theirs while any does. */
    fun drawLines(any: Boolean) {
        val count = shape.words(false).size
        fun filled(n: Int) = n == covered || cells[n].text.isNotEmpty()
        for ((n, l) in lines.withIndex()) {
            val on = any && n + 1 < count && shape.joined(n) && (shape == StripShape.THREE || filled(n) && filled(n + 1))
            l.visibility = if (on) VISIBLE else INVISIBLE
        }
    }

    private fun px(dp: Int) = (dp * density).roundToInt()

    private companion object {
        const val OFFER_DP = 48
        const val LINE_DP = 20

        /** About 2.5 cm: five of them keep within what a hand over the keys' middle reaches. */
        const val MOST_DP = 160
    }
}
