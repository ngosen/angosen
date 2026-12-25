package io.github.ngosen.android

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import java.util.function.Consumer

/**
 * The translucent keyboard: a window the size of the keys, under the keyboard's own, that blurs
 * the app behind it. Blurring the input method window itself would smear the clear headroom
 * above the keys as well. Only public APIs: when the phone turns cross-window blur off (battery
 * saver, a weak GPU) or has none, [active] goes false and the keyboard draws its solid colours.
 */
class Glass(private val window: Window, private val onChange: (Boolean) -> Unit) {
    /** The user's setting. */
    var wanted = false
        set(value) {
            if (field == value) return
            field = value
            update()
        }

    private var blurOn = false
    private var failed = false
    private var frame: InputFrame? = null
    private var pane: Dialog? = null
    private var shownWidth = -1
    private var shownHeight = -1
    private val listener: Consumer<Boolean>? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Consumer { on -> blurOn = on; update() } else null

    var active = false
        private set

    /** The keyboard's window is up; hidden, the pane gives back its surface. */
    var shown = false
        set(value) {
            if (field == value) return
            field = value
            if (value) place() else dismiss()
        }

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            window.context.getSystemService(WindowManager::class.java)?.let { wm ->
                blurOn = wm.isCrossWindowBlurEnabled
                wm.addCrossWindowBlurEnabledListener(window.context.mainExecutor, listener!!)
            }
        }
    }

    fun attach(frame: InputFrame) {
        this.frame = frame
        frame.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> if (v === this.frame) place() }
        update()
    }

    fun close() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            window.context.getSystemService(WindowManager::class.java)
                ?.removeCrossWindowBlurEnabledListener(listener!!)
        }
        dismiss()
        frame = null
    }

    private fun update() {
        val now = wanted && blurOn && !failed
        val turned = now != active
        active = now
        if (now) place()
        // Placing may have failed and turned it off again.
        if (!turned || active != now) return
        val f = frame
        // Clear keys without the blur behind them would show the app's text sharp among them: it
        // is there before they turn clear, and until they are solid.
        if (now) {
            val behind = pane?.window?.decorView
            if (f == null || behind == null) onChange(true)
            else afterFrame(behind, f) { if (active && frame === f) onChange(true) }
        } else {
            onChange(false)
            if (f == null || !shown) dismiss() else afterFrame(f, f) { if (!active) dismiss() }
        }
    }

    /** Runs [then] once [view] has been drawn again, or soon if it is not. */
    private fun afterFrame(view: View, on: View, then: () -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return then()
        var done = false
        val once = Runnable {
            if (!done) {
                done = true
                then()
            }
        }
        view.viewTreeObserver.registerFrameCommitCallback { on.post(once) }
        on.postDelayed(once, FRAME_LATEST_MS)
    }

    private fun place() {
        if (!active || !shown || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val f = frame ?: return
        val token = window.decorView.windowToken ?: return
        // From the top of the keys to the bottom of the window: where the system draws the
        // navigation bar outside the frame (Android 12 to 14), the pane still starts at the keys.
        val at = IntArray(2).also { f.getLocationInWindow(it) }
        val width = f.width
        val height = window.decorView.height - at[1] - f.headroom
        if (width <= 0 || height <= 0) return
        val d = pane ?: newPane().also { pane = it }
        if (d.isShowing && width == shownWidth && height == shownHeight) return
        val w = d.window ?: return
        w.attributes = w.attributes.also {
            // Media windows sit under their parent: the keys draw over the blur.
            it.type = WindowManager.LayoutParams.TYPE_APPLICATION_MEDIA
            it.token = token
            it.gravity = Gravity.BOTTOM or Gravity.START
            it.width = width
            it.height = height
            it.x = 0
            it.y = 0
        }
        w.setBackgroundBlurRadius(RADIUS_PX)
        shownWidth = width
        shownHeight = height
        if (!d.isShowing) {
            runCatching { d.show() }.onFailure {
                Log.w(TAG, "blur pane refused: ${it.javaClass.simpleName}")
                failed = true
                pane = null
                update()
            }
        }
    }

    private fun newPane() = Dialog(window.context).apply {
        window!!.apply {
            requestFeature(Window.FEATURE_NO_TITLE)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            )
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setWindowAnimations(0)
            setContentView(View(context))
        }
    }

    private fun dismiss() {
        pane?.let { runCatching { it.dismiss() } }
        pane = null
        shownWidth = -1
        shownHeight = -1
    }

    private companion object {
        const val TAG = "NgoSenGlass"
        const val RADIUS_PX = 80
        const val FRAME_LATEST_MS = 300L
    }
}
