package io.github.ngosen.keyboard

/**
 * How large the emoji panel draws its emoji. [cellDp] is the narrowest a cell may be, so a 384 dp
 * or wider phone shows 7 or 8, 6 and 5 in a row; [heightDp] is the cell's height and [glyphDp]
 * the emoji's size. [id] is what settings store.
 */
enum class EmojiSize(val id: String, val glyphDp: Float, val cellDp: Int, val heightDp: Int) {
    NORMAL("normal", 28f, 48, 52),
    LARGE("large", 38f, 62, 64),
    LARGEST("largest", 48f, 74, 76),
    ;

    companion object {
        val DEFAULT = NORMAL

        fun fromId(id: String?): EmojiSize = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}
