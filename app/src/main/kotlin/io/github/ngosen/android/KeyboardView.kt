package io.github.ngosen.android

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import android.util.Size
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import io.github.ngosen.keyboard.AltGrid
import io.github.ngosen.keyboard.Alternates
import io.github.ngosen.keyboard.FloatFit
import io.github.ngosen.keyboard.Geometry
import io.github.ngosen.keyboard.KeyChooser
import io.github.ngosen.keyboard.KeyHeight
import io.github.ngosen.keyboard.KeyHint
import io.github.ngosen.keyboard.KeyKind
import io.github.ngosen.keyboard.KeyLabels
import io.github.ngosen.keyboard.KeyboardFit
import io.github.ngosen.keyboard.LabelSize
import io.github.ngosen.keyboard.Layout
import io.github.ngosen.keyboard.Layouts
import io.github.ngosen.keyboard.MarkBubble
import io.github.ngosen.keyboard.MarkChange
import io.github.ngosen.keyboard.Method
import io.github.ngosen.keyboard.PlacedKey
import io.github.ngosen.keyboard.Presses
import io.github.ngosen.keyboard.Shift
import io.github.ngosen.keyboard.SidewaysWidth
import io.github.ngosen.keyboard.Swipe
import io.github.ngosen.keyboard.Timers
import io.github.ngosen.keyboard.Toolbar
import io.github.ngosen.keyboard.Touch
import io.github.ngosen.keyboard.TouchLearner

/**
 * The whole keyboard as one view drawn on a Canvas, so several fingers can be down at once.
 * Which key a finger pressed and when it acts is [Presses]'s job; this view draws the keys and
 * passes it the touches.
 */
@SuppressLint("ViewConstructor")
class KeyboardView(context: Context, private val listener: Listener) : View(context) {

    interface Listener {
        /** Text from a key, with the other letters its touch was [near]. */
        fun onText(text: String, near: Touch = Touch.NONE)
        fun onBackspace()

        /** A held Backspace went on to words: the word before the caret goes. */
        fun onDeleteWord(): Boolean = false
        fun onEnter()

        /** The space bar was held still: the keys are a trackpad while [on]. */
        fun onTrackpad(on: Boolean) = Unit

        /** The trackpad moved the caret [columns] characters and [lines] lines; [select] extends a selection. */
        fun onMoveCaret(columns: Int, lines: Int, select: Boolean) = Unit

        /** A swipe along the space bar: switch between Vietnamese and English. */
        fun onSwitchLanguage()

        /** A long press chose [alt] in place of the character the key just typed. */
        fun onSwap(alt: String)

        /**
         * Enter was held: true when that opened the emoji panel, as in Laban and SwiftKey, so no
         * new line follows; false lets Enter act on its lift as usual.
         */
        fun onEnterHeld(): Boolean = false

        /** The Tab key, which only a tablet has. */
        fun onTab() = Unit

        /** The Ctrl key, which only BiAn has. */
        fun onCtrl() = Unit

        /** A character began to wait for its finger (the lift mode): note where it would go. */
        fun onWaitStarted() = Unit

        /** Whether the word the last key ended was fixed as a slip. */
        fun slipFixed(): Boolean = false

        /** Whether the waiting character may still be written where it was typed. */
        fun waitingStillThere(): Boolean = true

        /** A finger was drawn over the letters and lifted, with [swipes] on. */
        fun onSwiped(swipe: Swipe) = Unit
    }

    val shift: Shift get() = presses.shift

    /** Label for the Enter key (Gửi, Tìm…), or null for the return arrow. */
    var enterLabel: String? = null
        set(value) {
            field = value
            invalidate()
        }

    /** How the keys type now, and what the tool button switches to. */
    var method = Method.TELEX
    var otherMethod = Method.VNI

    /** In BiAn, what each key means now, drawn on the keys; null where they show their letters. */
    var labels: KeyLabels? = null
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** Whether the word is typed as its keys: Ctrl is lit. */
    var asTyped = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** Whether a held letter offers its marked forms. */
    var holdMarks: Boolean
        get() = presses.holdMarks
        set(value) {
            presses.holdMarks = value
        }

    /** The letters page: plain QWERTY, or with a digit row for VNI. */
    var letters: Layout = Layouts.LETTERS
        set(value) {
            if (field === value) return
            val onLetters = layout === field
            field = value
            presses.letters = value
            if (onLetters) setLayout(value)
        }

    /** The letters' size, in percent of the standard size: the settings' slider. */
    var labelPercent = LabelSize.DEFAULT_PERCENT
        set(value) {
            if (field == value) return
            field = value
            fitLabel(height)
            invalidate()
        }

    /** The font of the letters, here and in what the keys pop up. */
    internal var lettering = Lettering.PHONE
        set(value) {
            if (field === value) return
            field = value
            value.dress(textPaint)
            value.dress(hintPaint)
            fitLabel(height)
            invalidate()
        }

    /** Whether the V key wears the icon's lotus shoots. */
    var lotusV = true
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** Typing English: the space bar says so instead of the keyboard's name. */
    var english = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** Key-press vibration; the system's own touch-feedback setting still applies. */
    var haptics = true

    /** What the keys sound like; null where they never sound. */
    internal var sounds: KeySounds? = null

    /** Picks the letter an edge touch meant; without it, the key under the finger. */
    var chooser: KeyChooser?
        get() = presses.chooser
        set(value) {
            presses.chooser = value
        }

    /** Learns where this user touches each key from words typed without a correction. */
    var learner: TouchLearner?
        get() = presses.learner
        set(value) {
            presses.learner = value
        }

    /** Scores letters in reach of a touch by the word being typed, for [chooser]. */
    var rankKeys: ((List<String>) -> DoubleArray?)?
        get() = presses.rankKeys
        set(value) {
            presses.rankKeys = value
        }

    /** Called when [learner] learned from a finished word, so the owner can save. */
    var onLearned: () -> Unit = {}

    private var layout: Layout = Layouts.LETTERS

    // The presses find keys on the page as last laid out.
    private var geometry: Geometry?
        get() = presses.geometry
        set(value) {
            val old = presses.geometry
            // The bubble follows its key as the presses do, so the lift that frees the key clears it.
            if (value != null && old != null) previewKey = previewKey?.let { value.follow(it, old) }
            presses.geometry = value
        }

    /** The keys as now laid out, or null before the first layout. */
    val keysNow: Geometry? get() = geometry

    private val density = resources.displayMetrics.density

    private val trail = SwipeTrail(context.getColor(R.color.key_action), density) { invalidate() }

    private val timers = object : Timers {
        override fun now() = SystemClock.uptimeMillis()

        override fun post(action: Runnable, delayMs: Long) {
            postDelayed(action, delayMs)
        }

        override fun cancel(action: Runnable) {
            removeCallbacks(action)
        }
    }

    private val presses: Presses = Presses(Shift(), timers, object : Presses.Output {
        override fun text(text: String, near: Touch) = listener.onText(text, near)

        override fun swap(alt: String) = listener.onSwap(alt)

        override fun backspace() = listener.onBackspace()

        override fun deleteWord() = listener.onDeleteWord()

        override fun enter() = listener.onEnter()

        override fun enterHeld() = listener.onEnterHeld()

        override fun tab() = listener.onTab()

        override fun ctrl() = listener.onCtrl()

        override fun emoji() {
            // Opens what holding Enter opens.
            listener.onEnterHeld()
        }

        override fun trackpad(on: Boolean) {
            // The keys fade out as on an iPhone, so the whole board reads as one pad.
            clearPreview()
            trackFade.cancel()
            trackFade.setFloatValues(trackShown, if (on) 0f else 1f)
            trackFade.start()
            listener.onTrackpad(on)
        }

        override fun moveCaret(columns: Int, lines: Int, select: Boolean) = listener.onMoveCaret(columns, lines, select)

        override fun switchLanguage() = listener.onSwitchLanguage()

        override fun page(kind: KeyKind) = setLayout(
            when (kind) {
                KeyKind.SYMBOLS -> Layouts.SYMBOLS
                KeyKind.MORE_SYMBOLS -> Layouts.MORE_SYMBOLS
                KeyKind.PHONE_SYMBOLS -> Layouts.PHONE_SYMBOLS
                KeyKind.PHONE -> Layouts.PHONE
                else -> letters
            },
        )

        override fun feel(long: Boolean) {
            if (haptics) KeyFeel.tap(this@KeyboardView, long)
        }

        override fun struck(k: PlacedKey) {
            sounds?.down(k.key, geometry?.layout ?: layout)
        }

        // A pad's keys, and a tablet's sideways, are wide enough to see past the finger, and a bubble
        // that wide covers the field.
        override fun pressed(k: PlacedKey, label: String) {
            // A waiting character may have slid here: the key drawn pressed changes with it.
            invalidate()
            val largeKeys = Layouts.isPad(layout) || !floating && tabletSideways()
            if (previewEnabled && !largeKeys) showPreview(k, label)
        }

        override fun lifted(k: PlacedKey, held: Boolean) {
            if (previewKey !== k || held) return
            // The character lands as the finger lifts: the bubble starts shrinking at once, and
            // quicker. Still whole over a letter already written read as lag; gone in that frame,
            // as abrupt; a 50 ms shrink still slow. Fading as it shrinks, 20 ms.
            if (presses.onLift) {
                previewFade.duration = LIFT_FADE_MS
                fadePreview.run()
            } else {
                previewFade.duration = PREVIEW_FADE_MS
                postDelayed(fadePreview, PREVIEW_LINGER_MS)
            }
        }

        override fun letterBefore() = this@KeyboardView.letterBefore()

        override fun alternatesOpened() {
            altFromX = presses.altX
            altFromY = presses.altY
            clearPreview()
            onPreviewChanged()
        }

        override fun alternatesChanged() = onPreviewChanged()

        override fun learned() = onLearned()

        override fun waitStarted() = listener.onWaitStarted()

        override fun slipFixed() = listener.slipFixed()

        override fun stillThere() = listener.waitingStillThere()

        override fun swipeChanged() {
            val s = presses.swipe
            if (s == null) trail.clear() else trail.follow(s.points)
        }

        override fun swiped(swipe: Swipe) {
            trail.end()
            listener.onSwiped(swipe)
        }
    }, SWIPE_MIN_DP * density, density).apply { letters = Layouts.LETTERS }
    // Wider vertical than horizontal gaps keep the rows visibly apart, as on iOS.
    private val gapX get() = (if (onTablet()) TABLET_GAP_DP else GAP_DP) * density
    private var gapY = KeyHeight.DEFAULT.gapDp / 2f * density
    private val radius = 7 * density
    private val shadowDrop = 1 * density
    private val rowHeight get() = keyHeight.rowDp(onTablet()) * density

    /** Row height from the settings; labels keep their size, only the keys grow. */
    var keyHeight: KeyHeight = KeyHeight.DEFAULT
        set(value) {
            if (field == value) return
            field = value
            gapY = value.gapDp / 2f * density
            // The faces change even when the rows cannot (landscape at the row floor): refit.
            fittedArea = -1f
            requestLayout()
        }

    /** The user's lift: a blank band under the keys, in dp. Touches on it do nothing. */
    var raiseDp: Int = 0
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    /** How wide the keys spread sideways; upright they take the whole width anyway. */
    var sidewaysWidth: SidewaysWidth = SidewaysWidth.DEFAULT
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    /** The side the user keeps the keys to for one hand; [handFor] says whether it applies. */
    var hand: KeyboardFit.Hand = KeyboardFit.Hand.BOTH
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    /** Whether the user keeps the keys in two halves where there is room; [splitFor] says whether they are. */
    var split = false
        set(value) {
            if (field == value) return
            field = value
            fittedArea = -1f
            requestLayout()
        }

    /** Whether the keys may stand in two halves in a keyboard [w] px wide. */
    fun splitFits(w: Int): Boolean =
        !floating && KeyboardFit.splitFits(w / density)

    /** Whether the keys are a tablet's now: tall ones across the whole width, not in halves. */
    private fun onTablet(): Boolean = !floating && !split && tabletSideways()

    fun splitFor(w: Int): Boolean = split && splitFits(w)

    /** Whether [page] stands in halves in a keyboard [w] px wide: a pad's few keys are as easy to reach whole. */
    /** Whether the page shown stands in two halves in a keyboard [w] px wide. */
    fun halvesIn(w: Int) = inHalves(layout, w)

    private fun inHalves(page: Layout, w: Int) = splitFor(w) && !Layouts.isPad(page)

    /** Whether the keys are a small floating board's: rows of one height, clear of every edge. */
    var floating = false
        set(value) {
            if (field == value) return
            field = value
            standOnEdge()
            fittedArea = -1f
            requestLayout()
        }

    /** The most height, in px, a floating board's rows may take. */
    var floatRoom = 0f
        set(value) {
            if (field == value) return
            field = value
            if (floating) requestLayout()
        }

    // The width floating rows take their height from; known only while measuring.
    private var floatWidth = 0

    /** The side the keys keep to in a keyboard [w] px wide: [hand] only upright on a phone. */
    fun handFor(w: Int): KeyboardFit.Hand =
        if (floating) KeyboardFit.Hand.BOTH else KeyboardFit.hand(hand, landscape(), w / density)

    /** Whether the keys may keep to one side in a keyboard [w] px wide. */
    fun oneHandFits(w: Int): Boolean = !floating && KeyboardFit.oneHandFits(landscape(), w / density)

    /** [handFor] the width laid out, or the screen's before the first layout. */
    fun handNow(): KeyboardFit.Hand = handFor(if (width > 0) width else resources.displayMetrics.widthPixels)

    // What onMeasure could fit of raiseDp, in px.
    private var raise = 0f

    // What onMeasure could fit of the highest raise, in px: the room for adjusting it.
    private var maxRaise = 0f

    // Part of the system's button strip above the navigation inset; the raise never goes lower.
    private var raiseFloor = 0f

    /**
     * Show the enlarged letter of a pressed key; off in password fields. Without it a character
     * waiting for its lift does not follow the finger: nothing shows what it would write.
     */
    var previewEnabled = true
        set(value) {
            field = value
            presses.follow = value
            // A field restarted as a password must not keep showing the last letter.
            if (!value) clearPreview()
        }

    /** Called when the previewed key changes; the parent draws the bubble over the top bar. */
    var onPreviewChanged: () -> Unit = {}

    private var previewKey: PlacedKey? = null
        set(value) {
            if (field === value) return
            field = value
            onPreviewChanged()
        }

    // Kept from the press: shift releases right after a capital, the bubble must not follow.
    private var previewLabel = ""

    /** What the bubble shows over a word: the key, or what it would make. */
    var markBubble = MarkBubble.DROP

    /** What a held key would change in the word being typed, or null; asked on each press. */
    var previewOf: (String) -> MarkChange? = { null }

    /** With [MarkBubble.DROP], the letters the new mark falls onto while [previewDrop] runs. */
    var previewFrom: String? = null
        private set

    /** 0 as the mark starts to fall, 1 once it has landed. */
    var previewDrop = 1f
        private set

    // How much of the keys shows: 1 normally, 0 while they are a trackpad.
    private var trackShown = 1f
    private val trackFade = ValueAnimator.ofFloat(1f, 0f).apply {
        duration = TRACK_FADE_MS
        addUpdateListener {
            trackShown = it.animatedValue as Float
            invalidate()
        }
    }

    private val markDrop = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = MARK_DROP_MS
        interpolator = DecelerateInterpolator()
        addUpdateListener {
            previewDrop = it.animatedValue as Float
            onPreviewChanged()
        }
    }

    /** 1 while the key is held; after the lift the bubble lingers, then this runs down to 0. */
    var previewRemaining = 1f
        private set

    // Chuẩn, as Laban: the bubble stays 50 ms after the lift, then shrinks over 50 ms. Vanishing on
    // the lift read as too quick there, as the letter was written long before; 100 + 100 ms as slow.
    // The next press replaces it at once.
    private val previewFade = ValueAnimator.ofFloat(1f, 0f).apply {
        duration = PREVIEW_FADE_MS
        addUpdateListener {
            previewRemaining = it.animatedValue as Float
            if (it.animatedFraction >= 1f) {
                markDrop.cancel()
                previewKey = null
            } else {
                onPreviewChanged()
            }
        }
    }
    private val fadePreview = Runnable { previewFade.start() }

    private fun showPreview(k: PlacedKey, label: String) {
        removeCallbacks(fadePreview)
        previewFade.cancel()
        markDrop.cancel()
        previewRemaining = 1f
        val change = if (markBubble == MarkBubble.KEY) null else previewOf(label)
        previewLabel = change?.to ?: label
        // Only a mark added to the same letters falls; a change of letters (Telex taking a mark
        // back, "á" to "as") just shows.
        previewFrom = change?.from?.takeIf { markBubble == MarkBubble.DROP && it.length == change.to.length }
        previewDrop = 1f
        previewKey = k
        if (previewFrom != null) {
            previewDrop = 0f
            markDrop.start()
        }
        onPreviewChanged()
    }

    private fun clearPreview() {
        removeCallbacks(fadePreview)
        previewFade.cancel()
        markDrop.cancel()
        previewKey = null
    }

    /** Whether the previewed key has a row of keys above it (it is not in the top row). */
    val previewOverKeys: Boolean get() = (previewKey?.top ?: 0f) > 0f

    /** Text of the key to preview and its face in this view's coordinates, or null. */
    fun preview(face: RectF): String? {
        val k = previewKey ?: return null
        face.set(k.left + gapX, k.top + gapY, k.right - gapX, k.bottom - gapY)
        return previewLabel
    }

    /** The letter before the caret, asked when a held key opens its alternates. */
    var letterBefore: () -> Char? = { null }

    // Where the finger was when the alternates opened: its way from there chooses among them.
    private var altFromX: Float? = null
    private var altFromY: Float? = null

    /** The alternates open over a held key, where they stand, and which is selected. */
    class OpenAlternates(val letters: List<String>, val selected: Int, val grid: AltGrid)

    /** The open alternates and, in [box], where they are in this view's coordinates. */
    fun alternates(box: RectF): OpenAlternates? {
        val k = presses.altKey ?: return null
        if (!presses.altsShown) return null
        val grid = altGrid(k)
        val bottom = k.top + gapY - 4 * density
        box.set(grid.left, bottom - grid.boxHeight, grid.left + grid.boxWidth, bottom)
        return OpenAlternates(presses.alts, presses.altSelected, grid)
    }

    private fun followAlternates(event: MotionEvent) {
        val i = event.findPointerIndex(presses.altPointer)
        val k = presses.altKey ?: return
        if (!presses.altsShown || i < 0) return
        val x = event.getX(i)
        val y = event.getY(i)
        val fromX = altFromX ?: x.also { altFromX = it }
        val fromY = altFromY ?: y.also { altFromY = it }
        presses.select(altGrid(k).indexAt(x - fromX, y - fromY, fromX))
    }

    private fun altGrid(k: PlacedKey) = AltGrid(k.centerX, presses.alts.size, width.toFloat(), density, oneRow = presses.onCtrl)

    /** The lift actually drawn after the height cap, in px. */
    val raisePx: Float get() = raise

    /** A row's height as last laid out, gaps included. */
    var rowPx = KeyHeight.DEFAULT.rowDp * density
        private set

    /**
     * This keyboard stands in for the input method's on a settings page: it keeps its keys as
     * high above the bottom as the input method's last were, whose window alone has the gesture
     * buttons' strip, and leaves side cutouts to its page.
     */
    var standIn = false

    /**
     * The screen this keyboard is measured for when it shows how the keys look with the phone
     * turned the other way, in px; null for the screen as it is held.
     */
    var turned: Size? = null
        set(value) {
            if (field == value) return
            field = value
            fittedArea = -1f
            requestLayout()
        }

    /**
     * Stands [turned] keys as high above the bottom as the input method's: over a navigation bar
     * [nav] px tall and Android's own strip, whose height either way of holding tells.
     */
    fun standTurned(nav: Int) {
        edgeBottom = nav
        edgeFloor = maxOf(imeFloor(0, nav), imeFloor(1, nav))
        standOnEdge()
        requestLayout()
    }

    private fun screenHeight() = (turned?.height ?: resources.displayMetrics.heightPixels).toFloat()

    private fun tabletSideways() = if (turned != null) landscape() && resources.isTablet() else resources.tabletSideways()

    /** Height of views stacked above the keys (the top bar), counted against the height cap. */
    var reservedAbove = 0f
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.key) }
    // A key that leads to no word in BiAn still types: it stands back rather than looking off.
    private val restPaint = Paint(keyPaint).apply { alpha = alpha * REST_FACE_PERCENT / 100 }
    private val tonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val modPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.key_mod) }
    private val pressedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.key_pressed) }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.key_shadow) }
    private val actionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.key_action) }
    private val actionPressedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.key_action_pressed) }
    private val shiftOnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.key_shift_on) }
    private val keyText = context.getColor(R.color.key_text)
    private val onAction = context.getColor(R.color.on_key_action)
    private val onShiftOn = context.getColor(R.color.on_key_shift_on)

    // The name on the space bar is the one brand mark that is always there. The icon's lotus
    // shoots were tried beside it, but at label size they read as a letter V.
    private val nameColor = context.getColor(R.color.key_mark)

    // The app icon's two lotus shoots form a V, so the V key wears them in place of the letter with [lotusV].
    private val mark = requireNotNull(context.getDrawable(R.drawable.ic_mark))
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.key_hint)
        textAlign = Paint.Align.RIGHT
    }
    private val glyph = Rect()
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.key_text)
        textAlign = Paint.Align.CENTER
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.key_text)
        strokeWidth = 1.8f * density
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val swipePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.key_hint)
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val background = context.getColor(R.color.keyboard_bg)
    private val glaze = KeyGlaze.of(context)
    private val ink = RectF()

    /** The frame's tint shows through and the keys let some of the blur in. */
    var glass = false
        set(value) {
            if (field == value) return
            field = value
            keyPaint.color = context.getColor(if (value) R.color.key_glass else R.color.key)
            modPaint.color = context.getColor(if (value) R.color.key_mod_glass else R.color.key_mod)
            invalidate()
        }
    private val rect = RectF()
    private val path = Path()

    fun showLetters() = setLayout(letters)

    /** "Kiểu iPhone": a character key writes when its finger lifts. Off, keys write as they land. */
    var onLift by presses::onLift

    /** Whether a finger drawn over the letters makes a word; only with [onLift]. */
    var swipes by presses::swipes

    /** Whether two fingers may be about to pinch the keyboard into another shape: see [FloatHost]. */
    var pinches by presses::pinches

    /** Whether two fingers are held back, as they may pinch. */
    val pairing get() = presses.pairing

    /** Whether the fingers down now do nothing a pinch would break into. */
    val pinchable get() = !presses.tracking && !presses.altsShown && presses.swipe == null && !Layouts.isPad(layout)

    // The keys on their way apart or together, drawn in place of [geometry]'s; no touch counts then.
    private var parting: List<PlacedKey>? = null

    /**
     * Draws the keys [t] of the way from whole to in halves, 0 to 1, in rows that together are
     * [lower] px less tall; null puts them back in their places.
     */
    fun showParting(t: Float?, lower: Float) {
        val area = keyAreaHeight(height) - lower
        parting = if (t == null || Layouts.isPad(layout) || width <= 0 || area <= 0) {
            null
        } else {
            // A tablet's extra keys are not among the halves'.
            fun of(sides: KeyboardFit.Sides, half: (Float) -> Float) =
                (width - sides.left - sides.right).let { Geometry(layout, it, area, sides.left, half(it)) }
            of(wholeSides(width, !floating && tabletSideways()), { 0f })
                .parting(of(halfSides()) { KeyboardFit.splitHalf(it, density) }, t)
        }
        invalidate()
    }

    /** The keys' own span: narrower than the view when they keep to one side. */
    val keysLeft get() = keySides.left
    val keysRight get() = width - keySides.right

    /** The view's height were the keys in halves: a tablet's tall rows are only for whole ones. */
    fun heightInHalves(): Int {
        val rows = layout.rows.size
        val fit = KeyboardFit.fit(
            keyHeight.rowDp(false) * density, rows, reservedAbove + paddingBottom, raiseDp * density,
            screenHeight(), landscape(), MIN_ROW_DP * density, raiseFloor,
        )
        return (fit.rowHeight * rows + fit.raise).toInt() + paddingBottom
    }

    /** Whether a character waits for its finger to lift; never in Chuẩn. */
    val waiting get() = presses.waiting

    /** Whether the character waiting ends a word, so it follows a word it did not belong to. */
    val waitingEndsWord get() = presses.waitingEndsWord

    /**
     * Writes ([commit]) or drops the character waiting for its finger, before an action that
     * would otherwise act ahead of it or on text it no longer belongs to.
     */
    /** Another field took the keyboard: a trackpad held, or about to be, ends. */
    fun fieldChanged(same: Boolean) = presses.fieldChanged(same)

    fun resolvePending(commit: Boolean) {
        if (!presses.waiting) return
        presses.resolve(commit)
        invalidate()
    }

    /** Shift changed from outside (a caret report): the waiting character's bubble follows. */
    fun shiftChanged() = presses.shiftChanged()

    var holdMs: Int
        get() = presses.holdMs.toInt()
        set(value) {
            presses.holdMs = value.toLong()
        }

    /** Whether held letters give digits and symbols, shown in the keys' corners. */
    var holdSymbols: Boolean
        get() = presses.holdSymbols
        set(value) {
            if (presses.holdSymbols == value) return
            presses.holdSymbols = value
            invalidate()
        }

    /** The habits were forgotten: the character waiting teaches none. */
    fun unlearn() = presses.unlearn()

    /** Ends every touch as the system's cancel would: nothing held types or acts when it lifts. */
    fun cancelTouches() {
        val now = SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        onTouchEvent(cancel)
        cancel.recycle()
    }

    /** The page shown, so whoever changed it can put it back. */
    var page: Layout
        get() = layout
        set(value) = setLayout(value)


    private fun setLayout(l: Layout) {
        if (layout === l) return
        learner?.reset()
        // A page with another row count (VNI's digit row) changes the keyboard's height.
        // So does one in halves its blank sides, against one that is whole.
        if (l.rows.size != layout.rows.size || inHalves(l, width) != inHalves(layout, width)) requestLayout()
        layout = l
        geometry = if (width > 0) keysIn(l, width, height) else null
        // Another row count at the same height (the window could not grow) changes the faces.
        fitLabel(height)
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val rows = layout.rows.size
        val screen = screenHeight()
        val landscape = landscape()
        floatWidth = w
        val fit = fit()
        raise = fit.raise
        rowPx = fit.rowHeight
        // Rows squeezed to fit (landscape) shrink their gap too, or the keys go thin.
        val gap = keyHeight.gapPx(rowPx, density) / 2
        if (gap != gapY) {
            gapY = gap
            fittedArea = -1f
        }
        val sides = sidesFor(w)
        if (sides != keySides) {
            keySides = sides
            fittedArea = -1f
        }
        maxRaise = if (floating) 0f else KeyboardFit.fit(
            rowHeight, rows, reservedAbove + paddingBottom, KeyboardFit.MAX_RAISE_DP * density, screen,
            landscape, MIN_ROW_DP * density, raiseFloor,
        ).raise
        val h = (fit.rowHeight * rows + raise).toInt() + paddingBottom
        setMeasuredDimension(w, h)
    }

    private fun landscape() = turned?.let { it.width > it.height }
        ?: (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)

    private fun fit() = if (floating) {
        KeyboardFit.Fit(FloatFit.rowHeight(floatWidth.toFloat(), layout.rows.size, floatRoom, FLOAT_MIN_ROW_DP * density), 0f)
    } else {
        KeyboardFit.fit(
            rowHeight, layout.rows.size, reservedAbove + paddingBottom, raiseDp * density,
            screenHeight(), landscape(), MIN_ROW_DP * density, raiseFloor,
        )
    }

    /** The row height measuring will find for the page shown now. */
    fun rowFor(): Float = fit().rowHeight

    /** The raise measuring will find for the page shown now. */
    fun raiseFor(): Float = fit().raise

    /** The height of the rows measuring will find for the page shown now. */
    fun rowsHeightFor(): Float = fit().rowHeight * layout.rows.size

    // The input method's floor, kept across processes: the settings can open before the keyboard
    // has shown in theirs, and without it the stand-in's rows would come out taller.
    private fun floors() = context.getSharedPreferences(FLOORS, Context.MODE_PRIVATE)

    private fun imeFloor(sideways: Int, nav: Int): Float = measured(floorKey(sideways, nav), 0f)

    private fun keepImeFloor(sideways: Int, nav: Int, floor: Float) = keepMeasured(floorKey(sideways, nav), floor)

    // Whether Android's own hide button shows is told only to the input method's window too.
    private fun imeHides(sideways: Int, nav: Int): Boolean = measured(HIDES + floorKey(sideways, nav), 1f) != 0f

    private fun keepImeHides(sideways: Int, nav: Int, hides: Boolean) =
        keepMeasured(HIDES + floorKey(sideways, nav), if (hides) 1f else 0f)

    private fun measured(key: String, unknown: Float): Float =
        imeFloors[key] ?: floors().getFloat(key, unknown).also { imeFloors[key] = it }

    private fun keepMeasured(key: String, floor: Float) {
        if (imeFloors[key] == floor) return
        imeFloors[key] = floor
        floors().edit().putFloat(key, floor).apply()
    }

    // In px, so only for the display size it was measured at, and the navigation bar's height
    // below it, which tells gestures from buttons.
    private fun floorKey(sideways: Int, nav: Int) =
        "${FLOOR_KEYS[sideways]}_${resources.displayMetrics.densityDpi}_$nav"

    /**
     * The blank left and right of the keys in a keyboard [w] px wide, as measuring will find it:
     * the frame lines the bar and the panels up with it before the keys are measured, and while
     * a panel hides them.
     */
    fun sidesFor(w: Int): KeyboardFit.Sides =
        when {
            floating -> KeyboardFit.Sides(0f, 0f)
            // Against the edges, where the thumbs are, and as far from both: a camera on one side
            // would leave the halves lopsided.
            inHalves(layout, w) -> halfSides()
            else -> wholeSides(w, onTablet())
        }

    private fun halfSides() = maxOf(cutLeft, cutRight, SPLIT_EDGE_DP * density).let { KeyboardFit.Sides(it, it) }

    private fun wholeSides(w: Int, tablet: Boolean) = KeyboardFit.sides(
        w.toFloat(), fit().rowHeight, landscape(), cutLeft, cutRight, handFor(w),
        sidewaysWidth.stretch, KeyboardFit.SIDE_TOOLS_DP * density,
        sidewaysWidth.tabletShare.takeIf { tablet },
    )

    // How deep a camera cutout reaches into the window on each side, which keys must stay out of.
    /** The camera hole on each side, in window coordinates; null where there is none or unknown. */
    var holeLeft: Rect? = null
        private set
    var holeRight: Rect? = null
        private set

    /** Whether Android draws a button of its own to hide the keyboard: see [Toolbar.systemHides]. */
    var systemHides = false
        private set

    /** A curved screen edge's depth on each side (waterfall), which no button sits on. */
    var edgeLeft = 0f
        private set
    var edgeRight = 0f
        private set

    var cutLeft = 0f
        private set
    var cutRight = 0f
        private set

    /**
     * Apps targeting Android 15+ draw the keyboard behind the navigation bar; keep the keys
     * above it and let the keyboard background fill the bar's area.
     */
    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val bottom: Int
        var strip: Int
        val caption: Int
        val bars: Int // the navigation bar's, on whichever side it is
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            bottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            // With gesture navigation the system draws the hide and switch buttons in a strip
            // inside this window and reports it as a caption bar: 48 dp against the 24 dp
            // navigation bar on the Android 37 emulator. Keys must stay above it.
            // Hidden only while floating: what is kept here must be right the moment the keys are back.
            caption = if (floating) {
                insets.getInsetsIgnoringVisibility(WindowInsets.Type.captionBar()).bottom
            } else {
                insets.getInsets(WindowInsets.Type.captionBar()).bottom
            }
            strip = maxOf(bottom, caption)
            bars = insets.getInsets(WindowInsets.Type.navigationBars()).let { maxOf(it.left, it.right, it.bottom) }
        } else {
            @Suppress("DEPRECATION")
            bottom = insets.systemWindowInsetBottom
            strip = bottom
            caption = 0
            @Suppress("DEPRECATION")
            bars = maxOf(bottom, insets.systemWindowInsetLeft, insets.systemWindowInsetRight)
        }
        // The window runs under a cutout on the side when held sideways; the keys stay out of it.
        // A stand-in runs under it too: its dock spans the whole width, as the keyboard does.
        var cl = 0f
        var cr = 0f
        var hl: Rect? = null
        var hr: Rect? = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            insets.displayCutout?.let {
                cl = it.safeInsetLeft.toFloat()
                cr = it.safeInsetRight.toFloat()
                // A stand-in's dock stops at a side navigation bar: only the cut past it counts.
                if (standIn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val bars = insets.getInsets(WindowInsets.Type.systemBars())
                    cl = (cl - bars.left).coerceAtLeast(0f)
                    cr = (cr - bars.right).coerceAtLeast(0f)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    edgeLeft = it.waterfallInsets.left.toFloat()
                    edgeRight = it.waterfallInsets.right.toFloat()
                }
                // Where the hole itself is, in the window: the tools beside the keys avoid only it.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    hl = it.boundingRectLeft.takeUnless { r -> r.isEmpty }
                    hr = it.boundingRectRight.takeUnless { r -> r.isEmpty }
                }
                // A cutout under the keyboard (a waterfall edge) is kept clear as the buttons are.
                strip = maxOf(strip, it.safeInsetBottom)
            }
        }
        val sideways = if (landscape()) 1 else 0
        val floor = if (standIn) {
            // The window's own floor still counts: a bottom cutout must stay clear whatever was copied.
            maxOf(imeFloor(sideways, bottom), (strip - bottom).toFloat())
        } else {
            (strip - bottom).toFloat().also { if (KeyContext.inKeyboard(context)) keepImeFloor(sideways, bottom, it) }
        }
        val hides = if (standIn) {
            imeHides(sideways, bottom)
        } else {
            Toolbar.systemHides(caption / density, bars / density)
                .also { if (KeyContext.inKeyboard(context)) keepImeHides(sideways, bottom, it) }
        }
        if (cl != cutLeft || cr != cutRight || hl != holeLeft || hr != holeRight || hides != systemHides) {
            systemHides = hides
            cutLeft = cl
            cutRight = cr
            holeLeft = hl
            holeRight = hr
            post { requestLayout() }
        }
        if (bottom != edgeBottom || floor != edgeFloor) {
            edgeBottom = bottom
            edgeFloor = floor
            standOnEdge()
            // Insets can arrive in the middle of a traversal (after rotating back with the
            // keyboard hidden); a layout request made here is then lost and the window keeps the
            // height measured without the padding. Ask again on the next frame.
            post { requestLayout() }
        }
        return insets
    }

    // The navigation bar's inset and the strip above it, which only keys on the screen's edge mind.
    private var edgeBottom = 0
    private var edgeFloor = 0f

    private fun standOnEdge() {
        raiseFloor = if (floating) 0f else edgeFloor
        setPadding(0, 0, 0, if (floating) 0 else edgeBottom)
    }

    // The key area the keys and labels were last fitted to.
    private var fittedArea = -1f

    @SuppressLint("DrawAllocation") // only when the key area changed, not on every pass
    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // The raise is decided while measuring: a page with another row count can change it at
        // the same view height, which moves the keys and their faces with no size change.
        if (width > 0 && keyAreaHeight(height) != fittedArea) {
            geometry = keysIn(layout, width, height)
            fitLabel(height)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        geometry = keysIn(layout, w, h)
        // Rows shrunk to fit a short screen take smaller labels, or the letters spill over the keys.
        fitLabel(h)
    }

    /** The letters' size from the setting, within the face of keys in a keyboard [h] px tall. */
    private fun fitLabel(h: Int) {
        if (h == 0) return
        fittedArea = keyAreaHeight(h)
        val face = keyAreaHeight(h) / layout.rows.size - 2 * gapY
        textPaint.textSize = LabelSize.px(labelPercent, density, face) * lettering.font.scale
    }

    private fun keyAreaHeight(h: Int) = h - raise - paddingBottom

    private fun keysIn(l: Layout, w: Int, h: Int): Geometry {
        val area = w - keySides.left - keySides.right
        val half = if (inHalves(l, w)) KeyboardFit.splitHalf(area, density) else 0f
        return Geometry(if (onTablet()) Layouts.onTablet(l) else l, area, keyAreaHeight(h), keySides.left, half)
    }

    /** The blank beside the keys: sideways what keeps the iPhone's key shape, and any camera cutout. */
    var keySides = KeyboardFit.Sides(0f, 0f)
        private set

    override fun onDraw(canvas: Canvas) {
        if (!glass) canvas.drawColor(background)
        val g = geometry ?: return
        if (trackShown <= 0f) return
        // Fading, the keys are drawn as one layer so their shadows fade with them.
        val layer = if (trackShown < 1f) canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (trackShown * 255).toInt()) else -1
        val pressed = presses.held
        (parting ?: g.keys).forEachIndexed { n, k ->
            rect.set(k.left + gapX, k.top + gapY, k.right - gapX, k.bottom - gapY)
            val solid = isSolid(k)
            val paint = when {
                solid && k in pressed -> actionPressedPaint
                solid -> actionPaint
                k in pressed -> pressedPaint
                k.key.kind == KeyKind.SHIFT && shift.active -> shiftOnPaint
                rests(k) -> restPaint
                isPlain(k) -> keyPaint
                else -> modPaint
            }
            if (glaze != null) {
                val cap = when {
                    solid -> KeyGlaze.Cap.ACTION
                    paint === modPaint || paint === pressedPaint && !isPlain(k) -> KeyGlaze.Cap.SIDE
                    else -> KeyGlaze.Cap.LETTER
                }
                if (glaze.painted) inkOf(k)
                glaze.draw(canvas, rect, ink, cap, k.key.kind, k in pressed, n)
            } else {
                // A hard 1 dp shadow, not a blur: same look as the mockup, no per-frame blur cost.
                if (k !in pressed && paint !== restPaint) {
                    canvas.drawRoundRect(rect.left, rect.top + shadowDrop, rect.right, rect.bottom + shadowDrop, radius, radius, shadowPaint)
                }
                canvas.drawRoundRect(rect, radius, radius, paint)
            }
            val ink = when {
                solid -> onAction
                k.key.kind == KeyKind.SHIFT && shift.active && k !in pressed -> onShiftOn
                k !in pressed && rests(k) -> rest(keyText)
                else -> keyText
            }
            textPaint.color = ink
            iconPaint.color = ink
            drawLabel(canvas, k)
        }
        textPaint.color = keyText
        iconPaint.color = keyText
        if (layer >= 0) canvas.restoreToCount(layer)
        trail.draw(canvas, width.toFloat(), height.toFloat(), 0f)
    }

    /** Letters and Space, light beside the function keys. */
    private fun isPlain(k: PlacedKey) = (k.key.kind == KeyKind.CHAR && !k.key.side) || k.key.kind == KeyKind.SPACE

    // Enamel marks the keys whose state matters: Enter when it sends, searches or moves on (a
    // plain return stays grey), and Shift locked, so caps lock is seen without reading the arrow.
    private fun isSolid(k: PlacedKey) = when (k.key.kind) {
        // Glazed, Enter always has the look's own accent.
        KeyKind.ENTER -> enterLabel != null || glaze != null
        // Where there is a Caps Lock key, it says so instead.
        KeyKind.SHIFT -> shift.mode == Shift.Mode.LOCKED && !onTablet()
        KeyKind.CAPS_LOCK -> shift.mode == Shift.Mode.LOCKED
        KeyKind.CTRL -> asTyped
        else -> false
    }

    private fun drawLabel(canvas: Canvas, k: PlacedKey) {
        val cx = rect.centerX()
        val cy = rect.centerY()
        when (k.key.kind) {
            KeyKind.CHAR -> {
                // A pad's minus is drawn as the wider math sign; it still types the ASCII one fields accept.
                val shown = if (k.key.side && k.key.text == "-") "\u2212" else shift.apply(k.key.text)
                if (drawMeaning(canvas, k, shown, cx, cy)) return
                // In BiAn a green key is one that types another sound.
                if (lotusV && labels == null && k.key.text == "v") drawMark(canvas, cx, cy) else drawText(canvas, shown, cx, cy, 1f)
                // The digit a long press gives, so the top row's alternates can be found.
                Alternates.hint(k.key, layout, holdSymbols)?.let { drawHint(canvas, it, shown, cx, cy) }
            }
            KeyKind.SPACE -> drawSpace(canvas, cx, cy, rests(k) && k !in presses.held)
            KeyKind.SYMBOLS -> drawText(canvas, "?123", cx, cy, 0.75f)
            KeyKind.LETTERS -> drawText(canvas, "ABC", cx, cy, 0.75f)
            KeyKind.MORE_SYMBOLS -> drawText(canvas, "=\\<", cx, cy, 0.75f)
            KeyKind.PHONE_SYMBOLS -> drawText(canvas, "* #", cx, cy, 0.75f)
            KeyKind.PHONE -> drawText(canvas, "123", cx, cy, 0.75f)
            KeyKind.ENTER -> enterLabel?.let { drawText(canvas, it, cx, cy, 0.7f) } ?: drawReturn(canvas, cx, cy)
            KeyKind.SHIFT -> drawShift(canvas, cx, cy)
            KeyKind.BACKSPACE -> drawBackspace(canvas, cx, cy)
            KeyKind.TAB -> drawTab(canvas, cx, cy)
            KeyKind.CAPS_LOCK -> drawCapsLock(canvas, cx, cy)
            KeyKind.EMOJI -> drawSmile(canvas, cx, cy)
            KeyKind.CTRL -> {
                drawText(canvas, "Ctrl", cx, cy, 0.75f)
                if (!asTyped) drawMarks(canvas)
            }
        }
    }

    /**
     * Puts in [ink] how far the label of the key in [rect] reaches, as a capital or not: paintings
     * around it must not change size with Shift.
     */
    private fun inkOf(k: PlacedKey) {
        val cx = rect.centerX()
        val cy = rect.centerY()
        ink.set(cx, cy, cx, cy)
        val size = textPaint.textSize
        if (k.key.kind == KeyKind.SPACE) {
            textPaint.textSize = size * 0.7f
            val half = textPaint.measureText(spaceName()) / 2 + CHEVRON_REACH_DP * density
            ink.inset(-half, 0f)
        } else if (k.key.kind == KeyKind.CHAR) {
            val small = k.key.text
            for (s in listOf(small, small.uppercase())) {
                textPaint.textSize = size
                textPaint.textSize = LabelSize.fitWidth(size, textPaint.measureText(s), rect.width() - 6 * density)
                textPaint.getTextBounds(s, 0, s.length, glyph)
                val left = cx - textPaint.measureText(s) / 2
                val baseline = cy + lettering.baseline(textPaint)
                ink.union(left + glyph.left, baseline + glyph.top, left + glyph.right, baseline + glyph.bottom)
            }
        }
        textPaint.textSize = size
    }

    /** The language, or in BiAn the word a Space would end. */
    private fun spaceName() =
        labels?.ends?.get(' ') ?: context.getString(
            when {
                asTyped -> R.string.space_as_typed
                english -> R.string.space_english
                else -> R.string.app_name
            },
        )

    private fun rest(color: Int) = Color.argb(Color.alpha(color) * REST_INK_PERCENT / 100, Color.red(color), Color.green(color), Color.blue(color))

    /** Whether the key of [k] leads to no word in BiAn. */
    private fun rests(k: PlacedKey): Boolean {
        val l = labels ?: return false
        val key = if (k.key.kind == KeyKind.SPACE) ' ' else bianKey(k) ?: return false
        return !l.leads(key)
    }

    private fun bianKey(k: PlacedKey): Char? =
        k.key.text.singleOrNull()?.takeIf { k.key.kind == KeyKind.CHAR && it in 'a'..'z' }

    /**
     * What a letter key stands for in BiAn, its own letter small below; false when it is drawn as
     * usual, as that letter is what it types.
     */
    private fun drawMeaning(canvas: Canvas, k: PlacedKey, letter: String, cx: Float, cy: Float): Boolean {
        val l = labels ?: return false
        val key = bianKey(k) ?: return false
        if (rests(k)) {
            drawText(canvas, letter, cx, cy, 1f)
            return true
        }
        val end = l.ends[key]
        val label = end ?: l.sound(key, shift.mode) ?: return false
        val high = cy - rect.height() * LABEL_RAISE
        val ink = textPaint.color
        textPaint.color = nameColor
        val tone = end != null && key in KeyLabels.TONES
        if (tone) {
            drawTone(canvas, key, cx, high)
        } else {
            val scale = when (label.length) {
                1 -> 1f
                2 -> 0.82f
                else -> 0.64f
            }
            drawText(canvas, label, cx, high, scale)
            // The corner keeps clear of the label at the size it is drawn.
            val size = textPaint.textSize
            textPaint.textSize = size * scale
            Alternates.hint(k.key, layout, holdSymbols)?.let { drawHint(canvas, it, label, cx, high) }
            textPaint.textSize = size
        }
        textPaint.color = ink
        if (tone) Alternates.hint(k.key, layout, holdSymbols)?.let { drawHint(canvas, it, "ˊ", cx, high) }
        val tablet = onTablet()
        val inset = ((if (glaze != null) GLAZED_LETTER_INSET_DP else HINT_INSET_DP) + if (tablet) TABLET_INSET_DP else 0f) * density
        hintPaint.textSize = if (tablet) KeyHint.TABLET_DP * density else textPaint.textSize * LETTER_SHARE
        canvas.drawText(letter, rect.left + inset + hintPaint.measureText(letter), rect.bottom - inset - hintPaint.descent() / 2, hintPaint)
        return true
    }

    /** The mark of tone key [key], drawn: a font sets it small and high, for the letter below it. */
    private fun drawTone(canvas: Canvas, key: Char, cx: Float, cy: Float) {
        val u = textPaint.textSize / TONE_GRID
        tonePaint.color = textPaint.color
        if (key == 'j') {
            tonePaint.style = Paint.Style.FILL
            canvas.drawCircle(cx, cy, 6 * u, tonePaint)
            return
        }
        tonePaint.style = Paint.Style.STROKE
        tonePaint.strokeWidth = 5 * u
        path.rewind()
        when (key) {
            's' -> {
                path.moveTo(cx - 7 * u, cy + 9 * u)
                path.lineTo(cx + 8 * u, cy - 9 * u)
            }
            'f' -> {
                path.moveTo(cx - 8 * u, cy - 9 * u)
                path.lineTo(cx + 7 * u, cy + 9 * u)
            }
            'r' -> {
                path.moveTo(cx - 7 * u, cy - 7 * u)
                path.cubicTo(cx - 5 * u, cy - 15 * u, cx + 9 * u, cy - 14 * u, cx + 8 * u, cy - 5 * u)
                path.cubicTo(cx + 7 * u, cy + 1 * u, cx + 1 * u, cy + 1 * u, cx + 1 * u, cy + 8 * u)
            }
            else -> {
                path.moveTo(cx - 14 * u, cy + 4 * u)
                path.cubicTo(cx - 10 * u, cy - 12 * u, cx - 2 * u, cy - 3 * u, cx + 2 * u, cy + 1 * u)
                path.cubicTo(cx + 7 * u, cy + 6 * u, cx + 11 * u, cy + 2 * u, cx + 14 * u, cy - 5 * u)
            }
        }
        canvas.drawPath(path, tonePaint)
    }

    /** Draws [s] centred at [cx], [cy], at [scale] of the label size, within the key in [rect]. */
    private fun drawText(canvas: Canvas, s: String, cx: Float, cy: Float, scale: Float) {
        val size = textPaint.textSize
        textPaint.textSize = size * scale
        textPaint.textSize = LabelSize.fitWidth(textPaint.textSize, textPaint.measureText(s), rect.width() - 6 * density)
        canvas.drawText(s, cx, cy + lettering.baseline(textPaint), textPaint)
        textPaint.textSize = size
    }

    /**
     * [digit] in the face's top right corner. Narrow keys and a large font setting once put it
     * over the letter: it is sized from the letter, not the font setting, and shrinks clear of it.
     */
    private fun drawHint(canvas: Canvas, digit: String, letter: String, cx: Float, cy: Float) {
        val tablet = onTablet()
        val inset = ((if (glaze != null) GLAZED_HINT_INSET_DP else HINT_INSET_DP) + if (tablet) TABLET_INSET_DP else 0f) * density
        // The letter's ink at the size and place drawText gives it, after fitting it to the face.
        val size = textPaint.textSize
        textPaint.textSize = LabelSize.fitWidth(size, textPaint.measureText(letter), rect.width() - 6 * density)
        textPaint.getTextBounds(letter, 0, letter.length, glyph)
        val baseline = cy + lettering.baseline(textPaint)
        val letterRight = cx - textPaint.measureText(letter) / 2 + glyph.right - rect.left
        val letterTop = baseline + glyph.top - rect.top
        val letterSize = textPaint.textSize
        textPaint.textSize = size
        hintPaint.textSize = 100f
        val share = hintPaint.measureText(digit) / 100f
        // No room even small: the letter matters more than the reminder of its alternate.
        hintPaint.textSize = KeyHint.size(letterSize, letterRight, letterTop, rect.width(), share, inset, density, tablet) ?: return
        canvas.drawText(digit, rect.right - inset, rect.top + inset + lettering.figures(hintPaint), hintPaint)
    }

    /** What holding Ctrl gives. Marks are mostly air: at a digit's size they are specks. */
    private fun drawMarks(canvas: Canvas) {
        val tablet = onTablet()
        hintPaint.textSize = minOf((if (tablet) TABLET_MARKS_DP else MARKS_DP) * density, rect.height() * 0.4f)
        val inset = (HINT_INSET_DP + if (tablet) TABLET_INSET_DP else 0f) * density
        canvas.drawText(", .", rect.right - inset, rect.top + hintPaint.textSize * 0.6f, hintPaint)
    }

    private fun drawSpace(canvas: Canvas, cx: Float, cy: Float, resting: Boolean) {
        val ink = textPaint.color
        textPaint.color = if (resting) rest(nameColor) else nameColor
        val name = spaceName()
        drawText(canvas, name, cx, cy, 0.7f)
        textPaint.color = ink
        // A chevron each side of the name: the bar swipes either way to switch the language.
        val size = textPaint.textSize
        textPaint.textSize = size * 0.7f
        val half = textPaint.measureText(name) / 2
        textPaint.textSize = size
        val h = 3.5f * density
        val w = 3f * density
        val l = cx - half - 10 * density
        val r = cx + half + 10 * density
        path.rewind()
        path.moveTo(l, cy - h)
        path.lineTo(l - w, cy)
        path.lineTo(l, cy + h)
        path.moveTo(r, cy - h)
        path.lineTo(r + w, cy)
        path.lineTo(r, cy + h)
        canvas.drawPath(path, swipePaint)
    }

    private fun drawMark(canvas: Canvas, cx: Float, cy: Float) {
        val h = textPaint.textSize / lettering.font.scale * MARK_SHARE
        val w = h * mark.intrinsicWidth / mark.intrinsicHeight
        mark.setBounds((cx - w / 2).toInt(), (cy - h / 2).toInt(), (cx + w / 2).toInt(), (cy + h / 2).toInt())
        mark.draw(canvas)
    }

    private fun drawShift(canvas: Canvas, cx: Float, cy: Float) {
        val s = ICON_DP * density
        path.rewind()
        path.moveTo(cx, cy - 1.3f * s)
        path.lineTo(cx + 1.2f * s, cy)
        path.lineTo(cx + 0.55f * s, cy)
        path.lineTo(cx + 0.55f * s, cy + 1f * s)
        path.lineTo(cx - 0.55f * s, cy + 1f * s)
        path.lineTo(cx - 0.55f * s, cy)
        path.lineTo(cx - 1.2f * s, cy)
        path.close()
        iconPaint.style = if (shift.active) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
        canvas.drawPath(path, iconPaint)
        if (shift.mode == Shift.Mode.LOCKED && !onTablet()) {
            iconPaint.style = Paint.Style.STROKE
            canvas.drawLine(cx - 0.8f * s, cy + 1.6f * s, cx + 0.8f * s, cy + 1.6f * s, iconPaint)
        }
    }

    private fun drawCapsLock(canvas: Canvas, cx: Float, cy: Float) {
        val s = ICON_DP * density
        path.rewind()
        path.moveTo(cx - 1.1f * s, cy)
        path.lineTo(cx, cy - 1.1f * s)
        path.lineTo(cx + 1.1f * s, cy)
        path.moveTo(cx - 1.1f * s, cy + 0.9f * s)
        path.lineTo(cx + 1.1f * s, cy + 0.9f * s)
        iconPaint.style = Paint.Style.STROKE
        canvas.drawPath(path, iconPaint)
    }

    private fun drawTab(canvas: Canvas, cx: Float, cy: Float) {
        val s = ICON_DP * density
        path.rewind()
        path.moveTo(cx - 1.3f * s, cy)
        path.lineTo(cx + 0.9f * s, cy)
        path.moveTo(cx + 0.2f * s, cy - 0.7f * s)
        path.lineTo(cx + 0.9f * s, cy)
        path.lineTo(cx + 0.2f * s, cy + 0.7f * s)
        path.moveTo(cx + 1.4f * s, cy - 0.8f * s)
        path.lineTo(cx + 1.4f * s, cy + 0.8f * s)
        iconPaint.style = Paint.Style.STROKE
        canvas.drawPath(path, iconPaint)
    }

    private fun drawSmile(canvas: Canvas, cx: Float, cy: Float) {
        val s = ICON_DP * density
        iconPaint.style = Paint.Style.STROKE
        canvas.drawCircle(cx, cy, 1.3f * s, iconPaint)
        canvas.drawArc(cx - 0.7f * s, cy - 0.6f * s, cx + 0.7f * s, cy + 0.7f * s, 20f, 140f, false, iconPaint)
        iconPaint.style = Paint.Style.FILL_AND_STROKE
        canvas.drawCircle(cx - 0.45f * s, cy - 0.35f * s, 0.08f * s, iconPaint)
        canvas.drawCircle(cx + 0.45f * s, cy - 0.35f * s, 0.08f * s, iconPaint)
    }

    private fun drawBackspace(canvas: Canvas, cx: Float, cy: Float) {
        val s = ICON_DP * density
        path.rewind()
        path.moveTo(cx - 1.6f * s, cy)
        path.lineTo(cx - 0.8f * s, cy - s)
        path.lineTo(cx + 1.4f * s, cy - s)
        path.lineTo(cx + 1.4f * s, cy + s)
        path.lineTo(cx - 0.8f * s, cy + s)
        path.close()
        val x = 0.4f * s
        val mx = cx + 0.3f * s
        path.moveTo(mx - x, cy - x)
        path.lineTo(mx + x, cy + x)
        path.moveTo(mx + x, cy - x)
        path.lineTo(mx - x, cy + x)
        iconPaint.style = Paint.Style.STROKE
        canvas.drawPath(path, iconPaint)
    }

    private fun drawReturn(canvas: Canvas, cx: Float, cy: Float) {
        val s = ICON_DP * density
        path.rewind()
        path.moveTo(cx + 1.2f * s, cy - 1f * s)
        path.lineTo(cx + 1.2f * s, cy + 0.4f * s)
        path.lineTo(cx - 1.2f * s, cy + 0.4f * s)
        path.moveTo(cx - 0.6f * s, cy - 0.2f * s)
        path.lineTo(cx - 1.2f * s, cy + 0.4f * s)
        path.lineTo(cx - 0.6f * s, cy + 1f * s)
        iconPaint.style = Paint.Style.STROKE
        canvas.drawPath(path, iconPaint)
    }

    @SuppressLint("ClickableViewAccessibility") // Keys are not views; TalkBack support is a later PR.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (geometry == null) return false
        // Hidden under a panel, the keys stay the gesture's target: a finger landing where the
        // panel takes no touch would still reach them. Only the cancel that opening sends counts.
        if (visibility != VISIBLE && event.actionMasked != MotionEvent.ACTION_CANCEL) return true
        // The keys' place on the screen, from pointer 0 (the only raw position before API 29).
        presses.origin(event.rawX - event.x, event.rawY - event.y)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = event.actionIndex
                // keyAt snaps to the nearest key, so a thumb resting on the raise band would type
                // the space bar; below the last row's gap nothing happens.
                // A finger on the glass over a camera cutout is not there at all: it neither
                // presses nor lets a held key go. A floating board stands clear of it already.
                val x = event.getX(i)
                if (!floating && (x < cutLeft || x > width - cutRight)) return true
                // Beside keys kept to one side the blank is the hand's rest, not the nearest key;
                // a touch just past the edge keys still reaches them, as at the screen's edge.
                if (KeyboardFit.beside(x, width.toFloat(), keySides, handFor(width), STRIP_SLACK_DP * density)) return true
                // Held as a trackpad the keys are gone: a second finger anywhere selects.
                if (!presses.tracking && geometry?.inGap(x, event.getY(i), GAP_SLACK_DP * density) == true) return true
                val onKeys = event.getY(i) <= keyAreaHeight(height) + BAND_SLACK_DP * density
                if (onKeys && presses.pair(event.getPointerId(i), x, event.getY(i), event.eventTime)) return true
                presses.landing(onKeys)
                // A key that acted on this landing (Shift) shows its new state even when this
                // finger is turned away below.
                invalidate()
                // Keys waiting for their lift may have opened a panel over the keys (Enter leaving
                // the emoji search): this finger must not press a key that now writes into the app.
                if (visibility != VISIBLE || !onKeys) return true
                presses.press(event.getPointerId(i), event.getX(i), event.getY(i), event.eventTime)
            }
            MotionEvent.ACTION_MOVE -> {
                // Each sample batched into this event in order, at its own time: the trackpad
                // reads the finger's speed from them.
                for (h in 0 until event.historySize) {
                    for (i in 0 until event.pointerCount) {
                        presses.move(event.getPointerId(i), event.getHistoricalX(i, h), event.getHistoricalY(i, h), event.getHistoricalEventTime(h))
                    }
                }
                for (i in 0 until event.pointerCount) presses.move(event.getPointerId(i), event.getX(i), event.getY(i), event.eventTime)
                followAlternates(event)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = event.actionIndex
                // Android 13 takes one finger back this way (a palm); its character must not write.
                if (presses.onLift && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    event.flags and MotionEvent.FLAG_CANCELED != 0
                ) {
                    presses.drop(event.getPointerId(i))
                } else {
                    // A quick slide off Ctrl may have gone far enough only here.
                    if (presses.holdsCtrl(event.getPointerId(i))) {
                        presses.move(event.getPointerId(i), event.getX(i), event.getY(i), event.eventTime)
                        followAlternates(event)
                    }
                    presses.lift(event.getPointerId(i), event.getX(i), event.getY(i), event.eventTime)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                clearPreview()
                presses.cancel()
            }
        }
        invalidate()
        return true
    }

    private fun stopTimers() {
        clearPreview()
        presses.stopTimers()
    }

    override fun onDetachedFromWindow() {
        // Gone with the window: a character still waiting belongs to no field now.
        presses.resolve(commit = false)
        trail.clear()
        stopTimers()
        super.onDetachedFromWindow()
    }

    private companion object {
        // The input method's keys' height above the navigation bar, upright and sideways, as its
        // window last reported them; a stand-in in the same process copies them.
        val imeFloors = HashMap<String, Float>()
        const val FLOORS = "keyboard_floors"
        const val HIDES = "hides_"
        val FLOOR_KEYS = arrayOf("upright", "sideways")

        /** The shortest swipe along the space bar that switches the language. */
        const val SWIPE_MIN_DP = 24

        const val PREVIEW_LINGER_MS = 50L
        const val PREVIEW_FADE_MS = 50L
        const val LIFT_FADE_MS = 20L

        // The keys fading into a trackpad and back: quick, so the caret is free at once.
        const val TRACK_FADE_MS = 150L

        const val MARKS_DP = 17f
        const val TABLET_MARKS_DP = 24f
        const val HINT_INSET_DP = 3f

        /** How much further in from the edges a corner label stands on a tablet's large keys. */
        const val TABLET_INSET_DP = 3f

        // The chevrons beside the name on the space bar, and a little air.
        const val CHEVRON_REACH_DP = 16f

        // Clear of the line painted round a cobalt key, which swallows a colon or a bracket.
        const val GLAZED_HINT_INSET_DP = 4.5f
        const val GLAZED_LETTER_INSET_DP = 6f


        /** Height of the lotus V as a share of the letter size: a little above a capital's height. */
        const val MARK_SHARE = 0.95f

        /** Half-size of the drawn icons (shift, backspace, return), also from 0.1. */
        const val ICON_DP = 8.64f

        /** Below this a row is too small to hit, so a tiny screen gets an over-tall keyboard instead. */
        const val MIN_ROW_DP = 32f

        /** Between split keys and the screen's edges. */
        const val SPLIT_EDGE_DP = 5f

        // How much a key that leads to no word keeps of its face and of its letter.
        const val REST_FACE_PERCENT = 35
        const val REST_INK_PERCENT = 45

        // A label stands this much of the face above the middle, for the key's letter under it.
        const val LABEL_RAISE = 0.086f
        const val LETTER_SHARE = 0.43f

        // The tone marks are drawn on a letter this many units tall.
        const val TONE_GRID = 44f

        /** Half the blank between two keys side by side; a tablet's large keys stand further apart. */
        const val GAP_DP = 3f
        const val TABLET_GAP_DP = 6f

        /** How far into the gap of split keys a touch still means the nearest key: half a letter. */
        const val GAP_SLACK_DP = 27f

        /** Lower for a floating board, whose row of buttons must stay on the shortest screen. */
        const val FLOAT_MIN_ROW_DP = 24f

        // Long enough to see the mark land while the key is held, short of a typing pace.
        const val MARK_DROP_MS = 150L

        // How far into the raise band a touch still lands on the last row: its gap at the
        // default height, kept fixed so a wider gap does not take more of the band.
        const val BAND_SLACK_DP = 4f

        // How far into the blank beside one-handed keys a touch still takes the edge key.
        const val STRIP_SLACK_DP = 6f
    }
}
