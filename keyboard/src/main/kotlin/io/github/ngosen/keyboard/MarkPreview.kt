package io.github.ngosen.keyboard

/** What the bubble shows for a key held over a word: the key itself, or what it would make. */
enum class MarkBubble(val id: String) {
    /** The key's own letter, as before. */
    KEY("key"),

    /** The letters the key would change, as they would become: "ệ" for j after "viêt". */
    RESULT("result"),

    /** [RESULT], with the new mark falling onto the letter it changes. */
    DROP("drop"),
    ;

    companion object {
        fun fromId(id: String?): MarkBubble = entries.firstOrNull { it.id == id } ?: DROP
    }
}

/** The letters [from] of the word being typed that a key would turn into [to]. */
data class MarkChange(val from: String, val to: String)

object MarkPreview {
    /** Longer changes (Telex undoing a word's marks) read better as the key itself. */
    const val MAX_LETTERS = 3

    /**
     * What [key] changes when the word [before] would become [after]; null when it only adds
     * itself, as most keys do, or changes more than a bubble can show.
     */
    fun change(before: String, after: String, key: String): MarkChange? {
        if (after == before + key) return null
        var start = 0
        while (start < before.length && start < after.length && before[start] == after[start]) start++
        var end = 0
        while (end < before.length - start && end < after.length - start &&
            before[before.length - 1 - end] == after[after.length - 1 - end]
        ) {
            end++
        }
        val to = after.substring(start, after.length - end)
        if (to.isEmpty() || to.length > MAX_LETTERS) return null
        return MarkChange(before.substring(start, before.length - end), to)
    }
}
