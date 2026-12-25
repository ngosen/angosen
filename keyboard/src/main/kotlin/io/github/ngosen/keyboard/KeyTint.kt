package io.github.ngosen.keyboard

/**
 * The hue of the keyboard, light or dark alike: jade by default. [id] is what settings store. The
 * keys of a [glazed] one are pictures of keycaps, made for [only] light or dark.
 */
enum class KeyTint(val id: String, val only: KeyColours? = null) {
    JADE("jade"),
    LOTUS("lotus"),
    VIOLET("violet"),
    SEA("sea"),
    CLAY("clay"),
    GREY("grey"),

    /** The colours Android takes from the wallpaper, from Android 12. */
    PHONE("phone"),

    // The ceramics, ready-made looks rather than colours to choose: crackled celadon, cobalt
    // painting on white, and the brown glaze of old jars.
    CELADON("celadon", KeyColours.LIGHT),
    COBALT("cobalt", KeyColours.LIGHT),
    EEL("eel", KeyColours.DARK),
    ;

    val glazed: Boolean get() = only != null

    companion object {
        fun fromId(id: String?): KeyTint = entries.firstOrNull { it.id == id } ?: JADE
    }
}
