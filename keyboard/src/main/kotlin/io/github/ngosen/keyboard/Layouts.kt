package io.github.ngosen.keyboard

/** QWERTY letters, two symbol pages, and the pads for number fields. Every row spans 10 units, a tablet's 12.4. */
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

    // A tablet's pages, as on an 11-inch iPad: Backspace and Enter end the first two rows, Shift
    // and the page keys are on both sides, and Tab and Caps Lock on the left.
    private const val END = 1.4f
    private val tab = Key(KeyKind.TAB)
    private val backspace = Key(KeyKind.BACKSPACE, width = END)

    private fun tabletBottom(page: KeyKind) = Row(
        listOf(Key(page, width = 1.8f), Key(KeyKind.EMOJI), Key(KeyKind.SPACE, width = 7f), Key(page, width = 2.6f)),
    )

    private fun tabletThird(side: KeyKind, middle: String) = Row(
        listOf(Key(side, width = 1.8f)) + chars("$middle,.") + Key(side, width = 1.6f),
    )

    private val tabletLetterRows = listOf(
        Row(listOf(Key(KeyKind.CAPS_LOCK, width = 1.3f)) + chars("asdfghjkl") + Key(KeyKind.ENTER, width = 2.1f)),
        tabletThird(KeyKind.SHIFT, "zxcvbnm"),
        tabletBottom(KeyKind.SYMBOLS),
    )

    private val tabletPages = listOf(
        Layout(listOf(Row(listOf(tab) + chars("qwertyuiop") + backspace)) + tabletLetterRows, LETTERS),
        // Two marks wanted in Vietnamese fill the ends the digits leave.
        Layout(
            listOf(
                Row(chars("@1234567890") + backspace),
                Row(listOf(tab) + chars("qwertyuiop") + Key(KeyKind.CHAR, "?", END)),
            ) + tabletLetterRows,
            LETTERS_WITH_DIGITS,
        ),
        Layout(
            listOf(
                Row(listOf(tab) + chars("1234567890") + backspace),
                Row(chars("_@#$%&-+()/") + Key(KeyKind.ENTER, width = END)),
                tabletThird(KeyKind.MORE_SYMBOLS, "*\"':;!?"),
                tabletBottom(KeyKind.LETTERS),
            ),
            SYMBOLS,
        ),
        Layout(
            listOf(
                Row(listOf(tab) + keys("~", "`", "|", "•", "√", "π", "÷", "×", "§", "∆") + backspace),
                Row(keys("¢", "₫", "¥", "€", "£", "^", "°", "=", "{", "}", "\\") + Key(KeyKind.ENTER, width = END)),
                tabletThird(KeyKind.SYMBOLS, "_<>[]©…"),
                tabletBottom(KeyKind.LETTERS),
            ),
            MORE_SYMBOLS,
        ),
    )

    /** [this] with a `;` before the Space, for BiAn, where it is to start an English word. */
    private fun Layout.withSemicolon(space: Float) = Layout(
        rows.dropLast(1) + Row(
            rows.last().keys.filter { it.kind != KeyKind.CHAR }.flatMap {
                if (it.kind == KeyKind.SPACE) listOf(Key(KeyKind.CHAR, ";"), it.copy(width = space)) else listOf(it)
            },
        ),
        page,
    )

    // As on an iPhone, the comma and the full stop are on the symbols page; holding `;` gives them too.
    private val bianPages = listOf(LETTERS, LETTERS_WITH_DIGITS).map { it.withSemicolon(space = 6f) }

    // A tablet has them in the row above.
    private val bianTabletPages = tabletPages.take(2).map { it.withSemicolon(space = 6f) }

    /** The letters page for BiAn. */
    fun bian(digitRow: Boolean): Layout = bianPages[if (digitRow) 1 else 0]

    /** [l] as a tablet held sideways arranges it; the number pads stay as they are. */
    fun onTablet(l: Layout): Layout {
        val bian = bianPages.indexOfFirst { it === l }
        return if (bian >= 0) bianTabletPages[bian] else tabletPages.firstOrNull { it.page === l } ?: l
    }

    /** Whether [l] is one of the pads for number fields. */
    fun isPad(l: Layout) = l === NUMBER || l === PHONE || l === PHONE_SYMBOLS || l === DATETIME
}
