package io.github.ngosen.android

import android.app.AlertDialog
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.TextView
import io.github.ngosen.keyboard.ClipKeep
import io.github.ngosen.keyboard.KeyHeight
import io.github.ngosen.keyboard.KeyTint
import io.github.ngosen.keyboard.KeyboardFit
import io.github.ngosen.keyboard.Method
import java.util.Locale

/**
 * The main settings page: setup until Ngó Sen is enabled and selected, the try field, the typing
 * method, swipe typing, and rows to the pages that hold the rest, each saying how things stand.
 */
internal class SettingsActivity : SettingsPage() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page(R.layout.activity_settings)
        markHeadings(R.id.typing_heading, R.id.keyboard_heading, R.id.more_heading)

        bindLink(R.id.row_page_appearance) { open(AppearanceSettingsActivity::class.java) }
        bindLink(R.id.row_page_keyboard) { open(KeyboardSettingsActivity::class.java) }
        bindLink(R.id.row_page_fix) { open(FixSettingsActivity::class.java) }
        bindLink(R.id.row_page_shorthand) { open(ShorthandSettingsActivity::class.java) }
        bindLink(R.id.row_page_learn) { open(LearnSettingsActivity::class.java) }
        bindLink(R.id.row_page_backup) { open(BackupActivity::class.java) }
        bindLink(R.id.row_page_clips) { open(ClipSettingsActivity::class.java) }
        bindLink(R.id.row_page_voice) { open(VoiceSettingsActivity::class.java) }
        bindLink(R.id.row_page_help) { open(HelpActivity::class.java) }

        stackWhenLarge(R.id.group_method)
        cellText(R.id.radio_telex, R.string.method_telex, R.string.method_telex_summary)
        cellText(R.id.radio_vni, R.string.method_vni, R.string.method_vni_summary)
        cellText(R.id.radio_bian, R.string.method_bian, R.string.method_bian_summary)
        val methods = mapOf(Method.TELEX to R.id.radio_telex, Method.VNI to R.id.radio_vni, Method.BIAN to R.id.radio_bian)
        bindLink(R.id.row_page_bian) { open(BianSettingsActivity::class.java) }
        val showMethod = radioRows(methods.mapValues { (_, id) -> id to id }, prefs.method) { prefs.method = it }
        // The keyboard's own bar changes settings too while this page is open.
        listen { showMethod(prefs.method); showStatus() }

        bindSwitch(R.id.row_swipe_typing, R.id.switch_swipe_typing, prefs.swipeTyping) { prefs.swipeTyping = it }
    }

    private fun open(page: Class<*>) = startActivity(Intent(this, page))

    /** What each page's row says it holds now, in the words that page uses. */
    private fun showStatus() {
        val vi = Locale.forLanguageTag("vi")
        val bian = prefs.method == Method.BIAN
        findViewById<View>(R.id.row_page_bian).visibility = if (bian) View.VISIBLE else View.GONE
        findViewById<View>(R.id.swipe_bian_note).visibility = if (bian) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.page_bian_status).text =
            getString(R.string.page_bian_status, getString(BianSettingsActivity.levelName(prefs.bianLevel)), said(prefs.bianLabels))
        val height = getString(
            when (prefs.keyHeight(resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)) {
                KeyHeight.LOWEST -> R.string.height_lowest
                KeyHeight.LOW -> R.string.height_low
                KeyHeight.NORMAL -> R.string.height_normal
                KeyHeight.TALL -> R.string.height_tall
                KeyHeight.TALLEST -> R.string.height_tallest
            },
        ).lowercase(vi)
        findViewById<TextView>(R.id.page_appearance_status).text =
            getString(R.string.page_appearance_status, lookSaid(vi), height, prefs.toolbar.size)
        findViewById<TextView>(R.id.page_feel_status).text =
            getString(R.string.page_feel_status, said(prefs.vibrate), said(prefs.keySounds), holdSaid())
        findViewById<TextView>(R.id.page_fix_status).text =
            getString(R.string.page_fix_status, said(prefs.addsMarks), fixingSaid().lowercase(vi))
        findViewById<TextView>(R.id.page_shorthand_status).text = if (prefs.chatShorthand) {
            val expanding = CoreShorthand.list(filesDir).count { it.expands }
            val own = Shortcuts.load(filesDir).size
            if (own == 0) getString(R.string.page_shorthand_builtin, expanding) else getString(R.string.page_shorthand_on, expanding, own)
        } else {
            getString(R.string.page_shorthand_off)
        }
        findViewById<TextView>(R.id.page_clips_status).text = if (prefs.clipHistory) {
            val pictures = getString(if (prefs.clipPictures == true) R.string.page_clips_pictures else R.string.page_clips_no_pictures)
            getString(R.string.page_clips_status, clipKeepSaid(), pictures)
        } else {
            getString(R.string.page_clips_off)
        }
        findViewById<TextView>(R.id.page_voice_status).setText(
            when {
                !prefs.voiceInside && VoiceTyping.available(this) -> R.string.voice_google
                prefs.voiceInside && Dictation.available(this) -> R.string.voice_inside
                VoiceTyping.available(this) || Dictation.available(this) -> R.string.page_voice_other
                else -> R.string.page_voice_none
            },
        )
        val backup = AutoBackup(this).on
        findViewById<TextView>(R.id.page_backup_status).text = if (AutoBackup.possible && backup != null) {
            getString(R.string.page_backup_status, said(backup))
        } else {
            getString(R.string.page_backup_summary)
        }
        showLearnStatus()
    }

    /** "Màu ngọc", "Men hoa lam", or the user's own photo. */
    private fun lookSaid(vi: Locale): String {
        if (prefs.theme != null) return getString(R.string.look_own)
        val name = when (prefs.keyTint) {
            KeyTint.JADE -> R.string.tint_jade
            KeyTint.LOTUS -> R.string.tint_lotus
            KeyTint.VIOLET -> R.string.tint_violet
            KeyTint.SEA -> R.string.tint_sea
            KeyTint.CLAY -> R.string.tint_clay
            KeyTint.GREY -> R.string.tint_grey
            KeyTint.PHONE -> R.string.tint_phone
            KeyTint.CELADON -> R.string.set_celadon
            KeyTint.COBALT -> R.string.set_cobalt
            KeyTint.EEL -> R.string.set_eel
        }
        return getString(if (prefs.keyTint.glazed) R.string.look_set else R.string.look_tint, getString(name).lowercase(vi))
    }

    private fun clipKeepSaid() = getString(
        when (prefs.clipKeep) {
            ClipKeep.TEN_MINUTES -> R.string.clips_keep_ten_minutes
            ClipKeep.HOUR -> R.string.clips_keep_hour
            ClipKeep.FOUR_HOURS -> R.string.clips_keep_four_hours
        },
    )

    /** Why swipes do nothing on split keys. */
    private fun showSplitNote() {
        val wide = KeyboardFit.splitAtFirst(resources.configuration.smallestScreenWidthDp)
        findViewById<View>(R.id.swipe_split_note).visibility = if (prefs.split(wide, resources.tabletSideways())) View.VISIBLE else View.GONE
    }

    /** On or off, with how many new words only when the store is open already: never opened here. */
    private fun showLearnStatus() {
        val status = findViewById<TextView>(R.id.page_learn_status)
        val on = prefs.learnWords
        status.setText(if (on) R.string.page_learn_on else R.string.page_learn_off)
        val learned = Learned.words(this)
        if (learned.store == null) return
        learned.withStore(task = { it.newWords().size }) { count ->
            if (isDestroyed || count == null || on != prefs.learnWords) return@withStore
            status.text = getString(if (on) R.string.page_learn_on_count else R.string.page_learn_off_count, count)
        }
    }

    override fun onResume() {
        super.onResume()
        showSplitNote()
        showSetup()
        showStatus()
    }

    // The input method picker is a dialog: the activity keeps running and only regains focus.
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            showSetup()
            askAboutBackup()
        }
    }

    /**
     * Once, when the keyboard is set up: whether the learned words go with the automatic copy, and on
     * a phone from before there was one, whether to have it at all.
     */
    private fun askAboutBackup() {
        val auto = AutoBackup(this)
        if (!AutoBackup.possible || auto.asked || findViewById<View>(R.id.setup).visibility == View.VISIBLE) return
        if (dialog?.isShowing == true) return
        if (auto.on != null && (auto.on == false || auto.withWords != null)) {
            auto.asked = true
            return
        }
        val new = auto.on == true
        fun answer(on: Boolean?, words: Boolean?) {
            auto.asked = true
            if (on != null) auto.on = on
            if (words != null) auto.withWords = words
            showStatus()
        }
        val ask = AlertDialog.Builder(this)
            .setTitle(if (new) R.string.auto_ask_words_title else R.string.auto_ask_title)
            .setMessage(if (new) R.string.auto_ask_words_message else R.string.auto_ask_message)
            .setPositiveButton(if (new) R.string.auto_ask_words_yes else R.string.auto_ask_all) { _, _ -> answer(on = true, words = true) }
            // Leaving without an answer changes nothing, and is not asked about again.
            .setOnCancelListener { answer(on = null, words = null) }
        if (new) {
            ask.setNegativeButton(R.string.auto_ask_words_no) { _, _ -> answer(on = true, words = false) }
        } else {
            // Android stacks long buttons in this order, with the neutral one last.
            ask.setNegativeButton(R.string.auto_ask_settings) { _, _ -> answer(on = true, words = false) }
            ask.setNeutralButton(R.string.auto_ask_no) { _, _ -> answer(on = false, words = null) }
        }
        dialog = ask.show()
    }

    /**
     * One step at a time: enable Ngó Sen, then pick it. Shows again whenever the user has
     * switched to another keyboard since.
     */
    private fun showSetup() {
        val enabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        val selected = current?.substringBefore('/') == packageName
        findViewById<View>(R.id.setup).visibility = if (enabled && selected) View.GONE else View.VISIBLE

        findViewById<TextView>(R.id.setup_step).text = getString(R.string.setup_step, if (enabled) 2 else 1, 2)
        findViewById<TextView>(R.id.setup_title).setText(if (enabled) R.string.setup_pick else R.string.setup_enable)
        findViewById<TextView>(R.id.setup_summary)
            .setText(if (enabled) R.string.setup_pick_off else R.string.setup_enable_off)
        findViewById<View>(R.id.setup_done).visibility = if (enabled) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.setup_button).apply {
            setText(if (enabled) R.string.setup_pick_button else R.string.setup_enable_button)
            setOnClickListener {
                if (enabled) imm.showInputMethodPicker() else startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            }
        }
    }
}
