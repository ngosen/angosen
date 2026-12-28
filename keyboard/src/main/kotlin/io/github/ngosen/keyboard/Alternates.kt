package io.github.ngosen.keyboard

/**
 * What a long press offers instead of a key. On the letters that is the character in the same
 * place on the symbols page, so there is one set of places to learn. The top row gives its digits
 * only where the layout has no digit row of its own (Telex). Vowels go on with their marked forms.
 */
object Alternates {
    private val DIGITS = inPlace(row = 0)
    private val MARKS = inPlace(row = 1) + inPlace(row = 2)
    private val ALWAYS = mapOf(
        "d" to listOf("đ"),
        "a" to each("àáảãạâă"),
        "e" to each("èéẻẽẹê"),
        "i" to each("ìíỉĩị"),
        "o" to each("òóỏõọôơ"),
        "u" to each("ùúủũụư"),
        "y" to each("ỳýỷỹỵ"),
        "." to listOf(",", "?", "!", "'", "\"", "…"),
    )

    /** The tones of a letter that has a hat, a horn or a breve, offered once that letter is written. */
    private val TONED = mapOf(
        'â' to each("ầấẩẫậ"),
        'ă' to each("ằắẳẵặ"),
        'ê' to each("ềếểễệ"),
        'ô' to each("ồốổỗộ"),
        'ơ' to each("ờớởỡợ"),
        'ư' to each("ừứửữự"),
    )
    private val MARKED = each("aeiouyd")

    /** What BiAn's letters page has no keys for. */
    private val BESIDE_SEMICOLON = listOf(",", ".")

    private fun letters(layout: Layout) =
        layout.page.let { it === Layouts.LETTERS || it === Layouts.LETTERS_WITH_DIGITS }

    private val KEYS = mapOf('â' to "a", 'ă' to "a", 'ê' to "e", 'ô' to "o", 'ơ' to "o", 'ư' to "u")

    private fun each(letters: String) = letters.map(Char::toString)

    private fun shaped(c: Char): Char? {
        val lower = c.lowercaseChar()
        return if (lower in TONED) lower else TONED.entries.firstOrNull { lower.toString() in it.value }?.key
    }

    /**
     * What [chosen] writes in place of [before], the letter before the caret, when it is that
     * letter with a tone ("ấ" after "â"), in the case of [before]; null when it is a new letter.
     */
    fun inPlaceOf(before: Char, chosen: String): String? {
        val shape = shaped(before) ?: return null
        if (chosen.lowercase() !in TONED.getValue(shape)) return null
        return if (before.isUpperCase()) chosen.uppercase() else chosen.lowercase()
    }

    private fun inPlace(row: Int): Map<String, String> {
        fun chars(l: Layout) = l.rows[row].keys.filter { it.kind == KeyKind.CHAR }.map { it.text }
        return chars(Layouts.LETTERS).zip(chars(Layouts.SYMBOLS)).toMap()
    }

    /**
     * [typed] is what the press produced, so a capital D offers Đ. With [before], the letter
     * before the caret, a hat already there gets its tones: "â" and a held a offer "ầ". Without
     * [symbols] the letters offer no digit or symbol, and without [marks] no marked letter.
     */
    fun of(
        key: Key, layout: Layout, typed: String, before: Char? = null, symbols: Boolean = true, marks: Boolean = true,
    ): List<String> {
        if (key.kind != KeyKind.CHAR) return emptyList()
        // Pads offer only the phone's +: sentence marks have no place in a number.
        if (Layouts.isPad(layout)) return listOfNotNull(hint(key, layout))
        if (key.text == ";" && letters(layout)) return BESIDE_SEMICOLON
        if (!marks && key.text in MARKED) return listOfNotNull(hint(key, layout, symbols))
        val capital = typed != key.text && typed == key.text.uppercase()
        val shape = before?.let(::shaped)?.takeIf { KEYS[it] == key.text }
        val marked = if (shape != null) {
            TONED.getValue(shape).map { if (before.isUpperCase()) it.uppercase() else it }
        } else {
            ALWAYS[key.text].orEmpty().map { if (capital) it.uppercase() else it }
        }
        // First the one the key's corner shows: it is what holding and letting go writes. A letter
        // whose corner is empty, under a row of digits or without symbols, writes itself then.
        val first = hint(key, layout, symbols) ?: typed.takeIf { key.text in MARKED }
        return listOfNotNull(first) + marked
    }

    /** The small mark drawn in a key's corner: what a long press gives first. */
    fun hint(key: Key, layout: Layout, symbols: Boolean = true): String? = when {
        // A phone number's + has no other key on its pad.
        layout === Layouts.PHONE && key.text == "0" -> "+"
        key.text == ";" && letters(layout) -> BESIDE_SEMICOLON.first()
        !symbols -> null
        layout.page == Layouts.LETTERS -> DIGITS[key.text] ?: MARKS[key.text]
        layout.page == Layouts.LETTERS_WITH_DIGITS -> MARKS[key.text]
        else -> null
    }
}
