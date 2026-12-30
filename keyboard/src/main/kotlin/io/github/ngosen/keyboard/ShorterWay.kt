package io.github.ngosen.keyboard

/** A shorter way to type the BiAn word just ended: [keys] are the ones to press, Space included. */
data class ShorterWay(val word: String, val keys: String) {
    /** The letters of [keys]. */
    val letters get() = keys.trimEnd(' ')

    /** How many times Space comes after them; it cannot be seen, so it has to be said. */
    val spaces get() = keys.length - letters.length
}

/** Which shorter ways to show: each a few times, as someone who knows it by then needs it no more. */
internal class ShorterWays {
    private val times = HashMap<String, Int>()
    private var last: ShorterWay? = null
    private var shows = false

    /** [way], what the engine tells now, if it is still to be shown; the same word asked again counts once. */
    fun toShow(way: ShorterWay?): ShorterWay? {
        if (way != null && way != last) {
            val before = times[way.keys] ?: 0
            shows = before < TIMES
            if (shows) times[way.keys] = before + 1
            last = way
        }
        return way?.takeIf { shows }
    }

    /** Another word is being typed. */
    fun next() {
        last = null
    }

    companion object {
        const val TIMES = 3
    }
}
