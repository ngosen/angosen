package io.github.ngosen.keyboard

/**
 * Row height choices, in dp per row (key plus the gap around it), and [gapDp] between the faces
 * of two rows. [id] is what settings store.
 */
enum class KeyHeight(val id: String, val rowDp: Int, val gapDp: Int) {
    /** 35 dp keys, for a small screen or a big app area. */
    LOWEST("lowest", 44, 9),

    /** 40 dp keys: the default before 0.2, kept for phones that had it. */
    LOW("low", 50, 10),

    /** The default: 47 dp keys in 59 dp rows, as Gboard's, which most users come from. */
    NORMAL("normal", 59, 12),

    /** 52 dp keys. */
    TALL("tall", 64, 12),

    /** 57 dp keys. */
    TALLEST("tallest", 69, 12),
    ;

    /**
     * The gap in px for rows fitted to [rowPx]: the level's, or less in the same proportion when
     * the screen squeezes the rows (landscape), so the keys keep their share of the row as the
     * iPhone's do sideways (40 pt rows, 8 pt gaps).
     */
    fun gapPx(rowPx: Float, density: Float): Float = minOf(gapDp * density, rowPx * gapDp / rowDp)

    /** The row in dp on a [tablet] held sideways, where the default is an iPad's 16 mm rows on 11 inches. */
    fun rowDp(tablet: Boolean): Float = if (tablet) rowDp * TABLET_ROW_DP / DEFAULT.rowDp else rowDp.toFloat()

    companion object {
        private const val TABLET_ROW_DP = 86f

        val DEFAULT = NORMAL

        fun fromId(id: String?): KeyHeight = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}
