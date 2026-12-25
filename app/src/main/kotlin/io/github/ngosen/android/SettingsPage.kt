package io.github.ngosen.android

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import io.github.ngosen.keyboard.Fixing
import java.util.Locale

/**
 * What the settings pages share: rows that speak as the control they show, cards, the try field
 * and edge-to-edge insets. A page lays out a root with an optional header and a scrolling content.
 */
internal abstract class SettingsPage : Activity() {
    protected lateinit var prefs: Prefs
    protected var dialog: AlertDialog? = null
    protected val imm: InputMethodManager by lazy { getSystemService(InputMethodManager::class.java) }
    private val prefsListeners = mutableListOf<SharedPreferences.OnSharedPreferenceChangeListener>()

    /** Sets [layout] up; the header stays above the scrolling settings only when [pinHeader]. */
    protected fun page(layout: Int, pinHeader: Boolean = false) {
        setContentView(layout)
        prefs = Prefs(this)
        val header = findViewById<View>(R.id.header)
        if (header != null) {
            findViewById<View>(R.id.back).setOnClickListener { finish() }
            markHeading(findViewById(R.id.title))
            if (!pinHeader) {
                (header.parent as ViewGroup).removeView(header)
                findViewById<ViewGroup>(R.id.content).addView(header, 0)
            }
        }
        clipCards(findViewById(R.id.content))
        applyInsets(findViewById(R.id.root), findViewById(R.id.scroll))
    }

    /**
     * Whether the try field and title can stay above the settings: only upright and at ordinary
     * font sizes, else they would leave too little room for the settings under the keyboard.
     */
    protected fun roomToPin(): Boolean =
        resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE &&
            resources.configuration.fontScale < LARGE_FONT

    // The pages share some of the keyboard's icons, whose colours come from a tint. The pages stay
    // jade, the brand's own, whatever the keyboard wears.
    override fun onApplyThemeResource(theme: Resources.Theme, resid: Int, first: Boolean) {
        super.onApplyThemeResource(theme, resid, first)
        theme.applyStyle(R.style.KeyTint_Jade, true)
    }

    private val settingsTaken = Backups.settingsTaken

    // A backup may have replaced the settings since this page was drawn.
    override fun onStart() {
        super.onStart()
        if (settingsTaken != Backups.settingsTaken) recreate()
    }

    protected fun largeFont() = resources.configuration.fontScale >= LARGE_FONT

    /** Runs [onChange] on any change of the settings while this page lives. */
    protected fun listen(onChange: () -> Unit) {
        prefsListeners += prefs.listen(onChange)
    }

    /**
     * The keyboard reads settings when a field opens; reopen the try field so a change shows at
     * once if the keyboard is already up there.
     */
    protected fun applyToKeyboard() {
        val tryField = findViewById<View>(R.id.try_field) ?: return
        if (tryField.hasFocus()) imm.restartInput(tryField)
    }

    /** A switch row: the row takes the tap, [set] stores the new state. */
    protected fun bindSwitch(row: Int, switch: Int, current: Boolean, set: (Boolean) -> Unit): Switch {
        val control = findViewById<Switch>(switch)
        control.isChecked = current
        // A page drawn again shows the setting, not the switch as it was.
        control.isSaveEnabled = false
        bindRow(row, Switch::class.java.name) { control.isChecked }
            .setOnClickListener {
                control.isChecked = !control.isChecked
                set(control.isChecked)
                applyToKeyboard()
            }
        return control
    }

    /** A row that opens something: say so, as a button would. */
    protected fun bindLink(row: Int, onClick: () -> Unit) = bindLinkView(findViewById(row), onClick)

    protected fun bindLinkView(row: View, onClick: () -> Unit) {
        row.apply {
            setOnClickListener { onClick() }
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = Button::class.java.name
                }
            }
        }
    }

    /**
     * One choice out of several: each value has a row (row id to radio id); a tap selects it.
     * The rows sit alone in one group, which accessibility services read as a single-choice list
     * ("2 of 3"), or with [others] views that are no choice. Returns the function that shows a value chosen elsewhere.
     */
    protected fun <T> radioRows(rows: Map<T, Pair<Int, Int>>, current: T, others: Int = 0, choose: (T) -> Unit): (T) -> Unit {
        val radios = rows.mapValues { (_, ids) -> findViewById<RadioButton>(ids.second) }
        // The stored setting is the truth; what was ticked before the page was made again may not be.
        radios.values.forEach { it.isSaveEnabled = false }
        fun show(value: T) = radios.forEach { (v, radio) -> radio.isChecked = v == value }
        show(current)
        rows.entries.forEachIndexed { index, (value, ids) ->
            bindRow(ids.first, RadioButton::class.java.name, index) { radios.getValue(value).isChecked }
                .setOnClickListener { show(value); choose(value); applyToKeyboard() }
        }
        val group = findViewById<View>(rows.values.first().first).parent as ViewGroup
        check(group.childCount == rows.size + others) { "radio rows share their group with other views" }
        group.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        group.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.collectionInfo = AccessibilityNodeInfo.CollectionInfo.obtain(
                    rows.size, 1, false, AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_SINGLE,
                )
            }
        }
        return ::show
    }

    /**
     * The row takes the tap; tell accessibility services it is the control it shows, and its
     * place in its list when it is one of several choices ([index] from 0).
     */
    protected fun bindRow(id: Int, controlClass: String, index: Int = -1, checked: () -> Boolean): View =
        bindRowView(findViewById(id), controlClass, index, checked)

    protected fun bindRowView(row: View, controlClass: String, index: Int = -1, checked: () -> Boolean): View =
        row.apply {
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = controlClass
                    info.isCheckable = true
                    info.isChecked = checked()
                    if (index >= 0) {
                        info.collectionItemInfo = AccessibilityNodeInfo.CollectionItemInfo.obtain(
                            index, 1, 0, 1, false, checked(),
                        )
                    }
                }
            }
        }

    /** Section labels are headings for TalkBack, so a page can be skimmed by them. */
    protected fun markHeadings(vararg ids: Int) = ids.forEach { markHeading(findViewById(it)) }

    protected fun markHeading(view: View) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) view.isAccessibilityHeading = true
    }

    /** Asks before [onYes], which cannot be undone; anything but [yes] changes nothing. */
    protected fun confirm(title: Int, message: Int, yes: Int, no: Int, onYes: () -> Unit) {
        // A word still being typed in the try field would be learned again if a forget ran under
        // it; closing the keyboard now ends that sentence well before the user can confirm.
        val tryField = findViewById<View>(R.id.try_field)
        if (tryField != null && tryField.hasFocus()) {
            imm.hideSoftInputFromWindow(tryField.windowToken, 0)
            tryField.clearFocus()
        }
        dialog?.dismiss()
        dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(yes) { _, _ -> onYes() }
            .setNegativeButton(no, null)
            .show()
            .apply { getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(this@SettingsPage.getColor(R.color.danger)) }
    }

    /** Dims a row that does nothing now, and keeps TalkBack from offering it. */
    protected fun setRowEnabled(row: View, enabled: Boolean) {
        row.isEnabled = enabled
        row.alpha = if (enabled) 1f else DISABLED_ALPHA
    }

    override fun onDestroy() {
        prefsListeners.forEach(prefs::unlisten)
        dialog?.dismiss()
        super.onDestroy()
    }

    /** Cards have round corners: a row's ripple must not spill over them. */
    private fun clipCards(view: View) {
        if (view !is ViewGroup) return
        if (view.tag == getString(R.string.card_tag)) view.clipToOutline = true
        for (i in 0 until view.childCount) clipCards(view.getChildAt(i))
    }

    /**
     * Edge to edge on Android 11+ (forced from 15 anyway, so every version looks the same):
     * keep content clear of the bars and the keyboard. Older versions lay out below the bars.
     */
    private fun applyInsets(root: View, scroll: ScrollView) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        window.setDecorFitsSystemWindows(false)
        val base = scroll.paddingBottom
        // A page with a keyboard docked under the settings leaves the navigation bar to it.
        val docked = findViewById<View>(R.id.dock) != null
        var lastIme = 0
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val ime = insets.getInsets(WindowInsets.Type.ime()).bottom
            v.setPadding(bars.left, bars.top, bars.right, 0)
            scroll.setPadding(0, 0, 0, base + if (docked) ime else maxOf(bars.bottom, ime))
            // Edge to edge, the window no longer shrinks for the keyboard, so nothing scrolls the
            // focused field into view; a new key height also changes the keyboard while it is open.
            if (ime > 0 && ime != lastIme) scroll.post { revealFocused(scroll) }
            lastIme = ime
            insets
        }
    }

    /**
     * ScrollView's own requestChildRectangleOnScreen ignores the bottom padding and never scrolls
     * into it, which is exactly where the keyboard is, so work out the distance here.
     */
    private fun revealFocused(scroll: ScrollView) {
        val focused = scroll.findFocus() ?: return
        val r = Rect(0, 0, focused.width, focused.height)
        scroll.offsetDescendantRectToMyCoords(focused, r)
        val visibleBottom = scroll.scrollY + scroll.height - scroll.paddingBottom
        val margin = (FIELD_MARGIN_DP * resources.displayMetrics.density).toInt()
        if (r.bottom + margin > visibleBottom) scroll.smoothScrollBy(0, r.bottom + margin - visibleBottom)
    }

    /** Lays cells side by side out one under the other at large font sizes, so no label is cut. */
    protected fun stackWhenLarge(groupId: Int) {
        val group = findViewById<LinearLayout>(groupId)
        // Side by side, each cell needs 48dp of width besides the card's margins and the gaps.
        val cells = group.childCount
        val narrow = resources.configuration.screenWidthDp < cells * MIN_CELL_DP + 2 * CARD_MARGIN_DP + (cells - 1) * GAP_DP
        if (!largeFont() && !narrow) return
        group.orientation = LinearLayout.VERTICAL
        for (i in 0 until group.childCount) {
            group.getChildAt(i).layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
    }


    /**
     * Gives accessibility services a slider's value as shown, [base] + [step] × its progress, not
     * the step the bar counts in: [shown] as its state from Android 11, and before that the shown
     * numbers as its range. A value set directly is turned back into the bar's step.
     */
    protected fun showValue(seek: SeekBar, shown: CharSequence, base: Int, step: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) seek.stateDescription = shown
        seek.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                if (info.rangeInfo == null) return
                info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(
                    AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT,
                    base.toFloat(),
                    (base + step * seek.max).toFloat(),
                    (base + step * seek.progress).toFloat(),
                )
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                val key = AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE
                if (action != android.R.id.accessibilityActionSetProgress || args?.containsKey(key) != true) {
                    return super.performAccessibilityAction(host, action, args)
                }
                val progress = Math.round((args.getFloat(key) - base) / step)
                return super.performAccessibilityAction(host, action, Bundle(args).apply { putFloat(key, progress.toFloat()) })
            }
        }
    }


    /** A cell's name with a smaller line under it: an example, or that it is the default. */
    protected fun cellText(cell: Int, name: Int, under: Int? = null) {
        val text = SpannableStringBuilder(getString(name))
        if (under != null) {
            val start = text.length
            text.append('\n').append(getString(under))
            text.setSpan(RelativeSizeSpan(SMALL_LINE), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.setSpan(
                ForegroundColorSpan(getColor(R.color.on_surface_variant)), start, text.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
        findViewById<TextView>(cell).text = text
    }

    /** "bật" or "tắt". */
    protected fun said(on: Boolean): String = getString(if (on) R.string.report_settings_on else R.string.report_settings_off)

    /** How far typos are fixed: "Thận trọng", or "tắt". */
    protected fun fixingSaid(): String = if (!prefs.fixTypos) said(false) else getString(
        when (prefs.fixing) {
            Fixing.CAUTIOUS -> R.string.fix_cautious
            Fixing.MEDIUM -> R.string.fix_medium
            Fixing.STRONG -> R.string.fix_strong
        },
    )

    /** "0,38 giây". */
    protected fun holdSaid(): String =
        getString(R.string.hold_seconds, "%.2f".format(Locale.forLanguageTag("vi"), prefs.holdMs / 1000f))

    /** A note under a card, gone when [text] is null. */
    protected fun showNote(note: TextView, text: Int?) {
        note.visibility = if (text == null) View.GONE else View.VISIBLE
        if (text != null) note.setText(text)
    }

    protected companion object {
        const val DISABLED_ALPHA = 0.38f
        const val FIELD_MARGIN_DP = 16
        const val MIN_CELL_DP = 48
        const val CARD_MARGIN_DP = 16
        const val GAP_DP = 8
        const val SMALL_LINE = 0.8f

        /** From this font scale on, side-by-side choices stack and nothing is pinned. */
        const val LARGE_FONT = 1.3f
    }
}
