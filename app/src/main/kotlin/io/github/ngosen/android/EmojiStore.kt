package io.github.ngosen.android

import android.content.Context
import io.github.ngosen.keyboard.EmojiList
import io.github.ngosen.keyboard.EmojiPicks
import io.github.ngosen.keyboard.EmojiRecents
import java.io.IOException

/** The emoji kept on the device, apart from the settings: a change there reloads the keyboard. */
internal object EmojiStore {
    const val NAME = "emoji"
    const val RECENT = "recent"
    const val PICKS = "picks"

    private const val ASSET = "emoji/emoji.txt"

    /** The emoji and their names, or null when they cannot be read. */
    fun load(context: Context): EmojiList? = try {
        context.assets.open(ASSET).bufferedReader().useLines { EmojiList.parse(it) }
    } catch (_: IOException) {
        null
    }

    /** The emoji used lately. */
    fun recents(context: Context) =
        EmojiRecents(context.getSharedPreferences(NAME, Context.MODE_PRIVATE).getString(RECENT, null))

    /** The emoji picked for typed words, as [EmojiPicks] stores them. */
    fun picks(context: Context): String? =
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE).getString(PICKS, null)

    /** Adds the picks [theirs] to those kept here. */
    fun addPicks(context: Context, theirs: String) {
        val merged = EmojiPicks.merged(picks(context), theirs)
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE).edit().putString(PICKS, merged).apply()
    }

    /** Forgets the emoji picked for typed words, with the learned words. */
    fun forgetPicks(context: Context) {
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE).edit().remove(PICKS).apply()
    }
}
