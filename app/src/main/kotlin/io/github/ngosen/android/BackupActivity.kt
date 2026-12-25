package io.github.ngosen.android

import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.Switch
import android.widget.TextView
import io.github.ngosen.android.Backups.Part
import io.github.ngosen.android.Backups.State
import io.github.ngosen.android.Backups.Why
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Sao lưu: settings, shortcuts and, when asked for, what was learned, saved to a file the user
 * picks and taken back from one. [Backups] does the work; the page shows how it goes.
 */
internal class BackupActivity : SettingsPage() {
    private lateinit var words: Switch
    private val shown = ::show

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page(R.layout.activity_backup)
        markHeadings(R.id.auto_heading, R.id.file_heading, R.id.computer_heading)
        bindAuto()
        words = bindSwitch(R.id.row_words, R.id.switch_words, false) { }
        // No setting holds this one.
        words.isSaveEnabled = true
        findViewById<Button>(R.id.save).setOnClickListener {
            create(ZIP, R.string.backup_file, if (words.isChecked) PICK_SAVE_WITH_WORDS else PICK_SAVE)
        }
        findViewById<Button>(R.id.restore).setOnClickListener {
            // Files kept elsewhere often come back with another type, or none.
            start(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_OPEN)
        }
        bindLink(R.id.row_words_only) { create(JSON, R.string.backup_words_file, PICK_WORDS) }
        // Both reading and taking in the words need the store, which the keyboard may not have opened.
        Learned.open(this) { }
        Backups.onChange = shown
        show()
    }

    private fun bindAuto() {
        if (!AutoBackup.possible) {
            findViewById<View>(R.id.auto).visibility = View.GONE
            return
        }
        val auto = AutoBackup(this)
        val wordsRow = findViewById<View>(R.id.row_auto_words)
        bindSwitch(R.id.row_auto, R.id.switch_auto, auto.on == true) {
            auto.on = it
            // Whoever finds it here need not be asked again.
            auto.asked = true
            setRowEnabled(wordsRow, it)
            showAuto()
        }
        bindSwitch(R.id.row_auto_words, R.id.switch_auto_words, auto.withWords == true) { auto.withWords = it }
        setRowEnabled(wordsRow, auto.on == true)
    }

    override fun onResume() {
        super.onResume()
        // The screen lock may have been set, or a copy handed over, meanwhile.
        if (AutoBackup.possible) showAuto()
    }

    private fun showAuto() {
        val auto = AutoBackup(this)
        val handed = auto.handed?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
        findViewById<TextView>(R.id.auto_status).text = when {
            auto.on != true -> getString(if (auto.sent) R.string.auto_off_sent else R.string.auto_off)
            !getSystemService(KeyguardManager::class.java).isDeviceSecure -> getString(R.string.auto_no_lock)
            handed == null -> getString(R.string.auto_none_yet)
            else -> getString(R.string.auto_handed, handed.format(WHEN))
        }
    }

    override fun onDestroy() {
        if (Backups.onChange === shown) Backups.onChange = null
        if (isFinishing) Backups.leave(this)
        super.onDestroy()
    }

    private fun create(type: String, name: Int, request: Int) = start(
        Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type)
            .putExtra(Intent.EXTRA_TITLE, getString(name, LocalDate.now().toString())),
        request,
    )

    private fun start(intent: Intent, request: Int) = try {
        startActivityForResult(intent, request)
    } catch (_: ActivityNotFoundException) {
        note(getString(R.string.backup_no_picker))
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        when (requestCode) {
            PICK_SAVE -> Backups.save(this, uri, words = false)
            PICK_SAVE_WITH_WORDS -> Backups.save(this, uri, words = true)
            PICK_WORDS -> Backups.saveWords(this, uri)
            PICK_OPEN -> Backups.open(this, uri)
        }
    }

    private fun show() {
        val state = Backups.state
        for (id in listOf(R.id.save, R.id.restore, R.id.row_words_only)) setRowEnabled(findViewById(id), !Backups.busy)
        note(said(state))
        val saved = prefs.backupSaved?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
        findViewById<TextView>(R.id.last_saved).text =
            if (saved == null) getString(R.string.backup_never) else getString(R.string.backup_last, saved.format(WHEN))
        if (state is State.Asking) ask(state.found)
    }

    private fun note(text: String?) = findViewById<TextView>(R.id.backup_note).run {
        visibility = if (text == null) View.GONE else View.VISIBLE
        this.text = text
    }

    private fun said(state: State): String? = when (state) {
        State.Idle, is State.Asking -> null
        State.Saving -> getString(R.string.backup_saving)
        State.Reading -> getString(R.string.backup_reading)
        State.Restoring -> getString(R.string.backup_restoring)
        is State.Saved ->
            if (state.missed.isEmpty()) getString(R.string.backup_saved) else getString(R.string.backup_saved_without, names(state.missed))
        State.WordsSaved -> getString(R.string.backup_words_saved)
        State.NoWords -> getString(R.string.backup_words_unreadable)
        State.NotSaved -> getString(R.string.backup_save_failed)
        is State.Refused -> getString(
            when (state.why) {
                Why.NOT_BACKUP -> R.string.backup_not_backup
                Why.NEWER -> R.string.backup_newer
                Why.DAMAGED -> R.string.backup_damaged
                Why.UNREADABLE -> R.string.backup_unreadable
                Why.EMPTY -> R.string.backup_empty
            },
        )
        is State.Restored -> listOfNotNull(
            names(state.done)?.let { getString(R.string.backup_restored, it) },
            if (state.kept > 0) getString(R.string.backup_kept, state.kept) else null,
            if (state.left > 0) getString(R.string.backup_themes_left, state.left) else null,
            if (state.ownTouch) getString(R.string.backup_touch_kept) else null,
            names(state.missed)?.let { getString(R.string.backup_missed, it) },
        ).joinToString(" ")
    }

    private fun names(parts: Set<Part>): String? = Part.entries.filter { it in parts }.takeIf { it.isNotEmpty() }?.joinToString(", ") {
        getString(
            when (it) {
                Part.SETTINGS -> R.string.backup_part_settings
                Part.SHORTCUTS -> R.string.backup_part_shortcuts
                Part.THEMES -> R.string.backup_part_themes
                Part.TOUCH -> R.string.backup_part_touch
                Part.WORDS -> R.string.backup_part_words
            },
        )
    }

    /** Asks which parts of the file to take; nothing has changed until then. */
    private fun ask(found: Backups.Found) {
        val view = layoutInflater.inflate(R.layout.backup_restore, findViewById<ViewGroup>(R.id.root), false)
        val made = runCatching { LocalDate.parse(found.contents.date) }.getOrNull()
        view.findViewById<TextView>(R.id.made).run {
            visibility = if (made == null) View.GONE else View.VISIBLE
            if (made != null) text = getString(R.string.backup_made, made.format(DAY))
        }
        val rows = listOf(
            Triple(Part.SETTINGS, R.id.part_settings, getString(R.string.backup_take_settings)),
            Triple(Part.SHORTCUTS, R.id.part_shortcuts, getString(R.string.backup_take_shortcuts, found.contents.shortcuts?.size ?: 0)),
            Triple(Part.THEMES, R.id.part_themes, getString(R.string.backup_take_themes, found.contents.themes?.all?.size ?: 0)),
            Triple(Part.TOUCH, R.id.part_touch, getString(R.string.backup_take_touch)),
            Triple(Part.WORDS, R.id.part_words, getString(R.string.backup_take_words, found.phrases, found.myWords)),
        ).filter { (part, id, _) ->
            (part in found.parts).also { if (!it) view.findViewById<View>(id).visibility = View.GONE }
        }
        view.findViewById<TextView>(R.id.part_settings_summary).setText(
            if (found.sameModel) R.string.backup_take_settings_summary else R.string.backup_take_settings_other_phone,
        )
        val picked = found.picked
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
        val asking = AlertDialog.Builder(this)
            .setTitle(R.string.backup_restore_title)
            .setView(view)
            .setPositiveButton(R.string.backup_restore_yes) { _, _ -> Backups.restore(this, found) }
            .setNegativeButton(R.string.backup_restore_no) { _, _ -> Backups.cancel(this) }
            .setOnCancelListener { Backups.cancel(this) }
            .show()
        dialog = asking
        asking.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = picked.isNotEmpty()
        for ((part, id, title) in rows) {
            val row = view.findViewById<ViewGroup>(id)
            val box = row.getChildAt(0) as CheckBox
            box.isChecked = part in picked
            row.findViewWithTag<TextView>("title").text = title
            bindRowView(row, CheckBox::class.java.name) { box.isChecked }.setOnClickListener {
                box.isChecked = !box.isChecked
                if (box.isChecked) picked += part else picked -= part
                asking.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = picked.isNotEmpty()
            }
        }
    }

    private companion object {
        const val PICK_SAVE = 1
        const val PICK_SAVE_WITH_WORDS = 2
        const val PICK_WORDS = 3
        const val PICK_OPEN = 4
        const val ZIP = "application/zip"
        const val JSON = "application/json"
        val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
        val WHEN: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy, HH:mm")
    }
}
