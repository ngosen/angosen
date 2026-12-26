package io.github.ngosen.android

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import io.github.ngosen.keyboard.Geometry
import io.github.ngosen.keyboard.KeyKind
import io.github.ngosen.keyboard.StrokeFile
import io.github.ngosen.keyboard.Swipe
import io.github.ngosen.keyboard.SwipeLog
import io.github.ngosen.keyboard.SwipePractice
import io.github.ngosen.keyboard.Touch
import java.text.Normalizer
import java.time.LocalDate

/**
 * Góp nét vuốt: sentences to swipe word by word on a keyboard of this page's own, so nothing typed
 * in another app can reach it. The strokes are kept only while the user has saving on, and leave
 * the phone only in a file the user makes.
 */
internal class SwipePracticeActivity : SettingsPage(), KeyboardView.Listener {
    private lateinit var keys: KeyboardView
    private lateinit var practice: SwipePractice
    private lateinit var strokes: SwipeStrokes
    private lateinit var sentence: TextView
    private lateinit var hint: TextView
    private val goOn = Runnable { practice.next(); keepPlace(); show() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page(R.layout.activity_swipe_practice, pinHeader = roomToPin())
        markHeadings(R.id.strokes_heading)
        val sideways = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        // The keys leave room for little more than the sentence; the system's back still leaves.
        if (sideways) findViewById<View>(R.id.header).visibility = View.GONE
        strokes = SwipeStrokes(this, resources.displayMetrics.density)
        val text = resources.openRawResource(R.raw.swipe_sentences).bufferedReader().use { it.readText() }
        practice = SwipePractice(SwipePractice.parse(text), prefs.swipeSentence)
        sentence = findViewById(R.id.sentence)
        hint = findViewById(R.id.hint)

        keys = KeyboardView(KeyContext.of(this, R.style.Theme_NgoSen, prefs.keyColours, prefs.keyTint), this).apply {
            letters = prefs.method.letters(prefs.digitRow)
            keyHeight = prefs.keyHeight(sideways)
            labelPercent = prefs.labelPercent
            lettering = Lettering.of(this@SwipePracticeActivity, prefs.keyFont)
            lotusV = prefs.lotusV
            holdSymbols = prefs.holdSymbols
            sidewaysWidth = prefs.sidewaysWidth(resources.tabletSideways())
            raiseDp = prefs.raiseDp(sideways)
            hand = prefs.oneHand
            haptics = prefs.vibrate
            onLift = true
            swipes = true
        }
        KeyFeel.level = prefs.vibrateLevel
        findViewById<FrameLayout>(R.id.keys).addView(keys)
        // The back gesture would take the swipes that begin on the letters at the screen's edges.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            keys.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                // Android keeps at most 200 dp clear and counts from the bottom: the letters only.
                val rows = keys.page.rows.indexOfLast { row -> row.keys.any { it.kind == KeyKind.SHIFT } } + 1
                v.systemGestureExclusionRects = listOf(Rect(0, 0, v.width, (rows * keys.rowPx).toInt()))
            }
        }

        bindSwitch(R.id.row_save, R.id.switch_save, prefs.swipeSaving) { prefs.swipeSaving = it }
        bindLink(R.id.row_restart) { practice.restart(); sentence.removeCallbacks(goOn); keepPlace(); show() }
        bindLink(R.id.row_export_strokes) { startExport() }
        bindLink(R.id.row_clear_strokes) {
            confirm(R.string.swipe_clear_title, R.string.swipe_clear_message, R.string.swipe_clear_yes, R.string.backup_restore_no) {
                strokes.clear { gone -> if (gone != true) note(R.string.swipe_clear_failed) else note(null); showCount() }
            }
        }
        show()
        showCount()
    }

    override fun onSwiped(swipe: Swipe) {
        val word = practice.word ?: return
        if (prefs.swipeSaving) save(SwipeLog.stroke(swipe, word, practice.sentence, practice.index, practice.attempt), swipe.page)
        practice.swiped()
        if (practice.sentenceDone) sentence.postDelayed(goOn, NEXT_MS)
        show()
    }

    override fun onText(text: String, near: Touch) {
        val word = practice.word ?: return
        if (!text[0].isLetter()) return
        // Worth knowing when the finger did mean to swipe.
        val page = keys.keysNow
        if (prefs.swipeSaving && page != null) {
            save(SwipeLog.tap(word, practice.sentence, practice.index, practice.attempt), page)
        }
        hint.setText(R.string.swipe_tapped)
    }

    override fun onBackspace() {
        sentence.removeCallbacks(goOn)
        if (practice.back()) show()
    }

    override fun onEnter() = Unit

    override fun onSwitchLanguage() = Unit

    override fun onSwap(alt: String) = Unit

    private fun save(line: String, page: Geometry) = strokes.add(line, page) { kept ->
        if (isDestroyed) return@add
        if (kept == null) note(R.string.swipe_save_failed) else showCount(kept)
    }

    private fun keepPlace() {
        prefs.swipeSentence = practice.sentence
    }

    private fun show() {
        val progress = findViewById<TextView>(R.id.progress)
        if (practice.done) {
            progress.text = getString(R.string.swipe_progress_done)
            sentence.setText(R.string.swipe_done)
            hint.setText(R.string.swipe_done_hint)
            return
        }
        progress.text = getString(R.string.swipe_progress, practice.sentence + 1, practice.sentences.size)
        val words = practice.words
        val text = SpannableString(words.joinToString(" "))
        var at = 0
        for ((i, w) in words.withIndex()) {
            val end = at + w.length
            fun span(what: Any) = text.setSpan(what, at, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (i == practice.index) {
                span(ForegroundColorSpan(getColor(R.color.accent)))
                span(StyleSpan(Typeface.BOLD))
            } else if (i < practice.index) {
                span(ForegroundColorSpan(getColor(R.color.on_surface_variant)))
            }
            at = end + 1
        }
        sentence.text = text
        hint.text = practice.word?.let { getString(R.string.swipe_hint, plain(it).toList().joinToString(" ")) }
            ?: getString(R.string.swipe_sentence_done)
    }

    /** [word] as its keys are: no marks. */
    private fun plain(word: String): String =
        Normalizer.normalize(word.replace('đ', 'd'), Normalizer.Form.NFD).filter { it in 'a'..'z' }

    private fun showCount() = strokes.count { if (!isDestroyed) showCount(it ?: StrokeFile.Kept(0, false)) }

    private fun showCount(kept: StrokeFile.Kept) {
        findViewById<TextView>(R.id.strokes_count).text = getString(R.string.swipe_export_summary, kept.strokes)
        for (id in listOf(R.id.row_export_strokes, R.id.row_clear_strokes)) setRowEnabled(findViewById(id), kept.any)
    }

    private fun note(text: Int?) {
        if (!isDestroyed) showNote(findViewById(R.id.strokes_note), text)
    }

    @Suppress("DEPRECATION")
    private fun startExport() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/octet-stream")
            .putExtra(Intent.EXTRA_TITLE, getString(R.string.swipe_file_name, LocalDate.now()))
        startActivityForResult(intent, PICK_EXPORT)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri: Uri = data?.data ?: return
        if (requestCode != PICK_EXPORT || resultCode != RESULT_OK) return
        strokes.export(uri) { done -> note(if (done == true) R.string.swipe_exported else R.string.backup_save_failed) }
    }

    override fun onPause() {
        // A finger still down when another screen comes up swiped nothing.
        keys.cancelTouches()
        super.onPause()
    }

    override fun onDestroy() {
        sentence.removeCallbacks(goOn)
        super.onDestroy()
    }

    private companion object {
        const val PICK_EXPORT = 1

        /** The whole sentence stays in view this long, and Backspace can still take its last word back. */
        const val NEXT_MS = 600L
    }
}
