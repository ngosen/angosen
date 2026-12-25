package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipePracticeTest {
    private val practice = SwipePractice(SwipePractice.parse("# ghi chú\n\nhôm nay\n tối  mai \n"))

    @Test
    fun wordsComeInOrderAndASentenceWaitsToGoOn() {
        assertEquals("hôm", practice.word)
        practice.swiped()
        practice.swiped()
        assertEquals(null, practice.word)
        assertTrue(practice.sentenceDone)
        practice.swiped()
        practice.next()
        assertEquals(listOf("tối", "mai"), practice.words)
        practice.next()
        assertTrue(practice.done)
        assertFalse(practice.sentenceDone)
        practice.next()
        practice.restart()
        assertEquals("hôm", practice.word)
    }

    @Test
    fun aWordTakenBackCountsItsTries() {
        assertFalse(practice.back())
        assertEquals(1, practice.attempt)
        practice.swiped()
        assertEquals(1, practice.attempt)
        assertTrue(practice.back())
        assertEquals("hôm", practice.word)
        assertEquals(2, practice.attempt)
        practice.swiped()
        assertEquals("nay", practice.word)
        assertEquals(1, practice.attempt)
    }

    @Test
    fun aPlaceKeptFromALongerListIsTheEnd() {
        assertTrue(SwipePractice(practice.sentences, 9).done)
    }

    @Test
    fun aStrokeIsWrittenWithItsWordAndTimesFromTheLanding() {
        val page = Geometry(Layouts.LETTERS, 1000f, 400f)
        val s = Swipe(page, Shift.Mode.OFF, SwipePoint(10f, 20.26f, 1000))
        s.add(10f, 20.26f, 1008)
        s.add(-3.5f, 21f, 1016)
        assertEquals(
            """{"kind":"stroke","word":"tối","sentence":3,"index":1,"try":2,"points":[[10,20.3,0],[-3.5,21,16]]}""",
            SwipeLog.stroke(s, "tối", 3, 1, 2),
        )
        assertEquals("""{"kind":"tap","word":"tối","sentence":0,"index":0,"try":1}""", SwipeLog.tap("tối", 0, 0, 1))
        val line = SwipeLog.page(page, 2.625f)
        assertTrue(line, line.startsWith("""{"kind":"page","v":1,"density":2.625,"width":1000,"height":400,"keys":{"q":[50,50,100,100],"""))
        assertEquals(26, Regex("\"[a-z]\":\\[").findAll(line).count())
    }
}
