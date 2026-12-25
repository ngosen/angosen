package io.github.ngosen.android

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.TextView

/** Which voice typing the microphone button opens. */
internal class VoiceSettingsActivity : SettingsPage() {
    private var showVoice = {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page(R.layout.activity_voice_settings)
        showVoice = voiceChoices()
    }

    /** Google's speech app may have come or gone meanwhile. */
    override fun onResume() {
        super.onResume()
        showVoice()
    }

    /**
     * Where the microphone button dictates; the choice that needs the microphone asks for it when
     * taken. Returns how to show which of them this phone can do now.
     */
    private fun voiceChoices(): () -> Unit {
        val choose = radioRows<Boolean?>(
            mapOf(
                false to (R.id.row_voice_google to R.id.radio_voice_google),
                true to (R.id.row_voice_inside to R.id.radio_voice_inside),
            ),
            null,
        ) {
            prefs.voiceInside = it == true
            // Refused, the keyboard's bar says so and offers to ask again.
            if (it == true && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 0)
            }
        }
        findViewById<View>(R.id.voice_install).setOnClickListener { openStore(Dictation.SPEECH_PACKAGE) }
        return {
            val google = VoiceTyping.available(this)
            val inside = Dictation.available(this)
            setRowEnabled(findViewById(R.id.row_voice_google), google)
            setRowEnabled(findViewById(R.id.row_voice_inside), inside)
            // A choice that cannot work is not shown as made: the keyboard has no microphone then.
            choose(prefs.voiceInside.takeIf { if (it) inside else google })
            findViewById<TextView>(R.id.voice_inside_summary).setText(
                when {
                    inside -> R.string.voice_inside_summary
                    Dictation.newEnough() -> R.string.voice_inside_missing
                    else -> R.string.voice_inside_old
                },
            )
            val missing = !google || (Dictation.newEnough() && !inside)
            findViewById<View>(R.id.voice_missing).visibility = if (missing) View.VISIBLE else View.GONE
        }
    }

    /** The app's page in the phone's store, or on the web without one. */
    private fun openStore(app: String) {
        for (page in listOf("market://details?id=$app", "https://play.google.com/store/apps/details?id=$app")) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page)))
                return
            } catch (_: ActivityNotFoundException) {
            }
        }
    }
}
