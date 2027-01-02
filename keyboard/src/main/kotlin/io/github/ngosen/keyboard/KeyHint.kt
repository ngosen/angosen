package io.github.ngosen.keyboard

/** The size of the digit in a top-row key's corner, which must not touch the key's letter. */
object KeyHint {
    /** Of the letter's size; at most [MAX_DP] whatever the phone's font setting. */
    const val SHARE = 0.43f
    const val MAX_DP = 11f

    /** On a tablet's large keys, read from further away: the same on every key. */
    const val TABLET_DP = 16f

    /** Smaller than this it cannot be read: with no room for it, there is no digit. */
    const val MIN_DP = 6.5f

    /** Kept clear between the digit and the letter. */
    const val GAP_DP = 1.5f

    /** A digit's height as a share of its size (Roboto's figures, about 0.71 em). */
    const val FIGURE_SHARE = 0.72f

    /**
     * The digit's size in px, for a letter [letterSize] px whose ink ends [letterRight] px from
     * the face's left and starts [letterTop] px below its top, in a face [faceWidth] px wide. The
     * digit, [digitShare] of its size wide, sits [inset] px in from the face's top right corner,
     * clear of the letter beside it or above it; null when even [MIN_DP] would touch the letter.
     */
    fun size(
        letterSize: Float,
        letterRight: Float,
        letterTop: Float,
        faceWidth: Float,
        digitShare: Float,
        inset: Float,
        density: Float,
        tablet: Boolean = false,
    ): Float? {
        val wanted = if (tablet) TABLET_DP * density else minOf(letterSize * SHARE, MAX_DP * density)
        val gap = GAP_DP * density
        val beside = (faceWidth - inset - letterRight - gap) / digitShare
        val above = (letterTop - inset - gap) / FIGURE_SHARE
        val room = maxOf(beside, above)
        return if (room < MIN_DP * density) null else minOf(maxOf(wanted, MIN_DP * density), room)
    }
}
