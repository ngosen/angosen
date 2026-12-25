package io.github.ngosen.android

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.roundToInt

/** What a field allows: moving between [lines], and [copy] out of it, with text [selected] now. */
class EditCan(val lines: Boolean, val copy: Boolean, val selected: Boolean)

/** Arrows, selecting, copy, cut and paste in the keys' place, for text hard to reach with a finger. */
@SuppressLint("ViewConstructor")
internal class EditPanel(context: Context, private val listener: Listener) : ViewGroup(context) {

    interface Listener {
        /** One step; a held arrow sends more until [onMoved]. */
        fun onMove(columns: Int, lines: Int, select: Boolean)
        fun onMoved()
        fun onJump(end: Boolean, select: Boolean)

        /** [id] is one of Android's text menu actions, as android.R.id.copy. */
        fun onMenu(id: Int)
        fun onBackspace()
    }

    var haptics = false

    /** Whether the field has text selected. */
    var textSelected = false
        set(value) {
            field = value
            for (tile in listOf(copyTile, cutTile)) enable(tile, value && copies)
        }

    // Arrows carry the selection along while on.
    private var selecting = false
        set(value) {
            field = value
            selectTile.light(value)
        }
    private var copies = false
    private val density = resources.displayMetrics.density
    private val gap = (6 * density).roundToInt()

    // Runs again and again while its tile is held.
    private var held: (() -> Unit)? = null
    private var moving = false
    private val repeat = object : Runnable {
        override fun run() {
            held?.invoke()
            postDelayed(this, REPEAT_MS)
        }
    }

    private val upTile = arrow(R.string.edit_up, 90f, 0, -1)
    private val downTile = arrow(R.string.edit_down, -90f, 0, 1)
    private val selectTile = tile(R.string.edit_select, R.drawable.ic_edit_select).onTap { selecting = !selecting }
    private val copyTile = menu(R.string.edit_copy, R.drawable.ic_edit_copy, android.R.id.copy)
    private val cutTile = menu(R.string.edit_cut, R.drawable.ic_edit_cut, android.R.id.cut)

    init {
        // Physical sides, as the arrows': the middle columns move the caret, the last holds the text.
        val tiles = listOf(
            tile(R.string.edit_start, R.drawable.ic_edit_start).onTap { listener.onJump(false, selecting) },
            upTile,
            tile(R.string.edit_end, R.drawable.ic_edit_start).turn(180f).onTap { listener.onJump(true, selecting) },
            menu(R.string.edit_select_all, R.drawable.ic_edit_all, android.R.id.selectAll),
            arrow(R.string.edit_left, 0f, -1, 0),
            selectTile,
            arrow(R.string.edit_right, 180f, 1, 0),
            copyTile,
            tile(R.string.edit_delete, R.drawable.ic_backspace).also { hold(it, moves = false) { listener.onBackspace() } },
            downTile,
            cutTile,
            menu(R.string.edit_paste, R.drawable.ic_clip, android.R.id.paste),
        )
        tiles.forEach(::addView)
    }

    fun open(can: EditCan) {
        selecting = false
        copies = can.copy
        textSelected = can.selected
        for (tile in listOf(upTile, downTile)) enable(tile, can.lines)
    }

    /** Lets go of a held tile: closing the panel must not leave it deleting or moving. */
    fun stop() {
        removeCallbacks(repeat)
        held = null
        if (moving) {
            moving = false
            listener.onMoved()
        }
    }

    private fun tile(label: Int, icon: Int, named: Boolean = true) =
        ToolTile(context, context.getString(label), icon, named = named)

    private fun ToolTile.onTap(act: () -> Unit) = apply {
        setOnClickListener {
            // An arrow still held knew the text from before this.
            stop()
            if (haptics) KeyFeel.tap(it)
            act()
        }
    }

    private fun menu(label: Int, icon: Int, id: Int) = tile(label, icon).onTap {
        // Copied, cut or replaced, the selection is done with.
        selecting = false
        listener.onMenu(id)
    }

    private fun arrow(label: Int, degrees: Float, columns: Int, lines: Int) =
        tile(label, R.drawable.ic_one_hand_side, named = false).turn(degrees).also {
            hold(it, moves = true) { listener.onMove(columns, lines, selecting) }
        }

    // Acts on press and repeats while held, as the keys do; TalkBack's click, which comes with no
    // touch, acts once.
    @SuppressLint("ClickableViewAccessibility")
    private fun hold(tile: ToolTile, moves: Boolean, act: () -> Unit) {
        tile.isClickable = true
        tile.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> if (v.isEnabled) {
                    stop()
                    if (haptics) KeyFeel.tap(v)
                    moving = moves
                    act()
                    held = act
                    postDelayed(repeat, REPEAT_START_MS)
                }
                // A second finger lifting ends the hold too: deleting must never outlast a lift.
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> stop()
            }
            false
        }
        tile.accessibilityDelegate = object : AccessibilityDelegate() {
            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                if (action != AccessibilityNodeInfo.ACTION_CLICK || !host.isEnabled) {
                    return super.performAccessibilityAction(host, action, args)
                }
                stop()
                moving = moves
                act()
                stop()
                return true
            }
        }
    }

    private fun enable(tile: View, on: Boolean) {
        tile.isEnabled = on
        tile.alpha = if (on) 1f else OFF_ALPHA
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val tileWidth = ((w - gap * (COLUMNS + 1)) / COLUMNS).coerceAtLeast(0)
        val tileHeight = ((h - paddingBottom - gap * (ROWS + 1)) / ROWS).coerceAtLeast(0)
        val exact = MeasureSpec.EXACTLY
        for (i in 0 until childCount) {
            (getChildAt(i) as ToolTile).fit(tileWidth, tileHeight)
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(tileWidth, exact), MeasureSpec.makeMeasureSpec(tileHeight, exact))
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val tile = getChildAt(i)
            val x = gap + i % COLUMNS * (tile.measuredWidth + gap)
            val y = gap + i / COLUMNS * (tile.measuredHeight + gap)
            tile.layout(x, y, x + tile.measuredWidth, y + tile.measuredHeight)
        }
    }

    private companion object {
        const val COLUMNS = 4
        const val ROWS = 3
        const val REPEAT_START_MS = 400L
        const val REPEAT_MS = 50L
        const val OFF_ALPHA = 0.38f
    }
}
