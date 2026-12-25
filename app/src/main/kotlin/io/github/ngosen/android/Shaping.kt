package io.github.ngosen.android

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.RectF
import android.os.Build
import android.view.MotionEvent
import android.view.animation.DecelerateInterpolator
import io.github.ngosen.keyboard.Pinch
import io.github.ngosen.keyboard.Pinch.Step

/**
 * Moves the board from one shape to the next: floating, docked, in halves. Two fingers carry it
 * as far as they go, and it runs the rest, or back, once they lift. The keys are laid out once
 * only, at the end; until then the ones on screen are drawn on the way to their new places.
 */
class Shaping(private val host: FloatHost, private val frame: InputFrame, private val listener: Listener) {
    interface Listener {
        /** The step two fingers going apart ([spread]) or together take from here; null for none. */
        fun pinchStep(spread: Boolean): Step?

        /** The board has arrived: lay it out as [step] leaves it. */
        fun onShape(step: Step)

        /** The board begins or stops moving. */
        fun onShaping(on: Boolean)
    }

    var pinches = false

    private val density = host.resources.displayMetrics.density

    // The two fingers, from the second's landing.
    private var pinch: Pinch? = null
    private var first = -1
    private var second = -1

    // They were taken for a pinch: the keys see no more of them.
    private var carrying = false

    // The keys kept the two back: once they let them type, it is no pinch any more.
    private var paired = false

    // The gesture began while the keys were not where they are drawn.
    private var ignored = false
    private var gestureMs = 0L

    private var step: Step? = null
    private var done = 0f
    private var middle: Float? = null
    private var run: ValueAnimator? = null

    // The board as last seen, measured from the window's bottom, while the new layout takes over.
    private var from: RectF? = null
    private var left = 0f

    /** True when [event] is no longer the keys'. */
    fun touch(event: MotionEvent, cancelKeys: () -> Unit): Boolean {
        val i = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pinch = null
                carrying = false
                ignored = run != null && step != null
                gestureMs = event.eventTime
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (!carrying && !ignored) {
                val pair = pinches && event.pointerCount == 2 && step == null && from == null &&
                    event.eventTime - gestureMs <= Pinch.TOGETHER_MS && frame.pinchable && !host.dragging
                pinch = if (!pair) null else {
                    first = event.getPointerId(1 - i)
                    second = event.getPointerId(i)
                    Pinch(event.getX(1 - i), event.getY(1 - i), event.getX(i), event.getY(i), density)
                }
            }
            MotionEvent.ACTION_MOVE -> if (moved(event) && !carrying) begin(cancelKeys)
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> {
                if (event.getPointerId(i) == first || event.getPointerId(i) == second) {
                    // The lift may be the first place far enough.
                    val palm = palm(event)
                    if (moved(event) && !carrying && !palm) begin(cancelKeys)
                    if (carrying) letGo(!palm && done >= Pinch.TAKEN)
                    pinch = null
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                if (carrying) letGo(false)
                pinch = null
            }
        }
        return carrying || ignored
    }

    /** Called right after the keys saw the second finger land. */
    fun landed() {
        paired = frame.keyboard.pairing
    }

    private fun palm(event: MotionEvent) =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && event.flags and MotionEvent.FLAG_CANCELED != 0

    private fun moved(event: MotionEvent): Boolean {
        val p = pinch ?: return false
        val a = event.findPointerIndex(first)
        val b = event.findPointerIndex(second)
        if (a < 0 || b < 0) return false
        p.first(event.getX(a), event.getY(a))
        p.second(event.getX(b), event.getY(b))
        if (!carrying) return true
        val s = step ?: return true
        val was = done
        done = p.progress(s)
        middle = p.middle
        // The hand feels where letting go changes what happens.
        if ((was >= Pinch.TAKEN) != (done >= Pinch.TAKEN) && frame.haptics) KeyFeel.tap(host, long = done > was)
        show()
        return true
    }

    private fun begin(cancelKeys: () -> Unit) {
        if (paired && !frame.keyboard.pairing) {
            pinch = null
            return
        }
        val spread = pinch?.spread() ?: return
        // A swipe or a hold may have begun since the fingers landed.
        val s = if (frame.pinchable) listener.pinchStep(spread) else null
        if (s == null) {
            pinch = null
            return
        }
        cancelKeys()
        carrying = true
        start(s)
        done = pinch?.progress(s) ?: 0f
        show()
    }

    private fun start(s: Step) {
        finish()
        step = s
        done = 0f
        middle = null
        frame.lifted = s == Step.FLOAT
        listener.onShaping(true)
    }

    private fun letGo(taken: Boolean) {
        val s = step ?: return
        // Off the edge it needs the whole screen, which only the new layout has.
        if (taken && s == Step.FLOAT) return arrive()
        animate(done, if (taken) 1f else 0f, { done = it; show() }) { if (taken) arrive() else stop() }
    }

    /** Plays the whole of [s] by itself, as a button asks. */
    fun play(s: Step) {
        start(s)
        letGo(true)
    }

    /** The keyboard hides or changes fields: whatever was under way is settled now. */
    fun finish() {
        val s = step
        val sure = run != null && towardEnd
        run?.cancel()
        if (s != null && sure) {
            step = null
            listener.onShape(s)
        }
        if (s != null || from != null) stop()
    }

    private var towardEnd = false

    private fun arrive() {
        val s = step ?: return
        val seen = seen()
        middle?.takeIf { s == Step.FLOAT }?.let { host.putMiddle(seen.centerX()) }
        step = null
        frame.lifted = false
        // Shown where it was until the new layout is there, then on to its own place.
        from = seen
        left = 1f
        listener.onShape(s)
        host.requestLayout()
        show()
        animate(1f, 0f, { left = it; show() }) { stop() }
    }

    private fun stop() {
        run = null
        step = null
        from = null
        frame.lifted = false
        show()
        listener.onShaping(false)
    }

    private fun animate(a: Float, b: Float, each: (Float) -> Unit, end: () -> Unit) {
        run?.cancel()
        towardEnd = b == 1f
        if (a == b || !ValueAnimator.areAnimatorsEnabled()) {
            each(b)
            end()
            return
        }
        run = ValueAnimator.ofFloat(a, b).apply {
            duration = RUN_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener { each(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (cancelled) return
                    run = null
                    end()
                }
            })
            start()
        }
    }

    /** The board's place in the layout now, without the clear band above it, from the window's bottom. */
    private fun placed() = RectF(
        frame.left.toFloat(), (frame.top + frame.headroom - host.height).toFloat(),
        frame.right.toFloat(), (frame.bottom - host.height).toFloat(),
    )

    private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun mix(a: RectF, b: RectF, t: Float) =
        RectF(mix(a.left, b.left, t), mix(a.top, b.top, t), mix(a.right, b.right, t), mix(a.bottom, b.bottom, t))

    /** The board as drawn now. */
    private fun seen(): RectF {
        val at = placed()
        from?.let { return mix(at, it, left) }
        return when (step) {
            Step.FLOAT, Step.DOCK -> mix(at, if (step == Step.FLOAT) host.floatPlace(middle) else host.dockPlace(), done)
            Step.SPLIT -> at.apply { top += sunk() }
            else -> at
        }
    }

    // In halves a tablet's keys are lower: the board sinks as they part.
    private fun sunk() = (frame.keyboard.height - frame.keyboard.heightInHalves()).coerceAtLeast(0) * done

    /** Puts the board, and its keys when they part or close, where they are to be seen. */
    fun show() {
        val s = step
        val at = placed()
        if (at.width() <= 0 || at.height() <= 0) return
        when (s) {
            Step.SPLIT -> frame.keyboard.showParting(done, sunk())
            Step.JOIN -> frame.keyboard.showParting(1 - done, 0f)
            else -> frame.keyboard.showParting(null, 0f)
        }
        if (from == null && s == Step.WIDEN) {
            // The keys' own span grows to the whole width, whatever is beside them going off the edge.
            val keys = frame.keyboard
            val l = mix(keys.keysLeft, 0f, done)
            val r = mix(keys.keysRight, at.width(), done)
            stretch((r - l) / (keys.keysRight - keys.keysLeft), 1f)
            frame.translationX = l - keys.keysLeft * frame.scaleX
            frame.translationY = 0f
        } else if (from == null && (s == null || s == Step.SPLIT || s == Step.JOIN)) {
            stretch(1f, 1f)
            frame.translationX = 0f
            frame.translationY = if (s == Step.SPLIT) sunk() else 0f
        } else {
            val to = seen()
            stretch(to.width() / at.width(), to.height() / at.height())
            frame.translationX = to.left - at.left
            // The clear band above the board shrinks with it.
            frame.translationY = to.bottom - at.bottom + frame.height * (1 - frame.scaleY)
        }
    }

    private fun stretch(x: Float, y: Float) {
        frame.pivotX = 0f
        frame.pivotY = 0f
        frame.scaleX = x
        frame.scaleY = y
    }

    private companion object {
        const val RUN_MS = 200L
    }
}
