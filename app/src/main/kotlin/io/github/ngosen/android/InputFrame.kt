package io.github.ngosen.android

import android.annotation.SuppressLint
import android.content.ClipDescription
import android.content.Context
import android.content.res.Configuration
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import io.github.ngosen.keyboard.ClipHistory
import io.github.ngosen.keyboard.Composer
import io.github.ngosen.keyboard.EmojiList
import io.github.ngosen.keyboard.EmojiPicks
import io.github.ngosen.keyboard.EmojiRecents
import io.github.ngosen.keyboard.EmojiTab
import io.github.ngosen.keyboard.EmojiWord
import io.github.ngosen.keyboard.KeyLabels
import io.github.ngosen.keyboard.KeyboardFit
import io.github.ngosen.keyboard.Method
import io.github.ngosen.keyboard.StripFit
import io.github.ngosen.keyboard.StripShape
import io.github.ngosen.keyboard.TAKE_BACK
import io.github.ngosen.keyboard.ToolColumn
import io.github.ngosen.keyboard.ToolGrid
import io.github.ngosen.keyboard.Toolbar
import io.github.ngosen.keyboard.Toolbar.Tool
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The input view: a top bar above the keys. The bar
 * is made of real views so TalkBack reaches its buttons; the keys stay one Canvas view. Word
 * suggestions take the bar's place while there are any, so the keyboard does not grow for them.
 * The clipboard history takes the keys' place, at their height, so the app below stays put.
 */
@SuppressLint("ViewConstructor")
class InputFrame(
    context: Context,
    val keyboard: KeyboardView,
    private val actions: Actions,
) : FrameLayout(context) {

    interface Actions {
        fun onOpenSettings()

        /** The settings' appearance page. */
        fun onOpenAppearance()

        /** What the text editing panel can do now, as it opens. */
        fun onEditOpened(): EditCan

        /**
         * One step from the panel's arrows, taking the selection along when [select]. A held arrow
         * sends more until [onEditMoved].
         */
        fun onEditMove(columns: Int, lines: Int, select: Boolean)
        fun onEditMoved()

        /** To the start or the end of the text. */
        fun onEditJump(end: Boolean, select: Boolean)

        /** Copy, cut, paste or select all: one of Android's own menu ids. */
        fun onEditMenu(id: Int)

        /** Takes back the app's last change to the text, or with [redo] makes it again. */
        fun onUndo(redo: Boolean)

        /** The bar's buttons were dragged into this order. */
        fun onToolsChosen(tools: List<Tool>)

        /** To the list of the tools hidden from the grid. */
        fun onOpenHiddenTools()

        /** The grid's tools were put in another order, or one was hidden or shown again. */
        fun onToolGrid(grid: ToolGrid)

        /** To the typing method used before this one. */
        fun onSwitchMethod()

        /** In BiAn: [word], one the next key would end, was tapped. */
        fun onEndWord(word: String)
        fun onHide()

        /** The microphone button: dictation in the bar, or the phone's voice keyboard. */
        fun onVoice()

        /** The dictation bar's long button: stops, goes on, or does what is missing. */
        fun onVoiceMain()

        /** The dictation bar's question mark. */
        fun onVoiceQuestionMark()

        /** The dictation bar's cross. */
        fun onVoiceClose()
        fun onPick(word: String)
        fun onTakeBack(fix: Composer.Fix)
        fun onTakeOffer(offer: Composer.Offer)

        /** Writes [text], from the clipboard history, into the field. */
        fun onPaste(text: String)

        /** Hands [picture], from the clipboard history, to the app. False when the app refused it. */
        fun onPastePicture(picture: ClipHistory.Picture): Boolean

        /** The user answered whether the clipboard history keeps pictures too. */
        fun onKeepPictures(keep: Boolean)

        /** Writes [emoji], picked in the emoji panel, into the field. */
        fun onEmoji(emoji: String)

        /** Backspace, from the emoji panel. */
        fun onBackspace()

        /**
         * The emoji offered in the strip for [word] was tapped: in place of the word while it is
         * still being typed, else after it. False when it was not written, the text having moved on.
         */
        fun onEmojiOffer(emoji: String, word: EmojiWord): Boolean

        /** The emoji search opened: the keys now type into it, from empty. */
        fun onSearchStarted()

        /** The search's text was cleared. */
        fun onSearchCleared()

        /** The search closed: the keys type into the field again. */
        fun onSearchEnded()

        /** Whether Back should come to [back] first: while selecting a copy or adjusting the raise. */
        fun onBackWanted(wanted: Boolean)

        /** The toolbar's one-hand button: the keys to the side last used, or back across the width. */
        fun onOneHandToggle()

        /** The keys go to [hand]'s side, or back across the whole width, from the buttons beside them. */
        fun onOneHand(hand: KeyboardFit.Hand)

        /** The keyboard comes off the screen's edge as a small board, or goes back to it. */
        fun onFloatToggle()

        /** The keys part in two halves, or come back together. */
        fun onSplitToggle()

        /** Key sounds or vibration, whichever [tool] is, on or off; returns why the phone keeps it from being felt, if it does. */
        fun onFeelToggle(tool: Tool): Int?

        /** The phone's list of keyboards, from a floating board. */
        fun onSwitchKeyboard()
    }

    private val density = resources.displayMetrics.density
    private val barHeight = (BAR_DP * density).roundToInt()

    /**
     * Transparent band above the bar, so a top-row bubble can rise as high as the others. The
     * service reports it as outside the keyboard: the app keeps its size and its touches.
     */
    val headroom = run {
        // Sideways a short screen has no height to spare: the grid comes down over its key there.
        val sideways = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        ((if (sideways) HEADROOM_SIDEWAYS_DP else HEADROOM_DP) * density).roundToInt()
    }
    private val backgroundPaint = Paint().apply { color = context.getColor(R.color.keyboard_bg) }
    private val glassPaint = Paint()

    /** How much of the board's colour lies over the blur, in percent; null for the design's own. */
    var glassPercent: Int? = null
        set(value) {
            field = value
            glassPaint.color = GlassTint.over(context, value)
            invalidate()
        }

    init {
        glassPercent = null
    }

    /**
     * Over a blur of the app: the tint is see-through and so are the keys. The clipboard and
     * emoji panels and the emoji search stay solid: their accent and muted text would fall short of 4.5:1 over glass.
     */
    var glass = false
        set(value) {
            if (field == value) return
            field = value
            keyboard.glass = value || photo != null
            invalidate()
        }

    /** The user's photo behind the bar and the keys, which are as see-through as over glass; the same panels stay solid. */
    internal var photo: PhotoBoard? = null
        set(value) {
            if (field === value) return
            field = value
            keyboard.glass = glass || value != null
            invalidate()
        }

    /** The row under a floating board's keys. */
    val floatStrip = FloatStrip(context, { actions.onFloatToggle() }, { actions.onSwitchKeyboard() }, { actions.onHide() }).apply { visibility = GONE }

    /** A floating board's height besides its rows, in px. */
    val floatExtra get() = 2 * barHeight

    /** Whether this is a small board away from the screen's edges: see [FloatHost]. */
    var floating = false
        set(value) {
            if (field == value) return
            lifted = false
            field = value
            keyboard.floating = value
            floatStrip.visibility = if (value) VISIBLE else GONE
            column.outlineProvider = if (value) round(0) else ViewOutlineProvider.BACKGROUND
            column.clipToOutline = value
            // The shadow is this view's own, so that it falls behind what this view draws.
            outlineProvider = if (value) round(headroom) else ViewOutlineProvider.BACKGROUND
            elevation = if (value) 8 * density else 0f
            clipChildren = !value
            requestLayout()
            invalidate()
        }
    private val corner = FLOAT_CORNER_DP * density
    private fun round(top: Int) = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, top, view.width, view.height, corner)
    }

    // Dark boards have no shadow to be seen by.
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
        color = context.getColor(R.color.bar_icon)
        alpha = 0x50
    }
    private val boardPath = Path()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        boardPath.rewind()
        boardPath.addRoundRect(0f, headroom.toFloat(), w.toFloat(), h.toFloat(), corner, corner, Path.Direction.CW)
    }

    private val textColor = context.getColor(R.color.key_text)
    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private lateinit var toolbar: ToolRow
    private lateinit var strip: View
    private lateinit var selectBar: View
    private lateinit var clipButton: ImageButton
    private lateinit var gridButton: ImageButton
    private lateinit var bars: View

    // The smiley at the right end of the toolbar, the word strip and the paste offer: one tap
    // opens the emoji panel from any of them, where Laban's users reach for it.
    private val emojiButtons = mutableListOf<View>()
    private lateinit var pinAction: Button
    private lateinit var offerRow: View
    private lateinit var offerChip: TextView

    /** The places for words, left to right, as many as the fullest [StripShape] has. */
    private val cells = List(StripShape.entries.maxOf { it.words(false).size }) { WordCell(context) }
    private lateinit var wordRow: WordRow
    private lateinit var endRow: EndRow
    private var endWords = emptyList<String>()

    /** In BiAn, the words the next key would end, shown where the suggestions are; empty for none. */
    fun showEnds(words: List<String>) {
        if (words == endWords) return
        endWords = words
        endRow.show(words)
        showSuggestions(shownSuggestions)
    }

    /** Beside the best word after the keyboard changed one: the word as typed, to take it back. */
    private val takeBack = TakeBack(context)

    // Says what changed to TalkBack: a live region, as announcements are deprecated.
    private val announcer = TextView(context).apply {
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        setTextColor(android.graphics.Color.TRANSPARENT)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, 1f)
    }

    /** Whether a tap on a suggestion vibrates, as a key does. */
    var haptics = true

    private var shownSuggestions = emptyList<String>()

    /** The copies offered in the clipboard panel; set by the service. */
    var clips: ClipHistory? = null

    /**
     * Whether the clipboard button shows: not with the history off, in a password field or on
     * the lock screen, where whoever holds the phone could read what was copied.
     */
    var clipsAllowed = false
        set(value) {
            field = value
            requestLayout() // which shows its button if it fits
            if (!value) closeClips()
            refreshOffer()
        }

    /** Whether undo and redo show: not over a password, nor where the keys may mean something else. */
    var undoAllowed = false
        set(value) {
            field = value
            requestLayout()
        }

    /** Whether the microphone button shows: where the field and the phone have voice typing. */
    var voiceAllowed = false
        set(value) {
            field = value
            requestLayout() // which shows it if it fits
        }

    private val voiceBar = VoiceBar(context, object : VoiceBar.Listener {
        override fun onMain() = tapped { actions.onVoiceMain() }
        override fun onQuestionMark() = tapped { actions.onVoiceQuestionMark() }
        override fun onClose() = tapped { actions.onVoiceClose() }

        private fun tapped(act: () -> Unit) {
            if (haptics) KeyFeel.tap(this@InputFrame)
            act()
        }
    }).apply { visibility = GONE }

    /** Shows dictation's [state] in the bar's place, or the bar again when null. */
    internal fun showVoice(state: Dictation.State?) {
        if (state != null) closeTools()
        voiceBar.visibility = if (state == null) GONE else VISIBLE
        state?.let(voiceBar::show)
        showSuggestions(shownSuggestions)
    }

    /** How loud the voice being heard is, 0 to 1. */
    fun voiceLevel(level: Float) = voiceBar.level(level)

    // What the last delete took, while the undo bar offers it back.
    private var removed: ClipHistory.Removed? = null

    private val clipPanel: ClipPanel = ClipPanel(context, object : ClipPanel.Listener {
        override fun onPaste(clip: ClipHistory.Clip) {
            val history = clips ?: return
            // The panel may have stayed open past the copy's hour: it is gone, not pasted.
            if ((history.clips + history.pinned).none { it === clip }) {
                showClips()
                return
            }
            // Refused, the picture stays in sight, for the user to see what was not pasted.
            if (paste(clip)) closeClips()
        }

        override fun onPasteNumber(clip: ClipHistory.Clip, number: String) {
            val history = clips ?: return
            if ((history.clips + history.pinned).none { it === clip }) {
                showClips()
                return
            }
            pasteNumber(clip, number)
            closeClips()
        }

        override fun onSelected(clip: ClipHistory.Clip?) {
            if (clip != null) say(context.getString(R.string.clips_selected))
            actions.onBackWanted(clip != null)
            showPinAction(clip)
            showSuggestions(shownSuggestions)
        }

        override fun onPin(clip: ClipHistory.Clip) = togglePin(clip)

        override fun onDelete(clip: ClipHistory.Clip) {
            clips?.let { offerUndo(it.remove(clip)) }
        }

        override fun onClearAll() {
            // One still being read would come back after.
            ClipPictures.cancel()
            clips?.let { offerUndo(it.clear()) }
        }

        override fun onUndo() {
            val history = clips ?: return
            removed?.let(history::undo)
            removed = null
            clipPanel.hideUndo()
            showClips()
            say(context.getString(R.string.clips_undone))
        }

        override fun onUndoGone() {
            removed = null
            clips?.settle()
        }

        override fun onKeepPictures(keep: Boolean) {
            actions.onKeepPictures(keep)
            showClips()
        }
    }).apply { visibility = GONE }

    /** Whether the clipboard panel is showing in place of the keys. */
    val clipsOpen get() = clipPanel.visibility == VISIBLE

    // The emoji used lately, kept apart from the settings, whose listeners reload the keyboard.
    private val emojiStore = context.getSharedPreferences(EmojiStore.NAME, Context.MODE_PRIVATE)
    private var recents: EmojiRecents? = null

    private val emojiPanel: EmojiPanel = EmojiPanel(context, object : EmojiPanel.Listener {
        override fun onEmoji(text: String) = pickEmoji(text)

        override fun onLetters() = closeEmoji()

        override fun onBackspace() = actions.onBackspace()

        override fun onSearch() = openSearch()
    }).apply { visibility = GONE }

    private val searchBar = EmojiSearchBar(context, object : EmojiSearchBar.Listener {
        override fun onBack() = backToPanel()

        override fun onClear() = actions.onSearchCleared()

        override fun onEmoji(text: String) = pickEmoji(text)
    }).apply { visibility = GONE }

    /** Whether the keys type into the emoji search, whose row is in the bar's place. */
    var emojiSearching = false
        private set

    private fun pickEmoji(text: String) {
        actions.onEmoji(text)
        remember(text)
    }

    // A pick counts as used lately; from the strip, also as [word]'s emoji next time.
    private fun remember(text: String, word: String? = null) {
        if (!emojiRemembers) return
        val r = recents ?: EmojiRecents(emojiStore.getString(EmojiStore.RECENT, null)).also { recents = it }
        r.use(text)
        val edit = emojiStore.edit().putString(EmojiStore.RECENT, r.encode())
        // A typed word is kept as the learned words are: not with learning off.
        if (word != null && emojiLearnsWords) {
            val encoded = picks().apply { use(word, text) }.encode()
            edit.putString(EmojiStore.PICKS, encoded)
            picksFrom = encoded
        }
        edit.apply()
        // What is under the finger stays as it is; the Recent tab shows the new order next time.
        if (emojiSearching || emojiPanel.tab != EmojiTab.RECENT) emojiPanel.recents = r.list
    }

    // The picks as last read, and the stored text they were read from: the settings screen may
    // have forgotten them since, so the store is checked (by identity, cheaply) on each use.
    private var emojiPicks: EmojiPicks? = null
    private var picksFrom: String? = null

    private fun picks(): EmojiPicks {
        val stored = emojiStore.getString(EmojiStore.PICKS, null)
        val cached = emojiPicks
        if (cached != null && stored === picksFrom) return cached
        picksFrom = stored
        return EmojiPicks(stored).also { emojiPicks = it }
    }

    /** Whether the strip offers an emoji for the word typed: the setting, where suggestions are. */
    var emojiSuggesting = false
        set(value) {
            field = value
            if (!value) emojiFor(null)
        }

    /** Whether the emoji picked for a typed word is kept for it: where words are learned. */
    var emojiLearnsWords = false

    // The emoji the strip offers now, and the word it is for.
    private var offeredEmoji: String? = null
    private var offeredWord: EmojiWord? = null
    private var emojiUnreadable = false
    private var emojiLoading = false
    private var askedWord: EmojiWord? = null

    private val offerDivider = divider().apply { visibility = GONE }

    // The touch listener only notes the offer; the click, TalkBack's included, writes it.
    @SuppressLint("ClickableViewAccessibility")
    private val emojiOffer = TextView(context).apply {
        // dp, not sp, as in the panel: a larger system font must not crowd the row.
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 24f)
        gravity = Gravity.CENTER
        includeFontPadding = false
        val rippled = TypedValue().also {
            context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true)
        }
        setBackgroundResource(rippled.resourceId)
        visibility = GONE
        // The offer the finger went down on, as word cells do: a key typed meanwhile changes it.
        setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.tag = offeredEmoji?.let { it to offeredWord }
                // No click follows: a later TalkBack click must not be judged by this press.
                MotionEvent.ACTION_CANCEL -> v.tag = null
                MotionEvent.ACTION_UP -> if (!v.isPressed) v.tag = null
            }
            false
        }
        setOnClickListener {
            val pressed = it.tag
            it.tag = null
            // Hidden since the finger went down (tools, a new field): nothing is written.
            if (!it.isShown) return@setOnClickListener
            val emoji = offeredEmoji ?: return@setOnClickListener
            val word = offeredWord ?: return@setOnClickListener
            // No press noted: a click from TalkBack, on what it reads now.
            if (pressed != null && pressed != (emoji to word)) return@setOnClickListener
            if (haptics) KeyFeel.tap(it)
            if (actions.onEmojiOffer(emoji, word)) remember(emoji, word.word)
        }
    }

    /**
     * Offers in the strip the emoji for [word], the word typed or just ended, if there is one:
     * the one picked for it last, else the list's. Null offers none.
     */
    fun emojiFor(word: EmojiWord?) {
        askedWord = word
        val emoji = word?.takeIf { emojiSuggesting && emojiAllowed }?.let { w ->
            val list = emojiList() ?: return@let null
            val picked = if (emojiRemembers) picks().of(w.word) else null
            (picked ?: list.suggest(w.word)?.text)?.takeIf { emojiPanel.canDraw(it) }
        }
        val forWord = if (emoji != null) word else null
        if (emoji == offeredEmoji && forWord == offeredWord) return
        offeredEmoji = emoji
        offeredWord = forWord
        emojiOffer.text = emoji
        emojiOffer.contentDescription = emoji?.let {
            val name = emojiPanel.list?.find(it)?.name?.ifEmpty { null } ?: it
            context.getString(if (forWord?.typing == true) R.string.emoji_offer_swap else R.string.emoji_offer_add, name)
        }
        val shown = if (emoji != null) VISIBLE else GONE
        emojiOffer.visibility = shown
        offerDivider.visibility = shown
        showSuggestions(shownSuggestions)
    }

    // The list, or null while it is read off the main thread: parsing it on the first key would
    // hold that key back. The word asked for meanwhile is offered once it is read.
    private fun emojiList(): EmojiList? {
        emojiPanel.list?.let { return it }
        if (emojiUnreadable || emojiLoading) return null
        emojiLoading = true
        Thread {
            // Built here too: the first lookup indexes every name.
            val list = EmojiStore.load(context)?.also { it.suggest("a") }
            post {
                emojiLoading = false
                if (emojiPanel.list == null) {
                    emojiPanel.list = list
                    emojiUnreadable = list == null
                }
                emojiFor(askedWord)
            }
        }.apply { name = "emoji-list" }.start()
        return null
    }

    var emojiSize by emojiPanel::size

    /** Whether the emoji panel is showing in place of the keys. */
    val emojiOpen get() = emojiPanel.visibility == VISIBLE

    /** Whether the smiley shows: not in a password field, where an emoji could lock the user out. */
    var emojiAllowed = false
        set(value) {
            field = value
            for (b in emojiButtons) b.visibility = if (value) VISIBLE else GONE
            if (!value) {
                closeEmoji()
                emojiFor(null)
            }
        }

    /**
     * Whether the emoji used lately are shown and kept: not on the lock screen or where the field
     * asks for no learning.
     */
    var emojiRemembers = false

    private val toolsPanel = ToolsPanel(context) { actions.onOpenHiddenTools() }.apply { visibility = GONE }

    private val editPanel = EditPanel(context, object : EditPanel.Listener {
        override fun onMove(columns: Int, lines: Int, select: Boolean) = actions.onEditMove(columns, lines, select)
        override fun onMoved() = actions.onEditMoved()
        override fun onJump(end: Boolean, select: Boolean) = actions.onEditJump(end, select)
        override fun onMenu(id: Int) = actions.onEditMenu(id)
        override fun onBackspace() = actions.onBackspace()
    }).apply { visibility = GONE }

    /** Whether the grid of tools, or the text editing panel opened from it, is in place of the keys. */
    val toolsOpen get() = toolsPanel.visibility == VISIBLE || editPanel.visibility == VISIBLE

    /** Whether the field has text selected, for the editing panel's Copy and Cut. */
    fun selectionChanged(selected: Boolean) {
        editPanel.textSelected = selected
    }

    // Switch side and expand, in the blank beside keys kept to one side: the switch on top, as asked
    // after trying it, and expand below, nearer the thumb resting low.
    private lateinit var oneHandButton: ImageButton
    private val expandButton = sideButton(R.drawable.ic_one_hand_expand, R.string.one_hand_expand)
    private val switchButton = sideButton(R.drawable.ic_one_hand_side, R.string.one_hand_to_left)
    private val oneHandButtons = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        visibility = GONE
        addView(switchButton)
        addView(View(context), LinearLayout.LayoutParams(1, dp(ONE_HAND_GAP_DP)))
        addView(expandButton)
    }

    // Sideways, with room beside the keys, the toolbar's buttons move into the blanks there, near
    // the thumbs: the grid, clipboard and voice left, the rest right. The bar above keeps the suggestions.
    private val leftTools = toolColumn()
    private val rightTools = toolColumn()
    private lateinit var tools: Map<Tool, View>

    // Which of the tools the field and the phone allow now, and which fit in the bar.
    private var toolsWanted = emptyList<Tool>()
    private var toolsFit = emptySet<Tool>()
    private var oneHandFits = false
    private var splitFits = false
    private var barRoomDp = 0f
    private var barOneHanded = false

    // The buttons to show with [chosen] as the choice, in order, whether or not they all fit.
    private fun wanted(chosen: List<Tool>) = Toolbar.order(chosen).filter {
        when (it) {
            Tool.GRID -> true
            Tool.EMOJI -> emojiAllowed
            // A floating board has one of its own.
            Tool.HIDE -> it in chosen || !(keyboard.systemHides || floating)
            Tool.CLIPS -> it in chosen && clipsAllowed
            Tool.VOICE -> it in chosen && voiceAllowed
            Tool.UNDO, Tool.REDO -> it in chosen && undoAllowed
            Tool.ONE_HAND -> it in chosen && oneHandFits
            Tool.SPLIT -> it in chosen && splitFits
            else -> it in chosen
        }
    }

    private fun fitting(chosen: List<Tool>) = Toolbar.fit(
        wanted(chosen), barRoomDp, barOneHanded, spareTool(chosen),
    )

    // The hide button, where it shows only because the phone has none.
    private fun spareTool(chosen: List<Tool> = toolsNow) = Tool.HIDE.takeIf { it !in chosen }

    // The tools in the columns beside the keys, or null while they are in the bar.
    private var columns: Pair<List<Tool>, List<Tool>>? = null

    // The order the buttons were last put in.
    private var placed = emptyList<Tool>()
    private lateinit var editButton: ImageButton
    private lateinit var methodButton: TextView
    private lateinit var floatButton: ImageButton
    private lateinit var splitButton: ImageButton

    /** The tools the user wants in the bar; the rest are in the grid. */
    var toolsChosen: List<Tool> = Toolbar.DEFAULT
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    /** A tool held and following the finger, [fromBar] or from the [tile] of the grid. */
    private class Drag(
        val tool: Tool,
        val fromBar: Boolean,
        val tile: ToolTile?,
        val floating: View,
        val visible: Set<Tool>,
        val x: Float,
        val y: Float,
    ) {
        // Told from a hold that only trembled.
        var moved = false

        // Over the bar rather than the grid under it.
        var over = fromBar

        // The bar as it would be if dropped now.
        var preview: List<Tool>? = null

        // Its place in the grid if dropped now, or null for the one it had; and whether that hides it.
        var slot: Int? = null
        var hides = false
    }

    /** The grid's tools as the user put them. */
    var toolGrid = ToolGrid()

    // The grid's tiles as last shown, in order.
    private var tiles = emptyMap<Tool, ToolTile>()

    /** Which of the key sounds and the vibration are on. */
    var feels = emptySet<Tool>()
        set(value) {
            field = value
            for (tool in FEEL) {
                tiles[tool]?.let { showFeel(tool, it) }
                showFeel(tool, tools.getValue(tool) as ImageButton)
            }
        }

    private fun feelIcon(tool: Tool) = when {
        tool in feels -> tool.icon
        tool == Tool.SOUND -> R.drawable.ic_sound_off
        else -> R.drawable.ic_vibration_off
    }

    private fun showFeel(tool: Tool, tile: ToolTile) {
        tile.draw(feelIcon(tool))
        tile.light(tool in feels)
        sayFeel(tool, tile)
    }

    private fun showFeel(tool: Tool, button: ImageButton) {
        button.setImageResource(feelIcon(tool))
        sayFeel(tool, button)
    }

    private fun sayFeel(tool: Tool, view: View) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        view.stateDescription = context.getString(if (tool in feels) R.string.tool_on else R.string.tool_off)
    }

    private fun toggleFeel(tool: Tool) {
        toolsPanel.closeSnack()
        val why = context.getString(actions.onFeelToggle(tool) ?: return)
        if (toolsPanel.visibility == VISIBLE && !toolsBeside) toolsPanel.tell(why) else say(why)
    }

    private var drag: Drag? = null
    private val toolsNow get() = drag?.preview ?: toolsChosen

    // The finger on the keyboard when there is only one, so the one a hold belongs to.
    private var fingerId = 0
    private var aloneDown = false
    private var fingerX = 0f
    private var fingerY = 0f
    private lateinit var toolsButton: View
    private lateinit var chipToolsButton: View
    private lateinit var chipStrip: View
    private val chipRow = InlineRow(context, dp(8))

    /** Autofill suggestions for the field, empty when there are none or words should show. */
    var chips: List<View> = emptyList()
        set(value) {
            if (field == value) return
            field = value
            chipRow.put(value)
            showSuggestions(shownSuggestions)
        }

    // Suggestions are surfaces above everything drawn here, the bubble and the alternates of the
    // top row included: they step aside while a finger holds a key.
    private fun chipsForKeys() {
        if (chips.isEmpty()) return
        chipRow.showing = chipStrip.visibility == VISIBLE && !popups.shows(keyboard)
    }
    private var toolsBeside = false

    private fun toolColumn() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        visibility = GONE
    }

    init {
        setWillNotDraw(false)
        bars = row()
        column.addView(bars, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, barHeight))
        column.addView(keyboard, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        column.addView(clipPanel, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0))
        column.addView(emojiPanel, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0))
        column.addView(toolsPanel, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0))
        column.addView(editPanel, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0))
        column.addView(floatStrip, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, barHeight))
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = headroom })
        // Over the column, so they stay while a panel hides the keys; touches between them fall through.
        addView(oneHandButtons, LayoutParams(0, LayoutParams.MATCH_PARENT).apply { topMargin = headroom })
        @SuppressLint("RtlHardcoded") // the blanks are physical sides, as the keys'
        val left = Gravity.LEFT or Gravity.TOP
        @SuppressLint("RtlHardcoded")
        val right = Gravity.RIGHT or Gravity.TOP
        addView(leftTools, LayoutParams(0, LayoutParams.MATCH_PARENT, left).apply { topMargin = headroom + barHeight })
        addView(rightTools, LayoutParams(0, LayoutParams.MATCH_PARENT, right).apply { topMargin = headroom + barHeight })
        keyboard.reservedAbove = barHeight.toFloat()
        keyboard.onPreviewChanged = {
            chipsForKeys()
            invalidate()
        }
    }

    // Key preview and alternates. Drawn here rather than in KeyboardView so a top-row bubble can
    // cover the bar.
    private val popups = KeyPopups(context)

    // Everything below the headroom, so the band left above the keys while moving stays filled.
    override fun onDraw(canvas: Canvas) {
        if (!floating) {
            drawBoard(canvas)
            return
        }
        canvas.save()
        canvas.clipPath(boardPath)
        drawBoard(canvas)
        canvas.restore()
    }

    /** Whether the keys show with nothing over them and no tool is being dragged: two fingers may pinch. */
    val pinchable get() = keyboard.visibility == VISIBLE && !toolsOpen && drag == null && keyboard.pinchable

    /** Taken off the edge by two fingers, a docked board has a floating one's corners and shadow. */
    var lifted = false
        set(value) {
            if (field == value) return
            field = value
            if (floating) return
            outlineProvider = if (value) round(headroom) else ViewOutlineProvider.BACKGROUND
            clipToOutline = value
            elevation = if (value) 8 * density else 0f
        }

    private fun drawBoard(canvas: Canvas) {
        val through = !clipsOpen && !emojiOpen && !emojiSearching && !toolsOpen
        val behind = photo
        if (through && behind != null) {
            behind.draw(canvas, 0f, headroom.toFloat(), width.toFloat(), height.toFloat())
            return
        }
        val paint = if (glass && through) glassPaint else backgroundPaint
        canvas.drawRect(0f, headroom.toFloat(), width.toFloat(), height.toFloat(), paint)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (floating) canvas.drawPath(boardPath, rimPaint)
        // A board high on the screen has less than the whole band above it.
        val highest = if (floating) (-top).coerceAtLeast(0).toFloat() else 0f
        popups.draw(canvas, keyboard, (column.left + keyboard.left).toFloat(), (column.top + keyboard.top).toFloat(), width.toFloat(), highest)
    }

    /**
     * The words to offer, best first; empty shows the toolbar again. As many are shown as [StripShape] has places for.
     */
    fun showSuggestions(words: List<String>) {
        shownSuggestions = words
        val taking = takeBack.fix != null || takeBack.offer != null
        fillPlaces()
        // With the clipboard open the bar is the toolbar, to close it again.
        // A copy just made is offered over the suggestions: typing ends the offer anyway.
        // With the emoji open the bar holds their tabs; searching them, the search.
        val emoji = emojiOpen
        val searching = emojiSearching
        val voicing = voiceBar.visibility == VISIBLE
        // Over a copy offered too: Android shows them nowhere else once the keyboard takes them.
        val filling = chips.isNotEmpty() && !clipsOpen && (!toolsOpen || toolsBeside) && !emoji && !searching && !voicing
        val offering = !filling && offered != null && !clipsOpen && !toolsOpen && !emoji && !searching && !voicing
        val ending = endWords.isNotEmpty() && words.isEmpty() && !taking
        endRow.visibility = if (ending) VISIBLE else GONE
        wordRow.visibility = if (ending) GONE else VISIBLE
        val suggesting = (words.isNotEmpty() || taking || offeredEmoji != null || ending) && !clipsOpen &&
            // With the grid open the bar is the toolbar, unless its buttons are beside the keys.
            (!toolsOpen || toolsBeside) &&
            !filling && !offering && !emoji && !searching && !voicing
        val selecting = clipsOpen && clipPanel.selected != null
        strip.visibility = if (suggesting) VISIBLE else GONE
        offerRow.visibility = if (offering) VISIBLE else GONE
        chipStrip.visibility = if (filling) VISIBLE else GONE
        chipRow.showing = filling && !popups.shows(keyboard)
        toolbar.visibility = if (suggesting || filling || selecting || offering || emoji || searching || voicing) GONE else VISIBLE
        selectBar.visibility = if (selecting) VISIBLE else GONE
        toolsHidden = selecting || emoji || searching || voicing
        showTools()
        emojiPanel.tabBar.visibility = if (emoji) VISIBLE else GONE
        searchBar.visibility = if (searching) VISIBLE else GONE
        invalidate()
    }

    /** Puts the words and the take-back button in the places the bar's shape has now. */
    private fun fillPlaces() {
        val taking = takeBack.fix != null || takeBack.offer != null
        val places = wordRow.shape.words(taking)
        takeBack.visibility = if (taking) VISIBLE else GONE
        wordRow.covered = places.indexOf(TAKE_BACK)
        for ((n, cell) in cells.withIndex()) {
            val i = places.getOrNull(n)
            val word = i?.let { shownSuggestions.getOrNull(it) }
            cell.show(word, best = i == 0)
            // A pressed cell stays enabled, or Android drops the release of the word it captured.
            cell.isEnabled = word != null || cell.isPressed
            cell.contentDescription = word?.let { context.getString(R.string.suggestion_pick, it) }
            cell.importantForAccessibility =
                if (word != null) IMPORTANT_FOR_ACCESSIBILITY_YES else IMPORTANT_FOR_ACCESSIBILITY_NO
            cell.visibility = if (i == null || i == TAKE_BACK) INVISIBLE else VISIBLE
        }
        // With only a change to take back or an emoji, no lines between empty places.
        wordRow.drawLines(shownSuggestions.isNotEmpty())
    }

    /** Stands the words where the hands are for a bar [w] px wide over the keys as they are now. */
    private fun shapeStrip(w: Int, sides: KeyboardFit.Sides) {
        val bar = w - sides.left - sides.right
        val halves = keyboard.halvesIn(w)
        val shape = StripShape.of(bar / density, halves, KeyboardFit.splitAtFirst(resources.configuration.smallestScreenWidthDp))
        wordRow.half = if (halves) KeyboardFit.splitHalf(bar, density) else 0f
        wordRow.before = if (toolsButton.visibility == GONE) 0 else dp(48)
        wordRow.after = strip.paddingEnd + if (emojiAllowed) dp(48) else 0
        endRow.half = wordRow.half
        endRow.before = wordRow.before
        endRow.after = wordRow.after
        if (shape == wordRow.shape) return
        wordRow.shape = shape
        fillPlaces()
    }

    /**
     * The change the keyboard just made to a word, to offer the word as typed, or null once it
     * can no longer be taken back. [announce] tells TalkBack what the word became.
     */
    fun showTakeBack(fix: Composer.Fix?, announce: Boolean = true) {
        if (fix === takeBack.fix) return
        takeBack.fix = fix
        describeTakeBack()
        if (fix != null && announce) say(context.getString(R.string.word_changed, fix.made))
        showSuggestions(shownSuggestions)
    }

    /** Shows the fix [offer] makes to the word before the last in the take-back's place, unless a change is there. */
    fun showOffer(offer: Composer.Offer?, announce: Boolean = true) {
        if (offer === takeBack.offer) return
        takeBack.offer = offer
        describeTakeBack()
        if (offer != null && takeBack.fix == null && announce) {
            say(context.getString(R.string.word_offered, offer.was, offer.made))
        }
        showSuggestions(shownSuggestions)
    }

    private fun describeTakeBack() {
        val fix = takeBack.fix
        val offer = takeBack.offer
        takeBack.contentDescription = when {
            fix != null -> context.getString(R.string.suggestion_take_back, fix.typed)
            offer != null -> context.getString(R.string.suggestion_offer, offer.was, offer.made)
            else -> null
        }
    }

    /** Tells TalkBack the word [typed] is back. */
    fun saidTakenBack(typed: String) = say(context.getString(R.string.word_taken_back, typed))

    private fun say(text: String) {
        announcer.text = text
    }

    /** A new field: TalkBack should not find the last field's news in the bar. */
    fun quiet() {
        announcer.text = ""
    }

    private fun openClips() {
        val history = clips ?: return
        // The button may still show until the next layout after the field changed into a password one.
        if (!clipsAllowed || clipsOpen) return
        // A character waiting for its finger was typed before the panel opened: written first,
        // ahead of the cancel below, which would drop it.
        keyboard.resolvePending(commit = true)
        closeEmoji()
        closeTools()
        // A key still held (Enter, Backspace repeating) must not act from under the panel.
        cancelTouch(keyboard)
        // The keys' height, lift and navigation bar included, so the window keeps its size.
        clipPanel.layoutParams.height = keyboard.height
        clipPanel.setPadding(0, 0, 0, keyboard.paddingBottom + keyboard.raiseFor().roundToInt())
        keyboard.visibility = GONE
        clipPanel.visibility = VISIBLE
        invalidate()
        showClips()
        lightUp(clipButton, on = true)
        showSuggestions(shownSuggestions)
    }

    /** Back to the keys; a delete still offered for undo stays done. */
    fun closeClips() {
        if (!clipsOpen) return
        clipPanel.select(null)
        clipPanel.hideUndo()
        removed = null
        clips?.settle()
        // Closed, the panel keeps no copies: they may expire or be cleared before it opens again.
        clipPanel.show(emptyList())
        refreshOffer()
        clipPanel.visibility = GONE
        invalidate()
        keyboard.visibility = VISIBLE
        lightUp(clipButton, on = false)
        showSuggestions(shownSuggestions)
    }

    private fun openTools() {
        showTiles()
        inKeysPlace(toolsPanel)
    }

    private fun openEdit() {
        editPanel.haptics = haptics
        keyboard.resolvePending(commit = true)
        editPanel.open(actions.onEditOpened())
        inKeysPlace(editPanel)
    }

    // The open panel's own button is lit, as the way back to the keys; the editing panel's may
    // not be in the bar, and then the grid's stands for it.
    private fun lightTools() {
        val editing = editPanel.visibility == VISIBLE
        val byEdit = editing && editButton.visibility == VISIBLE
        val byGrid = toolsPanel.visibility == VISIBLE || (editing && !byEdit)
        if (editButton.isSelected != byEdit) lightUp(editButton, byEdit)
        if (gridButton.isSelected != byGrid) lightUp(gridButton, byGrid)
        gridButton.contentDescription = context.getString(if (byGrid) R.string.tools_close else R.string.tools_open)
    }

    private fun inKeysPlace(panel: View) {
        keyboard.resolvePending(commit = true)
        closeEmoji()
        closeClips()
        closeTools()
        cancelTouch(keyboard)
        // The keys' height, lift and navigation bar included, so the window keeps its size.
        panel.layoutParams.height = keyboard.height
        panel.setPadding(0, 0, 0, keyboard.paddingBottom + keyboard.raiseFor().roundToInt())
        keyboard.visibility = GONE
        panel.visibility = VISIBLE
        lightTools()
        invalidate()
        showSuggestions(shownSuggestions)
    }

    /** Back to the keys from the grid of tools or the editing panel. */
    fun closeTools() {
        drop(keep = false)
        if (!toolsOpen) return
        toolsPanel.visibility = GONE
        editPanel.stop()
        editPanel.visibility = GONE
        keyboard.visibility = VISIBLE
        lightTools()
        invalidate()
        showSuggestions(shownSuggestions)
    }

    /** The user went back to the app: the grid of tools makes room for the keys. The editing panel stays, to work on the text. */
    fun touchedOutside() {
        if (toolsPanel.visibility == VISIBLE && drag == null) closeTools()
    }

    // The bar's tools as the open grid was last laid out for.
    private var above = emptySet<Tool>()

    // The bar may grow or shrink under an open grid; not while it is being measured.
    private val refreshTiles = Runnable { if (toolsPanel.visibility == VISIBLE && drag == null) showTiles() }

    private fun showTiles() {
        val allowed = Toolbar.CHOICES.filter {
            when (it) {
                // The system's own arrow is always in sight, and a floating board has one too.
                Tool.HIDE -> !(keyboard.systemHides || floating)
                Tool.CLIPS -> clipsAllowed
                Tool.VOICE -> voiceAllowed
                Tool.UNDO, Tool.REDO -> undoAllowed
                Tool.ONE_HAND -> oneHandFits
                Tool.SPLIT -> splitFits
                else -> true
            }
        }
        // What the bar shows already would only stand here twice.
        above = columns?.let { (left, right) -> (left + right).toSet() } ?: fitting(toolsNow)
        val shown = toolGrid.shown(allowed.toSet() - above).ifEmpty { toolGrid.shown(allowed.toSet()) }
        tiles = shown.associateWith(::tile)
        toolsPanel.show(tiles.values.toList(), toolGrid.hidden.size, draggable = !toolsBeside)
    }

    private fun tile(tool: Tool): ToolTile {
        val tile = face(tool, named = true)
        tile.setOnClickListener {
            // The editing panel takes the grid's place, undoing is often done several times over,
            // and a switch shows there how it stands; anything else goes back to the keys first.
            if (tool != Tool.EDIT && tool != Tool.UNDO && tool != Tool.REDO && tool !in FEEL) closeTools()
            when (tool) {
                Tool.CLIPS -> openClips()
                Tool.VOICE -> actions.onVoice()
                Tool.EDIT -> openEdit()
                Tool.UNDO -> actions.onUndo(redo = false)
                Tool.REDO -> actions.onUndo(redo = true)
                Tool.ONE_HAND -> actions.onOneHandToggle()
                Tool.FLOAT -> actions.onFloatToggle()
                Tool.SPLIT -> actions.onSplitToggle()
                Tool.APPEARANCE -> actions.onOpenAppearance()
                Tool.METHOD -> actions.onSwitchMethod()
                Tool.SOUND, Tool.VIBRATION -> toggleFeel(tool)
                Tool.SETTINGS -> actions.onOpenSettings()
                Tool.HIDE -> actions.onHide()
                Tool.GRID, Tool.EMOJI -> Unit
            }
        }
        tile.setOnLongClickListener { lift(tool, tile) }
        tile.isHapticFeedbackEnabled = false
        return tile
    }

    // What a tool looks like in the grid, and in the air while dragged.
    private fun face(tool: Tool, named: Boolean): ToolTile {
        val label = when (tool) {
            Tool.CLIPS -> R.string.bar_clips
            Tool.VOICE -> R.string.tool_voice
            Tool.EDIT -> R.string.tool_edit
            Tool.UNDO -> R.string.tool_undo
            Tool.REDO -> R.string.tool_redo
            Tool.ONE_HAND -> if (keyboard.hand != KeyboardFit.Hand.BOTH) R.string.tool_one_hand_off else R.string.tool_one_hand
            Tool.FLOAT -> if (floating) R.string.tool_dock else R.string.tool_float
            Tool.SPLIT -> if (keyboard.split) R.string.tool_split_off else R.string.tool_split
            Tool.APPEARANCE -> R.string.tool_appearance
            Tool.METHOD -> keyboard.otherMethod.switchTo
            Tool.SOUND -> R.string.tool_sound
            Tool.VIBRATION -> R.string.tool_vibration
            Tool.SETTINGS -> R.string.bar_settings
            Tool.HIDE -> R.string.bar_hide
            Tool.GRID -> R.string.tools_open
            Tool.EMOJI -> R.string.bar_emoji
        }
        val glyph = if (tool == Tool.METHOD) {
            context.getString(keyboard.method.glyph)
        } else {
            null
        }
        return ToolTile(context, context.getString(label), tool.icon, glyph, named).also { if (tool in FEEL) showFeel(tool, it) }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val at = event.actionIndex
        val lifted = event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_POINTER_UP
        val down = when {
            event.actionMasked == MotionEvent.ACTION_CANCEL -> emptyList()
            else -> (0 until event.pointerCount).filter { !lifted || it != at }
        }
        aloneDown = down.size == 1
        if (drag == null && aloneDown) fingerId = event.getPointerId(down[0])
        val finger = event.findPointerIndex(fingerId)
        if (finger >= 0) {
            fingerX = event.getX(finger)
            fingerY = event.getY(finger)
        }
        if (drag == null) return super.dispatchTouchEvent(event)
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

    /** Lifts [tool] off the bar, or off its [tile] in the grid, to follow the finger holding it. */
    @SuppressLint("RtlHardcoded") // placed by the finger, from the frame's left edge
    private fun lift(tool: Tool, tile: ToolTile?): Boolean {
        // Beside sideways keys the buttons are split between two columns, not in one row.
        // With two fingers down it is not known which one holds the tool, and a long click from an
        // accessibility service has none to follow.
        if (drag != null || toolsBeside || !aloneDown) return false
        // From here on the finger moves the tool: the button under it must not also click.
        val now = SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, fingerX, fingerY, 0)
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
        // Dropped on the grid, a button leaves the bar: it must be in view.
        if (toolsPanel.visibility != VISIBLE) openTools()
        if (haptics) KeyFeel.tap(this, long = true)
        val size = dp(FLOAT_DP)
        val floating = face(tool, named = false).apply {
            elevation = 8 * density
            scaleX = 0.8f
            scaleY = 0.8f
            animate().scaleX(1f).scaleY(1f).setDuration(LIFT_MS).start()
        }
        addView(floating, LayoutParams(size, size, Gravity.LEFT or Gravity.TOP))
        if (tile != null) {
            toolsPanel.hold(tile)
            toolsPanel.showZone(ToolGrid.canHide(tool))
        }
        drag = Drag(tool, tile == null, tile, floating, toolsFit, fingerX, fingerY)
        toolbar.glides = true
        dragged()
        requestLayout()
        return true
    }

    private fun dragged() {
        val d = drag ?: return
        val half = dp(FLOAT_DP) / 2f
        d.floating.translationX = fingerX - half
        // Above the finger, which would hide it.
        d.floating.translationY = fingerY - half - dp(FLOAT_ABOVE_DP)
        val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        if (!d.moved && abs(fingerX - d.x) < slop && abs(fingerY - d.y) < slop) return
        d.moved = true
        // From the bar a button leaves it only well below; from the grid the row under the bar is
        // for changing places.
        val over = fingerY < headroom + barHeight + if (d.fromBar) dp(FLOAT_ABOVE_DP) else 0
        if (d.tile != null) overGrid(d, d.tile, over)
        val preview = when {
            // A button that would not show there must not push out one that does.
            over -> Toolbar.move(toolsChosen, d.tool, slotUnder(d), d.visible, toolRoom())
                .takeIf { d.tool in fitting(it) } ?: toolsChosen
            d.fromBar -> toolsChosen - d.tool
            else -> toolsChosen
        }
        if (preview == (d.preview ?: toolsChosen) && over == d.over) return
        if (haptics && over) KeyFeel.tap(this)
        d.preview = preview
        d.over = over
        requestLayout()
    }

    // The grid as it would be if the tool were dropped now.
    private fun overGrid(d: Drag, tile: ToolTile, over: Boolean) {
        val at = Rect().also { offsetDescendantRectToMyCoords(toolsPanel, it) }
        val x = fingerX - at.left
        val y = fingerY - at.top
        val hides = !over && toolsPanel.inZone(x, y, d.y - at.top)
        val slot = if (over) null else if (hides) d.slot else toolsPanel.slotAt(x, y)
        if (haptics && (hides != d.hides || slot != d.slot) && !over) KeyFeel.tap(this)
        d.hides = hides
        d.slot = slot
        toolsPanel.hold(tile, dim = over)
        toolsPanel.showZone(ToolGrid.canHide(d.tool), hides)
        val home = tiles.values.toList()
        toolsPanel.arrange(if (slot == null) home else (home - tile).let { it.take(slot) + tile + it.drop(slot) })
    }

    // Keeps what the drop made of the grid, or puts the tiles back.
    private fun dropOnGrid(d: Drag, tile: ToolTile, keep: Boolean) {
        toolsPanel.showZone(false)
        toolsPanel.hold(null)
        val slot = d.slot
        if (keep && d.hides) {
            setGrid(toolGrid.hide(d.tool))
            showTiles()
            toolsPanel.offerBack(tile.contentDescription) {
                setGrid(toolGrid.show(d.tool))
                showTiles()
            }
        } else if (keep && slot != null) {
            setGrid(toolGrid.move(d.tool, slot, tiles.keys))
            val order = toolGrid.shown(tiles.keys)
            tiles = order.associateWith(tiles::getValue)
        } else {
            toolsPanel.arrange(tiles.values.toList())
        }
    }

    private fun setGrid(grid: ToolGrid) {
        if (grid == toolGrid) return
        toolGrid = grid
        actions.onToolGrid(grid)
    }

    private fun toolRoom() = Toolbar.roomFor((toolbar.width / density).roundToInt())

    private fun slotUnder(d: Drag): Int {
        // As many as the bar shows with the tool in it, wherever it lands.
        val chosen = Toolbar.move(toolsChosen, d.tool, 0, d.visible, toolRoom())
        val shown = fitting(chosen)
        val width = toolbar.width - toolbar.paddingLeft - toolbar.paddingRight
        val x = fingerX - bars.left - toolbar.paddingLeft
        val along = if (toolbar.layoutDirection == LAYOUT_DIRECTION_RTL) width - x else x
        return Toolbar.slotAt(along, width, dp(Toolbar.BUTTON_DP), shown.count { it in chosen }, shown.size)
    }

    /** Ends a drag: the bar stays as it shows when [keep], else goes back to what it was. */
    private fun drop(keep: Boolean) {
        val d = drag ?: return
        drag = null
        val chosen = d.preview.takeIf { keep }
        if (d.tile != null) dropOnGrid(d, d.tile, keep)
        if (chosen != null && chosen != toolsChosen) {
            toolsChosen = chosen
            actions.onToolsChosen(chosen)
            if (toolsPanel.visibility == VISIBLE) showTiles()
        }
        requestLayout()
        // Into its place in the bar, or away.
        val button = tools.getValue(d.tool)
        val lands = keep && d.over && button.width > 0 && d.tool in toolsNow
        val fly = d.floating.animate().setDuration(LIFT_MS)
        if (lands) {
            fly.translationX(bars.left + button.left + (button.width - d.floating.width) / 2f)
                .translationY((headroom + (barHeight - d.floating.height) / 2).toFloat())
        }
        fly.alpha(0f).scaleX(0.8f).scaleY(0.8f).withEndAction {
            removeView(d.floating)
            if (drag == null) toolbar.glides = false
        }.start()
    }

    override fun onDetachedFromWindow() {
        drop(keep = false)
        super.onDetachedFromWindow()
    }

    // The emoji panel's ABC and Backspace as wide as the keys' side keys, for the width the keys use now.
    private fun fitEmojiKeys() {
        val sides = keyboard.sidesFor(width)
        emojiPanel.fitKeys(keyboard.rowFor().roundToInt(), ((width - sides.left - sides.right) * EmojiPanel.SIDE_KEY_SHARE).roundToInt())
    }

    /** Ends what a finger holds down in a panel: the board is about to move from under it. */
    fun stopRepeats() {
        emojiPanel.stopRepeat()
        editPanel.stop()
    }

    /** The keys moved to another side, back across the width, apart in two halves, or on or off a floating board: an open panel follows or closes. */
    fun handChanged() {
        // A Backspace held there moves away with the panel: it must not keep deleting.
        emojiPanel.stopRepeat()
        if (emojiPanel.visibility == VISIBLE) fitEmojiKeys()
        // Its one-hand tile names the state just left.
        closeTools()
        requestLayout()
    }

    /** Opens the emoji panel in the keys' place, on the emoji used lately if there are any. */
    fun openEmoji() {
        if (!emojiAllowed || emojiOpen) return
        keyboard.resolvePending(commit = true)
        endSearch()
        closeClips()
        closeTools()
        // Indexed aside: the strip may look a word up in it on the next key.
        if (emojiPanel.list == null) emojiPanel.list = EmojiStore.load(context)?.also { l -> Thread { l.suggest("a") }.apply { name = "emoji-index" }.start() }
        if (emojiRemembers && recents == null) recents = EmojiRecents(emojiStore.getString(EmojiStore.RECENT, null))
        emojiPanel.recents = if (emojiRemembers) recents?.list.orEmpty() else null
        emojiPanel.haptics = haptics
        // The keys' height, lift and navigation bar included, so the window keeps its size; the
        // bottom row matches the keys' rows.
        emojiPanel.layoutParams.height = keyboard.height
        emojiPanel.setPadding(0, 0, 0, keyboard.paddingBottom + keyboard.raiseFor().roundToInt())
        // From the page shown now, which ending a search may have just put back, not the last measured.
        fitEmojiKeys()
        // A key still held (Enter, Backspace repeating) must not act from under the panel.
        cancelTouch(keyboard)
        keyboard.visibility = GONE
        emojiPanel.visibility = VISIBLE
        invalidate()
        emojiPanel.open()
        showSuggestions(shownSuggestions)
    }

    /** Back to the keys, from the panel or its search. */
    fun closeEmoji() {
        endSearch()
        if (!emojiOpen) return
        hidePanel()
        showSuggestions(shownSuggestions)
    }

    private fun hidePanel() {
        emojiPanel.stopRepeat()
        cancelTouch(emojiPanel.grid)
        emojiPanel.visibility = GONE
        invalidate()
        keyboard.visibility = VISIBLE
    }

    /** The keys come back to type into the search, which shows the emoji used lately until then. */
    private fun openSearch() {
        if (!emojiOpen) return
        hidePanel()
        searchBar.haptics = haptics
        emojiSearching = true
        actions.onSearchStarted()
        searchFor("")
        // Back returns to the panel first.
        actions.onBackWanted(true)
        showSuggestions(shownSuggestions)
    }

    /** The search now reads [typed]. */
    fun searchFor(typed: String) {
        if (!emojiSearching) return
        val list = emojiPanel.list
        val found = when {
            list == null -> emptyList()
            typed.isBlank() -> if (emojiRemembers) recents?.list.orEmpty().mapNotNull { list.find(it) } else emptyList()
            else -> list.search(typed)
        }
        searchBar.show(typed, emojiPanel.drawn(found), searched = typed.isNotBlank())
    }

    private fun backToPanel() {
        endSearch()
        openEmoji()
    }

    private fun endSearch() {
        if (!emojiSearching) return
        // Still the search's: written into it before the keys type into the app again. A field
        // change has already dropped it.
        keyboard.resolvePending(commit = true)
        emojiSearching = false
        // A key still held for the search (Backspace repeating) must not go on in the app's field.
        cancelTouch(keyboard)
        actions.onBackWanted(false)
        actions.onSearchEnded()
        showSuggestions(shownSuggestions)
    }

    /** A copy was made: the open panel shows it, and the strip offers it. */
    fun clipsChanged() {
        if (clipsOpen) showClips()
        refreshOffer()
    }

    /** The types of picture the field takes, as its app declares them; set by the service. */
    var pictureTypes: List<String> = emptyList()
        set(value) {
            if (field == value) return
            field = value
            if (clipsOpen) showClips()
            refreshOffer()
        }

    /** Whether to ask in the clipboard panel if pictures are to be kept too; set by the service. */
    var askPictures: () -> Boolean = { false }

    /** Whether the copy just made was a picture too big to keep; set by the service. */
    var pictureTooBig: () -> Boolean = { false }

    private fun fits(clip: ClipHistory.Clip): Boolean {
        val mime = clip.picture?.mime ?: return true
        return pictureTypes.any { ClipDescription.compareMimeTypes(mime, it) }
    }

    /** Pastes [clip]; false when the app refused it. */
    private fun paste(clip: ClipHistory.Clip): Boolean {
        val picture = clip.picture
        if (picture == null) {
            actions.onPaste(clip.text)
        } else if (!actions.onPastePicture(picture)) {
            // From the strip too: the panel is where there is room to say so, over the picture.
            openClips()
            val message = context.getString(R.string.clips_picture_refused)
            removed = null
            clips?.settle()
            clipPanel.showMessage(message)
            say(message)
            return false
        }
        say(context.getString(R.string.clips_pasted))
        return true
    }

    private fun pasteNumber(clip: ClipHistory.Clip, number: String) {
        actions.onPaste(number)
        clips?.numberPasted(clip)
        say(context.getString(R.string.clips_pasted))
    }

    private fun showClips() {
        val history = clips ?: return
        val note = if (pictureTooBig()) context.getString(R.string.clips_picture_too_big) else null
        clipPanel.show(history.clips, history.pinned, history::canPin, ::fits, keepsNumber, askPictures(), note)
    }

    private fun togglePin(clip: ClipHistory.Clip) {
        val history = clips ?: return
        val said = if (clip.pinned) {
            history.unpin(clip)
            R.string.clips_unpinned_one
        } else {
            if (!history.pin(clip)) return
            R.string.clips_pinned_one
        }
        clipPanel.select(null)
        showClips()
        say(context.getString(said))
    }

    // The selection bar's pin button names what it will do; a copy that may not be pinned
    // leaves it greyed out rather than gone, so the bar does not shift.
    private fun showPinAction(clip: ClipHistory.Clip?) {
        if (clip == null) return
        val history = clips ?: return
        pinAction.setText(if (clip.pinned) R.string.clips_unpin else R.string.clips_pin)
        pinAction.isEnabled = clip.pinned || history.canPin(clip)
    }

    // The copy offered in the strip for a one-tap paste, until it times out or a key is typed.
    private var offered: ClipHistory.Clip? = null

    // The copy the chip showed when a finger went down on it: only that one is pasted.
    private var pressedOffer: ClipHistory.Clip? = null
    private val offerTimeout = Runnable { refreshOffer() }

    /** Whether the field takes digits alone: only the numbers of a copy are offered there. Set by the service. */
    var takesNumbers = false

    /** Whether the field keeps a number as it is; set by the service. */
    var keepsNumber: (String) -> Boolean = { true }

    // The numbers of the copy offered, and the copy and numbers they show now.
    private lateinit var offerNumbers: LinearLayout
    private var shownNumbers: Pair<ClipHistory.Clip, List<String>>? = null

    /** New buttons for a new copy only: a finger down on one pastes what that one shows, or nothing. */
    private fun showOfferNumbers(clip: ClipHistory.Clip?) {
        val numbers = clip?.numbers.orEmpty().filter(keepsNumber).take(if (takesNumbers) 2 else 1)
        val now = clip?.takeIf { numbers.isNotEmpty() }?.let { it to numbers }
        offerChip.visibility = if (now != null && takesNumbers) GONE else VISIBLE
        (offerNumbers.parent as View).visibility = if (now != null) VISIBLE else GONE
        if (now?.first === shownNumbers?.first && now?.second == shownNumbers?.second) return
        shownNumbers = now
        offerNumbers.removeAllViews()
        for (number in numbers) {
            val chip = NumberChip.of(context, number)
            chip.setOnClickListener {
                if (clip == null || offered !== clip) return@setOnClickListener
                if (haptics) KeyFeel.tap(chip)
                pasteNumber(clip, number)
                refreshOffer()
            }
            offerNumbers.addView(chip, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(36)).apply { marginStart = dp(6) })
        }
    }

    /** Shows or hides the paste offer from the history's current one. */
    fun refreshOffer() {
        removeCallbacks(offerTimeout)
        val history = clips
        val clip = if (clipsAllowed && history != null) history.offered?.takeIf(::fits) else null
        // A finger already on the chip pressed for the copy it showed: a new one must not be
        // pasted when it lifts.
        if (clip !== offered && ::offerChip.isInitialized) cancelTouch(offerChip)
        offered = clip
        if (::offerNumbers.isInitialized) showOfferNumbers(clip)
        if (clip != null) {
            val label = when {
                clip.picture != null -> context.getString(R.string.clips_offer_picture)
                clip.sensitive -> context.getString(R.string.clips_offer_hidden)
                else -> ClipPanel.preview(clip.text)
            }
            offerChip.text = label
            offerChip.contentDescription =
                if (clip.sensitive || clip.picture != null) label else context.getString(R.string.clips_offer, label)
            offerChip.setCompoundDrawablesRelative(offerIcon(clip), null, null, null)
            postDelayed(offerTimeout, history!!.offerLeft() + 50)
        }
        showSuggestions(shownSuggestions)
    }

    /** The clipboard icon, or the picture itself, small. */
    private fun offerIcon(clip: ClipHistory.Clip): Drawable {
        val thumb = clip.picture?.let(ClipPictures::thumb)
        if (thumb == null) {
            return context.getDrawable(R.drawable.ic_clip)!!.mutate().apply {
                setTintList(ColorStateList.valueOf(context.getColor(R.color.on_take_back)))
                setBounds(0, 0, dp(18), dp(18))
            }
        }
        val side = dp(28)
        val small = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val scale = side.toFloat() / minOf(thumb.width, thumb.height)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.shader = BitmapShader(thumb, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply {
                setScale(scale, scale)
                postTranslate((side - thumb.width * scale) / 2, (side - thumb.height * scale) / 2)
            })
        }
        Canvas(small).drawRoundRect(0f, 0f, side.toFloat(), side.toFloat(), 8 * density, 8 * density, paint)
        return BitmapDrawable(resources, small).apply { setBounds(0, 0, side, side) }
    }

    /** System Back: leaves selecting first. True when it did. */
    fun back(): Boolean {
        if (emojiSearching) {
            backToPanel()
            return true
        }
        if (!clipsOpen || clipPanel.selected == null) return false
        clipPanel.select(null)
        return true
    }

    private fun offerUndo(r: ClipHistory.Removed) {
        val history = clips ?: return
        if (r.count == 0) return
        removed = r
        clipPanel.select(null)
        showClips()
        val message = context.getString(R.string.clips_removed, r.count)
        clipPanel.showUndo(message)
        say(message)
    }

    // Open, the button is solid accent so it reads as on at a glance.
    private fun lightUp(button: ImageButton, on: Boolean) {
        button.isSelected = on
        if (on) {
            val pill = GradientDrawable().apply {
                cornerRadius = 12 * density
                setColor(context.getColor(R.color.key_action))
            }
            button.background = RippleDrawable(
                ColorStateList.valueOf(context.getColor(R.color.key_pressed)),
                InsetDrawable(pill, dp(6), dp(4), dp(6), dp(4)),
                null,
            )
            button.imageTintList = ColorStateList.valueOf(context.getColor(R.color.on_key_action))
        } else {
            button.setBackgroundResource(borderlessRipple())
            button.imageTintList = null
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Sideways the keys sit centred; the bar and the panels line up with them. Set before
        // the children measure, in the same pass, and also while a panel hides the keys.
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val sides = keyboard.sidesFor(w)
        for (v in listOf(bars, clipPanel, emojiPanel, toolsPanel, editPanel)) {
            (v.layoutParams as MarginLayoutParams).apply {
                leftMargin = sides.left.roundToInt()
                rightMargin = sides.right.roundToInt()
            }
        }
        placeOneHandButtons(keyboard.handFor(w), sides, keyboard.oneHandFits(w), w)
        placeTools(sides, w.toFloat())
        shapeStrip(w, sides)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /**
     * Moves the toolbar's buttons beside the keys when both blanks hold one, as sideways with the
     * keys centred, and back into the bar when they do not.
     */
    private fun placeTools(sides: KeyboardFit.Sides, w: Float) {
        val room = KeyboardFit.SIDE_TOOLS_DP * density
        // In the frame: from below the bar down to the last row's bottom.
        val top = (headroom + barHeight).toFloat()
        val bottom = top + keyboard.rowsHeightFor()
        val at = IntArray(2).also { getLocationInWindow(it) }
        // A hole the window reports no shape for (a waterfall edge) is taken as the whole edge.
        fun hole(rect: Rect?, cut: Float, depth: (Rect) -> Float) = when {
            rect != null -> ToolColumn.Hole(depth(rect), (rect.top - at[1]).toFloat(), (rect.bottom - at[1]).toFloat())
            cut > 0f -> ToolColumn.Hole(cut, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)
            else -> null
        }
        val leftHole = hole(keyboard.holeLeft, keyboard.cutLeft) { (it.right - at[0]).toFloat() }
        val rightHole = hole(keyboard.holeRight, keyboard.cutRight) { w - (it.left - at[0]) }
        // A curved edge is out of reach all the way down: columns start past it, the hole too.
        fun column(blank: Float, edge: Float, need: Float, hole: ToolColumn.Hole?) =
            ToolColumn.place(blank - edge, room, top, bottom, need, hole?.let { it.copy(depth = it.depth - edge) })
                ?.let { it.copy(inset = it.inset + edge) }
        val order = Toolbar.order(toolsNow)
        val split = Toolbar.beside(toolsWanted, (keyboard.rowsHeightFor() / barHeight).toInt().coerceAtLeast(LEAST_COLUMN), spareTool())
        val left = column(sides.left, keyboard.edgeLeft, split.first.size * barHeight.toFloat(), leftHole)
        val right = column(sides.right, keyboard.edgeRight, split.second.size * barHeight.toFloat(), rightHole)
        val beside = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
            left != null && right != null
        if (beside) {
            for ((column, place) in listOf(leftTools to left!!, rightTools to right!!)) {
                (column.layoutParams as LayoutParams).apply {
                    width = room.roundToInt()
                    leftMargin = if (column === leftTools) place.inset.roundToInt() else 0
                    rightMargin = if (column === rightTools) place.inset.roundToInt() else 0
                    topMargin = place.top.roundToInt()
                    // Level with the rows: above the raise the coming measure will find, which
                    // never sits lower than the system's own buttons, and the navigation inset.
                    bottomMargin = keyboard.paddingBottom + keyboard.raiseFor().roundToInt()
                }
            }
        }
        val shown = if (beside) (split.first + split.second).toSet() else toolsFit
        if (toolsPanel.visibility == VISIBLE && drag == null && shown != above) {
            removeCallbacks(refreshTiles)
            post(refreshTiles)
        }
        // The one being dragged leaves its gap in the bar.
        val lifted = drag?.takeIf { it.fromBar || it.over }?.tool
        for ((tool, b) in tools) b.visibility = if (tool !in shown) GONE else if (tool == lifted) INVISIBLE else VISIBLE
        if (toolsOpen) lightTools()
        val now = split.takeIf { beside }
        if (now == columns && order == placed) return
        columns = now
        placed = order
        toolsBeside = beside
        for (b in tools.values) (b.parent as ViewGroup).removeView(b)
        for (tool in order) {
            val b = tools.getValue(tool)
            when {
                now == null -> toolbar
                tool in now.first -> leftTools
                tool in now.second -> rightTools
                else -> toolbar
            }.addView(b)
        }
        // Always in reach beside the keys: no second button in the strip.
        toolsButton.visibility = if (beside) GONE else VISIBLE
        chipToolsButton.visibility = toolsButton.visibility
        // What the bar shows over an open grid depends on where the buttons are. After this measure.
        if (toolsOpen) post { showSuggestions(shownSuggestions) }
        showTools()
    }

    // While the bar holds the emoji tabs, their search, dictation or a selected copy's actions, the
    // toolbar is hidden there: so are its buttons beside the keys, or the microphone could start
    // dictating into the field while the keys type into the emoji search.
    private var toolsHidden = false

    private fun showTools() {
        val shown = if (toolsBeside && !toolsHidden) VISIBLE else GONE
        leftTools.visibility = shown
        rightTools.visibility = shown
    }

    private fun sideButton(icon: Int, description: Int) = ImageButton(context).apply {
        setImageResource(icon)
        contentDescription = context.getString(description)
        setBackgroundResource(borderlessRipple())
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
    }

    /**
     * Shows the buttons across the blank on the far side of keys kept to [hand]'s side, centred
     * there so the thumb reaching for the edge keys does not meet them.
     */
    @SuppressLint("RtlHardcoded") // the keys keep to a physical side; so must the buttons
    private fun placeOneHandButtons(hand: KeyboardFit.Hand, sides: KeyboardFit.Sides, fits: Boolean, w: Int) {
        oneHandFits = fits
        splitFits = keyboard.splitFits(w)
        toolsWanted = wanted(toolsNow)
        barRoomDp = (w - sides.left - sides.right) / density - Toolbar.PAD_DP
        barOneHanded = hand != KeyboardFit.Hand.BOTH
        toolsFit = fitting(toolsNow)
        val on = hand != KeyboardFit.Hand.BOTH
        // Lit while the keys keep to a side, as a switch that is on.
        oneHandButton.setColorFilter(context.getColor(if (on) R.color.key_action else R.color.bar_icon))
        // The drawn keys sit on the side in use.
        oneHandButton.scaleX = if (hand == KeyboardFit.Hand.LEFT) -1f else 1f
        oneHandButton.contentDescription = context.getString(if (on) R.string.one_hand_expand else R.string.one_hand_on)
        floatButton.setColorFilter(context.getColor(if (floating) R.color.key_action else R.color.bar_icon))
        floatButton.contentDescription = context.getString(if (floating) R.string.tool_dock else R.string.float_on)
        splitButton.setColorFilter(context.getColor(if (keyboard.split) R.color.key_action else R.color.bar_icon))
        splitButton.contentDescription = context.getString(if (keyboard.split) R.string.tool_split_off else R.string.split_on)
        if (hand == KeyboardFit.Hand.BOTH) {
            oneHandButtons.visibility = GONE
            return
        }
        oneHandButtons.visibility = VISIBLE
        val left = hand == KeyboardFit.Hand.RIGHT
        (oneHandButtons.layoutParams as LayoutParams).apply {
            width = (if (left) sides.left else sides.right).roundToInt()
            // Physical sides, as the keys': START and END would swap them under a right-to-left locale.
            gravity = if (left) Gravity.LEFT or Gravity.TOP else Gravity.RIGHT or Gravity.TOP
        }
        val other = if (left) KeyboardFit.Hand.LEFT else KeyboardFit.Hand.RIGHT
        // The chevron points where the keys will go.
        switchButton.scaleX = if (left) 1f else -1f
        switchButton.contentDescription = context.getString(if (left) R.string.one_hand_to_left else R.string.one_hand_to_right)
        switchButton.setOnClickListener { actions.onOneHand(other) }
        expandButton.setOnClickListener { actions.onOneHand(KeyboardFit.Hand.BOTH) }
    }

    /** The bar's row: the toolbar, or the suggestions in its place. */
    private fun row(): View {
        val row = FrameLayout(context)
        toolbar = bar()
        strip = suggestionStrip().apply { visibility = GONE }
        selectBar = selectionBar().apply { visibility = GONE }
        offerRow = offerStrip().apply { visibility = GONE }
        row.addView(toolbar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        row.addView(strip, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        row.addView(selectBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        row.addView(offerRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        chipStrip = chipStrip().apply { visibility = GONE }
        row.addView(chipStrip, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        row.addView(emojiPanel.tabBar.apply { visibility = GONE }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        row.addView(searchBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        row.addView(voiceBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        row.addView(announcer, LayoutParams(1, 1))
        return row
    }

    /** The autofill suggestions between the grid and the smiley, as the words stand. */
    private fun chipStrip(): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPaddingRelative(0, 0, dp(4), 0)
        chipToolsButton = iconButton(R.drawable.ic_tools, R.string.tools_open) { openTools() }
        addView(chipToolsButton)
        addView(chipRow, LinearLayout.LayoutParams(0, barHeight, 1f))
        addView(emojiButton())
    }

    private fun suggestionStrip(): View {
        val strip = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            // Aligned, it measures the words at a passing width first, and a word held down would move.
            isBaselineAligned = false
            // The keys are not mirrored in any language, and the words stand over them.
            layoutDirection = LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(0, 0, dp(4), 0)
        }
        toolsButton = iconButton(R.drawable.ic_tools, R.string.tools_open) { openTools() }
        strip.addView(toolsButton)
        val rippled = TypedValue().also {
            context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true)
        }
        fun dress(cell: WordCell, onWord: (String) -> Unit) {
            cell.apply {
                setTextColor(textColor)
                gravity = Gravity.CENTER
                maxLines = 1
                // Only for a word no row could hold: the cell fits the rest itself.
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(6), 0, dp(6), 0)
                setBackgroundResource(rippled.resourceId)
                setOnClickListener {
                    if (haptics) KeyFeel.tap(it)
                    (it as WordCell).takeWord()?.let(onWord)
                }
            }
        }
        for (cell in cells) dress(cell, actions::onPick)
        val ends = List(KeyLabels.TONES.length) { WordCell(context).also { dress(it, actions::onEndWord) } }
        endRow = EndRow(context, ends, ::divider).apply { visibility = GONE }
        takeBack.apply {
            visibility = GONE
            setOnClickListener {
                if (haptics) KeyFeel.tap(it)
                val button = it as TakeBack
                val fix = button.takeFix()
                if (fix != null) actions.onTakeBack(fix) else button.takeOffer()?.let(actions::onTakeOffer)
            }
        }
        // The emoji offered for the word stands just left of the smiley, as in the mockup.
        wordRow = WordRow(context, cells, takeBack, emojiOffer, offerDivider, ::divider) { it.fullWidth() }
        strip.addView(wordRow, LinearLayout.LayoutParams(0, barHeight, 1f))
        strip.addView(endRow, LinearLayout.LayoutParams(0, barHeight, 1f))
        strip.addView(emojiButton())
        return strip
    }

    private fun divider(): View = View(context).apply {
        setBackgroundColor(context.getColor(R.color.key_mod))
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams = LinearLayout.LayoutParams(dp(1), dp(20))
    }

    /** The keys now type by another method: its button shows which. */
    fun methodChanged() {
        methodButton.setText(keyboard.method.glyph)
        methodButton.contentDescription = context.getString(keyboard.otherMethod.switchTo)
        requestLayout()
    }

    private fun bar(): ToolRow {
        // The strip's insets, so the first and last buttons stay put when the words take its place.
        val bar = ToolRow(context, dp(Toolbar.BUTTON_DP)).apply { setPaddingRelative(0, 0, dp(Toolbar.PAD_DP), 0) }
        gridButton = iconButton(R.drawable.ic_tools, R.string.tools_open) {
            if (gridButton.isSelected) closeTools() else openTools()
        } as ImageButton
        editButton = iconButton(R.drawable.ic_edit, R.string.tool_edit) {
            if (editButton.isSelected) closeTools() else openEdit()
        } as ImageButton
        val appearance = iconButton(R.drawable.ic_nav_keyboard, R.string.page_appearance) {
            actions.onOpenAppearance()
        } as ImageButton
        // Drawn for the settings' tinted tile.
        appearance.setColorFilter(context.getColor(R.color.bar_icon))
        methodButton = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17f)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(context.getColor(R.color.bar_icon))
            gravity = Gravity.CENTER
            setBackgroundResource(borderlessRipple())
            setOnClickListener {
                closeTools()
                actions.onSwitchMethod()
            }
            layoutParams = LinearLayout.LayoutParams(dp(Toolbar.BUTTON_DP), barHeight)
        }
        methodChanged()
        clipButton = iconButton(R.drawable.ic_clip, R.string.bar_clips) {
            if (clipsOpen) closeClips() else openClips()
        } as ImageButton
        oneHandButton = iconButton(R.drawable.ic_one_hand, R.string.one_hand_on) {
            closeTools()
            actions.onOneHandToggle()
        } as ImageButton
        floatButton = iconButton(R.drawable.ic_float, R.string.float_on) {
            closeTools()
            actions.onFloatToggle()
        } as ImageButton
        splitButton = iconButton(R.drawable.ic_split, R.string.split_on) {
            closeTools()
            actions.onSplitToggle()
        } as ImageButton
        tools = mapOf(
            Tool.GRID to gridButton,
            Tool.CLIPS to clipButton,
            Tool.VOICE to iconButton(R.drawable.ic_mic, R.string.bar_voice) { actions.onVoice() },
            Tool.EDIT to editButton,
            Tool.UNDO to iconButton(R.drawable.ic_tool_undo, R.string.tool_undo) { actions.onUndo(redo = false) },
            Tool.REDO to iconButton(R.drawable.ic_tool_redo, R.string.tool_redo) { actions.onUndo(redo = true) },
            Tool.ONE_HAND to oneHandButton,
            Tool.FLOAT to floatButton,
            Tool.SPLIT to splitButton,
            Tool.APPEARANCE to appearance,
            Tool.METHOD to methodButton,
            Tool.SOUND to iconButton(R.drawable.ic_sound_off, R.string.tool_sound) { toggleFeel(Tool.SOUND) },
            Tool.VIBRATION to iconButton(R.drawable.ic_vibration_off, R.string.tool_vibration) { toggleFeel(Tool.VIBRATION) },
            Tool.SETTINGS to iconButton(R.drawable.ic_tune, R.string.bar_settings) { actions.onOpenSettings() },
            Tool.HIDE to iconButton(R.drawable.ic_hide, R.string.bar_hide) { actions.onHide() },
            Tool.EMOJI to emojiButton(),
        )
        for ((tool, b) in tools) {
            bar.addView(b)
            if (tool in Toolbar.CHOICES) {
                b.setOnLongClickListener { lift(tool, null) }
                // Android would vibrate for the hold whatever the keyboard's own setting; lift() minds it.
                b.isHapticFeedbackEnabled = false
            }
        }
        return bar
    }

    /** In the toolbar's place while a copy is selected: leave selecting, or delete it. */
    private fun selectionBar(): View {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(4), 0, dp(4), 0)
        }
        bar.addView(iconButton(R.drawable.ic_close, R.string.clips_unselect) { clipPanel.select(null) })
        bar.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        pinAction = barAction(R.drawable.ic_pin, R.string.clips_pin) {
            clipPanel.selected?.let(::togglePin)
        }
        bar.addView(pinAction, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, barHeight))
        bar.addView(barAction(R.drawable.ic_delete, R.string.clips_delete) {
            val clip = clipPanel.selected ?: return@barAction
            clips?.let { offerUndo(it.remove(clip)) }
        }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, barHeight))
        return bar
    }

    private fun cancelTouch(view: View) {
        val now = SystemClock.uptimeMillis()
        val cancel = android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        view.onTouchEvent(cancel)
        cancel.recycle()
    }

    /** A text button with an icon, in the accent colour, greyed out when disabled. */
    private fun barAction(icon: Int, text: Int, onClick: () -> Unit): Button {
        val colors = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_enabled), intArrayOf()),
            intArrayOf(context.getColor(R.color.key_action), context.getColor(R.color.bar_off)),
        )
        val drawable = context.getDrawable(icon)!!.mutate().apply {
            setTintList(colors)
            setBounds(0, 0, dp(20), dp(20))
        }
        return Button(context, null, android.R.attr.borderlessButtonStyle).apply {
            setText(text)
            isAllCaps = false
            setTextColor(colors)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setCompoundDrawablesRelative(drawable, null, null, null)
            compoundDrawablePadding = dp(6)
            minWidth = dp(72)
            minimumWidth = dp(72)
            setOnClickListener { onClick() }
        }
    }

    /**
     * The strip after a copy: the tools button, and the copy on the take-back tint, filling the
     * rest, to paste with one tap. A sensitive copy is offered without its text.
     */
    // The chip's touch listener only notes what was pressed and lets the view click as usual.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun offerStrip(): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(0, 0, dp(Toolbar.PAD_DP), 0)
        }
        row.addView(iconButton(R.drawable.ic_tools, R.string.tools_open) {
            clips?.dismissOffer()
            refreshOffer()
            openTools()
        })
        val radius = 18 * density
        fun pill(color: Int) = GradientDrawable().apply {
            cornerRadius = radius
            setColor(context.getColor(color))
        }
        val onTint = context.getColor(R.color.on_take_back)
        offerChip = TextView(context).apply {
            background = android.graphics.drawable.StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), pill(R.color.take_back_pressed))
                addState(intArrayOf(), pill(R.color.take_back))
            }
            setTextColor(onTint)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPaddingRelative(dp(14), 0, dp(14), 0)
            compoundDrawablePadding = dp(8)
            isClickable = true
            isFocusable = true
            setOnTouchListener { _, event ->
                if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) pressedOffer = offered
                false
            }
            setOnClickListener {
                // A touch pastes what it pressed; TalkBack's click, with no touch, what is shown.
                val pressed = pressedOffer
                pressedOffer = null
                val clip = offered ?: return@setOnClickListener
                if (pressed != null && pressed !== clip) return@setOnClickListener
                if (haptics) KeyFeel.tap(it)
                clips?.dismissOffer()
                paste(clip)
                refreshOffer()
            }
        }
        row.addView(offerChip, LinearLayout.LayoutParams(0, dp(36), 1f))
        offerNumbers = LinearLayout(context)
        // A little wider than the copy's own button, for ten digits to show whole beside it on a small phone.
        row.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isHorizontalFadingEdgeEnabled = true
            visibility = GONE
            addView(offerNumbers)
        }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.3f))
        row.addView(emojiButton(), LinearLayout.LayoutParams(dp(48), barHeight).apply { marginStart = dp(4) })
        return row
    }

    private fun emojiButton(): View =
        iconButton(R.drawable.ic_emoji, R.string.bar_emoji) { openEmoji() }.also {
            it.visibility = if (emojiAllowed) VISIBLE else GONE
            emojiButtons += it
        }

    private fun iconButton(icon: Int, description: Int, onClick: () -> Unit): View =
        ImageButton(context).apply {
            setImageResource(icon)
            contentDescription = context.getString(description)
            setBackgroundResource(borderlessRipple())
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(dp(Toolbar.BUTTON_DP), barHeight)
        }

    private fun borderlessRipple(): Int {
        val out = TypedValue()
        context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, out, true)
        return out.resourceId
    }

    /** The long-press popup: a row of 42 dp cells, the chosen one in the accent colour. */
    private fun dp(v: Int) = (v * density).roundToInt()

    private companion object {
        val FEEL = listOf(Tool.SOUND, Tool.VIBRATION)

        const val BAR_DP = 44
        const val FLOAT_CORNER_DP = 16
        // Room for the three rows of alternates over a top-row key (AltGrid, 132 dp with the gap
        // to the key), more than its bubble needs, minus the bar and rounded up.
        const val HEADROOM_DP = 90

        // Room for a top-row bubble (BubbleShape: 1.35 rows high and lifted 10 dp, about 83 dp)
        // minus the bar and the keys' top padding, rounded up.
        const val HEADROOM_SIDEWAYS_DP = 40

        // Between the expand and switch buttons beside one-handed keys.
        const val ONE_HAND_GAP_DP = 16

        // The ?123 and Backspace keys' share of a row: 1.5 of the letter row's 10 keys.

        // A tool in the air: its size, and how far above the finger it hangs.
        const val FLOAT_DP = 56
        const val FLOAT_ABOVE_DP = 24
        const val LIFT_MS = 120L

        // Buttons a column beside sideways keys always holds, the lowest keys included.
        const val LEAST_COLUMN = 3
    }
}

/**
 * A suggestion cell. It picks the word shown when the finger went down: a key typed with
 * another finger may change the list before this one lifts.
 */
internal class WordCell(context: Context) : TextView(context) {
    private var pressedWord: String? = null

    override fun setPressed(pressed: Boolean) {
        if (pressed && !isPressed) pressedWord = text.toString()
        // Android runs the click before the press ends, so a word still held here was cancelled.
        if (!pressed) pressedWord = null
        super.setPressed(pressed)
        // Kept enabled while pressed so the release still clicks; an empty cell goes off after.
        if (!pressed && text.isEmpty()) isEnabled = false
    }

    /** The word to pick, or null for an empty cell; a click without a press (TalkBack) takes the word shown. */
    fun takeWord(): String? = (pressedWord ?: text.toString()).also { pressedWord = null }.ifEmpty { null }

    private var best: Boolean? = null

    /** Shows [word], the [best] one bolder; a press that ended without a click no longer counts. */
    fun show(word: String?, best: Boolean) {
        if (best != this.best) {
            this.best = best
            typeface = android.graphics.Typeface.create(if (best) "sans-serif-medium" else "sans-serif", android.graphics.Typeface.NORMAL)
        }
        if (!isPressed) pressedWord = null
        val shown = word ?: ""
        if (text.toString() == shown) return
        text = shown
        // A cell of fixed size may redraw new text without measuring it, which is where it fits.
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val room = measuredWidth - totalPaddingLeft - totalPaddingRight
        // Compound padding: the total adds the offset that centres the text, about a line high.
        if (fitText(room, measuredHeight - compoundPaddingTop - compoundPaddingBottom)) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }
}

private const val WORD_SP = 17f
private const val LEAST_WORD_SP = 12f

/** How wide the text is at full size, padding included: what its cell needs to show it whole. */
internal fun TextView.fullWidth(): Float {
    val word = text.toString()
    if (word.isEmpty()) return 0f
    val full = android.text.TextPaint(paint).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, WORD_SP, resources.displayMetrics)
        textScaleX = 1f
    }
    return full.measureText(word) + totalPaddingLeft + totalPaddingRight
}

/**
 * Fits the text into [room] pixels whole: smaller first, down to [LEAST_WORD_SP], then narrower.
 * A line taller than [height] also makes it smaller, as a large system font can with the marks
 * stacked on Vietnamese letters. True when the size or the narrowing changed, so the view
 * measures again.
 */
private fun TextView.fitText(room: Int, height: Int): Boolean {
    val metrics = resources.displayMetrics
    val max = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, WORD_SP, metrics)
    val min = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, LEAST_WORD_SP, metrics)
    val word = text.toString()
    // A pixel kept free: a word exactly as wide as its room may still be cut.
    val fit = (room - 1).toFloat()
    val probe = android.text.TextPaint(paint).apply { textSize = max; textScaleX = 1f }
    val byWidth = if (word.isEmpty() || fit <= 0f) max else StripFit.size(probe.measureText(word), fit, max, min)
    val line = probe.fontMetrics.let { it.bottom - it.top }
    val byHeight = if (height <= 0 || line <= 0f) max else max * height / line
    val size = maxOf(min, minOf(byWidth, byHeight))
    probe.textSize = size
    val scale = if (word.isEmpty() || fit <= 0f) 1f else StripFit.scale(probe.measureText(word), fit)
    if (kotlin.math.abs(size - textSize) < 0.5f && kotlin.math.abs(scale - textScaleX) < 0.005f) return false
    setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
    textScaleX = scale
    return true
}

/**
 * The take-back button: an undo arrow and the word as typed on a light enamel pill, 36 dp tall in
 * the full height of the bar so it is easy to hit. The word shrinks to fit its cell, as the
 * suggestions do, and the pill hugs the arrow and the word.
 */
private class TakeBack(context: Context) : TextView(context) {
    private val density = resources.displayMetrics.density
    private val icon = context.getDrawable(R.drawable.ic_undo)!!
    private val iconSize = (18 * density).roundToInt()
    private val gap = 6 * density
    private val padStart = 9 * density
    private val padEnd = 12 * density
    private val inset = 4 * density
    private val pill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val normal = context.getColor(R.color.take_back)
    private val pressed = context.getColor(R.color.take_back_pressed)

    /** The change offered; the button shows the word as typed, after the undo arrow. */
    var fix: Composer.Fix? = null
        set(value) {
            field = value
            shown()
            if (!isPressed) pressedFix = null
        }

    /** A fix offered for the word before, shown as "đàn → đang" without the arrow while no change is. */
    var offer: Composer.Offer? = null
        set(value) {
            field = value
            shown()
            if (!isPressed) pressedOffer = null
        }

    // What was shown when the finger went down: a key typed with another finger may bring a
    // later one, even of the same word, and the button must not act on that.
    private var pressedFix: Composer.Fix? = null
    private var pressedOffer: Composer.Offer? = null

    /** The undo arrow shows for a change, not for an offer. */
    private val arrow get() = fix != null

    private fun shown() {
        val o = offer
        text = fix?.typed ?: o?.let { "${it.was} → ${it.made}" } ?: ""
        val start = if (arrow || o == null) inset + padStart + iconSize + gap else inset + padEnd
        setPadding(start.roundToInt(), 0, paddingRight, 0)
    }

    override fun setPressed(pressed: Boolean) {
        if (pressed && !isPressed) {
            pressedFix = fix
            pressedOffer = if (fix == null) offer else null
        }
        if (!pressed) {
            pressedFix = null
            pressedOffer = null
        }
        super.setPressed(pressed)
    }

    /** The change to take back; a click without a press (TalkBack) takes the one shown. */
    fun takeFix(): Composer.Fix? = (pressedFix ?: fix?.takeIf { pressedOffer == null }).also { pressedFix = null }

    /** The offer to take, when the button showed one rather than a change. */
    fun takeOffer(): Composer.Offer? = (pressedOffer ?: offer?.takeIf { fix == null }).also { pressedOffer = null }

    init {
        setTextColor(context.getColor(R.color.on_take_back))
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        // Room for the arrow on the left; the text centres in the rest, so arrow and word
        // centre together.
        val side = (inset + padEnd).roundToInt()
        setPadding((inset + padStart + iconSize + gap).roundToInt(), 0, side, 0)
        setAutoSizeTextTypeUniformWithConfiguration(12, 17, 1, TypedValue.COMPLEX_UNIT_SP)
        isClickable = true
        isFocusable = true
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val l = layout
        if (l != null && text.isNotEmpty()) {
            val textLeft = totalPaddingLeft + l.getLineLeft(0)
            val textRight = totalPaddingLeft + l.getLineRight(0)
            val iconLeft = textLeft - gap - iconSize
            val half = 18 * density
            val left = if (arrow) iconLeft - padStart else textLeft - padEnd
            box.set(left, height / 2f - half, textRight + padEnd, height / 2f + half)
            pill.color = if (isPressed) pressed else normal
            canvas.drawRoundRect(box, half, half, pill)
            if (arrow) {
                val top = (height - iconSize) / 2
                icon.setBounds(iconLeft.roundToInt(), top, iconLeft.roundToInt() + iconSize, top + iconSize)
                icon.draw(canvas)
            }
        }
        super.onDraw(canvas)
    }
}
