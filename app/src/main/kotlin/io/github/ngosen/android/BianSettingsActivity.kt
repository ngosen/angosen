package io.github.ngosen.android

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast

/** How BiAn types: how many of its short ways are on, and what the keys show. */
internal class BianSettingsActivity : SettingsPage() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page(R.layout.activity_bian_settings)

        bindLink(R.id.row_bian_learn) { learn() }
        levels()
        layouts()
        bindSwitch(R.id.row_bian_labels, R.id.switch_bian_labels, prefs.bianLabels) { prefs.bianLabels = it }
        bindSwitch(R.id.row_bian_y, R.id.switch_bian_y, prefs.bianWritesY) { prefs.bianWritesY = it }
    }

    private fun levels() {
        stackWhenLarge(R.id.group_bian_level)
        cellText(R.id.bian_level_1, R.string.bian_level_1, R.string.height_default_summary)
        cellText(R.id.bian_level_2, R.string.bian_level_2)
        cellText(R.id.bian_level_3, R.string.bian_level_3)
        val about = findViewById<TextView>(R.id.bian_level_summary)
        fun show(level: Int) = about.setText(
            when (level) {
                1 -> R.string.bian_level_1_summary
                2 -> R.string.bian_level_2_summary
                else -> R.string.bian_level_3_summary
            },
        )
        show(prefs.bianLevel)
        val levels = mapOf(1 to R.id.bian_level_1, 2 to R.id.bian_level_2, 3 to R.id.bian_level_3)
        radioRows(levels.mapValues { (_, id) -> id to id }, prefs.bianLevel) { prefs.bianLevel = it; show(it) }
    }

    private fun layouts() {
        stackWhenLarge(R.id.group_bian_layout)
        cellText(R.id.bian_layout_short, R.string.bian_layout_short, R.string.height_default_summary)
        cellText(R.id.bian_layout_standard, R.string.bian_layout_standard)
        val about = findViewById<TextView>(R.id.bian_layout_summary)
        fun show(short: Boolean) =
            about.setText(if (short) R.string.bian_layout_short_summary else R.string.bian_layout_standard_summary)
        show(prefs.bianShortReach)
        val layouts = mapOf(true to R.id.bian_layout_short, false to R.id.bian_layout_standard)
        radioRows(layouts.mapValues { (_, id) -> id to id }, prefs.bianShortReach) { prefs.bianShortReach = it; show(it) }
    }

    private fun learn() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(LESSONS)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, getString(R.string.licences_no_browser, LESSONS), Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        private const val LESSONS = "https://ngosen.github.io/bian/"

        fun levelName(level: Int) = when (level) {
            1 -> R.string.bian_level_1
            2 -> R.string.bian_level_2
            else -> R.string.bian_level_3
        }
    }
}
