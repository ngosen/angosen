package io.github.ngosen.keyboard

/** How keys turn into Vietnamese marks. [id] is what settings store. */
enum class Method(val id: String) {
    TELEX("telex"),

    /** Marks are digits (a6 → â, 1 → sắc), so the letters page grows a digit row. */
    VNI("vni"),

    /** One key each for the onset, the vowels and the final, then Space or a tone key. */
    BIAN("bian"),
    ;

    /**
     * The letters page; [digitRow] puts digits on top for Telex too, as the user may ask. BiAn's
     * own bottom row is only for [vietnamese]: plain letters need no Ctrl.
     */
    fun letters(digitRow: Boolean = false, vietnamese: Boolean = true): Layout = when {
        this == BIAN && vietnamese -> if (digitRow) Layouts.BIAN_WITH_DIGITS else Layouts.BIAN
        this == VNI || digitRow -> Layouts.LETTERS_WITH_DIGITS
        else -> Layouts.LETTERS
    }

    companion object {
        /** Unknown or missing values fall back to Telex, so a bad setting never stops typing. */
        fun fromId(id: String?): Method = entries.firstOrNull { it.id == id } ?: TELEX
    }
}
