package io.github.ngosen.android

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings

/** Asks for the microphone on the keyboard's behalf, as an input method cannot; it shows nothing itself. */
internal class MicPermissionActivity : Activity() {
    private var asked = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        asked = SystemClock.elapsedRealtime()
        if (savedInstanceState == null) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 0)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        // Answered before anyone could: refused for good, so only the app's settings page can change it.
        if (!granted && grantResults.isNotEmpty() && SystemClock.elapsedRealtime() - asked < NOBODY_MS) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
        finish()
    }

    private companion object {
        const val NOBODY_MS = 400L
    }
}
