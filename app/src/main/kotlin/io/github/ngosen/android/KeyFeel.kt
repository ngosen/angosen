package io.github.ngosen.android

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import io.github.ngosen.keyboard.Vibration

/**
 * The vibration of a key tap. A phone with a page for keyboard vibration decides it all; on others
 * it is the phone's touch feedback, or the strength the user set.
 */
internal object KeyFeel {
    /** [Vibration.SYSTEM] or 1 to [Vibration.STRONGEST], from the settings. */
    var level = Vibration.SYSTEM

    private var vibrator: Vibrator? = null

    // Whether the phone has the page; asked once, as every key needs it.
    private var phoneDecides: Boolean? = null

    fun tap(view: View, long: Boolean = false) {
        val phone = phoneDecides(view.context)
        if (level == Vibration.SYSTEM || phone) {
            // A long press is touch feedback to Android, which the phone's keyboard switch does not cover.
            view.performHapticFeedback(if (long && !phone) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.KEYBOARD_TAP)
            return
        }
        val v = vibrator ?: vibratorOf(view.context)?.also { vibrator = it } ?: return
        // A plain run of the motor: some phones claim a tuned click of their own and play nothing.
        val effect = VibrationEffect.createOneShot(Vibration.durationMs(level, long), VibrationEffect.DEFAULT_AMPLITUDE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
        } else {
            // Unnamed, Do Not Disturb would take it for media.
            @Suppress("DEPRECATION")
            v.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build())
        }
    }

    /** Opens the phone's page for keyboard vibration, or null on phones without one. */
    fun phonePage(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        val page = Intent("android.settings.KEYBOARD_VIBRATION_SETTINGS").setPackage(SETTINGS_APP)
        return page.takeIf { context.packageManager.resolveActivity(it, PackageManager.MATCH_DEFAULT_ONLY) != null }
    }

    fun phoneDecides(context: Context): Boolean =
        phoneDecides ?: (phonePage(context) != null).also { phoneDecides = it }

    /** Whether the phone lets keys vibrate: by its keyboard setting if it has one, else by touch feedback. */
    fun phoneVibrates(context: Context): Boolean {
        fun setting(name: String): Int? = try {
            Settings.System.getString(context.contentResolver, name)?.toIntOrNull()
        } catch (_: SecurityException) {
            // Not every version lets apps read these.
            null
        }
        // The keyboard setting may be stored on phones that ignore it.
        val own = hasKeyboardSetting()
        return Vibration.phoneVibrates(
            allowed = setting("vibrate_on") != 0,
            own = own,
            enabled = setting(if (own) "keyboard_vibration_enabled" else "haptic_feedback_enabled") != 0,
            strength = setting(if (own) "keyboard_vibration_intensity" else "haptic_feedback_intensity")?.takeIf { it >= 0 },
        )
    }

    @SuppressLint("DiscouragedApi") // Android's own resource has no other name to go by
    private fun hasKeyboardSetting(): Boolean {
        val android = Resources.getSystem()
        val id = android.getIdentifier("config_keyboardVibrationSettingsSupported", "bool", "android")
        if (id != 0) return android.getBoolean(id)
        // Android 15 told it by a strength of its own for keyboards.
        val strength = android.getIdentifier("config_keyboardHapticFeedbackFixedAmplitude", "dimen", "android")
        return strength != 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && android.getFloat(strength) > 0f
    }

    private fun vibratorOf(context: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            context.getSystemService(Vibrator::class.java)
        }

    private const val SETTINGS_APP = "com.android.settings"
}
