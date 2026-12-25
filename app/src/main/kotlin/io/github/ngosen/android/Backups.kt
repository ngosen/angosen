package io.github.ngosen.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import io.github.ngosen.keyboard.BackupContents
import io.github.ngosen.keyboard.BackupFile
import io.github.ngosen.keyboard.BackupThemes
import io.github.ngosen.keyboard.HabitBook
import io.github.ngosen.keyboard.Shortcut
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.Executors

/**
 * Saves a backup to a file the user picked, and takes one back in. It outlives the page: turning
 * the phone or leaving while a file is written must not stop it halfway. Main thread only.
 */
internal object Backups {
    enum class Part { SETTINGS, SHORTCUTS, THEMES, TOUCH, WORDS }

    /** A file read and checked, before the user says what to take from it. */
    class Found(val contents: BackupContents, val phrases: Int, val myWords: Int) {
        val sameModel = contents.model == Build.MODEL

        /** The parts with something in them. */
        val parts: Set<Part> = setOfNotNull(
            Part.SETTINGS.takeIf { contents.settings != null || contents.shorthand != null },
            Part.SHORTCUTS.takeIf { !contents.shortcuts.isNullOrEmpty() },
            Part.THEMES.takeIf { !contents.themes?.all.isNullOrEmpty() },
            Part.TOUCH.takeIf { !contents.touch.isNullOrEmpty() },
            Part.WORDS.takeIf { phrases > 0 || myWords > 0 || !contents.picks.isNullOrEmpty() },
        )

        /** The parts ticked so far, kept here for when the phone is turned while it asks. */
        val picked: MutableSet<Part> = parts.toMutableSet()
    }

    enum class Why { NOT_BACKUP, NEWER, DAMAGED, UNREADABLE, EMPTY }

    sealed interface State {
        data object Idle : State
        data object Saving : State
        data object Reading : State
        data object Restoring : State

        /** Saved, but for the parts in [missed], which could not be read. */
        data class Saved(val missed: Set<Part>) : State
        data object WordsSaved : State
        data object NoWords : State
        data object NotSaved : State
        class Asking(val found: Found) : State
        data class Refused(val why: Why) : State

        /**
         * [kept]: shortcuts the phone had already with another text; [left]: themes there was no room
         * for; [ownTouch]: the phone knows its user's touches better than the file did.
         */
        data class Restored(
            val done: Set<Part>,
            val missed: Set<Part>,
            val kept: Int,
            val left: Int,
            val ownTouch: Boolean = false,
        ) : State
    }

    var state: State = State.Idle
        private set(value) {
            field = value
            onChange?.invoke()
        }

    /** How often settings came in: a page drawn before the last time shows old ones. */
    @Volatile var settingsTaken = 0
        private set

    /** The page showing the state now. */
    var onChange: (() -> Unit)? = null

    val busy get() = state is State.Saving || state is State.Reading || state is State.Restoring

    private const val PACKED = "backup.zip"
    private const val PHOTOS = "backup-photos"

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "ngosen-backup") }

    /** Counts the pages left while a file was being read: what it held is no longer wanted. */
    private var left = 0

    /** Runs [task] away from the main thread, then shows what it gives. */
    private fun work(failed: State, task: () -> State) {
        val from = left
        worker.execute {
            val got = runCatching(task).getOrDefault(failed)
            main.post { if (from == left) state = got }
        }
    }

    /** Saves to [uri], a file made for it, the settings, shortcuts, themes and touch habits, and with [words] the words learned. */
    fun save(context: Context, uri: Uri, words: Boolean) {
        if (busy) return
        val app = context.applicationContext
        state = State.Saving
        keepAccess(app, uri)
        if (words) exportWords(app) { write(app, uri, it, words = true) } else write(app, uri, null, words = false)
    }

    /** Saves only the learned words, in the file the Linux settings read. */
    fun saveWords(context: Context, uri: Uri) {
        if (busy) return
        val app = context.applicationContext
        state = State.Saving
        keepAccess(app, uri)
        exportWords(app) { text ->
            if (text == null) {
                // Nothing was written to it: an empty file would look like a backup.
                work(State.NoWords) {
                    deleteEmpty(app, uri)
                    dropAccess(app, uri)
                    State.NoWords
                }
            } else {
                work(State.NotSaved) {
                    val saved = put(app, uri) { it.write(text.toByteArray()) }
                    dropAccess(app, uri)
                    if (saved) State.WordsSaved else State.NotSaved
                }
            }
        }
    }

    /** Without this the right to write ends with the page, which may be left before the file is written. */
    private fun keepAccess(app: Context, uri: Uri) {
        runCatching { app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
    }

    private fun dropAccess(app: Context, uri: Uri) {
        runCatching { app.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
    }

    private class Exported(val text: String?)

    private fun exportWords(app: Context, done: (String?) -> Unit) =
        Learned.words(app).withStore(task = { s -> Exported(s.export()) }) { done(it?.text) }

    private fun write(app: Context, uri: Uri, learned: String?, words: Boolean) = work(State.NotSaved) {
        val prefs = Prefs(app)
        val themes = prefs.themes.filter { Photos.isCopy(Photos.copy(app, it.photo)) }
        val shortcuts = Shortcuts.loadOrNull(app.filesDir)
        val contents = BackupContents(
            ErrorLog.versionName(app), Build.MODEL, LocalDate.now().toString(),
            settings = prefs.forBackup(),
            shorthand = CoreShorthand.list(app.filesDir).associate { it.key to it.expands },
            shortcuts = shortcuts,
            learned = learned,
            picks = if (words) EmojiStore.picks(app).orEmpty() else null,
            themes = BackupThemes(
                themes.mapIndexed { i, theme -> theme.copy(photo = i + 1) },
                worn = themes.indexOf(prefs.theme) + 1,
            ),
            // None learned yet: without the part an older app can read the file too.
            touch = HabitBook.forBackup(TouchStore(app)).ifEmpty { null },
        )
        val missed = setOfNotNull(
            Part.SHORTCUTS.takeIf { shortcuts == null },
            Part.THEMES.takeIf { themes.size < prefs.themes.size },
            Part.WORDS.takeIf { words && learned == null },
        )
        // Something may fail before the file is written to.
        val packed = File(app.cacheDir, PACKED)
        val ready = runCatching {
            pack(contents, packed) { n -> Photos.copy(app, themes[n - 1].photo).readBytes() }
            // Open before the user's file is touched: that may be an older backup to write over.
            packed.inputStream()
        }.getOrNull()
        if (ready == null) deleteEmpty(app, uri)
        val saved = ready != null && ready.use { put(app, uri) { out -> it.copyTo(out) } }
        packed.delete()
        dropAccess(app, uri)
        if (!saved) return@work State.NotSaved
        prefs.backupSaved = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES).toString()
        State.Saved(missed)
    }

    /** Packs to a file of the app's own first: ten photos are too much to hold in memory. */
    private fun pack(contents: BackupContents, to: File, photo: (Int) -> ByteArray) {
        to.outputStream().buffered().use { BackupFile.write(contents, Prefs.KEYS, it, photo) }
        // Better to fail now than on the day it is needed.
        check(to.inputStream().buffered().use { BackupFile.read(it, Prefs.KEYS) } is BackupFile.Read.Contents)
    }

    /** Lets [write] fill [uri]; half a file is taken away again where that can be done. */
    private fun put(app: Context, uri: Uri, write: (OutputStream) -> Unit): Boolean {
        val out = runCatching { app.contentResolver.openOutputStream(uri, "wt") }.getOrNull()
        if (out == null) {
            deleteEmpty(app, uri)
            return false
        }
        // Closed inside: a file on its way to a cloud may only fail then.
        return runCatching { out.use(write) }.isSuccess.also { if (!it) delete(app, uri) }
    }

    /** Takes [uri] away when nothing is in it: the user may have picked an older backup to write over. */
    private fun deleteEmpty(app: Context, uri: Uri) {
        val size = runCatching {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
            }
        }.getOrNull()
        if (size == 0L) delete(app, uri)
    }

    private fun delete(app: Context, uri: Uri) {
        runCatching { DocumentsContract.deleteDocument(app.contentResolver, uri) }
    }

    /** Reads and checks [uri], a backup or a file of learned words alone; changes nothing yet. */
    fun open(context: Context, uri: Uri) {
        if (busy) return
        val app = context.applicationContext
        state = State.Reading
        work(State.Refused(Why.UNREADABLE)) {
            val folder = photos(app)
            folder.deleteRecursively()
            check(folder.mkdirs())
            runCatching { app.contentResolver.openInputStream(uri)!!.buffered().use { inspect(it, folder) } }
                .also { if (it.getOrNull() !is State.Asking) folder.deleteRecursively() }.getOrThrow()
        }
    }

    /** Where the photos of the file asked about wait. */
    private fun photos(app: Context) = File(app.cacheDir, PHOTOS)

    private fun forgetPhotos(app: Context) = worker.execute { photos(app).deleteRecursively() }

    private fun inspect(input: InputStream, folder: File): State {
        input.mark(2)
        val zip = input.read() == 'P'.code && input.read() == 'K'.code
        input.reset()
        val contents = if (zip) {
            when (val read = BackupFile.read(input, Prefs.KEYS) { n, photo -> File(folder, "$n").writeBytes(photo) }) {
                is BackupFile.Read.Contents -> read.contents
                is BackupFile.Read.Refused -> return State.Refused(
                    when (read.why) {
                        BackupFile.Why.NOT_BACKUP -> Why.NOT_BACKUP
                        BackupFile.Why.NEWER -> Why.NEWER
                        BackupFile.Why.DAMAGED, BackupFile.Why.TOO_LARGE -> Why.DAMAGED
                    },
                )
            }
        } else {
            BackupContents("", "", "", learned = text(input) ?: return State.Refused(Why.NOT_BACKUP))
        }
        if (contents.themes?.all.orEmpty().any { !Photos.isCopy(File(folder, "${it.photo}")) }) return State.Refused(Why.DAMAGED)
        val words = contents.learned?.let(Backup::inspect)
        if (words is Backup.Inspected.Refused && words.why != Backup.Why.EMPTY) {
            return State.Refused(
                when {
                    words.why == Backup.Why.NEWER -> Why.NEWER
                    zip || words.why == Backup.Why.DAMAGED -> Why.DAMAGED
                    else -> Why.NOT_BACKUP
                },
            )
        }
        val held = words as? Backup.Inspected.Words
        val found = Found(contents, held?.phrases ?: 0, held?.myWords ?: 0)
        return if (found.parts.isEmpty()) State.Refused(Why.EMPTY) else State.Asking(found)
    }

    /** The file as text, or null when it is larger than any learned words would be. */
    private fun text(input: InputStream): String? {
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(chunk)
            if (n < 0) break
            out.write(chunk, 0, n)
            if (out.size() > Backup.MAX_BYTES) return null
        }
        return out.toString(Charsets.UTF_8.name())
    }

    /** The user took nothing from the file asked about. */
    fun cancel(context: Context) {
        if (state !is State.Asking) return
        forgetPhotos(context.applicationContext)
        state = State.Idle
    }

    /** The page is gone for good: the next one starts without the last result. */
    fun leave(context: Context) {
        if (state is State.Saving || state is State.Restoring) return
        if (state is State.Reading) left++
        forgetPhotos(context.applicationContext)
        state = State.Idle
    }

    /**
     * Takes the parts picked of [found] in. The settings go last: they replace, the rest adds to what the
     * phone has, so a phone that dies on the way can take the same file again.
     */
    fun restore(context: Context, found: Found) {
        if (busy) return
        val app = context.applicationContext
        val parts = found.picked.toSet()
        state = State.Restoring
        val themes = found.contents.themes
        if (themes == null || Part.THEMES !in parts) return restore(app, found, parts, Themes(ok = true))
        val prefs = Prefs(app)
        val first = prefs.nextPhotos(themes.all.size)
        val last = first + themes.all.size - 1
        Photos.takeIn(app, themes, photos(app), prefs.themes, first) { merged ->
            val new = merged?.taken.orEmpty().map { it.copy(photo = first + it.photo - 1) }
            val ok = merged != null && prefs.addThemes(new, last)
            if (!ok) {
                // Something else was chosen meanwhile: the copies belong to no theme.
                Photos.clean(app, prefs.themes.map { it.photo }.toSet(), last)
                return@takeIn restore(app, found, parts, Themes(ok = false))
            }
            settingsTaken++
            val worn = merged.held[themes.worn] ?: new.find { it.photo == first + themes.worn - 1 }?.photo
            restore(app, found, parts, Themes(ok = true, worn, merged.left, none = new.isEmpty() && merged.held.isEmpty()))
        }
    }

    /** How the themes went in: the photo of the one worn there, when it is here now, and how many found no room. */
    private class Themes(val ok: Boolean, val worn: Int? = null, val left: Int = 0, val none: Boolean = false)

    private fun restore(app: Context, found: Found, parts: Set<Part>, themes: Themes) {
        val text = found.contents.learned.takeIf { found.phrases > 0 || found.myWords > 0 }
        if (Part.WORDS !in parts) {
            work(notRestored(parts)) { finish(app, found, parts, themes, wordsIn = true) }
        } else {
            found.contents.picks?.let { EmojiStore.addPicks(app, it) }
            if (text == null) return work(notRestored(parts)) { finish(app, found, parts, themes, wordsIn = true) }
            Learned.words(app).withStore(task = { s -> s.takeIn(text) }) {
                work(notRestored(parts)) { finish(app, found, parts, themes, wordsIn = it == Backup.TakeIn.Done) }
            }
        }
    }

    /** Sets each abbreviation the core ships as [wanted] says; false when some could not be saved. */
    fun takeShorthand(app: Context, wanted: Map<String, Boolean>): Boolean {
        val changed = CoreShorthand.list(app.filesDir).filter { it.expands != (wanted[it.key] ?: it.expands) }
        return changed.map {
            CoreShorthand.setExpands(app.filesDir, it.key, !it.expands).also { saved ->
                // It holds in memory all the same; back, so that trying again sees it is still to do.
                if (!saved) CoreShorthand.setExpands(app.filesDir, it.key, it.expands)
            }
        }.all { it }
    }

    private fun notRestored(parts: Set<Part>) = State.Restored(emptySet(), parts, kept = 0, left = 0)

    private fun finish(app: Context, found: Found, parts: Set<Part>, themes: Themes, wordsIn: Boolean): State {
        photos(app).deleteRecursively()
        val missed = mutableSetOf<Part>()
        if (!themes.ok) missed += Part.THEMES
        if (!wordsIn) missed += Part.WORDS
        var kept = 0
        if (Part.SHORTCUTS in parts) {
            var fits = true
            val saved = Shortcuts.change(app.filesDir) { mine ->
                val merged = Shortcut.merged(mine, found.contents.shortcuts.orEmpty())
                // More than a file holds would leave the phone without a backup from then on.
                fits = merged.added == 0 || BackupFile.holds(merged.list)
                kept = if (fits) merged.kept else 0
                if (fits) merged.list else mine
            }
            if (!saved || !fits) missed += Part.SHORTCUTS
        }
        val ownTouch = Part.TOUCH in parts && !TouchStore(app).restore(found.contents.touch.orEmpty())
        if (Part.SETTINGS in parts) {
            // Plain keys there are plain keys here, whatever this phone wears.
            val wear = if (found.contents.themes?.worn == 0) 0 else themes.worn
            val switched = takeShorthand(app, found.contents.shorthand.orEmpty())
            val set = Prefs(app).restore(found.contents.settings.orEmpty(), found.sameModel, wear)
            if (set) settingsTaken++
            if (!switched || !set) missed += Part.SETTINGS
        }
        val nothingNew = setOfNotNull(Part.THEMES.takeIf { themes.none }, Part.TOUCH.takeIf { ownTouch })
        return State.Restored(parts - missed - nothingNew, missed, kept, themes.left, ownTouch)
    }
}
