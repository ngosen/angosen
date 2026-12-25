package io.github.ngosen.keyboard

/**
 * What to hand Android when it asks for the automatic copy. Google keeps only the newest one, so a
 * copy missing something would cost the user the good one there, and handing over nothing may too:
 * in doubt the last good copy goes again.
 */
enum class AutoSend {
    NOTHING,

    /** A copy with nothing of the user's, over what was sent before. */
    BLANK,
    LAST,
    NOW;

    companion object {
        /**
         * [on] is the user's choice, null when never made; [sent] whether a copy may be there already;
         * [owed] whether that one holds words the user wants gone; [encrypted] whether only the user's
         * screen lock opens it; [whole] whether all that belongs in a new copy could be read; [last]
         * whether the last good one is at hand.
         */
        fun choose(on: Boolean?, sent: Boolean, owed: Boolean, encrypted: Boolean, whole: Boolean, last: Boolean): AutoSend = when {
            // One that came back and could not be read: kept until the user chooses.
            on == null -> if (sent && encrypted && last) LAST else NOTHING
            // Every time, not once: the phone never learns whether a copy arrived.
            !on -> if (sent) BLANK else NOTHING
            // Words the user wants gone weigh more than settings that can be sent again.
            sent && owed && !(encrypted && whole) -> BLANK
            !encrypted -> NOTHING
            whole -> NOW
            last -> LAST
            else -> NOTHING
        }
    }
}
