package io.github.ngosen.android

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.ngosen.keyboard.Method

/** The keyboard's gestures, ways to help make it better, and what it is made of. */
internal class HelpActivity : SettingsPage() {
    private var reportJob = 0
    private var inFront = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page(R.layout.activity_help)
        markHeadings(R.id.gestures_heading, R.id.better_heading, R.id.about_heading)
        bindLink(R.id.row_swipe_practice) { startActivity(Intent(this, SwipePracticeActivity::class.java)) }
        bindLink(R.id.row_report) { openReport() }
        bindLink(R.id.row_licences) { startActivity(Intent(this, LicencesActivity::class.java)) }
        findViewById<TextView>(R.id.version_value).text = packageManager.getPackageInfo(packageName, 0).versionName
    }

    override fun onPause() {
        inFront = false
        // A report still being built is not opened later over another screen.
        reportJob++
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        inFront = true
        // Asks the system for past exits: off the main thread.
        val app = applicationContext
        Thread {
            val summary = ErrorLog.summary(app)
            runOnUiThread { if (!isDestroyed) findViewById<TextView>(R.id.report_summary).text = summary }
        }.start()
    }

    /** The report in full before it is copied, so the tester sees nothing typed is in it. */
    private fun openReport() {
        val settings = getString(
            R.string.report_settings,
            getString(if (prefs.method == Method.VNI) R.string.method_vni else R.string.method_telex),
            said(prefs.addsMarks),
            fixingSaid(),
            said(prefs.fixMisspellings),
            said(prefs.learnWords),
            said(prefs.emojiSuggest),
            said(prefs.prefersEnglish),
        )
        // Reads hang dumps from the system: off the main thread, then shown. Only the latest
        // tap's report opens, and only while the screen is in front.
        val app = applicationContext
        val job = ++reportJob
        Thread {
            val text = ErrorLog.report(app, settings)
            // Never over a dialog or picker opened meanwhile: the report waits for the next tap.
            runOnUiThread {
                if (job == reportJob && inFront && hasWindowFocus() && dialog?.isShowing != true) showReport(text)
            }
        }.start()
    }

    private fun showReport(text: String) {
        val pad = resources.getDimensionPixelSize(R.dimen.page_margin)
        val note = TextView(this).apply {
            setText(R.string.report_dialog_message)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(getColor(R.color.on_surface_variant))
            setPadding(pad, 0, pad, pad / 2)
        }
        val body = TextView(this).apply {
            // No-break indents: a frame's own spaces must not wrap onto the line before it.
            this.text = text.replace(Regex("(?m)^ +")) { " ".repeat(it.value.length) }
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(getColor(R.color.on_surface))
            setPadding(pad, 0, pad, pad / 2)
        }
        dialog?.dismiss()
        dialog = AlertDialog.Builder(this)
            .setTitle(R.string.report_dialog_title)
            // One scrolling panel, note and report together: a message panel beside it would let
            // a long report squeeze out the buttons.
            .setView(
                ScrollView(this).apply {
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(note)
                        addView(body)
                    })
                },
            )
            .setPositiveButton(R.string.report_copy) { _, _ -> copyReport(text) }
            .setNegativeButton(R.string.report_close, null)
            .show()
    }

    private fun copyReport(text: String) {
        val clipboard = getSystemService(ClipboardManager::class.java) ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.report_clip_label), text))
        // Android 13 and later confirm a copy themselves.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(this, R.string.report_copied, Toast.LENGTH_SHORT).show()
        }
    }
}
