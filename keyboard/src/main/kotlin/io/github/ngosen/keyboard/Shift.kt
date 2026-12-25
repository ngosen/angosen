package io.github.ngosen.keyboard

import java.util.Locale

/**
 * Shift and Caps Lock. One tap capitalizes the next letter, a second tap within
 * [DOUBLE_TAP_MS] locks it, a tap while locked releases it.
 */
class Shift {
    enum class Mode { OFF, ONCE, LOCKED }

    var mode: Mode = Mode.OFF
        private set(value) {
            if (field == value) return
            field = value
            onChange?.invoke(value)
        }

    /** Called when [mode] changes. */
    var onChange: ((Mode) -> Unit)? = null

    /** When Shift was last tapped, null when a tap now cannot be the second of two. */
    private var lastTapMs: Long? = null

    val active: Boolean get() = mode != Mode.OFF

    fun tap(nowMs: Long) {
        mode = when (mode) {
            Mode.OFF -> Mode.ONCE
            Mode.ONCE -> if (lastTapMs?.let { nowMs - it <= DOUBLE_TAP_MS } == true) Mode.LOCKED else Mode.OFF
            Mode.LOCKED -> Mode.OFF
        }
        lastTapMs = nowMs
    }

    /** The Caps Lock key: locks at once, or releases. */
    fun toggleLock() {
        mode = if (mode == Mode.LOCKED) Mode.OFF else Mode.LOCKED
        lastTapMs = null
    }

    /** A letter was typed: a one-shot shift is used up. */
    fun consumed() {
        if (mode == Mode.ONCE) mode = Mode.OFF
    }

    /** The app says whether the caret is at the start of a sentence; Caps Lock wins. */
    fun autoCapitalize(capsHere: Boolean) {
        if (mode != Mode.LOCKED) mode = if (capsHere) Mode.ONCE else Mode.OFF
    }

    fun apply(text: String): String = if (active) text.uppercase(Locale.ROOT) else text

    companion object {
        const val DOUBLE_TAP_MS = 350L
    }
}
