package io.github.ngosen.keyboard

/** How long a key is held before its other characters show, in milliseconds. */
object HoldTime {
    const val MIN_MS = 200
    const val MAX_MS = 800
    const val STEP_MS = 20

    /** As in the mockup; shorter than the space bar's, since here the key has already typed. */
    const val DEFAULT_MS = 380

    /** A stored [ms] put back on the setting's steps and range. */
    fun clamp(ms: Int): Int = ((ms - MIN_MS) / STEP_MS * STEP_MS + MIN_MS).coerceIn(MIN_MS, MAX_MS)
}
