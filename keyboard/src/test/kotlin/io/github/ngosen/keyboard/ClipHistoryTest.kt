package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipHistoryTest {
    private var time = 1_000L
    private val history = ClipHistory({ time })

    private fun texts() = history.clips.map { it.text }

    @Test
    fun newestComesFirst() {
        history.add("một", false)
        time += 10
        history.add("hai", false)
        assertEquals(listOf("hai", "một"), texts())
    }

    @Test
    fun copyingTheSameTextAgainMovesItUp() {
        history.add("một", false)
        history.add("hai", false)
        history.add("một", false)
        assertEquals(listOf("một", "hai"), texts())
    }

    @Test
    fun blankAndHugeCopiesAreNotKept() {
        history.add("  \n", false)
        history.add("x".repeat(ClipHistory.MAX_CHARS + 1), false)
        assertTrue(history.clips.isEmpty())
    }

    @Test
    fun aClipGoesAfterAnHour() {
        history.add("một", false)
        time += ClipHistory.HOUR - 1
        assertEquals(listOf("một"), texts())
        time += 1
        assertTrue(history.clips.isEmpty())
    }

    @Test
    fun onlyTheNewestAreKept() {
        repeat(ClipHistory.MAX_CLIPS + 5) {
            history.add("clip $it", false)
            time += 1
        }
        assertEquals(ClipHistory.MAX_CLIPS, history.clips.size)
        assertEquals("clip ${ClipHistory.MAX_CLIPS + 4}", texts().first())
    }

    @Test
    fun aRemovedClipComesBackInItsPlace() {
        history.add("một", false)
        time += 1
        history.add("hai", false)
        time += 1
        history.add("ba", false)
        val removed = history.remove(history.clips[1])
        assertEquals(listOf("ba", "một"), texts())
        history.undo(removed)
        assertEquals(listOf("ba", "hai", "một"), texts())
    }

    @Test
    fun clearingTakesAllAndUndoBringsThemBack() {
        history.add("một", true)
        time += 1
        history.add("hai", false)
        val removed = history.clear()
        assertEquals(2, removed.count)
        assertTrue(history.clips.isEmpty())
        history.undo(removed)
        assertEquals(listOf("hai", "một"), texts())
        assertTrue(history.clips[1].sensitive)
    }

    @Test
    fun undoKeepsATextCopiedAgainMeanwhileOnce() {
        history.add("một", false)
        val removed = history.clear()
        time += 1
        history.add("một", false)
        history.undo(removed)
        assertEquals(listOf("một"), texts())
        assertEquals(time, history.clips.single().at)
    }

    @Test
    fun undoDoesNotBringBackAnExpiredClip() {
        history.add("một", false)
        val removed = history.clear()
        time += ClipHistory.HOUR
        history.undo(removed)
        assertTrue(history.clips.isEmpty())
    }

    private fun pinFirst() = assertTrue(history.pin(history.clips.first()))

    @Test
    fun aPinnedClipLeavesRecentAndOutlivesTheHour() {
        history.add("STK 0123", false)
        pinFirst()
        assertTrue(history.clips.isEmpty())
        time += ClipHistory.HOUR * 5
        assertEquals(listOf("STK 0123"), history.pinned.map { it.text })
        assertTrue(history.pinned.single().pinned)
    }

    @Test
    fun clearingSparesPins() {
        history.add("ghim", false)
        pinFirst()
        history.add("một", false)
        assertEquals(1, history.clear().count)
        assertEquals(listOf("ghim"), history.pinned.map { it.text })
    }

    @Test
    fun aSensitiveOrHugeCopyIsNotPinned() {
        history.add("mã OTP", true)
        assertFalse(history.canPin(history.clips.first()))
        assertFalse(history.pin(history.clips.first()))
        history.add("x".repeat(ClipHistory.MAX_PIN_CHARS + 1), false)
        assertFalse(history.pin(history.clips.first()))
        assertTrue(history.pinned.isEmpty())
    }

    @Test
    fun unpinningGivesTheClipAFreshHour() {
        history.add("một", false)
        pinFirst()
        time += ClipHistory.HOUR * 2
        history.unpin(history.pinned.single())
        assertTrue(history.pinned.isEmpty())
        assertEquals(listOf("một"), texts())
        time += ClipHistory.HOUR - 1
        assertEquals(listOf("một"), texts())
    }

    @Test
    fun aRemovedPinComesBackInItsPlace() {
        for (t in listOf("ba", "hai", "một")) {
            history.add(t, false)
            pinFirst()
        }
        assertEquals(listOf("một", "hai", "ba"), history.pinned.map { it.text })
        val removed = history.remove(history.pinned[1])
        assertEquals(listOf("một", "ba"), history.pinned.map { it.text })
        history.undo(removed)
        assertEquals(listOf("một", "hai", "ba"), history.pinned.map { it.text })
    }

    @Test
    fun copyingAPinnedTextAgainKeepsItPinned() {
        history.add("một", false)
        pinFirst()
        val clip = history.add("một", false)
        assertTrue(clip!!.pinned)
        assertTrue(history.clips.isEmpty())
    }

    @Test
    fun pinChangesAreHandedToTheStore() {
        val stored = mutableListOf<List<String>>()
        history.onPinnedChanged = { stored += it }
        history.add("một", false)
        pinFirst()
        history.add("hai", false)
        pinFirst()
        history.unpin(history.pinned.last())
        assertEquals(listOf(listOf("một"), listOf("hai", "một"), listOf("hai")), stored)
    }

    @Test
    fun restoredPinsTakeTheirTextsOutOfRecent() {
        history.add("một", false)
        history.restorePinned(listOf("một", "", "hai", "một"))
        assertEquals(listOf("một", "hai"), history.pinned.map { it.text })
        assertTrue(history.clips.isEmpty())
    }

    @Test
    fun aSensitiveCopyOfAPinnedTextTakesItOffDisk() {
        val stored = mutableListOf<List<String>>()
        history.onPinnedChanged = { stored += it }
        history.add("mã", false)
        pinFirst()
        val clip = history.add("mã", true)!!
        assertTrue(clip.sensitive)
        assertFalse(clip.pinned)
        assertTrue(history.pinned.isEmpty())
        assertEquals(emptyList<String>(), stored.last())
        assertTrue(history.offered!!.sensitive)
    }

    @Test
    fun undoingAPinWhenFullDropsNoOtherPin() {
        for (i in 1..ClipHistory.MAX_PINNED) {
            history.add("ghim $i", false)
            pinFirst()
        }
        val removed = history.remove(history.pinned.first())
        history.add("mới", false)
        pinFirst()
        history.undo(removed)
        val texts = history.pinned.map { it.text }
        assertTrue("ghim 1" in texts)
        assertTrue("ghim ${ClipHistory.MAX_PINNED}" in texts)
        assertTrue("mới" in texts)
    }

    @Test
    fun forgetDropsPinsToo() {
        val stored = mutableListOf<List<String>>()
        history.onPinnedChanged = { stored += it }
        history.add("một", false)
        pinFirst()
        history.forget()
        assertTrue(history.pinned.isEmpty())
        assertEquals(emptyList<String>(), stored.last())
    }

    @Test
    fun aCopyIsOfferedForAMinute() {
        history.add("một", false)
        assertEquals("một", history.offered?.text)
        time += ClipHistory.OFFER_MILLIS - 1
        assertEquals("một", history.offered?.text)
        assertEquals(1L, history.offerLeft())
        time += 1
        assertNull(history.offered)
        assertEquals(0L, history.offerLeft())
    }

    @Test
    fun aCopyLearnedOfLateIsOfferedForWhatIsLeftOfItsMinute() {
        time += ClipHistory.OFFER_MILLIS
        history.add("một", false, ago = 20_000)
        assertEquals(ClipHistory.OFFER_MILLIS - 20_000, history.offerLeft())
        assertEquals(time - 20_000, history.clips.first().at)
    }

    @Test
    fun aPictureIsOfferedForAMinuteFromItsCopy() {
        time += ClipHistory.OFFER_MILLIS
        history.add(picture(1), time - 20_000, offered = true)
        assertEquals(ClipHistory.OFFER_MILLIS - 20_000, history.offerLeft())
    }

    @Test
    fun onlyACopyOfTheLastMinuteIsStillNew() {
        val now = 1_000_000L
        assertEquals(0L, ClipHistory.age(now, now))
        assertEquals(20_000L, ClipHistory.age(now - 20_000, now))
        assertNull(ClipHistory.age(now - ClipHistory.OFFER_MILLIS, now))
        assertNull(ClipHistory.age(now + 1, now))
        assertNull(ClipHistory.age(0, 0))
    }

    @Test
    fun aMarkLeavesOutOlderCopiesUntilTheClockIsTurnedBack() {
        assertTrue(ClipHistory.before(copied = 10, mark = 20, now = 30))
        assertFalse(ClipHistory.before(copied = 20, mark = 20, now = 30))
        assertFalse(ClipHistory.before(copied = 10, mark = 40, now = 30))
        assertFalse(ClipHistory.before(copied = 0, mark = 20, now = 30))
    }

    @Test
    fun theOfferEndsWhenDismissedOrRemoved() {
        history.add("một", false)
        history.dismissOffer()
        assertNull(history.offered)
        history.add("hai", false)
        history.remove(history.clips.first())
        assertNull(history.offered)
    }

    @Test
    fun forgetDropsEverything() {
        history.add("một", false)
        history.forget()
        assertTrue(history.clips.isEmpty())
    }

    @Test
    fun aShorterTimeDropsWhatIsOlderAtOnce() {
        history.add("một", false)
        time += ClipKeep.TEN_MINUTES.millis
        history.add("hai", false)
        history.keepMillis = ClipKeep.TEN_MINUTES.millis
        assertEquals(listOf("hai"), texts())
        // Back to a longer time, what went stays gone.
        history.keepMillis = ClipKeep.FOUR_HOURS.millis
        assertEquals(listOf("hai"), texts())
    }

    @Test
    fun aLongerTimeDoesNotBringBackWhatHadExpired() {
        history.add("một", false)
        time += ClipHistory.HOUR
        history.keepMillis = ClipKeep.FOUR_HOURS.millis
        assertEquals(emptyList<String>(), texts())
        history.add("hai", false)
        time += ClipKeep.FOUR_HOURS.millis - 1
        assertEquals(listOf("hai"), texts())
        time += 1
        assertEquals(emptyList<String>(), texts())
    }

    @Test
    fun anUnknownStoredTimeIsAnHour() {
        assertEquals(ClipKeep.HOUR, ClipKeep.fromId(null))
        assertEquals(ClipKeep.HOUR, ClipKeep.fromId("8h"))
        for (keep in ClipKeep.entries) assertEquals(keep, ClipKeep.fromId(keep.id))
    }

    private fun picture(id: Long, digest: String = "d$id") = ClipHistory.Picture(id, "image/png", digest)

    private fun ids() = history.clips.map { it.picture?.id }

    @Test
    fun picturesAndTextShareOneList() {
        history.add("a", false)
        time += 1
        assertNotNull(history.add(picture(1), time, offered = true))
        time += 1
        history.add("b", false)
        assertEquals(listOf("b", "", "a"), texts())
        assertEquals(listOf(null, 1L, null), ids())
    }

    @Test
    fun aPictureReadSlowlyTakesItsPlaceByAgeAndIsNotOffered() {
        val copied = time
        time += 5
        val text = history.add("b", false)
        history.add(picture(1), copied, offered = false)
        assertEquals(listOf("b", ""), texts())
        assertSame(text, history.offered)
    }

    @Test
    fun theSamePictureCopiedAgainIsKeptOnce() {
        history.add(picture(1, "same"), time, offered = true)
        time += 1
        history.add(picture(2, "same"), time, offered = true)
        assertEquals(listOf(2L), ids())
        assertEquals(listOf(2L), history.pictures.map { it.id })
    }

    @Test
    fun onlyTheNewestPicturesAreKeptAndTextStays() {
        history.add("a", false)
        repeat(ClipHistory.MAX_PICTURES + 2) {
            time += 1
            history.add(picture(it.toLong()), time, offered = true)
        }
        assertEquals(ClipHistory.MAX_PICTURES, history.pictures.size)
        assertEquals(ClipHistory.MAX_PICTURES + 1L, ids().first())
        assertEquals("a", texts().last())
    }

    @Test
    fun aPictureIsNeededUntilItsRemovalIsSettled() {
        val one = history.add(picture(1), time, offered = true)!!
        time += 1
        history.add(picture(2), time, offered = true)
        val removed = history.remove(one)
        assertEquals(listOf(2L), ids())
        assertEquals(setOf(1L, 2L), history.pictures.map { it.id }.toSet())
        history.undo(removed)
        assertEquals(listOf(2L, 1L), ids())
        history.remove(history.clips.last())
        history.settle()
        assertEquals(listOf(2L), history.pictures.map { it.id })
    }

    @Test
    fun undoingAClearBringsEveryPictureBack() {
        repeat(3) { history.add(picture(it.toLong()), time, offered = true) }
        history.undo(history.clear())
        assertEquals(3, history.clips.size)
    }

    @Test
    fun aRemovedPictureIsNotNeededPastItsTime() {
        history.add(picture(1), time, offered = true)
        history.clear()
        assertEquals(ClipHistory.HOUR, history.pictureLeft())
        time += ClipHistory.HOUR
        assertTrue(history.pictures.isEmpty())
        assertNull(history.pictureLeft())
    }

    @Test
    fun aPictureThatExpiredWhileReadIsNotKept() {
        val copied = time
        time += ClipHistory.HOUR
        assertNull(history.add(picture(1), copied, offered = true))
        assertTrue(history.clips.isEmpty())
    }

    @Test
    fun aPictureIsNotPinned() {
        val clip = history.add(picture(1), time, offered = true)!!
        assertFalse(history.canPin(clip))
        assertFalse(history.pin(clip))
        assertEquals(listOf(1L), ids())
    }

    @Test
    fun turningPicturesOffLeavesTextAndPins() {
        history.add("pin", false)
        pinFirst()
        history.add("a", false)
        val one = history.add(picture(1), time, offered = true)!!
        history.remove(one)
        history.add(picture(2), time, offered = true)
        history.forgetPictures()
        assertEquals(listOf("a"), texts())
        assertEquals(1, history.pinned.size)
        assertTrue(history.pictures.isEmpty())
        assertNull(history.offered)
    }

    @Test
    fun theKeeperOfFilesHearsOfEveryChange() {
        var heard = 0
        history.onChanged = { heard++ }
        history.add(picture(1), time, offered = true)
        assertEquals(1, heard)
        history.clear()
        assertEquals(2, heard)
        history.settle()
        assertEquals(3, heard)
        history.settle()
        assertEquals(3, heard)
    }

    @Test
    fun anOlderCopyReadLaterDoesNotReplaceTheNewer() {
        val copied = time
        time += 5
        val newer = history.add(picture(2, "same"), time, offered = true)
        assertNull(history.add(picture(1, "same"), copied, offered = false))
        assertEquals(listOf(2L), ids())
        assertSame(newer, history.offered)
    }

    @Test
    fun aNewTimeIsHeardEvenWhenNothingExpiredYet() {
        history.add(picture(1), time, offered = true)
        var left: Long? = null
        history.onChanged = { left = history.pictureLeft() }
        history.keepMillis = 600_000L
        assertEquals(600_000L, left)
    }

    private val message = "Nguyễn Văn A, STK 0123456789 Vietcombank"

    @Test
    fun aCopyGivesItsNumbersUnlessItIsOneOrSecret() {
        assertEquals(listOf("0123456789"), history.add(message, false)!!.numbers)
        assertEquals(emptyList<String>(), history.add("0987654321", false)!!.numbers)
        assertEquals(emptyList<String>(), history.add("$message.", sensitive = true)!!.numbers)
        assertEquals(emptyList<String>(), history.add(picture(1), time, offered = true)!!.numbers)
    }

    @Test
    fun aNumberFieldIsOfferedTheLastCopyAgain() {
        val clip = history.add(message, false)
        history.dismissOffer()
        time += ClipHistory.OFFER_MILLIS * 5
        history.fieldOpened(null)
        assertNull(history.offered)
        history.fieldOpened { true }
        assertSame(clip, history.offered)
        // Moving on, the offer made for that field goes with it.
        history.fieldOpened(null)
        assertNull(history.offered)
    }

    @Test
    fun aNewCopyIsStillOfferedInTheNextField() {
        val clip = history.add(message, false)
        history.fieldOpened { true }
        history.fieldOpened(null)
        assertSame(clip, history.offered)
    }

    @Test
    fun aNumberPastedIsNotOfferedForTheAmount() {
        val clip = history.add(message, false)!!
        history.numberPasted(clip)
        history.fieldOpened { true }
        assertNull(history.offered)
        // Copied again, it is wanted again.
        history.add(message, false)
        history.dismissOffer()
        history.fieldOpened { true }
        assertNotNull(history.offered)
    }

    @Test
    fun onlyTheLastCopyIsOfferedAgainAndNotPastItsTime() {
        history.add(message, false)
        time += 1
        history.add("chào", false)
        history.dismissOffer()
        history.fieldOpened { true }
        assertNull(history.offered)
        history.add(message, false)
        history.dismissOffer()
        time += ClipHistory.HOUR
        history.fieldOpened { true }
        assertNull(history.offered)
    }

    @Test
    fun aPinOrSomethingNotKeptCopiedLastIsTheLastCopy() {
        val mine = history.add("STK 0987654321 Lan", false)!!
        history.pin(mine)
        history.add(message, false)
        val pin = history.add("STK 0987654321 Lan", false)
        history.dismissOffer()
        history.fieldOpened { true }
        assertSame(pin, history.offered)
        history.dismissOffer()
        history.copied()
        history.fieldOpened { true }
        assertNull(history.offered)
    }

    @Test
    fun aFieldThatKeepsNoneOfTheNumbersIsOfferedNone() {
        history.add("STK VietinBank 711A12345678", false)
        history.dismissOffer()
        history.fieldOpened { FieldKind.keeps(0x2, it) }
        assertNull(history.offered)
    }

    @Test
    fun aCopyPinnedOrUnpinnedIsStillTheLastOne() {
        history.pin(history.add(message, false)!!)
        history.dismissOffer()
        history.fieldOpened { true }
        assertSame(history.pinned.single(), history.offered)
        history.dismissOffer()
        history.unpin(history.pinned.single())
        history.fieldOpened { true }
        assertSame(history.clips.single(), history.offered)
    }

    @Test
    fun anOfferMadeAgainEndsWithACopyNotKept() {
        history.add(message, false)
        history.dismissOffer()
        history.fieldOpened { true }
        history.copied()
        assertNull(history.offered)
    }
}
