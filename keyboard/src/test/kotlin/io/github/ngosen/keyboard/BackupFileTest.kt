package io.github.ngosen.keyboard

import io.github.ngosen.keyboard.BackupFile.Read
import io.github.ngosen.keyboard.BackupFile.Why
import io.github.ngosen.keyboard.SettingKey.Goes
import io.github.ngosen.keyboard.SettingKey.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.lang.management.ManagementFactory
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class BackupFileTest {
    private val keys = listOf(
        SettingKey("vibrate", Kind.FLAG, Goes.ANYWHERE), SettingKey("hold_ms", Kind.NUMBER, Goes.ANYWHERE),
        SettingKey("spot", Kind.FRACTION, Goes.ANYWHERE), SettingKey("toolbar", Kind.TEXT, Goes.ANYWHERE),
        SettingKey("glass_percent", Kind.NUMBER, Goes.ANYWHERE),
        SettingKey("clips", Kind.FLAG, Goes.NOWHERE), SettingKey("raise", Kind.NUMBER, Goes.SAME_MODEL),
    )
    private val all = BackupContents(
        "0.9.0", "Xiaomi\t18 \\n", "2026-12-24",
        settings = mapOf("vibrate" to false, "hold_ms" to 350, "spot" to 0.25f, "toolbar" to "a\tb\nc\\t", "glass_percent" to null),
        shorthand = mapOf("đc" to true, "ko" to false),
        shortcuts = listOf(Shortcut("vn", "Việt Nam \\ ơi"), Shortcut("stk", "0123")),
        learned = "{\"dictionary\": \"\"}",
        picks = "vui\t😄\nbuồn\t😢",
        themes = BackupThemes(listOf(OwnTheme(1, 0.25f, 1f, 1.7f, 40, KeyTint.VIOLET, KeyColours.DARK), OwnTheme(2)), worn = 2),
        auto = AutoChoice(on = true, words = null),
        touch = mapOf("habits-lift" to "1;a:0.125,-0.25,12;b:0.0,0.0,40", "habits-lift-land" to "1;c:0.5,0.0,1"),
    )
    private val photos = mapOf(1 to byteArrayOf(1, 2, 3), 2 to ByteArray(300) { it.toByte() })

    private fun bytes(contents: BackupContents) =
        ByteArrayOutputStream().also { BackupFile.write(contents, keys, it, photos::getValue) }.toByteArray()

    private fun zip(vararg entries: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            for ((name, text) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
            }
        }
    }.toByteArray()

    private fun info(vararg parts: String, format: String = "1") =
        "info" to "format\t$format\napp\t1\nmodel\tm\ndate\td\n${(listOf("parts") + parts).joinToString("\t")}\n"

    private fun read(bytes: ByteArray) = BackupFile.read(ByteArrayInputStream(bytes), keys)

    private fun assertRefused(why: Why, bytes: ByteArray) = assertEquals(Read.Refused(why), read(bytes))

    private fun settings(text: String) = read(zip(info("settings"), "settings" to text))

    @Test
    fun everythingComesBack() {
        val got = mutableMapOf<Int, List<Byte>>()
        val read = BackupFile.read(ByteArrayInputStream(bytes(all)), keys) { n, photo -> got[n] = photo.toList() }
        assertEquals(Read.Contents(all), read)
        assertEquals(photos.mapValues { it.value.toList() }, got)
    }

    @Test
    fun aThemeComesWithItsPhoto() {
        val one = "1,0.5,0.5,1.0,40,jade,phone\ttrue\n"
        assertEquals(1, ((read(zip(info("themes", "photo-1"), "themes" to one, "photo-1" to "x")) as Read.Contents).contents.themes!!.worn))
        assertRefused(Why.DAMAGED, zip(info("themes"), "themes" to one))
        assertRefused(Why.DAMAGED, zip(info("photo-1"), "photo-1" to "x"))
        assertRefused(Why.DAMAGED, zip(info("themes", "photo-1"), "themes" to "", "photo-1" to "x"))
        assertRefused(Why.DAMAGED, zip(info("themes", "photo-2"), "themes" to one, "photo-2" to "x"))
        assertRefused(Why.DAMAGED, zip(info("themes", "photo-1"), "themes" to one.replace("1,0.5", "7,0.5"), "photo-1" to "x"))
        val two = one + one.replaceFirst("1", "2")
        assertRefused(Why.DAMAGED, zip(info("themes", "photo-1", "photo-2"), "themes" to two, "photo-1" to "x", "photo-2" to "y"))
        assertThrows(IOException::class.java) {
            BackupFile.write(all, keys, ByteArrayOutputStream()) { ByteArray(9 shl 20) }
        }
    }

    @Test
    fun aPartNotSavedIsNotAnEmptyOne() {
        val none = BackupContents("1", "m", "d")
        assertEquals(Read.Contents(none), read(bytes(none)))
        val empty = none.copy(settings = emptyMap(), shorthand = emptyMap(), shortcuts = emptyList(), learned = "", picks = "", themes = BackupThemes(emptyList(), 0), touch = emptyMap(), auto = AutoChoice(null, null))
        assertEquals(Read.Contents(empty), read(bytes(empty)))
    }

    @Test
    fun otherFilesAreNotBackups() {
        assertRefused(Why.NOT_BACKUP, ByteArray(0))
        assertRefused(Why.NOT_BACKUP, "{\"dictionary\": \"\"}".toByteArray())
        assertRefused(Why.NOT_BACKUP, zip("word/document.xml" to "<x/>"))
        assertRefused(Why.NOT_BACKUP, zip("info" to "hello\n"))
        for (format in listOf("0", "-1", "")) assertRefused(Why.NOT_BACKUP, zip(info(format = format)))
    }

    @Test
    fun aNewerFileAsksForAnUpdateWhateverItHolds() {
        assertRefused(Why.NEWER, zip(info("voices", format = "4"), "voices" to "?"))
        assertRefused(Why.NEWER, zip("info" to "format\t4\n"))
    }

    @Test
    fun onlyAFileWithTouchHabitsNeedsTheNewestFormat() {
        fun format(contents: BackupContents) = ZipInputStream(ByteArrayInputStream(bytes(contents))).use {
            it.nextEntry
            it.readBytes().decodeToString().lineSequence().first()
        }
        assertEquals("format\t3", format(all))
        assertEquals("format\t2", format(all.copy(touch = null)))
    }

    @Test
    fun touchHabitsMustBeHabitsAndNeverCountForMuch() {
        fun touch(text: String) = read(zip(info("touch", format = "3"), "touch" to text))
        val got = touch("habits-lift\t1;a:0.1,0.0,1000\nhabits-new\t?\n") as Read.Contents
        assertEquals(mapOf("habits-lift" to "1;a:0.1,0.0,40"), got.contents.touch)
        val long = "habits-lift\t1;" + (0 until 400).joinToString(";") { "${'a' + it}x:0,0,1" } + "\n"
        for (bad in listOf(long, "habits-lift\n", "habits-lift\t\n", "habits-lift\t1;a:9,0,1\n", "habits\t1;a:0,0,1\nhabits\t1;a:0,0,1\n")) {
            assertEquals(bad, Read.Refused(Why.DAMAGED), touch(bad))
        }
    }

    @Test
    fun aFileCutShortAnywhereIsRefused() {
        val whole = bytes(all)
        // The parts end where the zip's own list of them starts: after that nothing is missing.
        val list = String(whole, Charsets.ISO_8859_1).indexOf("PK\u0001\u0002")
        assertTrue(list > 500)
        for (n in 0 until list) assertTrue("cut at $n", read(whole.copyOf(n)) is Read.Refused)
        assertEquals(Read.Contents(all), read(whole))
    }

    @Test
    fun partsMustBeTheOnesListedAndComeOnce() {
        assertRefused(Why.DAMAGED, zip(info("settings", "picks"), "settings" to ""))
        assertRefused(Why.DAMAGED, zip(info(), "settings" to ""))
        assertRefused(Why.DAMAGED, zip(info("extra"), "extra" to ""))
        assertRefused(Why.DAMAGED, zip(info("../settings"), "../settings" to ""))
        // ZipOutputStream will not write a name twice, so the second is renamed in the bytes.
        val twice = String(zip(info("settings"), "settings" to "", "settingz" to ""), Charsets.ISO_8859_1)
        assertRefused(Why.DAMAGED, twice.replace("settingz", "settings").toByteArray(Charsets.ISO_8859_1))
    }

    @Test
    fun settingsMustHoldWhatTheirKeySays() {
        for (bad in listOf(
            "vibrate\tnumber\t1\n", "vibrate\tflag\tyes\n", "hold_ms\tnumber\t9999999999\n", "spot\tfraction\tNaN\n",
            "vibrate\n", "vibrate\tflag\n", "vibrate\tflag\ttrue\tmore\n", "vibrate\tflag\ttrue", "toolbar\ttext\ta\\x\n",
            "vibrate\tflag\ttrue\nvibrate\tflag\tfalse\n",
        )) assertEquals(bad, Read.Refused(Why.DAMAGED), settings(bad))
    }

    @Test
    fun unknownSettingsAreLeftOut() {
        val got = settings("send_to_google\tflag\ttrue\nnew\tcolour\t1\t2\nvibrate\tflag\ttrue\n") as Read.Contents
        assertEquals(mapOf("vibrate" to true), got.contents.settings)
    }

    @Test
    fun whatStaysOnThePhoneNeitherLeavesNorComesIn() {
        val got = settings("clips\tflag\ttrue\nraise\tnumber\t4\n") as Read.Contents
        assertEquals(mapOf("raise" to 4), got.contents.settings)
        val left = read(bytes(all.copy(settings = mapOf("clips" to true, "raise" to 4)))) as Read.Contents
        assertEquals(mapOf("raise" to 4), left.contents.settings)
        val sent = String(bytes(all.copy(settings = mapOf("clips" to true))), Charsets.ISO_8859_1)
        assertEquals(sent, String(bytes(all.copy(settings = emptyMap())), Charsets.ISO_8859_1))
    }

    @Test
    fun shortcutsFollowTheRulesOfThePageTheyAreAddedOn() {
        fun shortcuts(text: String) = read(zip(info("shortcuts"), "shortcuts" to text))
        assertEquals(listOf(Shortcut("vn", "Việt Nam")), (shortcuts(" VN \t Việt\\nNam \n") as Read.Contents).contents.shortcuts)
        for (bad in listOf("v n\tx\n", "vn\t \n", "vn\n", "vn\ta\nVN\tb\n")) {
            assertEquals(bad, Read.Refused(Why.DAMAGED), shortcuts(bad))
        }
    }

    @Test
    fun textMustBeText() {
        val good = zip(info("picks"), "picks" to "vui\tzz")
        assertTrue(read(good) is Read.Contents)
        val bytes = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry("info"))
                zip.write(byteArrayOf(0x66, 0xff.toByte()))
            }
        }.toByteArray()
        assertRefused(Why.DAMAGED, bytes)
    }

    @Test
    fun aSmallFileThatUnpacksToTooMuchIsRefused() {
        val bomb = zip(info("settings"), "settings" to "x".repeat(40 shl 20))
        assertTrue("${bomb.size} bytes", bomb.size < 100_000)
        assertRefused(Why.TOO_LARGE, bomb)
    }

    /** Saving must fail then: a file it could not read back would be no backup. */
    @Test
    fun nothingIsWrittenThatWouldBeRefused() {
        val long = (1..20_000).map { Shortcut("k$it", "ệ".repeat(Shortcut.MAX_TEXT)) }
        val many = (0..BackupFile.MOST_ROWS).map { Shortcut("k$it", "x") }
        for (shortcuts in listOf(long, many)) {
            assertThrows(IOException::class.java) { bytes(all.copy(shortcuts = shortcuts)) }
            assertFalse(BackupFile.holds(shortcuts))
        }
        val most = all.copy(shortcuts = many.drop(1))
        assertEquals(Read.Contents(most), read(bytes(most)))
        assertTrue(BackupFile.holds(most.shortcuts!!))
    }

    @Test
    fun aFlawedPageOfRowsIsRefusedBeforeItFillsTheMemory() {
        // 8 MB of nothing but separators would be millions of small lists.
        for (part in listOf("shortcuts", "settings")) for (flaw in listOf("\t", "\n")) {
            val size = if (part == "shortcuts") 8 shl 20 else 1 shl 18
            val file = zip(info(part), part to flaw.repeat(size - 1) + "\n")
            val before = allocated()
            val got = read(file)
            val used = allocated() - before
            assertTrue("$part: ${used shr 20} MB", used < 100L shl 20)
            if (part == "shortcuts") assertEquals(Read.Refused(Why.DAMAGED), got)
        }
    }

    private fun allocated(): Long =
        (ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean).currentThreadAllocatedBytes

    @Test
    fun flawedPicksAreNotNone() {
        for (bad in listOf("vui", "vui\t😄\nbuồn", "\t😄")) {
            assertEquals(bad, Read.Refused(Why.DAMAGED), read(zip(info("picks"), "picks" to bad)))
        }
    }

    @Test
    fun theStreamsStayTheCallersToClose() {
        var closed = 0
        val out = object : ByteArrayOutputStream() {
            override fun close() { closed++ }
        }
        BackupFile.write(all, keys, out, photos::getValue)
        BackupFile.read(object : ByteArrayInputStream(out.toByteArray()) {
            override fun close() { closed++ }
        }, keys)
        assertEquals(0, closed)
    }

    @Test
    fun aFileWithoutEndIsNotReadWhole() {
        var served = 0L
        val start = zip(info("learned.json"), "learned.json" to "")
        // The entry's data never ends: stored blocks of deflate, each saying another follows.
        val head = start.copyOf(String(start, Charsets.ISO_8859_1).indexOf("learned.json") + "learned.json".length)
        val block = byteArrayOf(0, 0, 0, -1, -1)
        val endless = object : InputStream() {
            override fun read(): Int {
                val i = served++
                return (if (i < head.size) head[i.toInt()] else block[((i - head.size) % block.size).toInt()]).toInt() and 0xff
            }
        }
        assertEquals(Read.Refused(Why.TOO_LARGE), BackupFile.read(endless, keys))
        assertTrue("served $served", served <= BackupFile.MAX_BYTES + 100_000)
    }
}
