package io.github.ngosen.keyboard

import io.github.ngosen.keyboard.AutoSend.BLANK
import io.github.ngosen.keyboard.AutoSend.LAST
import io.github.ngosen.keyboard.AutoSend.NOTHING
import io.github.ngosen.keyboard.AutoSend.NOW
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoSendTest {
    private fun choose(
        on: Boolean? = true,
        sent: Boolean = true,
        owed: Boolean = false,
        encrypted: Boolean = true,
        whole: Boolean = true,
        last: Boolean = true,
    ) = AutoSend.choose(on, sent, owed, encrypted, whole, last)

    @Test
    fun nothingLeavesBeforeTheUserAgreed() {
        assertEquals(NOTHING, choose(on = null, sent = false))
        assertEquals(NOTHING, choose(on = false, sent = false))
    }

    @Test
    fun turnedOffTheOldCopyIsWrittenOver() {
        assertEquals(BLANK, choose(on = false))
        assertEquals(BLANK, choose(on = false, encrypted = false, whole = false, last = false))
    }

    @Test
    fun oneThatCameBackUnreadIsKeptUntilTheUserChooses() {
        assertEquals(LAST, choose(on = null))
        assertEquals(NOTHING, choose(on = null, last = false))
        assertEquals(NOTHING, choose(on = null, encrypted = false))
    }

    @Test
    fun forgottenWordsAreWrittenOverEvenWithoutAGoodCopy() {
        assertEquals(NOW, choose(owed = true))
        assertEquals(BLANK, choose(owed = true, encrypted = false))
        assertEquals(BLANK, choose(owed = true, whole = false))
        assertEquals(NOTHING, choose(owed = true, sent = false, encrypted = false))
    }

    @Test
    fun onlyAnEncryptedCopyHoldsAnything() {
        assertEquals(NOW, choose(sent = false))
        assertEquals(NOTHING, choose(encrypted = false))
        assertEquals(NOTHING, choose(encrypted = false, whole = false))
    }

    @Test
    fun aCopyMissingSomethingIsNotSent() {
        assertEquals(LAST, choose(whole = false))
        assertEquals(NOTHING, choose(whole = false, last = false))
    }
}
