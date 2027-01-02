package io.github.ngosen.android

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.ngosen.keyboard.EndStrip
import io.github.ngosen.keyboard.StripShape
import kotlin.math.roundToInt

/** In BiAn, the words the next key would end, in the suggestions' place; a tap types that key. */
@SuppressLint("ViewConstructor")
internal class EndRow(
    context: Context,
    private val cells: List<WordCell>,
    line: () -> View,
) : ViewGroup(context) {
    private val density = resources.displayMetrics.density
    private val lines = List(cells.size - 1) { line() }
    private var spans = emptyList<StripShape.Span>()
    private var count = 0

    /** As [WordRow]'s: a half of the keys and the px of buttons either side of this row. */
    var half = 0f
    var before = 0
    var after = 0

    init {
        for (v in cells + lines) addView(v)
    }

    /** A cell keeps the word it had when touched, so it must hear of the touch at once. */
    override fun shouldDelayChildPressedState() = false

    fun show(words: List<String>) {
        count = minOf(words.size, cells.size)
        for ((n, cell) in cells.withIndex()) {
            val word = words.getOrNull(n)
            cell.show(word, best = false)
            cell.isEnabled = word != null || cell.isPressed
            cell.contentDescription = word?.let { context.getString(R.string.suggestion_pick, it) }
            cell.visibility = if (word != null || cell.isPressed) VISIBLE else INVISIBLE
        }
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        // Moving a cell under a finger would cancel its tap.
        if (spans.size != count || cells.none { it.isPressed }) spans = share(w)
        for ((n, cell) in cells.withIndex()) exactly(cell, spans.getOrNull(n)?.width?.roundToInt() ?: 0, h)
        for (l in lines) exactly(l, density.roundToInt().coerceAtLeast(1), (LINE_DP * density).roundToInt())
        setMeasuredDimension(w, h)
    }

    private fun share(w: Int): List<StripShape.Span> {
        val pads = FloatArray(count) { cells[it].run { totalPaddingLeft + totalPaddingRight }.toFloat() }
        return EndStrip.place(
            needs = FloatArray(count) { (cells[it].fullWidth() - pads[it]).coerceAtLeast(0f) },
            pads = pads, row = w.toFloat(), before = before.toFloat(), after = after.toFloat(),
            half = half, most = MOST_DP * density, line = density,
        )
    }

    private fun exactly(v: View, w: Int, h: Int) =
        v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        fun put(v: View, x: Int) = ((b - t - v.measuredHeight) / 2).let { v.layout(x, it, x + v.measuredWidth, it + v.measuredHeight) }
        for ((n, cell) in cells.withIndex()) put(cell, spans.getOrNull(n)?.left?.roundToInt() ?: 0)
        for ((n, line) in lines.withIndex()) {
            val end = spans.getOrNull(n)?.let { it.left + it.width }
            val next = spans.getOrNull(n + 1)?.left
            // None across the gap between split keys.
            line.visibility = if (end != null && next != null && next - end < 4 * density) VISIBLE else INVISIBLE
            put(line, end?.roundToInt() ?: 0)
        }
    }

    private companion object {
        const val LINE_DP = 20
        const val MOST_DP = 160
    }
}
