package io.github.ngosen.android

import android.content.res.AssetManager
import io.github.ngosen.keyboard.KeyLabels
import io.github.ngosen.keyboard.Learning
import io.github.ngosen.keyboard.ShorterWay
import io.github.ngosen.keyboard.WordEngine
import io.github.ngosen.keyboard.WordStore
import java.io.File
import java.io.InputStream

/**
 * The Rust typing core (`core-jni`). Calls must come from the keyboard's main thread, except
 * the list and store calls, which a background thread may make.
 */
internal object Core {
    init {
        System.loadLibrary("ngosen_android")
        ErrorLog.panicPath?.let { setCrashFile(it) }
    }

    @JvmStatic external fun setCrashFile(path: String)

    const val TELEX = 0
    const val VNI = 1
    const val BIAN = 2

    @JvmStatic external fun lists(english: ByteArray, keep: ByteArray): Long
    @JvmStatic external fun freeLists(handle: Long)
    @JvmStatic external fun newBuffer(len: Int): Long
    @JvmStatic external fun bufferAppend(buffer: Long, chunk: ByteArray, n: Int): Boolean
    @JvmStatic external fun freeBuffer(buffer: Long)
    @JvmStatic external fun openStore(buffer: Long, extras: ByteArray, path: String): Long
    @JvmStatic external fun storeProblem(handle: Long): String?
    @JvmStatic external fun storeSetLearning(handle: Long, mode: Int)
    @JvmStatic external fun storeSetKeptAfter(handle: Long, times: Int)
    @JvmStatic external fun storeSaveAndWait(handle: Long): Boolean
    @JvmStatic external fun storeForget(handle: Long): Boolean
    @JvmStatic external fun freeStore(handle: Long)
    @JvmStatic external fun storeNewWords(handle: Long): String
    @JvmStatic external fun storeForgetWord(handle: Long, word: String): Int
    @JvmStatic external fun storeCorrections(handle: Long): String
    @JvmStatic external fun storeDropCorrection(handle: Long, typed: String): Boolean
    @JvmStatic external fun storeMyWords(handle: Long): String
    @JvmStatic external fun storeAddMyWord(handle: Long, phrase: String): Int
    @JvmStatic external fun storeRemoveMyWord(handle: Long, phrase: String): Boolean
    @JvmStatic external fun storeExport(handle: Long): String?
    @JvmStatic external fun exportFiles(path: String): String?
    @JvmStatic external fun inspectBackup(text: String): IntArray
    @JvmStatic external fun storeTakeIn(handle: Long, text: String): Int
    @JvmStatic external fun forgetFiles(path: String): Boolean
    @JvmStatic external fun create(method: Int): Long
    @JvmStatic external fun setLists(handle: Long, lists: Long)
    @JvmStatic external fun destroy(handle: Long)
    @JvmStatic external fun setMethod(handle: Long, method: Int)
    @JvmStatic external fun setPrefersEnglish(handle: Long, on: Boolean)
    @JvmStatic external fun setBian(handle: Long, level: Int, writesY: Boolean)
    @JvmStatic external fun openLast(handle: Long): String?
    @JvmStatic external fun spaceChangesWord(handle: Long): Boolean
    @JvmStatic external fun typeTelexWord(handle: Long)
    /** The old and new text joined by U+001F, or null. */
    @JvmStatic external fun tapAsTyped(handle: Long): String?
    @JvmStatic external fun asTyped(handle: Long): Boolean
    @JvmStatic external fun keyLabels(handle: Long): String?
    /** The word and its keys joined by U+001F, or null. */
    @JvmStatic external fun shorterWay(handle: Long): String?
    @JvmStatic external fun resume(handle: Long): Boolean
    @JvmStatic external fun newField(handle: Long)
    @JvmStatic external fun key(handle: Long, codePoint: Int): Boolean
    @JvmStatic external fun backspace(handle: Long): Boolean
    @JvmStatic external fun enter(handle: Long): Boolean
    @JvmStatic external fun preedit(handle: Long): String
    @JvmStatic external fun peek(handle: Long, codePoint: Int): String?
    @JvmStatic external fun peekIn(handle: Long, word: String, codePoint: Int): String?
    @JvmStatic external fun takeCommit(handle: Long): String
    @JvmStatic external fun takeDroppedWord(handle: Long): String
    @JvmStatic external fun commitWord(handle: Long)
    @JvmStatic external fun reset(handle: Long)
    @JvmStatic external fun rebuild(handle: Long, before: String): String
    @JvmStatic external fun reopen(handle: Long, word: String)
    /** One score per character of [keys]; throws OutOfMemoryError when the answer cannot be had. */
    @JvmStatic external fun rankKeys(handle: Long, keys: String, learned: Boolean): DoubleArray?
    @JvmStatic external fun setStore(handle: Long, store: Long)
    @JvmStatic external fun openShorthand(path: String): Long
    @JvmStatic external fun setShorthand(handle: Long, shorthand: Long)
    /** Lines of key, text and 1 when kept as typed, else 0, joined by tabs. */
    @JvmStatic external fun shorthandList(shorthand: Long): String
    @JvmStatic external fun setShorthandExpands(shorthand: Long, key: String, expand: Boolean): Boolean
    @JvmStatic external fun setMacros(handle: Long, pairs: String)
    @JvmStatic external fun setSuggesting(handle: Long, on: Boolean)
    @JvmStatic external fun setCountingPlainWords(handle: Long, on: Boolean)
    @JvmStatic external fun messageSent(handle: Long)
    @JvmStatic external fun suggestions(handle: Long): String
    @JvmStatic external fun pick(handle: Long, i: Int): Boolean
    @JvmStatic external fun pickAs(handle: Long, i: Int, text: String): Boolean
    @JvmStatic external fun closePick(handle: Long, codePoint: Int): Boolean
    @JvmStatic external fun takeBackPick(handle: Long): String?
    @JvmStatic external fun keyTapped(handle: Long, codePoint: Int, near: String, odds: DoubleArray): Boolean
    @JvmStatic external fun setChanging(handle: Long, on: Boolean)
    @JvmStatic external fun setGuessing(handle: Long, addsMarks: Boolean, fixing: Int)
    @JvmStatic external fun setWideFixing(handle: Long, on: Boolean)
    @JvmStatic external fun setFixingMisspellings(handle: Long, on: Boolean)
    @JvmStatic external fun noteTextBefore(handle: Long, text: String)
    @JvmStatic external fun setSlipFixing(handle: Long, margin: Double)
    @JvmStatic external fun setSlipOffering(handle: Long, margin: Double)
    /** The old and new text joined by U+001F, or null. */
    @JvmStatic external fun slipOffer(handle: Long): String?
    /** The old and new text joined by U+001F, or null. */
    @JvmStatic external fun takeSlipOffer(handle: Long): String?

    @JvmStatic external fun letGo(handle: Long)

    @JvmStatic external fun otherReading(handle: Long): String?

    @JvmStatic external fun swapReading(handle: Long): String?
    @JvmStatic external fun setSlipChoosing(handle: Long, on: Boolean)
    /** Pairs of old and new text, each joined by U+001F and joined by U+001E; null for none. */
    @JvmStatic external fun slipChoices(handle: Long): String?
    /** The old and new text joined by U+001F, or null. */
    @JvmStatic external fun takeSlipChoice(handle: Long, i: Int): String?
    /** The old and new text joined by U+001F, or null. */
    @JvmStatic external fun takeChange(handle: Long): String?
    @JvmStatic external fun editDropped(handle: Long)
    @JvmStatic external fun setMovingSlippedKeys(handle: Long, on: Boolean)
    @JvmStatic external fun setMovingKeysAtOnce(handle: Long, on: Boolean)
    /** The old and new text joined by U+001F, or null. */
    @JvmStatic external fun undoSpaceSlip(handle: Long): String?
    @JvmStatic external fun undoFix(handle: Long): String?
    @JvmStatic external fun swipeOpen(syllables: ByteArray, extra: ByteArray): Long
    @JvmStatic external fun swipeFree(swiper: Long)
    @JvmStatic external fun swipeWords(swiper: Long, handle: Long, keys: FloatArray, path: FloatArray, learned: Boolean): String
    @JvmStatic external fun putSwiped(handle: Long, word: String, chosen: Boolean): Boolean
    @JvmStatic external fun takeBackSwipe(handle: Long): String?
}

/**
 * The chat abbreviations the core ships (`đc` for `được`), opened once for the process and shared
 * by every field; the ones the user keeps as typed are kept in the app's files. Never freed.
 */
internal object CoreShorthand {
    @Volatile private var handle = 0L

    fun handle(filesDir: File): Long = handle.takeIf { it != 0L } ?: synchronized(this) {
        if (handle == 0L) handle = Core.openShorthand(File(filesDir, "chat-shorthand").path)
        handle
    }

    /** An abbreviation the core ships, and whether it expands or the user keeps it as typed. */
    data class Entry(val key: String, val text: String, val expands: Boolean)

    fun list(filesDir: File): List<Entry> =
        Core.shorthandList(handle(filesDir)).lineSequence().mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size == 3) Entry(parts[0], parts[1], parts[2] == "0") else null
        }.toList()

    /** False when the file could not take it; the change still holds until the process ends. */
    fun setExpands(filesDir: File, key: String, expand: Boolean): Boolean =
        Core.setShorthandExpands(handle(filesDir), key, expand)
}

/**
 * The English and keep-as-typed word lists, shipped as assets from the core's `data/`. Together
 * they let Space drop a stray key after a word without cutting English words. Building them
 * takes a noticeable moment, so the keyboard does it off its main thread.
 */
internal class CoreLists(english: ByteArray, keep: ByteArray) : AutoCloseable {
    constructor(assets: AssetManager) :
        this(read(assets, "words/english-common.txt"), read(assets, "words/keep-words.txt"))

    var handle = Core.lists(english, keep)
        private set

    override fun close() {
        if (handle != 0L) Core.freeLists(handle)
        handle = 0L
    }

    private companion object {
        fun read(assets: AssetManager, name: String) = assets.open(name).use { it.readBytes() }
    }
}

/**
 * Đoán dấu's word table (`diacritics.timsen`, shipped from the core's `data/` by the build) with
 * the names list, and the words it learns, kept in [dir]. Opening reads 12 MB, so the keyboard
 * does it off its main thread. Null when the table does not open: the keyboard then types as
 * before, without Đoán dấu or suggestions.
 */
internal class CoreStore private constructor(handle: Long) : WordStore, AutoCloseable {
    var handle = handle
        private set

    /** Why the learned words did not load; they are then kept and never saved over. */
    val problem: String? get() = if (handle != 0L) Core.storeProblem(handle) else null

    // The reason itself may name the file; only whether there is one leaves the store.
    override val broken: Boolean get() = problem != null

    override fun setLearning(mode: Learning) = Core.storeSetLearning(handle, mode.core)

    override fun setKeptAfter(times: Int) = Core.storeSetKeptAfter(handle, times)

    override fun saveAndWait() = Core.storeSaveAndWait(handle)

    override fun forget() = Core.storeForget(handle)

    // What the settings page shows and changes; each blocks on the disk, on the store's worker.

    /** A learned word the table lacks, such as a name, and how many times it was learned. */
    data class NewWord(val word: String, val count: Long)

    /** The most learned first, without the user's own words. */
    fun newWords(): List<NewWord> = rows(Core.storeNewWords(handle)).map { (w, c) -> NewWord(w, c.toLong()) }

    /** Null when the file could not be written; else whether the word was learned. */
    fun forgetWord(word: String): Boolean? = when (Core.storeForgetWord(handle, word)) {
        1 -> true
        0 -> false
        else -> null
    }

    /** Each word typed over often enough to be corrected, with what it becomes. */
    fun corrections(): List<Pair<String, String>> = rows(Core.storeCorrections(handle))

    fun dropCorrection(typed: String): Boolean = Core.storeDropCorrection(handle, typed)

    /** The user's own words, in the order added. */
    fun myWords(): List<String> = Core.storeMyWords(handle).lines().filter { it.isNotEmpty() }

    fun addMyWord(phrase: String): Added = when (Core.storeAddMyWord(handle, phrase)) {
        0 -> Added.ADDED
        1 -> Added.THERE
        2 -> Added.BLANK
        3 -> Added.TOO_LONG
        else -> Added.FAILED
    }

    /** Removes a phrase of the user's and forgets its words, not left to fade. */
    fun removeMyWord(phrase: String): Boolean = Core.storeRemoveMyWord(handle, phrase)

    /** A backup file's text; null when it could not be made, as when the words did not load. */
    fun export(): String? = Core.storeExport(handle)

    /** Takes a backup file in; see [Backup.TakeIn]. */
    fun takeIn(text: String): Backup.TakeIn = Backup.takeIn(Core.storeTakeIn(handle, text))

    enum class Added { ADDED, THERE, BLANK, TOO_LONG, FAILED }

    private fun rows(text: String): List<Pair<String, String>> = text.lineSequence().mapNotNull { line ->
        val tab = line.indexOf('\t')
        if (tab > 0) line.substring(0, tab) to line.substring(tab + 1) else null
    }.toList()

    override fun close() {
        if (handle != 0L) Core.freeStore(handle)
        handle = 0L
    }

    companion object {
        fun open(assets: AssetManager, dir: File): CoreStore? {
            dir.mkdirs()
            val names = assets.open("words/diacritics.names").use { it.readBytes() }
            return open(names, dir) { assets.open("words/diacritics.timsen") }
        }

        /** As the keyboard opens it, from [names] and the table [table] streams; also off Android. */
        fun open(names: ByteArray, dir: File, table: () -> InputStream): CoreStore? {
            dir.mkdirs()
            // Everything that may throw comes before the table, so nothing can strand its buffer.
            val path = File(dir, "learned").path
            val table = readTable(table) ?: return null
            val handle = Core.openStore(table, names, path)
            if (handle == 0L) return null
            return try {
                CoreStore(handle)
            } catch (e: Throwable) {
                Core.freeStore(handle)
                throw e
            }
        }

        /**
         * Streams the table into native memory in small chunks: reading it whole into a Java
         * array first would hold it twice while opening. Null when memory runs short.
         */
        private fun readTable(table: () -> InputStream): Long? {
            var buffer = 0L
            try {
                table().use { input ->
                    // For a compressed asset available() is its whole uncompressed length; a hint.
                    buffer = Core.newBuffer(input.available())
                    if (buffer == 0L) return null
                    val chunk = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(chunk)
                        if (n < 0) break
                        if (!Core.bufferAppend(buffer, chunk, n)) return null
                    }
                }
                // Handed over only once the stream is closed: a failing close frees it below.
                return buffer.also { buffer = 0L }
            } finally {
                if (buffer != 0L) Core.freeBuffer(buffer)
            }
        }
    }
}

/** One engine instance; [close] frees it. It starts without word lists until [setLists]. */
internal class CoreWord(method: Int) : WordEngine, AutoCloseable {
    private var handle = Core.create(method)

    override var bian = method == Core.BIAN
        private set

    fun setMethod(method: Int) {
        bian = method == Core.BIAN
        Core.setMethod(handle, method)
    }

    /** BiAn's shorter ways, [level] 1 to 3, and lý written with y; a change starts the engine anew. */
    fun setBian(level: Int, writesY: Boolean) =
        Core.setBian(handle, level, writesY)

    override fun openLast() = Core.openLast(handle)
    override fun spaceChangesWord() = Core.spaceChangesWord(handle)
    override fun typeTelexWord() = Core.typeTelexWord(handle)
    override fun tapAsTyped(): Pair<String, String>? = pair(Core.tapAsTyped(handle))
    override fun asTyped() = Core.asTyped(handle)
    override fun resume() = Core.resume(handle)
    override fun keyLabels() = Core.keyLabels(handle)?.let(KeyLabels::parse)
    override fun shorterWay() = pair(Core.shorterWay(handle))?.let { (word, keys) -> ShorterWay(word, keys) }

    /** Keys such as `is` give the English word before í; a change starts the engine anew. */
    fun setPrefersEnglish(on: Boolean) = Core.setPrefersEnglish(handle, on)

    /** The engine keeps its own copy, so [lists] may be closed afterwards. */
    fun setLists(lists: CoreLists) = Core.setLists(handle, lists.handle)

    /** Đoán dấu's store, kept for later fields too; the engine holds its own reference. */
    fun setStore(store: CoreStore) = Core.setStore(handle, store.handle)

    /** Expands the chat abbreviations of [shorthand] at Space and punctuation; 0 for none. */
    fun setShorthand(shorthand: Long) = Core.setShorthand(handle, shorthand)

    /** The user's own shortcuts, one `key<TAB>text` a line; "" for none. */
    fun setMacros(pairs: String) = Core.setMacros(handle, pairs)

    /** The suggestion box for this field and the fields after it, until changed. */
    fun setSuggesting(on: Boolean) = Core.setSuggesting(handle, on)

    /** Whether words typed plain, as `phuongnam`, count toward joining the swipe words here. */
    fun setCountingPlainWords(on: Boolean) = Core.setCountingPlainWords(handle, on)

    override fun suggestions(): List<String> =
        Core.suggestions(handle).let { if (it.isEmpty()) emptyList() else it.split('\n') }

    override fun pick(i: Int) = Core.pick(handle, i)
    override fun pickAs(i: Int, text: String) = Core.pickAs(handle, i, text)
    override fun closePick(codePoint: Int) = Core.closePick(handle, codePoint)
    override fun takeBackPick() = Core.takeBackPick(handle)

    override fun newField() = Core.newField(handle)
    override fun key(codePoint: Int) = Core.key(handle, codePoint)
    override fun keyTapped(codePoint: Int, near: String, odds: DoubleArray) =
        Core.keyTapped(handle, codePoint, near, odds)
    override fun setChanging(on: Boolean) = Core.setChanging(handle, on)
    override fun setGuessing(addsMarks: Boolean, fixing: Int) = Core.setGuessing(handle, addsMarks, fixing)
    override fun setWideFixing(on: Boolean) = Core.setWideFixing(handle, on)
    override fun setFixingMisspellings(on: Boolean) = Core.setFixingMisspellings(handle, on)
    override fun noteTextBefore(text: String) = Core.noteTextBefore(handle, text)
    override fun setSlipFixing(margin: Double?) = Core.setSlipFixing(handle, margin ?: Double.NaN)
    override fun setSlipOffering(margin: Double?) = Core.setSlipOffering(handle, margin ?: Double.NaN)
    override fun slipOffer(): Pair<String, String>? = pair(Core.slipOffer(handle))
    override fun takeSlipOffer(): Pair<String, String>? = pair(Core.takeSlipOffer(handle))
    override fun letGo() = Core.letGo(handle)
    override fun otherReading(): String? = Core.otherReading(handle)
    override fun swapReading(): Pair<String, String>? = pair(Core.swapReading(handle))
    override fun setSlipChoosing(on: Boolean) = Core.setSlipChoosing(handle, on)
    override fun slipChoices(): List<Pair<String, String>> =
        Core.slipChoices(handle)?.split('\u001e')?.mapNotNull(::pair).orEmpty()
    override fun takeSlipChoice(i: Int): Pair<String, String>? = pair(Core.takeSlipChoice(handle, i))
    override fun takeChange(): Pair<String, String>? = pair(Core.takeChange(handle))
    override fun editDropped() = Core.editDropped(handle)
    override fun setMovingSlippedKeys(on: Boolean) = Core.setMovingSlippedKeys(handle, on)
    override fun setMovingKeysAtOnce(on: Boolean) = Core.setMovingKeysAtOnce(handle, on)
    override fun undoSpaceSlip(): Pair<String, String>? = pair(Core.undoSpaceSlip(handle))

    /** Two texts the core joined by U+001F. */
    private fun pair(joined: String?): Pair<String, String>? =
        joined?.split('\u001f', limit = 2)?.takeIf { it.size == 2 }?.let { it[0] to it[1] }
    override fun undoFix() = Core.undoFix(handle)
    override fun backspace() = Core.backspace(handle)
    override fun enter() = Core.enter(handle)
    override fun preedit() = Core.preedit(handle)
    override fun peek(codePoint: Int) = Core.peek(handle, codePoint)
    override fun peekIn(word: String, codePoint: Int) = Core.peekIn(handle, word, codePoint)
    override fun takeCommit() = Core.takeCommit(handle)
    override fun takeDroppedWord() = Core.takeDroppedWord(handle)
    override fun commitWord() = Core.commitWord(handle)
    override fun reset() = Core.reset(handle)
    override fun messageSent() = Core.messageSent(handle)
    override fun rebuild(before: String) = Core.rebuild(handle, before)
    override fun reopen(word: String) = Core.reopen(handle, word)
    // Ranking only helps choose a key: when its answer cannot be allocated, the touch goes by
    // distance instead of taking the keyboard down.
    override fun rankKeys(keys: String, learned: Boolean): DoubleArray? = try {
        Core.rankKeys(handle, keys, learned)
    } catch (_: OutOfMemoryError) {
        null
    }

    /** The syllables a swipe may mean, one a line; read when the first swipe needs them. */
    var syllables: (() -> ByteArray?)? = null

    /** Other words a swipe may mean when the table knows them well, one a line. */
    var extraWords: (() -> ByteArray?)? = null
    private var swiper = 0L

    override fun swipeWords(keys: FloatArray, path: FloatArray, learned: Boolean): List<String> {
        if (swiper == 0L) {
            val text = syllables?.invoke() ?: return emptyList()
            swiper = Core.swipeOpen(text, extraWords?.invoke() ?: ByteArray(0))
        }
        val words = Core.swipeWords(swiper, handle, keys, path, learned)
        return if (words.isEmpty()) emptyList() else words.split('\n')
    }

    override fun putSwiped(word: String, chosen: Boolean) = Core.putSwiped(handle, word, chosen)
    override fun takeBackSwipe() = Core.takeBackSwipe(handle)

    override fun close() {
        if (handle != 0L) Core.destroy(handle)
        handle = 0L
        if (swiper != 0L) Core.swipeFree(swiper)
        swiper = 0L
    }
}

/** A backup file of learned words, in the format the Linux settings share. */
internal object Backup {
    /** What a file holds, read before asking whether to take it in. */
    sealed interface Inspected {
        data class Words(val phrases: Int, val myWords: Int) : Inspected
        data class Refused(val why: Why) : Inspected
    }

    enum class Why { UNREADABLE, NOT_LEARNED, EMPTY, DAMAGED, NEWER }

    sealed interface TakeIn {
        data object Done : TakeIn

        /** Nothing changed. */
        data class Refused(val why: Why) : TakeIn

        /** The store could not take the words in; nothing changed. */
        data object Failed : TakeIn

        /** The learned words went in, the user's own words not. */
        data object MyWordsFailed : TakeIn
    }

    /** The largest file read, as the core reads it: larger ones are refused before reading. */
    const val MAX_BYTES = 32 shl 20

    fun inspect(text: String): Inspected {
        val got = Core.inspectBackup(text)
        return if (got[0] == 0) Inspected.Words(got[1], got[2]) else Inspected.Refused(why(got[0]))
    }

    fun takeIn(code: Int): TakeIn = when (code) {
        0 -> TakeIn.Done
        5 -> TakeIn.Failed
        6 -> TakeIn.MyWordsFailed
        else -> TakeIn.Refused(why(code))
    }

    private fun why(code: Int) = when (code) {
        2 -> Why.NOT_LEARNED
        3 -> Why.EMPTY
        4 -> Why.DAMAGED
        7 -> Why.NEWER
        else -> Why.UNREADABLE
    }
}
