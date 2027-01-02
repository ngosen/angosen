package io.github.ngosen.keyboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** inputType values as android.text.InputType defines them. */
class FieldKindTest {
    @Test
    fun ordinaryTextFieldsTypeVietnamese() {
        assertTrue(FieldKind.vietnamese(0x1)) // text
        assertTrue(FieldKind.vietnamese(0x1 or 0x20000 or 0x4000)) // multi-line, cap sentences
        assertTrue(FieldKind.vietnamese(0x61)) // person name
    }

    @Test
    fun voiceTypingInTextFieldsUnlessTheAppAsksForNoMicrophone() {
        assertTrue(FieldKind.voice(0x1, null)) // text
        assertTrue(FieldKind.voice(0x21, "")) // email address
        assertTrue(FieldKind.voice(0x1, "com.example.other,nmea"))
        assertFalse(FieldKind.voice(0x81, null)) // password
        assertFalse(FieldKind.voice(0x91, null)) // visible password
        assertFalse(FieldKind.voice(0x2, null)) // number
        assertFalse(FieldKind.voice(0x3, null)) // phone
        assertFalse(FieldKind.voice(0x4, null)) // date and time
        assertFalse(FieldKind.voice(0, null)) // raw
        assertFalse(FieldKind.voice(0x1, "nm"))
        assertFalse(FieldKind.voice(0x1, "a=b, com.google.android.inputmethod.latin.noMicrophoneKey"))
    }

    @Test
    fun suggestionsWhereKeysGoThroughTheEngineUnlessTheFieldAsksForNone() {
        assertTrue(FieldKind.suggestions(0x1)) // text
        assertTrue(FieldKind.suggestions(0x1 or 0x20000)) // multi-line
        assertFalse(FieldKind.suggestions(0x1 or 0x80000)) // text, no suggestions
        assertFalse(FieldKind.suggestions(0x81)) // password
        assertTrue(FieldKind.suggestions(0x11)) // URI: a browser's address bar takes searches
        assertFalse(FieldKind.suggestions(0x21)) // email address
        assertFalse(FieldKind.suggestions(0x2)) // number
        assertFalse(FieldKind.suggestions(0)) // raw
    }

    @Test
    fun aPlainFieldThatGoesIsAnAddressBarButTeachesNothing() {
        // Via 7.7's address bar: text + no suggestions, multi-line in one layout, with the Go action.
        val go = 0x10000002
        for (via in listOf(0x80001, 0xa0001)) {
            assertTrue(FieldKind.address(via, go))
            assertTrue(FieldKind.swipes(via, go))
            assertTrue(FieldKind.suggestions(via, go))
            assertFalse(FieldKind.changes(via, go))
            // An app's user name field may look the same.
            assertFalse(FieldKind.learns(via, go))
            assertFalse(FieldKind.countsTypedWords(via, go))
        }
        // A field whose Enter key does not go, one of a web page, one that asks for help, a password.
        assertFalse(FieldKind.address(0xa0001, go or 0x40000000))
        assertFalse(FieldKind.swipes(0x800a1, go))
        assertFalse(FieldKind.address(0x1, go))
        assertTrue(FieldKind.learns(0x1, go))
        assertFalse(FieldKind.swipes(0x80081, go))
        // A bar that says it takes addresses still teaches, as before.
        assertTrue(FieldKind.learns(0x280011, go))
    }

    @Test
    fun searchBoxesGetSuggestionsEvenWhenTheyAskForNone() {
        // Seen on the API 30 emulator: the Google app's search box is text + multi-line + no
        // suggestions (0xa0001) with the Search action (0x10000003).
        val google = 0xa0001
        val search = 0x10000003
        assertTrue(FieldKind.suggestions(google, search))
        assertTrue(FieldKind.learns(google, search))
        // Without the Search action the field's request stands.
        assertFalse(FieldKind.suggestions(google, 0x10000004)) // Send
        assertFalse(FieldKind.suggestions(0x80001))
        // A private search asks for no learning.
        assertFalse(FieldKind.learns(google, search or 0x1000000))
        // Passwords stay out whatever the action.
        assertFalse(FieldKind.suggestions(0x81, search))
    }

    @Test
    fun fieldsThatAskForAutoCorrectGetSuggestionsEvenWhenTheyAskForNone() {
        // Seen on a phone (Google app 17.82): the Gemini prompt is text + cap sentences +
        // auto-correct + multi-line + no suggestions (0x2ac001), Done with no Enter action.
        val gemini = 0x2ac001
        val done = 0x40000006
        assertTrue(FieldKind.suggestions(gemini, done))
        assertTrue(FieldKind.learns(gemini, done))
        // It asks for corrections itself, so Đoán dấu may change words there.
        assertTrue(FieldKind.changes(gemini, done))
        // Without auto-correct the field's request stands.
        assertFalse(FieldKind.suggestions(gemini and 0x8000.inv(), done))
        // Passwords and address bars keep their own rules.
        assertFalse(FieldKind.suggestions(0x8081, 0))
        assertFalse(FieldKind.changes(0x288011, 0))
    }

    @Test
    fun aSearchBoxIsOneWhoseEnterKeySearches() {
        assertTrue(FieldKind.search(0x10000003))
        assertTrue(FieldKind.search(0x3))
        assertFalse(FieldKind.search(0x10000002)) // Go
        assertFalse(FieldKind.search(0x10000000)) // flags only
    }

    @Test
    fun wordsChangeOnlyWhereTheFieldAsksForSuggestionsAndTakesNoAddress() {
        assertTrue(FieldKind.changes(0x1, 0))
        assertTrue(FieldKind.changes(0x1, 0x3)) // a search box that asks for suggestions
        assertFalse(FieldKind.changes(0xa0001, 0x10000003)) // suggestions given, not asked for
        assertFalse(FieldKind.changes(0x11, 0)) // address bar
        assertFalse(FieldKind.changes(0x280011, 0x2))
        assertFalse(FieldKind.changes(0x81, 0)) // password
    }

    @Test
    fun contactsNameFieldWithoutAClassTypesVietnamese() {
        // Seen on the Android 37 emulator: person name + cap words, class bits empty.
        assertTrue(FieldKind.vietnamese(0x202060))
    }

    @Test
    fun webAddressFieldsTypeVietnamese() {
        // A browser's address bar takes searches too. Seen on the Android 37 emulator: Chrome's
        // is text + URI + no suggestions (0x280011).
        assertTrue(FieldKind.vietnamese(0x280011))
        assertTrue(FieldKind.vietnamese(0x11))
        // Searches typed there are offered and learned as anywhere else; the keyboard keeps
        // addresses themselves out of learning. Chrome asks for no suggestions, which Laban
        // also passes over there: its own list shows sites, not words.
        assertTrue(FieldKind.suggestions(0x280011))
        assertTrue(FieldKind.learns(0x11, 0))
        assertTrue(FieldKind.learns(0x280011, 0))
        // A private tab asks for no learning.
        assertFalse(FieldKind.learns(0x280011, 0x1000000))
        assertTrue(FieldKind.address(0x280011, 0))
        assertFalse(FieldKind.address(0x1, 0))
        assertFalse(FieldKind.address(0x12, 0)) // numeric password
    }

    @Test
    fun passwordsAndEmailAddressesTakeKeysAsTyped() {
        for (variation in listOf(0x20, 0x80, 0x90, 0xd0, 0xe0)) {
            assertFalse("variation $variation", FieldKind.vietnamese(0x1 or variation))
        }
    }

    @Test
    fun numbersAndRawFieldsTakeKeysAsTyped() {
        assertFalse(FieldKind.vietnamese(0)) // terminals
        assertFalse(FieldKind.vietnamese(0x2)) // number
        assertFalse(FieldKind.vietnamese(0x3)) // phone
        assertFalse(FieldKind.vietnamese(0x12)) // numeric password (class number)
    }

    @Test
    fun numberPhoneAndDateFieldsOpenTheirPads() {
        // As Chrome reports them: type=number and inputmode=decimal, inputmode=numeric, type=tel.
        assertSame(Layouts.NUMBER, FieldKind.pad(0x6002))
        assertSame(Layouts.NUMBER, FieldKind.pad(0x4002))
        assertSame(Layouts.PHONE, FieldKind.pad(0x4003))
        assertSame(Layouts.NUMBER, FieldKind.pad(0x2)) // number
        assertSame(Layouts.NUMBER, FieldKind.pad(0x1002)) // signed
        assertSame(Layouts.NUMBER, FieldKind.pad(0x12)) // number password (a PIN)
        assertSame(Layouts.DATETIME, FieldKind.pad(0x4)) // date and time
        assertSame(Layouts.DATETIME, FieldKind.pad(0x14)) // date
        assertSame(Layouts.DATETIME, FieldKind.pad(0x24)) // time
        assertNull(FieldKind.pad(0x1)) // text
        assertNull(FieldKind.pad(0x202060)) // Contacts' name field, no class bits
        assertNull(FieldKind.pad(0)) // terminals
    }

    @Test
    fun learnsWhereItSuggestsUnlessTheAppAsksForNoLearning() {
        val noLearning = 0x1000000 // EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        assertTrue(FieldKind.learns(0x1, 0)) // text
        assertTrue(FieldKind.learns(0x1 or 0x4000, 6)) // cap sentences, action Done
        assertFalse(FieldKind.learns(0x1, noLearning)) // a private tab or a bank's field
        assertFalse(FieldKind.learns(0x1, noLearning or 6))
        // No suggestions asked: a user name typed there three times must not be kept.
        assertFalse(FieldKind.learns(0x1 or 0x80000, 0))
        assertFalse(FieldKind.learns(0x81, 0)) // password
        assertFalse(FieldKind.learns(0x21, 0)) // email address
        assertFalse(FieldKind.learns(0x2, 0)) // number
    }

    @Test
    fun clipsAreKeptExceptFromSecretOrPrivateFields() {
        val noLearning = 0x1000000 // EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        assertTrue(FieldKind.keepsClips(0x1, 0)) // text
        assertTrue(FieldKind.keepsClips(0x11, 0)) // a browser's address bar: links are copied there
        assertTrue(FieldKind.keepsClips(0x21, 0)) // email address
        assertFalse(FieldKind.keepsClips(0x81, 0)) // password
        assertFalse(FieldKind.keepsClips(0x91, 0)) // visible password
        assertFalse(FieldKind.keepsClips(0x12, 0)) // PIN
        assertFalse(FieldKind.keepsClips(0x1, noLearning)) // a private tab or a bank's field
    }

    @Test
    fun passwordFieldsAreRecognised() {
        assertTrue(FieldKind.password(0x81)) // text password
        assertTrue(FieldKind.password(0x91)) // visible password: still a secret
        assertTrue(FieldKind.password(0xe1)) // web password
        assertTrue(FieldKind.password(0x12)) // numeric PIN
        assertTrue(FieldKind.password(0x80)) // variation with the class bits left empty
        assertFalse(FieldKind.password(0x1))
        assertFalse(FieldKind.password(0x21)) // email
        assertFalse(FieldKind.password(0x2)) // plain number
        assertFalse(FieldKind.password(0x10)) // URI with no class, not a PIN
        assertFalse(FieldKind.password(0))
    }

    @Test
    fun swipesGoWhereSuggestionsDo() {
        // The Google app's search box asks for no suggestions but searches: swipes are welcome.
        assertTrue(FieldKind.swipes(0xa0001, 0x10000003))
        assertTrue(FieldKind.swipes(0x1, 0))
        assertTrue(FieldKind.swipes(0x280011, 0x2)) // Chrome's address bar
        // A field that asks for no suggestions without searching, a password.
        assertFalse(FieldKind.swipes(0x80001, 0))
        assertFalse(FieldKind.swipes(0x81, 0x10000003))
    }

    @Test
    fun typedWordsCountWhereWordsAreLearnedButNotInAddresses() {
        assertTrue(FieldKind.countsTypedWords(0x1, 0))
        assertTrue(FieldKind.countsTypedWords(0xa0001, 0x10000003))
        // An address bar, a field that asks for no learning (private tab), a password.
        assertFalse(FieldKind.countsTypedWords(0x11, 0x10000002))
        assertFalse(FieldKind.countsTypedWords(0x1, 0x1000000))
        assertFalse(FieldKind.countsTypedWords(0x81, 0))
    }

    @Test
    fun misspellingsAreFixedInSearchesToo() {
        assertTrue(FieldKind.fixesMisspellings(0x1, 0))
        assertTrue(FieldKind.fixesMisspellings(0xa0001, 0x10000003)) // the Google app's search box
        assertTrue(FieldKind.fixesMisspellings(0x280011, 0x2)) // Chrome's address bar
        assertFalse(FieldKind.fixesMisspellings(0x80001, 0)) // asks for no help
        assertFalse(FieldKind.fixesMisspellings(0x81, 0)) // password
        assertFalse(FieldKind.fixesMisspellings(0x21, 0)) // email address
    }

    @Test
    fun fieldsForDigitsTakeNumbers() {
        assertTrue(FieldKind.takesNumbers(0x2))
        assertTrue(FieldKind.takesNumbers(0x3))
        assertFalse(FieldKind.takesNumbers(0x12)) // numeric password
        assertFalse(FieldKind.takesNumbers(0x4)) // date
        assertFalse(FieldKind.takesNumbers(0x1))
    }

    @Test
    fun aNumberMustFitTheFieldWhole() {
        assertTrue(FieldKind.keeps(0x1, "711A12345678"))
        assertFalse(FieldKind.keeps(0x2, "711A12345678"))
        assertTrue(FieldKind.keeps(0x2, "0123456789"))
        assertFalse(FieldKind.keeps(0x2, "+14155552671"))
        assertTrue(FieldKind.keeps(0x3, "+14155552671"))
    }
}
