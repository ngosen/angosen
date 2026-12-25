package io.github.ngosen.android

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import io.github.ngosen.keyboard.LearnedDisk
import io.github.ngosen.keyboard.LearnedWords
import java.io.File
import java.util.concurrent.Executors

/**
 * The files Đoán dấu learns into, and what is remembered about them between runs. Written
 * synchronously, on the worker thread: a forget asked for must survive a kill right after.
 */
@SuppressLint("ApplySharedPref")
internal class LearnedFiles(context: Context) : LearnedDisk {
    private val prefs = context.getSharedPreferences("learned", Context.MODE_PRIVATE)
    private val dir = dir(context)

    override var forgetsAsked: Int
        get() = prefs.getInt(FORGETS_ASKED, 0)
        set(value) {
            commit { putInt(FORGETS_ASKED, value) }
        }

    override var forgetsDone: Int
        get() = prefs.getInt(FORGETS_DONE, 0)
        set(value) {
            commit { putInt(FORGETS_DONE, value) }
        }

    override var broken: Boolean
        get() = prefs.getBoolean(BROKEN, false)
        set(value) {
            commit { putBoolean(BROKEN, value) }
        }

    // The counts as last written; null until the first write, when the file still holds what
    // was read. A failed write leaves its values in memory, so the getters cannot tell.
    private var written: Pair<Int, Int>? = null

    override val writtenAsked: Int get() = synchronized(this) { written?.first ?: forgetsAsked }
    override val writtenDone: Int get() = synchronized(this) { written?.second ?: forgetsDone }

    // The main thread asks, the worker records the rest: one at a time, so each success
    // records the values its own write took.
    private fun commit(edit: SharedPreferences.Editor.() -> Unit): Boolean = synchronized(this) {
        if (written == null) written = forgetsAsked to forgetsDone
        val ok = prefs.edit().apply(edit).commit()
        if (ok) written = forgetsAsked to forgetsDone
        ok
    }

    /**
     * The core removes what it learned, copies of unreadable files and unfinished writes, under
     * the lock its stores take, and keeps the user's own words, which are not learned.
     */
    override fun removeFiles(): Boolean = runCatching { Core.forgetFiles(File(dir, "learned").path) }.getOrDefault(false)

    // A failed write keeps its values in memory and leaves the file behind them, so an empty
    // commit writes them again; with nothing behind, it writes nothing.
    override fun flush(): Boolean = commit { }

    companion object {
        private const val FORGETS_ASKED = "forgets_asked"
        private const val FORGETS_DONE = "forgets_done"
        private const val BROKEN = "broken"

        fun dir(context: Context) = File(context.filesDir, "diacritics")
    }
}

/**
 * The process's one [LearnedWords], shared by the keyboard and the settings screen, which run
 * in the same process. Its worker thread lives as long as the process. Main thread only.
 */
internal object Learned {
    private var words: LearnedWords<CoreStore>? = null

    fun words(context: Context): LearnedWords<CoreStore> = words ?: run {
        val worker = Executors.newSingleThreadExecutor { Thread(it, "ngosen-store") }
        val main = Handler(Looper.getMainLooper())
        LearnedWords<CoreStore>(LearnedFiles(context.applicationContext), worker::execute) { main.post(it) }
    }.also { words = it }

    /**
     * Opens the store as the keyboard does, once per process and only when the guard allows;
     * [opened] is called on the main thread with it, and not at all when it does not open.
     */
    fun open(context: Context, opened: (CoreStore) -> Unit) {
        val app = context.applicationContext
        val guard = StoreGuard(app)
        words(app).open(
            mayOpen = { guard.mayOpen() },
            open = {
                // A missing or unreadable table must not take the keyboard down with it.
                runCatching { CoreStore.open(app.assets, LearnedFiles.dir(app)) }.getOrNull()
                    .also { guard.opened() }
            },
            opened = { store ->
                AutoBackup(app).takeWords()
                opened(store)
            },
        )
    }
}
