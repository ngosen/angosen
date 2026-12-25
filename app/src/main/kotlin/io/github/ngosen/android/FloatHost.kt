package io.github.ngosen.android

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import io.github.ngosen.keyboard.FloatFit
import io.github.ngosen.keyboard.Pinch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What the service shows: [frame] across the window's bottom, or, [floating], as a small board
 * anywhere on the screen. The window then covers the whole screen; the service leaves every
 * touch outside [boardInWindow] to the app.
 */
@SuppressLint("ViewConstructor")
class FloatHost(
    context: Context,
    val frame: InputFrame,
    private val listener: Listener,
) : ViewGroup(context) {

    interface Listener : Shaping.Listener {
        /** The board was dropped on the screen's bottom edge. */
        fun onDock()

        /** A drag began: the keys are about to move from under any other finger. */
        fun onMoving()

        /** The board was put at [spot]. */
        fun onMoved(spot: FloatFit.Spot)
    }

    private val density = resources.displayMetrics.density
    private val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    private val margin = dp(MARGIN_DP)
    private val zoneHeight = dp(if (landscape) ZONE_SIDEWAYS_DP else ZONE_DP)

    /** Whether the board floats. */
    var floating = false
        set(value) {
            if (field == value) return
            field = value
            zone.visibility = GONE
            drag = null
            frame.floating = value
            requestLayout()
        }

    /** Where the board stands. */
    var spot
        get() = place
        set(value) {
            if (place == value) return
            place = value
            requestLayout()
        }

    // Follows a drag on every step, so a layout pass in the middle of one leaves the board there.
    private var place = FloatFit.Spot.default(landscape)

    // The bars and cutouts the board keeps clear of.
    private val clear = Rect()

    private val zone = TextView(context).apply {
        setText(R.string.float_drop)
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
        gravity = Gravity.CENTER
        maxLines = 1
        visibility = GONE
    }

    private class Drag(val fingerX: Float, val fingerY: Float, val left: Int, val top: Int, val from: FloatFit.Spot) {
        var moving = false

        // A drag that starts in the zone docks only after leaving it: it may be a move sideways.
        var armed = false
        var over = false
    }

    private var drag: Drag? = null

    /** Whether the board is being moved by its handle. */
    val dragging get() = drag != null

    private val shaping = Shaping(this, frame, listener)

    /** Whether two fingers change the board's shape. */
    var pinches by shaping::pinches

    /** Moves the board to the shape [step] leaves it in. */
    fun play(step: Pinch.Step) = shaping.play(step)

    /** Settles a change of shape under way. */
    fun finish() = shaping.finish()

    // A docked board's height, for one that floats to grow toward.
    private var dockedHeight = 0

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val taken = shaping.touch(event) {
            val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
            super.dispatchTouchEvent(cancel)
            cancel.recycle()
        }
        if (taken) return true
        val used = super.dispatchTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) shaping.landed()
        return used
    }

    /** Where a docked board goes on its way to float, under the fingers' [middle] if they carry it; from the window's bottom. */
    fun floatPlace(middle: Float?): RectF {
        val area = area()
        val w = minOf(floatWidth(), area.width).toFloat()
        val h = FloatFit.rowHeight(w, frame.keyboard.page.rows.size, Float.MAX_VALUE, 0f) * frame.keyboard.page.rows.size + frame.floatExtra
        val left = ((middle ?: (area.left + spot.x * area.width)) - w / 2).coerceIn(area.left.toFloat(), maxOf(area.left.toFloat(), area.right - w))
        return RectF(left, -h - margin, left + w, -margin.toFloat())
    }

    /** Where a floating board goes on its way back to the edge; from the window's bottom. */
    fun dockPlace(): RectF {
        val h = if (dockedHeight > 0) dockedHeight.toFloat() else height * if (landscape) 0.5f else 0.36f
        return RectF(0f, -h, width.toFloat(), 0f)
    }

    /** The board will float with its middle at [x]. */
    fun putMiddle(x: Float) {
        val area = area()
        if (area.width <= 0) return
        place = place.copy(x = (x - area.left) / area.width)
        listener.onMoved(place)
    }

    private fun floatWidth() =
        (FloatFit.widthDp(resources.configuration.smallestScreenWidthDp.toFloat()) * density).roundToInt()

    init {
        // The board's shadow, and a tool lifted off its bar.
        clipChildren = false
        addView(frame)
        addView(zone)
        light(false)
        followHandle()
    }

    // The handle is only dragged; docking has a button of its own.
    @SuppressLint("ClickableViewAccessibility")
    private fun followHandle() = frame.floatStrip.handle.setOnTouchListener { _, e -> follow(e) }

    private fun light(on: Boolean) {
        zone.setTextColor(context.getColor(if (on) R.color.on_key_action else R.color.on_take_back))
        zone.background = GradientDrawable().apply {
            cornerRadius = 16 * density
            setColor(context.getColor(if (on) R.color.key_action else R.color.take_back))
            setStroke(dp(2), context.getColor(R.color.key_action), 6 * density, 4 * density)
        }
    }

    private fun area() = FloatFit.Area(
        clear.left + margin, clear.top + margin, width - clear.right - margin, height - clear.bottom - margin,
    )

    /** The board, without the clear band above it, in the window. */
    fun boardInWindow(out: Rect) {
        val at = IntArray(2).also { getLocationInWindow(it) }
        out.set(frame.left, frame.top + frame.headroom, frame.right, frame.bottom)
        out.offset(at[0], at[1])
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val now = Rect()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            now.set(i.left, i.top, i.right, i.bottom)
        } else {
            @Suppress("DEPRECATION")
            insets.run { now.set(systemWindowInsetLeft, systemWindowInsetTop, systemWindowInsetRight, systemWindowInsetBottom) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                insets.displayCutout?.let {
                    now.left = maxOf(now.left, it.safeInsetLeft)
                    now.top = maxOf(now.top, it.safeInsetTop)
                    now.right = maxOf(now.right, it.safeInsetRight)
                    now.bottom = maxOf(now.bottom, it.safeInsetBottom)
                }
            }
        }
        if (now != clear) {
            clear.set(now)
            // As in KeyboardView: a request made inside a traversal is lost.
            if (floating) post { requestLayout() }
        }
        return super.onApplyWindowInsets(insets)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val exact = MeasureSpec.EXACTLY
        if (!floating) {
            frame.measure(MeasureSpec.makeMeasureSpec(w, exact), heightMeasureSpec)
            setMeasuredDimension(w, frame.measuredHeight)
            return
        }
        val h = MeasureSpec.getSize(heightMeasureSpec).takeIf { MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED }
            ?: resources.displayMetrics.heightPixels
        val free = w - clear.left - clear.right - 2 * margin
        frame.keyboard.floatRoom = (h - clear.top - clear.bottom - 2 * margin - frame.floatExtra).toFloat()
        frame.measure(
            MeasureSpec.makeMeasureSpec(minOf(floatWidth(), free).coerceAtLeast(0), exact),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        zone.measure(MeasureSpec.makeMeasureSpec(free.coerceAtLeast(0), exact), MeasureSpec.makeMeasureSpec(zoneHeight, exact))
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        if (!floating) {
            frame.layout(0, 0, r - l, b - t)
            dockedHeight = frame.height - frame.headroom
            shaping.show()
            keepGestures(emptyList())
            return
        }
        val area = area()
        val left = FloatFit.left(spot, area, frame.measuredWidth)
        val top = FloatFit.top(spot, area, frame.measuredHeight - frame.headroom) - frame.headroom
        frame.layout(left, top, left + frame.measuredWidth, top + frame.measuredHeight)
        shaping.show()
        zone.layout(area.left, area.bottom - zoneHeight, area.right, area.bottom)
        held.set(left, top + frame.headroom, frame.right, frame.bottom)
        keepGestures(heldRects)
    }

    // Android keeps its Back gesture off a keyboard on the edge; a board it counts as no height at
    // all has to ask, or a swipe begun near the screen's side would go back.
    private val held = Rect()
    private val heldRects = listOf(held)

    private fun keepGestures(rects: List<Rect>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) systemGestureExclusionRects = rects
    }

    private fun follow(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> drag = Drag(e.rawX, e.rawY, frame.left, frame.top, place)
            MotionEvent.ACTION_MOVE -> drag?.let { move(it, e.rawX, e.rawY) }
            // The raw position is the first finger's: with it gone, the board stays where it is.
            MotionEvent.ACTION_POINTER_UP -> if (e.actionIndex == 0) drop(keep = true)
            MotionEvent.ACTION_UP -> {
                drag?.let { move(it, e.rawX, e.rawY) }
                drop(keep = true)
            }
            MotionEvent.ACTION_CANCEL -> drop(keep = false)
        }
        return true
    }

    private fun move(d: Drag, x: Float, y: Float) {
        if (!d.moving) {
            val slop = ViewConfiguration.get(context).scaledTouchSlop
            if (abs(x - d.fingerX) < slop && abs(y - d.fingerY) < slop) return
            d.moving = true
            listener.onMoving()
            light(false)
            zone.visibility = VISIBLE
        }
        val area = area()
        val high = frame.height - frame.headroom
        val wanted = FloatFit.spot(
            d.left + (x - d.fingerX).roundToInt(), d.top + frame.headroom + (y - d.fingerY).roundToInt(),
            area, frame.width, high,
        )
        val left = FloatFit.left(wanted, area, frame.width)
        val top = FloatFit.top(wanted, area, high)
        // Moved without a layout pass, which would measure the keys again on every step.
        frame.offsetLeftAndRight(left - frame.left)
        frame.offsetTopAndBottom(top - frame.headroom - frame.top)
        place = FloatFit.spot(left, top, area, frame.width, high)
        val at = IntArray(2).also { getLocationOnScreen(it) }
        val inside = y - at[1] > area.bottom - zoneHeight
        if (!inside) d.armed = true
        val over = inside && d.armed
        if (over != d.over) {
            d.over = over
            light(over)
            if (over && frame.haptics) KeyFeel.tap(this)
        }
    }

    private fun drop(keep: Boolean) {
        val d = drag ?: return
        drag = null
        if (!d.moving) return
        zone.visibility = GONE
        if (keep && d.over) {
            // Floated again, it goes back to where it was used, not to the bottom.
            place = d.from
            listener.onDock()
            return
        }
        // The touches the service leaves to the app are told anew after a layout.
        requestLayout()
        listener.onMoved(spot)
    }

    private fun dp(v: Int) = (v * density).roundToInt()

    private companion object {
        /** The least the board keeps from the screen's edges. */
        const val MARGIN_DP = 6
        const val ZONE_DP = 56

        /** Sideways the board stands lower: its handle must start above the zone. */
        const val ZONE_SIDEWAYS_DP = 40
    }
}

/** The row under a floating board's keys: back to the edge, the handle to move it by, another keyboard, hide. */
@SuppressLint("ViewConstructor")
class FloatStrip(context: Context, onDock: () -> Unit, onSwitch: () -> Unit, onHide: () -> Unit) : LinearLayout(context) {
    private val density = resources.displayMetrics.density

    private val dock = TextView(context).apply {
        setText(R.string.tool_dock)
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        setTextColor(context.getColor(R.color.on_take_back))
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        val icon = context.getDrawable(R.drawable.ic_dock)!!.mutate().apply {
            setTint(context.getColor(R.color.on_take_back))
            setBounds(0, 0, dp(18), dp(18))
        }
        setCompoundDrawablesRelative(icon, null, null, null)
        compoundDrawablePadding = dp(6)
        val pill = GradientDrawable().apply {
            cornerRadius = 14 * density
            setColor(context.getColor(R.color.take_back))
        }
        // The whole height takes the tap; the pill is drawn smaller.
        background = RippleDrawable(
            ColorStateList.valueOf(context.getColor(R.color.key_pressed)),
            InsetDrawable(pill, dp(6), dp(6), dp(2), dp(8)),
            null,
        )
        setPaddingRelative(dp(16), 0, dp(14), dp(2))
        setOnClickListener { onDock() }
    }

    /** Moves the board; drawn as a bar in the strip's middle. */
    val handle: View = object : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.bar_icon) }

        override fun onDraw(canvas: Canvas) {
            val x = this@FloatStrip.width / 2f - left
            val y = height / 2f - density
            canvas.drawRoundRect(x - 32 * density, y - 2 * density, x + 32 * density, y + 2 * density, 2 * density, 2 * density, paint)
        }
    }.apply { contentDescription = context.getString(R.string.float_move) }

    private val switch = button(R.drawable.ic_globe, R.string.float_switch, onSwitch)

    /** Whether the button for another keyboard shows: where Android's own is hidden for the board. */
    var switches = false
        set(value) {
            field = value
            switch.visibility = if (value) VISIBLE else GONE
        }

    init {
        orientation = HORIZONTAL
        switches = false
        gravity = Gravity.CENTER_VERTICAL
        addView(dock, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        addView(handle, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addView(switch, LayoutParams(dp(48), LayoutParams.MATCH_PARENT))
        addView(button(R.drawable.ic_hide, R.string.bar_hide, onHide), LayoutParams(dp(48), LayoutParams.MATCH_PARENT))
    }

    private fun button(icon: Int, name: Int, act: () -> Unit) = ImageButton(context).apply {
        setImageResource(icon)
        contentDescription = context.getString(name)
        val ripple = TypedValue()
        context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)
        setBackgroundResource(ripple.resourceId)
        setOnClickListener { act() }
    }

    private fun dp(v: Int) = (v * density).roundToInt()
}
