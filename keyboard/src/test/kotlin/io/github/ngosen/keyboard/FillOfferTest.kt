package io.github.ngosen.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FillOfferTest {
    private val offer = FillOffer().apply { field(restarting = false) }

    @Test
    fun aKeyHidesTheSuggestionsUntilTheFieldIsEmptyAgain() {
        offer.offered(0)
        assertTrue(offer.shows)
        offer.typed()
        offer.caretAt(1)
        // The service filters by what is typed and answers at every key.
        offer.offered(1)
        assertFalse(offer.shows)
        assertTrue(offer.asksEmpty)
        offer.emptied()
        assertTrue(offer.shows)
        assertFalse(offer.asksEmpty)
    }

    @Test
    fun aRestartKeepsWhatWasTypedAndANewFieldForgetsIt() {
        offer.offered(0)
        offer.typed()
        offer.field(restarting = true)
        assertFalse(offer.shows)
        offer.field(restarting = false)
        assertTrue(offer.shows)
    }

    @Test
    fun textThatAppearsWithNoKeyWasFilled() {
        offer.offered(0)
        assertEquals(0, offer.filledTo)
        offer.caretAt(7)
        assertEquals(7, offer.filledTo)
        // Typing after it does not make the filled part a word.
        offer.typed()
        assertEquals(7, offer.filledTo)
        offer.field(restarting = true)
        assertEquals(7, offer.filledTo)
        offer.field(restarting = false)
        assertEquals(0, offer.filledTo)
    }

    @Test
    fun typingOverAllTheFilledTextMakesItTheUsers() {
        offer.offered(7)
        offer.allSelected = true
        offer.typed()
        assertEquals(0, offer.filledTo)
        offer.caretAt(1)
        assertEquals(0, offer.filledTo)
    }

    @Test
    fun textTypedBeforeTheFirstSuggestionIsNotFilled() {
        offer.typed()
        offer.offered(3)
        assertEquals(0, offer.filledTo)
        assertFalse(offer.shows)
    }

    @Test
    fun aFieldEnteredAgainWithItsFilledTextStaysFilled() {
        offer.offered(7)
        assertEquals(7, offer.filledTo)
    }

    @Test
    fun typedTextAndFieldsWithNoOfferAreNotFilled() {
        offer.caretAt(3)
        assertEquals(0, offer.filledTo)
        offer.offered(0)
        offer.typed()
        offer.caretAt(3)
        assertEquals(0, offer.filledTo)
    }
}
