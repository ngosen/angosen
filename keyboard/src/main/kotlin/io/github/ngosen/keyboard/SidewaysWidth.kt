package io.github.ngosen.keyboard

/**
 * How wide the keys spread when the phone is held sideways, as a [stretch] of the iPhone's
 * shape (KeyboardFit.LANDSCAPE_KEY_SHAPE). On a 914 dp wide screen with 37 dp rows the levels
 * take about 62, 68, 74, 80 and 86% of the width; where the room beside the keys runs out
 * first, the levels share what is left evenly. [id] is what settings store.
 */
enum class SidewaysWidth(val id: String, val stretch: Float) {
    NARROW("narrow", 1.0f),
    MEDIUM("medium", 1.1f),
    WIDE("wide", 1.2f),
    WIDER("wider", 1.3f),
    WIDEST("widest", 1.4f),
    ;

    companion object {
        /** The iPhone's shape, what every phone had before the setting. */
        val DEFAULT = NARROW

        fun fromId(id: String?): SidewaysWidth = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}
