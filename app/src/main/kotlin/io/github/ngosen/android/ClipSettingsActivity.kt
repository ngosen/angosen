package io.github.ngosen.android

import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Switch
import io.github.ngosen.keyboard.ClipKeep

/** What the clipboard history keeps, for how long, and what that means for privacy. */
internal class ClipSettingsActivity : SettingsPage() {
    private var where = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page(R.layout.activity_clip_settings)
        markHeadings(R.id.privacy_heading)

        val clips = findViewById<Switch>(R.id.switch_clips)
        clips.isChecked = prefs.clipHistory
        val keep = findViewById<View>(R.id.clips_keep)
        fun showKeep() {
            keep.visibility = if (clips.isChecked) View.VISIBLE else View.GONE
            findViewById<View>(R.id.row_clip_pictures).visibility = keep.visibility
        }
        showKeep()
        bindSwitch(R.id.row_clip_pictures, R.id.switch_clip_pictures, prefs.clipPictures == true) {
            prefs.clipPictures = it
            if (!it) Clips.forgetPictures(this)
        }
        stackWhenLarge(R.id.group_clips_keep)
        cellText(R.id.clips_keep_ten_minutes, R.string.clips_keep_ten_minutes)
        cellText(R.id.clips_keep_hour, R.string.clips_keep_hour, R.string.height_default_summary)
        cellText(R.id.clips_keep_four_hours, R.string.clips_keep_four_hours)
        val keeps = mapOf(
            ClipKeep.TEN_MINUTES to R.id.clips_keep_ten_minutes,
            ClipKeep.HOUR to R.id.clips_keep_hour,
            ClipKeep.FOUR_HOURS to R.id.clips_keep_four_hours,
        )
        radioRows(keeps.mapValues { (_, id) -> id to id }, prefs.clipKeep) {
            prefs.clipKeep = it
            Clips.history.keepMillis = it.millis
        }
        bindRow(R.id.row_clips, Switch::class.java.name) { clips.isChecked }
            .setOnClickListener {
                // Off means gone, as the summary says: not kept until the keyboard next opens.
                // Forgotten before the setting is saved, so no crash between leaves pins with
                // the history off; pins that could not be removed leave the switch on.
                if (clips.isChecked && !Clips.forget(this)) return@setOnClickListener
                clips.isChecked = !clips.isChecked
                // What was copied while it was off stays out.
                if (clips.isChecked) {
                    Clips.open(this)
                    Clips.judge(System.currentTimeMillis())
                }
                prefs.clipHistory = clips.isChecked
                showKeep()
                applyToKeyboard()
            }

        where = savedInstanceState?.getBoolean(WHERE) == true
        bindLink(R.id.row_clips_where) { where = !where; showWhere() }
        showWhere()
    }

    // The keyboard asks about pictures too, perhaps while this page waits behind another app.
    override fun onResume() {
        super.onResume()
        findViewById<Switch>(R.id.switch_clip_pictures).isChecked = prefs.clipPictures == true
    }

    private fun showWhere() {
        findViewById<View>(R.id.clips_where_text).visibility = if (where) View.VISIBLE else View.GONE
        findViewById<View>(R.id.clips_where_arrow).rotation = if (where) 180f else 0f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            findViewById<View>(R.id.row_clips_where).stateDescription =
                getString(if (where) R.string.state_expanded else R.string.state_collapsed)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(WHERE, where)
    }

    private companion object {
        const val WHERE = "where"
    }
}
