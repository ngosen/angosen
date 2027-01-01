package io.github.ngosen.android

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import io.github.ngosen.keyboard.ClipHistory
import org.json.JSONArray

/**
 * The clipboard history, kept for the life of the process: the input method service is made
 * again on every switch back to it, and the settings screen turns the history off from the same
 * process. Recent texts stay in memory only, pictures in files of [ClipPictures]; pinned texts are saved in the app's private storage,
 * excluded from backups like all app data. Touched on the main thread.
 */
internal object Clips {
    // Time since boot, sleep included: an hour of the phone asleep still clears a copy.
    val history = ClipHistory({ SystemClock.elapsedRealtime() })

    /**
     * When the copy last judged was made. Android may report the same copy again once it has
     * classified it, by then perhaps under another field or another service instance, and that
     * must not overturn a refusal.
     */
    var judged = 0L

    /**
     * Notes that the copy made [at] was judged. The time is saved, nothing else: once Android has
     * stopped the process, a copy refused must not be taken for one missed meanwhile.
     */
    fun judge(at: Long) {
        judged = at
        history.copied()
        store?.edit()?.putLong(JUDGED, at)?.apply()
    }

    /** When the history was last turned on: what was copied before stays out. */
    var since = 0L
        private set

    fun turnedOn(context: Context) {
        open(context)
        since = System.currentTimeMillis()
        store?.edit()?.putLong(SINCE, since)?.apply()
    }

    /** When a picture was copied that would be kept, had the user said to keep pictures; 0 for none. */
    var pictureMissed = 0L

    /** When a picture too big to keep was copied; 0 for none. */
    var pictureTooBig = 0L

    /** Shows a picture that has just been read, in the keyboard there is by then. */
    var shown: (() -> Unit)? = null

    private var opened = false
    private var store: SharedPreferences? = null

    /** Loads the saved pins once per process and saves them from then on, whenever they change. */
    fun open(context: Context) {
        if (opened) return
        opened = true
        history.keepMillis = Prefs(context.applicationContext).clipKeep.millis
        val prefs = context.applicationContext.getSharedPreferences("clips", Context.MODE_PRIVATE)
        store = prefs
        judged = prefs.getLong(JUDGED, 0L)
        since = prefs.getLong(SINCE, 0L)
        // A damaged file must not stop the keyboard from starting: it loses the pins, nothing more.
        val saved = runCatching {
            val array = JSONArray(prefs.getString(PINNED, null) ?: "[]")
            List(array.length()) { array.getString(it) }
        }.getOrElse { emptyList() }
        history.restorePinned(saved)
        history.onPinnedChanged = { texts -> save(prefs, texts) }
        ClipPictures.open(context)
    }

    // On disk before going on: a pin taken off because its text turned out secret must not come
    // back from a write lost in a crash. Pins change only on a tap, so the wait is rare.
    @SuppressLint("ApplySharedPref")
    private fun save(prefs: SharedPreferences, texts: List<String>): Boolean {
        val edit = prefs.edit()
        if (texts.isEmpty()) edit.remove(PINNED) else edit.putString(PINNED, JSONArray(texts).toString())
        return edit.commit()
    }

    /**
     * Drops every copy, pins included, from memory and storage. True once the removal is on
     * disk: the setting must not be saved as off while the pins still are.
     */
    fun forget(context: Context): Boolean {
        open(context)
        history.forget()
        ClipPictures.cancel()
        return store?.let { save(it, emptyList()) } ?: false
    }

    /** Drops the pictures, those still being read included. */
    fun forgetPictures(context: Context) {
        open(context)
        history.forgetPictures()
        ClipPictures.cancel()
    }

    private const val JUDGED = "judged"
    private const val SINCE = "since"
    private const val PINNED = "pinned"
}
