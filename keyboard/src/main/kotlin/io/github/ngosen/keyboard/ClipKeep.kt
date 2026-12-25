package io.github.ngosen.keyboard

/** How long a copy that is not pinned stays in the clipboard history. [id] is what settings store. */
enum class ClipKeep(val id: String, val millis: Long) {
    TEN_MINUTES("10m", 10 * 60 * 1000L),
    HOUR("1h", ClipHistory.HOUR),
    FOUR_HOURS("4h", 4 * ClipHistory.HOUR),
    ;

    companion object {
        fun fromId(id: String?): ClipKeep = entries.firstOrNull { it.id == id } ?: HOUR
    }
}
