package io.github.ngosen.android

import android.content.Context
import android.content.SharedPreferences
import io.github.ngosen.keyboard.HabitBook
import io.github.ngosen.keyboard.KeyboardFit

/**
 * Where the user's finger lands on each key, for each way of typing ([HabitBook]), kept apart
 * from the settings so saving it does not wake settings listeners. Goes only into a backup file
 * the user saves, never into the copy Android keeps.
 */
internal class TouchStore(context: Context) : HabitBook.Store {
    private val prefs = context.getSharedPreferences("touch", Context.MODE_PRIVATE)

    // A damaged file (a value of another type) must not stop the keyboard from starting.
    override fun read(key: String): String? = runCatching { prefs.getString(key, null) }.getOrNull()

    override fun write(key: String, value: String) = prefs.edit().putString(key, value).apply()

    init {
        // Before anything is restored: a phone's habits restored on a tablet must not count as its own.
        HabitBook.settle(this, KeyboardFit.splitAtFirst(context.resources.configuration.smallestScreenWidthDp))
    }

    /** Drops every mode's saved habits and tells the keyboard to drop the ones it holds. */
    fun forget() {
        prefs.edit().apply { for (key in HabitBook.ALL_KEYS) remove(key) }.apply()
        tell()
    }

    /** Takes the habits of a backup file in, as [HabitBook.restore] does, and tells the keyboard. */
    fun restore(saved: Map<String, String>): Boolean = HabitBook.restore(this, saved).also { if (it) tell() }

    // A counter, not the keys themselves: the keyboard's own saves must not reach its listener, and
    // removing a key that was never saved notifies none.
    private fun tell() = prefs.edit().putInt(REPLACED, prefs.getInt(REPLACED, 0) + 1).apply()

    /**
     * Calls [onReplaced] when the habits were forgotten or restored, from the settings screen. The
     * caller keeps the returned listener: SharedPreferences holds it only weakly.
     */
    fun onReplaced(onReplaced: () -> Unit): SharedPreferences.OnSharedPreferenceChangeListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == REPLACED) onReplaced()
        }.also { prefs.registerOnSharedPreferenceChangeListener(it) }

    fun unlisten(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.unregisterOnSharedPreferenceChangeListener(listener)

    private companion object {
        const val REPLACED = "replaced"
    }
}
