package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CornerRoomTest {
    @Test
    fun `a painting with room keeps its size`() {
        assertEquals(11f, CornerRoom.size(beside = 20f, below = 4f, inset = 3f, most = 11f, least = 5f))
        assertEquals(11f, CornerRoom.size(beside = 4f, below = 20f, inset = 3f, most = 11f, least = 5f))
    }

    @Test
    fun `a letter near the corner makes it smaller`() {
        val size = CornerRoom.size(beside = 9f, below = 8f, inset = 3f, most = 11f, least = 5f)!!
        assertTrue("$size", size in 5f..9f)
    }

    @Test
    fun `it goes where only a speck would fit`() {
        // A one-handed key with labels at their largest: g comes close to both edges.
        assertNull(CornerRoom.size(beside = 5f, below = 5f, inset = 3f, most = 11f, least = 5f))
        assertNull(CornerRoom.size(beside = 0f, below = 0f, inset = 3f, most = 11f, least = 5f))
    }
}
