package io.github.ngosen.keyboard

import io.github.ngosen.keyboard.VoiceKeyboards.Found
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceKeyboardsTest {
    private val speech = Found("speech/.Voice", "com.google.android.tts", enabled = true)
    private val google = Found("google/.Voice", "com.google.android.googlequicksearchbox", enabled = true)

    @Test
    fun googleSpeechServicesComeFirst() {
        assertEquals(speech, VoiceKeyboards.choose(listOf(google, speech)))
    }

    @Test
    fun oneTurnedOnBeatsOneTurnedOff() {
        assertEquals(google, VoiceKeyboards.choose(listOf(speech.copy(enabled = false), google)))
    }

    @Test
    fun oneTurnedOffIsStillFoundSoItCanBeTurnedOn() {
        val off = speech.copy(enabled = false)
        assertEquals(off, VoiceKeyboards.choose(listOf(off)))
    }

    @Test
    fun otherVoiceKeyboardsAreNotUsed() {
        assertNull(VoiceKeyboards.choose(listOf(Found("other/.Voice", "com.example.voice", enabled = true))))
        assertNull(VoiceKeyboards.choose(emptyList()))
    }

    @Test
    fun onlyTheSpeechServicesOwnKeyboardTurnedOffCounts() {
        val off = speech.copy(enabled = false)
        assertEquals(true, VoiceKeyboards.speechOff(listOf(off, google)))
        assertEquals(false, VoiceKeyboards.speechOff(listOf(speech, google.copy(enabled = false))))
        assertEquals(false, VoiceKeyboards.speechOff(listOf(google.copy(enabled = false))))
        assertEquals(false, VoiceKeyboards.speechOff(emptyList()))
    }
}
