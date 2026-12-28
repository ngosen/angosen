package io.github.ngosen.android

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.TextAppearanceSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.ngosen.keyboard.Method
import io.github.ngosen.keyboard.Toolbar
import kotlin.math.roundToInt

/** The tool's drawing; none for [Toolbar.Tool.METHOD], whose button names the method in letters. */
internal val Toolbar.Tool.icon
    get() = when (this) {
        Toolbar.Tool.GRID -> R.drawable.ic_tools
        Toolbar.Tool.CLIPS -> R.drawable.ic_clip
        Toolbar.Tool.VOICE -> R.drawable.ic_mic
        Toolbar.Tool.EDIT -> R.drawable.ic_edit
        Toolbar.Tool.UNDO -> R.drawable.ic_tool_undo
        Toolbar.Tool.REDO -> R.drawable.ic_tool_redo
        Toolbar.Tool.ONE_HAND -> R.drawable.ic_one_hand
        Toolbar.Tool.FLOAT -> R.drawable.ic_float
        Toolbar.Tool.SPLIT -> R.drawable.ic_split
        Toolbar.Tool.APPEARANCE -> R.drawable.ic_nav_keyboard
        Toolbar.Tool.METHOD -> 0
        Toolbar.Tool.TELEX_WORD -> R.drawable.ic_telex_word
        Toolbar.Tool.SOUND -> R.drawable.ic_sound
        Toolbar.Tool.VIBRATION -> R.drawable.ic_vibration
        Toolbar.Tool.SETTINGS -> R.drawable.ic_tune
        Toolbar.Tool.HIDE -> R.drawable.ic_hide
        Toolbar.Tool.EMOJI -> R.drawable.ic_emoji
    }

/** The method in letters, for the button that switches it. */
internal val Method.glyph
    get() = when (this) {
        Method.TELEX -> R.string.tool_telex_glyph
        Method.VNI -> R.string.tool_vni_glyph
        Method.BIAN -> R.string.tool_bian_glyph
    }

internal val Method.title
    get() = when (this) {
        Method.TELEX -> R.string.method_telex
        Method.VNI -> R.string.method_vni
        Method.BIAN -> R.string.method_bian
    }

/** What the button that switches to this method is called. */
internal val Method.switchTo
    get() = when (this) {
        Method.TELEX -> R.string.tool_to_telex
        Method.VNI -> R.string.tool_to_vni
        Method.BIAN -> R.string.tool_to_bian
    }

/** A button with an [icon], or a short [glyph] drawn as one, and its [label]. */
@SuppressLint("ViewConstructor")
internal class ToolTile(
    context: Context,
    label: String,
    icon: Int = 0,
    glyph: String? = null,
    named: Boolean = true,
) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val image = if (glyph == null) ImageView(context).apply { setImageResource(icon) } else null
    private val name = if (named) name(label) else null
    private val sign = glyph?.let(::sign)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(4), 0, dp(4), 0)
        contentDescription = label
        image?.let { addView(it, LayoutParams(dp(24), dp(24))) }
        sign?.let { addView(it, LayoutParams(LayoutParams.WRAP_CONTENT, dp(24))) }
        name?.let { addView(it, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) }) }
        light(false)
    }

    private fun name(label: String) = TextView(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f * textScale(context))
        includeFontPadding = false
        gravity = Gravity.CENTER
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun sign(glyph: String) = TextView(context).apply {
        text = glyph
        // In dp: it stands for an icon, the same size as the others.
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        includeFontPadding = false
        gravity = Gravity.CENTER
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Turns the icon, as an arrow drawn once for every way. */
    fun turn(degrees: Float) = apply { image?.rotation = degrees }

    fun draw(icon: Int) = image?.setImageResource(icon)

    /** Lit while what it switches is on. */
    fun light(on: Boolean) {
        isSelected = on
        val color = context.getColor(if (on) R.color.on_key_action else R.color.key_text)
        val shape = GradientDrawable().apply {
            cornerRadius = 14 * density
            setColor(context.getColor(if (on) R.color.key_action else R.color.key))
        }
        background = RippleDrawable(ColorStateList.valueOf(context.getColor(R.color.key_pressed)), shape, null)
        image?.imageTintList = ColorStateList.valueOf(color)
        sign?.setTextColor(color)
        name?.setTextColor(color)
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    /**
     * Fits a tile [width] by [height] px: with too little height for the icon over two lines of
     * the name they stand side by side, or where that is too narrow the icon shrinks,
     * and on the lowest keys the name a little too.
     */
    fun fit(width: Int, height: Int) {
        val low = height < (ICON_DP + TWO_LINES_DP * textScale(context)) * density
        val beside = low && width >= dp(SIDE_BY_SIDE_DP)
        val least = low && !beside && height < (SMALL_ICON_DP + 2 + TWO_LINES_DP * textScale(context)) * density
        val size = dp(if (least) LEAST_ICON_DP else if (low && !beside) SMALL_ICON_DP else FULL_ICON_DP)
        val way = if (beside) HORIZONTAL else VERTICAL
        if (orientation == way && iconSize == size) return
        orientation = way
        iconSize = size
        image?.layoutParams = LayoutParams(size, size)
        sign?.layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, size)
        sign?.setTextSize(TypedValue.COMPLEX_UNIT_DIP, if (least) 14f else 17f)
        name?.setTextSize(TypedValue.COMPLEX_UNIT_DIP, (if (least) 11f else 12.5f) * textScale(context))
        // Set again as a whole: a start margin changed in place is not resolved to a side.
        name?.layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            if (beside) marginStart = dp(6) else topMargin = dp(if (least) 1 else if (low) 2 else 4)
        }
    }

    private var iconSize = dp(FULL_ICON_DP)

    private fun dp(v: Int) = (v * density).roundToInt()

    companion object {
        /** The panels keep the keys' height, so the names follow the phone's text size only so far. */
        fun textScale(context: Context) = context.resources.configuration.fontScale.coerceIn(1f, 1.3f)

        // Icon with its gap, and two lines of the name.
        const val ICON_DP = 28
        const val TWO_LINES_DP = 34
        private const val SIDE_BY_SIDE_DP = 110
        private const val FULL_ICON_DP = 24
        private const val SMALL_ICON_DP = 20
        private const val LEAST_ICON_DP = 16
    }
}

/** The tools with their names, in the keys' place: held, one moves among the others or to the zone that hides it. */
@SuppressLint("ViewConstructor")
internal class ToolsPanel(context: Context, private val onHiddenTools: () -> Unit) : ViewGroup(context) {
    private val density = resources.displayMetrics.density
    private val gap = dp(8)
    private var columns = COLUMNS

    private var tiles = emptyList<ToolTile>()
    private var draggable = false

    // Under the tiles where there is room left: holding a button is not a thing anyone would guess.
    private val hint = TextView(context).apply {
        setText(R.string.tools_hint)
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f * ToolTile.textScale(context))
        setTextColor(context.getColor(R.color.bar_icon))
        gravity = Gravity.CENTER
        maxLines = 2
    }

    // Where a tool is dropped to hide it, and what then says so: both in the hint's place, or over
    // the last row's lower edge where the tiles leave none.
    private val zoneShape = GradientDrawable().apply { cornerRadius = 12 * density }
    private val zoneText = TextView(context).apply {
        setText(R.string.tools_hide)
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f * ToolTile.textScale(context))
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER_VERTICAL
        compoundDrawablePadding = dp(8)
        setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_eye_off, 0, 0, 0)
    }
    private val zone = LinearLayout(context).apply {
        gravity = Gravity.CENTER
        background = zoneShape
        elevation = 2 * density
        visibility = GONE
        addView(zoneText, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
    }
    private val snackText = TextView(context).apply {
        setTextColor(context.getColor(R.color.on_snack))
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f * ToolTile.textScale(context))
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val snackButton = Button(context, null, android.R.attr.borderlessButtonStyle).apply {
        setText(R.string.tools_show_again)
        isAllCaps = false
        setTextColor(context.getColor(R.color.snack_action))
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f * ToolTile.textScale(context))
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        minHeight = 0
        minimumHeight = 0
        setPadding(dp(12), 0, dp(12), 0)
        stateListAnimator = null
    }
    private val snack = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPaddingRelative(dp(16), 0, dp(4), 0)
        background = GradientDrawable().apply {
            cornerRadius = 12 * density
            setColor(context.getColor(R.color.snack))
        }
        elevation = 2 * density
        visibility = GONE
        // Taps on it must not reach the tiles below.
        isClickable = true
        addView(snackText, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(snackButton, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
    }
    private val hideSnack = Runnable { closeSnack() }

    private val gapPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = context.getColor(R.color.bar_icon)
        alpha = 150
        pathEffect = DashPathEffect(floatArrayOf(5 * density, 4 * density), 0f)
    }

    // With tools hidden the hint is the way to them; with none it says how to arrange the grid.
    private fun sayHint(hidden: Int) {
        val action = context.getString(R.string.tools_show_again)
        hint.text = if (hidden == 0) {
            context.getString(R.string.tools_hint)
        } else {
            SpannableStringBuilder(context.getString(R.string.tools_hidden_count, hidden)).append(" · ").append(
                action,
                TextAppearanceSpan("sans-serif-medium", Typeface.NORMAL, -1, ColorStateList.valueOf(context.getColor(R.color.key_text)), null),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
        val shape = GradientDrawable().apply {
            cornerRadius = 12 * density
            setColor(context.getColor(R.color.key))
        }
        hint.background = if (hidden == 0) null else RippleDrawable(ColorStateList.valueOf(context.getColor(R.color.key_pressed)), shape, null)
        hint.minHeight = if (hidden == 0) 0 else dp(FOOT_DP)
        hint.setPadding(dp(16), 0, dp(16), 0)
        hint.setOnClickListener(if (hidden == 0) null else OnClickListener { onHiddenTools() })
        hint.isClickable = hidden > 0
    }

    /** Shows [tiles], with [hidden] more hidden; when [draggable], room is kept under them to say so and to hide one. */
    fun show(tiles: List<ToolTile>, hidden: Int, draggable: Boolean) {
        sayHint(hidden)
        closeSnack()
        removeAllViews()
        places.clear()
        glides = false
        this.tiles = tiles
        this.draggable = draggable
        tiles.forEach(::addView)
        if (!draggable) return
        addView(hint)
        addView(zone)
        addView(snack)
    }

    /** The same tiles in another order: each slides to its new place. */
    fun arrange(tiles: List<ToolTile>) {
        if (tiles == this.tiles) return
        this.tiles = tiles
        glides = true
        requestLayout()
    }

    /** The place among the tiles nearest to ([x], [y]). */
    fun slotAt(x: Float, y: Float): Int {
        if (tiles.isEmpty()) return 0
        val along = if (layoutDirection == LAYOUT_DIRECTION_RTL) width - x else x
        val column = ((along - gap / 2f) / (tileWidth + gap)).toInt().coerceIn(0, columns - 1)
        val row = ((y - paddingTop - gap / 2f) / (tileHeight + gap)).toInt().coerceAtLeast(0)
        return (row * columns + column).coerceAtMost(tiles.lastIndex)
    }

    /** The tile in the air: its place is outlined, or with [dim] still shows it, as it stays there. */
    fun hold(tile: ToolTile?, dim: Boolean = false) {
        if (held !== tile) held?.alpha = 1f
        held = tile
        tile?.alpha = if (dim) DIM else 0f
        invalidate()
    }

    private var held: ToolTile? = null

    /** The zone that hides a tool, while one that may be hidden is in the air; [hot] with the finger on it. */
    fun showZone(shown: Boolean, hot: Boolean = false) {
        if (shown) closeSnack()
        zone.visibility = if (shown) VISIBLE else GONE
        hint.alpha = if (shown || snack.visibility == VISIBLE) 0f else 1f
        val ink = context.getColor(if (hot) R.color.on_snack else R.color.key_text)
        zoneShape.setColor(context.getColor(if (hot) R.color.snack else R.color.key))
        if (hot) zoneShape.setStroke(0, 0) else zoneShape.setStroke(dp(1), ink, 5 * density, 4 * density)
        zoneText.setTextColor(ink)
        zoneText.compoundDrawableTintList = ColorStateList.valueOf(ink)
    }

    /**
     * Whether ([x], [y]) is in the zone, or below it, for a tool lifted at [from]: the zone may lie
     * over the tile itself, so only a move down hides it.
     */
    fun inZone(x: Float, y: Float, from: Float) = zone.visibility == VISIBLE && zone.height > 0 &&
        x >= zone.left && x < zone.right && y >= maxOf(zone.top.toFloat(), from + dp(DOWN_DP))

    /** Says that the tool called [name] is hidden, for as long as [undo] is offered. */
    fun offerBack(name: CharSequence, undo: () -> Unit) {
        snackText.text = context.getString(R.string.tools_hidden, name)
        snackText.maxLines = 1
        snackButton.visibility = VISIBLE
        snackButton.setOnClickListener {
            closeSnack()
            undo()
        }
        openSnack()
    }

    /** Says [text] for a while, under the tiles or over the last row's lower edge. */
    fun tell(text: CharSequence) {
        snackText.text = text
        snackText.maxLines = 2
        snackButton.visibility = GONE
        openSnack()
    }

    private fun openSnack() {
        snack.visibility = VISIBLE
        hint.alpha = 0f
        removeCallbacks(hideSnack)
        postDelayed(hideSnack, SnackTime.millis(context))
    }

    fun closeSnack() {
        removeCallbacks(hideSnack)
        snack.visibility = GONE
        hint.alpha = 1f
    }

    override fun onDetachedFromWindow() {
        closeSnack()
        super.onDetachedFromWindow()
    }

    private var tileWidth = 0
    private var tileHeight = 0
    private var footHeight = 0

    // Where each tile last stood, so it can slide from there.
    private val places = mutableMapOf<View, Pair<Int, Int>>()
    private var glides = false

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val room = h - paddingTop - paddingBottom
        fun widthIn(columns: Int) = ((w - gap * (columns + 1)) / columns).coerceAtLeast(0)
        fun rowsOf(columns: Int) = (tiles.size + columns - 1) / columns
        fun heightIn(columns: Int, foot: Int = 0) =
            rowsOf(columns).let { if (it == 0) 0 else (room - foot - gap * (it + 1)) / it }
        // One-handed keys or large text leave a full row of names too little room.
        val least = NAME_DP * ToolTile.textScale(context) * density
        columns = (COLUMNS downTo FEWEST + 1).firstOrNull { widthIn(it) >= least } ?: FEWEST
        // On low keys narrower tiles, whose names wrap, beat one more row that would cut them.
        val twoLines = (ToolTile.ICON_DP + ToolTile.TWO_LINES_DP * ToolTile.textScale(context)) * density
        while (columns < COLUMNS && heightIn(columns) < twoLines && widthIn(columns + 1) >= NAME_DP * density) columns++
        if (heightIn(columns) < twoLines && rowsOf(columns + 1) < rowsOf(columns) && widthIn(columns + 1) >= NAME_DP * density) columns++
        tileWidth = widthIn(columns)
        // Sideways the rows are low: the tiles shrink to stay in the keys' height. Where they can
        // spare it, they leave the foot free.
        val spared = if (draggable) heightIn(columns, dp(FOOT_DP) + gap / 2) else 0
        val clear = spared >= twoLines
        tileHeight = (if (clear) spared else heightIn(columns)).coerceIn(0, dp(TILE_DP))
        footHeight = dp(if (clear) FOOT_DP else LOW_FOOT_DP)
        val exact = MeasureSpec.EXACTLY
        for (tile in tiles) {
            tile.fit(tileWidth, tileHeight)
            tile.measure(MeasureSpec.makeMeasureSpec(tileWidth, exact), MeasureSpec.makeMeasureSpec(tileHeight, exact))
        }
        val across = MeasureSpec.makeMeasureSpec((w - 2 * gap).coerceAtLeast(0), exact)
        snack.measure(across, MeasureSpec.makeMeasureSpec(footHeight, exact))
        // Over the last row it leaves the upper half free, to drop a tool there and not hide it.
        val zoneHeight = if (clear) footHeight else ((tileHeight + gap) / 2).coerceIn(dp(LEAST_ZONE_DP), footHeight)
        zone.measure(across, MeasureSpec.makeMeasureSpec(zoneHeight, exact))
        hint.measure(MeasureSpec.makeMeasureSpec((w - 2 * gap).coerceAtLeast(0), MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED)
        hint.visibility = if (hint.measuredHeight <= h - paddingBottom - underTiles()) VISIBLE else INVISIBLE
        setMeasuredDimension(w, h)
    }

    // The top of what the tiles leave free.
    private fun underTiles() = paddingTop + gap + (tiles.size + columns - 1) / columns * (tileHeight + gap)

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for ((i, tile) in tiles.withIndex()) {
            val column = (i % columns).let { if (layoutDirection == LAYOUT_DIRECTION_RTL) columns - 1 - it else it }
            val x = gap + column * (tileWidth + gap)
            val y = paddingTop + gap + i / columns * (tileHeight + gap)
            tile.layout(x, y, x + tileWidth, y + tileHeight)
            val (oldX, oldY) = places.put(tile, x to y) ?: continue
            if (!glides || (oldX == x && oldY == y)) continue
            // From where it is seen now, which may be half way to the last place.
            tile.translationX += oldX - x
            tile.translationY += oldY - y
            tile.animate().translationX(0f).translationY(0f).setDuration(GLIDE_MS).start()
        }
        val bottom = b - t - paddingBottom
        val under = underTiles()
        // Centred in what is left under the tiles.
        val hintTop = under + (bottom - under - hint.measuredHeight) / 2
        val hintLeft = (r - l - hint.measuredWidth) / 2
        hint.layout(hintLeft, hintTop, hintLeft + hint.measuredWidth, hintTop + hint.measuredHeight)
        for (foot in listOf(zone, snack)) {
            val left = bottom - under - foot.measuredHeight
            val top = if (left >= 0) under + left / 2 else bottom - foot.measuredHeight - gap / 2
            foot.layout(gap, top, gap + foot.measuredWidth, top + foot.measuredHeight)
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        held?.takeIf { it.alpha == 0f }?.let {
            val edge = gapPaint.strokeWidth / 2
            canvas.drawRoundRect(it.left + edge, it.top + edge, it.right - edge, it.bottom - edge, 14 * density, 14 * density, gapPaint)
        }
        super.dispatchDraw(canvas)
    }

    private fun dp(v: Int) = (v * density).roundToInt()

    private companion object {
        const val COLUMNS = 5
        const val FEWEST = 3
        const val TILE_DP = 88
        const val FOOT_DP = 44
        const val LOW_FOOT_DP = 36
        const val LEAST_ZONE_DP = 24
        const val DOWN_DP = 16
        const val GLIDE_MS = 150L
        const val DIM = 0.38f

        // The narrowest tile whose name stays whole on two lines, at the standard text size.
        const val NAME_DP = 60
    }
}

/** The toolbar: its visible buttons spread evenly, the first and the last at the ends. */
@SuppressLint("ViewConstructor")
internal class ToolRow(context: Context, private val button: Int) : ViewGroup(context) {
    /** Whether buttons slide to a new place, making room for one being dragged, rather than jump. */
    var glides = false

    private val places = mutableMapOf<View, Int>()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val exact = MeasureSpec.EXACTLY
        for (i in 0 until childCount) {
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(button, exact), MeasureSpec.makeMeasureSpec(h, exact))
        }
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val shown = (0 until childCount).map(::getChildAt).filter { it.visibility != GONE }
        val room = r - l - paddingLeft - paddingRight
        val lefts = Toolbar.spread(room, button, shown.size)
        val views = if (layoutDirection == LAYOUT_DIRECTION_RTL) shown.reversed() else shown
        for ((view, x) in views.zip(lefts.toList())) {
            view.layout(paddingLeft + x, 0, paddingLeft + x + button, b - t)
            val before = places[view]
            if (glides && before != null && before != x) {
                // From where it is seen now, which may be half way to the last place.
                view.translationX += before - x
                view.animate().translationX(0f).setDuration(GLIDE_MS).start()
            }
        }
        places.clear()
        for ((view, x) in views.zip(lefts.toList())) places[view] = x
    }

    private companion object {
        const val GLIDE_MS = 150L
    }
}
