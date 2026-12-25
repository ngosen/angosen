package io.github.ngosen.android

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import io.github.ngosen.keyboard.Emoji
import kotlin.math.roundToInt

/**
 * The bar's row while searching the emoji, in one row so the keyboard keeps its height:
 * back to the panel, what is typed with a caret and a clear button, then what it finds.
 */
@SuppressLint("ViewConstructor")
internal class EmojiSearchBar(context: Context, private val listener: Listener) : LinearLayout(context) {

    interface Listener {
        fun onBack()
        fun onClear()
        fun onEmoji(text: String)
    }

    private val density = resources.displayMetrics.density
    private val textColor = context.getColor(R.color.key_text)
    private val mutedColor = context.getColor(R.color.key_hint)

    /** Whether a tap vibrates, as a key does. */
    var haptics = true

    private val query = TextView(context).apply {
        setTextColor(textColor)
        setHintTextColor(mutedColor)
        setHint(R.string.emoji_search)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        isSingleLine = true
        // Long queries show their end, where the typing is.
        ellipsize = TextUtils.TruncateAt.START
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    private val clear = ImageButton(context).apply {
        setImageResource(R.drawable.ic_close)
        contentDescription = context.getString(R.string.emoji_search_clear)
        background = ripple(14f)
        scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
        setPadding(dp(6), dp(6), dp(6), dp(6))
        setOnClickListener {
            if (haptics) KeyFeel.tap(it)
            listener.onClear()
        }
    }

    private val results = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private val scroller = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength(dp(24))
        addView(results, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
    }

    private val none = TextView(context).apply {
        setText(R.string.emoji_search_none)
        setTextColor(mutedColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER_VERTICAL
        setPaddingRelative(dp(10), 0, dp(4), 0)
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        visibility = GONE
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPaddingRelative(0, 0, dp(4), 0)
        addView(ImageButton(context).apply {
            setImageResource(R.drawable.ic_back)
            contentDescription = context.getString(R.string.emoji_search_back)
            background = ripple(24f)
            setOnClickListener {
                if (haptics) KeyFeel.tap(it)
                listener.onBack()
            }
        }, LayoutParams(dp(48), LayoutParams.MATCH_PARENT))
        val pill = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(12), 0, dp(2), 0)
            background = GradientDrawable().apply {
                cornerRadius = 18 * density
                setColor(context.getColor(R.color.key))
                setStroke(dp(2), context.getColor(R.color.key_action))
            }
        }
        pill.addView(query, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        pill.addView(clear, LayoutParams(dp(30), dp(30)))
        addView(pill, LayoutParams(dp(PILL_DP), dp(36)))
        addView(scroller, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginStart = dp(4) })
        addView(none, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
    }

    /**
     * Shows what is typed and what it found. With nothing [searched] for, an empty [found] shows
     * no note: there is just nothing to offer yet.
     */
    fun show(typed: String, found: List<Emoji>, searched: Boolean) {
        // The caret: a bar after the text, there being no editor in a keyboard's own row.
        query.text = if (typed.isEmpty()) "" else "$typed▏"
        query.contentDescription = typed.ifEmpty { context.getString(R.string.emoji_search) }
        clear.visibility = if (typed.isEmpty()) INVISIBLE else VISIBLE
        val missing = searched && found.isEmpty()
        none.visibility = if (missing) VISIBLE else GONE
        scroller.visibility = if (missing) GONE else VISIBLE
        fill(found)
        scroller.scrollTo(0, 0)
    }

    private fun fill(found: List<Emoji>) {
        // Cells are kept and reused: this runs on every key.
        while (results.childCount < found.size) results.addView(cell())
        for (i in 0 until results.childCount) {
            val cell = results.getChildAt(i) as TextView
            val e = found.getOrNull(i)
            cell.visibility = if (e == null) GONE else VISIBLE
            cell.text = e?.text
            cell.contentDescription = e?.name?.ifEmpty { null }
        }
    }

    // The touch listener only notes the emoji; the click, TalkBack's included, writes it.
    @SuppressLint("ClickableViewAccessibility")
    private fun cell(): TextView = TextView(context).apply {
        // dp, not sp, as in the panel: a larger system font must not crowd the row.
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 26f)
        setTextColor(textColor)
        gravity = Gravity.CENTER
        includeFontPadding = false
        background = ripple(22f)
        // The row is filled again on every key, maybe under this finger: write what it pressed.
        setOnTouchListener { v, event ->
            if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) v.tag = (v as TextView).text.toString()
            false
        }
        setOnClickListener {
            val pressed = it.tag as? String ?: text.toString()
            it.tag = null
            // A finger lifting after the search closed must not write into whatever field is next.
            if (this@EmojiSearchBar.visibility != VISIBLE) return@setOnClickListener
            if (haptics) KeyFeel.tap(it)
            listener.onEmoji(pressed)
        }
        layoutParams = LayoutParams(dp(48), LayoutParams.MATCH_PARENT)
    }

    private fun ripple(radiusDp: Float): RippleDrawable {
        val mask = GradientDrawable().apply {
            cornerRadius = radiusDp * density
            setColor(0xFFFFFFFF.toInt())
        }
        return RippleDrawable(ColorStateList.valueOf(context.getColor(R.color.key_pressed)), null, mask)
    }

    private fun dp(v: Int) = (v * density).roundToInt()

    private companion object {
        const val PILL_DP = 132
    }
}
