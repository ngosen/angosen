package io.github.ngosen.android

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Space
import android.widget.TextView
import android.widget.Toast
import io.github.ngosen.keyboard.EmojiSize
import io.github.ngosen.keyboard.EmojiTab
import io.github.ngosen.keyboard.KeyColours
import io.github.ngosen.keyboard.KeyFont
import io.github.ngosen.keyboard.KeyHeight
import io.github.ngosen.keyboard.KeyTint
import io.github.ngosen.keyboard.OwnTheme
import io.github.ngosen.keyboard.PhotoFit
import io.github.ngosen.keyboard.SidewaysWidth
import io.github.ngosen.keyboard.KeyboardFit
import io.github.ngosen.keyboard.LabelSize
import io.github.ngosen.keyboard.Touch
import java.util.Locale
import kotlin.math.roundToInt

/**
 * How the keyboard looks: the buttons in its toolbar, key height, digit row, label size, lift, one hand, the enlarged letter
 * and the frosted background, over a keyboard docked at the bottom that shows each change as it
 * is made. That keyboard types nothing: its keys go nowhere and teach the keyboard nothing.
 */
internal class AppearanceSettingsActivity : SettingsPage(), KeyboardView.Listener {
    private lateinit var keys: KeyboardView
    private lateinit var dock: PreviewDock
    private lateinit var keysFrame: View
    private lateinit var toolbar: ToolbarSection
    private lateinit var tabs: LookTabs

    // Over the docked keys from choosing the emoji's size until anything else changes.
    private var emoji: EmojiPanel? = null

    // The photo this page was made with, and whether the page is about to be made again.
    // The theme whose photo is being picked anew: another may be worn by the time the picker closes.
    private var changing = 0
    // The photo being copied in: once worn, the page goes to where it is adjusted.
    private var awaited = 0
    // The view to keep in sight when the page is made again.
    private var revealNext = 0
    private var wornPicture: ThemePicture? = null
    private var shownPhoto: Int? = null
    private var remaking = false

    // The navigation bar's height, which the dock keeps clear of when its keys are hidden.
    private var barBottom = 0

    // Sideways or at large font sizes the keys would leave almost no room for the settings:
    // they start hidden there, and opening them holds only while the page is open.
    private var shownHere = false

    // Whether the sizes shown are those for the phone held sideways, whichever way it is held.
    private var sizesSideways = false
    private lateinit var turnedKeys: KeyboardView
    private lateinit var turnedFrame: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page(R.layout.activity_appearance_settings)
        markHeadings(R.id.colours_heading, R.id.tint_heading, R.id.sets_heading, R.id.themes_heading, R.id.toolbar_heading, R.id.way_heading, R.id.height_heading, R.id.both_ways_heading, R.id.width_heading, R.id.font_heading, R.id.label_heading, R.id.emoji_heading, R.id.raise_heading, R.id.one_hand_heading)

        changing = savedInstanceState?.getInt(CHANGING) ?: 0
        shownHere = savedInstanceState?.getInt(SHOWN_HERE) == resources.configuration.orientation
        // Turning the phone goes back to the sizes for the way it is held.
        val turned = savedInstanceState?.getInt(SIZES_TURNED) == resources.configuration.orientation
        sizesSideways = sideways() != turned
        awaited = savedInstanceState?.getInt(AWAITED) ?: 0
        val reveal = savedInstanceState?.getInt(REVEAL) ?: 0
        val hiddenTools = savedInstanceState == null && intent.getBooleanExtra(HIDDEN_TOOLS, false)
        // A picked photo is adjusted among the colours, wherever the page was left.
        val first = if (hiddenTools) LookTabs.Part.TOOLS else LookTabs.Part.COLOURS.takeIf { awaited != 0 && awaited == prefs.photo?.version }
        tabs = LookTabs(findViewById(R.id.scroll), savedInstanceState, first)
        dockedKeyboard()
        toolbar = ToolbarSection(this, prefs, keys, dock) {
            hideEmoji()
            if (keysFrame.visibility != View.VISIBLE) toggleDock()
        }
        colourChoices()
        tintChoices()
        setChoices()
        themeChoices()
        themeEditor()
        val showHeight = heightChoices()
        bindSwitch(R.id.row_digit_row, R.id.switch_digit_row, prefs.digitRow) { prefs.digitRow = it }
        widthChoices()
        fontChoices()
        bindSwitch(R.id.row_lotus_v, R.id.switch_lotus_v, prefs.lotusV) { prefs.lotusV = it }
        labelSlider()
        emojiSizeChoices()
        val showRaise = raiseSlider()
        val showHand = oneHandChoices()
        wayChoices {
            showHeight()
            showRaise()
        }
        tabs.onOpen = ::showDock
        // The blur needs Android 12; before it there is nothing to choose.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            glassChoices()
            if (prefs.photo != null || prefs.keyTint.glazed) {
                setRowEnabled(findViewById(R.id.row_glass), false)
                findViewById<TextView>(R.id.glass_note).setText(if (prefs.photo != null) R.string.glass_photo_note else R.string.glass_set_note)
            }
        } else {
            findViewById<View>(R.id.glass_card).visibility = View.GONE
            findViewById<View>(R.id.glass_note).visibility = View.GONE
        }
        // Sliders store every step and the keyboard's bar can move the keyboard or change the
        // one-handed side while this page is open: the docked keys follow all of it.
        listen {
            if (prefs.photo?.version != shownPhoto) remake()
            hideEmoji()
            showRaise()
            showHand(prefs.oneHand)
            showKeys()
            toolbar.show()
        }
        // After the first layout, which also brings back where the page was scrolled to.
        findViewById<View>(R.id.scroll).post {
            if (awaited != 0 && awaited == shownPhoto) {
                awaited = 0
                goToEditor()
            } else if (reveal != 0) {
                keepInSight(findViewById(reveal))
            } else if (hiddenTools) {
                goToHiddenTools()
            }
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        toolbar.touch(event) { super.dispatchTouchEvent(it) }

    /** The docked keyboard, at the size the real one takes under its bar. */
    private fun dockedKeyboard() {
        dock = findViewById(R.id.dock)
        keysFrame = findViewById(R.id.preview_keys)
        keys = KeyboardView(KeyContext.of(this, R.style.Theme_NgoSen, prefs.keyColours, prefs.keyTint), this).apply {
            reservedAbove = resources.getDimension(R.dimen.keyboard_bar)
            standIn = true
            // Only a picture to TalkBack; the side buttons next to it stay reachable.
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            // As the input method's keys: the bubble follows the finger until it lifts.
            onLift = true
        }
        findViewById<FrameLayout>(R.id.preview_keys).addView(keys)
        dock.keys = keys
        turnedKeys = KeyboardView(keys.context, this)
        turnedFrame = TurnedKeys(keys.context, turnedKeys)
        dock.addView(turnedFrame, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        oneHandSide()
        showKeys()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // The keys pad themselves for the navigation bar; with them hidden the strip must.
            val strip = findViewById<View>(R.id.preview_strip)
            val stripLeft = strip.paddingLeft
            val stripRight = strip.paddingRight
            dock.setOnApplyWindowInsetsListener { _, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val system = insets.getInsets(WindowInsets.Type.systemBars())
                // A cutout under the screen's bottom edge may reach deeper than the bar.
                barBottom = bars.bottom
                // Out over a side cutout, past the page's padding, as the keyboard's window runs
                // under it, so the keys come out as wide; they keep out of the cutout themselves.
                // Not over a side navigation bar, which the keyboard's window leaves alone.
                val left = (bars.left - system.left).coerceAtLeast(0)
                val right = (bars.right - system.right).coerceAtLeast(0)
                (dock.layoutParams as LinearLayout.LayoutParams).apply {
                    leftMargin = -left
                    rightMargin = -right
                }
                strip.setPadding(stripLeft + left, strip.paddingTop, stripRight + right, strip.paddingBottom)
                padDock()
                insets
            }
        }
        val strip = findViewById<View>(R.id.preview_strip)
        bindLinkView(strip, ::toggleDock)
        showDock()
    }

    private fun toggleDock() {
        val show = !dockShown()
        if (roomToPin()) prefs.previewShown = show
        shownHere = show && !roomToPin()
        showDock()
    }

    private fun dockShown() = shownHere || roomToPin() && prefs.previewShown

    private fun sideways() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    /** Whether the sizes shown are those for the way the phone is not held. */
    private fun sizesTurned() = sizesSideways != sideways()

    /** Upright at ordinary font sizes, open unless the user hid it there; elsewhere hidden until opened. */
    private fun showDock() {
        val open = dockShown()
        val turned = open && sizesTurned() && tabs.sizing
        turnedFrame.visibility = if (turned) View.VISIBLE else View.GONE
        val shown = open && !turned
        if (!shown) {
            keys.cancelTouches()
            hideEmoji()
        }
        keysFrame.visibility = if (shown) View.VISIBLE else View.GONE
        findViewById<View>(R.id.preview_bar).visibility = keysFrame.visibility
        findViewById<TextView>(R.id.preview_label)
            .setText(
                when {
                    !open -> R.string.preview_strip_hidden
                    !turned -> R.string.preview_strip
                    sizesSideways -> R.string.preview_strip_sideways
                    else -> R.string.preview_strip_upright
                },
            )
        findViewById<ImageView>(R.id.preview_arrow).rotation = if (open) 0f else 180f
        findViewById<View>(R.id.preview_strip).contentDescription =
            getString(if (open) R.string.preview_hide else R.string.preview_show)
        padDock()
    }

    /**
     * The switch-side and expand buttons beside one-handed keys, as the input method's frame
     * shows them; here too they change the setting.
     */
    private fun oneHandSide() {
        val ripple = TypedValue().also {
            theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true)
        }.resourceId
        val size = (SIDE_BUTTON_DP * resources.displayMetrics.density).roundToInt()
        fun button(icon: Int) = ImageButton(keys.context).apply {
            setImageResource(icon)
            setBackgroundResource(ripple)
            layoutParams = LinearLayout.LayoutParams(size, size)
        }
        val switch = button(R.drawable.ic_one_hand_side)
        val expand = button(R.drawable.ic_one_hand_expand).apply {
            contentDescription = getString(R.string.one_hand_expand)
            setOnClickListener { prefs.oneHand = KeyboardFit.Hand.BOTH }
        }
        // Switch on top, expand below, as on the keyboard.
        val side = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            addView(switch)
            addView(View(context), LinearLayout.LayoutParams(1, (SIDE_GAP_DP * resources.displayMetrics.density).roundToInt()))
            addView(expand)
        }
        findViewById<FrameLayout>(R.id.preview_keys).addView(side, FrameLayout.LayoutParams(0, 0))
        @SuppressLint("RtlHardcoded") // the keys keep to a physical side; so do the buttons
        fun place() {
            // What the keys do now: sideways or on a narrow screen they stay whole.
            val hand = keys.handNow()
            if (hand == KeyboardFit.Hand.BOTH || keys.height == 0) {
                side.visibility = View.GONE
                return
            }
            // In the blank on the far side from the keys, beside the keys only, not the bar's room below.
            val left = hand == KeyboardFit.Hand.RIGHT
            val sides = keys.keySides
            val lp = side.layoutParams as FrameLayout.LayoutParams
            lp.width = (if (left) sides.left else sides.right).roundToInt()
            lp.height = keys.height - keys.paddingBottom
            lp.gravity = if (left) Gravity.LEFT or Gravity.TOP else Gravity.RIGHT or Gravity.TOP
            side.layoutParams = lp
            side.visibility = View.VISIBLE
            switch.scaleX = if (left) 1f else -1f
            switch.contentDescription = getString(if (left) R.string.one_hand_to_left else R.string.one_hand_to_right)
            switch.setOnClickListener {
                prefs.oneHand = if (left) KeyboardFit.Hand.LEFT else KeyboardFit.Hand.RIGHT
            }
        }
        // The keys know their blank once laid out; placing the buttons lays out again, so after it.
        keys.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> side.post { place() } }
    }

    private fun padDock() {
        dock.setPadding(0, 0, 0, if (keysFrame.visibility == View.VISIBLE) 0 else barBottom)
    }

    /** The settings as the input method gives them to its keyboard, except the background: never frosted here. */
    private fun showKeys() {
        dress(keys, sideways())
        dress(turnedKeys, !sideways())
        KeyFeel.level = prefs.vibrateLevel
    }

    private fun dress(keys: KeyboardView, landscape: Boolean) {
        val tablet = landscape && if (landscape == sideways()) resources.tabletSideways() else resources.isTablet()
        keys.letters = prefs.method.letters(prefs.digitRow)
        keys.keyHeight = prefs.keyHeight(landscape)
        keys.holdMs = prefs.holdMs
        keys.holdSymbols = prefs.holdSymbols
        keys.labelPercent = prefs.labelPercent
        keys.lettering = Lettering.of(this, prefs.keyFont)
        keys.lotusV = prefs.lotusV
        keys.raiseDp = prefs.raiseDp(landscape)
        keys.hand = prefs.oneHand
        keys.split = prefs.split(KeyboardFit.splitAtFirst(resources.configuration.smallestScreenWidthDp), tablet)
        keys.sidewaysWidth = prefs.sidewaysWidth(tablet)
        keys.english = prefs.english
        keys.haptics = prefs.vibrate
        keys.previewEnabled = prefs.keyPreview
    }

    override fun onResume() {
        super.onResume()
        // Back from elsewhere, the keys start on the letters, as a new field would.
        keys.showLetters()
        showKeys()
        toolbar.resume()
    }

    override fun onPause() {
        // A finger still down when another screen comes up pressed nothing.
        keys.cancelTouches()
        toolbar.drop(keep = false)
        super.onPause()
    }

    // The docked keys only show; nothing they press goes anywhere.
    override fun onText(text: String, near: Touch) = Unit

    override fun onBackspace() = Unit

    override fun onEnter() = Unit

    override fun onSwitchLanguage() = Unit

    override fun onSwap(alt: String) = Unit

    /**
     * Five cells side by side, each at least 56dp tall; at large font sizes they stack, so a
     * label is never cut. The cell is its own radio button.
     */
    private fun heightChoices(): () -> Unit {
        stackWhenLarge(R.id.group_height)
        val cells = mapOf(
            KeyHeight.LOWEST to (R.id.height_lowest to R.string.height_lowest),
            KeyHeight.LOW to (R.id.height_low to R.string.height_low),
            KeyHeight.NORMAL to (R.id.height_normal to R.string.height_normal),
            KeyHeight.TALL to (R.id.height_tall to R.string.height_tall),
            KeyHeight.TALLEST to (R.id.height_tallest to R.string.height_tallest),
        )
        for ((height, ids) in cells) {
            cellText(ids.first, ids.second, if (height == KeyHeight.DEFAULT) R.string.height_default_summary else null)
        }
        val show = radioRows(cells.mapValues { (_, ids) -> ids.first to ids.first }, prefs.keyHeight(sizesSideways)) {
            prefs.setKeyHeight(sizesSideways, it)
        }
        return { show(prefs.keyHeight(sizesSideways)) }
    }

    /** Upright or sideways: which of the two the sizes below are for. [show] fills them in anew. */
    private fun wayChoices(show: () -> Unit) {
        stackWhenLarge(R.id.group_way)
        fun showWay() {
            show()
            findViewById<View>(R.id.sizes_upright).visibility = if (sizesSideways) View.GONE else View.VISIBLE
            findViewById<View>(R.id.sizes_sideways).visibility = if (sizesSideways) View.VISIBLE else View.GONE
            showDock()
        }
        radioRows(mapOf(false to (R.id.way_upright to R.id.way_upright), true to (R.id.way_sideways to R.id.way_sideways)), sizesSideways) {
            sizesSideways = it
            showWay()
        }
        showWay()
    }

    /** The docked keys take their colours as they are made, so the page is made again in place. */
    private fun colourChoices() {
        stackWhenLarge(R.id.group_colours)
        val cells = mapOf(
            KeyColours.PHONE to R.id.colours_phone,
            KeyColours.LIGHT to R.id.colours_light,
            KeyColours.DARK to R.id.colours_dark,
        )
        radioRows(cells.mapValues { (_, id) -> id to id }, prefs.keyColours) {
            if (it != prefs.keyColours) {
                prefs.keyColours = it
                remake()
            }
        }
        // A ready-made look has its own light, whatever was chosen for the plain colours.
        val fixed = prefs.theme == null && prefs.keyTint.glazed
        if (fixed) cells.values.forEach { setRowEnabled(findViewById(it), false) }
        showNote(findViewById(R.id.colours_note), if (fixed) R.string.colours_set_note else null)
    }

    /** The ready-made looks, each a corner of its own keyboard. */
    private fun setChoices() {
        val cells = mapOf(
            KeyTint.CELADON to R.id.set_celadon,
            KeyTint.COBALT to R.id.set_cobalt,
            KeyTint.EEL to R.id.set_eel,
        )
        for ((look, id) in cells) {
            val context = KeyContext.of(this, R.style.Theme_NgoSen, look.only ?: KeyColours.PHONE, look)
            val picture = KeyGlaze.of(context)?.let { GlazePicture(context, it) }
            findViewById<RadioButton>(id).setCompoundDrawablesRelativeWithIntrinsicBounds(null, picture, null, null)
        }
        val grid = findViewById<GridLayout>(R.id.group_sets)
        layGrid(grid, 3)
        val now = if (prefs.theme != null) null else prefs.keyTint.takeIf { it in cells }
        radioRows<KeyTint?>(cells.entries.associate { (look, id) -> look to (id to id) }, now, others = grid.childCount - cells.size) {
            if (it != null) prefs.wear(it)
            if (it != now) {
                // The note about light and dark comes in above and would push the tile away.
                revealNext = cells.getValue(it ?: return@radioRows)
                remake()
            }
        }
    }

    /** A small keyboard in each tint, light or dark as the plain keys are. */
    private fun tintChoices() {
        val grid = findViewById<GridLayout>(R.id.group_tint)
        val cells = linkedMapOf(
            KeyTint.JADE to R.id.tint_jade,
            KeyTint.LOTUS to R.id.tint_lotus,
            KeyTint.VIOLET to R.id.tint_violet,
            KeyTint.SEA to R.id.tint_sea,
            KeyTint.CLAY to R.id.tint_clay,
            KeyTint.GREY to R.id.tint_grey,
            KeyTint.PHONE to R.id.tint_phone,
        )
        // Android takes colours from the wallpaper from 12 on.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            grid.removeView(findViewById(R.id.tint_phone))
            cells.remove(KeyTint.PHONE)
        }
        for ((tint, id) in cells) {
            val picture = KeyContext.of(this, R.style.Theme_NgoSen, prefs.plainColours, tint).getDrawable(R.drawable.ic_tint)
            findViewById<RadioButton>(id).setCompoundDrawablesRelativeWithIntrinsicBounds(null, picture, null, null)
        }
        layGrid(grid, if (cells.size > 6) 4 else 3)
        val now = if (prefs.theme != null) null else prefs.keyTint.takeIf { it in cells }
        radioRows<KeyTint?>(cells.entries.associate { (tint, id) -> tint to (id to id) }, now) {
            if (it != null) prefs.wear(it)
            if (it != now) remake()
        }
    }

    /** Equal cells in rows of [across], or of two where they would come out too narrow. */
    private fun layGrid(grid: GridLayout, across: Int) {
        val columns = if (largeFont() || resources.configuration.screenWidthDp < 340) 2 else across
        // The grid shares its width among the columns in use: a short first row needs empty cells.
        while (grid.childCount < columns) grid.addView(Space(this))
        val gap = resources.getDimensionPixelSize(R.dimen.tint_gap)
        for (n in 0 until grid.childCount) {
            // An equal share of the row whatever the name's length.
            grid.getChildAt(n).layoutParams = GridLayout.LayoutParams(
                GridLayout.spec(n / columns, GridLayout.FILL), GridLayout.spec(n % columns, GridLayout.FILL, 1f),
            ).apply {
                width = 0
                setMargins(gap, gap, gap, gap)
            }
        }
    }

    /** The themes the user made, each a keyboard over its photo, and the tile that makes one more. */
    private fun themeChoices() {
        val grid = findViewById<GridLayout>(R.id.group_themes)
        val themes = prefs.themes
        val cells = linkedMapOf<Int, Int>()
        themes.forEachIndexed { n, theme ->
            val tile = layoutInflater.inflate(R.layout.tile_theme, grid, false) as RadioButton
            tile.id = View.generateViewId()
            tile.contentDescription = getString(R.string.theme_name, n + 1)
            val picture = ThemePicture(KeyContext.of(this, R.style.Theme_NgoSen, theme.colours, theme.tint), theme)
            tile.foreground = picture
            if (theme == prefs.theme) wornPicture = picture
            Photos.thumb(this, theme.photo) { picture.photo = it }
            grid.addView(tile, n)
            cells[theme.photo] = tile.id
        }
        layGrid(grid, THEMES_ACROSS)
        val full = themes.size >= OwnTheme.MOST
        val add = findViewById<View>(R.id.theme_add)
        setRowEnabled(add, !full)
        add.setOnClickListener { pickPhoto(ADD_PHOTO) }
        showNote(
            findViewById(R.id.themes_note),
            if (full) R.string.themes_full else if (themes.isEmpty()) R.string.themes_none else null,
        )
        if (cells.isEmpty()) return
        radioRows<Int?>(cells.entries.associate { (photo, id) -> photo to (id to id) }, prefs.theme?.photo, others = grid.childCount - cells.size) {
            if (it != null) prefs.wear(it)
        }
    }

    /** Android's own picker, which hands over one picture and needs no permission. */
    private fun pickPhoto(request: Int) {
        val open = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        val pick = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*") else open
        for (intent in listOf(pick, open)) {
            try {
                @Suppress("DEPRECATION") // its replacement is in androidx
                startActivityForResult(intent, request)
                return
            } catch (_: ActivityNotFoundException) {
                // The next one, if any.
            }
        }
        Toast.makeText(this, R.string.photo_no_picker, Toast.LENGTH_LONG).show()
    }

    @Deprecated("Its replacement is in androidx")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data
        if (requestCode !in ADD_PHOTO..CHANGE_PHOTO || resultCode != RESULT_OK || uri == null) return
        // The page may be gone or made again before the copy is ready: only the settings hear of it.
        val app = applicationContext
        val kept = Prefs(app)
        val version = kept.nextPhoto()
        val instead = if (requestCode == CHANGE_PHOTO) changing else 0
        awaited = version
        Photos.save(app, uri, version) { saved ->
            if (saved) kept.newPhoto(version, instead)
            else Toast.makeText(app, R.string.photo_unreadable, Toast.LENGTH_LONG).show()
            // The photo this one replaced, or this one when it came too late.
            Photos.clean(app, kept.themes.map { it.photo }.toSet(), version)
        }
    }

    /** What can be changed about the theme worn now, shown by the docked keys; nothing on a plain colour. */
    private fun themeEditor() {
        val card = findViewById<View>(R.id.photo_card)
        val first = prefs.theme
        shownPhoto = first?.photo
        card.visibility = if (first == null) View.GONE else View.VISIBLE
        if (first == null) return
        val place = findViewById<PhotoPlaceView>(R.id.photo_place)
        place.place(first.x, first.y, first.zoom)
        val bar = findViewById<View>(R.id.preview_bar)
        dock.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            if (v.width == 0) return@addOnLayoutChangeListener
            // Hidden, the keys are not laid out; the frame still takes the shape they would have.
            if (keysFrame.visibility != View.VISIBLE) {
                keys.measure(
                    View.MeasureSpec.makeMeasureSpec(v.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                )
            }
            place.shape = (bar.layoutParams.height + keys.measuredHeight).toFloat() / v.width
        }
        val zoomValue = findViewById<TextView>(R.id.zoom_value)
        val zoomSeek = findViewById<SeekBar>(R.id.zoom_seek)
        zoomSeek.max = ((PhotoFit.MOST_ZOOM - 1) * 100 / ZOOM_STEP).roundToInt()
        fun showZoom(zoom: Float) {
            zoomValue.text = getString(R.string.zoom_value, String.format(VIETNAMESE, "%.1f", zoom))
            zoomSeek.progress = ((zoom - 1) * 100 / ZOOM_STEP).roundToInt()
            showValue(zoomSeek, zoomValue.text, 100, ZOOM_STEP)
        }
        showZoom(first.zoom)
        // Nothing to enlarge until the photo is there.
        zoomSeek.isEnabled = false
        place.onPlace = { x, y, zoom ->
            prefs.editTheme { it.copy(x = x, y = y, zoom = zoom) }
            prefs.theme?.let { wornPicture?.theme = it }
            showZoom(zoom)
        }
        onSlide(zoomSeek) { place.zoomTo(1 + it * ZOOM_STEP / 100f) }
        val marks = mutableMapOf(
            KeyTint.JADE to R.id.mark_jade,
            KeyTint.LOTUS to R.id.mark_lotus,
            KeyTint.VIOLET to R.id.mark_violet,
            KeyTint.SEA to R.id.mark_sea,
            KeyTint.CLAY to R.id.mark_clay,
            KeyTint.GREY to R.id.mark_grey,
            KeyTint.PHONE to R.id.mark_phone,
        )
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            findViewById<View>(R.id.mark_phone).let { (it.parent as ViewGroup).removeView(it) }
            marks.remove(KeyTint.PHONE)
        }
        for ((tint, id) in marks) {
            findViewById<View>(id).background =
                KeyContext.of(this, R.style.Theme_NgoSen, first.colours, tint).getDrawable(R.drawable.bg_mark)
        }
        radioRows(marks.mapValues { (_, id) -> id to id }, first.tint) { tint ->
            if (tint != prefs.keyTint) {
                prefs.editTheme { it.copy(tint = tint) }
                if (keysFrame.visibility != View.VISIBLE) {
                    shownHere = true
                    revealNext = R.id.marks
                }
                remake()
            }
        }
        val seek = findViewById<SeekBar>(R.id.photo_seek)
        val value = findViewById<TextView>(R.id.photo_value)
        seek.max = 100 / COVER_STEP
        fun show(percent: Int) {
            value.text = getString(R.string.label_value, percent)
            showValue(seek, value.text, 0, COVER_STEP)
        }
        seek.progress = first.percent / COVER_STEP
        show(first.percent)
        onSlide(seek, { showEffect(seek) }) { progress ->
            prefs.editTheme { it.copy(percent = progress * COVER_STEP) }
            show(progress * COVER_STEP)
        }
        Photos.load(this, first.photo) { photo ->
            if (photo == null || isDestroyed) return@load
            place.photo = photo
            findViewById<View>(R.id.zoom_seek).isEnabled = true
            val show = {
                prefs.photo?.let { dock.photo = PhotoBoard(keys.context, photo, it, resources.getDimensionPixelSize(R.dimen.keyboard_bar)) }
            }
            show()
            listen { if (prefs.photo?.version == photo.version && prefs.photo != dock.photo?.look) show() }
        }
        findViewById<View>(R.id.photo_change).setOnClickListener {
            changing = first.photo
            pickPhoto(CHANGE_PHOTO)
        }
        findViewById<View>(R.id.photo_remove).setOnClickListener {
            val message = if (prefs.hasThemeBefore) R.string.theme_delete_message_before else R.string.theme_delete_message
            confirm(R.string.theme_delete_title, message, R.string.theme_delete_yes, R.string.backup_restore_no) {
                prefs.dropTheme()
                Photos.clean(this, prefs.themes.map { it.photo }.toSet(), first.photo)
            }
        }
    }

    /** Opens the folded keys while [control], whose effect shows only there, is in use; the choice to fold them stays. */
    private fun showEffect(control: View) {
        if (keysFrame.visibility == View.VISIBLE) return
        shownHere = true
        showDock()
        val scroll = findViewById<ScrollView>(R.id.scroll)
        scroll.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                v.removeOnLayoutChangeListener(this)
                v.post { keepInSight(control) }
            }
        })
    }

    private fun keepInSight(view: View) {
        val scroll = findViewById<ScrollView>(R.id.scroll)
        val r = Rect(0, 0, view.width, view.height)
        scroll.offsetDescendantRectToMyCoords(view, r)
        val hidden = r.bottom + scroll.paddingBottom - (scroll.scrollY + scroll.height)
        if (hidden > 0) scroll.scrollBy(0, hidden)
    }

    /** Goes to where the photo just picked is adjusted, with its row of tiles still above. */
    private fun goToEditor() {
        val scroll = findViewById<ScrollView>(R.id.scroll)
        val r = Rect()
        scroll.offsetDescendantRectToMyCoords(findViewById(R.id.photo_card), r)
        val row = findViewById<View>(R.id.theme_add).height + 2 * resources.getDimensionPixelSize(R.dimen.tint_gap)
        scroll.smoothScrollTo(0, (r.top - row - tabs.stripHeight).coerceAtLeast(0))
    }

    private fun goToHiddenTools() {
        val scroll = findViewById<ScrollView>(R.id.scroll)
        val r = Rect()
        scroll.offsetDescendantRectToMyCoords(findViewById(R.id.hidden_tools), r)
        // A third down, the heading is clear of the tabs.
        scroll.scrollTo(0, (r.top - scroll.height / 3).coerceAtLeast(0))
    }

    private fun remake() {
        if (remaking) return
        remaking = true
        recreate()
    }

    override fun onDestroy() {
        if (isFinishing) Photos.releaseThumbs()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(CHANGING, changing)
        tabs.save(outState)
        super.onSaveInstanceState(outState)
        // Opening the keys sideways holds only there, but outlives a change of their colours.
        if (sizesTurned()) outState.putInt(SIZES_TURNED, resources.configuration.orientation)
        if (isChangingConfigurations && shownHere) outState.putInt(SHOWN_HERE, resources.configuration.orientation)
        outState.putInt(AWAITED, awaited)
        outState.putInt(REVEAL, revealNext)
    }

    /** The five sideways widths, as the key height's cells; the narrowest is the default, on a tablet the widest. */
    private fun widthChoices() {
        val tablet = resources.isTablet()
        stackWhenLarge(R.id.group_width)
        val cells = mapOf(
            SidewaysWidth.NARROW to (R.id.width_narrow to R.string.width_narrow),
            SidewaysWidth.MEDIUM to (R.id.width_medium to R.string.width_medium),
            SidewaysWidth.WIDE to (R.id.width_wide to R.string.width_wide),
            SidewaysWidth.WIDER to (R.id.width_wider to R.string.width_wider),
            SidewaysWidth.WIDEST to (R.id.width_widest to R.string.width_widest),
        )
        for ((width, ids) in cells) {
            cellText(ids.first, ids.second, if (width == SidewaysWidth.default(tablet)) R.string.height_default_summary else null)
        }
        radioRows(cells.mapValues { (_, ids) -> ids.first to ids.first }, prefs.sidewaysWidth(tablet)) { prefs.setSidewaysWidth(tablet, it) }
    }

    /** Off, left or right, as the key height's cells; the keyboard's own buttons change it too. */
    private fun oneHandChoices(): (KeyboardFit.Hand) -> Unit {
        stackWhenLarge(R.id.group_one_hand)
        val cells = mapOf(
            KeyboardFit.Hand.BOTH to (R.id.one_hand_off to R.string.one_hand_off),
            KeyboardFit.Hand.LEFT to (R.id.one_hand_left to R.string.one_hand_left),
            KeyboardFit.Hand.RIGHT to (R.id.one_hand_right to R.string.one_hand_right),
        )
        for ((_, ids) in cells) findViewById<TextView>(ids.first).setText(ids.second)
        return radioRows(cells.mapValues { (_, ids) -> ids.first to ids.first }, prefs.oneHand) { prefs.oneHand = it }
    }

    /** Stores each step as the thumb moves, so the docked keys follow it. */
    private fun onSlide(seek: SeekBar, started: () -> Unit = {}, changed: (Int) -> Unit) {
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) changed(progress)
            }

            override fun onStartTrackingTouch(bar: SeekBar) = started()

            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
    }

    /** The translucent background and how dense it is, tried out over a made-up app under the docked keys. */
    private fun glassChoices() {
        val card = findViewById<View>(R.id.glass_slider)
        val value = findViewById<TextView>(R.id.glass_value)
        val seek = findViewById<SeekBar>(R.id.glass_seek)
        val possible = prefs.photo == null && !prefs.keyTint.glazed
        seek.isSaveEnabled = false
        seek.max = 100 / GLASS_STEP
        // Off for as long as the phone blurs nothing: the keyboard is solid then.
        val blurs = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            getSystemService(WindowManager::class.java).isCrossWindowBlurEnabled
        fun show() {
            val on = possible && prefs.glass
            card.visibility = if (on) View.VISIBLE else View.GONE
            val percent = prefs.glassPercent ?: GlassTint.usual(keys.context)
            value.text = getString(R.string.label_value, percent)
            showValue(seek, value.text, 0, GLASS_STEP)
            dock.sample = if (on && blurs) GlassSample(keys.context, KeyContext.dark(this), prefs.glassPercent) else null
        }
        fun refresh() {
            seek.progress = ((prefs.glassPercent ?: GlassTint.usual(keys.context)).toFloat() / GLASS_STEP).roundToInt()
            show()
        }
        refresh()
        bindSwitch(R.id.row_glass, R.id.switch_glass, prefs.glass) {
            prefs.glass = it
            show()
        }
        onSlide(seek, { showEffect(seek) }) { progress ->
            prefs.glassPercent = progress * GLASS_STEP
            show()
        }
        findViewById<View>(R.id.glass_reset).setOnClickListener {
            prefs.glassPercent = null
            refresh()
        }
    }

    /** Each cell shows letters in its font over the name, which stays in the phone's. */
    private fun fontChoices() {
        stackWhenLarge(R.id.group_font)
        val cells = mapOf(
            KeyFont.PHONE to R.id.font_phone,
            KeyFont.ROUND to R.id.font_round,
            KeyFont.BOLD to R.id.font_bold,
            KeyFont.SERIF to R.id.font_serif,
            KeyFont.HAND to R.id.font_hand,
        )
        for ((font, id) in cells) {
            val sample = LetteringSample(Lettering.of(this, font), getColor(R.color.on_surface), resources.displayMetrics.density)
            findViewById<TextView>(id).setCompoundDrawablesWithIntrinsicBounds(null, sample, null, null)
        }
        radioRows(cells.mapValues { (_, id) -> id to id }, prefs.keyFont) { prefs.keyFont = it }
    }

    private fun labelSlider() {
        val value = findViewById<TextView>(R.id.label_value)
        val seek = findViewById<SeekBar>(R.id.label_seek)
        // The stored setting is the truth; a thumb restored from before a rotation is not.
        seek.isSaveEnabled = false
        seek.max = (LabelSize.MAX_PERCENT - LabelSize.MIN_PERCENT) / LabelSize.STEP_PERCENT
        fun show(percent: Int) {
            value.text = getString(R.string.label_value, percent)
            showValue(seek, value.text, LabelSize.MIN_PERCENT, LabelSize.STEP_PERCENT)
        }
        fun refresh() = prefs.labelPercent.let {
            seek.progress = (it - LabelSize.MIN_PERCENT) / LabelSize.STEP_PERCENT
            show(it)
        }
        refresh()
        onSlide(seek) { progress ->
            val percent = LabelSize.MIN_PERCENT + progress * LabelSize.STEP_PERCENT
            prefs.labelPercent = percent
            show(percent)
        }
        findViewById<View>(R.id.label_reset).setOnClickListener {
            prefs.labelPercent = LabelSize.DEFAULT_PERCENT
            refresh()
        }
    }

    /** Each cell shows an emoji as large as the panel draws it; the docked keyboard shows the panel. */
    private fun emojiSizeChoices() {
        stackWhenLarge(R.id.group_emoji)
        val cells = mapOf(
            EmojiSize.NORMAL to (R.id.emoji_normal to R.string.emoji_size_normal),
            EmojiSize.LARGE to (R.id.emoji_large to R.string.emoji_size_large),
            EmojiSize.LARGEST to (R.id.emoji_largest to R.string.emoji_size_largest),
        )
        for ((size, ids) in cells) {
            val text = SpannableStringBuilder(SAMPLE_EMOJI)
            // dp, as in the panel, whatever the system's font size.
            text.setSpan(AbsoluteSizeSpan(size.glyphDp.roundToInt(), true), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            findViewById<TextView>(ids.first).text = text.append('\n').append(getString(ids.second))
        }
        radioRows(cells.mapValues { (_, ids) -> ids.first to ids.first }, prefs.emojiSize) {
            // Storing it hides the panel, as any change does.
            prefs.emojiSize = it
            showEmoji()
        }
    }

    /** The emoji panel in the docked keys' place, as on the keyboard; what is picked goes nowhere. */
    private fun showEmoji() {
        if (keysFrame.visibility != View.VISIBLE) return
        val bar = findViewById<FrameLayout>(R.id.preview_bar)
        val panel = emoji ?: EmojiPanel(keys.context, object : EmojiPanel.Listener {
            override fun onEmoji(text: String) = Unit
            override fun onLetters() = hideEmoji()
            override fun onBackspace() = Unit
            override fun onSearch() = Unit
        }).also {
            it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            it.list = EmojiStore.load(this)
            it.recents = EmojiStore.recents(this).list
            (keysFrame as FrameLayout).addView(it, FrameLayout.LayoutParams(0, 0))
            bar.addView(it.tabBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            emoji = it
        }
        keys.cancelTouches()
        val sides = keys.sidesFor(dock.width)
        val width = dock.width - sides.left - sides.right
        for (view in listOf(panel, panel.tabBar)) {
            (view.layoutParams as FrameLayout.LayoutParams).apply {
                leftMargin = sides.left.roundToInt()
                rightMargin = sides.right.roundToInt()
            }
        }
        panel.layoutParams.width = width.roundToInt()
        panel.layoutParams.height = keys.height
        panel.setPadding(0, 0, 0, keys.paddingBottom + keys.raiseFor().roundToInt())
        panel.fitKeys(keys.rowFor().roundToInt(), (width * EmojiPanel.SIDE_KEY_SHARE).roundToInt())
        panel.haptics = prefs.vibrate
        panel.size = prefs.emojiSize
        // The keys hold the dock's height, and leave their background to show behind the panel.
        keys.visibility = View.INVISIBLE
        keysFrame.background = bar.background
        toolbar.covered = true
        findViewById<TextView>(R.id.preview_label).setText(R.string.preview_strip_emoji)
        panel.visibility = View.VISIBLE
        panel.tabBar.visibility = View.VISIBLE
        panel.show(EmojiTab.SMILEYS)
    }

    private fun hideEmoji() {
        val panel = emoji?.takeIf { it.visibility == View.VISIBLE } ?: return
        panel.stopRepeat()
        panel.visibility = View.GONE
        panel.tabBar.visibility = View.GONE
        toolbar.covered = false
        if (keysFrame.visibility == View.VISIBLE) findViewById<TextView>(R.id.preview_label).setText(R.string.preview_strip)
        keysFrame.background = null
        keys.visibility = View.VISIBLE
    }

    /** The lift for the way chosen above; the other keeps its own value. */
    private fun raiseSlider(): () -> Unit {
        val value = findViewById<TextView>(R.id.raise_value)
        val seek = findViewById<SeekBar>(R.id.raise_seek)
        // Each way keeps its own raise: the thumb restored from the other one is wrong.
        seek.isSaveEnabled = false
        seek.max = KeyboardFit.raiseLevel(KeyboardFit.MAX_RAISE_DP)
        fun show(dp: Int) {
            value.text = getString(R.string.raise_value, KeyboardFit.raiseLevel(dp))
            // The bar counts in levels already.
            showValue(seek, value.text, 0, 1)
        }
        fun refresh() = prefs.raiseDp(sizesSideways).let { seek.progress = KeyboardFit.raiseLevel(it); show(it) }
        refresh()
        onSlide(seek) { progress ->
            val dp = progress * KeyboardFit.RAISE_STEP_DP
            prefs.setRaiseDp(sizesSideways, dp)
            show(dp)
        }
        findViewById<View>(R.id.raise_reset).setOnClickListener {
            prefs.setRaiseDp(sizesSideways, KeyboardFit.defaultRaiseDp(sizesSideways))
            refresh()
        }
        return ::refresh
    }


    companion object {
        /** Extra: opens the page at the tools hidden from the grid. */
        internal const val HIDDEN_TOOLS = "hidden_tools"

        private const val SAMPLE_EMOJI = "😊"
        private const val CHANGING = "changing"
        private const val AWAITED = "awaited"
        private const val SIZES_TURNED = "sizes_turned"
        private const val REVEAL = "reveal"
        private const val ADD_PHOTO = 1
        private const val CHANGE_PHOTO = 2
        private const val THEMES_ACROSS = 4
        private const val GLASS_STEP = 5
        private const val ZOOM_STEP = 10
        private val VIETNAMESE: Locale = Locale.forLanguageTag("vi")
        private const val COVER_STEP = 5
        private const val SHOWN_HERE = "shown_here"
        private const val SIDE_BUTTON_DP = 48
        private const val SIDE_GAP_DP = 16
    }
}
