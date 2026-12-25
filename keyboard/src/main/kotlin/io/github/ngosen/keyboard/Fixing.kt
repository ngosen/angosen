package io.github.ngosen.keyboard

/**
 * How boldly Đoán dấu fixes a mistyped syllable at Space (`phmi` to `phim`), as on Linux. A
 * bolder level fixes more slips and changes more words typed as meant. [id] is what settings
 * store; [core] is the level core-jni takes.
 */
enum class Fixing(val id: String, val core: Int) {
    CAUTIOUS("cautious", 1),
    MEDIUM("medium", 2),
    STRONG("strong", 3),
    ;

    companion object {
        /** The engine's level with fixing switched off. */
        const val OFF = 0

        fun fromId(id: String?): Fixing = entries.firstOrNull { it.id == id } ?: STRONG

        /** The level the engine gets: [OFF] while the user has fixing switched off. */
        fun core(on: Boolean, level: Fixing): Int = if (on) level.core else OFF
    }
}
