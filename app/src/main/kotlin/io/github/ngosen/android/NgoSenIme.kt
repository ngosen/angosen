package io.github.ngosen.android

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.inputmethodservice.InputMethodService
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.text.Spanned
import android.text.style.CharacterStyle
import android.text.style.ParagraphStyle
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputContentInfo
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import io.github.ngosen.keyboard.ClipHistory
import io.github.ngosen.keyboard.AutoCaps
import io.github.ngosen.keyboard.BeforeCaret
import io.github.ngosen.keyboard.Caret
import io.github.ngosen.keyboard.Composer
import io.github.ngosen.keyboard.EmojiWord
import io.github.ngosen.keyboard.EnglishEngine
import io.github.ngosen.keyboard.EnglishWords
import io.github.ngosen.keyboard.Field
import io.github.ngosen.keyboard.FieldKind
import io.github.ngosen.keyboard.FillOffer
import io.github.ngosen.keyboard.Layouts
import io.github.ngosen.keyboard.HabitBook
import io.github.ngosen.keyboard.FloatFit
import io.github.ngosen.keyboard.KeyboardFit
import io.github.ngosen.keyboard.HardKey
import io.github.ngosen.keyboard.KeyChooser
import io.github.ngosen.keyboard.KeyColours
import io.github.ngosen.keyboard.KeyTint
import io.github.ngosen.keyboard.Layout
import io.github.ngosen.keyboard.LearnedWords
import io.github.ngosen.keyboard.Learning
import io.github.ngosen.keyboard.Method
import io.github.ngosen.keyboard.Pinch
import io.github.ngosen.keyboard.Shift
import io.github.ngosen.keyboard.Swipe
import io.github.ngosen.keyboard.Touch
import io.github.ngosen.keyboard.ToolGrid
import io.github.ngosen.keyboard.Toolbar
import io.github.ngosen.keyboard.TouchLearner
import kotlin.math.abs

/**
 * The input method: Telex or VNI through the shared Rust core, written into the app by deleting
 * and rewriting the end of the word (no underlined composing text). Space and punctuation go
 * through the core too, which may fix the word they finish.
 * Never log what is typed: a keyboard sees passwords.
 */
class NgoSenIme : InputMethodService(), KeyboardView.Listener {
    private var keyboard: KeyboardView? = null
    private lateinit var engine: CoreWord
    private var destroyed = false
    private val english = EnglishEngine()
    private lateinit var composer: Composer
    private lateinit var prefs: Prefs
    private lateinit var sounds: KeySounds
    private lateinit var touchStore: TouchStore
    private lateinit var book: HabitBook
    private lateinit var chooser: KeyChooser
    private lateinit var learner: TouchLearner
    private lateinit var learned: LearnedWords<CoreStore>
    private var habitsListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var clipboard: ClipboardManager? = null

    // An OnBackInvokedCallback (API 33) while a copy is selected; Any so older versions load.
    private var backCallback: Any? = null

    // Android 10 and later tell only the default input method and the app in front about copies.
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { keepClip() }

    private val field = object : Field {
        override fun textBeforeCursor(length: Int): CharSequence? =
            currentInputConnection?.getTextBeforeCursor(length, 0)

        override fun beforeCaret(length: Int): BeforeCaret? {
            val ic = currentInputConnection ?: return null
            var selected = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // No answer means a busy editor: asking again would wait out a second timeout.
                val s = ic.getSurroundingText(length, 0, 0) ?: return null
                if (s.offset >= 0) return before(s.offset, s.text, s.selectionStart, s.selectionEnd, length)
                // Some editors (Compose) leave the offset unknown here but report it when extracting.
                selected = s.selectionStart != s.selectionEnd
            }
            val t = ic.getExtractedText(ExtractedTextRequest(), 0)
            val text = t?.text
            val answer = if (t != null && text != null) before(t.startOffset, text, t.selectionStart, t.selectionEnd, length) else null
            // Where may not be known, but a selection seen is still one: no edit may delete around it.
            return answer ?: if (selected) BeforeCaret(-1, "", selected = true) else null
        }

        private fun before(offset: Int, text: CharSequence, a: Int, b: Int, length: Int): BeforeCaret? {
            // The editor's indices are not checked by the platform; a selection may run backwards.
            val start = minOf(a, b)
            if (start < 0 || maxOf(a, b) > text.length) return null
            if (a != b) return BeforeCaret(offset + start, "", selected = true)
            return BeforeCaret(offset + start, text.subSequence(maxOf(0, start - length), start).toString())
        }

        override fun replace(delete: Int, text: String) {
            val ic = currentInputConnection ?: return
            if (delete > 0 && text.isNotEmpty() && replaceInPlace(ic, delete, text)) return
            ic.beginBatchEdit()
            if (delete > 0) ic.deleteSurroundingText(delete, 0)
            if (text.isNotEmpty()) ic.commitText(text, 1)
            ic.endBatchEdit()
        }

        override fun textAfterCursor(length: Int): CharSequence? =
            currentInputConnection?.getTextAfterCursor(length, 0)

        override fun replaceAround(delete: Int, text: String, deleteAfter: Int, after: String) {
            val ic = currentInputConnection ?: return
            ic.beginBatchEdit()
            ic.deleteSurroundingText(delete, deleteAfter)
            ic.commitText(text, 1)
            // 0: the caret stays before this text.
            ic.commitText(after, 0)
            ic.endBatchEdit()
        }

        // A key event, not deleteSurroundingText: apps then delete the selection or a whole
        // emoji themselves.
        override fun sendBackspace() = sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)

        override fun selected(): Boolean = currentInputConnection?.getSelectedText(0)?.isNotEmpty() == true

        override fun selection(): Pair<Int, Int>? {
            val ic = currentInputConnection ?: return null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // No answer means a busy editor: asking again would wait out a second timeout.
                val s = ic.getSurroundingText(0, 0, 0) ?: return null
                if (s.offset >= 0) return ends(s.offset, s.selectionStart, s.selectionEnd)
            }
            val t = ic.getExtractedText(ExtractedTextRequest(), 0) ?: return null
            return ends(t.startOffset, t.selectionStart, t.selectionEnd)
        }

        // The editor's indices are not checked by the platform; a selection may run backwards.
        private fun ends(offset: Int, a: Int, b: Int): Pair<Int, Int>? =
            if (offset < 0 || minOf(a, b) < 0) null else offset + minOf(a, b) to offset + maxOf(a, b)
    }

    /**
     * Many apps draw their own text field and say nothing of a tap in it, so the touch itself is
     * heard. Android tells only that there was one, not where.
     */
    @SuppressLint("ClickableViewAccessibility") // Nothing here is clicked.
    private fun hearTouchesOutside() {
        val w = window.window ?: return
        w.addFlags(WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
        w.decorView.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) frame?.touchedOutside()
            false
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Held sideways the window stopped short of a camera cutout on the side, where the app
        // behind showed as a blank band; the background now runs under it and the keys keep out.
        // Short edges only: sideways that is where the camera sits, and the long edge under
        // the keys stays the system's to keep clear.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.window?.let { w ->
                w.attributes = w.attributes.apply {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }
        hearTouchesOutside()
        prefs = Prefs(this)
        sounds = KeySounds(this)
        // Read ahead, so the first keyboard opens on it.
        prefs.photo?.let { Photos.load(this, it.version) {} }
        touchStore = TouchStore(this)
        book = HabitBook(touchStore)
        chooser = KeyChooser(book.habits)
        learner = TouchLearner(book.habits)
        habitsListener = touchStore.listen(
            onForgotten = {
                book.forgotten()
                useHabits()
                keyboard?.unlearn()
            },
            onRestored = {
                book.restored()
                useHabits()
            },
        )
        learned = Learned.words(this)
        // Suggestions on screen may come from what was just forgotten.
        learned.onForgotten = onForgotten
        engine = CoreWord(Core.TELEX)
        // About 50 KB, read when the first swipe comes, off the start of the keyboard.
        engine.syllables = { runCatching { assets.open(SYLLABLES).use { it.readBytes() } }.getOrNull() }
        // The keep-as-typed and English lists, about 1.4 MB, read once for the same first swipe.
        engine.extraWords = {
            runCatching {
                SWIPE_EXTRA.map { name -> assets.open(name).use { it.readBytes() } }
                    .reduce { a, b -> a + '\n'.code.toByte() + b }
            }.getOrNull()
        }
        composer = Composer(engine, field, english)
        composer.capitalHere = {
            currentInputEditorInfo?.let { it.inputType != InputType.TYPE_NULL && autoCaps(it.inputType) } == true
        }
        composer.onSuggestions = { frame?.showSuggestions(it) }
        composer.onRefreshed = {
            frame?.emojiFor(composer.emojiWord())
            showLabels()
        }
        composer.onFix = { frame?.showTakeBack(it) }
        composer.onOffer = { frame?.showOffer(it) }
        composer.onTakenBack = { frame?.saidTakenBack(it) }
        loadLists()
        loadStore()
        clipboard = getSystemService(ClipboardManager::class.java)
        clipboard?.addPrimaryClipChangedListener(clipListener)
        Clips.open(this)
    }

    /**
     * Keeps the text just copied in the clipboard history, unless the history is off, the phone
     * is locked, or the field being typed in is a password or asks for no learning: many apps
     * never mark a copied secret as sensitive. Text, and a picture once the user said to keep
     * those; a link to any other file is left to the app it was copied in. Never logged.
     * With [missed] only a copy of the last minute that is newer than the last one judged.
     */
    private fun keepClip(missed: Boolean = false) {
        // The description only: reading the clip itself grants access to what it links to and
        // restarts the system's clearing timer, for a copy that may not be kept.
        val description = runCatching { clipboard?.primaryClipDescription }.getOrNull() ?: return
        val at = description.timestamp
        if (at != 0L && at == Clips.judged) return
        val now = System.currentTimeMillis()
        if (ClipHistory.before(at, Clips.since, now) || missed && ClipHistory.before(at, Clips.judged, now)) return
        val age = if (missed) ClipHistory.age(at, now) else 0L
        if (age == null && at != 0L) {
            // Too old to keep, yet newer than what is kept.
            Clips.history.copied()
            frame?.refreshOffer()
        }
        val ago = age ?: return
        Clips.judge(at)
        frame?.refreshOffer()
        if (!prefs.clipHistory || locked()) return
        val info = currentInputEditorInfo
        if (info != null && !FieldKind.keepsClips(info.inputType, info.imeOptions)) return
        val picture = description.hasMimeType("image/*")
        // A copy that has text as well is kept as text.
        if (picture && prefs.clipPictures != true && !description.hasMimeType("text/*")) {
            Clips.pictureMissed = at
            if (prefs.clipPictures == null) frame?.clipsChanged()
            return
        }
        // A refused read (not the default input method) is no copy to keep.
        val clip = runCatching { clipboard?.primaryClip }.getOrNull() ?: return
        // A newer copy made since the description was read is judged by its own report.
        if (clip.description?.timestamp != at || clip.itemCount == 0) return
        val item = clip.getItemAt(0)
        val text = item.text?.toString()
        if (text == null) {
            // Nothing says of a picture marked sensitive what it shows, and it would go to disk.
            if (picture && prefs.clipPictures == true && clip.description?.extras?.getBoolean(EXTRA_IS_SENSITIVE) != true) item.uri?.let { keepPicture(it, at, ago) }
            return
        }
        val sensitive = clip.description?.extras?.getBoolean(EXTRA_IS_SENSITIVE) == true
        Clips.history.add(text, sensitive, ago)
        frame?.clipsChanged()
    }

    /**
     * Android stops a keyboard nobody uses to save memory, and tells it of no copy made meanwhile.
     * One made in the last minute is taken as the keyboard shows. In a field that keeps no copies it
     * waits for the next: this field is not where it was copied. A copy judged before the stop is
     * known by its time.
     */
    private fun keepMissedClip(info: EditorInfo) {
        if (FieldKind.keepsClips(info.inputType, info.imeOptions)) keepClip(missed = true)
    }

    // Whether anything was typed since a picture began to be read: it is then not offered over the words.
    private var typedSince = false

    private fun keepPicture(uri: Uri, copied: Long, ago: Long) {
        val at = SystemClock.elapsedRealtime() - ago
        typedSince = false
        ClipPictures.save(uri) { outcome, picture ->
            if (picture != null) {
                Clips.history.add(picture, at, offered = Clips.judged == copied && !typedSince)
                Clips.shown?.invoke()
            } else if (outcome == ClipPictures.Outcome.TOO_BIG) {
                Clips.pictureTooBig = copied
                Clips.shown?.invoke()
            }
        }
    }

    private fun voiceFits(info: EditorInfo?) =
        info != null && FieldKind.voice(info.inputType, info.privateImeOptions) && !locked()

    private fun locked() = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    override fun onDestroy() {
        destroyed = true
        chips?.drop()
        habitsListener?.let { touchStore.unlisten(it) }
        clipboard?.removePrimaryClipChangedListener(clipListener)
        if (Clips.shown === pictureShown) Clips.shown = null
        if (learned.onForgotten === onForgotten) learned.onForgotten = null
        glass?.close()
        glass = null
        dictation.destroy()
        sounds.close()
        // First: it may finish the input view, which ends the sentence through the engine.
        super.onDestroy()
        // The process may go soon after: write what was learned, off the main thread.
        learned.save()
        engine.close()
        emojiQuery?.close()
    }

    private val pictureShown: () -> Unit = { if (!destroyed) frame?.clipsChanged() }

    private val onForgotten = { if (!destroyed) composer.refreshSuggestions() }

    // Building the lists on the main thread would hold up the keyboard's first appearance. They
    // are built once per process: the service is made again on every switch back to it.
    private fun loadLists() {
        loadedLists?.let {
            engine.setLists(it)
            return
        }
        val main = Handler(Looper.getMainLooper())
        Thread({
            val built = CoreLists(assets)
            main.post {
                val lists = loadedLists ?: built.also { loadedLists = it }
                if (lists !== built) built.close()
                if (!destroyed) {
                    engine.setLists(lists)
                    composer.engineReplaced()
                }
            }
        }, "ngosen-lists").start()
    }

    // Read once per process, when English mode is first used: some megabytes many never need.
    // Off the main thread, as sorting the words takes a moment.
    private fun loadEnglish() {
        if (english.words != null || loadingEnglish) return
        loadedEnglish?.let {
            english.words = it
            return
        }
        loadingEnglish = true
        val main = Handler(Looper.getMainLooper())
        Thread({
            // Without the list English mode only offers nothing.
            val read = runCatching { assets.open(ENGLISH_OFFERS).bufferedReader().useLines { EnglishWords(it) } }.getOrNull()
            main.post {
                loadingEnglish = false
                loadedEnglish = loadedEnglish ?: read
                english.words = loadedEnglish
                if (!destroyed) composer.refreshSuggestions()
            }
        }, "ngosen-english").start()
    }

    private var loadingEnglish = false

    // Opened once per process, like the lists, and on its own thread so the lists, which
    // typing needs first, are not held up by the larger table. A refused open is asked again
    // as each field opens: the service can live for days, past the guard's wait.
    private fun loadStore() {
        Learned.open(this) { store ->
            if (destroyed) return@open
            store.setKeptAfter(prefs.keptAfter)
            engine.setStore(store)
            // The word on screen may already have suggestions.
            composer.refreshSuggestions()
        }
    }

    private companion object {
        const val SAMPLE_DELAY_MS = 250L

        // How long a trackpad step waits, at most, for an editor to finish the arrow across and
        // back before moving up or down: four reads 8 ms apart, about two frames.
        // Parts of a long text the editing panel reads on its way to the end.
        const val END_READS = 20

        const val SETTLE_READS = 4
        const val SETTLE_WAIT_MS = 8L

        /** Kept for the life of the process; only touched on the main thread. */
        var loadedLists: CoreLists? = null
        var loadedEnglish: EnglishWords? = null

        const val ENGLISH_OFFERS = "words/english-offers.txt"

        /** `ClipDescription.EXTRA_IS_SENSITIVE` (API 33), which apps set on older versions too. */
        const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

        /** The syllables a swipe may mean, copied from the core at build time. */
        const val SYLLABLES = "words/vietnamese.cm.dict"

        /** Lists of other words a swipe may mean (google, zalo), filtered by the word table. */
        val SWIPE_EXTRA = listOf("words/keep-words.txt", "words/english-common.txt")

        /** Enough text before the caret for a sentence's end and the spaces and quotes after it. */
        const val CAPS_LOOKBACK = 64
    }

    private var frame: InputFrame? = null
    private val voice = VoiceTyping(this)

    private val dictation = Dictation(this, object : Dictation.Host {
        override val connection get() = currentInputConnection
        override val inputType get() = currentInputEditorInfo?.inputType ?: InputType.TYPE_NULL

        // As a paste: no keys were typed for it, so nothing is learned from it.
        override fun commit(text: String) {
            composer.paste(text)
            learner.reset()
            updateShift()
        }

        override fun show(state: Dictation.State?) {
            sounds.hushed = state == Dictation.State.STARTING || state == Dictation.State.LISTENING
            frame?.showVoice(state)
        }

        override fun level(level: Float) {
            frame?.voiceLevel(level)
        }

        override fun keyHeld() = keyboard?.waiting == true

        override fun speechOff() = voice.speechOff()

        override fun fellSilent() {
            if (prefs.vibrate) frame?.let { KeyFeel.tap(it, long = true) }
        }
    })

    /**
     * Whether the way the user chose works on this phone. One never stands in for the other:
     * Google's voice keyboard may send the voice over the network.
     */
    private fun voiceWorks() = if (prefs.voiceInside) Dictation.available(this) else voice.available()

    /** A key is about to write [text]: spoken words before it are final, and a letter ends the dictation. */
    private fun keyAfterSpeech(text: String, letters: Boolean = text.firstOrNull()?.isLetterOrDigit() == true) {
        dictation.keyDown()
        if (letters) {
            // The recognizer leaves no space after its last word, and this letter starts another.
            if (dictation.spaceDue()) composer.paste(" ")
            dictation.close()
        }
        dictation.forgetTail()
    }

    private val barActions = object : InputFrame.Actions {
        override fun onOpenSettings() {
            requestHideSelf(0)
            startActivity(Intent(this@NgoSenIme, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }

        override fun onOpenAppearance() = openAppearance(hiddenTools = false)

        override fun onOpenHiddenTools() = openAppearance(hiddenTools = true)

        private fun openAppearance(hiddenTools: Boolean) {
            requestHideSelf(0)
            startActivity(
                Intent(this@NgoSenIme, AppearanceSettingsActivity::class.java)
                    // A page left open would come forward where it was scrolled to, so it is made anew.
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or if (hiddenTools) Intent.FLAG_ACTIVITY_CLEAR_TOP else 0)
                    .putExtra(AppearanceSettingsActivity.HIDDEN_TOOLS, hiddenTools),
            )
        }

        override fun onEditOpened(): EditCan {
            editAnchor = -1
            editAcross = false
            // An editor that does not say leaves the buttons on.
            val selected = field.selection()?.let { (a, b) -> a != b } ?: true
            val password = currentInputEditorInfo?.let { FieldKind.password(it.inputType) } ?: true
            return EditCan(lines = multiLine(), copy = !password, selected = selected)
        }

        override fun onEditMove(columns: Int, lines: Int, select: Boolean) {
            if (pad == null) {
                onTrackpad(true)
                val p = pad ?: return
                p.across = editAcross
                val at = field.selection()
                if (p.text != null && at != null && at.first != at.second) {
                    if (select) {
                        val (anchor, free) = Caret.grip(at.first, at.second, editAnchor)
                        p.anchor = anchor
                        p.at = free
                    } else if (columns != 0) {
                        // An arrow over a selection leaves it from the side it points to.
                        val back = (columns < 0) != rightToLeft(p.text, at.first - p.offset)
                        p.at = if (back) at.first else at.second
                        p.moved = true
                        currentInputConnection?.setSelection(p.at, p.at)
                        return
                    }
                }
            }
            if (pad?.text == null) return moveBlind(columns, lines, select)
            onMoveCaret(columns, lines, select)
            editAnchor = pad?.anchor ?: -1
        }

        // Text copied from any field comes as Spanned: only spans that show count.
        private fun styled(text: CharSequence) = text is Spanned &&
            (text.getSpans(0, text.length, CharacterStyle::class.java).isNotEmpty() ||
                text.getSpans(0, text.length, ParagraphStyle::class.java).isNotEmpty())

        // An editor that does not hand over its text: arrow keys, never one at an end of the text,
        // which would move the focus out of the field.
        private fun moveBlind(columns: Int, lines: Int, select: Boolean) {
            val ic = currentInputConnection ?: return
            if (lines != 0 && !multiLine()) return
            val back = columns < 0 || lines < 0
            val room = if (back) ic.getTextBeforeCursor(1, 0) else ic.getTextAfterCursor(1, 0)
            if (room.isNullOrEmpty()) return
            pad?.moved = true
            val key = when {
                columns < 0 -> KeyEvent.KEYCODE_DPAD_LEFT
                columns > 0 -> KeyEvent.KEYCODE_DPAD_RIGHT
                lines < 0 -> KeyEvent.KEYCODE_DPAD_UP
                else -> KeyEvent.KEYCODE_DPAD_DOWN
            }
            arrow(ic, key, select)
        }

        override fun onEditMoved() {
            editAcross = pad?.across == true
            onTrackpad(false)
            readSelected()
        }

        // Some editors never report a selection made here.
        private fun readSelected() {
            field.selection()?.let { (a, b) -> frame?.selectionChanged(a != b) }
        }

        override fun onEditJump(end: Boolean, select: Boolean) {
            onTrackpad(true)
            val p = pad ?: return
            val ic = currentInputConnection
            if (ic != null) {
                p.moved = true
                if (p.text == null) {
                    arrow(ic, if (end) KeyEvent.KEYCODE_MOVE_END else KeyEvent.KEYCODE_MOVE_HOME, select, ctrl = true)
                } else {
                    val from = field.selection()?.let { (a, b) -> Caret.grip(a, b, editAnchor).first } ?: p.at
                    editAnchor = if (select) from else -1
                    var to = if (end) p.end else 0
                    ic.setSelection(if (select) from else to, to)
                    // An editor may hand over part of a long text: on, until there is no more after it.
                    for (i in 0 until if (end) END_READS else 0) {
                        val more = snapshot(to)?.takeIf { it.text != null && it.end > to } ?: break
                        to = more.end
                        ic.setSelection(if (select) from else to, to)
                    }
                }
            }
            onTrackpad(false)
            readSelected()
        }

        override fun onEditMenu(id: Int) {
            editAnchor = -1
            if (id == android.R.id.paste) {
                userTyped()
                // Written by the composer, so the next key starts a word of its own; the editor
                // pastes what is more than plain text.
                val clip = runCatching { clipboard?.primaryClip }.getOrNull()?.takeIf { it.itemCount == 1 }?.getItemAt(0)
                val text = clip?.text
                if (!text.isNullOrEmpty() && clip.htmlText == null && !styled(text)) return onPaste(text.toString())
            }
            learner.reset()
            currentInputConnection?.performContextMenuAction(id)
            readSelected()
        }

        // The app keeps the history of its own text; the keys are what a hardware keyboard sends.
        override fun onUndo(redo: Boolean) {
            val ic = currentInputConnection ?: return
            // Asked again: the button may have been pressed as the focus moved to another field.
            if (searching() != null || !undoes(currentInputEditorInfo)) return
            userTyped()
            dictation.halt()
            dictation.forgetTail()
            keyboard?.resolvePending(commit = true)
            keyboard?.cancelTouches()
            learner.reset()
            editAnchor = -1
            arrow(ic, KeyEvent.KEYCODE_Z, shift = redo, ctrl = true)
            // The text changes later, and the caret may stay where it was: the word before it is
            // read again at the next key.
            composer.caretMoved(-1, -1)
        }

        override fun onToolsChosen(tools: List<Toolbar.Tool>) {
            prefs.toolbar = tools
        }

        override fun onToolGrid(grid: ToolGrid) {
            prefs.toolGrid = grid
        }

        override fun onSwitchMethod() {
            keyboard?.resolvePending(commit = true)
            keyboard?.cancelTouches()
            learner.reset()
            prefs.method = prefs.otherMethod
            applyMethod()
            composer.methodChanged()
            updateSwipes()
            updateShift()
        }

        override fun onEndWord(word: String) {
            // Written first, a character waiting for its finger may lead to other words.
            keyboard?.resolvePending(commit = true)
            composer.keyLabels()?.words?.firstOrNull { it.second == word }?.let { (key, _) ->
                // As the key itself would come: a capital keeps a word in capitals.
                val locked = keyboard?.shift?.mode == Shift.Mode.LOCKED
                onText(if (locked) key.uppercase() else key.toString(), Touch.NONE)
            }
            updateShift()
        }

        override fun onHide() = requestHideSelf(0)

        override fun onVoice() {
            // The field may have changed into a password one since the finger went down.
            if (!voiceFits(currentInputEditorInfo)) return
            // A letter still held is part of the text the voice keyboard adds to.
            keyboard?.resolvePending(commit = true)
            keyboard?.cancelTouches()
            if (!prefs.voiceInside) {
                voice.open()
                return
            }
            // Used once, it is the user's way: a phone that later loses the service must not
            // send the voice to Google's keyboard instead.
            prefs.voiceInside = true
            // The word typed so far ends here; what is said follows it.
            composer.leave()
            userTyped()
            frame?.closeClips()
            dictation.start()
        }

        override fun onVoiceMain() {
            when (dictation.state) {
                Dictation.State.STARTING, Dictation.State.LISTENING -> dictation.stop()
                Dictation.State.NO_PERMISSION -> startActivity(
                    Intent(this@NgoSenIme, MicPermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                Dictation.State.NO_PACK -> dictation.download()
                Dictation.State.KEYBOARD_OFF -> voice.openList()
                // The field may have changed into a password one since the bar opened.
                else -> if (voiceFits(currentInputEditorInfo)) dictation.start() else dictation.close()
            }
        }

        override fun onVoiceQuestionMark() = onText("?", Touch.NONE)

        override fun onVoiceClose() = dictation.close()

        override fun onOneHand(hand: KeyboardFit.Hand) = keepTo(hand)

        override fun onFloatToggle() = play(if (prefs.floating) Pinch.Step.DOCK else Pinch.Step.FLOAT)

        override fun onSplitToggle() = play(if (prefs.split(wide(), resources.tabletSideways())) Pinch.Step.JOIN else Pinch.Step.SPLIT)

        override fun onFeelToggle(tool: Toolbar.Tool): Int? {
            val context = this@NgoSenIme
            val kb = keyboard ?: return null
            if (tool == Toolbar.Tool.SOUND) prefs.keySounds = !prefs.keySounds else prefs.vibrate = !prefs.vibrate
            currentInputEditorInfo?.let(::showFeel)
            if (tool == Toolbar.Tool.VIBRATION) {
                if (!prefs.vibrate) return null
                KeyFeel.tap(kb)
                return R.string.tool_vibration_silent.takeIf { !KeyFeel.phoneVibrates(context) }
            }
            if (!prefs.keySounds) return null
            // The clips are still loading.
            val field = currentInputEditorInfo
            kb.postDelayed({
                if (prefs.keySounds && isInputViewShown && currentInputEditorInfo === field) {
                    sounds.down(Layouts.LETTERS.rows[1].keys[4], Layouts.LETTERS)
                }
            }, SAMPLE_DELAY_MS)
            val media = KeySounds.followsMedia(prefs.keySound, prefs.keySoundsWhenSilent)
            if (!KeySounds.phoneSilent(context, media)) return null
            return if (media) R.string.tool_sound_silent_media else R.string.tool_sound_silent
        }

        override fun onSwitchKeyboard() {
            getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
        }

        override fun onOneHandToggle() =
            onOneHand(if (keyboard?.hand == KeyboardFit.Hand.BOTH) prefs.oneHandSide else KeyboardFit.Hand.BOTH)

        override fun onPick(word: String) {
            // Written first, a character waiting for its finger would hide the word from the pick.
            val there = waitingInPlace()
            if (composer.pick(word)) {
                // The keys typed so far are not the word the user meant: teach nothing from them.
                learner.reset()
                // A letter belonged to the word replaced; a mark (a full stop) follows it.
                followEdit(there && keyboard?.waitingEndsWord == true)
            } else {
                keyboard?.resolvePending(commit = true)
            }
            updateShift()
        }

        override fun onTakeBack(fix: Composer.Fix) {
            // A waiting character written first would end what the take-back undoes.
            val there = waitingInPlace()
            composer.takeBack(fix)
            followEdit(there)
            updateShift()
        }

        override fun onTakeOffer(offer: Composer.Offer) {
            // A waiting character written first would end the offer.
            val there = waitingInPlace()
            composer.takeOffer(offer)
            followEdit(there)
            updateShift()
        }

        override fun onBackWanted(wanted: Boolean) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            val dispatcher = window?.onBackInvokedDispatcher ?: return
            val callback = backCallback as OnBackInvokedCallback?
            if (wanted && callback == null) {
                // Apps with predictive back never send the Back key to onKeyDown: ask for it here,
                // ahead of the service's own handler, which hides the keyboard.
                val leave = OnBackInvokedCallback { frame?.back() }
                dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, leave)
                backCallback = leave
            } else if (!wanted && callback != null) {
                dispatcher.unregisterOnBackInvokedCallback(callback)
                backCallback = null
            }
        }

        override fun onPaste(text: String) {
            userTyped()
            keyboard?.resolvePending(commit = true)
            composer.paste(text)
            // No keys were typed for it: nothing to teach the key chooser.
            learner.reset()
            updateShift()
        }

        // Written as it is, like a paste: the word being typed is finished first.
        override fun onEmoji(emoji: String) {
            onPaste(emoji)
        }

        override fun onPastePicture(picture: ClipHistory.Picture): Boolean {
            userTyped()
            keyboard?.resolvePending(commit = true)
            learner.reset()
            val ic = currentInputConnection
            val what = ClipDescription(getString(R.string.clips_picture), arrayOf(picture.mime))
            val taken = ic != null && ClipPictures.give(picture) { uri ->
                // An app may throw at what it declared it takes; that must not stop the keyboard.
                runCatching {
                    ic.commitContent(InputContentInfo(uri, what), InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)
                }.getOrDefault(false)
            }
            // An editor may write the picture into its text: the word before it is read again.
            composer.caretMoved(-1, -1)
            updateShift()
            return taken
        }

        override fun onKeepPictures(keep: Boolean) {
            prefs.clipPictures = keep
            // The copy the question was about is still on the clipboard.
            if (!keep || Clips.pictureMissed != Clips.judged) return
            Clips.judged = 0L
            keepClip()
        }

        override fun onBackspace() = this@NgoSenIme.onBackspace()

        // As on the iPhone: before Space the emoji takes the word's place (Backspace gives it
        // back), after it the emoji follows the word.
        // Neither falls back to a plain paste: with the text moved on, that could overwrite a
        // selection or land away from the word.
        override fun onEmojiOffer(emoji: String, word: EmojiWord): Boolean {
            userTyped()
            val there = waitingInPlace()
            val done = if (word.typing) composer.swapWord(emoji) else composer.appendEmoji(word.word, emoji)
            when {
                !done -> keyboard?.resolvePending(commit = true)
                // A letter waiting was part of the word the emoji replaced; a mark, or anything
                // typed after a Space, follows the emoji.
                word.typing -> followEdit(there && keyboard?.waitingEndsWord == true)
                else -> followEdit(there)
            }
            return done
        }

        override fun onSearchStarted() {
            startQuery()
            val kb = keyboard ?: return
            pageBeforeSearch = kb.page
            updateLetters()
            kb.showLetters()
            // The search takes taps only: a swipe there would swallow the letter keys it crossed.
            kb.swipes = false
            showLabels()
            // Words to search are not a sentence: no capital to start them.
            kb.shift.autoCapitalize(false)
            kb.invalidate()
            // Taps in the search are not the field's typing: the touch habits learn none of them.
            learnerBeforeSearch = learner.enabled
            learner.enabled = false
            learner.reset()
        }

        override fun onSearchCleared() {
            // The waiting character belonged to the query cleared.
            keyboard?.resolvePending(commit = false)
            startQuery()
            frame?.searchFor("")
        }

        override fun onSearchEnded() {
            learner.enabled = learnerBeforeSearch
            pageBeforeSearch?.let { keyboard?.page = it }
            pageBeforeSearch = null
            updateSwipes()
            updateShift()
        }
    }

    // The emoji search's own typing, made on its first use.
    private var emojiQuery: EmojiQuery? = null

    // What the search changed, put back when it ends.
    private var pageBeforeSearch: Layout? = null
    private var learnerBeforeSearch = false

    private fun startQuery() {
        val q = emojiQuery ?: EmojiQuery().also { emojiQuery = it }
        // BiAn searches in Telex: a search has no key labels to go by.
        q.start(if (prefs.method == Method.VNI) Core.VNI else Core.TELEX, !prefs.english)
    }

    /** The search the keys type into now, or null when they type into the field. */
    private fun searching(): EmojiQuery? = emojiQuery?.takeIf { frame?.emojiSearching == true }

    private fun typed(q: EmojiQuery, edit: EmojiQuery.() -> Unit) {
        q.edit()
        frame?.searchFor(q.value)
    }

    // The frame's headroom is see-through and holds only key previews: leave it out of the
    // keyboard's area so the app neither shrinks for it nor loses touches there.
    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val f = frame ?: return
        if (!isInputViewShown) return
        val h = host
        if (h != null && h.floating) {
            // The app keeps the whole screen, and every touch that is not on the board.
            val bottom = window.window?.decorView?.height ?: return
            outInsets.contentTopInsets = bottom
            outInsets.visibleTopInsets = bottom
            outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
            h.boardInWindow(board)
            outInsets.touchableRegion.set(board)
            return
        }
        outInsets.contentTopInsets += f.headroom
        outInsets.visibleTopInsets += f.headroom
    }

    private var host: FloatHost? = null
    private val board = Rect()

    private val floatListener = object : FloatHost.Listener {
        override fun onDock() = play(Pinch.Step.DOCK)

        override fun pinchStep(spread: Boolean): Pinch.Step? {
            val kb = keyboard ?: return null
            return Pinch.step(
                spread,
                floating = prefs.floating,
                split = kb.splitFor(kb.width),
                canSplit = kb.splitFits(kb.width),
                oneHand = kb.handNow() != KeyboardFit.Hand.BOTH,
            )
        }

        override fun onShape(step: Pinch.Step) = when (step) {
            Pinch.Step.FLOAT -> float(true)
            Pinch.Step.DOCK -> float(false)
            Pinch.Step.SPLIT -> split(true)
            Pinch.Step.JOIN -> split(false)
            Pinch.Step.WIDEN -> keepTo(KeyboardFit.Hand.BOTH)
        }

        override fun onShaping(on: Boolean) {
            shaping = on
            glass?.wanted = wantsGlass()
        }

        override fun onMoving() {
            frame?.stopRepeats()
            keyboard?.resolvePending(commit = true)
            keyboard?.cancelTouches()
        }

        override fun onMoved(spot: FloatFit.Spot) = prefs.setFloatSpot(landscape(), spot)
    }

    private fun keepTo(hand: KeyboardFit.Hand) {
        // A letter still held belongs to the keys and habits it was typed on: settled first,
        // and no other finger acts on keys that are about to move.
        keyboard?.resolvePending(commit = true)
        keyboard?.cancelTouches()
        prefs.oneHand = hand
        keyboard?.hand = hand
        frame?.handChanged()
        useMode(lift = true)
    }

    /** Parts the keys in two halves, or puts them together. */
    private fun split(on: Boolean) {
        // As for one hand: a held letter is settled before the keys move.
        keyboard?.resolvePending(commit = true)
        keyboard?.cancelTouches()
        prefs.setSplit(wide(), resources.tabletSideways(), on)
        keyboard?.split = on
        frame?.handChanged()
        useMode(lift = true)
    }

    /** Plays [step] with the keyboard moving there, as the tool grid's buttons do. */
    private fun play(step: Pinch.Step) {
        // A held Backspace must not go on deleting while the board moves.
        floatListener.onMoving()
        frame?.handChanged()
        host?.play(step)
    }

    /** Takes the keyboard off the screen's edge as a small board, or puts it back. */
    private fun float(on: Boolean) {
        // As for one hand: a held letter is settled before the keys move.
        floatListener.onMoving()
        prefs.floating = on
        frame?.closeClips()
        frame?.closeEmoji()
        host?.floating = on
        showEdgeButtons(!on)
        glass?.wanted = wantsGlass()
        frame?.handChanged()
        updateSwipes()
        useMode(lift = true)
    }

    /**
     * With gesture navigation Android draws buttons of its own along this window's bottom edge.
     * Under a floating board they would lie over the app, and count as a keyboard there: the
     * board's row has them instead. With the three buttons they stay, Back being one of them.
     */
    private fun showEdgeButtons(shown: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val w = window.window ?: return
        val insets = w.decorView.rootWindowInsets ?: return
        val strip = WindowInsets.Type.captionBar()
        val bars = insets.getInsets(WindowInsets.Type.navigationBars()).let { maxOf(it.left, it.right, it.bottom) }
        val hides = !shown && !Toolbar.systemHides(0f, bars / resources.displayMetrics.density)
        w.insetsController?.run { if (hides) hide(strip) else show(strip) }
        val had = insets.getInsetsIgnoringVisibility(strip).bottom > 0
        frame?.floatStrip?.switches = hides && had && shouldOfferSwitchingToNextInputMethod()
    }

    private var glass: Glass? = null

    // The blur is a pane measured from the keyboard at rest.
    private var shaping = false

    private fun glassFor(): Glass = glass ?: Glass(window.window!!) { frame?.glass = it }.also {
        it.wanted = wantsGlass()
        it.shown = isInputViewShown
        glass = it
    }

    /**
     * A photo and rendered keycaps need their own board behind them; a floating board stays solid,
     * as the blur is a full-width pane.
     */
    private fun wantsGlass() = !shaping && prefs.glass && !prefs.floating && prefs.photo == null && !prefs.keyTint.glazed

    /** The keys lie on their plain colour until the photo is read, and when it cannot be. */
    private fun showPhoto() {
        val f = frame ?: return
        val look = prefs.photo
        if (look == null) {
            f.photo = null
            Photos.release()
            return
        }
        if (f.photo?.look == look) return
        Photos.load(this, look.version) { photo ->
            if (frame !== f || prefs.photo != look) return@load
            f.photo = photo?.let { PhotoBoard(f.context, it, look, resources.getDimensionPixelSize(R.dimen.keyboard_bar)) }
        }
    }

    /** From Android 15 the keyboard paints behind the navigation bar, whose buttons must show on it. */
    private fun barButtonsOn(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        val light = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.window?.insetsController?.setSystemBarsAppearance(if (KeyContext.dark(context)) 0 else light, light)
    }

    override fun onWindowShown() {
        super.onWindowShown()
        // The insets, which tell whether there are any, are known by now.
        showEdgeButtons(!prefs.floating)
        glass?.shown = true
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        glass?.shown = false
    }

    // The colours the input view was made in: views take theirs as they are made.
    private var colours = KeyColours.PHONE
    private var tint = KeyTint.JADE

    override fun onCreateInputView(): View {
        // A view made again while a copy was selected leaves nothing to deselect.
        barActions.onBackWanted(false)
        colours = prefs.keyColours
        tint = prefs.keyTint
        val context = KeyContext.of(this, android.R.style.Theme_DeviceDefault_InputMethod, colours, tint)
        barButtonsOn(context)
        val kb = KeyboardView(context, this)
        kb.chooser = chooser
        kb.learner = learner
        kb.sounds = sounds
        kb.rankKeys = composer::rankKeys
        kb.onLearned = { book.changed() }
        kb.onLift = book.lift
        keyboard = kb
        composer.shift = kb.shift.mode
        kb.shift.onChange = {
            composer.shift = it
            kb.shiftChanged()
        }
        val made = InputFrame(context, kb, barActions).also {
            frame = it
            glassFor().attach(it)
            it.glass = glass?.active == true
            it.glassPercent = prefs.glassPercent
            showPhoto()
            it.clips = Clips.history
            it.askPictures = { prefs.clipPictures == null && Clips.pictureMissed != 0L }
            it.pictureTooBig = { Clips.pictureTooBig != 0L && Clips.pictureTooBig == Clips.judged }
            Clips.shown = pictureShown
            it.chips = chips?.views.orEmpty().takeIf { fill.shows }.orEmpty()
            it.showSuggestions(composer.suggestions)
            // No announcement for a change made while the frame was away.
            it.showTakeBack(composer.fix, announce = false)
            it.showOffer(composer.offer, announce = false)
            it.showVoice(dictation.state)
        }
        return FloatHost(context, made, floatListener).also {
            it.spot = prefs.floatSpot(landscape())
            it.floating = prefs.floating
            host = it
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        host?.finish()
        session++
        // A key still held would type into whichever field comes next when it lifts.
        keyboard?.cancelTouches()
        dictation.leave()
        frame?.closeClips()
        frame?.closeEmoji()
        frame?.closeTools()
        // Learning may have just been turned off in the settings, before this field restarts.
        if (!prefs.learnWords) learned.learnHere(Learning.OFF)
        // A message mostly ends with the app's Send button, not a full stop: end the sentence
        // so it is learned, then save, as the process may be killed while hidden.
        composer.leave()
        startedFor = null
        learned.save()
        book.save()
        super.onFinishInputView(finishingInput)
    }

    // Where the character waiting for its finger would be written: the field's session, whether
    // it was typed into the emoji search, and the caret when it landed (null when not known).
    private var session = 0
    private var waitSession = -1
    private var waitSearching = false
    private var waitMark: Composer.Mark? = null

    override fun onWaitStarted() {
        // Words still being heard would move the caret from under the character.
        dictation.keyDown()
        waitSession = session
        waitSearching = searching() != null
        waitMark = if (waitSearching) null else composer.mark()
    }

    // The search's typing is its own: only the app's caret can move under a key for the app.
    override fun slipFixed() = composer.slipFixed

    override fun waitingStillThere(): Boolean {
        if (waitSession != session || waitSearching != (searching() != null)) return false
        val mark = waitMark ?: return true
        return composer.stillAt(mark)
    }

    /** Whether a character waits and could still be written where it was typed. */
    private fun waitingInPlace() = keyboard?.waiting == true && waitingStillThere()

    /**
     * After an edit of the keyboard's own (a pick, a take-back, an emoji): the waiting character
     * follows it where it now goes when [keep], and is dropped otherwise.
     */
    private fun followEdit(keep: Boolean) {
        val kb = keyboard ?: return
        if (!kb.waiting) return
        if (keep) onWaitStarted()
        // The edit leaves a caret; a selection there now is the app's, not for the key to replace.
        kb.resolvePending(commit = keep && waitMark?.caret != false)
    }

    /**
     * Chuẩn, or the lift mode ("Kiểu iPhone"), each with its own touch habits: the lift mode
     * learns where a finger chose its key, not where it landed.
     */
    private fun useMode(lift: Boolean) {
        val kb = keyboard ?: return
        // One thumb lands otherwise than two: keys kept to a side learn apart, as a small board's do.
        // The window's width: just docked, the keys still have the small board's.
        val width = host?.width?.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        if (book.use(lift, kb.handFor(width), kb.floating, kb.splitFor(width), landscape(), wide())) useHabits()
        kb.onLift = lift
    }

    /** The keys choose by, and teach, the habits the book has in use now. */
    private fun useHabits() {
        chooser = KeyChooser(book.habits)
        // Switched within a field (a password one too): the field's say on learning still holds.
        val enabled = learner.enabled
        learner = TouchLearner(book.habits).also { it.enabled = enabled }
        keyboard?.chooser = chooser
        keyboard?.learner = learner
    }

    private fun updateLetters() {
        // The emoji search types Telex.
        val vietnamese = fieldVietnamese && !prefs.english && searching() == null
        keyboard?.letters = prefs.method.letters(prefs.digitRow, vietnamese)
    }

    private fun wide() = KeyboardFit.splitAtFirst(resources.configuration.smallestScreenWidthDp)

    private fun landscape() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun applyMethod() {
        val method = prefs.method
        val core = when (method) {
            Method.TELEX -> Core.TELEX
            Method.VNI -> Core.VNI
            Method.BIAN -> Core.BIAN
        }
        engine.setMethod(core)
        engine.setBian(prefs.bianLevel, prefs.bianWritesY)
        engine.setPrefersEnglish(prefs.prefersEnglish)
        keyboard?.method = method
        keyboard?.otherMethod = prefs.otherMethod
        frame?.methodChanged()
        updateLetters()
    }

    // Sideways, the default is a full-screen editor that hides the app; keep the app in view and
    // let KeyboardView cap its own height instead.
    // What a password manager, or another autofill service, offers for the field. Android 11 on;
    // before it the services show their own menu.
    private val fill = FillOffer()
    private var chips: InlineChips? = null

    private fun showChips() {
        frame?.chips = chips?.views.orEmpty().takeIf { fill.shows }.orEmpty()
    }

    /**
     * Asked as input starts, before the keys show. No request leaves the service its own menu;
     * after one, nothing but the bar shows its suggestions.
     */
    @SuppressLint("NewApi") // Android 11 on
    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? {
        // A physical keyboard types with no bar on screen.
        if (!onEvaluateInputViewShown()) return null
        return InlineStyle.request(KeyContext.of(this, android.R.style.Theme_DeviceDefault_InputMethod, prefs.keyColours, prefs.keyTint))
    }

    @SuppressLint("NewApi") // Android 11 on
    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        val offered = response.inlineSuggestions
        if (offered.isNotEmpty()) {
            fill.offered(selStart)
            composer.filledTo = fill.filledTo
        }
        val shown = chips ?: InlineChips(this, ::showChips).also { chips = it }
        shown.show(offered)
        return true
    }

    /** Text that came with no key typed is what a suggestion filled in; none left, as it opened. */
    private fun followFill(start: Int, end: Int) {
        fill.caretAt(minOf(start, end))
        fill.allSelected = fill.filledTo > 0 && start != end && minOf(start, end) == 0 &&
            currentInputConnection?.getTextAfterCursor(1, 0)?.isEmpty() == true
        if (fill.asksEmpty && start == 0 && end == 0 && emptyField()) {
            fill.emptied()
            showChips()
        }
        composer.filledTo = fill.filledTo
    }

    // Both sides: the report may be an older one than the last key.
    private fun emptyField(): Boolean {
        val ic = currentInputConnection ?: return false
        return ic.getTextBeforeCursor(1, 0)?.isEmpty() == true && ic.getTextAfterCursor(1, 0)?.isEmpty() == true
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    // Whether this field takes marks at all; the space bar's switch decides within that.
    private var fieldVietnamese = true

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        fill.field(restarting)
        composer.filledTo = fill.filledTo
        if (!restarting) chips?.drop()
        // A new or restarted field is set up again before a physical key types into it.
        startedFor = null
        restarted = restarting
        placesText = true
        // The EditorInfo's caret is current only when input starts in a new field: a reshow gets
        // the old EditorInfo, and so may a restart (a rotation), where the caret is then unknown
        // until the next selection report. Unknown, the text read is taken as all there is.
        selStart = if (restarting) -1 else minOf(attribute.initialSelStart, attribute.initialSelEnd)
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (keyboard != null && (colours != prefs.keyColours || tint != prefs.keyTint)) {
            keyboard?.cancelTouches()
            setInputView(onCreateInputView())
        }
        session++
        // The words underlined belong to the connection before this one.
        dictation.leave(keepBar = restarting && voiceFits(info))
        // A restarted field comes without onFinishInputView: a character still waiting belongs
        // to the field before.
        keyboard?.resolvePending(commit = false)
        // A trackpad still held knew the text of the field before; dropped first, so ending it
        // settles nothing in this one.
        pad = null
        keyboard?.fieldChanged(same = restarting)
        // A new field opens on the keys. Before its page is chosen: leaving the emoji search
        // puts back the page it started on, which must not replace this field's.
        frame?.closeEmoji()
        val kb = keyboard ?: return
        startField(info, minOf(info.initialSelStart, info.initialSelEnd), restarting)
        // An app that restarts input as the text changes reports the caret only here.
        if (restarting) followFill(info.initialSelStart, info.initialSelEnd)
        showFeel(info)
        // Someone beside the user could read a password letter by letter from the bubble.
        kb.previewEnabled = prefs.keyPreview && !FieldKind.password(info.inputType)
        glass?.wanted = wantsGlass()
        frame?.glassPercent = prefs.glassPercent
        showPhoto()
        kb.keyHeight = prefs.keyHeight(landscape())
        kb.holdMs = prefs.holdMs
        kb.holdSymbols = prefs.holdSymbols
        // Keys typed into the emoji search go to its own word, not the field's.
        kb.letterBefore = { searching().let { q -> if (q != null) q.letterBefore() else composer.letterBefore() } }
        kb.previewOf = { key -> searching().let { q -> if (q != null) q.preview(key) else composer.preview(key) } }
        kb.labelPercent = prefs.labelPercent
        kb.lettering = Lettering.of(this, prefs.keyFont)
        kb.lotusV = prefs.lotusV
        kb.raiseDp = prefs.raiseDp(landscape())
        kb.hand = prefs.oneHand
        kb.split = prefs.split(wide(), resources.tabletSideways())
        kb.pinches = prefs.pinches
        host?.pinches = prefs.pinches
        kb.sidewaysWidth = prefs.sidewaysWidth(resources.tabletSideways())
        kb.english = prefs.english
        val pad = FieldKind.pad(info.inputType)
        // A phone field restarted after formatting what was typed stays on its symbols page.
        val keepSymbols = restarting && pad === Layouts.PHONE && kb.page === Layouts.PHONE_SYMBOLS
        if (!keepSymbols) pad?.let { kb.page = it } ?: kb.showLetters()
        kb.enterLabel = enterLabel(info)
        frame?.haptics = prefs.vibrate
        frame?.toolsChosen = prefs.toolbar
        frame?.toolGrid = prefs.toolGrid
        frame?.emojiSize = prefs.emojiSize
        frame?.quiet()
        frame?.closeClips()
        frame?.closeTools()
        if (!prefs.clipHistory) Clips.forget(this)
        ClipPictures.tidy()
        frame?.pictureTypes = info.contentMimeTypes?.toList().orEmpty()
        // Before what refreshes the offer: its buttons depend on the field.
        frame?.takesNumbers = FieldKind.takesNumbers(info.inputType)
        frame?.keepsNumber = { FieldKind.keeps(info.inputType, it) }
        frame?.clipsAllowed = prefs.clipHistory && !locked() && !FieldKind.password(info.inputType)
        if (!restarting) {
            keepMissedClip(info)
            val numbers = frame?.clipsAllowed == true && FieldKind.takesNumbers(info.inputType)
            Clips.history.fieldOpened(if (numbers) ({ FieldKind.keeps(info.inputType, it) }) else null)
        }
        frame?.refreshOffer()
        frame?.voiceAllowed = voiceFits(info) && voiceWorks()
        frame?.undoAllowed = undoes(info)
        // "Kiểu iPhone" is the way keys press: a character writes as its finger lifts. Chuẩn stays
        // in the code, with its own habits, but no setting reaches it.
        useMode(lift = true)
        learner.reset()
        learner.enabled = !FieldKind.password(info.inputType) &&
            info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING == 0
        frame?.emojiAllowed = !FieldKind.password(info.inputType)
        frame?.emojiSuggesting = prefs.emojiSuggest && fieldSuggests && !FieldKind.password(info.inputType)
        // Whoever holds a locked phone should not see which emoji its owner sends.
        frame?.emojiRemembers = learner.enabled && !locked()
        frame?.emojiLearnsWords = fieldLearns && learner.enabled && !locked()
        fieldSwipes = FieldKind.swipes(info.inputType, info.imeOptions)
        updateSwipes()
        updateShift()
    }

    // Whether this field could take a swiped word: see FieldKind.swipes.
    private var fieldSwipes = false

    /**
     * Swiping writes words only where marks are typed (not English), when the user turned it on or
     * over the floating board, whose keys are small and one thumb's.
     */
    private fun updateSwipes() {
        // The core writes no swiped word in BiAn, whose keys are no letters of the word.
        val wanted = (prefs.swipeTyping || prefs.floating) && prefs.method != Method.BIAN
        keyboard?.swipes = wanted && fieldSwipes && fieldVietnamese && !prefs.english &&
            frame?.emojiSearching != true
        updateLetters()
        showLabels()
    }

    /** In BiAn, shows on the keys what they mean at this place in a word, and the words a key would end. */
    private fun showLabels() {
        val kb = keyboard ?: return
        // The emoji search types Telex.
        val now = if (searching() == null) composer.keyLabels() else null
        kb.asTyped = searching() == null && composer.asTyped
        kb.holdMarks = now == null
        kb.labels = now?.takeIf { prefs.bianLabels }
        frame?.showEnds(if (now != null && prefs.suggestWords && fieldSuggests) now.words.map { it.second } else emptyList())
    }

    override fun onSwiped(swipe: Swipe) {
        if (searching() != null) return
        userTyped()
        // A swiped word is letters: it ends dictation as a typed letter does.
        keyAfterSpeech("", letters = true)
        composer.swipe(swipe)
    }

    // The field the composer and engine were last set up for, by the keys on screen or by a
    // physical keyboard typing with no keys shown; null once it was left.
    private var startedFor: EditorInfo? = null
    private var fieldSuggests = false

    // Whether the field now open is the one before, started over.
    private var restarted = false

    // The app and field typed in last.
    private var lastPlace: Pair<String?, Int>? = null
    private var fieldLearns = false

    /** What a key does when touched in the field of [info], as the settings have it now. */
    private fun showFeel(info: EditorInfo) {
        keyboard?.haptics = prefs.vibrate
        KeyFeel.level = prefs.vibrateLevel
        sounds.use(
            prefs.keySound.takeIf { prefs.keySounds },
            prefs.keySoundVolume,
            prefs.keySoundsWhenSilent,
            plain = FieldKind.password(info.inputType),
        )
        frame?.feels = setOfNotNull(
            Toolbar.Tool.SOUND.takeIf { prefs.keySounds },
            Toolbar.Tool.VIBRATION.takeIf { prefs.vibrate },
        )
    }

    /**
     * Sets the composer and engine up for the field [info], with the caret at [caret]: what
     * typing needs whether the keys are on screen or a physical keyboard types.
     */
    private fun startField(info: EditorInfo, caret: Int, restarting: Boolean = false) {
        startedFor = info
        // Some search fields finish and start again as their results change.
        val place = info.packageName to info.fieldId
        val sameField = restarting || info.fieldId > 0 && place == lastPlace
        lastPlace = place
        // Settings are read each time a field opens, so changes apply without a restart.
        applyMethod()
        if (learned.store == null && !learned.opening) loadStore()
        // The settings may have changed it since the last field.
        learned.store?.setKeptAfter(prefs.keptAfter)
        val suggesting = FieldKind.suggestions(info.inputType, info.imeOptions)
        fieldSuggests = suggesting
        engine.setSuggesting(suggesting)
        // Before start ends the last field's sentence: a change, as when learning was just turned
        // off, leaves that sentence unlearned rather than learned under the old setting.
        val learnsHere = prefs.learnWords && FieldKind.learns(info.inputType, info.imeOptions)
        fieldLearns = learnsHere
        // A field that may not learn keeps what others counted: only the user's switch drops it.
        learned.learnHere(Learning.of(prefs.learnWords, learnsHere))
        composer.learnedHere = learnsHere
        composer.address = FieldKind.address(info.inputType, info.imeOptions)
        fieldVietnamese = FieldKind.vietnamese(info.inputType)
        composer.plainChosen = fieldVietnamese && prefs.english
        if (composer.plainChosen) loadEnglish()
        // A selection may run backwards; a key replaces it from its first end.
        composer.start(caret, fieldVietnamese && !prefs.english, sameField)
        composer.sendsMessages = !FieldKind.search(info.imeOptions)
        // After start, which ends the last field's sentence under that field's setting. Only where
        // keys reach the engine: off forgets the words seen once, and every switch of apps passes
        // through a field of no type.
        if (fieldVietnamese) {
            engine.setCountingPlainWords(learnsHere && FieldKind.countsTypedWords(info.inputType, info.imeOptions))
        }
        val changes = FieldKind.changes(info.inputType, info.imeOptions)
        TypingSetup(
            addsMarks = prefs.addsMarks,
            fixTypos = prefs.fixTypos,
            fixing = prefs.fixing,
            fixMisspellings = prefs.fixMisspellings && FieldKind.fixesMisspellings(info.inputType, info.imeOptions),
            changes = changes,
            suggesting = suggesting,
            offersWords = prefs.suggestWords,
            doubleSpacePeriod = prefs.doubleSpacePeriod && !FieldKind.search(info.imeOptions),
            shorthand = if (prefs.chatShorthand && changes) CoreShorthand.handle(filesDir) else 0L,
            macros = if (prefs.chatShorthand && changes) Shortcuts.pairs(filesDir) else "",
        ).applyTo(engine, composer)
        // A web address typed here turns learning off until the next field: searches typed
        // before it are learned, the address and what comes after it in this field are not.
        composer.onAddress = {
            learned.learnHere(Learning.of(prefs.learnWords, false))
            composer.learnedHere = false
        }
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        frame?.selectionChanged(newSelStart != newSelEnd)
        if (dictation.live || dictation.composing) {
            if (!dictation.stillThere()) {
                // The user went elsewhere, or the app sent the message and cleared the field.
                dictation.leave(keepBar = true)
            } else if (dictation.composing) {
                // The underlined words growing: the composer hears of them once they are final.
                selStart = minOf(newSelStart, newSelEnd)
                return
            }
        }
        // A character waiting for its finger is checked against the caret when it is written:
        // a report may be late, or one of our own that the editor handled (Backspace).
        followFill(newSelStart, newSelEnd)
        composer.selectionChanged(newSelStart, newSelEnd)
        selStart = minOf(newSelStart, newSelEnd)
        // The keyboard never selects text: a selection is the user about to replace what was typed.
        if (newSelStart != newSelEnd) learner.corrected()
        updateShift()
    }

    /** Where the selection starts, as the editor last said; -1 when not known. */
    private var selStart = -1

    /** Capitalize at the start of a sentence when the field asks for it. */
    private fun updateShift() {
        val kb = keyboard ?: return
        val info = currentInputEditorInfo ?: return
        // Decided from the text, not asked of the editor: see AutoCaps.
        val caps = info.inputType != InputType.TYPE_NULL && autoCaps(info.inputType)
        kb.shift.autoCapitalize(caps)
        kb.invalidate()
    }

    /** One editor round trip per caret move, as getCursorCapsMode was. */
    private fun autoCaps(inputType: Int): Boolean {
        // Inside a word the editor confirmed, the letter before the caret decides: no round trip.
        if (!dictation.spaceDue()) composer.letterBeforeCaret()?.let { return AutoCaps.here(inputType, it.toString(), starts = prefs.autoCaps) }
        return currentInputConnection?.getTextBeforeCursor(CAPS_LOOKBACK, 0).let { before ->
            // A letter after spoken words gets its space as it is typed.
            AutoCaps.here(inputType, if (before != null && dictation.spaceDue()) "$before " else before, selStart, prefs.autoCaps)
        }
    }

    private fun enterLabel(info: EditorInfo): String? {
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return null
        val res = when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_GO -> R.string.enter_go
            EditorInfo.IME_ACTION_SEARCH -> R.string.enter_search
            EditorInfo.IME_ACTION_SEND -> R.string.enter_send
            EditorInfo.IME_ACTION_NEXT -> R.string.enter_next
            EditorInfo.IME_ACTION_DONE -> R.string.enter_done
            EditorInfo.IME_ACTION_PREVIOUS -> R.string.enter_previous
            else -> return null
        }
        return getString(res)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        // Back leaves selecting in the clipboard panel before it hides the keyboard.
        if (keyCode == KeyEvent.KEYCODE_BACK && isInputViewShown && frame?.back() == true) return true
        if (hardKey(event)) {
            hardDown += keyCode
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        // The app saw no down for a key typed here, so it gets no up either.
        if (hardDown.remove(keyCode)) return true
        return super.onKeyUp(keyCode, event)
    }

    // Physical keys typed here whose up is still to come.
    private val hardDown = HashSet<Int>()

    /**
     * Types a key of a physical keyboard through the engine, so Telex and VNI work there too,
     * with the keys on screen or not; false for a key the app or the system should have.
     */
    private fun hardKey(event: KeyEvent): Boolean {
        // Keys from the screen or sent by an app come from the virtual device: only real ones.
        if (event.deviceId == KeyCharacterMap.VIRTUAL_KEYBOARD || event.isSystem) return false
        val info = currentInputEditorInfo ?: return false
        if (currentInputConnection == null || info.inputType == InputType.TYPE_NULL) return false
        val shortcut = event.isCtrlPressed || event.isAltPressed || event.isMetaPressed || event.isFunctionPressed
        val key = HardKey.of(event.keyCode, event.unicodeChar, shortcut)
        if (key == HardKey.Pass) return false
        // With a physical keyboard Android may never show the keys, so no field was set up.
        if (startedFor !== info) startField(info, selStart, restarted)
        when (key) {
            is HardKey.Text -> onText(key.text, Touch.NONE)
            HardKey.Backspace -> onBackspace()
            HardKey.Enter -> onEnter()
            HardKey.Pass -> Unit
        }
        return true
    }

    override fun onFinishInput() {
        // A field typed into with a physical keyboard alone never ends through onFinishInputView.
        if (startedFor != null) {
            composer.leave()
            learned.save()
            startedFor = null
        }
        hardDown.clear()
        super.onFinishInput()
    }

    override fun onText(text: String, near: Touch) {
        searching()?.let { return typed(it) { text(text, near) } }
        userTyped()
        keyAfterSpeech(text)
        composer.text(text, near)
    }

    override fun onBackspace() {
        searching()?.let { return typed(it) { backspace() } }
        // With nothing to delete the field stays as it opened, and no report would say so.
        if (!(fill.shows && chips?.views?.isNotEmpty() == true && emptyField())) userTyped()
        keyAfterSpeech("")
        composer.backspace()
    }

    override fun onDeleteWord(): Boolean {
        searching()?.let {
            typed(it) { deleteWord() }
            return true
        }
        userTyped()
        keyAfterSpeech("")
        return composer.deleteWord()
    }

    // Typing means the copy just made was not wanted here, nor what autofill offers: the strip
    // goes back to suggestions.
    private fun userTyped() {
        typedSince = true
        // Noted before any suggestion came too: a late one must not take typed text for filled.
        fill.typed()
        composer.filledTo = fill.filledTo
        if (chips != null) showChips()
        if (Clips.history.offered == null) return
        Clips.history.dismissOffer()
        frame?.refreshOffer()
    }

    override fun onSwap(alt: String) {
        searching()?.let { return typed(it) { swapLast(alt) } }
        composer.swapLast(alt)
    }

    override fun onEnter() {
        // The results are already in view: Enter ends the search, back to the panel.
        if (frame?.emojiSearching == true) {
            frame?.back()
            return
        }
        userTyped()
        // The message may go with this key: the microphone must not stay on after it.
        dictation.close()
        dictation.forgetTail()
        if (!composer.enter()) return
        val info = currentInputEditorInfo
        val action = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        val noAction = info == null || info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0 ||
            action == EditorInfo.IME_ACTION_NONE || action == EditorInfo.IME_ACTION_UNSPECIFIED
        if (noAction) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        } else {
            currentInputConnection?.performEditorAction(action)
        }
    }

    override fun onTab() {
        // The emoji search is a line of its own: a tab would go to the field behind it.
        if (searching() != null) return
        userTyped()
        keyAfterSpeech("")
        // A key moves a form to its next field, and it would leave a note as well: that takes text.
        if (multiLine()) return composer.paste("\t")
        composer.endWord()
        sendDownUpKeyEvents(KeyEvent.KEYCODE_TAB)
    }

    override fun onCtrl() {
        if (searching() != null) return
        userTyped()
        composer.tapAsTyped()
        updateShift()
    }

    override fun onEnterHeld(): Boolean {
        val f = frame ?: return false
        dictation.close()
        f.openEmoji()
        return f.emojiOpen
    }

    /**
     * The text the trackpad moves through and where its caret is, absolute: read once as it
     * starts, since moving the caret changes no text. [text] is null when the editor would not
     * say; the caret then moves by arrow keys alone.
     */
    private class PadCaret(val text: String?, val offset: Int, var at: Int) {
        // Where a selection began, or -1.
        var anchor = -1
        val end: Int get() = offset + (text?.length ?: 0)

        // Whether the caret was moved, so its word ends.
        var moved = false

        // Whether arrows were sent: some editors (Flutter) handle them late, so [at] is read again.
        var arrowed = false

        // Where an arrow up was sent from that was not seen to move yet, or -1.
        var upFrom = -1

        // Whether the caret went across since the last arrow up or down.
        var across = false
    }

    private var pad: PadCaret? = null

    // Where the selection made with the editing panel's arrows began, or -1.
    private var editAnchor = -1

    // Whether the panel moved the caret across since it last moved it up or down.
    private var editAcross = false

    override fun onTrackpad(on: Boolean) {
        val was = pad
        pad = null
        if (!on) {
            // Settled now, not when the editor's report comes: a key typed right after the lift
            // would otherwise go to the word before the caret moved.
            if (was?.moved == true) {
                val s = field.selection()
                composer.caretMoved(s?.first ?: -1, s?.second ?: -1)
            }
            return
        }
        // The emoji search types into its own box: the app's caret is not the one in view.
        if (searching() != null) return
        dictation.halt()
        dictation.forgetTail()
        pad = snapshot(-1)
    }

    /** The field's text and caret, or a caret moved by arrows alone; [at] keeps a caret already known. */
    private fun snapshot(at: Int): PadCaret? {
        val ic = currentInputConnection ?: return null
        val t = ic.getExtractedText(ExtractedTextRequest(), 0)
        val text = t?.text
        // The editor's indices are not checked by the platform; a selection may run backwards,
        // its end being the edge that moves.
        return if (t != null && text != null && minOf(t.selectionStart, t.selectionEnd) >= 0 &&
            maxOf(t.selectionStart, t.selectionEnd) <= text.length && t.startOffset >= 0
        ) {
            PadCaret(text.toString(), t.startOffset, if (at >= 0) at else t.startOffset + t.selectionEnd)
        } else {
            PadCaret(null, 0, -1)
        }
    }

    override fun onMoveCaret(columns: Int, lines: Int, select: Boolean) {
        val ic = currentInputConnection ?: return
        var p = pad ?: return
        // An editor may hand over part of a long text; past it, read the part around the caret.
        if (p.text != null && (p.at < p.offset || p.at > p.end)) {
            val anchor = p.anchor
            p = snapshot(p.at)?.takeIf { it.text != null } ?: return
            p.anchor = anchor
            pad = p
        }
        p.moved = true
        if (p.arrowed && p.text != null) {
            p.arrowed = false
            field.selection()?.let { (a, b) -> p.at = if (p.anchor >= 0 && a == p.anchor) b else a }
            // A late arrow up may have run the caret on the first line to the start.
            val from = p.upFrom
            p.upFrom = -1
            if (from >= 0 && Caret.upFromFirstLine(p.text, p.offset, from, p.at)) {
                p.at = from
                ic.setSelection(if (p.anchor >= 0) p.anchor else from, from)
            }
        }
        val text = p.text
        if (text == null) {
            // Not knowing the text, the caret cannot be kept off an end: an arrow there would
            // move the focus out of the field. Asked before each step instead, one step at a time
            // since the editor may handle an arrow late; no selecting.
            if (columns == 0) return
            val room = if (columns < 0) ic.getTextBeforeCursor(1, 0) else ic.getTextAfterCursor(1, 0)
            if (!room.isNullOrEmpty()) arrow(ic, if (columns < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT, false)
            return
        }
        if (select) {
            if (p.anchor < 0) p.anchor = p.at
        } else {
            p.anchor = -1
        }
        if (columns != 0) {
            // Across means as seen: in right-to-left text a step right goes back in the text.
            val step = if (rightToLeft(text, p.at - p.offset)) -columns else columns
            var next = p.offset + Caret.step(text, p.at - p.offset, step)
            // At the edge of the part read: there may be more text past it.
            if (next == p.at) {
                val anchor = p.anchor
                snapshot(p.at)?.takeIf { it.text != null }?.let {
                    it.anchor = anchor
                    it.moved = true
                    p = it
                    pad = it
                    next = it.offset + Caret.step(it.text!!, it.at - it.offset, step)
                }
            }
            if (next != p.at) p.across = true
            p.at = next
            ic.setSelection(if (p.anchor >= 0) p.anchor else p.at, p.at)
        }
        if (lines == 0 || !multiLine()) return
        // Lines are the editor's to know, wrapped as it shows them: arrow keys, which also move a
        // selection's free end. One at either end of the text would move the focus out of the
        // field, and so would one over a selection of all of it: the editor is told the caret first.
        ic.setSelection(if (p.anchor >= 0) p.anchor else p.at, p.at)
        if (p.across) {
            p.across = false
            if (freshColumn(ic, p, p.text ?: text)) {
                // An editor that handles keys late (Google Messages) may still be between the
                // two: each read is a round trip that gives it time. Not dropped after that, as
                // the move would be lost if the finger stops here.
                for (r in 0 until SETTLE_READS) {
                    val (a, b) = field.selection() ?: break
                    if ((if (p.anchor >= 0 && a == p.anchor) b else a) == p.at) break
                    SystemClock.sleep(SETTLE_WAIT_MS)
                }
            }
        }
        repeat(abs(lines)) {
            if (if (lines < 0) p.at <= 0 else p.at >= p.end) return
            arrow(ic, if (lines < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN, p.anchor >= 0)
            p.arrowed = true
            val (a, b) = field.selection() ?: return
            val at = when {
                p.anchor < 0 -> a
                a == p.anchor -> b
                b == p.anchor -> a
                else -> {
                    // The editor keeps a selection's ends in order and moved the other one.
                    p.anchor = a
                    b
                }
            }
            // No move seen: the editor may not have handled the arrow yet, and the next could
            // then be the one at an end.
            if (at == p.at) {
                if (lines < 0) p.upFrom = p.at
                return
            }
            // On the first line an arrow up runs the caret to the start; on an iPhone it stays.
            if (lines < 0 && Caret.upFromFirstLine(p.text ?: text, p.offset, p.at, at)) {
                ic.setSelection(if (p.anchor >= 0) p.anchor else p.at, p.at)
                return
            }
            p.at = at
        }
    }

    /**
     * An arrow across and back, leaving the caret where it is. Some editors keep the column an
     * arrow up or down aims for from the last such arrow and do not drop it when the caret is
     * set (seen on a phone: up from a caret moved left landed where an earlier up had been);
     * an arrow across makes them take the caret's own, as after a hardware keyboard's.
     */
    private fun freshColumn(ic: InputConnection, p: PadCaret, text: String): Boolean {
        // Only inside left-to-right text, where back then forward is sure to return: at an end
        // an arrow could move the focus out of the field, and across a change of direction
        // the two need not undo each other.
        val i = p.at - p.offset
        if (p.at <= 0 || p.at >= p.end || i - 1 !in text.indices || i !in text.indices) return false
        if (!leftToRight(text[i - 1]) || !leftToRight(text[i])) return false
        val shift = p.anchor >= 0
        arrow(ic, KeyEvent.KEYCODE_DPAD_LEFT, shift)
        arrow(ic, KeyEvent.KEYCODE_DPAD_RIGHT, shift)
        return true
    }

    // Letters, digits, spaces and marks of left-to-right text; a line break or a right-to-left letter is not.
    private fun leftToRight(c: Char): Boolean = when (Character.getDirectionality(c)) {
        Character.DIRECTIONALITY_LEFT_TO_RIGHT, Character.DIRECTIONALITY_EUROPEAN_NUMBER,
        Character.DIRECTIONALITY_WHITESPACE, Character.DIRECTIONALITY_OTHER_NEUTRALS,
        Character.DIRECTIONALITY_COMMON_NUMBER_SEPARATOR, Character.DIRECTIONALITY_EUROPEAN_NUMBER_SEPARATOR,
        Character.DIRECTIONALITY_EUROPEAN_NUMBER_TERMINATOR, Character.DIRECTIONALITY_NONSPACING_MARK,
        -> c != '\n'
        else -> false
    }

    /** Whether the letters beside [at] in [text] are written right to left (Hebrew, Arabic). */
    private fun rightToLeft(text: String, at: Int): Boolean {
        for (i in intArrayOf(at - 1, at)) {
            if (i !in text.indices) continue
            when (Character.getDirectionality(text[i])) {
                Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
                Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
            }
        }
        return false
    }

    /** With no text type a field takes raw keys: in a terminal Ctrl+Z stops the program. */
    private fun undoes(info: EditorInfo?) =
        info != null && info.inputType != InputType.TYPE_NULL && !FieldKind.password(info.inputType)

    /** Whether the field has lines to move between: in one line an arrow up jumps to its start. */
    private fun multiLine(): Boolean {
        val type = currentInputEditorInfo?.inputType ?: return false
        return type and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT &&
            type and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
    }

    /** An arrow or a shortcut key, as a hardware keyboard sends it; with an arrow [shift] extends the selection. */
    private fun arrow(ic: InputConnection, code: Int, shift: Boolean, ctrl: Boolean = false) {
        val meta = (if (shift) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0) or
            (if (ctrl) KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON else 0)
        val now = SystemClock.uptimeMillis()
        // Flagged as from a soft keyboard that keeps touch mode, as sendDownUpKeyEvents does.
        val flags = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
        fun send(action: Int, code: Int, meta: Int) =
            ic.sendKeyEvent(KeyEvent(now, now, action, code, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags))
        // Android's own text fields extend a selection only while they saw Shift itself go down.
        if (shift) send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, meta)
        send(KeyEvent.ACTION_DOWN, code, meta)
        send(KeyEvent.ACTION_UP, code, meta)
        if (shift) send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT, 0)
    }

    override fun onSwitchLanguage() {
        val english = !prefs.english
        prefs.english = english
        keyboard?.english = english
        // Its tools differ: English has no Telex word to type.
        frame?.methodChanged()
        // A field that never takes marks (a password, an address) stays plain either way.
        composer.switchTo(fieldVietnamese && !english)
        if (fieldVietnamese && english) loadEnglish()
        searching()?.let { q -> typed(q) { switchTo(!english) } }
        updateSwipes()
        updateShift()
    }

    /** False once this field's editor would not say where its text starts (Compose): no more asking. */
    private var placesText = true

    /**
     * Swaps the [delete] units before the caret for [text] in one call, as Gboard does: an editor
     * that draws between calls of a batch would otherwise show the word cut short for a frame.
     * The caret is asked for inside the batch, so the units swapped are the very ones a delete
     * would take; false, writing nothing, where that cannot be done (Android 13 and older, a
     * selection, no answer, or an editor that refuses).
     */
    private fun replaceInPlace(ic: InputConnection, delete: Int, text: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || !placesText) return false
        ic.beginBatchEdit()
        try {
            val around = ic.getSurroundingText(delete, 0, 0)
            // No answer may have cost a timeout: not asked again in this field.
            if (around == null || around.offset < 0) {
                placesText = false
                return false
            }
            // Android passes on whatever the editor says: only a caret inside its own text is trusted.
            val caret = around.selectionStart
            if (caret != around.selectionEnd || caret < delete || caret > around.text.length) return false
            val end = around.offset + caret
            return ic.replaceText(end - delete, end, text, 1, null)
        } finally {
            ic.endBatchEdit()
        }
    }
}
