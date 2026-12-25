package io.github.ngosen.android

import android.content.Context
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.view.ContextThemeWrapper
import io.github.ngosen.keyboard.KeyColours
import io.github.ngosen.keyboard.KeyTint

/** The context the keyboard's views are made with, for resources in the colours the user chose. */
internal object KeyContext {
    /** [base] with [theme], the one it runs with, in light or dark and in the hue of [tint]. */
    fun of(base: Context, theme: Int, colours: KeyColours, tint: KeyTint): Context {
        val night = when (colours) {
            KeyColours.PHONE -> null
            KeyColours.LIGHT -> Configuration.UI_MODE_NIGHT_NO
            KeyColours.DARK -> Configuration.UI_MODE_NIGHT_YES
        }
        // Only the night bits: size, font scale and direction stay the phone's.
        val only = night?.let {
            Configuration().apply {
                fontScale = 0f
                uiMode = it
            }
        }
        return ContextThemeWrapper(base, theme).apply {
            only?.let(::applyOverrideConfiguration)
            getTheme().applyStyle(style(tint), true)
        }
    }

    private fun style(tint: KeyTint) = when (tint) {
        KeyTint.JADE -> R.style.KeyTint_Jade
        KeyTint.LOTUS -> R.style.KeyTint_Lotus
        KeyTint.VIOLET -> R.style.KeyTint_Violet
        KeyTint.SEA -> R.style.KeyTint_Sea
        KeyTint.CLAY -> R.style.KeyTint_Clay
        KeyTint.GREY -> R.style.KeyTint_Grey
        KeyTint.PHONE -> R.style.KeyTint_Phone
        KeyTint.CELADON -> R.style.KeyTint_Celadon
        KeyTint.COBALT -> R.style.KeyTint_Cobalt
        KeyTint.EEL -> R.style.KeyTint_Eel
    }

    /** Whether [context] is the keyboard's own service, in whatever colours, and not a settings page. */
    fun inKeyboard(context: Context): Boolean =
        context is InputMethodService || (context as? ContextThemeWrapper)?.baseContext is InputMethodService

    fun dark(context: Context) =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
}
