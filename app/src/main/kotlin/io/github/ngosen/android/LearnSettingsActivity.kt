package io.github.ngosen.android

import android.app.AlertDialog
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import io.github.ngosen.keyboard.EmojiList

/**
 * Học chữ bạn gõ: the learning switch, the new words learned (searchable, each forgotten with
 * one tap), the user's own words, the corrections learned, and
 * forgetting everything, or where the fingers land. The store opens here when the keyboard has not opened it yet;
 * every read and change runs on its worker, in turn with the keyboard's saves.
 */
internal class LearnSettingsActivity : SettingsPage() {
    /** What the lists show, read on the worker in one go. */
    private class Lists(
        val newWords: List<CoreStore.NewWord>,
        val mine: List<String>,
        val corrections: List<Pair<String, String>>,
        val broken: Boolean,
    )

    private val learned by lazy { Learned.words(this) }
    private var lists: Lists? = null
    private var showAll = false
    private lateinit var search: EditText
    private lateinit var mineField: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page(R.layout.activity_learn_settings)
        markHeadings(R.id.new_heading, R.id.mine_heading, R.id.corrections_heading, R.id.forget_heading)
        search = findViewById(R.id.search)
        mineField = findViewById(R.id.mine_field)
        showAll = savedInstanceState?.getBoolean(STATE_ALL) ?: false

        bindLearning()
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = showNewWords()
        })
        findViewById<Button>(R.id.new_more).setOnClickListener {
            showAll = true
            showNewWords()
        }
        findViewById<Button>(R.id.mine_add).setOnClickListener { addMine() }
        mineField.setOnEditorActionListener { _, action, event ->
            val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (action == EditorInfo.IME_ACTION_DONE || enter) {
                addMine()
                true
            } else {
                false
            }
        }

        showStoreNote(R.string.learned_opening)
        // Queued after the open on the same worker, so the read finds the store if it opened.
        Learned.open(this) { }
        reload()
    }

    // A backup restored meanwhile may have brought words in.
    override fun onRestart() {
        super.onRestart()
        reload()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_ALL, showAll)
    }

    /** Reads every list again on the worker; null means no store to read. */
    private fun reload() {
        learned.withStore(task = { s ->
            Lists(s.newWords(), s.myWords(), s.corrections(), s.broken)
        }) { got ->
            if (isDestroyed) return@withStore
            lists = got
            show()
        }
    }

    private fun show() {
        val got = lists
        val listsView = findViewById<View>(R.id.lists)
        when {
            got == null -> {
                showStoreNote(R.string.learned_unavailable)
                listsView.visibility = View.GONE
            }
            got.broken -> {
                // The old words are kept as they were and never saved over; only forgetting helps.
                showStoreNote(R.string.learned_broken)
                listsView.visibility = View.GONE
            }
            else -> {
                showStoreNote(if (prefs.learnWords) null else R.string.learned_off_note)
                listsView.visibility = View.VISIBLE
                showNewWords()
                showMine(got.mine)
                showCorrections(got.corrections)
            }
        }
    }

    private fun showStoreNote(text: Int?) = showNote(findViewById(R.id.store_note), text)

    private fun showNewWords() {
        val all = lists?.newWords ?: return
        val query = EmojiList.fold(search.text.toString().trim())
        val found = if (query.isEmpty()) all else all.filter { EmojiList.fold(it.word).contains(query) }
        findViewById<TextView>(R.id.new_heading).text = getString(R.string.learned_new_heading, all.size)
        search.visibility = if (all.isEmpty()) View.GONE else View.VISIBLE

        val card = findViewById<ViewGroup>(R.id.card_new)
        card.removeAllViews()
        val shown = if (showAll || query.isNotEmpty()) found else found.take(FIRST_ROWS)
        for (entry in shown) {
            val row = row(card, entry.word, getString(R.string.learned_seen, entry.count))
            remove(row, getString(R.string.learned_forget_one, entry.word)) { forgetWord(entry.word) }
        }
        card.visibility = if (shown.isEmpty()) View.GONE else View.VISIBLE

        val more = findViewById<Button>(R.id.new_more)
        val hidden = found.size - shown.size
        more.visibility = if (hidden > 0) View.VISIBLE else View.GONE
        if (hidden > 0) more.text = getString(R.string.learned_more, hidden)

        val empty = findViewById<TextView>(R.id.new_empty)
        when {
            all.isEmpty() -> showNote(empty, R.string.learned_none)
            found.isEmpty() -> {
                empty.visibility = View.VISIBLE
                empty.text = getString(R.string.learned_none_found, search.text.toString().trim())
            }
            else -> showNote(empty, null)
        }
    }

    private fun showMine(mine: List<String>) {
        findViewById<TextView>(R.id.mine_heading).text = getString(R.string.mine_heading, mine.size)
        val card = findViewById<ViewGroup>(R.id.card_mine)
        card.removeAllViews()
        for (phrase in mine) {
            remove(row(card, phrase, null), getString(R.string.mine_remove, phrase)) { removeMine(phrase) }
        }
        card.visibility = if (mine.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun showCorrections(corrections: List<Pair<String, String>>) {
        findViewById<TextView>(R.id.corrections_heading).text =
            getString(R.string.corrections_heading, corrections.size)
        val card = findViewById<ViewGroup>(R.id.card_corrections)
        card.removeAllViews()
        for ((typed, becomes) in corrections) {
            val row = row(card, getString(R.string.correction_pair, typed, becomes), null)
            row.findViewById<View>(R.id.row_title).contentDescription =
                getString(R.string.correction_spoken, typed, becomes)
            row.findViewById<Button>(R.id.row_button).apply {
                visibility = View.VISIBLE
                setText(R.string.correction_drop)
                contentDescription = getString(R.string.correction_drop_spoken, typed)
                setOnClickListener { dropCorrection(typed) }
            }
        }
        card.visibility = if (corrections.isEmpty()) View.GONE else View.VISIBLE
        findViewById<View>(R.id.corrections_empty).visibility =
            if (corrections.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun row(parent: ViewGroup, title: String, summary: String?): View {
        val row = layoutInflater.inflate(R.layout.learned_row, parent, false)
        row.findViewById<TextView>(R.id.row_title).text = title
        if (summary != null) {
            row.findViewById<TextView>(R.id.row_summary).apply {
                visibility = View.VISIBLE
                text = summary
            }
        }
        parent.addView(row)
        return row
    }

    private fun remove(row: View, spoken: String, onClick: () -> Unit) {
        row.findViewById<ImageButton>(R.id.row_remove).apply {
            visibility = View.VISIBLE
            contentDescription = spoken
            setOnClickListener { onClick() }
        }
    }

    private fun showListsNote(text: String) {
        val note = findViewById<TextView>(R.id.lists_note)
        note.visibility = View.VISIBLE
        note.text = text
    }

    /** Forgets at once, without asking: the word is learned again if it is typed again. */
    private fun forgetWord(word: String) {
        // Written or not; whether it was learned does not matter here.
        learned.withStore(forgets = true, task = { s -> s.forgetWord(word) != null }) { written ->
            AutoBackup(this).dropSentWords()
            if (isDestroyed) return@withStore
            showListsNote(
                getString(if (written == true) R.string.learned_forgot_one else R.string.learned_forget_one_failed, word),
            )
            reload()
        }
    }

    private fun addMine() {
        val phrase = mineField.text.toString().trim().replace(SPACES, " ")
        if (phrase.isEmpty()) return
        learned.withStore(task = { s -> s.addMyWord(phrase) }) { got ->
            if (isDestroyed) return@withStore
            when (got) {
                CoreStore.Added.ADDED -> {
                    mineField.text = null
                    showListsNote(getString(R.string.mine_added, phrase))
                }
                CoreStore.Added.THERE -> mineField.error = getString(R.string.mine_there, phrase)
                CoreStore.Added.TOO_LONG -> mineField.error = getString(R.string.mine_too_long)
                CoreStore.Added.BLANK -> {}
                CoreStore.Added.FAILED, null -> showListsNote(getString(R.string.mine_failed))
            }
            reload()
        }
    }

    private fun removeMine(phrase: String) {
        learned.withStore(forgets = true, task = { s -> s.removeMyWord(phrase) }) { ok ->
            AutoBackup(this).dropSentWords()
            if (isDestroyed) return@withStore
            showListsNote(getString(if (ok == true) R.string.mine_removed else R.string.mine_failed, phrase))
            reload()
        }
    }

    private fun dropCorrection(typed: String) {
        learned.withStore(task = { s -> s.dropCorrection(typed) }) { ok ->
            AutoBackup(this).dropSentWords()
            if (isDestroyed) return@withStore
            showListsNote(if (ok == true) getString(R.string.correction_dropped, typed) else getString(R.string.mine_failed))
            reload()
        }
    }

    /**
     * The learning switch and the forget row. Turning learning off keeps what was learned, as
     * the summary says, and offers to forget it too.
     */
    private fun bindLearning() {
        val forget = findViewById<View>(R.id.row_forget)
        val forgetTitle = findViewById<TextView>(R.id.forget_title)
        val note = findViewById<TextView>(R.id.learned_note)
        forgetTitle.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE

        fun forgetNow() {
            setRowEnabled(forget, false)
            forgetTitle.setText(R.string.learned_forgetting)
            // The emoji picked for typed words are learned words too.
            EmojiStore.forgetPicks(this)
            learned.forget { ok ->
                if (isDestroyed) return@forget
                // The row stays: words learned after this visit's forget can go too.
                setRowEnabled(forget, true)
                forgetTitle.setText(R.string.learned_forget)
                showNote(note, if (ok) R.string.learned_forgotten else R.string.learned_forget_failed)
                reload()
            }
            // Once the forget is on record, so that a copy made meanwhile leaves them out.
            AutoBackup(this).forgetWords()
        }

        bindSwitch(R.id.row_learn, R.id.switch_learn, prefs.learnWords) { learning ->
            prefs.learnWords = learning
            show()
            // Not while a forget is already running.
            if (!learning && forget.isEnabled) {
                confirm(
                    R.string.learn_off_title, R.string.learn_off_message, R.string.learn_off_forget,
                    R.string.learn_off_keep, ::forgetNow,
                )
            }
        }
        bindLink(R.id.row_forget) {
            confirm(
                R.string.learned_forget_title, R.string.learned_forget_message, R.string.learned_forget_yes,
                R.string.learned_forget_no, ::forgetNow,
            )
        }
        bindLink(R.id.row_touch_forget) {
            confirm(
                R.string.touch_forget_title, R.string.touch_forget_message, R.string.learned_forget_yes,
                R.string.learned_forget_no,
            ) {
                TouchStore(this).forget()
                showNote(note, R.string.touch_forgotten)
            }
        }
    }

    private companion object {
        const val STATE_ALL = "all"
        const val FIRST_ROWS = 20
        val SPACES = Regex("\\s+")
    }
}
