package io.github.ngosen.keyboard

/**
 * Where this user's finger tends to land on each key, as a fraction of the key's width and height
 * from its centre. Learned only from words typed through without a correction, so each touch is
 * known to belong to its key. Holds positions only, never text.
 */
class TouchHabits {
    data class Offset(val dx: Float, val dy: Float)

    private class Seen(var dx: Float, var dy: Float, var n: Int)

    private val keys = HashMap<String, Seen>()

    fun isEmpty() = keys.isEmpty()

    /** The keys touched. */
    val letters: Set<String> get() = keys.keys

    /** How many touches taught these habits, as far as they are counted. */
    val touches get() = keys.values.sumOf { it.n }

    /** Records a touch on [key] at ([dx], [dy]) key sizes from its centre. */
    fun learn(key: String, dx: Float, dy: Float) {
        // A touch this far out was more likely a slip that went unnoticed than a habit.
        if (!dx.isFinite() || !dy.isFinite() || kotlin.math.abs(dx) > FAR || kotlin.math.abs(dy) > FAR) return
        val s = keys.getOrPut(key) { Seen(0f, 0f, 0) }
        // Past MAX_SEEN touches the mean keeps moving, so a changed habit (another phone, a case)
        // is followed instead of averaged away.
        val n = minOf(s.n + 1, MAX_SEEN)
        s.dx += (dx - s.dx) / n
        s.dy += (dy - s.dy) / n
        s.n = n
    }

    /**
     * How far to move [key] toward where this user touches it. Few touches barely move it, and
     * it never moves more than a quarter of the key, so the middle of a key always stays its own.
     */
    fun offset(key: String): Offset {
        val s = keys[key] ?: return NONE
        val trust = s.n / (s.n + PRIOR)
        return Offset(
            (s.dx * trust).coerceIn(-MAX_SHIFT, MAX_SHIFT),
            (s.dy * trust).coerceIn(-MAX_SHIFT, MAX_SHIFT),
        )
    }

    /** The same habits, none counting for more than [most] touches, so new ones soon outweigh them. */
    fun capped(most: Int) = TouchHabits().also {
        for ((key, s) in keys) it.keys[key] = Seen(s.dx, s.dy, minOf(s.n, most))
    }

    /** A short string for preferences: a version, then `key:dx,dy,n` per key. */
    fun encode(): String = VERSION + ";" + keys.entries.joinToString(";") { (k, s) -> "$k:${s.dx},${s.dy},${s.n}" }

    companion object {
        private const val VERSION = "1"
        private const val FAR = 0.75f
        private const val MAX_SHIFT = 0.25f
        private const val PRIOR = 40f
        private const val MAX_SEEN = 1000
        private val NONE = Offset(0f, 0f)

        /** Reads [encode]'s output; anything damaged gives no habits rather than odd ones. */
        fun decode(s: String): TouchHabits {
            val h = TouchHabits()
            val parts = s.split(";")
            if (parts.first() != VERSION) return h
            for (entry in parts.drop(1)) {
                if (entry.isEmpty()) continue
                val colon = entry.lastIndexOf(':')
                if (colon <= 0) return TouchHabits()
                val nums = entry.substring(colon + 1).split(",")
                val dx = nums.getOrNull(0)?.toFloatOrNull()
                val dy = nums.getOrNull(1)?.toFloatOrNull()
                val n = nums.getOrNull(2)?.toIntOrNull()
                val ok = nums.size == 3 && dx != null && dy != null && n != null &&
                    dx.isFinite() && dy.isFinite() && kotlin.math.abs(dx) <= FAR &&
                    kotlin.math.abs(dy) <= FAR && n in 1..MAX_SEEN
                val key = entry.substring(0, colon)
                if (!ok || key in h.keys) return TouchHabits()
                h.keys[key] = Seen(dx!!, dy!!, n!!)
            }
            return h
        }
    }
}
