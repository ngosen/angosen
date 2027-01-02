package io.github.ngosen.android

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.util.Log
import io.github.ngosen.keyboard.AutoChoice
import io.github.ngosen.keyboard.AutoSend
import io.github.ngosen.keyboard.BackupContents
import io.github.ngosen.keyboard.BackupFile
import io.github.ngosen.keyboard.Shortcut
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The copy Android keeps with the user's Google account: what goes into it, and what is done with
 * the one that comes back on a new phone. [BackupAgent] only passes files on.
 */
@SuppressLint("ApplySharedPref")
internal class AutoBackup(private val app: Context) {
    // Apart from the settings: a file the user restores must not reach these.
    private val state = app.getSharedPreferences(STATE, Context.MODE_PRIVATE)
    private val folder = File(app.filesDir, FOLDER)
    private val own = File(app.noBackupFilesDir, FOLDER)
    private val last = File(own, LAST)
    private val words = File(own, WAITING)

    /** Whether Android may take a copy; null when an older version never asked. */
    var on: Boolean?
        get() = choice(ON)
        set(value) {
            synchronized(dropped) {
                choose(ON, value)
                if (value != true) {
                    dropped.incrementAndGet()
                    last.delete()
                }
            }
        }

    /** Whether the learned words go with it; null when not asked yet. */
    var withWords: Boolean?
        get() = choice(WITH_WORDS)
        set(value) {
            synchronized(dropped) {
                choose(WITH_WORDS, value)
                if (value != true) dropSentWords()
            }
        }

    /** The question was put once, answered or not. */
    var asked: Boolean
        get() = state.getBoolean(ASKED, false)
        set(value) = state.edit().putBoolean(ASKED, value).apply()

    /** Whether a copy from this phone, or the one it came from, may be with Google. */
    val sent: Boolean get() = state.getBoolean(SENT, false)

    /** When a copy was last made for Android, as an ISO date and time: whether it was taken is never told. */
    val handed: String? get() = state.getString(HANDED, null)

    private fun choice(key: String) = if (state.contains(key)) state.getBoolean(key, false) else null

    private fun choose(key: String, value: Boolean?) {
        state.edit().run { if (value == null) remove(key) else putBoolean(key, value) }.commit()
    }

    /** Android drops a file that comes back unless its folder is there. */
    fun makeFolder(): Boolean = folder.isDirectory || folder.mkdirs()

    /**
     * The file to hand to Android now, or null for none; [encrypted] as Android says. Asked for twice each
     * time, first only for its size, so a second call must decide as the first did.
     */
    fun pack(encrypted: Boolean): File? {
        val seen = dropped.get()
        val contents = if (on == true && encrypted) attempt { contents() } else null
        val out = File(folder, COPY)
        makeFolder()
        val written = contents != null && attempt { write(contents, out) } != null
        synchronized(dropped) {
            // Something in it was turned off or forgotten while it was read.
            if (seen != dropped.get()) return pack(encrypted)
            val send = AutoSend.choose(on, sent, state.getBoolean(OWED, false), encrypted, written, last.exists())
            Log.i(TAG, "copy: $send")
            val ready = when (send) {
                AutoSend.NOTHING -> false
                AutoSend.BLANK -> attempt { write(blank(), out) } != null
                AutoSend.LAST -> attempt { last.copyTo(out, overwrite = true) } != null
                // Good to send even when there is no room to keep it as well.
                AutoSend.NOW -> true.also { attempt { keep(out) } }
            }
            if (!ready) return null.also { out.delete() }
            // Before it goes: a copy that might be there must be known about.
            val now = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES).toString()
            state.edit().putBoolean(SENT, true).run {
                if (send == AutoSend.BLANK) remove(HANDED) else putString(HANDED, now)
                // Not after a blank one: Android asks twice, to measure and then to take.
                if (send == AutoSend.NOW) remove(OWED) else this
            }.commit()
        }
        return out
    }

    /** Android would not take the copy, being too large. */
    fun refused() = state.edit().remove(HANDED).apply()

    /** Keeps [copy] as the last good one, whole or not at all. */
    private fun keep(copy: File) {
        own.mkdirs()
        val new = File(own, "$LAST.new")
        copy.copyTo(new, overwrite = true)
        if (!new.renameTo(last)) throw IOException("not kept")
    }

    private fun blank() = BackupContents(
        ErrorLog.versionName(app), Build.MODEL, LocalDate.now().toString(), auto = AutoChoice(on, withWords),
    )

    /** Everything that belongs in the copy; null when some of it cannot be read. */
    private fun contents(): BackupContents? {
        // Not all of the copy that came back is in here yet.
        if (!state.getBoolean(STARTED, false)) return null
        val shortcuts = Shortcuts.loadOrNull(app.filesDir) ?: return null
        val disk = LearnedFiles(app)
        val learned = when {
            withWords != true -> null
            // Those still waiting for the store are not in its files yet.
            words.exists() -> words.readText()
            disk.broken -> return null
            else -> Core.exportFiles(File(LearnedFiles.dir(app), "learned").path) ?: return null
        }
        return blank().copy(
            settings = Prefs(app).forBackup(),
            shorthand = CoreShorthand.list(app.filesDir).associate { it.key to it.expands },
            shortcuts = shortcuts,
            // Words about to be forgotten are not sent; the user's own stay.
            learned = if (disk.forgetsDone < disk.forgetsAsked) learned?.let(::ownWords) else learned,
            picks = if (withWords == true) EmojiStore.picks(app).orEmpty() else null,
        )
    }

    private fun write(contents: BackupContents, to: File) =
        to.outputStream().buffered().use { BackupFile.write(contents, Prefs.KEYS, it) }

    /**
     * At the start of the process, before anything reads a setting: on a new phone, takes in the copy
     * that came back, all but the learned words, which wait for their store.
     */
    fun start() {
        if (state.getBoolean(STARTED, false)) return
        // Decided once: what follows leaves traces a second look would take for use.
        if (!state.contains(FRESH)) state.edit().putBoolean(FRESH, fresh()).commit()
        val fresh = state.getBoolean(FRESH, false)
        // Where the last good copy is kept: it goes back to Android until all of it is in here.
        val copy = File(folder, COPY)
        if (fresh && copy.exists()) {
            own.mkdirs()
            if (!copy.renameTo(last)) throw IOException("copy not moved")
        }
        copy.delete()
        if (fresh) {
            Prefs.takeNewDefaults(app)
            val tries = state.getInt(TRIES, 0)
            if (last.exists()) {
                // Counted first: a copy that stops the app must not stop the keyboard for good.
                state.edit().putInt(TRIES, tries + 1).putBoolean(SENT, true).commit()
                if (tries < MOST_TRIES && !takeIn(last)) {
                    // Nothing stopped the app; until there is room for the rest, the whole copy stays with Google.
                    state.edit().putInt(TRIES, tries).commit()
                    return
                }
            } else if (tries == 0) {
                choose(ON, true)
            }
        }
        state.edit().putBoolean(STARTED, true).commit()
    }

    private fun fresh() = app.getSharedPreferences("settings", Context.MODE_PRIVATE).all.isEmpty() &&
        app.filesDir.list().orEmpty().all { it == FOLDER } && app.noBackupFilesDir.list().orEmpty().all { it == FOLDER }

    /** False when some of [copy] could not be written, to be tried again. */
    private fun takeIn(copy: File): Boolean {
        val read = attempt { copy.inputStream().buffered().use { BackupFile.read(it, Prefs.KEYS) } }
        // Damaged, or from a newer version: trying again would not help.
        val contents = (read as? BackupFile.Read.Contents)?.contents ?: return true
        // Each once, so that trying again does not undo what the user has changed since.
        fun step(name: String, what: () -> Boolean): Boolean {
            if (state.getBoolean(name, false)) return true
            return (attempt(what) == true).also { if (it) state.edit().putBoolean(name, true).commit() }
        }
        val done = listOf(
            step("took_settings") {
                contents.settings?.let { Prefs(app).restore(it, contents.model == Build.MODEL, wear = null) } ?: true
            },
            step("took_shortcuts") {
                contents.shortcuts?.let { theirs -> Shortcuts.change(app.filesDir) { Shortcut.merged(it, theirs).list } } ?: true
            },
            step("took_shorthand") { contents.shorthand?.let { Backups.takeShorthand(app, it) } ?: true },
            step("took_picks") {
                contents.picks?.takeIf { it.isNotEmpty() }?.let { EmojiStore.addPicks(app, it) }
                true
            },
            step("took_words") {
                contents.learned?.let {
                    own.mkdirs()
                    words.writeText(it)
                }
                true
            },
            step("took_choice") {
                state.edit().run {
                    contents.auto?.on?.let { putBoolean(ON, it) }
                    contents.auto?.words?.let { putBoolean(WITH_WORDS, it) }
                    commit()
                }
            },
        )
        return done.all { it }
    }

    /** Once the store is open: the learned words that came back go in. */
    fun takeWords() {
        if (!words.exists()) return
        Learned.words(app).withStore(task = { s -> attempt { s.takeIn(words.readText()) } ?: Backup.TakeIn.Failed }) {
            // Refused: nothing in it, or nothing to be read. Otherwise it is tried again next time.
            if (it is Backup.TakeIn.Done || it is Backup.TakeIn.Refused) words.delete()
            // Those already in may be forgotten one by one before the rest go in.
            if (it is Backup.TakeIn.MyWordsFailed) keepOwnWaiting()
        }
    }

    /** The learned words are being forgotten: no copy of them may come back. */
    fun forgetWords() {
        keepOwnWaiting()
        dropSentWords()
    }

    private fun keepOwnWaiting() {
        if (words.exists() && attempt { words.writeText(ownWords(words.readText())) } == null) words.delete()
    }

    /** [learned] with only the words the user added by hand, which are not forgotten with the others. */
    private fun ownWords(learned: String) = JSONObject(learned).put("dictionary", "").apply { remove("bian_keys") }.toString()

    /** Some learned words are gone: a copy that still holds them is not sent again, but written over. */
    fun dropSentWords() = synchronized(dropped) {
        dropped.incrementAndGet()
        last.delete()
        if (sent) state.edit().putBoolean(OWED, true).commit()
    }

    private fun <T> attempt(what: () -> T): T? = try {
        what()
    } catch (e: Exception) {
        Log.w(TAG, "copy: ${e.javaClass.simpleName}")
        null
    }

    companion object {
        /** Before Android 9 no copy is encrypted with the screen lock, so none is made. */
        val possible = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

        // Counts what was turned off or forgotten, for a copy being read meanwhile. Also the lock.
        private val dropped = AtomicInteger()

        private const val TAG = "NgoSenBackup"
        private const val STATE = "auto-backup"
        // Named in the backup rules too.
        private const val FOLDER = "auto-backup"
        private const val COPY = "ngosen.zip"
        private const val LAST = "last.zip"
        private const val WAITING = "words.json"
        private const val ON = "on"
        private const val WITH_WORDS = "words"
        private const val ASKED = "asked"
        private const val HANDED = "handed"
        private const val SENT = "sent"
        // A copy sent before holds words the user wants gone.
        private const val OWED = "owed"
        private const val TRIES = "tries"
        private const val MOST_TRIES = 2
        private const val FRESH = "fresh"
        private const val STARTED = "started"
    }
}
