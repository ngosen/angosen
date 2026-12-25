package io.github.ngosen.android

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.provider.Settings
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import io.github.ngosen.keyboard.VoiceKeyboards

/**
 * Voice typing through the phone's own voice keyboard, which records and recognizes: this app
 * needs neither the microphone nor the network for it.
 */
internal class VoiceTyping(private val ime: InputMethodService) {
    fun available() = available(ime)

    /** Switches to the voice keyboard, or to the system's keyboard list where it can be turned on. */
    fun open() {
        // Looked up again: it may have been turned on, off or removed since the button showed.
        val target = find() ?: return
        if (target.enabled) {
            ime.switchInputMethod(target.id)
            return
        }
        openList()
    }

    /** See [VoiceKeyboards.speechOff]. */
    fun speechOff() = VoiceKeyboards.speechOff(installed(ime))

    /** The system's keyboard list, with a word on what to turn on there. */
    fun openList() {
        Toast.makeText(ime, R.string.voice_turn_on, Toast.LENGTH_LONG).show()
        ime.requestHideSelf(0)
        try {
            ime.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            // A phone without the page: the message already says what to look for.
        }
    }

    private fun find() = find(ime)

    companion object {
        /** Whether the phone has a voice keyboard to switch to, or one to turn on first. */
        fun available(context: Context): Boolean = find(context) != null

        private fun find(context: Context) = VoiceKeyboards.choose(installed(context))

        private fun installed(context: Context): List<VoiceKeyboards.Found> {
            val manager = context.getSystemService(InputMethodManager::class.java)
            val installed = manager.inputMethodList.filter { it.packageName in VoiceKeyboards.PACKAGES && it.hasVoice() }
            if (installed.isEmpty()) return emptyList()
            val enabled = manager.enabledInputMethodList.mapTo(HashSet()) { it.id }
            return installed.map { VoiceKeyboards.Found(it.id, it.packageName, it.id in enabled) }
        }

        private fun InputMethodInfo.hasVoice() = (0 until subtypeCount).any { getSubtypeAt(it).mode == "voice" }
    }
}
