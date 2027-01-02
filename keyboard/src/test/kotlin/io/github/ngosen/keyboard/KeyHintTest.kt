package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyHintTest {
    private val d = 2.625f
    private val inset = 3f * d
    private val letter = 22.7f * d

    // A capital centred in the face; Roboto's digits are about 0.56 em wide.
    private fun size(faceWidth: Float, letterWidth: Float, letterSize: Float = letter, faceHeight: Float = 42f * d): Float? {
        val capTop = (faceHeight - letterSize * 0.71f) / 2
        return KeyHint.size(letterSize, (faceWidth + letterWidth) / 2, capTop, faceWidth, 0.56f, inset, d)
    }

    @Test
    fun aRoomyKeyKeepsTheDigitAtItsShareOfTheLetter() {
        assertEquals(letter * KeyHint.SHARE, size(faceWidth = 60f * d, letterWidth = 12f * d)!!, 0.01f)
    }

    @Test
    fun theDigitStaysSmallWhateverTheLetterSize() {
        assertTrue(size(faceWidth = 80f * d, letterWidth = 12f * d, letterSize = 40f * d)!! <= KeyHint.MAX_DP * d)
    }

    @Test
    fun aTabletsKeysHaveALargerDigitWhereThereIsRoom() {
        fun tablet(faceWidth: Float) =
            KeyHint.size(letter, (faceWidth + 19f * d) / 2, 8f * d, faceWidth, 0.56f, inset, d, tablet = true)!!
        assertEquals(KeyHint.TABLET_DP * d, tablet(90f * d), 0.01f)
        assertTrue(tablet(40f * d) < KeyHint.TABLET_DP * d)
    }

    @Test
    fun aDigitFitsAboveACapitalOnATallEnoughKey() {
        assertEquals(letter * KeyHint.SHARE, size(faceWidth = 30f * d, letterWidth = 19f * d)!!, 0.01f)
    }

    @Test
    fun aShortNarrowKeyWithAWideLetterShrinksTheDigitClearOfIt() {
        val faceWidth = 36f * d
        val faceHeight = 26f * d // landscape
        val letterWidth = 19f * d // W
        val s = size(faceWidth, letterWidth, faceHeight = faceHeight)!!
        assertTrue(s < letter * KeyHint.SHARE)
        val digitLeft = faceWidth - inset - s * 0.56f
        val digitBottom = inset + s * KeyHint.FIGURE_SHARE
        val letterRight = (faceWidth + letterWidth) / 2
        val letterTop = (faceHeight - letter * 0.71f) / 2
        val gap = KeyHint.GAP_DP * d - 0.01f
        assertTrue(digitLeft >= letterRight + gap || digitBottom <= letterTop - gap)
    }

    @Test
    fun aSmallLetterStillGetsAReadableDigit() {
        assertEquals(KeyHint.MIN_DP * d, size(faceWidth = 60f * d, letterWidth = 6f * d, letterSize = 9f * d)!!, 0.01f)
    }

    @Test
    fun noRoomAtAllLeavesTheLetterAlone() {
        assertNull(size(faceWidth = 20f * d, letterWidth = 19f * d, letterSize = 40f * d))
    }
}
