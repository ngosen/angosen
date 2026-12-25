package io.github.ngosen.keyboard

/** QWERTY letters, two symbol pages, and the pads for number fields. Every row spans 10 units. */
object Layouts {
    private fun chars(s: String) = s.map { Key(KeyKind.CHAR, it.toString()) }
    private fun keys(vararg s: String) = s.map { Key(KeyKind.CHAR, it) }

    private fun bottomRow(page: KeyKind) = Row(
        listOf(
            Key(page, width = 1.5f),
            Key(KeyKind.CHAR, ","),
            Key(KeyKind.SPACE, width = 5f),
            Key(KeyKind.CHAR, "."),
            Key(KeyKind.ENTER, width = 1.5f),
        ),
    )

    val LETTERS = Layout(
        listOf(
            Row(chars("qwertyuiop")),
            Row(chars("asdfghjkl"), indent = 0.5f),
            Row(listOf(Key(KeyKind.SHIFT, width = 1.5f)) + chars("zxcvbnm") + Key(KeyKind.BACKSPACE, width = 1.5f)),
            bottomRow(KeyKind.SYMBOLS),
        ),
    )

    /** Letters with a digit row on top, for VNI, where digits are the marks. */
    val LETTERS_WITH_DIGITS = Layout(listOf(Row(chars("1234567890"))) + LETTERS.rows)

    val SYMBOLS = Layout(
        listOf(
            Row(chars("1234567890")),
            Row(chars("@#$%&-+()/")),
            Row(listOf(Key(KeyKind.MORE_SYMBOLS, width = 1.5f)) + chars("*\"':;!?") + Key(KeyKind.BACKSPACE, width = 1.5f)),
            bottomRow(KeyKind.LETTERS),
        ),
    )

    val MORE_SYMBOLS = Layout(
        listOf(
            Row(keys("~", "`", "|", "•", "√", "π", "÷", "×", "§", "∆")),
            Row(keys("₫", "¥", "€", "£", "^", "°", "=", "{", "}", "\\")),
            Row(listOf(Key(KeyKind.SYMBOLS, width = 1.5f)) + chars("_<>[]©…") + Key(KeyKind.BACKSPACE, width = 1.5f)),
            bottomRow(KeyKind.LETTERS),
        ),
    )

    // Pads: three wide columns of digits and a column of function keys, as on Gboard and
    // AOSP. No space key: its place goes back to the letters, so a field wrongly marked as a
    // number never traps the user when this is the only keyboard enabled.
    private const val DIGIT = 2.6f
    private const val SIDE = 2.2f

    private fun digits(vararg keys: String) = keys.map { Key(KeyKind.CHAR, it, DIGIT) }

    private fun padRows(last: Row) = listOf(
        Row(digits("1", "2", "3") + Key(KeyKind.CHAR, "-", SIDE, side = true)),
        Row(digits("4", "5", "6") + Key(KeyKind.LETTERS, width = SIDE)),
        Row(digits("7", "8", "9") + Key(KeyKind.BACKSPACE, width = SIDE)),
        last,
    )

    private val enter = Key(KeyKind.ENTER, width = SIDE)

    /** Number fields, PINs included. Both marks, as Vietnamese writes 1.000,5 and apps want 1000.5. */
    val NUMBER = Layout(padRows(Row(digits(",", "0", ".") + enter)))

    /** Phone fields. A long press on 0 gives +, for +84. */
    val PHONE = Layout(padRows(Row(listOf(Key(KeyKind.PHONE_SYMBOLS, width = DIGIT)) + digits("0", ".") + enter)))

    /** The phone pad's other characters: dialling marks, and , ; as pauses for extensions. */
    val PHONE_SYMBOLS = Layout(
        listOf(
            Row(digits("(", ")", "/") + Key(KeyKind.CHAR, "-", SIDE, side = true)),
            Row(digits("*", "#", "+") + Key(KeyKind.LETTERS, width = SIDE)),
            Row(digits(",", ";", ".") + Key(KeyKind.BACKSPACE, width = SIDE)),
            Row(listOf(Key(KeyKind.PHONE, width = DIGIT), Key(KeyKind.CHAR, "0", 2 * DIGIT), enter)),
        ),
    )

    /** Date and time fields: / and : where the number pad has its marks. */
    val DATETIME = Layout(padRows(Row(digits("/", "0", ":") + enter)))

    /** Whether [l] is one of the pads for number fields. */
    fun isPad(l: Layout) = l === NUMBER || l === PHONE || l === PHONE_SYMBOLS || l === DATETIME
}
