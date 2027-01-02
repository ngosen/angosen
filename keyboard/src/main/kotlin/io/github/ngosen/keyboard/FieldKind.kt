package io.github.ngosen.keyboard

/**
 * What a text field's `EditorInfo.inputType` means for the keyboard. Values mirror
 * `android.text.InputType`, repeated here so this module stays free of android.* imports.
 */
object FieldKind {
    private const val MASK_CLASS = 0x0000000f
    private const val MASK_VARIATION = 0x00000ff0
    private const val CLASS_TEXT = 1
    private const val CLASS_NUMBER = 2
    private const val CLASS_PHONE = 3
    private const val CLASS_DATETIME = 4

    // Text variations (meaningful with CLASS_TEXT, or with no class at all; see below).
    private const val URI = 0x10
    private const val EMAIL_ADDRESS = 0x20
    private const val PASSWORD = 0x80
    private const val VISIBLE_PASSWORD = 0x90
    private const val WEB_EMAIL_ADDRESS = 0xd0
    private const val WEB_PASSWORD = 0xe0
    private const val NUMBER_PASSWORD = 0x10
    private const val FLAG_NO_SUGGESTIONS = 0x00080000
    private const val FLAG_AUTO_CORRECT = 0x00008000

    /**
     * The pad a field opens on, or null for the letters: by class only. Signed and decimal
     * flags keep the number pad, which has both marks; a number password (a PIN) takes it too.
     * Date, time and date-and-time variations share one pad.
     */
    fun pad(inputType: Int): Layout? = when (inputType and MASK_CLASS) {
        CLASS_NUMBER -> Layouts.NUMBER
        CLASS_PHONE -> Layouts.PHONE
        CLASS_DATETIME -> Layouts.DATETIME
        else -> null
    }

    /** A field for digits, as an account number may have; not a PIN, nor a date. */
    fun takesNumbers(inputType: Int): Boolean =
        !password(inputType) && pad(inputType).let { it === Layouts.NUMBER || it === Layouts.PHONE }

    /**
     * Whether the field keeps all of [number]: an editor for digits drops the letter of `711A12345678`,
     * which leaves another account.
     */
    fun keeps(inputType: Int, number: String): Boolean = when (pad(inputType)) {
        null -> true
        Layouts.PHONE -> number.all { it in '0'..'9' || it in "+-" }
        else -> number.all { it in '0'..'9' }
    }

    /**
     * Secret fields: no key preview, no learning, no suggestions. A visible password is still a
     * password. With no class bits only the text password variations count, since 0x10 alone
     * is a URI.
     */
    fun password(inputType: Int): Boolean {
        val variation = inputType and MASK_VARIATION
        return when (inputType and MASK_CLASS) {
            CLASS_NUMBER -> variation == NUMBER_PASSWORD
            CLASS_TEXT, 0 -> variation == PASSWORD || variation == VISIBLE_PASSWORD || variation == WEB_PASSWORD
            else -> false
        }
    }

    /**
     * Whether to offer word suggestions: wherever keys go through the engine, unless the field
     * asks for none (`TYPE_TEXT_FLAG_NO_SUGGESTIONS`). A browser's address bar (Chrome) and a
     * search box (the Google app) ask for none but take searches typed as text, so they get
     * them; the keyboard keeps addresses themselves from learning. A field that asks for
     * auto-correct as well (the Gemini prompt) wants the keyboard's help, so its "none" does
     * not stand either. Passwords and email addresses are already out.
     */
    fun suggestions(inputType: Int, imeOptions: Int = 0): Boolean =
        vietnamese(inputType) &&
            (asksForSuggestions(inputType) || address(inputType, imeOptions) || search(imeOptions))

    /**
     * Whether Đoán dấu may change words as they end: only where the field asks for suggestions
     * or corrections itself. Where suggestions are given though it asks for none, and in an
     * address bar where a word may be part of an address, words stay as typed.
     */
    fun changes(inputType: Int, imeOptions: Int): Boolean =
        suggestions(inputType, imeOptions) && asksForSuggestions(inputType) && !address(inputType, imeOptions)

    /**
     * Whether a word with hỏi and ngã mixed up may be fixed: wherever suggestions are given,
     * unlike [changes]. The fix is no guess, and without it `chổ`, which no list has, falls back
     * to its keys in a search. In an address bar only Space ends a word that is not an address.
     */
    fun fixesMisspellings(inputType: Int, imeOptions: Int): Boolean = suggestions(inputType, imeOptions)

    /**
     * Whether a swiped word may be written here: wherever suggestions are given, search boxes
     * that ask for none included, since a swiped word is never corrected. An address bar mostly
     * takes searches; [Composer.swipe] leaves an address in it alone.
     */
    fun swipes(inputType: Int, imeOptions: Int): Boolean = suggestions(inputType, imeOptions)

    /**
     * Whether a word typed plain here may join the swipe words once typed twice: where words are
     * learned, but not in an address bar, where it may be part of an address. Email and
     * password fields never reach the engine; a user name field cannot be told from text.
     */
    fun countsTypedWords(inputType: Int, imeOptions: Int): Boolean =
        learns(inputType, imeOptions) && !address(inputType, imeOptions)

    /** No `TYPE_TEXT_FLAG_NO_SUGGESTIONS`, or `TYPE_TEXT_FLAG_AUTO_CORRECT` beside it. */
    private fun asksForSuggestions(inputType: Int): Boolean =
        inputType and FLAG_NO_SUGGESTIONS == 0 || inputType and FLAG_AUTO_CORRECT != 0

    /** A field whose Enter key searches (`EditorInfo.IME_ACTION_SEARCH`). */
    fun search(imeOptions: Int): Boolean = imeOptions and IME_MASK_ACTION == IME_ACTION_SEARCH

    private const val IME_MASK_ACTION = 0xff
    private const val NO_ENTER_ACTION = 0x40000000
    private const val IME_ACTION_GO = 2
    private const val IME_ACTION_SEARCH = 3

    /**
     * Whether typing here may teach the keyboard words: where it offers suggestions, unless the
     * app asks for no learning (`IME_FLAG_NO_PERSONALIZED_LEARNING`: private tabs, some banks).
     * A field without suggestions learns nothing either: a user name typed three times there
     * would otherwise be kept; nor does one only taken for an address bar, as it may be one.
     */
    fun learns(inputType: Int, imeOptions: Int): Boolean =
        suggestions(inputType, imeOptions) && imeOptions and NO_PERSONALIZED_LEARNING == 0 &&
            !goesPlain(inputType, imeOptions)

    /**
     * Whether text copied while this field is being typed in may be kept in the clipboard
     * history: not in a password field, nor where the app asks for no learning. Many apps never
     * mark a copied secret as sensitive, so the field it was copied from is the better guide.
     */
    fun keepsClips(inputType: Int, imeOptions: Int): Boolean =
        !password(inputType) && imeOptions and NO_PERSONALIZED_LEARNING == 0

    /** `EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING`. */
    private const val NO_PERSONALIZED_LEARNING = 0x1000000

    /**
     * Whether to offer voice typing: in fields for text, unless the app asks for no microphone
     * through [privateImeOptions], as the Android keyboards have long let it.
     */
    fun voice(inputType: Int, privateImeOptions: String?): Boolean =
        inputType != 0 && pad(inputType) == null && !password(inputType) &&
            privateImeOptions.orEmpty().split(',').map(String::trim)
                .none { it == "nm" || it.substringAfterLast('.') == "noMicrophoneKey" }

    /** A field for web addresses, such as a browser's address bar, which takes searches too. */
    fun address(inputType: Int, imeOptions: Int): Boolean {
        val cls = inputType and MASK_CLASS
        return inputType != 0 && (cls == CLASS_TEXT || cls == 0) && inputType and MASK_VARIATION == URI ||
            goesPlain(inputType, imeOptions)
    }

    /**
     * An address bar that does not say so (Via's): plain text that asks for no suggestions and
     * whose Enter key goes there. Fields of web pages have a variation of their own.
     */
    private fun goesPlain(inputType: Int, imeOptions: Int): Boolean =
        inputType and (MASK_CLASS or MASK_VARIATION) == CLASS_TEXT && !asksForSuggestions(inputType) &&
            imeOptions and (IME_MASK_ACTION or NO_ENTER_ACTION) == IME_ACTION_GO

    /**
     * Whether keys go through the Vietnamese engine. Off only where the field says so:
     * numbers, passwords, email addresses, and a raw `inputType` of 0 (terminals,
     * which may not support rewriting text). Some apps leave the class bits empty on
     * ordinary text fields (Contacts' name fields report 0x202060), so a missing class
     * with other bits set counts as text.
     */
    fun vietnamese(inputType: Int): Boolean {
        if (inputType == 0) return false
        val cls = inputType and MASK_CLASS
        if (cls != CLASS_TEXT && cls != 0) return false
        return when (inputType and MASK_VARIATION) {
            // Web addresses stay on: a browser's address bar takes searches, and the engine
            // leaves an address such as `facebook.com` as typed.
            EMAIL_ADDRESS, PASSWORD, VISIBLE_PASSWORD, WEB_EMAIL_ADDRESS, WEB_PASSWORD -> false
            else -> true
        }
    }
}
