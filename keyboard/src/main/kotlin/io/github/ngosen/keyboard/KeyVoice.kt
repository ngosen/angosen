package io.github.ngosen.keyboard

/** Whose sounds the keys make: the phone's own, ours or a recorded keyboard's kept under [folder]. */
enum class SoundSet(val folder: String?) {
    PHONE(null), FULL("dam"), CRISP("danh"), SOFT("dem"),
    CREAM("cream"), HOLY_PANDA("holypanda"), ALPACA("alpaca"), TOPRE("topre");

    companion object {
        fun named(name: String?): SoundSet = entries.firstOrNull { it.name == name } ?: PHONE
    }
}

/** The sounds a set has: letters by the row they were recorded on, the top one first. */
enum class Clip(val file: String) {
    ROW0("row0"), ROW1("row1"), ROW2("row2"), ROW3("row3"), ROW4("row4"),
    SPACE("space"), BACKSPACE("backspace"), ENTER("enter"),
}

/**
 * Chooses the sound of each key: one short knock as it goes down, the same every time. Fast typing
 * stays clean that way; a sound for the key coming up too would run into the next key's.
 */
object KeyVoice {
    /**
     * What [key] of [layout] sounds like. All keys alike when [plain]: in a password field a sound
     * of its own would tell which key it was.
     */
    fun down(key: Key, layout: Layout, plain: Boolean): Clip = when {
        plain -> Clip.ROW2
        key.kind == KeyKind.SPACE -> Clip.SPACE
        key.kind == KeyKind.BACKSPACE -> Clip.BACKSPACE
        key.kind == KeyKind.ENTER -> Clip.ENTER
        else -> ROWS[row(key, layout)]
    }

    /** The recorded row [key] is on, counted from the space bar's up as pages differ in rows. */
    private fun row(key: Key, layout: Layout): Int {
        val row = layout.rows.indexOfFirst { r -> r.keys.any { it === key } }
        if (row < 0) return 2
        return (ROWS.size - (layout.rows.size - 1 - row)).coerceIn(0, ROWS.size - 1)
    }

    /**
     * The loudness of [set] with the slider at [percent]: the ear hears it by ratios, not steps. Our
     * files are some 10 dB louder than Android's key sounds, tiring in long typing at their full.
     */
    fun loudness(percent: Int, set: SoundSet): Float =
        (percent.coerceIn(0, 100) / 100f).let { it * it } * if (set == SoundSet.PHONE) 1f else FILES_AT_FULL

    private const val FILES_AT_FULL = 0.2f

    private val ROWS = arrayOf(Clip.ROW0, Clip.ROW1, Clip.ROW2, Clip.ROW3, Clip.ROW4)
}
