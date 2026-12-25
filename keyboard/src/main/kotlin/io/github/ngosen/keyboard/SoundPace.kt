package io.github.ngosen.keyboard

/**
 * Keeps sounds from starting together. Two at the same instant add up to one twice as strong, and
 * taps held up by a busy phone arrive all at once. Android's mixer starts sounds in steps of up to
 * some 20 ms, so close ones can still meet there.
 */
class SoundPace {
    private var last = Long.MIN_VALUE / 2

    /** Whether a sound may start at [now], in milliseconds; when it may, it is taken as started. */
    fun starts(now: Long): Boolean {
        if (now - last < GAP_MS) return false
        last = now
        return true
    }

    private companion object {
        /** Shorter than between the keys of a fast typist; two knocks this close are heard as one. */
        const val GAP_MS = 30L
    }
}
