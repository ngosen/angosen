package io.github.ngosen.android

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.ngosen.keyboard.Fixing
import io.github.ngosen.keyboard.Method

/** What the keyboard suggests, what it changes by itself and how far, and when a word given back stays. */
internal class FixSettingsActivity : SettingsPage() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page(R.layout.activity_fix_settings)
        markHeadings(R.id.bar_heading, R.id.fix_heading, R.id.kept_heading, R.id.caps_heading)

        val phrases = findViewById<View>(R.id.row_suggest_phrases)
        fun showPhrases(on: Boolean) {
            phrases.visibility = if (on) View.VISIBLE else View.GONE
        }
        showPhrases(prefs.suggestWords)
        bindSwitch(R.id.row_suggest_words, R.id.switch_suggest_words, prefs.suggestWords) { prefs.suggestWords = it; showPhrases(it) }
        bindSwitch(R.id.row_suggest_phrases, R.id.switch_suggest_phrases, prefs.suggestPhrases) { prefs.suggestPhrases = it }
        bindSwitch(R.id.row_emoji_suggest, R.id.switch_emoji_suggest, prefs.emojiSuggest) { prefs.emojiSuggest = it }

        bindSwitch(R.id.row_marks, R.id.switch_marks, prefs.addsMarks) { prefs.addsMarks = it }
        bindSwitch(R.id.row_misspellings, R.id.switch_misspellings, prefs.fixMisspellings) { prefs.fixMisspellings = it }
        bindSwitch(R.id.row_prefers_english, R.id.switch_prefers_english, prefs.prefersEnglish) { prefs.prefersEnglish = it }
        // The levels only mean something while fixing is on.
        val level = findViewById<View>(R.id.fix_level)
        fun showLevels(on: Boolean) {
            level.visibility = if (on) View.VISIBLE else View.GONE
        }
        showLevels(prefs.fixTypos)
        bindSwitch(R.id.row_fix, R.id.switch_fix, prefs.fixTypos) { prefs.fixTypos = it; showLevels(it) }
        fixLevels()

        stackWhenLarge(R.id.group_kept)
        cellText(R.id.kept_1, R.string.kept_once)
        cellText(R.id.kept_2, R.string.kept_twice, R.string.height_default_summary)
        cellText(R.id.kept_3, R.string.kept_three)
        val kept = mapOf(1 to R.id.kept_1, 2 to R.id.kept_2, 3 to R.id.kept_3)
        radioRows(kept.mapValues { (_, id) -> id to id }, prefs.keptAfter) { prefs.keptAfter = it }

        bindSwitch(R.id.row_auto_caps, R.id.switch_auto_caps, prefs.autoCaps) { prefs.autoCaps = it }
        bindSwitch(R.id.row_period, R.id.switch_period, prefs.doubleSpacePeriod) { prefs.doubleSpacePeriod = it }
    }

    /** How far typos are fixed, with a line about the level chosen. */
    private fun fixLevels() {
        stackWhenLarge(R.id.group_fix)
        cellText(R.id.fix_cautious, R.string.fix_cautious)
        cellText(R.id.fix_medium, R.string.fix_medium)
        cellText(R.id.fix_strong, R.string.fix_strong, R.string.height_default_summary)
        val about = findViewById<TextView>(R.id.fix_level_summary)
        fun show(fixing: Fixing) = about.setText(
            when (fixing) {
                Fixing.CAUTIOUS -> R.string.fix_cautious_summary
                Fixing.MEDIUM -> R.string.fix_medium_summary
                Fixing.STRONG -> R.string.fix_strong_summary
            },
        )
        show(prefs.fixing)
        val levels = mapOf(Fixing.CAUTIOUS to R.id.fix_cautious, Fixing.MEDIUM to R.id.fix_medium, Fixing.STRONG to R.id.fix_strong)
        radioRows(levels.mapValues { (_, id) -> id to id }, prefs.fixing) { prefs.fixing = it; show(it) }
    }

    override fun onResume() {
        super.onResume()
        // VNI types marks with digits, so no English word shares its keys.
        setRowEnabled(findViewById(R.id.row_prefers_english), prefs.method != Method.VNI)
        // Counting needs learning, which has its own page and may have changed there.
        val learning = prefs.learnWords
        val kept = findViewById<ViewGroup>(R.id.group_kept)
        for (i in 0 until kept.childCount) setRowEnabled(kept.getChildAt(i), learning)
        showNote(findViewById(R.id.kept_note), if (learning) null else R.string.kept_needs_learning)
    }
}
