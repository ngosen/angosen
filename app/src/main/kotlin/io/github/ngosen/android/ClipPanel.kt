package io.github.ngosen.android

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.TypefaceSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.ngosen.keyboard.ClipHistory
import io.github.ngosen.keyboard.ClipKeep
import kotlin.math.roundToInt

/**
 * The clipboard history in the keys' place: recent copies, texts and pictures, newest first, then pinned ones, as
 * cells to tap and paste. A long press selects one cell for the bar's actions. Copied text is shown, never
 * logged; a copy the app marked sensitive is not shown at all, to sight or to TalkBack.
 */
@SuppressLint("ViewConstructor")
internal class ClipPanel(context: Context, private val listener: Listener) : FrameLayout(context) {

    interface Listener {
        fun onPaste(clip: ClipHistory.Clip)
        fun onPasteNumber(clip: ClipHistory.Clip, number: String)
        fun onSelected(clip: ClipHistory.Clip?)
        fun onDelete(clip: ClipHistory.Clip)

        /** Pins [clip], or unpins it when pinned. */
        fun onPin(clip: ClipHistory.Clip)
        fun onClearAll()
        fun onUndo()

        /** The undo bar went away by itself: the removal stands. */
        fun onUndoGone()

        /** The user answered whether to keep pictures too. */
        fun onKeepPictures(keep: Boolean)
    }

    private val density = resources.displayMetrics.density
    private val textColor = context.getColor(R.color.key_text)
    private val mutedColor = context.getColor(R.color.bar_icon)
    private val accent = context.getColor(R.color.key_action)
    private val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val scroll = ScrollView(context).apply {
        // The fade at the bottom says there is more below.
        isVerticalFadingEdgeEnabled = true
        setFadingEdgeLength(dp(26))
    }
    private lateinit var emptyText: TextView
    private val empty = emptyState()
    private val snackText = TextView(context)
    private lateinit var undoButton: View
    private val snack = snackbar()
    private val hideSnack = Runnable {
        hideUndo()
        listener.onUndoGone()
    }

    // Cells by the clip they show, to mark the selected one without building them again.
    private val cells = mutableMapOf<ClipHistory.Clip, View>()

    /** The clip selected by a long press, for the bar's actions; null when none is. */
    var selected: ClipHistory.Clip? = null
        private set

    init {
        list.setPadding(dp(8), 0, dp(8), dp(8))
        scroll.addView(list, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(empty, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(snack, LayoutParams(LayoutParams.MATCH_PARENT, dp(48), Gravity.BOTTOM).apply {
            setMargins(dp(10), 0, dp(10), dp(12))
        })
    }

    // Which clips may be pinned, for the cells' TalkBack actions.
    private var canPin: (ClipHistory.Clip) -> Boolean = { false }

    // The numbers of a copy that the field takes.
    private var numbersOf: (ClipHistory.Clip) -> List<String> = { emptyList() }

    /**
     * Shows [recent] copies, newest first, then [pinned] ones; a selection whose clip is gone is
     * dropped. [canPin] says which may be pinned, [fits] which the field takes: a picture it does
     * not is only counted. [keeps] says which numbers it takes.
     * With [asking], the question whether to keep pictures comes first;
     * [note] says what became of the copy just made, when it is not here.
     */
    fun show(
        recent: List<ClipHistory.Clip>,
        pinned: List<ClipHistory.Clip> = emptyList(),
        canPin: (ClipHistory.Clip) -> Boolean = { false },
        fits: (ClipHistory.Clip) -> Boolean = { true },
        keeps: (String) -> Boolean = { true },
        asking: Boolean = false,
        note: String? = null,
    ) {
        this.canPin = canPin
        numbersOf = { it.numbers.filter(keeps).take(MAX_NUMBERS) }
        list.removeAllViews()
        cells.clear()
        val none = recent.isEmpty() && pinned.isEmpty() && !asking && note == null
        if (none) {
            emptyText.setText(if (Prefs(context).clipPictures == true) R.string.clips_empty_text_pictures else R.string.clips_empty_text)
        }
        empty.visibility = if (none) VISIBLE else GONE
        scroll.visibility = if (none) GONE else VISIBLE
        // From a system font of 1.3 up, one column: two would cut most copies to a few words.
        // Sideways, three: two would stretch a picture into a band.
        val columns = when {
            resources.configuration.fontScale >= LARGE_FONT -> 1
            ((parent as? View)?.width ?: 0) >= dp(WIDE_DP) -> 3
            else -> 2
        }
        if (asking) list.addView(question())
        if (note != null) list.addView(mutedLine(note))
        if (recent.isNotEmpty()) {
            list.addView(header())
            val (shown, unfit) = recent.partition(fits)
            addRows(shown, columns)
            if (unfit.isNotEmpty()) list.addView(mutedLine(context.getString(R.string.clips_unfit, unfit.size)))
        }
        if (pinned.isNotEmpty()) {
            list.addView(pinnedHeader(first = recent.isEmpty()))
            addRows(pinned, columns)
        }
        selected?.let { if (it !in cells) select(null) }
    }

    /** Selects [clip], or nothing; the bar then offers what can be done with it. */
    fun select(clip: ClipHistory.Clip?) {
        if (clip === selected) return
        selected?.let { cells[it] }?.isSelected = false
        selected = clip
        clip?.let { cells[it] }?.isSelected = true
        listener.onSelected(clip)
    }

    /**
     * Offers to undo a removal with [message] for the time the user's accessibility settings
     * ask for, at least five seconds.
     */
    fun showUndo(message: String) = showSnack(message, undo = true)

    /** Says [message] in the undo bar's place. In the panel: Android shows a keyboard's toasts only with the notifications permission. */
    fun showMessage(message: String) = showSnack(message, undo = false)

    private fun showSnack(message: String, undo: Boolean) {
        undoButton.visibility = if (undo) VISIBLE else GONE
        snackText.text = message
        snack.visibility = VISIBLE
        // The last row stays reachable above the bar.
        list.setPadding(dp(8), 0, dp(8), dp(8 + 60))
        removeCallbacks(hideSnack)
        postDelayed(hideSnack, SnackTime.millis(context))
    }

    fun hideUndo() {
        removeCallbacks(hideSnack)
        snack.visibility = GONE
        list.setPadding(dp(8), 0, dp(8), dp(8))
    }

    val undoShown get() = snack.visibility == VISIBLE

    override fun onDetachedFromWindow() {
        removeCallbacks(hideSnack)
        super.onDetachedFromWindow()
    }

    private fun keepSaid() = context.getString(
        when (Prefs(context).clipKeep) {
            ClipKeep.TEN_MINUTES -> R.string.clips_keep_ten_minutes
            ClipKeep.HOUR -> R.string.clips_keep_hour
            ClipKeep.FOUR_HOURS -> R.string.clips_keep_four_hours
        },
    )

    /** "Gần đây · tự xoá sau 1 giờ" and the clear-all button. */
    private fun header(): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(4), 0, 0, 0)
        }
        val title = TextView(context).apply {
            val text = SpannableStringBuilder(context.getString(R.string.clips_recent))
            text.setSpan(TypefaceSpan("sans-serif-medium"), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val start = text.length
            text.append(" · ").append(context.getString(R.string.clips_expiry, keepSaid()))
            text.setSpan(ForegroundColorSpan(mutedColor), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.setSpan(AbsoluteSizeSpan(13, true), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            this.text = text
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isAccessibilityHeading = true
        }
        row.addView(title, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        row.addView(textButton(R.string.clips_clear_all, accent) { listener.onClearAll() })
        return row
    }

    /** "Đã ghim", with more room above it than below when recent copies come first. */
    private fun pinnedHeader(first: Boolean): View = TextView(context).apply {
        setText(R.string.clips_pinned)
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(48)
        setPaddingRelative(dp(4), if (first) 0 else dp(8), 0, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isAccessibilityHeading = true
    }

    private fun mutedLine(said: String): View = TextView(context).apply {
        text = said
        setTextColor(mutedColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setPaddingRelative(dp(4), dp(6), dp(4), dp(10))
    }

    /** Whether to keep pictures too, asked once, when the first one was copied: they go into files. */
    private fun question(): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPaddingRelative(dp(12), dp(10), dp(4), 0)
            background = cellBackground()
        }
        box.addView(TextView(context).apply {
            text = context.getString(R.string.clips_pictures_ask, keepSaid())
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setLineSpacing(0f, 1.15f)
            setPaddingRelative(0, 0, dp(8), 0)
        })
        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        buttons.addView(textButton(R.string.clips_pictures_no, mutedColor) { listener.onKeepPictures(false) })
        buttons.addView(textButton(R.string.clips_pictures_yes, accent) { listener.onKeepPictures(true) })
        box.addView(buttons)
        box.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4)
            bottomMargin = dp(8)
        }
        return box
    }

    // Lower on low keys, so that more than one row still shows.
    private fun pictureHeight(): Int {
        val room = (layoutParams?.height ?: 0) - paddingBottom - dp(48 + 8)
        return (room * 0.7f).roundToInt().coerceIn(dp(56), dp(84))
    }

    /** A copy with numbers has a row to itself, for their buttons to fit beside each other. */
    private fun addRows(clips: List<ClipHistory.Clip>, columns: Int) {
        var beside = emptyList<ClipHistory.Clip>()
        fun flush() {
            if (beside.isNotEmpty()) list.addView(row(beside, columns))
            beside = emptyList()
        }
        for (clip in clips) {
            if (numbersOf(clip).isNotEmpty()) {
                flush()
                list.addView(row(listOf(clip), 1))
                continue
            }
            beside = beside + clip
            if (beside.size == columns) flush()
        }
        flush()
    }

    private fun row(clips: List<ClipHistory.Clip>, columns: Int): View {
        val pictures = clips.any { it.picture != null }
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for (i in 0 until columns) {
            val clip = clips.getOrNull(i)
            // Match parent in a wrap-content row: both cells take the taller one's height. All
            // must match it, or the row measures 0 tall; the filler beside an odd last cell is a
            // Space, which asks for no height of its own.
            val view = if (clip == null) android.widget.Space(context) else cell(clip, beside = pictures)
            row.addView(view, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                if (i > 0) marginStart = dp(8)
            })
        }
        row.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8)
        }
        return row
    }

    private fun cell(clip: ClipHistory.Clip, beside: Boolean): View {
        val view = clip.picture?.let(::pictureCell) ?: if (numbersOf(clip).isEmpty()) textCell(clip, if (beside) 3 else 2) else numbersCell(clip)
        behave(view, clip)
        cells[clip] = view
        view.isSelected = clip === selected
        return view
    }

    private fun pictureCell(picture: ClipHistory.Picture): View = PictureCell(context, ClipPictures.thumb(picture)).apply {
        minimumHeight = pictureHeight()
        contentDescription = context.getString(R.string.clips_picture)
        background = cellBackground()
    }

    /** The text, and under it a button for each number in it. */
    private fun numbersCell(clip: ClipHistory.Clip): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = cellBackground()
        addView(textCell(clip, 2).apply {
            background = null
            minHeight = 0
        })
        val chips = LinearLayout(context).apply { setPaddingRelative(dp(12), 0, dp(12), 0) }
        for (number in numbersOf(clip)) {
            val chip = NumberChip.of(context, number)
            // While a cell is selected a tap moves the selection, here as on the rest of the cell.
            chip.setOnClickListener {
                when {
                    selected === clip -> select(null)
                    selected != null -> select(clip)
                    else -> {
                        KeyFeel.tap(chip)
                        listener.onPasteNumber(clip, number)
                    }
                }
            }
            chip.setOnLongClickListener {
                chip.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                select(clip)
                true
            }
            chips.addView(chip, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(40)).apply {
                if (chips.childCount > 0) marginStart = dp(8)
            })
        }
        addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isHorizontalFadingEdgeEnabled = true
            addView(chips)
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
    }

    private fun textCell(clip: ClipHistory.Clip, lines: Int): TextView = TextView(context).apply {
        minHeight = dp(48)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(textColor)
        setLineSpacing(0f, 1.15f)
        gravity = Gravity.TOP or Gravity.START
        maxLines = lines
        ellipsize = TextUtils.TruncateAt.END
        background = cellBackground()
        if (clip.sensitive) {
            val hidden = context.getString(R.string.clips_hidden)
            val text = SpannableStringBuilder(MASK).append('\n')
            val start = text.length
            text.append(hidden)
            text.setSpan(AbsoluteSizeSpan(13, true), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            this.text = text
            // TalkBack reads the label, never the dots.
            contentDescription = hidden
            val lock = context.getDrawable(R.drawable.ic_lock)!!.mutate()
            lock.setTintList(ColorStateList.valueOf(textColor))
            val size = dp(16)
            lock.setBounds(0, 0, size, size)
            setCompoundDrawablesRelative(null, null, lock, null)
            compoundDrawablePadding = dp(6)
        } else {
            text = preview(clip.text)
            if (clip.pinned) {
                // The pin marks the cell for sight; TalkBack hears it from the section heading.
                val pin = context.getDrawable(R.drawable.ic_pin)!!.mutate()
                pin.setTintList(ColorStateList.valueOf(accent))
                val size = dp(16)
                pin.setBounds(0, 0, size, size)
                setCompoundDrawablesRelative(null, null, pin, null)
                compoundDrawablePadding = dp(6)
            }
        }
    }

    private fun behave(view: View, clip: ClipHistory.Clip) {
        view.setOnClickListener {
            when {
                selected === clip -> select(null)
                selected != null -> select(clip)
                else -> {
                    KeyFeel.tap(view)
                    listener.onPaste(clip)
                }
            }
        }
        view.setOnLongClickListener {
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            select(clip)
            true
        }
        view.accessibilityDelegate = object : AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                val click = if (selected == null) R.string.clips_paste else R.string.clips_select
                info.addAction(AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, context.getString(click)))
                info.addAction(AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, context.getString(R.string.clips_select)))
                info.addAction(AccessibilityAction(R.id.action_clip_delete, context.getString(R.string.clips_delete)))
                if (clip.pinned || canPin(clip)) {
                    val pin = if (clip.pinned) R.string.clips_unpin else R.string.clips_pin
                    info.addAction(AccessibilityAction(R.id.action_clip_pin, context.getString(pin)))
                }
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                if (action == R.id.action_clip_delete) {
                    listener.onDelete(clip)
                    return true
                }
                if (action == R.id.action_clip_pin && (clip.pinned || canPin(clip))) {
                    listener.onPin(clip)
                    return true
                }
                return super.performAccessibilityAction(host, action, args)
            }
        }
    }

    /** A key-coloured cell with the keys' 1 dp shadow; selected, it takes an accent ring. */
    private fun cellBackground(): Drawable {
        val radius = 10 * density
        fun shape(color: Int, ring: Boolean = false) = GradientDrawable().apply {
            cornerRadius = radius
            setColor(color)
            if (ring) setStroke(dp(2), accent)
        }
        val states = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_selected), shape(context.getColor(R.color.key), ring = true))
            addState(intArrayOf(android.R.attr.state_pressed), shape(context.getColor(R.color.key_pressed)))
            addState(intArrayOf(), shape(context.getColor(R.color.key)))
        }
        val layers = LayerDrawable(arrayOf(shape(context.getColor(R.color.key_shadow)), states))
        layers.setLayerInset(0, 0, dp(1), 0, 0)
        layers.setLayerInset(1, 0, 0, 0, dp(1))
        return layers
    }

    private fun emptyState(): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(32), 0, dp(32), 0)
            visibility = GONE
        }
        box.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_clip)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(32), dp(32)))
        box.addView(TextView(context).apply {
            setText(R.string.clips_empty_title)
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(4))
        })
        box.addView(TextView(context).apply {
            emptyText = this
            setTextColor(mutedColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setLineSpacing(0f, 1.2f)
            gravity = Gravity.CENTER
        })
        return box
    }

    private fun snackbar(): View {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(16), 0, dp(4), 0)
            background = GradientDrawable().apply {
                cornerRadius = 10 * density
                setColor(context.getColor(R.color.snack))
            }
            elevation = 6 * density
            visibility = GONE
            // Taps on the bar must not reach the cells below it.
            isClickable = true
        }
        snackText.setTextColor(context.getColor(R.color.on_snack))
        snackText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        bar.addView(snackText, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        undoButton = textButton(R.string.clips_undo, context.getColor(R.color.snack_action)) { listener.onUndo() }
        bar.addView(undoButton)
        return bar
    }

    private fun textButton(text: Int, color: Int, onClick: () -> Unit): Button =
        Button(context, null, android.R.attr.borderlessButtonStyle).apply {
            setText(text)
            isAllCaps = false
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            minHeight = dp(48)
            minimumHeight = dp(48)
            minWidth = dp(72)
            minimumWidth = dp(72)
            setOnClickListener { onClick() }
        }

    private fun dp(v: Int) = (v * density).roundToInt()

    companion object {
        private const val LARGE_FONT = 1.3f
        private const val WIDE_DP = 560
        private const val MASK = "••••••••"

        /** Enough for two lines; a long copy is not laid out whole to show its start. */
        private const val PREVIEW_CHARS = 300

        /** Buttons for the numbers of one copy. */
        private const val MAX_NUMBERS = 3

        /** Line breaks and runs of spaces as single spaces, so two lines show more of the copy. */
        fun preview(text: String): String =
            text.take(PREVIEW_CHARS * 2).replace(Regex("\\s+"), " ").trim().take(PREVIEW_CHARS)
    }
}

/**
 * A copied picture filling its cell, cropped, with a thin edge so that a white one does not melt
 * into the board, and the accent ring when selected.
 */
@SuppressLint("ViewConstructor")
private class PictureCell(context: Context, private val picture: Bitmap?) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val edge = (context.getColor(R.color.key_text) and 0xFFFFFF) or (0x33 shl 24)
    private val accent = context.getColor(R.color.key_action)
    private val pressed = (context.getColor(R.color.key_text) and 0xFFFFFF) or (0x22 shl 24)
    private val over = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pressed }

    // No taller than asked for: a plain view would take all the height it is offered.
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(getDefaultSize(suggestedMinimumWidth, widthMeasureSpec), resolveSize(suggestedMinimumHeight, heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val p = picture ?: return
        if (w == 0 || h == 0) return
        val scale = maxOf(w.toFloat() / p.width, h.toFloat() / p.height)
        val spare = p.height * scale - h
        // A picture as tall as a screen is mostly a screenshot: what tells it apart is at its top,
        // under the clock and the status icons.
        val top = if (p.height >= p.width * TALL) minOf(p.height * scale * STATUS_PART, spare) else spare / 2
        paint.shader = BitmapShader(p, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply {
                setScale(scale, scale)
                postTranslate((w - p.width * scale) / 2, -top)
            })
        }
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val radius = 10 * density
        // The last dp is the cell's shadow.
        val bottom = height - density
        if (paint.shader != null) canvas.drawRoundRect(0f, 0f, width.toFloat(), bottom, radius, radius, paint)
        if (isPressed) canvas.drawRoundRect(0f, 0f, width.toFloat(), bottom, radius, radius, over)
        line.color = if (isSelected) accent else edge
        line.strokeWidth = if (isSelected) 3 * density else density
        val half = line.strokeWidth / 2
        canvas.drawRoundRect(half, half, width - half, bottom - half, radius - half, radius - half, line)
    }

    private companion object {
        const val TALL = 1.7f
        const val STATUS_PART = 0.04f
    }
}
