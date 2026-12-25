package io.github.ngosen.keyboard

/**
 * The lettering on the keys and in what a key pops up. [id] is what settings store and [weight]
 * the weight taken from a variable font. Fonts of one size differ in how large they look and
 * where their lines sit: [scale] brings the small letters to the height of Roboto's (0.528 em),
 * and [capital] is the font's capital height in em, both measured from the font files.
 */
enum class KeyFont(val id: String, val file: String?, val weight: Int = 400, val scale: Float = 1f, val capital: Float = 0f) {
    /** The phone's own font, which its maker or its user may have changed: placed by its own metrics. */
    PHONE("phone", null),
    ROUND("round", "nunito.ttf", 600, 1.09f, 0.705f),
    BOLD("bold", "baloo2.ttf", 600, 1.15f, 0.602f),
    SERIF("serif", "lora.ttf", 500, 1.055f, 0.7f),
    HAND("hand", "patrickhand.ttf", 400, 1.13f, 0.661f),
    ;

    /**
     * How far below the middle of a key the letters stand, in px at [size]: where Roboto's would
     * at the size this font stands in for.
     */
    fun baseline(size: Float): Float = size / scale * ROBOTO_BASELINE

    companion object {
        /** Half of what Roboto's ascent (0.928 em) has over its descent (0.244 em). */
        const val ROBOTO_BASELINE = 0.342f

        val DEFAULT = PHONE

        fun fromId(id: String?): KeyFont = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}
