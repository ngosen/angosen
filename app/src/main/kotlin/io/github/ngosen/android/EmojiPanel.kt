package io.github.ngosen.android

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import io.github.ngosen.keyboard.Emoji
import io.github.ngosen.keyboard.EmojiList
import io.github.ngosen.keyboard.EmojiSize
import io.github.ngosen.keyboard.EmojiTab
import kotlin.math.roundToInt

/**
 * The emoji in the keys' place: a grid of one tab's emoji over a row of ABC and Backspace sized
 * like the keys' bottom row. The tabs live in the bar's row ([tabBar]), where the toolbar was.
 * Emoji are drawn by the system's emoji font; ones it cannot draw are left out.
 */
@SuppressLint("ViewConstructor")
internal class EmojiPanel(context: Context, private val listener: Listener) : LinearLayout(context) {

    interface Listener {
        fun onEmoji(text: String)
        fun onLetters()
        fun onBackspace()
        fun onSearch()
    }

    private val density = resources.displayMetrics.density
    private val textColor = context.getColor(R.color.key_text)
    private val mutedColor = context.getColor(R.color.bar_icon)
    private val accent = context.getColor(R.color.key_action)

    /** Whether a tap vibrates, as a key does. */
    var haptics = true

    var size = EmojiSize.DEFAULT
        set(value) {
            if (field == value) return
            field = value
            grid.columnWidth = dp(value.cellDp)
            // Cells made before are of the old size: setting the adapter again drops them.
            grid.adapter = adapter
        }

    /** The emoji to offer, read when the panel first opens. */
    var list: EmojiList? = null

    /**
     * The emoji used lately, newest first, or null where they are neither shown nor kept: the
     * Recent tab is then hidden.
     */
    var recents: List<String>? = null
        set(value) {
            field = value
            tabButtons[EmojiTab.RECENT.ordinal].visibility = if (value == null) GONE else VISIBLE
            if (tab == EmojiTab.RECENT) show(tab)
        }

    var tab = EmojiTab.SMILEYS
        private set

    private val tabButtons = EmojiTab.entries.map { tabButton(it) }

    /** The tabs, for the bar's row. */
    val tabBar: View = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPaddingRelative(dp(2), 0, dp(2), 0)
        for (b in tabButtons) addView(b, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
    }

    private val label = TextView(context).apply {
        setTextColor(mutedColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setPaddingRelative(dp(12), dp(4), dp(12), 0)
        minHeight = dp(24)
        gravity = Gravity.CENTER_VERTICAL
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isAccessibilityHeading = true
    }

    private val shown = mutableListOf<Emoji>()
    private val adapter = Cells()
    /** The grid, so a touch on it can be cancelled when the panel closes. */
    val grid = GridView(context).apply {
        columnWidth = dp(size.cellDp)
        numColumns = GridView.AUTO_FIT
        stretchMode = GridView.STRETCH_COLUMN_WIDTH
        setPadding(dp(4), 0, dp(4), dp(4))
        clipToPadding = false
        isVerticalFadingEdgeEnabled = true
        setFadingEdgeLength(dp(26))
        selector = ColorDrawableNone
        adapter = this@EmojiPanel.adapter
        setOnItemClickListener { view, _, position, _ ->
            // A finger lifting after ABC closed the panel must not write into whatever field is next.
            if (this@EmojiPanel.visibility != VISIBLE) return@setOnItemClickListener
            val emoji = shown.getOrNull(position) ?: return@setOnItemClickListener
            if (haptics) KeyFeel.tap(view)
            listener.onEmoji(emoji.text)
        }
    }

    private val empty = TextView(context).apply {
        setText(R.string.emoji_recent_empty)
        setTextColor(mutedColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setLineSpacing(0f, 1.2f)
        gravity = Gravity.CENTER
        setPadding(dp(32), 0, dp(32), dp(24))
        visibility = GONE
    }

    private val bottom = LinearLayout(context).apply { orientation = HORIZONTAL }

    // Emoji the font can draw, by text, so each is measured once.
    private val drawable = HashMap<String, Boolean>()
    private val paint = Paint()

    init {
        orientation = VERTICAL
        addView(label, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val body = FrameLayout(context)
        body.addView(grid, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        body.addView(empty, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        bottom.addView(key(text = "ABC", description = R.string.emoji_letters) {
            if (haptics) KeyFeel.tap(it)
            listener.onLetters()
        })
        bottom.addView(searchPill(), LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        bottom.addView(backspace())
        addView(bottom, LayoutParams(LayoutParams.MATCH_PARENT, dp(DEFAULT_ROW_DP)))
    }

    /**
     * Sizes the bottom row like the keys' rows: [rowPx] tall with the keys' gaps, the side keys
     * as wide as the keyboard's ?123 and Backspace keys.
     */
    fun fitKeys(rowPx: Int, keyWidthPx: Int) {
        bottom.layoutParams.height = rowPx
        for (i in listOf(0, bottom.childCount - 1)) {
            (bottom.getChildAt(i).layoutParams as LayoutParams).width = keyWidthPx
        }
        bottom.requestLayout()
    }

    /** Shows [tab]: Recent with nothing used yet shows a line saying so. */
    fun show(tab: EmojiTab) {
        this.tab = tab
        for ((t, b) in EmojiTab.entries.zip(tabButtons)) b.isSelected = t == tab
        label.text = context.getString(TAB_NAMES.getValue(tab))
        // Held sideways the grid has room for little more than a row: the tab's icon names it.
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        label.visibility = if (landscape) GONE else VISIBLE
        shown.clear()
        val all = list
        if (tab == EmojiTab.RECENT) {
            recents.orEmpty().mapTo(shown) { all?.find(it) ?: Emoji(it, "", emptyList()) }
        } else if (all != null) {
            shown += all.of(tab)
        }
        shown.retainAll { canDraw(it.text) }
        empty.visibility = if (tab == EmojiTab.RECENT && shown.isEmpty()) VISIBLE else GONE
        adapter.notifyDataSetChanged()
        grid.setSelection(0)
    }

    /** The tab to open on: the emoji used lately when there are any, else the smileys. */
    fun open() = show(if (recents.isNullOrEmpty()) EmojiTab.SMILEYS else EmojiTab.RECENT)

    /** Whether the system font can draw [text]; asked once for each. */
    fun canDraw(text: String) = drawable.getOrPut(text) { paint.hasGlyph(text) }

    /** [emoji] without the ones the system font cannot draw. */
    fun drawn(emoji: List<Emoji>): List<Emoji> = emoji.filter { canDraw(it.text) }

    /** Where Space is on the keys: a pill that opens the search, in the key's colour. */
    private fun searchPill(): View = TextView(context).apply {
        setText(R.string.emoji_search)
        setTextColor(context.getColor(R.color.key_hint))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        gravity = Gravity.CENTER_VERTICAL
        isSingleLine = true
        val icon = context.getDrawable(R.drawable.ic_search)?.mutate()?.apply {
            setTint(context.getColor(R.color.key_hint))
            setBounds(0, 0, dp(20), dp(20))
        }
        setCompoundDrawablesRelative(icon, null, null, null)
        compoundDrawablePadding = dp(8)
        setPaddingRelative(dp(19), 0, dp(16), 0)
        val radius = 26 * density
        fun shape(color: Int) = GradientDrawable().apply {
            cornerRadius = radius
            setColor(context.getColor(color))
        }
        val face = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(R.color.key_pressed))
            addState(intArrayOf(), shape(R.color.key))
        }
        background = LayerDrawable(arrayOf(shape(R.color.key_shadow), face)).apply {
            setLayerInset(0, dp(3), dp(5), dp(3), dp(3))
            setLayerInset(1, dp(3), dp(4), dp(3), dp(4))
        }
        isClickable = true
        isFocusable = true
        setOnClickListener {
            if (haptics) KeyFeel.tap(it)
            listener.onSearch()
        }
    }

    private fun tabButton(tab: EmojiTab): ImageButton = ImageButton(context).apply {
        setImageResource(TAB_ICONS.getValue(tab))
        imageTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf()),
            intArrayOf(accent, mutedColor),
        )
        contentDescription = context.getString(TAB_NAMES.getValue(tab))
        background = tabBackground()
        setOnClickListener {
            if (haptics) KeyFeel.tap(it)
            show(tab)
        }
    }

    /** Selected: a tinted pill and an accent bar under the icon, so the open tab shows in both themes. */
    private fun tabBackground(): Drawable {
        val pill = GradientDrawable().apply {
            cornerRadius = 12 * density
            setColor(context.getColor(R.color.take_back))
        }
        val bar = GradientDrawable().apply {
            cornerRadius = 2 * density
            setColor(accent)
        }
        val on = LayerDrawable(arrayOf(pill, bar)).apply {
            setLayerInset(0, dp(3), dp(4), dp(3), dp(6))
            setLayerGravity(1, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            setLayerSize(1, dp(16), dp(3))
            setLayerInsetBottom(1, dp(2))
        }
        val states = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_selected), on)
            addState(intArrayOf(), null)
        }
        val mask = GradientDrawable().apply {
            cornerRadius = 12 * density
            setColor(0xFFFFFFFF.toInt())
        }
        val maskInset = LayerDrawable(arrayOf(mask)).apply { setLayerInset(0, dp(3), dp(4), dp(3), dp(6)) }
        return RippleDrawable(ColorStateList.valueOf(context.getColor(R.color.key_pressed)), states, maskInset)
    }

    /** A key drawn as the keyboard draws its grey keys: rounded, with a 1 dp shadow below. */
    private fun keyBackground(): Drawable {
        val radius = 7 * density
        fun shape(color: Int) = GradientDrawable().apply {
            cornerRadius = radius
            setColor(context.getColor(color))
        }
        val face = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(R.color.key_pressed))
            addState(intArrayOf(), shape(R.color.key_mod))
        }
        return LayerDrawable(arrayOf(shape(R.color.key_shadow), face)).apply {
            setLayerInset(0, dp(3), dp(5), dp(3), dp(3))
            setLayerInset(1, dp(3), dp(4), dp(3), dp(4))
        }
    }

    private fun key(text: String, description: Int, onClick: (View) -> Unit): TextView = TextView(context).apply {
        this.text = text
        contentDescription = context.getString(description)
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        gravity = Gravity.CENTER
        background = keyBackground()
        isClickable = true
        isFocusable = true
        setOnClickListener(onClick)
        layoutParams = LayoutParams(dp(DEFAULT_KEY_DP), LayoutParams.MATCH_PARENT)
    }

    // Held, Backspace repeats as the keyboard's does: after a pause, then quickly.
    private val repeat = object : Runnable {
        override fun run() {
            listener.onBackspace()
            postDelayed(this, REPEAT_MS)
        }
    }

    // A touch deletes on press, as the keys do; TalkBack's click, which comes with no touch,
    // deletes once through the accessibility action.
    @SuppressLint("ClickableViewAccessibility")
    private fun backspace(): View = ImageButton(context).apply {
        setImageResource(R.drawable.ic_backspace)
        imageTintList = ColorStateList.valueOf(textColor)
        contentDescription = context.getString(R.string.emoji_backspace)
        background = keyBackground()
        setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (haptics) KeyFeel.tap(v)
                    listener.onBackspace()
                    this@EmojiPanel.postDelayed(repeat, REPEAT_START_MS)
                }
                // A second finger lifting ends the hold too: deleting must never outlast a lift.
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL ->
                    this@EmojiPanel.removeCallbacks(repeat)
            }
            false
        }
        accessibilityDelegate = object : AccessibilityDelegate() {
            override fun performAccessibilityAction(host: View, action: Int, args: android.os.Bundle?): Boolean {
                if (action != android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK) {
                    return super.performAccessibilityAction(host, action, args)
                }
                listener.onBackspace()
                return true
            }
        }
        layoutParams = LayoutParams(dp(DEFAULT_KEY_DP), LayoutParams.MATCH_PARENT)
    }

    /** Stops a held Backspace: the panel closing or its keys going must not leave it deleting. */
    fun stopRepeat() = removeCallbacks(repeat)

    override fun onDetachedFromWindow() {
        stopRepeat()
        super.onDetachedFromWindow()
    }

    private inner class Cells : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val cell = convertView as? TextView ?: TextView(context).apply {
                // dp, not sp: a larger system font must not push the grid out of its columns.
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, size.glyphDp)
                setTextColor(textColor)
                gravity = Gravity.CENTER
                includeFontPadding = false
                layoutParams = AbsListViewParams(LayoutParams.MATCH_PARENT, dp(size.heightDp))
                background = cellBackground()
            }
            val emoji = shown[position]
            cell.text = emoji.text
            // TalkBack reads the Vietnamese name; without one, the emoji itself.
            cell.contentDescription = emoji.name.ifEmpty { null }
            return cell
        }
    }

    private fun cellBackground(): Drawable {
        val mask = GradientDrawable().apply {
            cornerRadius = 10 * density
            setColor(0xFFFFFFFF.toInt())
        }
        return RippleDrawable(ColorStateList.valueOf(context.getColor(R.color.key_mod)), null, mask)
    }

    private fun dp(v: Int) = (v * density).roundToInt()

    companion object {
        /** The side keys' share of the width the keys use, as on the letters. */
        const val SIDE_KEY_SHARE = 0.15f

        private const val DEFAULT_ROW_DP = 54
        private const val DEFAULT_KEY_DP = 62
        private const val REPEAT_START_MS = 400L
        private const val REPEAT_MS = 50L

        private val ColorDrawableNone = android.graphics.drawable.ColorDrawable(0)

        val TAB_NAMES = mapOf(
            EmojiTab.RECENT to R.string.emoji_tab_recent,
            EmojiTab.SMILEYS to R.string.emoji_tab_smileys,
            EmojiTab.ANIMALS to R.string.emoji_tab_animals,
            EmojiTab.FOOD to R.string.emoji_tab_food,
            EmojiTab.TRAVEL to R.string.emoji_tab_travel,
            EmojiTab.ACTIVITIES to R.string.emoji_tab_activities,
            EmojiTab.OBJECTS to R.string.emoji_tab_objects,
            EmojiTab.SYMBOLS to R.string.emoji_tab_symbols,
            EmojiTab.FLAGS to R.string.emoji_tab_flags,
        )

        private val TAB_ICONS = mapOf(
            EmojiTab.RECENT to R.drawable.ic_emoji_recent,
            EmojiTab.SMILEYS to R.drawable.ic_emoji,
            EmojiTab.ANIMALS to R.drawable.ic_emoji_animals,
            EmojiTab.FOOD to R.drawable.ic_emoji_food,
            EmojiTab.TRAVEL to R.drawable.ic_emoji_travel,
            EmojiTab.ACTIVITIES to R.drawable.ic_emoji_activities,
            EmojiTab.OBJECTS to R.drawable.ic_emoji_objects,
            EmojiTab.SYMBOLS to R.drawable.ic_emoji_symbols,
            EmojiTab.FLAGS to R.drawable.ic_emoji_flags,
        )
    }
}

private typealias AbsListViewParams = android.widget.AbsListView.LayoutParams
