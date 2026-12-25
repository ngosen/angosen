package io.github.ngosen.android

import io.github.ngosen.keyboard.SettingKey.Goes
import io.github.ngosen.keyboard.SettingKey.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A backup must decide about everything the app stores: a new setting or file fails here until it is listed. */
class BackupKeysTest {
    private val sources = File("src/main/kotlin").walk().filter { it.extension == "kt" }.toList()

    /** What `Prefs.kt` does with its settings, without the table being checked. */
    private val prefs = sources.single { it.name == "Prefs.kt" }.readText().let { it.replace(it.substringAfter("val KEYS = "), "") }

    @Test
    fun everySettingIsListedOnce() {
        val used = Regex("\"([a-z_]+)\"").findAll(prefs).map { it.groupValues[1] }.toSet() - "settings"
        assertTrue("found only $used", used.size > 50)
        assertEquals(used.sorted(), Prefs.KEYS.map { it.name }.sorted())
    }

    @Test
    fun everySettingHoldsWhatItsRowSays() {
        val names = Regex("val ([A-Z_]+) = (.*)").findAll(prefs).associate { m ->
            m.groupValues[1] to Regex("\"([a-z_]+)\"").findAll(m.groupValues[2]).map { it.groupValues[1] }.toList()
        } + ("raiseKey" to listOf("raise_portrait", "raise_landscape")) +
            ("heightKey" to listOf("key_height", "key_height_landscape")) +
            ("splitKey" to listOf("split", "split_phone", "split_tablet"))
        val kinds = mapOf("Boolean" to Kind.FLAG, "Int" to Kind.NUMBER, "Float" to Kind.FRACTION, "String" to Kind.TEXT)
        val seen = mutableMapOf<String, MutableSet<Kind>>()
        for (call in Regex("(?:get|put)(Boolean|Int|Float|String)\\(([^,]+),").findAll(prefs)) {
            val (type, key) = call.destructured
            // Restoring writes whatever the table lists.
            if (key == "key.name") continue
            val literal = Regex("^\"([a-z_]+)\"$").find(key)?.let { listOf(it.groupValues[1]) }
            val keys = literal ?: Regex("[A-Za-z_]+").findAll(key).flatMap { names[it.value].orEmpty() }.toList()
            assertTrue("which setting is ${call.value}", keys.isNotEmpty())
            keys.forEach { seen.getOrPut(it) { mutableSetOf() } += kinds.getValue(type) }
        }
        assertEquals(Prefs.KEYS.associate { it.name to setOf(it.kind) }.toSortedMap(), seen.toSortedMap())
    }

    /** One left out would come back as the new phone's own default, with nothing to say so. */
    @Test
    fun aBackupFileHoldsEverySettingThatMayGo() {
        val body = prefs.substringAfter("fun forBackup()").substringBefore("\n    )\n")
        val rows = Regex("(?m)^ {8}([A-Z_]+) to ").findAll(body).map { it.groupValues[1] }.toList()
        val names = Regex("const val ([A-Z_]+) = \"([a-z_]+)\"").findAll(prefs).associate { it.groupValues[1] to it.groupValues[2] }
        assertEquals(Prefs.KEYS.filter { it.goes != Goes.NOWHERE }.map { it.name }.sorted(), rows.map { names.getValue(it) }.sorted())
    }

    /** Only settings a phone can take from another one may go: these must never, whatever else changes. */
    @Test
    fun whatStaysOnThePhone() {
        val stays = Prefs.KEYS.filter { it.goes == Goes.NOWHERE }.map { it.name }
        assertTrue(stays.containsAll(listOf("clip_history", "clip_pictures", "clip_keep", "voice_inside", "own_themes", "own_theme")))
    }

    /** Files are read rather than run: a store opened in a new place shows only in the code. */
    @Test
    fun everyStoreIsKnown() {
        val opened = Regex("(?i)getSharedPreferences\\(\\s*([^,]+),|\\bFile\\([a-z.]*dir,\\s*([^)]+)\\)|(?:files|cache)Dir\\.resolve\\(([^)]+)\\)")
        val touches = Regex("(?i)getSharedPreferences\\(|(?:files|cache)Dir\\b|\\bgetDir\\(|openFileOutput\\(|openOrCreateDatabase\\(")
        val found = sources.filter { touches.containsMatchIn(it.readText()) }.associate { file ->
            file.name to opened.findAll(file.readText()).map { m -> m.groupValues.drop(1).first { it.isNotEmpty() } }.toSet()
        }
        assertEquals(STORES, found)
    }

    private companion object {
        /**
         * What each file that touches storage opens there. Before adding a line, decide whether a
         * backup carries the new store.
         */
        val STORES = mapOf(
            // Carried by a backup, save the files half written before they take their name.
            "Prefs.kt" to setOf("\"settings\""),
            "Shortcuts.kt" to setOf("FILE", "\"\$FILE.new\""),
            "Core.kt" to setOf("\"chat-shorthand\"", "\"learned\""),
            "Photos.kt" to setOf("\"photo-\$version.jpg\"", "\"photo.part\""),
            // The words in "diacritics" go, when chosen; the settings only say what the store is doing.
            "Learned.kt" to setOf("\"learned\"", "\"diacritics\""),
            // The emoji picked for a word go with the words; the recent ones stay.
            "EmojiStore.kt" to setOf("NAME"),
            "InputFrame.kt" to setOf("EmojiStore.NAME"),
            // Stays on the phone.
            "Clips.kt" to setOf("\"clips\""),
            "ClipPictures.kt" to setOf("\"clips\""),
            "ErrorLog.kt" to setOf("PANIC", "CRASH", "LOG", "\"\$LOG.tmp\""),
            "KeyboardView.kt" to setOf("FLOORS"),
            "StoreGuard.kt" to setOf("\"store\""),
            "SwipeStrokes.kt" to setOf("\"swipe-strokes.jsonl\""),
            "TouchStore.kt" to setOf("\"touch\""),
            // The copy Android keeps, on its way out or in, and the choices about it.
            "AutoBackup.kt" to setOf("STATE", "\"settings\"", "FOLDER"),
            // Working copies while a backup is saved or asked about.
            "Backups.kt" to setOf("PACKED", "PHOTOS"),
            // Only hand the folder to the ones above.
            "NgoSenIme.kt" to setOf(),
            "SettingsActivity.kt" to setOf(),
            "ShorthandSettingsActivity.kt" to setOf(),
        )
    }
}
