package io.github.ngosen.android

import android.app.AlertDialog
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.ngosen.keyboard.Shortcut

/**
 * Gõ tắt: the chat abbreviations the core ships, each with its own switch, and the user's own
 * shortcuts, which win over a shipped one with the same key.
 */
internal class ShorthandSettingsActivity : SettingsPage() {
    private enum class Filter { ALL, OWN, OFF }

    private var filter = Filter.ALL
    private lateinit var own: ViewGroup
    private lateinit var builtin: ViewGroup

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page(R.layout.activity_shorthand_settings)
        markHeadings(R.id.own_heading, R.id.builtin_heading)
        own = findViewById(R.id.card_own)
        builtin = findViewById(R.id.card_builtin)
        filter = savedInstanceState?.getString(STATE_FILTER)?.let(Filter::valueOf) ?: Filter.ALL

        bindSwitch(R.id.row_shorthand, R.id.switch_shorthand, prefs.chatShorthand) { prefs.chatShorthand = it }
        radioRows(
            mapOf(
                Filter.ALL to (R.id.filter_all to R.id.filter_all),
                Filter.OWN to (R.id.filter_own to R.id.filter_own),
                Filter.OFF to (R.id.filter_off to R.id.filter_off),
            ),
            filter,
        ) { filter = it; show() }
        bindLink(R.id.row_add) { edit(null) }
        show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_FILTER, filter.name)
    }

    /** Rebuilds both lists as the filter has them; a list of some fifty rows is cheap to redo. */
    private fun show() {
        val shortcuts = Shortcuts.load(filesDir)
        val ownKeys = shortcuts.map { it.key }.toSet()
        val entries = CoreShorthand.list(filesDir)
        val shippedKeys = entries.map { it.key }.toSet()

        // The add row stays first.
        own.removeViews(1, own.childCount - 1)
        for (shortcut in shortcuts) {
            row(own, shortcut.key, shortcut.text, if (shortcut.key in shippedKeys) R.string.shorthand_own_wins else null)
                .apply {
                    findViewById<View>(R.id.row_chevron).visibility = View.VISIBLE
                    bindLinkView(this) { edit(shortcut) }
                }
        }

        builtin.removeAllViews()
        for (entry in entries) {
            if (filter == Filter.OFF && entry.expands) continue
            val overridden = entry.key in ownKeys
            val row = row(builtin, entry.key, entry.text, if (overridden) R.string.shorthand_overridden else null)
            val switch = row.findViewById<Switch>(R.id.row_switch)
            switch.visibility = View.VISIBLE
            switch.isChecked = entry.expands
            bindRowView(row, Switch::class.java.name) { switch.isChecked }
            row.setOnClickListener {
                switch.isChecked = !switch.isChecked
                if (!CoreShorthand.setExpands(filesDir, entry.key, switch.isChecked)) {
                    Toast.makeText(this, R.string.shorthand_keep_failed, Toast.LENGTH_LONG).show()
                }
            }
            // The user's own shortcut is what that key types now; the switch would change nothing.
            if (overridden) setRowEnabled(row, false)
        }

        val showOwn = filter != Filter.OFF
        val showBuiltin = filter != Filter.OWN
        listOf(R.id.own_heading, R.id.card_own).forEach { findViewById<View>(it).visibility = visible(showOwn) }
        findViewById<View>(R.id.builtin_heading).visibility = visible(showBuiltin)
        builtin.visibility = visible(showBuiltin && builtin.childCount > 0)
        findViewById<View>(R.id.builtin_empty).visibility = visible(showBuiltin && builtin.childCount == 0)
    }

    private fun visible(on: Boolean) = if (on) View.VISIBLE else View.GONE

    /** A row reading "key → text", the key in bold, with an optional note under it. */
    private fun row(parent: ViewGroup, key: String, text: String, note: Int?): View {
        val row = layoutInflater.inflate(R.layout.shorthand_row, parent, false)
        val title = SpannableStringBuilder(getString(R.string.shorthand_pair, key, text))
        title.setSpan(StyleSpan(Typeface.BOLD), 0, key.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        row.findViewById<TextView>(R.id.row_title).text = title
        row.contentDescription = getString(R.string.shorthand_spoken, key, text) +
            (note?.let { ". " + getString(it) } ?: "")
        if (note != null) {
            row.findViewById<TextView>(R.id.row_summary).apply {
                visibility = View.VISIBLE
                setText(note)
            }
        }
        parent.addView(row)
        return row
    }

    /** Adds a shortcut, or with [old] edits or deletes it. Stays open until what is typed is valid. */
    private fun edit(old: Shortcut?) {
        val form = layoutInflater.inflate(R.layout.dialog_shortcut, null)
        val keyField = form.findViewById<EditText>(R.id.shortcut_key)
        val textField = form.findViewById<EditText>(R.id.shortcut_text)
        if (old != null) {
            keyField.setText(old.key)
            textField.setText(old.text)
        }
        val builder = AlertDialog.Builder(this)
            .setTitle(if (old == null) R.string.shorthand_add_title else R.string.shorthand_edit_title)
            .setView(form)
            .setPositiveButton(R.string.shorthand_save, null)
            .setNegativeButton(R.string.shorthand_cancel, null)
        if (old != null) {
            builder.setNeutralButton(R.string.shorthand_delete) { _, _ ->
                store { list -> list.filterNot { it.key == old.key } }
            }
        }
        dialog?.dismiss()
        val shown = builder.create()
        dialog = shown
        shown.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        shown.show()
        (if (old == null) keyField else textField).requestFocus()
        shown.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val key = Shortcut.key(keyField.text.toString())
            val text = Shortcut.text(textField.text.toString())
            val others = Shortcuts.load(filesDir).filterNot { it.key == old?.key }
            when {
                key == null -> keyField.error = getString(R.string.shorthand_key_bad)
                others.any { it.key == key } -> keyField.error = getString(R.string.shorthand_key_taken)
                text == null -> textField.error = getString(R.string.shorthand_text_empty)
                else -> {
                    val shortcut = Shortcut(key, text)
                    val stored = store { list ->
                        if (list.any { it.key == old?.key }) list.map { if (it.key == old?.key) shortcut else it } else list + shortcut
                    }
                    if (stored) shown.dismiss()
                }
            }
        }
    }

    private fun store(change: (List<Shortcut>) -> List<Shortcut>): Boolean {
        val saved = Shortcuts.change(filesDir, change)
        if (!saved) Toast.makeText(this, R.string.shorthand_save_failed, Toast.LENGTH_LONG).show()
        show()
        return saved
    }

    private companion object {
        const val STATE_FILTER = "filter"
    }
}
