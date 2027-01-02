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

    // BiAn's letters: Ctrl types the next word as its keys, as on a computer, and holds the marks.
    private val ctrlRow = Row(
        listOf(
            Key(KeyKind.SYMBOLS, width = 1.5f),
            Key(KeyKind.CTRL, width = 1.5f),
            Key(KeyKind.SPACE, width = 5.5f),
            Key(KeyKind.ENTER, width = 1.5f),
        ),
    )

    val BIAN = Layout(LETTERS.rows.dropLast(1) + ctrlRow, LETTERS)
    val BIAN_WITH_DIGITS = Layout(LETTERS_WITH_DIGITS.rows.dropLast(1) + ctrlRow, LETTERS_WITH_DIGITS)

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

    /** [l] as a tablet held sideways arranges it; the number pads stay as they are. */
    fun onTablet(l: Layout): Layout {
        val page = tabletPages.firstOrNull { it.page === l.page } ?: return l
        return if (l === BIAN || l === BIAN_WITH_DIGITS) withCtrl(page) else page
    }

    // Ctrl is in the corner, as on a computer, and the page key beside the space bar, which gives
    // way for it; the marks have keys of their own there.
    private fun withCtrl(l: Layout) = tabletCtrl.getOrPut(l) {
        val (corner, emoji, space, right) = l.rows.last().keys
        val last = listOf(
            corner.copy(kind = KeyKind.CTRL), emoji, corner.copy(width = INNER), space.copy(width = space.width - INNER), right,
        )
        Layout(l.rows.dropLast(1) + Row(last), l.page)
    }

    private const val INNER = 1.6f
    private val tabletCtrl = HashMap<Layout, Layout>()

    /** Whether [l] is one of the pads for number fields. */
    fun isPad(l: Layout) = l === NUMBER || l === PHONE || l === PHONE_SYMBOLS || l === DATETIME
}
