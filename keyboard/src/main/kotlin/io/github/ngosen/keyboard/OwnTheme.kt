package io.github.ngosen.keyboard

/**
 * A look the user made: the photo's number, where its visible part sits (0 to 1 of the room left),
 * how much it is enlarged and covered, and the marks and light or dark keys that go with it.
 */
data class OwnTheme(
    val photo: Int,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val zoom: Float = 1f,
    val percent: Int = PhotoFit.DEFAULT_PERCENT,
    val tint: KeyTint = KeyTint.JADE,
    val colours: KeyColours = KeyColours.PHONE,
) {
    /**
     * What becomes of themes from a backup: [taken] come in, [held] are here already, the file's number
     * to the phone's, and [left] found no room.
     */
    data class Merged(val taken: List<OwnTheme>, val held: Map<Int, Int>, val left: Int)

    companion object {
        /**
         * Themes of a backup, [theirs], next to [mine]. The one [worn] there goes first when there is not
         * room for all. [samePhoto] compares the photo of one of mine with that of one of theirs.
         */
        fun merged(mine: List<OwnTheme>, theirs: List<OwnTheme>, worn: Int, samePhoto: (OwnTheme, OwnTheme) -> Boolean): Merged {
            val held = theirs.mapNotNull { new ->
                mine.find { it.copy(photo = new.photo) == new && samePhoto(it, new) }?.let { new.photo to it.photo }
            }.toMap()
            val new = theirs.filter { it.photo !in held }
            val chosen = new.sortedBy { it.photo != worn }.take((MOST - mine.size).coerceAtLeast(0))
            return Merged(new.filter { it in chosen }, held, new.size - chosen.size)
        }

        /** Each keeps a photo of its own on the phone. */
        const val MOST = 10
        private const val FIELDS = 7

        fun encode(themes: List<OwnTheme>): String = themes.joinToString("\n") {
            listOf(it.photo, it.x, it.y, it.zoom, it.percent, it.tint.id, it.colours.id).joinToString(",")
        }

        /** The themes stored as [text], without any line that cannot be read. */
        fun decode(text: String?): List<OwnTheme> = text.orEmpty().lines().mapNotNull(::one).distinctBy { it.photo }

        private fun one(line: String): OwnTheme? {
            val f = line.split(',')
            if (f.size != FIELDS) return null
            fun part(i: Int) = f[i].toFloatOrNull()?.takeIf { it.isFinite() }
            return OwnTheme(
                photo = f[0].toIntOrNull()?.takeIf { it > 0 } ?: return null,
                x = (part(1) ?: return null).coerceIn(0f, 1f),
                y = (part(2) ?: return null).coerceIn(0f, 1f),
                zoom = (part(3) ?: return null).coerceIn(1f, PhotoFit.MOST_ZOOM),
                percent = (f[4].toIntOrNull() ?: return null).coerceIn(0, 100),
                tint = KeyTint.fromId(f[5]),
                colours = KeyColours.fromId(f[6]),
            )
        }
    }
}
