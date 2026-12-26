package io.github.ngosen.keyboard

import java.io.File
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyVoiceTest {
    private val page = Layouts.LETTERS

    private fun key(text: String) = page.rows.flatMap { it.keys }.first { it.text == text }

    private fun key(kind: KeyKind) = page.rows.flatMap { it.keys }.first { it.kind == kind }

    private fun sound(key: Key) = KeyVoice.down(key, page, plain = false)

    @Test
    fun lettersTakeTheRowTheyAreOn() {
        assertEquals(Clip.ROW2, sound(key("q")))
        assertEquals(Clip.ROW3, sound(key("a")))
        assertEquals(Clip.ROW4, sound(key("z")))
    }

    @Test
    fun theWideKeysHaveSoundsOfTheirOwn() {
        assertEquals(Clip.SPACE, sound(key(KeyKind.SPACE)))
        assertEquals(Clip.BACKSPACE, sound(key(KeyKind.BACKSPACE)))
        assertEquals(Clip.ENTER, sound(key(KeyKind.ENTER)))
    }

    @Test
    fun aPasswordsKeysCannotBeToldApart() {
        val keys = page.rows.flatMap { it.keys }
        assertEquals(setOf(Clip.ROW2), keys.map { KeyVoice.down(it, page, plain = true) }.toSet())
    }

    @Test
    fun loudnessRunsFromSilenceToFull() {
        assertEquals(0f, KeyVoice.loudness(0, SoundSet.PHONE), 0f)
        assertEquals(0.25f, KeyVoice.loudness(50, SoundSet.PHONE), 1e-6f)
        assertEquals(1f, KeyVoice.loudness(130, SoundSet.PHONE), 0f)
    }

    @Test
    fun ourSoundsStaySofterThanTheirFilesAtFull() {
        for (set in SoundSet.entries - SoundSet.PHONE) {
            assertTrue(set.name, KeyVoice.loudness(100, set) in 0.1f..0.25f)
            assertEquals(set.name, KeyVoice.loudness(100, set) / 4, KeyVoice.loudness(50, set), 1e-6f)
        }
    }

    @Test
    fun aLevelChosenBeforeKeepsItsLoudness() {
        for (old in 5..40 step 5) {
            val now = KeyVoice.loudness(KeyVoice.levelFrom(old, SoundSet.FULL), SoundSet.FULL)
            val before = old * old / 10_000f
            assertEquals("$old", 1f, sqrt(now / before), 0.12f)
        }
        assertEquals(100, KeyVoice.levelFrom(60, SoundSet.CREAM))
        assertEquals(60, KeyVoice.levelFrom(60, SoundSet.PHONE))
    }

    @Test
    fun everySetHasEveryClip() {
        val sounds = File("../app/src/main/assets/sounds")
        val wanted = Clip.entries.map { "${it.file}.wav" }.toSet()
        for (set in SoundSet.entries) {
            val folder = set.folder ?: continue
            assertEquals(folder, wanted, File(sounds, folder).list().orEmpty().toSet())
        }
    }

    @Test
    fun anUnknownSetIsThePhones() {
        assertEquals(SoundSet.PHONE, SoundSet.named("gone"))
        assertEquals(SoundSet.PHONE, SoundSet.named(null))
        assertEquals(SoundSet.TOPRE, SoundSet.named("TOPRE"))
    }
}
