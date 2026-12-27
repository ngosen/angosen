package io.github.ngosen.android

import io.github.ngosen.keyboard.Composer
import io.github.ngosen.keyboard.Fixing

/**
 * How the engine and composer type in a field: the user's settings and what the field allows.
 * The app and the tap bench both go through [applyTo], so the bench measures what users get;
 * the defaults are the settings' own.
 */
internal data class TypingSetup(
    val addsMarks: Boolean = ADDS_MARKS,
    val fixTypos: Boolean = FIX_TYPOS,
    val fixing: Fixing = Fixing.fromId(null),
    /** Not bound by [changes]: see [io.github.ngosen.keyboard.FieldKind.fixesMisspellings]. */
    val fixMisspellings: Boolean = FIX_MISSPELLINGS,
    /** Whether the field lets words change: never in a password or an address. */
    val changes: Boolean = true,
    val suggesting: Boolean = true,
    /** The user's switch for words in the strip; a word already changed can still be taken back. */
    val offersWords: Boolean = true,
    val offersPhrases: Boolean = PHRASES,
    /** Two Spaces end a sentence: not in a search, where a Space after a pick is tapped again. */
    val doubleSpacePeriod: Boolean = DOUBLE_SPACE_PERIOD,
    /** The chat shorthand to expand, 0 for none; expanded only where words may change. */
    val shorthand: Long = 0L,
    val macros: String = "",
) {
    fun applyTo(engine: CoreWord, composer: Composer) {
        engine.setSuggesting(suggesting)
        engine.setOfferingPhrases(offersPhrases)
        composer.offersWords = offersWords
        composer.suggesting = suggesting
        composer.doubleSpacePeriod = doubleSpacePeriod
        engine.setGuessing(addsMarks, Fixing.core(fixTypos, fixing))
        // Telex syllables up to three keys off are fixed with the rest; no longer a setting.
        engine.setWideFixing(true)
        // Abbreviations expand only where words may change: never in a password or an address.
        engine.setShorthand(if (changes) shorthand else 0L)
        engine.setMacros(if (changes) macros else "")
        // A known word typed by a touch at the edge of another key: fixed whenever typos are.
        engine.setSlipFixing(if (fixTypos) SLIP_MARGIN else null)
        engine.setSlipOffering(if (fixTypos) SLIP_OFFER_MARGIN else null)
        // A slip too close to call is never changed unasked; the strip offers what it may be.
        engine.setSlipChoosing(true)
        // Đoán dấu changes words only where it may also learn and suggest: never in secret fields.
        // With both of its settings off it changes none.
        composer.changing = changes && (addsMarks || fixTypos)
        composer.fixesMisspellings = fixMisspellings
        // A key on the wrong side of a Space is a typo, fixed where typos are. A tone key, w or a
        // final consonant goes back at once: Composer applies a change after any key.
        val moving = composer.changing && fixTypos
        engine.setMovingSlippedKeys(moving)
        engine.setMovingKeysAtOnce(moving)
    }

    companion object {
        const val PHRASES = true
        const val ADDS_MARKS = false
        const val FIX_TYPOS = true
        const val FIX_MISSPELLINGS = true
        const val DOUBLE_SPACE_PERIOD = false
        const val CHAT_SHORTHAND = true

        /** How far, in the core's units, a near touch's word must win to replace a known word. */
        const val SLIP_MARGIN = 4.0

        /** How far the fix of a word left as typed must win, once the next word ends, to be offered. */
        const val SLIP_OFFER_MARGIN = 3.0
    }
}
