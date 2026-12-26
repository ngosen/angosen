package io.github.ngosen.android

import android.annotation.SuppressLint
import android.app.Activity
import android.content.res.ColorStateList
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.ngosen.keyboard.KeyboardFit
import io.github.ngosen.keyboard.Method
import io.github.ngosen.keyboard.ToolGrid
import io.github.ngosen.keyboard.Toolbar
import io.github.ngosen.keyboard.Toolbar.Tool
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The appearance page's toolbar: a tile for each tool, tapped to put its button in the bar or take
 * it out, and the bar itself over the docked [keys]. A tile held, or a button of the bar, can be
 * dragged to its place there.
 */
internal class ToolbarSection(
    private val page: Activity,
    private val prefs: Prefs,
    private val keys: KeyboardView,
    private val dock: PreviewDock,
    private val openPreview: () -> Unit,
) {
    private val density = page.resources.displayMetrics.density
    private val frame = page.findViewById<FrameLayout>(R.id.preview_bar)
    private val list = page.findViewById<LinearLayout>(R.id.toolbar_tiles)
    private val room: TextView = page.findViewById(R.id.toolbar_room)
    private val absent: TextView = page.findViewById(R.id.toolbar_absent)
    private val over = page.findViewById<ViewGroup>(android.R.id.content)

    private val bar = ToolRow(page, dp(Toolbar.BUTTON_DP)).apply { setPaddingRelative(0, 0, dp(Toolbar.PAD_DP), 0) }
    private val buttons = Tool.entries.associateWith(::button)
    private val tiles = Toolbar.CHOICES.associateWith(::tile)

    // No more can be chosen than an upright phone fits.
    private val most = page.resources.configuration.let { Toolbar.roomFor(minOf(it.screenWidthDp, it.screenHeightDp)) }
    private var voice = true

    // How wide the bar is, in dp, and the tools it shows.
    private var barDp = 0f
    private var oneHandFits = true
    private val splitFits = KeyboardFit.splitFits(page.resources.configuration.screenWidthDp.toFloat())
    private var shown = emptySet<Tool>()
    private var placed = emptyList<Tool>()

    private class Drag(val tool: Tool, val fromBar: Boolean, val floating: View, val visible: Set<Tool>, val x: Float, val y: Float) {
        // Told from a hold that only trembled.
        var moved = false
        var over = fromBar

        // The bar as it would be if dropped now.
        var preview: List<Tool>? = null
    }

    private var drag: Drag? = null
    private val now get() = drag?.preview ?: prefs.toolbar

    // The finger on the page when there is only one, so the one a hold belongs to.
    private var fingerId = 0
    private var fingerX = 0f
    private var fingerY = 0f
    private var alone = false

    // The bar's button under the finger, and where the finger came down on it.
    private var pressed: Tool? = null
    private var downX = 0f
    private var downY = 0f

    init {
        frame.setBackgroundColor(keys.context.getColor(R.color.keyboard_bg))
        frame.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        layTiles(list, Toolbar.CHOICES.map(tiles::getValue))
        page.findViewById<View>(R.id.grid_reset).setOnClickListener { prefs.toolGrid = ToolGrid() }
        page.findViewById<View>(R.id.toolbar_reset).setOnClickListener { prefs.toolbar = Toolbar.DEFAULT }
        dock.onWidth = ::fitBar
    }

    private fun glyph() = page.getString(if (prefs.method == Method.VNI) R.string.tool_vni_glyph else R.string.tool_telex_glyph)

    @SuppressLint("ClickableViewAccessibility") // only a picture of the bar to TalkBack, which has the tiles
    private fun button(tool: Tool): View {
        val button = ImageView(page).apply {
            scaleType = ImageView.ScaleType.CENTER
            if (tool != Tool.METHOD) setImageResource(tool.icon)
            imageTintList = ColorStateList.valueOf(keys.context.getColor(R.color.bar_icon))
        }
        if (tool in Toolbar.CHOICES) {
            button.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    pressed = tool
                    downX = fingerX
                    downY = fingerY
                }
                false
            }
            button.setOnLongClickListener { lift(tool, fromBar = true) }
            button.isHapticFeedbackEnabled = false
        }
        return button
    }

    // Tinted here too: the tile may not tint one set before it is laid out.
    private fun drawMethod(tile: CheckBox) = tile.setCompoundDrawablesRelativeWithIntrinsicBounds(
        null,
        GlyphDrawable(glyph(), density).apply { setTintList(page.getColorStateList(R.color.tool_choice)) },
        null,
        null,
    )

    private fun blank(tool: Tool, into: ViewGroup): CheckBox {
        val tile = page.layoutInflater.inflate(R.layout.tile_tool, into, false) as CheckBox
        tile.setText(name(tool))
        if (tool == Tool.METHOD) drawMethod(tile) else tile.setCompoundDrawablesRelativeWithIntrinsicBounds(0, tool.icon, 0, 0)
        // The icons come in the colours of other places.
        tile.compoundDrawableTintList = page.getColorStateList(R.color.tool_choice)
        return tile
    }

    private fun tile(tool: Tool): CheckBox {
        val tile = blank(tool, list)
        tile.setOnClickListener {
            val chosen = prefs.toolbar
            when {
                tool in chosen -> prefs.toolbar = chosen - tool
                chosen.size < most -> prefs.toolbar = chosen + tool
                else -> {
                    // The box ticked itself; the note under the tiles says why it cannot be.
                    tile.isChecked = false
                    room.setTextColor(page.getColor(R.color.danger))
                }
            }
        }
        tile.setOnLongClickListener { lift(tool, fromBar = false) }
        tile.isHapticFeedbackEnabled = false
        return tile
    }

    private fun name(tool: Tool) = when (tool) {
        Tool.CLIPS -> R.string.bar_clips
        Tool.VOICE -> R.string.tool_voice
        Tool.EDIT -> R.string.tool_edit
        Tool.UNDO -> R.string.tool_undo
        Tool.REDO -> R.string.tool_redo
        Tool.ONE_HAND -> R.string.tool_one_hand
        Tool.FLOAT -> R.string.tool_float
        Tool.SPLIT -> R.string.tool_split
        Tool.APPEARANCE -> R.string.tool_appearance
        Tool.METHOD -> R.string.toolbar_method
        Tool.SOUND -> R.string.tool_sound
        Tool.VIBRATION -> R.string.tool_vibration
        Tool.SETTINGS -> R.string.bar_settings
        Tool.HIDE -> R.string.bar_hide
        Tool.GRID, Tool.EMOJI -> error("$tool is always in the bar")
    }

    /** As the grid on the keyboard, five in a row; fewer where a name would not fit, all where they do. */
    private fun layTiles(into: LinearLayout, tiles: List<View>) {
        val config = page.resources.configuration
        val width = config.screenWidthDp - 2 * MARGIN_DP
        val columns = listOf(Toolbar.CHOICES.size, 5, 4, 3, 2).first { it == 2 || (width - (it - 1) * GAP_DP) / it >= TILE_DP * config.fontScale }
        for (row in tiles.chunked(columns)) {
            val line = LinearLayout(page).apply {
                dividerDrawable = page.getDrawable(R.drawable.gap_8)
                showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
                isBaselineAligned = false
            }
            for (tile in row) line.addView(tile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            // A last row cut short keeps its tiles as wide as those above. The blanks fill the height
            // too: with any other, the row would take theirs over the tiles'.
            repeat(columns - row.size) {
                line.addView(View(page), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            }
            into.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    // The grid as the page last showed it, so a slider's every step does not lay it again.
    private var gridShown: ToolGrid? = null

    /** The tools hidden from the grid, each a tap from coming back, and the way back to the first order. */
    private fun showHidden() {
        val grid = prefs.toolGrid
        if (grid == gridShown) return
        gridShown = grid
        val hidden = grid.order.filter { it in grid.hidden }
        page.findViewById<View>(R.id.hidden_tools).visibility = if (hidden.isEmpty()) View.GONE else View.VISIBLE
        page.findViewById<View>(R.id.grid_reset).visibility = if (grid == ToolGrid()) View.GONE else View.VISIBLE
        val into = page.findViewById<LinearLayout>(R.id.hidden_tiles)
        into.removeAllViews()
        layTiles(into, hidden.map { tool ->
            blank(tool, into).apply {
                foreground = page.getDrawable(R.drawable.fg_tool_back)
                contentDescription = page.getString(R.string.tools_show_named, page.getString(name(tool)))
                setOnClickListener { prefs.toolGrid = prefs.toolGrid.show(tool) }
            }
        })
    }

    /** Back on the page: the typing method or the phone's voice services may have changed meanwhile. */
    fun resume() {
        (buttons.getValue(Tool.METHOD) as ImageView).setImageDrawable(GlyphDrawable(glyph(), density))
        drawMethod(tiles.getValue(Tool.METHOD))
        gridShown = null
        voice = if (prefs.voiceInside) Dictation.available(page) else VoiceTyping.available(page)
        show()
    }

    /** Shows the stored choice, or during a drag what a drop would make of it. */
    fun show() {
        val chosen = now
        for ((tool, tile) in tiles) {
            tile.isChecked = tool in chosen
            tile.alpha = if (drag?.tool == tool) LIFTED_ALPHA else 1f
        }
        val left = most - chosen.size
        room.setTextColor(page.getColor(R.color.on_surface_variant))
        room.text = if (left > 0) page.getString(R.string.toolbar_room, left) else page.getString(R.string.toolbar_full, most)
        val why = listOfNotNull(
            R.string.toolbar_clips_off.takeIf { Tool.CLIPS in chosen && !prefs.clipHistory },
            R.string.toolbar_split_sideways.takeIf { Tool.SPLIT in chosen && !splitFits },
            R.string.toolbar_voice_missing.takeIf { Tool.VOICE in chosen && !voice },
        )
        absent.visibility = if (why.isEmpty()) View.GONE else View.VISIBLE
        absent.text = why.joinToString("\n") { page.getString(it) }
        showHidden()
        dock.requestLayout()
    }

    private fun fitting(chosen: List<Tool>) = Toolbar.fit(
        Toolbar.order(chosen).filter {
            when (it) {
                Tool.GRID, Tool.EMOJI -> true
                Tool.HIDE -> it in chosen || !keys.systemHides
                Tool.CLIPS -> it in chosen && prefs.clipHistory
                Tool.VOICE -> it in chosen && voice
                Tool.ONE_HAND -> it in chosen && oneHandFits
                Tool.SPLIT -> it in chosen && splitFits
                else -> it in chosen
            }
        },
        barDp - Toolbar.PAD_DP,
        prefs.oneHand != KeyboardFit.Hand.BOTH,
        Tool.HIDE.takeIf { it !in chosen },
    )

    /** Whether the emoji panel's tabs are in the bar's place. */
    var covered = false
        set(value) {
            field = value
            bar.visibility = if (value) View.INVISIBLE else View.VISIBLE
        }

    /** Lines the bar up with the keys in a dock [width] px wide, as the keyboard does, before it is measured. */
    private fun fitBar(width: Int) {
        val sides = keys.sidesFor(width)
        val lp = bar.layoutParams as ViewGroup.MarginLayoutParams
        val left = sides.left.roundToInt()
        val right = sides.right.roundToInt()
        if (lp.leftMargin != left || lp.rightMargin != right) {
            lp.leftMargin = left
            lp.rightMargin = right
            // From one hand to the other the bar stays as wide, and would keep its old place.
            bar.requestLayout()
        }
        barDp = (width - sides.left - sides.right) / density
        oneHandFits = keys.oneHandFits(width)
        shown = fitting(now)
        val lifted = drag?.takeIf { it.fromBar || it.over }?.tool
        for ((tool, button) in buttons) {
            button.visibility = if (tool !in shown) View.GONE else if (tool == lifted) View.INVISIBLE else View.VISIBLE
        }
        val order = Toolbar.order(now)
        if (order == placed) return
        placed = order
        bar.removeAllViews()
        for (tool in order) bar.addView(buttons.getValue(tool))
    }

    /** Sees every touch of the page first: true when a dragged tool takes it. */
    fun touch(event: MotionEvent, pass: (MotionEvent) -> Boolean): Boolean {
        val at = event.actionIndex
        val lifted = event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_POINTER_UP
        val down = when {
            event.actionMasked == MotionEvent.ACTION_CANCEL -> emptyList()
            else -> (0 until event.pointerCount).filter { !lifted || it != at }
        }
        alone = down.size == 1
        // With a second finger down it is not known which one would drag.
        if (event.actionMasked == MotionEvent.ACTION_DOWN || !alone) pressed = null
        if (drag == null && alone) fingerId = event.getPointerId(down[0])
        val finger = event.findPointerIndex(fingerId)
        if (finger >= 0) {
            fingerX = event.getX(finger)
            fingerY = event.getY(finger)
        }
        // The bar does not scroll, so its buttons need no hold first.
        val held = pressed
        if (drag == null && held != null && alone && event.actionMasked == MotionEvent.ACTION_MOVE && beyondSlop(downX, downY)) {
            lift(held, fromBar = true, moved = true)
        }
        if (drag == null) return pass(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> dragged()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(at) == fingerId) {
                // It may have moved since the last move was told.
                dragged()
                drop(keep = true)
            }
            MotionEvent.ACTION_CANCEL -> drop(keep = false)
        }
        return true
    }

    private fun beyondSlop(x: Float, y: Float): Boolean {
        val slop = ViewConfiguration.get(page).scaledTouchSlop
        return abs(fingerX - x) >= slop || abs(fingerY - y) >= slop
    }

    @SuppressLint("RtlHardcoded") // placed by the finger, from the window's left edge
    private fun lift(tool: Tool, fromBar: Boolean, moved: Boolean = false): Boolean {
        // A long click from an accessibility service has no finger to follow.
        if (drag != null || !alone) return false
        pressed = null
        // From here on the finger moves the tool: what is under it must not also click or scroll.
        val time = SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(time, time, MotionEvent.ACTION_CANCEL, fingerX, fingerY, 0)
        page.window.superDispatchTouchEvent(cancel)
        cancel.recycle()
        // There must be a bar in view to drop it on.
        if (!fromBar) openPreview()
        if (prefs.vibrate) KeyFeel.tap(bar, long = true)
        val floating = ToolTile(
            page, page.getString(name(tool)), tool.icon, glyph().takeIf { tool == Tool.METHOD }, named = false,
        ).apply {
            elevation = 12 * density
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            scaleX = 0.8f
            scaleY = 0.8f
            animate().scaleX(1f).scaleY(1f).setDuration(LIFT_MS).start()
        }
        over.addView(floating, FrameLayout.LayoutParams(dp(FLOAT_DP), dp(FLOAT_DP), Gravity.LEFT or Gravity.TOP))
        drag = Drag(tool, fromBar, floating, shown, fingerX, fingerY).also { it.moved = moved }
        bar.glides = true
        dragged()
        show()
        return true
    }

    private fun dragged() {
        val d = drag ?: return
        val at = IntArray(2).also(over::getLocationInWindow)
        val half = dp(FLOAT_DP) / 2f
        d.floating.translationX = fingerX - at[0] - half
        // Above the finger, which would hide it.
        d.floating.translationY = fingerY - at[1] - half - dp(FLOAT_ABOVE_DP)
        if (!d.moved && !beyondSlop(d.x, d.y)) return
        d.moved = true
        val chosen = prefs.toolbar
        val top = IntArray(2).also(frame::getLocationInWindow)[1]
        // Once the tool in the air touches the bar; the keys under it are no place to take one out.
        val over = fingerY - dp(FLOAT_ABOVE_DP) + half >= top
        val preview = when {
            // A button that would not show there must not push out one that does.
            over -> Toolbar.move(chosen, d.tool, slotUnder(d), d.visible, most).takeIf { d.tool in fitting(it) } ?: chosen
            d.fromBar -> chosen - d.tool
            else -> chosen
        }
        if (preview == (d.preview ?: chosen) && over == d.over) return
        if (prefs.vibrate && over) KeyFeel.tap(bar)
        d.preview = preview
        d.over = over
        show()
    }

    private fun slotUnder(d: Drag): Int {
        // As many as the bar shows with the tool in it, wherever it lands.
        val chosen = Toolbar.move(prefs.toolbar, d.tool, 0, d.visible, most)
        val fit = fitting(chosen)
        val width = bar.width - bar.paddingLeft - bar.paddingRight
        val x = fingerX - IntArray(2).also(bar::getLocationInWindow)[0] - bar.paddingLeft
        val along = if (bar.layoutDirection == View.LAYOUT_DIRECTION_RTL) width - x else x
        return Toolbar.slotAt(along, width, dp(Toolbar.BUTTON_DP), fit.count { it in chosen }, fit.size)
    }

    /** Ends a drag: the bar stays as it shows when [keep], else goes back to what it was. */
    fun drop(keep: Boolean) {
        val d = drag ?: return
        val chosen = d.preview.takeIf { keep }
        val button = buttons.getValue(d.tool)
        val lands = chosen != null && d.over && d.tool in chosen && button.width > 0
        drag = null
        if (chosen != null && chosen != prefs.toolbar) prefs.toolbar = chosen
        show()
        // Into its place in the bar, or away.
        val fly = d.floating.animate().setDuration(LIFT_MS)
        if (lands) {
            val from = IntArray(2).also(over::getLocationInWindow)
            val to = IntArray(2).also(bar::getLocationInWindow)
            fly.translationX(to[0] - from[0] + button.left + (button.width - d.floating.width) / 2f)
                .translationY(to[1] - from[1] + (button.height - d.floating.height) / 2f)
        }
        fly.alpha(0f).scaleX(0.8f).scaleY(0.8f).withEndAction {
            over.removeView(d.floating)
            if (drag == null) bar.glides = false
        }.start()
    }

    private fun dp(v: Int) = (v * density).roundToInt()

    private companion object {
        const val MARGIN_DP = 16
        const val GAP_DP = 8

        // The narrowest tile whose name stays on two lines, at the standard text size.
        const val TILE_DP = 70

        // A tool in the air, as on the keyboard: its size, and how far above the finger it hangs.
        const val FLOAT_DP = 56
        const val FLOAT_ABOVE_DP = 24
        const val LIFT_MS = 120L
        const val LIFTED_ALPHA = 0.38f
    }
}
