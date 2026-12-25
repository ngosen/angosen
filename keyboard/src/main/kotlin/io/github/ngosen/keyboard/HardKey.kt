package io.github.ngosen.keyboard

/** What a key on a physical keyboard does: typed through the engine, or left to the app. */
sealed interface HardKey {
    data class Text(val text: String) : HardKey

    data object Backspace : HardKey

    data object Enter : HardKey

    data object Pass : HardKey

    companion object {
        // Android's KeyEvent and KeyCharacterMap values, kept here so this needs no android.*.
        const val DEL = 67
        const val ENTER = 66
        const val NUMPAD_ENTER = 160
        const val COMBINING_ACCENT = Int.MIN_VALUE

        /**
         * [keyCode] with the character it makes, 0 for none; [shortcut] when Ctrl, Alt, Meta or
         * Fn is held, so Ctrl+C and the like reach the app untouched.
         */
        fun of(keyCode: Int, char: Int, shortcut: Boolean): HardKey = when {
            shortcut -> Pass
            keyCode == DEL -> Backspace
            keyCode == ENTER || keyCode == NUMPAD_ENTER -> Enter
            char and COMBINING_ACCENT != 0 -> Pass
            char < ' '.code || char == 0x7f -> Pass
            else -> Text(String(Character.toChars(char)))
        }
    }
}
