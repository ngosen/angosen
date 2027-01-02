package io.github.ngosen.keyboard

import kotlin.math.hypot

/** The clock and the delayed actions [Presses] runs on: the view's own on a phone, a test's by hand. */
interface Timers {
    fun now(): Long

    fun post(action: Runnable, delayMs: Long)

    fun cancel(action: Runnable)
}

/**
 * Turns fingers landing, sliding and lifting on the keys into key actions, with nothing of
 * Android in it, so the keyboard view and the tap bench type through the same rules.
 *
 * Letters go in when the finger lands; space, Enter, Shift and page keys when it lifts, or as
 * soon as another finger lands, so fast typing never swallows a key. With [onLift] a character
 * waits for its finger too and follows it to another key until then. Coordinates are those of
 * [geometry]; [swipeMin] is the shortest swipe along the space bar that switches the language,
 * and [dp] the size of a density-independent pixel in them.
 *
 * Holding the space bar still turns the keys into a trackpad, as on an iPhone: the finger then
 * moves the caret, a second finger landing starts or ends a selection, and lifting types nothing.
 */
class Presses(
    val shift: Shift,
    private val timers: Timers,
    private val out: Output,
    private val swipeMin: Float,
    private val dp: Float = 1f,
) {
    /** How long a key is held before its other characters show. */
    var holdMs = HoldTime.DEFAULT_MS.toLong()

    /** Whether a held letter offers its digit or symbol, besides its marked forms. */
    var holdSymbols = true

    /** Whether a held letter offers its marked forms: not in BiAn, whose keys are no letters of the word. */
    var holdMarks = true

    /** What the presses do. Only the keyboard's own concerns, so a bench can ignore the screen. */
    interface Output {
        /** Text from a key, with the other letters its touch was [near]. */
        fun text(text: String, near: Touch)

        /** A long press chose [alt] in place of the character the key just typed. */
        fun swap(alt: String)

        fun backspace()

        /**
         * A held Backspace went on to whole words: the word before the caret goes. False when
         * only a character could go, so the repeat keeps the pace of characters.
         */
        fun deleteWord(): Boolean = false

        fun enter()

        /** Enter was held: true when that opened something, so no new line follows. */
        fun enterHeld(): Boolean

        /** The space bar was held still: the keys are a trackpad while [on]. */
        fun trackpad(on: Boolean) = Unit

        /**
         * The trackpad finger moved the caret [columns] characters and [lines] lines (negative:
         * back, up); [select] extends a selection from where the caret was when it began.
         */
        fun moveCaret(columns: Int, lines: Int, select: Boolean) = Unit

        /** A swipe along the space bar. */
        fun switchLanguage()

        /** A page key acted; [kind] says which page. */
        fun page(kind: KeyKind)

        /** A key went down, or a long press acted when [long]: the hand may feel it. */
        fun feel(long: Boolean)

        /** A finger landed on [k]: the key may sound. */
        fun struck(k: PlacedKey) = Unit

        /** A character key went down showing [label]. */
        fun pressed(k: PlacedKey, label: String)

        /** [k] lifted; [held] while another finger is still on it. */
        fun lifted(k: PlacedKey, held: Boolean)

        /** The Tab key: to the next field, or a tab where the text takes one. */
        fun tab() = Unit

        /** The emoji key. */
        fun emoji() = Unit

        /** Ctrl was tapped: in BiAn, the word is typed as its keys. */
        fun ctrl() = Unit

        /** Whether the word the last key ended was fixed as a slip: its touches missed their keys. */
        fun slipFixed(): Boolean = false

        /** The letter before the caret, asked when a hold opens the alternates; null for none. */
        fun letterBefore(): Char? = null

        /** The alternates opened over their key; the hand feels it right after. */
        fun alternatesOpened()

        /** The alternates closed or another one is selected. */
        fun alternatesChanged()

        /** The touch learner learned from a word that ended. */
        fun learned()

        /** A character began to wait for its finger: the app may note where it would be written. */
        fun waitStarted() = Unit

        /** Whether the waiting character may still be written where it was typed; false drops it. */
        fun stillThere(): Boolean = true

        /** [Presses.swipe] began, went on or was dropped: its trail changes. */
        fun swipeChanged() = Unit

        /** The finger lifted, or another landed: [swipe] is whole, to be read as a word. */
        fun swiped(swipe: Swipe) = Unit
    }

    /** The page's keys where they are drawn; null until the view has a size. */
    var geometry: Geometry? = null
        set(value) {
            val old = field
            field = value
            if (value === old) return
            val same = value != null && old != null && value.sameKeys(old)
            if (value?.layout !== old?.layout) symbolTyped = false
            // Its path was drawn over keys that are no longer there.
            dropSwipe()
            swipeStart.close()
            // The same page laid out again (VNI's pages change the keyboard's height): every
            // finger holds its key there, so each lift still matches what it pressed and shows.
            if (same) {
                for (e in down.entries) e.setValue(value!!.follow(e.value, old!!))
                altKey = altKey?.let { value!!.follow(it, old!!) }
            }
            val w = letter ?: return
            // The character keeps waiting on its key, still free to slide or take an alternate.
            val at = if (same) old!!.keys.indexOfFirst { it === w.key } else -1
            if (at < 0) {
                // On keys of another page it would be written somewhere else.
                resolve(commit = false)
                return
            }
            val k = value!!.keys[at]
            w.key = k
            // The bubble moves with its key, and is the one its lift then clears.
            if (!altsShown) out.pressed(k, shift.apply(k.key.text))
            // The keys moved under the finger: where it is on them says nothing of its habit, and
            // only the finger's own movement from here may take another key.
            w.learns = false
            w.landX = w.nowX
            w.landY = w.nowY
            w.slid = false
        }

    /** Something was typed on a symbols page since it opened: Space then goes back to the letters, as on Gboard. */
    private var symbolTyped = false

    /** The letters page: only there the chooser and the habits apply, as symbol pages put other keys there. */
    var letters: Layout? = null

    /** Picks the letter an edge touch meant; without it, the key under the finger. */
    var chooser: KeyChooser? = null

    /** Learns where this user touches each key from words typed without a correction. */
    var learner: TouchLearner? = null

    /** Scores letters in reach of a touch by the word being typed, for [chooser]. */
    var rankKeys: ((List<String>) -> DoubleArray?)? = null

    /**
     * "Kiểu iPhone": a character key writes when its finger lifts, or when another finger lands on
     * the keys first, and until then the finger may slide to another character. Pads keep writing
     * on landing. Changing it drops a character still waiting.
     */
    var onLift = false
        set(value) {
            if (field == value) return
            resolve(commit = false)
            // A pad key held across the change would write under the other rules.
            closeAlternates()
            field = value
            if (!value) swipes = false
        }

    /** Whether a finger drawn over the letters makes a word; only with [onLift]. */
    var swipes = false
        set(value) {
            field = value
            if (value) return
            dropSwipe()
            swipeStart.close()
        }

    /**
     * Whether two fingers landing almost together may pinch rather than type; only with [onLift].
     * The two are then not written until they show which; whoever follows the pinch [cancel]s them.
     */
    var pinches = false
        set(value) {
            if (!value) settlePair()
            field = value
        }

    /**
     * A finger that landed right after [first], kept back until the two show whether
     * they type or pinch. The keys do not know it yet: it is played to them if they type.
     */
    private class Second(val first: Int, val id: Int, val x: Float, val y: Float, val ms: Long, val pinch: Pinch) {
        val path = mutableListOf<SwipePoint>()
        var dx = 0f
        var dy = 0f
    }

    private var second: Second? = null
    private var landedMs = Long.MIN_VALUE / 2

    // Where the last finger to land is, for the pair it may be half of.
    private var firstX = 0f
    private var firstY = 0f

    // Its key was felt and heard as the finger landed, not when it is played.
    private var felt = false

    // How long ago the finger being played landed: its holds count from then.
    private var late = 0L

    private val pairRested = object : Runnable {
        override fun run() {
            val s = second ?: return
            if (s.pinch.begun && timers.now() - s.ms < Pinch.LONGEST_MS) timers.post(this, Pinch.REST_MS) else endPair()
        }
    }

    /** The swipe under way, or null. */
    var swipe: Swipe? = null
        private set
    private var swipePointer = -1

    // What the waiting letter's finger drew so far: the swipe, if it turns out to be one.
    private var drawn: Swipe? = null
    private val swipeStart = SwipeStart(dp)
    private var letterMs = Long.MIN_VALUE / 2

    // Where the waiting letter's finger last began to rest, as holding it still opens the alternates.
    private var restX = 0f
    private var restY = 0f

    /** Whether a waiting character follows its finger; off where no bubble shows what it would write. */
    var follow = true

    // The character waiting for its finger in [onLift]: at most one, since a landing writes it.
    private class Waiting(val id: Int, val layout: Layout, var key: PlacedKey, var near: Touch, var learns: Boolean, var landX: Float, var landY: Float) {
        // The habits were forgotten after this press began: it teaches nothing, wherever it slides.
        var unlearned = false
        // Where the finger was when it chose [key], and where it is now.
        var x = landX
        var y = landY
        var nowX = landX
        var nowY = landY
        var slid = false

        /** Its places, by ([dx], [dy]): the keys' coordinates moved on the screen. */
        fun shift(dx: Float, dy: Float) {
            landX += dx
            landY += dy
            x += dx
            y += dy
            nowX += dx
            nowY += dy
        }
    }

    private var letter: Waiting? = null

    /** Whether a character waits for its finger, so the app's other paths know to write or drop it first. */
    val waiting: Boolean get() = letter != null || swipe != null

    /** Whether the character waiting ends a word (a mark, not a letter or digit). */
    val waitingEndsWord: Boolean get() = letter?.let { !(chosen(it) ?: it.key.key.text)[0].isLetterOrDigit() } == true

    /** The alternate that [w] would write now, or null for its key. */
    private fun chosen(w: Waiting): String? = if (altsShown && altPointer == w.id) {
        // A vowel offered first as itself is the key, not an alternate that corrects it.
        alts[altSelected].takeIf { it != shift.apply(w.key.key.text) }
    } else {
        null
    }

    private var altBefore: Char? = null

    /** Keys under a finger, by pointer id. A key whose action waits for the lift stays here until then. */
    private val down = HashMap<Int, PlacedKey>()
    private val pending = HashSet<Int>()

    /** The keys a finger is on, to draw them pressed. */
    val held: Collection<PlacedKey> get() = down.values

    // Long press for alternates. The key has already typed on press; choosing an alternate
    // swaps it, so plain typing never waits for a long-press timeout.
    var altKey: PlacedKey? = null
        private set
    var altPointer = -1
        private set
    var alts: List<String> = emptyList()
        private set
    var altsShown = false
        private set
    var altSelected = 0
        private set

    /** Where the finger holding the alternates is now, or null when its key wrote on landing. */
    val altX: Float? get() = if (onCtrl) ctrlX else letter?.takeIf { it.id == altPointer }?.nowX

    /** As [altX], down the keys. */
    val altY: Float? get() = if (onCtrl) ctrlY else letter?.takeIf { it.id == altPointer }?.nowY

    /** Whether the open alternates are Ctrl's marks, which stand in one row. */
    val onCtrl get() = altKey?.key?.kind == KeyKind.CTRL

    // A pad key with an alternate types only when the gesture ends: the key or the alternate,
    // once. Swapping after the fact could delete the character before a key the field refused.
    // Ctrl's marks go in the same way.
    private var padKey: String? = null
    private var padNear = Touch.NONE
    private val showAlternates = Runnable {
        altsShown = true
        altSelected = 0
        // Only now, as the editor may have to be asked and most presses end before this.
        val w = letter
        val k = altKey
        if (w != null && k != null && w.id == altPointer && k.key.text[0].isLetter()) {
            altBefore = out.letterBefore()
            alts = Alternates.of(k.key, w.layout, shift.apply(k.key.text), altBefore, symbols = holdSymbols, marks = holdMarks)
        }
        out.alternatesOpened()
        out.feel(long = true)
    }

    private val repeatBackspace = object : Runnable {
        override fun run() {
            learner?.corrected()
            // A pad key another finger is holding was pressed before this repeat: it goes in first.
            typeWaiting()
            // After about a second of characters a held Backspace takes whole words, slowly at
            // first so a thumb can let go in time, then faster, as on an iPhone.
            if (backRepeats < REPEAT_CHARS) {
                out.backspace()
                timers.post(this, REPEAT_MS)
            } else if (out.deleteWord()) {
                timers.post(this, maxOf(REPEAT_WORD_FASTEST_MS, REPEAT_WORD_MS - backWordsGone * REPEAT_WORD_STEP_MS))
                backWordsGone++
            } else {
                timers.post(this, REPEAT_MS)
            }
            backRepeats++
        }
    }
    // Characters, then words, the held Backspace has repeated since it was pressed, and the
    // words that went whole: only they speed it up.
    private var backRepeats = 0
    private var backWordsGone = 0

    // The finger on the space bar, followed to tell a swipe from a tap, and where it is.
    private var spacePointer = -1
    private var spaceSwipe = SpaceSwipe(0f)
    private var spaceX = 0f
    private var spaceY = 0f
    private var spaceNowX = 0f
    private var spaceNowY = 0f

    // The finger holding the trackpad, and its travel in dp not yet a whole caret step.
    private var trackPointer = -1
    private val padSpeed = PadSpeed(dp)
    private var trackX = 0f
    private var trackY = 0f
    private var selecting = false

    /** Whether the keys are a trackpad now. */
    val tracking: Boolean get() = trackPointer >= 0

    private val startTracking = Runnable {
        val id = spacePointer
        // Still the finger that pressed the bar, its space not typed and no language switched.
        if (id < 0 || id !in pending || down[id]?.key?.kind != KeyKind.SPACE) return@Runnable
        pending.remove(id)
        // Typing stops while the keys are a pad.
        timers.cancel(repeatBackspace)
        trackPointer = id
        // Counted from where the finger rests now, so a drift before the hold moves nothing.
        padSpeed.start(spaceNowX, spaceNowY, timers.now())
        trackX = 0f
        trackY = 0f
        selecting = false
        out.feel(long = true)
        out.trackpad(true)
    }

    // The finger on Ctrl, until its marks open: where it landed and where it is.
    private var ctrlPointer = -1
    private var ctrlFromX = 0f
    private var ctrlFromY = 0f
    private var ctrlX = 0f
    private var ctrlY = 0f
    private val showMarks = Runnable { openMarks() }

    private fun openMarks() {
        val id = ctrlPointer
        val k = down[id]?.takeIf { it.key.kind == KeyKind.CTRL } ?: return
        if (!pending.remove(id)) return
        timers.cancel(showMarks)
        alts = CTRL_MARKS
        altKey = k
        altPointer = id
        altSelected = 0
        altsShown = true
        padKey = alts[0]
        padNear = Touch.NONE
        out.alternatesOpened()
        out.feel(long = true)
    }

    /** Sliding off Ctrl opens its marks without the wait of a hold, counted from where the finger landed. */
    private fun slideCtrl(x: Float, y: Float) {
        if (altsShown || ctrlPointer !in pending) return
        val far = maxOf(x - ctrlFromX, ctrlFromY - y) >= FLICK_DP * dp
        ctrlX = if (far) ctrlFromX else x
        ctrlY = if (far) ctrlFromY else y
        if (far) openMarks()
    }

    // The finger on Enter, until it lifts or holds long enough for what holding opens.
    private var enterPointer = -1
    private val holdEnter = Runnable {
        if (enterPointer in pending && out.enterHeld()) {
            pending.remove(enterPointer)
            out.feel(long = true)
        }
    }

    /**
     * A finger is landing, before its key is found: a waiting pad key goes in first, as tapped, so
     * the keys keep their order; a second finger means typing on, not choosing an alternate; keys
     * waiting for their lift act now. That may switch the page, so find the key afterwards.
     */
    fun landing(onKeys: Boolean = true) {
        if (onKeys) settlePair()
        // On the trackpad another finger types nothing: on the keys it starts or ends a selection.
        if (tracking) {
            if (onKeys) {
                selecting = !selecting
                out.feel(long = false)
            }
            return
        }
        // A finger on the keys ends the word being swiped, as it writes a waiting letter.
        if (onKeys) finishSwipe()
        if (onLift) {
            // A thumb resting on the band below the keys is not the next key: the character keeps waiting.
            if (!onKeys && letter != null) {
                flushPending()
                return
            }
            commitLetter()
            // A held Backspace stops, so it deletes nothing written before the new character.
            if (onKeys) timers.cancel(repeatBackspace)
        }
        typeWaiting()
        closeAlternates()
        flushPending()
    }

    // Where the keys' coordinates start on the screen.
    private var originX = 0f
    private var originY = 0f

    /**
     * The keys' coordinates start at ([x], [y]) on the screen, as the touch being reported says.
     * The keyboard grows upward to fit a page with more rows, moving its keys under a finger
     * that stays still: the places kept for a waiting character follow, so only the finger's own
     * movement slides it.
     */
    fun origin(x: Float, y: Float) {
        letter?.shift(originX - x, originY - y)
        firstX += originX - x
        firstY += originY - y
        second?.let {
            it.dx += originX - x
            it.dy += originY - y
            it.pinch.shift(originX - x, originY - y)
        }
        originX = x
        originY = y
    }

    /**
     * Finger [id] landed on the keys at ([x], [y]), asked before [landing]: true when it may be half
     * of a pinch and is kept back. The key before it then waits a little longer to act.
     */
    fun pair(id: Int, x: Float, y: Float, ms: Long = timers.now()): Boolean {
        val page = geometry
        if (!pinches || !onLift || second != null || page == null || down.size != 1) return false
        if (tracking || altsShown || Layouts.isPad(page.layout) || ms - landedMs > Pinch.TOGETHER_MS) return false
        val (first, held) = down.entries.single()
        // These act as they land, or may open or leave a panel over the keys.
        if (held.key.kind in ACT_ALONE || letter == null && first !in pending) return false
        val k = page.keyAt(x, y)
        second = Second(first, id, x, y, ms, Pinch(firstX, firstY, x, y, dp))
        timers.cancel(showAlternates)
        timers.cancel(startTracking)
        timers.post(pairRested, Pinch.REST_MS)
        out.feel(long = false)
        out.struck(k)
        return true
    }

    /** The two fingers were typing: the first letter goes in, and the second finger lands. */
    private fun settlePair() {
        val s = second ?: return
        stopPair()
        play(s)
    }

    private fun stopPair() {
        second = null
        timers.cancel(pairRested)
    }

    private fun play(s: Second) {
        // The caret moved since the two landed: neither belongs where it is now.
        val there = letter == null || out.stillThere()
        landing()
        if (!there) return
        felt = true
        late = (timers.now() - s.ms).coerceAtLeast(0)
        press(s.id, s.x + s.dx, s.y + s.dy, s.ms)
        felt = false
        late = 0
        for (p in s.path) move(s.id, p.x + s.dx, p.y + s.dy, p.ms)
    }

    /** Whether two fingers are kept back until they show whether they type. */
    val pairing get() = second != null

    /** One of the two lifted, or they stopped: two keys, unless they were clearly pinching. */
    private fun endPair() {
        val s = second ?: return
        if (s.pinch.halfway) dropPair() else settlePair()
    }

    private fun dropPair() {
        val s = second ?: return
        stopPair()
        drop(s.first)
    }

    /** Finger [id] of the pair is at ([x], [y]). */
    private fun movePair(s: Second, id: Int, x: Float, y: Float, ms: Long) {
        when (id) {
            s.id -> {
                s.path += SwipePoint(x - s.dx, y - s.dy, ms)
                s.pinch.second(x, y)
            }
            s.first -> s.pinch.first(x, y)
        }
    }

    /** Finger [id] pressed at ([x], [y]) on the page now shown: the key it pressed, or null with no page. */
    fun press(id: Int, x: Float, y: Float, ms: Long = timers.now()): PlacedKey? {
        if (tracking) return null
        val page = geometry ?: return null
        val onLetters = page.layout.page === letters?.page
        val choice = chooser?.takeIf { onLetters }?.choose(page, x, y, rankKeys)
        val k = choice?.key ?: page.keyAt(x, y)
        if (onLetters && k.key.kind == KeyKind.CHAR && !onLift) {
            // A key the words picked teaches no habit: a wrong pick would pull the hand's
            // habit toward it and make the next wrong pick likelier.
            if (!k.key.text[0].isLetterOrDigit()) wordEnded() else if (choice?.byWords != true) learner?.letter(k, x, y)
        }
        down[id] = k
        if (ctrlPointer == id) ctrlPointer = -1
        ctrlFromX = x.also { ctrlX = it }
        ctrlFromY = y.also { ctrlY = it }
        landedMs = ms
        firstX = x
        firstY = y
        if (!felt) out.struck(k)
        // Pointer ids are reused: a new touch never carries on an earlier one's swipe.
        if (spacePointer == id) spacePointer = -1
        // Only a finger on the bar itself swipes: words may take a touch on the row above
        // for Space, and a drag from there is not a switch.
        if (k.key.kind == KeyKind.SPACE && page.keyAt(x, y).let { it.key.kind == KeyKind.SPACE && it.contains(x, y) }) {
            spacePointer = id
            // A quarter of the bar: far beyond a tap's drift, short enough for a thumb.
            // Split, the bar spans the gap: a quarter of it is more than a thumb's reach.
            val bar = if (page.half > 0f) minOf(k.right - k.left, page.half) else k.right - k.left
            spaceSwipe = SpaceSwipe(maxOf(bar / 4, swipeMin))
            spaceSwipe.down(x, y)
            spaceX = x
            spaceY = y
            spaceNowX = x
            spaceNowY = y
        }
        // A pad shows no bubble to slide by, and a phone field reformats each digit, moving the
        // caret under one still waiting: pads write on landing in both modes.
        if (onLift && k.key.kind == KeyKind.CHAR && !Layouts.isPad(page.layout)) {
            if (!felt) out.feel(long = false)
            letter = Waiting(id, page.layout, k, choice?.near ?: Touch.NONE, choice?.byWords != true, x, y)
            swipeStart.close()
            drawn = null
            // Across the gap of split keys a path says little of the letters meant.
            if (swipes && onLetters && page.half == 0f && k.key.text[0].isLetter()) {
                // Played late, it landed before the letter was written: still in the middle of typing.
                swipeStart.down(k, x, y, ms, (ms - letterMs).coerceAtLeast(0))
                drawn = Swipe(page, shift.mode, SwipePoint(x, y, ms))
                restX = x
                restY = y
            }
            out.waitStarted()
            offer(k, id, page.layout)
            return k
        }
        act(id, k, page.layout, choice?.near ?: Touch.NONE)
        return k
    }

    /** Finger [id] is now at ([x], [y]), as sampled at [ms] on the [timers] clock. */
    fun move(id: Int, x: Float, y: Float, ms: Long = timers.now()) {
        second?.let {
            movePair(it, id, x, y, ms)
            return
        }
        if (id == trackPointer) {
            track(x, y, ms)
            return
        }
        if (down.size == 1 && id in down) {
            firstX = x
            firstY = y
        }
        if (id == spacePointer) {
            // Only a finger held still turns the keys into a trackpad; one sliding away is typing on.
            if (hypot(x - spaceX, y - spaceY) > HOLD_SLOP_DP * dp) timers.cancel(startTracking)
            spaceNowX = x
            spaceNowY = y
            swipeSpace(x, y)
        }
        if (id == ctrlPointer) slideCtrl(x, y)
        if (swipeTo(id, x, y, ms)) return
        if (letter?.id == id) slide(x, y)
    }

    /** Whether finger [id] is on Ctrl, where its last place chooses the mark. */
    fun holdsCtrl(id: Int) = id == ctrlPointer && id in down

    /** The alternate under the finger holding them, by index. */
    fun select(index: Int) {
        val selected = index.coerceIn(0, alts.size - 1)
        if (!altsShown || selected == altSelected) return
        altSelected = selected
        // The next finger to land writes the mark chosen by then.
        if (onCtrl) padKey = alts[selected]
        out.alternatesChanged()
    }

    /** Finger [id] lifted at ([x], [y]). */
    fun lift(id: Int, x: Float, y: Float, ms: Long = timers.now()) {
        second?.let {
            if (id == it.id || id == it.first) {
                // The lift may be the first place far enough.
                movePair(it, id, x, y, ms)
                endPair()
            }
        }
        if (swipeTo(id, x, y, ms)) {
            finishSwipe()
            return
        }
        if (id == trackPointer) {
            track(x, y)
            stopTracking()
            spacePointer = -1
            release(id)
            return
        }
        if (letter?.id == id) {
            // Where the finger lifts counts as its last place.
            slide(x, y)
            commitLetter()
        }
        // The lift may be the first place far enough: it still switches rather than types.
        if (id == spacePointer) {
            swipeSpace(x, y)
            spacePointer = -1
        }
        if (id == altPointer) {
            when {
                onCtrl -> typeWaiting()
                padKey != null && altsShown -> {
                    padKey = null
                    typed(alts[altSelected], Touch.NONE)
                }
                padKey != null -> typeWaiting()
                altsShown -> {
                    out.swap(alts[altSelected])
                    learner?.corrected()
                }
            }
            closeAlternates()
        }
        release(id)
    }

    /**
     * The app's other paths (a suggestion picked, a panel opened, the field changed) settle a
     * waiting character first: [commit] writes it as it shows now, otherwise it is dropped.
     */
    fun resolve(commit: Boolean) {
        if (commit) settlePair() else stopPair()
        if (commit) finishSwipe() else dropSwipe()
        val w = letter ?: return
        if (commit) {
            commitLetter()
        } else {
            letter = null
            if (altPointer == w.id) closeAlternates()
        }
    }

    /** The habits were forgotten: the character waiting, pressed before, teaches none. */
    fun unlearn() {
        letter?.unlearned = true
    }

    /** The system took finger [id] back (a palm): it writes, swaps, switches and learns nothing. */
    fun drop(id: Int) {
        second?.let {
            // A finger off the keys has no say in the pair.
            if (id != it.id && id != it.first) return
            stopPair()
            if (it.id == id) return
            // The first finger was the palm: the other one still types.
            drop(id)
            play(it)
            return
        }
        if (id == trackPointer) stopTracking()
        if (id == swipePointer) dropSwipe()
        if (letter?.id == id) letter = null
        if (id == altPointer) closeAlternates()
        if (id == spacePointer) spacePointer = -1
        pending.remove(id)
        val k = down.remove(id) ?: return
        out.lifted(k, heldElsewhere(k))
        if (k.key.kind == KeyKind.BACKSPACE) timers.cancel(repeatBackspace)
        if (k.key.kind == KeyKind.SPACE) timers.cancel(startTracking)
        if (k.key.kind == KeyKind.ENTER) timers.cancel(holdEnter)
        if (k.key.kind == KeyKind.CTRL) timers.cancel(showMarks)
    }

    /** Shift changed while a character waits: its bubble and its alternates follow. */
    fun shiftChanged() {
        val w = letter ?: return
        val label = shift.apply(w.key.key.text)
        // Over open alternates the bubble is hidden; only their case changes.
        if (!altsShown) out.pressed(w.key, label)
        if (altPointer != w.id) return
        alts = Alternates.of(w.key.key, w.layout, label, altBefore, symbols = holdSymbols, marks = holdMarks)
        if (altsShown) out.alternatesChanged()
    }

    /**
     * Another field took the keyboard, or the [same] one started over: a hold on the space bar
     * moves nothing there, and one on Ctrl writes nothing in another.
     */
    fun fieldChanged(same: Boolean = false) {
        if (!same) {
            timers.cancel(showMarks)
            pending.remove(ctrlPointer)
            if (onCtrl) closeAlternates()
            ctrlPointer = -1
        }
        timers.cancel(startTracking)
        stopTracking()
    }

    /** The system took the gesture back: nothing held types or acts when it lifts. */
    fun cancel() {
        stopTracking()
        stopPair()
        dropSwipe()
        letter = null
        closeAlternates()
        stopTimers()
        down.clear()
        pending.clear()
        spacePointer = -1
    }

    fun stopTimers() {
        timers.cancel(showAlternates)
        timers.cancel(repeatBackspace)
        timers.cancel(startTracking)
        timers.cancel(holdEnter)
        timers.cancel(showMarks)
    }

    private fun act(id: Int, k: PlacedKey, layout: Layout, near: Touch) {
        if (!felt) out.feel(long = false)
        when (k.key.kind) {
            KeyKind.CHAR -> {
                val text = shift.apply(k.key.text)
                out.pressed(k, text)
                val offered = Alternates.of(k.key, layout, text, symbols = holdSymbols, marks = holdMarks)
                if (offered.isNotEmpty() && Layouts.isPad(layout)) {
                    padKey = text
                    padNear = near
                } else {
                    typed(text, near)
                }
                shift.consumed()
                if (offered.isNotEmpty()) {
                    alts = offered
                    altKey = k
                    altPointer = id
                    timers.post(showAlternates, holdMs)
                }
            }
            KeyKind.BACKSPACE -> {
                learner?.corrected()
                out.backspace()
                backRepeats = 0
                backWordsGone = 0
                timers.post(repeatBackspace, REPEAT_START_MS)
            }
            KeyKind.SPACE -> {
                timers.post(startTracking, (TRACKPAD_HOLD_MS - late).coerceAtLeast(0))
                pending += id
            }
            KeyKind.CTRL -> {
                ctrlPointer = id
                timers.post(showMarks, (holdMs - late).coerceAtLeast(0))
                pending += id
            }
            KeyKind.ENTER -> {
                enterPointer = id
                timers.post(holdEnter, LONG_PRESS_MS)
                pending += id
            }
            else -> pending += id
        }
    }

    /** Offers the alternates of [k] to finger [id] once it has held long enough, or none. */
    private fun offer(k: PlacedKey, id: Int, layout: Layout) {
        val label = shift.apply(k.key.text)
        out.pressed(k, label)
        timers.cancel(showAlternates)
        val offered = Alternates.of(k.key, layout, label, symbols = holdSymbols, marks = holdMarks)
        if (offered.isEmpty()) {
            if (altPointer == id) {
                altKey = null
                altPointer = -1
            }
            return
        }
        alts = offered
        altKey = k
        altPointer = id
        timers.post(showAlternates, (holdMs - late).coerceAtLeast(0))
    }

    /** The waiting character's finger is at ([x], [y]): past the slop it takes the character under it. */
    private fun slide(x: Float, y: Float) {
        val w = letter ?: return
        w.nowX = x
        w.nowY = y
        // Nothing shown to slide by.
        if (!follow) return
        val page = geometry ?: return
        val k = w.key
        // Toward another row it may be a swipe: the letter it started on stays until that is settled.
        if (swipeStart.open && (y < k.top || y >= k.bottom)) return
        if (altsShown && !leavesAlternates(k, x, y)) return
        if (!w.slid) {
            if (hypot((x - w.landX) / (k.right - k.left), (y - w.landY) / (k.bottom - k.top)) < SLIDE_START) return
            w.slid = true
        }
        // Only characters: dragged onto the space bar, Enter or off the keys, the last one stays.
        val under = page.keyAt(x, y)
        if (under === k || under.key.kind != KeyKind.CHAR || !under.contains(x, y)) return
        // A finger on a border does not flicker between two keys.
        val outX = maxOf(k.left - x, 0f, x - k.right) / (k.right - k.left)
        val outY = maxOf(k.top - y, 0f, y - k.bottom) / (k.bottom - k.top)
        if (maxOf(outX, outY) < SLIDE_EDGE) return
        if (altsShown) closeAlternates()
        w.key = under
        // The key now held: drawn pressed, and the one whose bubble fades when the finger lifts.
        down[w.id] = under
        w.x = x
        w.y = y
        // The finger chose this key by its shape: no near letters to weigh, its habit can be learned.
        w.near = Touch.NONE
        w.learns = true
        offer(under, w.id, w.layout)
    }

    /**
     * Whether the finger went on to another key rather than choosing: a pause on the way must not
     * end the slide. Up is toward the alternates, and along the row chooses where there are several.
     */
    private fun leavesAlternates(k: PlacedKey, x: Float, y: Float): Boolean {
        val below = (y - k.bottom) / (k.bottom - k.top)
        val beside = maxOf(k.left - x, x - k.right) / (k.right - k.left)
        return below >= ALT_LEAVE || (alts.size == 1 && y >= k.top && beside >= ALT_LEAVE)
    }

    /**
     * Finger [id] is at ([x], [y]): true when it swipes. The letter it landed on is then never
     * written, and neither its bubble nor its alternates come up.
     */
    private fun swipeTo(id: Int, x: Float, y: Float, ms: Long): Boolean {
        if (id == swipePointer) {
            swipe?.add(x, y, ms)
            out.swipeChanged()
            return true
        }
        val w = letter ?: return false
        val path = drawn
        if (w.id != id || path == null) return false
        if (!swipeStart.open || altsShown) {
            swipeStart.close()
            return false
        }
        path.add(x, y, ms)
        if (!swipeStart.move(x, y, ms)) {
            // A finger on its way is not holding its key: the alternates wait until it rests.
            val k = w.key
            if (altPointer == id && hypot((x - restX) / (k.right - k.left), (y - restY) / (k.bottom - k.top)) >= REST_SLOP) {
                restX = x
                restY = y
                timers.cancel(showAlternates)
                timers.post(showAlternates, holdMs)
            }
            return false
        }
        letter = null
        drawn = null
        if (altPointer == id) closeAlternates()
        // Nothing is pressed any more, so the key and its bubble go.
        down.remove(id)?.let { out.lifted(it, heldElsewhere(it)) }
        swipePointer = id
        swipe = path
        out.swipeChanged()
        return true
    }

    private fun finishSwipe() {
        val s = swipe ?: return
        // Settled before anything is called, so nothing reads it twice.
        swipe = null
        swipePointer = -1
        if (!out.stillThere()) {
            out.swipeChanged()
            return
        }
        // The swipe first ends the word typed before it, which may fix that word.
        out.swiped(s)
        wordEnded()
        shift.consumed()
    }

    private fun dropSwipe() {
        if (swipe == null) return
        swipe = null
        swipePointer = -1
        out.swipeChanged()
    }

    /** Writes the waiting character as it shows: its key, or the alternate selected. */
    private fun commitLetter() {
        val w = letter ?: return
        // Settled before anything is called, so nothing writes it twice.
        letter = null
        val k = w.key
        val alt = chosen(w)
        // Closed before anything is called: what the app does meanwhile finds no alternates open.
        if (altPointer == w.id) closeAlternates()
        // The caret moved or the field changed since the finger landed: the character belongs nowhere now.
        if (!out.stillThere()) return
        val ends = w.layout.page === letters?.page && !(alt ?: k.key.text)[0].isLetterOrDigit()
        if (w.layout.page === letters?.page) {
            val page = geometry
            when {
                ends -> Unit
                // An alternate is a correction, as a swap is when letters write on landing.
                alt != null -> learner?.swapped()
                // A finger that crossed into another key since choosing this one may not have meant it.
                w.learns && !w.unlearned && page != null && page.keyAt(w.nowX, w.nowY) === page.keyAt(w.x, w.y) -> learner?.letter(k, w.x, w.y)
            }
        }
        if (k.key.text[0].isLetter()) letterMs = timers.now()
        typed(alt ?: shift.apply(k.key.text), if (alt != null) Touch.NONE else w.near)
        // Only once the mark is typed is it known whether the word was fixed.
        if (ends) wordEnded()
        shift.consumed()
    }

    /** The finger on the space bar, now at ([x], [y]), may have swiped far enough. */
    private fun swipeSpace(x: Float, y: Float) {
        // The finger must still be the one that pressed the space bar, its space not typed yet.
        val onSpace = down[spacePointer]?.key?.kind == KeyKind.SPACE && spacePointer in pending
        if (!onSpace || !spaceSwipe.move(x, y)) return
        // The press switched: no space, no trackpad.
        pending.remove(spacePointer)
        timers.cancel(startTracking)
        out.feel(long = false)
        out.switchLanguage()
    }

    /** The trackpad finger is at ([x], [y]): its travel, faster for a fast finger, moves the caret by whole steps. */
    private fun track(x: Float, y: Float, ms: Long = timers.now()) {
        val (across, down) = padSpeed.travel(x, y, ms)
        trackX += across
        trackY += down
        val columns = (trackX / STEP_X_DP).toInt()
        val lines = (trackY / STEP_Y_DP).toInt()
        if (columns == 0 && lines == 0) return
        // What is left over counts toward the next step, so a slow finger still gets there.
        trackX -= columns * STEP_X_DP
        trackY -= lines * STEP_Y_DP
        out.moveCaret(columns, lines, selecting)
    }

    private fun stopTracking() {
        if (trackPointer < 0) return
        trackPointer = -1
        selecting = false
        out.trackpad(false)
    }

    // The same key, not an equal one: two pages can place equal keys, and the view matches its
    // bubble to the very key it showed.
    private fun heldElsewhere(k: PlacedKey) = down.values.any { it === k }

    private fun release(id: Int) {
        val k = down.remove(id) ?: return
        out.lifted(k, heldElsewhere(k))
        if (k.key.kind == KeyKind.BACKSPACE) timers.cancel(repeatBackspace)
        if (k.key.kind == KeyKind.SPACE) timers.cancel(startTracking)
        if (k.key.kind == KeyKind.ENTER) timers.cancel(holdEnter)
        if (k.key.kind == KeyKind.CTRL) timers.cancel(showMarks)
        if (pending.remove(id)) fire(k)
    }

    /** Another finger landed: keys waiting for their lift act now, in the order they were pressed. */
    private fun flushPending() {
        for (id in pending.toList()) {
            down[id]?.let {
                if (it.key.kind == KeyKind.SPACE) timers.cancel(startTracking)
                if (it.key.kind == KeyKind.ENTER) timers.cancel(holdEnter)
                if (it.key.kind == KeyKind.CTRL) timers.cancel(showMarks)
                fire(it)
            }
        }
        pending.clear()
    }

    private fun fire(k: PlacedKey) {
        when (k.key.kind) {
            KeyKind.SPACE -> {
                out.text(" ", Touch.NONE)
                wordEnded()
                // The page was opened for a symbol or two; a Space with nothing typed yet stays.
                if (symbolTyped) out.page(KeyKind.LETTERS)
            }
            KeyKind.ENTER -> {
                out.enter()
                wordEnded()
            }
            KeyKind.SHIFT -> shift.tap(timers.now())
            KeyKind.CAPS_LOCK -> shift.toggleLock()
            KeyKind.TAB -> {
                out.tab()
                wordEnded()
            }
            KeyKind.EMOJI -> out.emoji()
            KeyKind.CTRL -> out.ctrl()
            KeyKind.CHAR, KeyKind.BACKSPACE -> Unit
            else -> out.page(k.key.kind)
        }
    }

    private fun typed(text: String, near: Touch) {
        out.text(text, near)
        val layout = geometry?.layout?.page
        if (layout === Layouts.SYMBOLS || layout === Layouts.MORE_SYMBOLS) symbolTyped = true
    }

    /** Types the pad key still waiting for its gesture to end, as tapped. */
    private fun typeWaiting() {
        val text = padKey ?: return
        val ends = onCtrl
        padKey = null
        typed(text, padNear)
        if (ends) {
            wordEnded()
            shift.consumed()
        }
    }

    private fun closeAlternates() {
        timers.cancel(showAlternates)
        padKey = null
        val wasShown = altsShown
        altKey = null
        altPointer = -1
        altBefore = null
        altsShown = false
        if (wasShown) out.alternatesChanged()
    }

    private fun wordEnded() {
        // Learned, a slip would pull its key toward the one meant and make the next slip likelier.
        if (out.slipFixed()) learner?.corrected()
        if (learner?.wordEnded() == true) out.learned()
    }

    private companion object {
        val ACT_ALONE = setOf(KeyKind.BACKSPACE, KeyKind.ENTER, KeyKind.TAB, KeyKind.EMOJI, KeyKind.CTRL)

        // Letting go writes the first; the others are in a row to its right.
        val CTRL_MARKS = listOf(",", ".", "?", "!")

        // How far a finger slides off Ctrl to open its marks: past the drift of a tap, and
        // enough to the right for the second.
        const val FLICK_DP = AltGrid.STEP_DP / 2f

        const val REPEAT_START_MS = 400L
        const val REPEAT_MS = 50L

        // Repeated characters before a held Backspace turns to words (0.4 s + 12 × 50 ms, about
        // a second, close to an iPhone's), then the pace of words: from 150 ms, 15 ms quicker
        // each word down to 40 ms, 25 words a second.
        const val REPEAT_CHARS = 12
        const val REPEAT_WORD_MS = 150L
        const val REPEAT_WORD_STEP_MS = 15L
        const val REPEAT_WORD_FASTEST_MS = 40L
        const val LONG_PRESS_MS = 500L

        // How long the space bar is held still before the keys turn into a trackpad: half a second
        // felt slow. A press this long types no space, so it stays well above an unhurried tap.
        const val TRACKPAD_HOLD_MS = 350L

        // Slow finger travel per caret step, under a character of a field's text across and a
        // line down, so the caret runs a little ahead of the finger: tuned on a phone, where 9
        // and 22 felt sluggish and 6 and 19 still a third short. A fast finger goes further
        // (PadSpeed).
        const val STEP_X_DP = 4.6f
        const val STEP_Y_DP = 14.6f

        // How far a finger on the space bar may drift and still be holding it.
        const val HOLD_SLOP_DP = 10f

        // How far, in key sizes, a waiting character's finger moves before it may take another key.
        // Measured on a phone, 2,028 presses: 99.75% lifted within 0.025 key of the touch, and at
        // most 4 moved this far, so only a deliberate slide gets here.
        const val SLIDE_START = 0.25f

        // How far past its key's border the finger must be to leave it, against flicker on a border.
        const val SLIDE_EDGE = 0.1f

        // How far, in key sizes, a finger that may swipe moves and is still resting on its key.
        const val REST_SLOP = 0.15f

        // How far past its key, in keys, a finger goes to give up the open alternates: near the
        // middle of the next key, so one that rolls as it lifts still writes the alternate.
        const val ALT_LEAVE = 0.4f
    }
}
