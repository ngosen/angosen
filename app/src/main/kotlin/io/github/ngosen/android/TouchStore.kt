package io.github.ngosen.android

import android.content.Context
import android.content.SharedPreferences
import io.github.ngosen.keyboard.HabitBook

/**
 * Where the user's finger lands on each key, for each way of typing ([HabitBook]), kept apart
 * from the settings so saving it does not wake settings listeners. Left out of every
 * backup: it fits one hand on one screen.
 */
internal class TouchStore(context: Context) : HabitBook.Store {
    private val prefs = context.getSharedPreferences("touch", Context.MODE_PRIVATE)

    // A damaged file (a value of another type) must not stop the keyboard from starting.
    override fun read(key: String): String? = runCatching { prefs.getString(key, null) }.getOrNull()

    override fun write(key: String, value: String) = prefs.edit().putString(key, value).apply()

    /**
     * Drops every mode's saved habits and tells the keyboard to drop the ones it holds. A counter,
     * not a removal: removing a key that was never saved notifies no listener.
     */
    fun forget() = prefs.edit()
        .apply { for (key in HabitBook.ALL_KEYS) remove(key) }
        .putInt(FORGOTTEN, prefs.getInt(FORGOTTEN, 0) + 1).apply()

    /**
     * Calls [onForget] when the habits are forgotten, from the settings screen. The caller keeps
     * the returned listener: SharedPreferences holds it only weakly.
     */
    fun onForget(onForget: () -> Unit): SharedPreferences.OnSharedPreferenceChangeListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == FORGOTTEN) onForget()
        }.also { prefs.registerOnSharedPreferenceChangeListener(it) }

    fun unlisten(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.unregisterOnSharedPreferenceChangeListener(listener)

    private companion object {
        const val FORGOTTEN = "forgotten"
    }
}
