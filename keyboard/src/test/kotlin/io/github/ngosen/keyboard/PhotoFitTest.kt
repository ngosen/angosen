package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoFitTest {
    private val black = 0xff000000.toInt()
    private val white = 0xffffffff.toInt()

    // Jade, light and dark, as the keyboard draws it over a photo.
    private val light = 0xffe4e7e3.toInt()
    private val lightPairs = listOf(
        PhotoFit.Pair(0xff1b1f1d.toInt(), null, 4.5),
        PhotoFit.Pair(0xff48504c.toInt(), null, 3.0),
        PhotoFit.Pair(0xff5b635f.toInt(), 0xb2ffffff.toInt(), 4.5),
    )
    private val dark = 0xff1a1e1c.toInt()
    private val darkPairs = listOf(
        PhotoFit.Pair(0xffe8ece9.toInt(), null, 4.5),
        PhotoFit.Pair(0xffcdd4d0.toInt(), 0xd1484f4c.toInt(), 4.5),
    )

    @Test
    fun `a tall photo fills the width and slides up and down`() {
        assertEquals(PhotoFit.Crop(0f, 0f, 2000f, 1600f), PhotoFit.crop(2000, 3000, 1000, 800, 0.5f, 0f))
        assertEquals(PhotoFit.Crop(0f, 1400f, 2000f, 1600f), PhotoFit.crop(2000, 3000, 1000, 800, 0.5f, 1f))
    }

    @Test
    fun `a wide photo fills the height and slides sideways`() {
        assertEquals(PhotoFit.Crop(500f, 0f, 1000f, 800f), PhotoFit.crop(2000, 800, 1000, 800, 0.5f, 0.5f))
    }

    @Test
    fun `an enlarged photo shows less of itself around the same middle`() {
        val whole = PhotoFit.crop(2000, 3000, 1000, 800, 0.5f, 0.25f)
        val middle = whole.top + whole.height / 2
        val y = PhotoFit.place(middle, whole.height / 2, 3000f)
        val part = PhotoFit.crop(2000, 3000, 1000, 800, 0.5f, y, 2f)
        assertEquals(1000f, part.width, 0.01f)
        assertEquals(500f, part.left, 0.01f)
        assertEquals(middle, part.top + part.height / 2, 0.5f)
    }

    @Test
    fun `the part shown never leaves the photo`() {
        assertEquals(0f, PhotoFit.place(-50f, 100f, 1000f), 1e-6f)
        assertEquals(1f, PhotoFit.place(990f, 100f, 1000f), 1e-6f)
        assertEquals(0.5f, PhotoFit.place(500f, 1000f, 1000f), 1e-6f)
        assertEquals(PhotoFit.crop(2000, 3000, 1000, 800, 0f, 0f), PhotoFit.crop(2000, 3000, 1000, 800, 0f, 0f, 0.2f))
    }

    @Test
    fun `labels read on any photo at the thinnest cover`() {
        for ((board, pairs) in listOf(light to lightPairs, dark to darkPairs)) {
            for (photo in listOf(listOf(black), listOf(white), listOf(black, white), listOf(0xffc03020.toInt(), 0xff2040a0.toInt()))) {
                val least = PhotoFit.leastCover(photo, board, pairs)
                for (percent in listOf(0, 50, 100)) for (spot in photo) {
                    val under = PhotoFit.over(board, PhotoFit.cover(least, percent), spot)
                    for (p in pairs) {
                        val on = p.key?.let { PhotoFit.over(it, (it ushr 24) / 255.0, under) } ?: under
                        assertTrue("$least at $percent%: ${PhotoFit.contrast(p.ink, on)}", PhotoFit.contrast(p.ink, on) >= p.ratio)
                    }
                }
            }
        }
    }

    // Under a cover, a strong colour can turn darker than one that was darker without it.
    @Test
    fun `a strong colour between the darkest and the lightest counts too`() {
        val magenta = 0xfff810d0.toInt()
        val icons = listOf(PhotoFit.Pair(0xff48504c.toInt(), null, 3.0))
        val least = PhotoFit.leastCover(listOf(0xff808080.toInt(), magenta, 0xffc0c0c0.toInt()), light, icons)
        assertTrue(PhotoFit.contrast(icons[0].ink, PhotoFit.over(light, least, magenta)) >= 3.0)
    }

    @Test
    fun `a photo that suits the keys needs no cover, one that fights them does`() {
        assertEquals(0.0, PhotoFit.leastCover(listOf(white), light, lightPairs), 1e-9)
        assertEquals(0.0, PhotoFit.leastCover(listOf(black), dark, darkPairs), 1e-9)
        assertTrue(PhotoFit.leastCover(listOf(black), light, lightPairs) > 0.4)
        assertTrue(PhotoFit.leastCover(listOf(white), dark, darkPairs) > 0.4)
    }

    @Test
    fun `the slider runs from the thinnest cover to the thickest`() {
        assertEquals(0.5, PhotoFit.cover(0.5, 0), 1e-9)
        assertEquals(0.94, PhotoFit.cover(0.5, 100), 1e-9)
    }
}
