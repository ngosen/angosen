package io.github.ngosen.keyboard

import io.github.ngosen.keyboard.SettingKey.Goes
import io.github.ngosen.keyboard.SettingKey.Kind
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * What a backup carries. A part that is null was not saved, which is not the same as empty: the
 * phone keeps its own.
 */
data class BackupContents(
    /** The app version, phone model and day it was made. */
    val app: String,
    val model: String,
    val date: String,
    /** Each setting's value: Boolean, Int, Float or String; null for one left to the app's design. */
    val settings: Map<String, Any?>? = null,
    /** Whether each abbreviation the core ships expands. */
    val shorthand: Map<String, Boolean>? = null,
    val shortcuts: List<Shortcut>? = null,
    /** The learned words, in the file the Linux settings share; the core checks what it holds. */
    val learned: String? = null,
    /** The emoji picked for words, as [EmojiPicks] stores them. */
    val picks: String? = null,
    val themes: BackupThemes? = null,
    /**
     * Where the fingers land, from [HabitBook.forBackup]. Only in a file the user saves: the copy
     * Android keeps says it holds settings and shortcuts, and this could tell who is typing.
     */
    val touch: Map<String, String>? = null,
    /** Only in a copy Android keeps: a file the user picked must not turn sending to Google on. */
    val auto: AutoChoice? = null,
)

/** Whether Android may back the keyboard up by itself, and the learned words with it; null when never answered. */
data class AutoChoice(val on: Boolean?, val words: Boolean?)

/**
 * The looks the user made. In the file their photos are numbered from 1 in the order of [all],
 * whatever the phone calls them; [worn] is the number of the one worn, 0 for none.
 */
data class BackupThemes(val all: List<OwnTheme>, val worn: Int)

/**
 * The backup file: a zip whose first entry, `info`, names the format's version and the parts that
 * follow. A new kind of part raises [VERSION], so an older app asks for an update rather than
 * calling the file damaged.
 */
object BackupFile {
    // 2: themes and their photos, and the choices about the automatic copy. 3: touch habits.
    const val VERSION = 3

    enum class Why { NOT_BACKUP, NEWER, DAMAGED, TOO_LARGE }

    sealed interface Read {
        data class Contents(val contents: BackupContents) : Read
        data class Refused(val why: Why) : Read
    }

    /** The most shortcuts, or lines of any part, one file holds. */
    const val MOST_ROWS = 20_000

    private const val MOST_FIELDS = 32

    private const val INFO = "info"
    private const val SETTINGS = "settings"
    private const val SHORTHAND = "shorthand"
    private const val SHORTCUTS = "shortcuts"
    private const val LEARNED = "learned.json"
    private const val PICKS = "picks"
    private const val THEMES = "themes"
    private const val PHOTO = "photo-"
    private const val AUTO = "auto"
    private const val TOUCH = "touch"

    private const val MB = 1 shl 20

    /** The most bytes each part may unpack to. The learned words': what the core reads. */
    private val limits = mapOf(
        INFO to MB / 16, SETTINGS to MB / 4, SHORTHAND to MB, SHORTCUTS to 8 * MB, LEARNED to 32 * MB, PICKS to MB,
        THEMES to MB / 16, AUTO to MB / 16, TOUCH to MB / 16,
    )

    /** The longest text of one set of touch habits; a letter takes about 30 characters. */
    private const val MOST_HABITS = 3_000

    /** The most bytes of one photo; the app's own copies are far smaller. */
    private const val MOST_PHOTO = 8 * MB

    /** The largest file read: no part grows by being packed, but for a little around it. */
    val MAX_BYTES = limits.values.sum() + OwnTheme.MOST * MOST_PHOTO + MB

    /**
     * Writes [contents]; [keys] says what each setting holds and whether it may leave. [photo] gives a
     * theme's photo by its number, one at a time: together they may be too much for the memory. Leaves
     * [out] open. Throws an [IOException] rather than write a file [read] would refuse as too large.
     */
    fun write(contents: BackupContents, keys: List<SettingKey>, out: OutputStream, photo: (Int) -> ByteArray = { throw IOException("no photo") }) {
        val stays = keys.filter { it.goes == Goes.NOWHERE }.map { it.name }.toSet()
        val kinds = keys.associate { it.name to it.kind }
        val parts = listOfNotNull(
            contents.settings?.let { s -> SETTINGS to lines((s - stays).map { (name, value) -> setting(name, kinds.getValue(name), value) }) },
            contents.shorthand?.let { s -> SHORTHAND to lines(s.map { (key, on) -> listOf(key, on.toString()) }) },
            contents.shortcuts?.let { s -> SHORTCUTS to shortcutLines(s) },
            contents.learned?.let { LEARNED to it },
            // Read back first, as the keyboard does: a line it cannot use is not worth carrying.
            contents.picks?.let { PICKS to EmojiPicks(it).encode() },
            contents.themes?.let { THEMES to themeLines(it) },
            contents.touch?.let { t -> TOUCH to lines(t.map { (key, habits) -> listOf(key, habits) }) },
            contents.auto?.let { a ->
                AUTO to lines(listOfNotNull(a.on?.let { listOf(ON, it.toString()) }, a.words?.let { listOf(WORDS, it.toString()) }))
            },
        )
        val photos = contents.themes?.all.orEmpty().map { it.photo }
        // The oldest format that has the parts, so an older app still reads what it can.
        val format = if (contents.touch != null) VERSION else 2
        val info = lines(
            listOf(
                listOf("format", format.toString()), listOf("app", contents.app), listOf("model", contents.model),
                listOf("date", contents.date), listOf("parts") + parts.map { it.first } + photos.map { "$PHOTO$it" },
            ),
        )
        val entries = (listOf(INFO to info) + parts).map { (name, text) -> name to text.toByteArray() }
        entries.forEach { (name, bytes) -> if (bytes.size > limits.getValue(name)) throw IOException("$name is too large") }
        ZipOutputStream(Unclosed(out)).use { zip ->
            fun entry(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            for ((name, bytes) in entries) entry(name, bytes)
            for (n in photos) entry("$PHOTO$n", photo(n).also { if (it.size > MOST_PHOTO) throw IOException("a photo is too large") })
        }
    }

    /**
     * Reads and checks the whole of [input], which may be any file at all. Settings not in [keys],
     * or that stay on their phone, are left out: a newer app wrote them, or someone else did. [keep]
     * hears each photo with its number as it is read, before the file is known to be whole.
     */
    fun read(input: InputStream, keys: List<SettingKey>, keep: (Int, ByteArray) -> Unit = { _, _ -> }): Read = try {
        Read.Contents(ZipInputStream(Limited(input, MAX_BYTES)).use { contents(it, keys, keep) })
    } catch (e: Refusal) {
        Read.Refused(e.why)
    } catch (_: IOException) {
        Read.Refused(Why.DAMAGED)
    } catch (_: IllegalArgumentException) {
        // How the zip reader takes an entry whose name is not text.
        Read.Refused(Why.DAMAGED)
    }

    private class Refusal(val why: Why) : IOException()

    private fun damaged(): Nothing = throw Refusal(Why.DAMAGED)

    private fun contents(zip: ZipInputStream, keys: List<SettingKey>, keep: (Int, ByteArray) -> Unit): BackupContents {
        if (zip.nextEntry?.name != INFO) throw Refusal(Why.NOT_BACKUP)
        val info = rows(text(zip, INFO)).associate { it.first() to it.drop(1) }
        val format = info["format"]?.singleOrNull()?.toIntOrNull() ?: throw Refusal(Why.NOT_BACKUP)
        // Before anything else: what follows is the newer version's to say.
        if (format > VERSION) throw Refusal(Why.NEWER)
        if (format < 1) throw Refusal(Why.NOT_BACKUP)
        val parts = mutableMapOf<String, String>()
        val photos = mutableListOf<String>()
        while (true) {
            val name = zip.nextEntry?.name ?: break
            if (name == "$PHOTO${photos.size + 1}" && photos.size < OwnTheme.MOST) {
                photos += name
                keep(photos.size, bytes(zip, MOST_PHOTO))
                continue
            }
            if (name == INFO || name !in limits || name in parts) damaged()
            parts[name] = text(zip, name)
        }
        // A file cut short between two parts still reads as a zip.
        if (parts.keys + photos != info["parts"]?.toSet()) damaged()
        val themes = parts[THEMES]?.let(::themes)
        if (photos.size != (themes?.all?.size ?: 0)) damaged()
        fun about(name: String) = info[name]?.singleOrNull() ?: damaged()
        return BackupContents(
            about("app"), about("model"), about("date"),
            settings = parts[SETTINGS]?.let { settings(rows(it), keys) },
            shorthand = parts[SHORTHAND]?.let { text ->
                once(pairs(text).map { (key, on) -> key to (on.toBooleanStrictOrNull() ?: damaged()) })
            },
            shortcuts = parts[SHORTCUTS]?.let { text ->
                once(pairs(text).map { (key, value) -> (Shortcut.key(key) ?: damaged()) to (Shortcut.text(value) ?: damaged()) })
                    .map { Shortcut(it.key, it.value) }
            },
            learned = parts[LEARNED],
            picks = parts[PICKS]?.let { text ->
                if (text.isNotEmpty() && !text.lineSequence().all { it.indexOf('\t') in 1 until it.lastIndex }) damaged()
                EmojiPicks(text).encode()
            },
            themes = themes,
            touch = parts[TOUCH]?.let { text ->
                once(pairs(text).filter { (key, _) -> key in HabitBook.ALL_KEYS }).mapValues { (_, saved) ->
                    val habits = TouchHabits.decode(saved)
                    if (habits.isEmpty()) damaged()
                    // Whatever the file claims, it must not outweigh what the phone goes on to learn,
                    // nor grow in later backups past what a file may hold.
                    habits.capped(HabitBook.FEW).encode().also { if (it.length > MOST_HABITS) damaged() }
                }
            },
            auto = parts[AUTO]?.let { text ->
                val choices = once(pairs(text).map { (key, on) -> key to (on.toBooleanStrictOrNull() ?: damaged()) })
                AutoChoice(choices[ON], choices[WORDS])
            },
        )
    }

    private fun themeLines(themes: BackupThemes): String {
        require(themes.all.size <= OwnTheme.MOST && themes.all.map { it.photo } == themes.all.indices.map { it + 1 })
        return lines(themes.all.map { listOf(OwnTheme.encode(listOf(it)), (it.photo == themes.worn).toString()) })
    }

    private fun themes(text: String): BackupThemes {
        var worn = 0
        val all = pairs(text).mapIndexed { i, (theme, on) ->
            if (i == OwnTheme.MOST) damaged()
            if (on.toBooleanStrictOrNull() ?: damaged()) worn = if (worn == 0) i + 1 else damaged()
            OwnTheme.decode(theme).singleOrNull()?.takeIf { it.photo == i + 1 } ?: damaged()
        }.toList()
        return BackupThemes(all, worn)
    }

    private fun setting(name: String, kind: Kind, value: Any?): List<String> {
        val holds = when (kind) {
            Kind.FLAG -> value is Boolean
            Kind.NUMBER -> value is Int
            Kind.FRACTION -> value is Float
            Kind.TEXT -> value is String
        }
        require(value == null || holds) { "$name is not a $kind" }
        return if (value == null) listOf(name, UNSET) else listOf(name, id(kind), value.toString())
    }

    private const val UNSET = "unset"
    private const val ON = "on"
    private const val WORDS = "words"

    private fun id(kind: Kind) = when (kind) {
        Kind.FLAG -> "flag"
        Kind.NUMBER -> "number"
        Kind.FRACTION -> "fraction"
        Kind.TEXT -> "text"
    }

    private fun settings(rows: Sequence<List<String>>, keys: List<SettingKey>): Map<String, Any?> {
        val known = keys.filter { it.goes != Goes.NOWHERE }.associateBy { it.name }
        return once(
            rows.mapNotNull { row ->
                val key = known[row[0]] ?: return@mapNotNull null
                val value: Any? = when {
                    row.size == 2 && row[1] == UNSET -> null
                    row.size != 3 || row[1] != id(key.kind) -> damaged()
                    else -> when (key.kind) {
                        Kind.FLAG -> row[2].toBooleanStrictOrNull()
                        Kind.NUMBER -> row[2].toIntOrNull()
                        Kind.FRACTION -> row[2].toFloatOrNull()?.takeIf { it.isFinite() }
                        Kind.TEXT -> row[2]
                    } ?: damaged()
                }
                key.name to value
            },
        )
    }

    /** Whether one file can hold [shortcuts]. */
    fun holds(shortcuts: List<Shortcut>): Boolean =
        shortcuts.size <= MOST_ROWS && shortcutLines(shortcuts).toByteArray().size <= limits.getValue(SHORTCUTS)

    private fun shortcutLines(shortcuts: List<Shortcut>) = lines(shortcuts.map { listOf(it.key, it.text) })

    /** [pairs] as a map; the file is damaged when one comes twice. */
    private fun <V> once(pairs: Sequence<Pair<String, V>>): Map<String, V> = LinkedHashMap<String, V>().apply {
        for ((name, value) in pairs) if (name in this) damaged() else put(name, value)
    }

    private fun pairs(text: String): Sequence<Pair<String, String>> =
        rows(text).map { if (it.size == 2) it[0] to it[1] else damaged() }

    // One row a line, fields apart by tabs; both, and the backslash that marks them, are escaped inside a field.
    private fun lines(rows: List<List<String>>): String {
        if (rows.size > MOST_ROWS) throw IOException("too many rows")
        return rows.joinToString("") { row -> row.joinToString("\t", postfix = "\n", transform = ::escape) }
    }

    /** The rows one at a time: a file of nothing but separators would fill the memory as lists. */
    private fun rows(text: String): Sequence<List<String>> {
        if (text.isEmpty()) return emptySequence()
        if (!text.endsWith('\n')) damaged()
        return text.dropLast(1).splitToSequence('\n').mapIndexed { i, line ->
            if (i == MOST_ROWS) throw Refusal(Why.TOO_LARGE)
            // No row has as many fields as this; what is left stays in the last one.
            line.split('\t', limit = MOST_FIELDS).map(::unescape)
        }
    }

    private fun escape(field: String): String =
        field.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n")

    private fun unescape(field: String): String {
        if ('\\' !in field) return field
        val out = StringBuilder()
        var i = 0
        while (i < field.length) {
            val c = field[i++]
            out.append(
                if (c != '\\') c else when (field.getOrNull(i++)) {
                    '\\' -> '\\'
                    't' -> '\t'
                    'n' -> '\n'
                    else -> damaged()
                },
            )
        }
        return out.toString()
    }

    /** The current entry, counted as it unpacks: a small file can claim to hold anything. */
    private fun bytes(zip: ZipInputStream, most: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(16 * 1024)
        while (true) {
            val n = zip.read(chunk)
            if (n < 0) break
            if (out.size() + n > most) throw Refusal(Why.TOO_LARGE)
            out.write(chunk, 0, n)
        }
        return out.toByteArray()
    }

    private fun text(zip: ZipInputStream, name: String): String = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes(zip, limits.getValue(name)))).toString()
    } catch (_: CharacterCodingException) {
        damaged()
    }

    /** The zip writer frees its memory only by closing, which must not close the caller's stream. */
    private class Unclosed(private val out: OutputStream) : OutputStream() {
        override fun write(b: Int) = out.write(b)

        override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)

        override fun flush() = out.flush()
    }

    // Closing it leaves the caller's stream open too.
    private class Limited(private val input: InputStream, private var left: Int) : InputStream() {
        override fun read(): Int = input.read().also { if (it >= 0) count(1) }

        override fun read(b: ByteArray, off: Int, len: Int): Int = input.read(b, off, len).also { if (it > 0) count(it) }

        private fun count(n: Int) {
            left -= n
            if (left < 0) throw Refusal(Why.TOO_LARGE)
        }
    }
}
