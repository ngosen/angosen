package io.github.ngosen.android

import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ScrollView

/** Scrolls what gains focus clear of the strip pinned over its top, which ScrollView knows nothing of. */
internal class TabbedScrollView(context: Context, attrs: AttributeSet?) : ScrollView(context, attrs) {
    /** Not in a window so short, split or sideways, that the strip would leave no settings in view. */
    fun pins(strip: View) = height >= PINS_FROM * strip.height

    override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect): Int {
        val strip = findViewById<View>(R.id.look_tabs) ?: return super.computeScrollDeltaToGetChildRectOnScreen(rect)
        return when {
            !pins(strip) -> super.computeScrollDeltaToGetChildRectOnScreen(rect)
            // Pinned, the strip is in view wherever the page is.
            rect.top >= strip.top && rect.bottom <= strip.bottom && scrollY > strip.top -> 0
            rect.top >= strip.bottom ->
                super.computeScrollDeltaToGetChildRectOnScreen(Rect(rect.left, rect.top - strip.height, rect.right, rect.bottom))
            else -> super.computeScrollDeltaToGetChildRectOnScreen(rect)
        }
    }

    private companion object {
        const val PINS_FROM = 3
    }
}

/**
 * The appearance page's four parts, one in view at a time. The strip that names them scrolls with
 * the title until it reaches the top, then stays there. Each part comes back where it was left.
 */
internal class LookTabs(private val scroll: TabbedScrollView, saved: Bundle?, first: Part?) {
    enum class Part(val tab: Int, val pane: Int) {
        COLOURS(R.id.tab_colours, R.id.look_colours),
        SIZE(R.id.tab_size, R.id.look_size),
        LETTERS(R.id.tab_letters, R.id.look_letters),
        TOOLS(R.id.tab_tools, R.id.look_tools),
    }

    private val strip = scroll.findViewById<HorizontalScrollView>(R.id.look_tabs)
    private val content = scroll.getChildAt(0) as ViewGroup
    private val left = saved?.getIntArray(LEFT) ?: IntArray(Part.entries.size)
    private var shown = first ?: Part.entries[saved?.getInt(SHOWN) ?: 0]

    val stripHeight get() = strip.height

    /** Whether the sizes are the part in view. */
    val sizing get() = shown == Part.SIZE

    /** Called after another part comes into view. */
    var onOpen: () -> Unit = {}

    init {
        // Room for the strip to stay at the top over a part shorter than the screen; kept over a
        // remake, so the page can go back to where it was scrolled before it is laid out.
        val room = saved?.getInt(ROOM) ?: 0
        for (part in Part.entries) {
            scroll.findViewById<View>(part.pane).minimumHeight = room
            scroll.findViewById<View>(part.tab).setOnClickListener { open(part) }
        }
        scroll.setOnScrollChangeListener { _, _, _, _, _ -> stick() }
        scroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            // The page lets the docked keys draw past their top, and so would let this out under the status bar.
            scroll.clipBounds = Rect(0, 0, scroll.width, scroll.height)
            scroll.post(::makeRoom)
            stick()
        }
        // Also when only the strip moves: letters may wrap above it.
        strip.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> stick() }
        show()
    }

    private fun open(part: Part) {
        if (part == shown) return
        left[shown.ordinal] = scroll.scrollY
        shown = part
        show()
        onOpen()
        // Back to where the part was left. One not scrolled yet keeps the title in view, unless that
        // leaves it next to no room, or starts under the strip at the top.
        val roomy = scroll.height - (strip.bottom - scroll.scrollY) >= LEAST_DP * scroll.resources.displayMetrics.density
        val to = when {
            left[part.ordinal] > strip.top -> left[part.ordinal]
            scroll.scrollY < strip.top && roomy -> scroll.scrollY
            else -> strip.top
        }
        scroll.stopNestedScroll()
        scroll.addOnceLaidOut { scroll.scrollTo(0, to) }
    }

    private fun show() {
        for (part in Part.entries) {
            scroll.findViewById<View>(part.tab).isSelected = part == shown
            scroll.findViewById<View>(part.pane).visibility = if (part == shown) View.VISIBLE else View.GONE
        }
        val tab = scroll.findViewById<View>(shown.tab)
        strip.addOnceLaidOut { strip.requestChildRectangleOnScreen(strip.getChildAt(0), Rect(tab.left, 0, tab.right, 1), false) }
    }

    private fun stick() {
        strip.translationY = if (scroll.pins(strip)) (scroll.scrollY - strip.top).coerceAtLeast(0).toFloat() else 0f
    }

    private fun makeRoom() {
        val room = (scroll.height - scroll.paddingBottom - content.paddingBottom - strip.height).coerceAtLeast(0)
        for (part in Part.entries) scroll.findViewById<View>(part.pane).run { if (minimumHeight != room) minimumHeight = room }
    }

    fun save(out: Bundle) {
        left[shown.ordinal] = scroll.scrollY
        out.putIntArray(LEFT, left)
        out.putInt(SHOWN, shown.ordinal)
        out.putInt(ROOM, scroll.findViewById<View>(shown.pane).minimumHeight)
    }

    private fun View.addOnceLaidOut(then: () -> Unit) {
        requestLayout()
        addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                removeOnLayoutChangeListener(this)
                then()
            }
        })
    }

    private companion object {
        const val LEAST_DP = 160
        const val LEFT = "tab_left"
        const val SHOWN = "tab_shown"
        const val ROOM = "tab_room"
    }
}
