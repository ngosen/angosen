package io.github.ngosen.android

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InlineSuggestion
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import kotlin.math.roundToInt

/**
 * The autofill suggestions of the field in use. Kept by the service, since a suggestion can be
 * inflated only once while the keyboard's views are made again at a rotation or a colour change.
 * Their content is drawn by another process: nothing here can read it, and nothing is logged.
 */
internal class InlineChips(private val context: Context, private val onChange: () -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private var turn = 0
    private var slots = arrayOfNulls<View>(0)

    // The request under way, the views it still owes, and the list that came meanwhile.
    private var asked = 0
    private var awaited = 0
    private var next: List<InlineSuggestion>? = null

    // Held until drawn: Android keeps only a weak reference to a suggestion's callback.
    private var drawing: List<InlineSuggestion> = emptyList()
    private var made = arrayOfNulls<View>(0)

    /** The suggestions ready to show, in the service's order. */
    val views: List<View> get() = slots.filterNotNull()

    private val clear = Runnable { drop() }
    private val giveUp = Runnable { finished() }

    /** Shows [suggestions] instead of the ones before; an empty list takes them away. */
    fun show(suggestions: List<InlineSuggestion>) {
        main.removeCallbacks(clear)
        if (suggestions.isEmpty()) {
            next = null
            // An app that restarts its input makes Android send none and then the same again.
            main.postDelayed(clear, BLINK_MS)
            return
        }
        // At a rotation the same list comes twice at once. Android draws each suggestion for one
        // of two requests under way, which would leave both lists short: one at a time.
        if (awaited > 0) next = suggestions else inflate(suggestions)
    }

    @SuppressLint("NewApi") // Android 11 on
    private fun inflate(suggestions: List<InlineSuggestion>) {
        val now = ++turn
        asked = now
        drawing = suggestions
        val made = arrayOfNulls<View>(suggestions.size).also { made = it }
        awaited = suggestions.size
        main.postDelayed(giveUp, WAIT_MS)
        val height = (InlineStyle.HEIGHT_DP * context.resources.displayMetrics.density).roundToInt()
        for ((i, suggestion) in suggestions.withIndex()) {
            // The service may bound it otherwise than asked, and any other size is refused.
            val spec = suggestion.info.inlinePresentationSpec
            val size = Size(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                height.coerceAtMost(spec.maxSize.height).coerceAtLeast(spec.minSize.height),
            )
            suggestion.inflate(context, size, context.mainExecutor) { view ->
                // Not for a field left since. Null for one its service could not draw: the others
                // still show.
                if (now == turn && view != null) {
                    made[i] = view
                    slots = made
                    onChange()
                }
                if (now == asked && --awaited == 0) finished()
            }
        }
    }

    private fun finished() {
        main.removeCallbacks(giveUp)
        // None could be drawn: the ones before are out of date all the same.
        val stale = asked == turn && next == null && slots !== made && slots.isNotEmpty()
        asked = 0
        awaited = 0
        drawing = emptyList()
        next?.let {
            next = null
            inflate(it)
        }
        if (stale) drop()
    }

    /** Takes them away at once: another field. */
    fun drop() {
        main.removeCallbacks(clear)
        // What is still being drawn stays awaited: the next field may offer the same.
        turn++
        next = null
        if (slots.isEmpty()) return
        slots = arrayOfNulls(0)
        onChange()
    }

    private companion object {
        const val BLINK_MS = 200L

        // Longer than drawing takes: one never answered must not hold up the next list.
        const val WAIT_MS = 1000L
    }
}

/**
 * The suggestions side by side, scrolling sideways. Each is a surface above the keyboard's window:
 * Android cuts it neither to this row nor when the row is hidden, so both are done here.
 */
@SuppressLint("ViewConstructor") // made in code only
internal class InlineRow(context: Context, gap: Int) : HorizontalScrollView(context) {
    private val line = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
        dividerDrawable = android.graphics.drawable.GradientDrawable().apply { setSize(gap, 1) }
    }
    private val room = Rect()

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        addView(line, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
    }

    /** Whether the suggestions show; false hides their surfaces too. */
    var showing = false
        set(value) {
            if (field == value) return
            field = value
            visibility = if (value) VISIBLE else INVISIBLE
            cut()
        }

    fun put(views: List<View>) {
        val fresh = views.firstOrNull() !== line.getChildAt(0)
        for (chip in chips()) if (chip !in views) line.removeView(chip)
        // Those already here stay attached: taken out and put back, a surface may come back empty.
        for ((i, view) in views.withIndex()) {
            if (line.getChildAt(i) === view) continue
            // The frame before a rotation may still hold it.
            (view.parent as? ViewGroup)?.removeView(view)
            // Shown once laid out and cut.
            view.visibility = INVISIBLE
            line.addView(view, i)
        }
        if (fresh) scrollTo(0, 0)
    }

    private fun chips() = List(line.childCount) { line.getChildAt(it) }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        cut()
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        cut()
    }

    private fun cut() {
        for (chip in chips()) {
            room.set(scrollX - chip.left, 0, scrollX + width - chip.left, chip.height)
            // Cut to nothing, a surface shows whole: one out of the row is hidden instead.
            val inside = room.intersect(0, 0, chip.width, chip.height)
            if (inside) chip.clipBounds = room
            val seen = if (showing && inside) VISIBLE else INVISIBLE
            if (chip.visibility != seen) chip.visibility = seen
        }
    }
}
