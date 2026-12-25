package io.github.ngosen.android

import io.github.ngosen.keyboard.Shortcut
import java.io.File
import java.io.IOException

/**
 * The user's own shortcuts ("vn" for "Việt Nam"), kept in the app's files, one `key<TAB>text` a
 * line. The keyboard reads them as each field opens; the settings page writes them.
 */
internal object Shortcuts {
    private const val FILE = "shortcuts.tsv"

    // Read once a field opens rather than on every key; a save replaces it.
    @Volatile private var cached: List<Shortcut>? = null

    fun load(filesDir: File): List<Shortcut> = loadOrNull(filesDir).orEmpty()

    /** Null when the file is there but cannot be read, which is not the same as holding none. */
    fun loadOrNull(filesDir: File): List<Shortcut>? = cached ?: synchronized(this) {
        cached ?: read(File(filesDir, FILE))?.also { cached = it }
    }

    /** The shortcuts as the core takes them. */
    fun pairs(filesDir: File): String = load(filesDir).joinToString("\n") { "${it.key}\t${it.text}" }

    /** Writes [list] in place of the old one; false when it could not, or when the old one cannot be read. */
    private fun save(filesDir: File, list: List<Shortcut>): Boolean = synchronized(this) {
        if (loadOrNull(filesDir) == null) return false
        val file = File(filesDir, FILE)
        val temp = File(filesDir, "$FILE.new")
        try {
            temp.writeText(list.joinToString("") { "${it.key}\t${it.text}\n" })
            if (!temp.renameTo(file)) throw IOException("rename failed")
            cached = list
            true
        } catch (_: IOException) {
            temp.delete()
            false
        }
    }

    /** Saves what [change] makes of the list held now, with no other change in between. */
    fun change(filesDir: File, change: (List<Shortcut>) -> List<Shortcut>): Boolean =
        synchronized(this) { save(filesDir, change(load(filesDir))) }

    private fun read(file: File): List<Shortcut>? = if (!file.exists()) emptyList() else try {
        file.readLines().mapNotNull { line ->
            val (key, text) = line.split('\t', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
            Shortcut(key, text)
        }
    } catch (_: IOException) {
        null
    }
}
