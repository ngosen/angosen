package io.github.ngosen.keyboard

/** How hard a key vibrates: [SYSTEM] leaves it to the phone's touch feedback, 1 to [STRONGEST] set it. */
object Vibration {
    const val SYSTEM = 0
    const val STRONGEST = 5

    // The motor runs at the phone's own strength, so length alone tells the levels apart. The
    // shortest still lets it get up to speed.
    private val DURATIONS_MS = longArrayOf(10, 16, 24, 34, 48)

    /** How long the motor runs at [level]; a long press takes the level above. */
    fun durationMs(level: Int, long: Boolean = false): Long =
        DURATIONS_MS[(if (long) level + 1 else level).coerceIn(1, STRONGEST) - 1]

    /**
     * Whether the phone lets keys vibrate. [allowed] is its switch for all vibration; [enabled] and
     * [strength], 0 for off and null where none is stored, are those of keyboards on phones with
     * a setting of their [own] for them, else of touch feedback.
     */
    fun phoneVibrates(allowed: Boolean, own: Boolean, enabled: Boolean, strength: Int?): Boolean = when {
        !allowed -> false
        // A keyboard strength (Android 17) speaks for the switch it replaced; for touch both count.
        own && strength != null -> strength > 0
        else -> enabled && strength != 0
    }
}
