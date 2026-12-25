package io.github.ngosen.keyboard

/**
 * How wide the keys spread when the phone is held sideways, as a [stretch] of the iPhone's
 * shape (KeyboardFit.LANDSCAPE_KEY_SHAPE). On a 914 dp wide screen with 37 dp rows the levels
 * take about 62, 68, 74, 80 and 86% of the width; where the room beside the keys runs out
 * first, the levels share what is left evenly. On a tablet the keys are tall enough to take
 * the whole width: there a level is [tabletShare] of it. [id] is what settings store.
 */
enum class SidewaysWidth(val id: String, val stretch: Float, val tabletShare: Float) {
    NARROW("narrow", 1.0f, 0.8f),
    MEDIUM("medium", 1.1f, 0.85f),
    WIDE("wide", 1.2f, 0.9f),
    WIDER("wider", 1.3f, 0.95f),
    WIDEST("widest", 1.4f, 1f),
    ;

    companion object {
        /** The iPhone's shape, what every phone had before the setting. */
        val DEFAULT = NARROW

        /** The width before the user chooses one, on a [tablet] all there is. */
        fun default(tablet: Boolean): SidewaysWidth = if (tablet) WIDEST else DEFAULT

        fun fromId(id: String?, tablet: Boolean = false): SidewaysWidth =
            entries.firstOrNull { it.id == id } ?: default(tablet)
    }
}
