package io.github.ngosen.keyboard

/** The keyboard's colours: as the phone's, or always light or dark. [id] is what settings store. */
enum class KeyColours(val id: String) {
    PHONE("phone"),
    LIGHT("light"),
    DARK("dark"),
    ;

    companion object {
        fun fromId(id: String?): KeyColours = entries.firstOrNull { it.id == id } ?: PHONE
    }
}
