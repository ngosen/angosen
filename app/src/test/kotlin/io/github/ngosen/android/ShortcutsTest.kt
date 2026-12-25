package io.github.ngosen.android

import io.github.ngosen.keyboard.Shortcut
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class ShortcutsTest {
    @Test
    fun aListThatCannotBeReadIsNotWrittenOver() {
        val dir = Files.createTempDirectory("shortcuts").toFile()
        try {
            Shortcuts::class.java.getDeclaredField("cached").apply { isAccessible = true }.set(Shortcuts, null)
            val file = dir.resolve("shortcuts.tsv").apply { writeText("ko\tkhông\n") }
            file.setReadable(false)
            assertNull(Shortcuts.loadOrNull(dir))
            assertEquals(emptyList<Shortcut>(), Shortcuts.load(dir))
            assertFalse(Shortcuts.change(dir) { listOf(Shortcut("vn", "Việt Nam")) })
            file.setReadable(true)
            assertEquals("ko\tkhông\n", file.readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun savedShortcutsComeBackForTheCore() {
        val dir = Files.createTempDirectory("shortcuts").toFile()
        try {
            val list = listOf(Shortcut("vn", "Việt Nam"), Shortcut("ko", "không có"))
            assertTrue(Shortcuts.change(dir) { list })
            assertEquals("vn\tViệt Nam\nko\tkhông có", Shortcuts.pairs(dir))
            assertEquals(list, Shortcuts.load(dir))
            assertTrue(Shortcuts.change(dir) { emptyList() })
            assertEquals("", Shortcuts.pairs(dir))
        } finally {
            dir.deleteRecursively()
        }
    }
}
